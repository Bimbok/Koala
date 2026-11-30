package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.regex.Pattern

object PdfSecurityManager {

    private val PADDING = byteArrayOf(
        0x28.toByte(), 0xBF.toByte(), 0x4E.toByte(), 0x5E.toByte(), 0x4E.toByte(), 0x75.toByte(), 0x8A.toByte(), 0x41.toByte(),
        0x64.toByte(), 0x00.toByte(), 0x4E.toByte(), 0x56.toByte(), 0xFF.toByte(), 0xFA.toByte(), 0x01.toByte(), 0x08.toByte(),
        0x2E.toByte(), 0x2E.toByte(), 0x00.toByte(), 0xB6.toByte(), 0xD0.toByte(), 0x68.toByte(), 0x3E.toByte(), 0x80.toByte(),
        0x2F.toByte(), 0x0C.toByte(), 0xA9.toByte(), 0xFE.toByte(), 0x64.toByte(), 0x53.toByte(), 0x69.toByte(), 0x7A.toByte()
    )

    suspend fun removePassword(
        context: Context,
        source: PdfDocumentSource,
        password: String,
        destUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35) {
            return@withContext Result.failure(
                UnsupportedOperationException("Native password removal requires Android 15 or higher.")
            )
        }

        try {
            val srcPfd = source.openFileDescriptor(context)
                ?: return@withContext Result.failure(Exception("Unable to read source PDF file."))

            val destPfd = context.contentResolver.openFileDescriptor(destUri, "wt")
                ?: return@withContext Result.failure(Exception("Unable to open destination file for writing."))

            srcPfd.use { inPfd ->
                destPfd.use { outPfd ->
                    val loadParams = android.graphics.pdf.LoadParams.Builder()
                        .setPassword(password)
                        .build()

                    PdfRenderer(inPfd, loadParams).use { renderer ->
                        renderer.write(outPfd, true)
                    }
                }
            }
            Result.success(Unit)
        } catch (e: SecurityException) {
            Result.failure(IllegalArgumentException("Incorrect password. Please verify and try again."))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    suspend fun protectPdf(
        context: Context,
        source: PdfDocumentSource,
        password: String,
        destUri: Uri,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (password.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Password cannot be empty."))
        }

        try {
            val srcPfd = source.openFileDescriptor(context)
                ?: return@withContext Result.failure(Exception("Unable to read source PDF file."))

            val unencryptedBytes: ByteArray = srcPfd.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val totalPages = renderer.pageCount
                    if (totalPages <= 0) {
                        return@withContext Result.failure(Exception("Source PDF has no pages."))
                    }

                    val pdfDocument = PdfDocument()
                    try {
                        for (i in 0 until totalPages) {
                            renderer.openPage(i).use { page ->
                                val pw = page.width
                                val ph = page.height
                                val scale = 1.5f
                                val rw = (pw * scale).toInt()
                                val rh = (ph * scale).toInt()

                                val bitmap = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                                bitmap.eraseColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                                val pageInfo = PdfDocument.PageInfo.Builder(pw, ph, i + 1).create()
                                val docPage = pdfDocument.startPage(pageInfo)
                                docPage.canvas.drawBitmap(bitmap, null, Rect(0, 0, pw, ph), null)
                                pdfDocument.finishPage(docPage)

                                bitmap.recycle()
                            }
                            onProgress(i + 1, totalPages)
                        }

                        val baos = ByteArrayOutputStream()
                        pdfDocument.writeTo(baos)
                        baos.toByteArray()
                    } finally {
                        pdfDocument.close()
                    }
                }
            }

            // Encrypt the standardized PDF using ISO 32000-1 Standard 128-bit Encryption
            val encryptedBytes = encryptPdfBytes(unencryptedBytes, password)

            context.contentResolver.openOutputStream(destUri, "wt")?.use { os ->
                os.write(encryptedBytes)
                os.flush()
            } ?: return@withContext Result.failure(Exception("Unable to write to destination."))

            Result.success(Unit)
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    private fun encryptPdfBytes(pdfBytes: ByteArray, password: String): ByteArray {
        val fileId = MessageDigest.getInstance("MD5").digest("KOALA_SECURE_ID_${System.currentTimeMillis()}".toByteArray())
        val oVal = computeOEntry(password, password)
        val pVal = -1052
        val encKey = computeEncryptionKey(password, oVal, pVal, fileId)
        val uVal = computeUEntry(encKey, fileId)

        val objPattern = Pattern.compile("(\\d+)\\s+(\\d+)\\s+obj(.*?)endobj", Pattern.DOTALL)
        val streamPattern = Pattern.compile("stream\r?\n(.*?)\r?\nendstream", Pattern.DOTALL)
        val content = String(pdfBytes, Charsets.ISO_8859_1)
        val matcher = objPattern.matcher(content)

        val rootMatcher = Pattern.compile("/Root\\s+(\\d+\\s+\\d+\\s+R)").matcher(content)
        val rootRef = if (rootMatcher.find()) rootMatcher.group(1) ?: "1 0 R" else "1 0 R"

        data class EncObj(val num: Int, val gen: Int, val body: String)
        val objects = mutableListOf<EncObj>()
        var maxId = 0

        while (matcher.find()) {
            val num = matcher.group(1)?.toIntOrNull() ?: continue
            val gen = matcher.group(2)?.toIntOrNull() ?: 0
            var body = matcher.group(3) ?: ""
            if (num > maxId) maxId = num

            val sMatcher = streamPattern.matcher(body)
            if (sMatcher.find()) {
                val rawStream = sMatcher.group(1)?.toByteArray(Charsets.ISO_8859_1) ?: byteArrayOf()
                val objKey = getObjectKey(encKey, num, gen)
                val encStream = rc4(objKey, rawStream)
                val encStreamString = String(encStream, Charsets.ISO_8859_1)
                val newStreamBlock = "stream\n$encStreamString\nendstream"
                body = body.substring(0, sMatcher.start()) + newStreamBlock + body.substring(sMatcher.end())
            }
            objects.add(EncObj(num, gen, body))
        }

        val encryptId = maxId + 1
        val oHex = oVal.joinToString("") { "%02X".format(it) }
        val uHex = uVal.joinToString("") { "%02X".format(it) }
        val encBody = "<< /Filter /Standard /V 2 /R 3 /Length 128 /P $pVal /O <$oHex> /U <$uHex> >>\n"
        objects.add(EncObj(encryptId, 0, encBody))

        val output = ByteArrayOutputStream()
        output.write("%PDF-1.4\n".toByteArray(Charsets.US_ASCII))

        val offsets = mutableMapOf<Int, Int>()
        for (obj in objects.sortedBy { it.num }) {
            offsets[obj.num] = output.size()
            val header = "${obj.num} ${obj.gen} obj\n"
            output.write(header.toByteArray(Charsets.US_ASCII))
            output.write(obj.body.trim().toByteArray(Charsets.ISO_8859_1))
            output.write("\nendobj\n".toByteArray(Charsets.US_ASCII))
        }

        val xrefOffset = output.size()
        val totalCount = encryptId + 1
        output.write("xref\n0 $totalCount\n0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        for (i in 1 until totalCount) {
            val off = offsets[i] ?: 0
            output.write("%010d 00000 n \n".format(off).toByteArray(Charsets.US_ASCII))
        }

        val idHex = fileId.joinToString("") { "%02X".format(it) }
        val trailer = "trailer\n<< /Size $totalCount /Root $rootRef /Encrypt $encryptId 0 R /ID [<$idHex> <$idHex>] >>\nstartxref\n$xrefOffset\n%%EOF\n"
        output.write(trailer.toByteArray(Charsets.US_ASCII))

        return output.toByteArray()
    }

    private fun rc4(key: ByteArray, data: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val temp = s[i]
            s[i] = s[j]
            s[j] = temp
        }
        var i = 0
        j = 0
        val out = ByteArray(data.size)
        for (k in data.indices) {
            i = (i + 1) and 0xFF
            j = (j + s[i]) and 0xFF
            val temp = s[i]
            s[i] = s[j]
            s[j] = temp
            val t = (s[i] + s[j]) and 0xFF
            out[k] = (data[k].toInt() xor s[t]).toByte()
        }
        return out
    }

    private fun computeOEntry(ownerPwd: String, userPwd: String): ByteArray {
        val pwdBytes = (ownerPwd.toByteArray(Charsets.ISO_8859_1) + PADDING).take(32).toByteArray()
        val md = MessageDigest.getInstance("MD5")
        var m = md.digest(pwdBytes)
        for (i in 0 until 50) {
            m = md.digest(m.take(16).toByteArray())
        }
        val key = m.take(16).toByteArray()
        val userPadded = (userPwd.toByteArray(Charsets.ISO_8859_1) + PADDING).take(32).toByteArray()
        var res = rc4(key, userPadded)
        for (step in 1..19) {
            val stepKey = ByteArray(16) { idx -> (key[idx].toInt() xor step).toByte() }
            res = rc4(stepKey, res)
        }
        return res
    }

    private fun computeEncryptionKey(password: String, oVal: ByteArray, pVal: Int, fileId: ByteArray): ByteArray {
        val pwdBytes = (password.toByteArray(Charsets.ISO_8859_1) + PADDING).take(32).toByteArray()
        val md = MessageDigest.getInstance("MD5")
        md.update(pwdBytes)
        md.update(oVal)
        val pBytes = byteArrayOf(
            (pVal and 0xFF).toByte(),
            ((pVal shr 8) and 0xFF).toByte(),
            ((pVal shr 16) and 0xFF).toByte(),
            ((pVal shr 24) and 0xFF).toByte()
        )
        md.update(pBytes)
        md.update(fileId)
        var digest = md.digest()
        for (i in 0 until 50) {
            digest = md.digest(digest.take(16).toByteArray())
        }
        return digest.take(16).toByteArray()
    }

    private fun computeUEntry(encKey: ByteArray, fileId: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("MD5")
        md.update(PADDING)
        md.update(fileId)
        val first16 = md.digest()
        var res = rc4(encKey, first16)
        for (step in 1..19) {
            val stepKey = ByteArray(16) { idx -> (encKey[idx].toInt() xor step).toByte() }
            res = rc4(stepKey, res)
        }
        return res + ByteArray(16)
    }

    private fun getObjectKey(encKey: ByteArray, objNum: Int, genNum: Int): ByteArray {
        val md = MessageDigest.getInstance("MD5")
        md.update(encKey)
        md.update(byteArrayOf(
            (objNum and 0xFF).toByte(),
            ((objNum shr 8) and 0xFF).toByte(),
            ((objNum shr 16) and 0xFF).toByte(),
            (genNum and 0xFF).toByte(),
            ((genNum shr 8) and 0xFF).toByte()
        ))
        return md.digest().take(16).toByteArray()
    }
}
