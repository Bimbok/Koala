package com.koala.pdf.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.regex.Pattern

/**
 * ISO 32000-1 revision-3 security handler used by Koala's existing lightweight protection feature.
 * RC4/MD5 is legacy encryption and must not be presented as modern AES-grade security.
 */
internal object LegacyPdfEncryptor {
    private val PADDING = byteArrayOf(
        0x28.toByte(), 0xBF.toByte(), 0x4E.toByte(), 0x5E.toByte(), 0x4E.toByte(), 0x75.toByte(), 0x8A.toByte(), 0x41.toByte(),
        0x64.toByte(), 0x00.toByte(), 0x4E.toByte(), 0x56.toByte(), 0xFF.toByte(), 0xFA.toByte(), 0x01.toByte(), 0x08.toByte(),
        0x2E.toByte(), 0x2E.toByte(), 0x00.toByte(), 0xB6.toByte(), 0xD0.toByte(), 0x68.toByte(), 0x3E.toByte(), 0x80.toByte(),
        0x2F.toByte(), 0x0C.toByte(), 0xA9.toByte(), 0xFE.toByte(), 0x64.toByte(), 0x53.toByte(), 0x69.toByte(), 0x7A.toByte()
    )
    private val OBJECT_HEADER = Pattern.compile("(\\d+)\\s+(\\d+)\\s+obj\\b")
    private val ROOT_REFERENCE = Pattern.compile("/Root\\s+(\\d+\\s+\\d+\\s+R)")
    private val INFO_REFERENCE = Pattern.compile("/Info\\s+(\\d+\\s+\\d+\\s+R)")
    private val STREAM_LENGTH = Pattern.compile("/Length\\s+(\\d+)\\b")

    fun validatePassword(password: String): ByteArray {
        require(password.isNotEmpty()) { "Password cannot be empty." }
        require(password.all { it.code <= 0xFF }) {
            "Password characters must be compatible with ISO-8859-1."
        }
        val bytes = password.toByteArray(Charsets.ISO_8859_1)
        require(bytes.size <= 32) { "Password must be at most 32 bytes." }
        return bytes
    }

    fun encrypt(
        pdfBytes: ByteArray,
        password: String,
        fileId: ByteArray = ByteArray(16).also(SecureRandom()::nextBytes)
    ): ByteArray {
        require(fileId.size == 16) { "PDF file ID must contain 16 bytes." }
        val passwordBytes = validatePassword(password)
        val ownerValue = computeOwnerEntry(passwordBytes, passwordBytes)
        val permissions = -1052
        val encryptionKey = computeEncryptionKey(passwordBytes, ownerValue, permissions, fileId)
        val userValue = computeUserEntry(encryptionKey, fileId)
        val content = String(pdfBytes, Charsets.ISO_8859_1)
        val rootMatcher = ROOT_REFERENCE.matcher(content)
        if (!rootMatcher.find()) throw IOException("PDF catalog reference is missing.")
        val rootReference = rootMatcher.group(1) ?: throw IOException("Invalid PDF catalog reference.")
        val infoReference = INFO_REFERENCE.matcher(content).let { if (it.find()) it.group(1) else null }

        val objects = readObjects(pdfBytes, content)
        if (objects.isEmpty()) throw IOException("PDF contains no indirect objects.")
        val maximumId = objects.maxOf { it.number }
        val encryptionId = maximumId + 1
        objects.forEach { obj ->
            obj.body = encryptObjectBody(obj.body, objectKey(encryptionKey, obj.number, obj.generation))
        }
        objects += PdfIndirectObject(
            encryptionId,
            0,
            ("<< /Filter /Standard /V 2 /R 3 /Length 128 /P $permissions " +
                "/O <${ownerValue.toHex()}> /U <${userValue.toHex()}> >>\n").toBytes()
        )
        return writeEncryptedPdf(objects, rootReference, infoReference, fileId, encryptionId)
    }

    internal fun rc4(key: ByteArray, data: ByteArray): ByteArray {
        require(key.isNotEmpty()) { "RC4 key cannot be empty." }
        val state = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + state[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val temporary = state[i]
            state[i] = state[j]
            state[j] = temporary
        }
        var i = 0
        j = 0
        return ByteArray(data.size) { index ->
            i = (i + 1) and 0xFF
            j = (j + state[i]) and 0xFF
            val temporary = state[i]
            state[i] = state[j]
            state[j] = temporary
            val value = (state[i] + state[j]) and 0xFF
            (data[index].toInt() xor state[value]).toByte()
        }
    }

    private data class PdfIndirectObject(
        val number: Int,
        val generation: Int,
        var body: ByteArray
    )

    private fun readObjects(pdfBytes: ByteArray, content: String): MutableList<PdfIndirectObject> {
        val objects = mutableListOf<PdfIndirectObject>()
        var searchFrom = 0
        while (searchFrom < content.length) {
            val matcher = OBJECT_HEADER.matcher(content).apply { region(searchFrom, content.length) }
            if (!matcher.find()) break
            val number = matcher.group(1)?.toIntOrNull() ?: throw IOException("Invalid PDF object number.")
            val generation = matcher.group(2)?.toIntOrNull() ?: 0
            val bodyStart = matcher.end()
            val bodyEnd = findObjectEnd(pdfBytes, bodyStart)
            objects += PdfIndirectObject(number, generation, pdfBytes.copyOfRange(bodyStart, bodyEnd))
            searchFrom = bodyEnd + "endobj".length
        }
        return objects
    }

    private fun findObjectEnd(bytes: ByteArray, start: Int): Int {
        var index = start
        while (index < bytes.size) {
            when {
                bytes.at(index, '%'.code) -> index = skipComment(bytes, index)
                bytes.at(index, '('.code) -> index = parseLiteralString(bytes, index).endIndex
                bytes.at(index, '<'.code) && bytes.at(index + 1, '<'.code) -> index += 2
                bytes.at(index, '<'.code) -> {
                    index = parseHexString(bytes, index).endIndex
                }
                bytes.keywordAt(index, "stream") -> {
                    val stream = locateStream(bytes, index, start)
                    index = stream.afterEndStream
                }
                bytes.keywordAt(index, "endobj") -> return index
                else -> index++
            }
        }
        throw IOException("Unterminated PDF indirect object.")
    }

    private fun encryptObjectBody(body: ByteArray, key: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(body.size)
        var index = 0
        var copyFrom = 0
        while (index < body.size) {
            when {
                body.at(index, '%'.code) -> index = skipComment(body, index)
                body.at(index, '('.code) -> {
                    val string = parseLiteralString(body, index)
                    output.write(body, copyFrom, index - copyFrom)
                    output.writeEncryptedString(key, string.value)
                    index = string.endIndex
                    copyFrom = index
                }
                body.at(index, '<'.code) && body.at(index + 1, '<'.code) -> index += 2
                body.at(index, '<'.code) -> {
                    val string = parseHexString(body, index)
                    output.write(body, copyFrom, index - copyFrom)
                    output.writeEncryptedString(key, string.value)
                    index = string.endIndex
                    copyFrom = index
                }
                body.keywordAt(index, "stream") -> {
                    val stream = locateStream(body, index)
                    output.write(body, copyFrom, stream.dataStart - copyFrom)
                    output.write(rc4(key, body.copyOfRange(stream.dataStart, stream.dataEnd)))
                    index = stream.dataEnd
                    copyFrom = index
                }
                else -> index++
            }
        }
        output.write(body, copyFrom, body.size - copyFrom)
        return output.toByteArray()
    }

    private data class ParsedString(val value: ByteArray, val endIndex: Int)

    private fun parseLiteralString(bytes: ByteArray, start: Int): ParsedString {
        val value = ByteArrayOutputStream()
        var depth = 1
        var index = start + 1
        while (index < bytes.size) {
            when (val current = bytes[index].toInt() and 0xFF) {
                '\\'.code -> index = readLiteralEscape(bytes, index, value)
                '('.code -> {
                    depth++
                    value.write(current)
                    index++
                }
                ')'.code -> {
                    depth--
                    if (depth == 0) return ParsedString(value.toByteArray(), index + 1)
                    value.write(current)
                    index++
                }
                else -> {
                    value.write(current)
                    index++
                }
            }
        }
        throw IOException("Unterminated PDF literal string.")
    }

    private fun readLiteralEscape(bytes: ByteArray, slashIndex: Int, output: ByteArrayOutputStream): Int {
        if (slashIndex + 1 >= bytes.size) throw IOException("Invalid PDF string escape.")
        val escapedIndex = slashIndex + 1
        return when (val escaped = bytes[escapedIndex].toInt() and 0xFF) {
            'n'.code -> { output.write('\n'.code); escapedIndex + 1 }
            'r'.code -> { output.write('\r'.code); escapedIndex + 1 }
            't'.code -> { output.write('\t'.code); escapedIndex + 1 }
            'b'.code -> { output.write(8); escapedIndex + 1 }
            'f'.code -> { output.write(12); escapedIndex + 1 }
            '('.code, ')'.code, '\\'.code -> { output.write(escaped); escapedIndex + 1 }
            '\n'.code -> escapedIndex + 1
            '\r'.code -> {
                if (bytes.at(escapedIndex + 1, '\n'.code)) escapedIndex + 2 else escapedIndex + 1
            }
            in '0'.code..'7'.code -> {
                var value = 0
                var index = escapedIndex
                var digits = 0
                while (index < bytes.size && digits < 3 && bytes[index].toInt() in '0'.code..'7'.code) {
                    value = value * 8 + (bytes[index].toInt() - '0'.code)
                    index++
                    digits++
                }
                output.write(value and 0xFF)
                index
            }
            else -> { output.write(escaped); escapedIndex + 1 }
        }
    }

    private fun parseHexString(bytes: ByteArray, start: Int): ParsedString {
        val value = ByteArrayOutputStream()
        var highNibble = -1
        var index = start + 1
        while (index < bytes.size) {
            val current = bytes[index].toInt() and 0xFF
            if (current == '>'.code) {
                if (highNibble >= 0) value.write(highNibble shl 4)
                return ParsedString(value.toByteArray(), index + 1)
            }
            val nibble = current.hexNibble()
            if (nibble >= 0) {
                if (highNibble < 0) highNibble = nibble
                else {
                    value.write((highNibble shl 4) or nibble)
                    highNibble = -1
                }
            } else if (!current.isPdfWhitespace()) {
                throw IOException("Invalid PDF hexadecimal string.")
            }
            index++
        }
        throw IOException("Unterminated PDF hexadecimal string.")
    }

    private data class StreamLocation(
        val dataStart: Int,
        val dataEnd: Int,
        val afterEndStream: Int
    )

    private fun locateStream(bytes: ByteArray, streamIndex: Int, dictionaryStart: Int = 0): StreamLocation {
        var dataStart = streamIndex + "stream".length
        dataStart = when {
            bytes.at(dataStart, '\r'.code) && bytes.at(dataStart + 1, '\n'.code) -> dataStart + 2
            bytes.at(dataStart, '\n'.code) || bytes.at(dataStart, '\r'.code) -> dataStart + 1
            else -> throw IOException("PDF stream keyword is not followed by an end-of-line marker.")
        }

        val dictionary = String(bytes, dictionaryStart, streamIndex - dictionaryStart, Charsets.ISO_8859_1)
        val lengthMatcher = STREAM_LENGTH.matcher(dictionary)
        var declaredLength: Int? = null
        while (lengthMatcher.find()) declaredLength = lengthMatcher.group(1)?.toIntOrNull()
        if (declaredLength != null) {
            val dataEnd = dataStart + declaredLength
            if (dataEnd < 0 || dataEnd > bytes.size) throw IOException("Invalid PDF stream length.")
            var marker = dataEnd
            if (bytes.at(marker, '\r'.code) && bytes.at(marker + 1, '\n'.code)) marker += 2
            else if (bytes.at(marker, '\n'.code) || bytes.at(marker, '\r'.code)) marker++
            if (!bytes.keywordAt(marker, "endstream")) {
                throw IOException("PDF stream length does not match its end marker.")
            }
            return StreamLocation(dataStart, dataEnd, marker + "endstream".length)
        }

        // Android's PdfDocument normally writes direct lengths. Retain a bounded compatibility
        // fallback for other generated input instead of silently producing an unencrypted stream.
        val marker = bytes.findKeyword("endstream", dataStart)
        var dataEnd = marker
        if (dataEnd > dataStart && bytes.at(dataEnd - 1, '\n'.code)) dataEnd--
        if (dataEnd > dataStart && bytes.at(dataEnd - 1, '\r'.code)) dataEnd--
        return StreamLocation(dataStart, dataEnd, marker + "endstream".length)
    }

    private fun writeEncryptedPdf(
        objects: List<PdfIndirectObject>,
        rootReference: String,
        infoReference: String?,
        fileId: ByteArray,
        encryptionId: Int
    ): ByteArray {
        val output = ByteArrayOutputStream()
        output.write("%PDF-1.4\n%âãÏÓ\n".toBytes())
        val entries = mutableMapOf<Int, Pair<Int, Int>>()
        objects.sortedBy { it.number }.forEach { obj ->
            require(obj.number > 0 && entries[obj.number] == null) { "Duplicate PDF object ${obj.number}." }
            entries[obj.number] = output.size() to obj.generation
            output.write("${obj.number} ${obj.generation} obj".toBytes())
            output.write(obj.body)
            output.write("\nendobj\n".toBytes())
        }

        val xrefOffset = output.size()
        val totalCount = encryptionId + 1
        output.write("xref\n0 $totalCount\n0000000000 65535 f \n".toBytes())
        for (number in 1 until totalCount) {
            val entry = entries[number]
            if (entry == null) {
                output.write("0000000000 00000 f \n".toBytes())
            } else {
                output.write("%010d %05d n \n".format(entry.first, entry.second).toBytes())
            }
        }
        val info = infoReference?.let { " /Info $it" }.orEmpty()
        output.write(
            ("trailer\n<< /Size $totalCount /Root $rootReference$info /Encrypt $encryptionId 0 R " +
                "/ID [<${fileId.toHex()}> <${fileId.toHex()}>] >>\n" +
                "startxref\n$xrefOffset\n%%EOF\n").toBytes()
        )
        return output.toByteArray()
    }

    private fun computeOwnerEntry(ownerPassword: ByteArray, userPassword: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        var hash = digest.digest(padPassword(ownerPassword))
        repeat(50) { hash = digest.digest(hash.copyOf(16)) }
        val key = hash.copyOf(16)
        var result = rc4(key, padPassword(userPassword))
        for (step in 1..19) {
            val stepKey = ByteArray(16) { (key[it].toInt() xor step).toByte() }
            result = rc4(stepKey, result)
        }
        return result
    }

    private fun computeEncryptionKey(
        password: ByteArray,
        ownerValue: ByteArray,
        permissions: Int,
        fileId: ByteArray
    ): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        digest.update(padPassword(password))
        digest.update(ownerValue)
        digest.update(
            byteArrayOf(
                (permissions and 0xFF).toByte(),
                ((permissions shr 8) and 0xFF).toByte(),
                ((permissions shr 16) and 0xFF).toByte(),
                ((permissions shr 24) and 0xFF).toByte()
            )
        )
        digest.update(fileId)
        var hash = digest.digest()
        repeat(50) { hash = digest.digest(hash.copyOf(16)) }
        return hash.copyOf(16)
    }

    private fun computeUserEntry(encryptionKey: ByteArray, fileId: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        digest.update(PADDING)
        digest.update(fileId)
        var result = rc4(encryptionKey, digest.digest())
        for (step in 1..19) {
            val stepKey = ByteArray(16) { (encryptionKey[it].toInt() xor step).toByte() }
            result = rc4(stepKey, result)
        }
        return result + ByteArray(16)
    }

    private fun objectKey(encryptionKey: ByteArray, objectNumber: Int, generation: Int): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        digest.update(encryptionKey)
        digest.update(
            byteArrayOf(
                (objectNumber and 0xFF).toByte(),
                ((objectNumber shr 8) and 0xFF).toByte(),
                ((objectNumber shr 16) and 0xFF).toByte(),
                (generation and 0xFF).toByte(),
                ((generation shr 8) and 0xFF).toByte()
            )
        )
        return digest.digest().copyOf(16)
    }

    private fun padPassword(password: ByteArray): ByteArray =
        (password + PADDING).copyOf(32)

    private fun ByteArrayOutputStream.writeEncryptedString(key: ByteArray, value: ByteArray) {
        write("<${rc4(key, value).toHex()}>".toBytes())
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }

    private fun String.toBytes(): ByteArray = toByteArray(Charsets.ISO_8859_1)

    private fun ByteArray.at(index: Int, expected: Int): Boolean =
        index in indices && (this[index].toInt() and 0xFF) == expected

    private fun ByteArray.keywordAt(index: Int, keyword: String): Boolean {
        if (index < 0 || index + keyword.length > size) return false
        if (index > 0 && !this[index - 1].toInt().isPdfDelimiter()) return false
        keyword.forEachIndexed { offset, character ->
            if (!at(index + offset, character.code)) return false
        }
        val after = index + keyword.length
        return after == size || this[after].toInt().isPdfDelimiter()
    }

    private fun ByteArray.findKeyword(keyword: String, start: Int): Int {
        var index = start
        while (index < size) {
            if (keywordAt(index, keyword)) return index
            index++
        }
        throw IOException("PDF stream end marker is missing.")
    }

    private fun skipComment(bytes: ByteArray, start: Int): Int {
        var index = start
        while (index < bytes.size && !bytes.at(index, '\n'.code) && !bytes.at(index, '\r'.code)) index++
        return index
    }

    private fun Int.isPdfDelimiter(): Boolean = when (this) {
        0, 9, 10, 12, 13, 32,
        '('.code, ')'.code, '<'.code, '>'.code, '['.code, ']'.code,
        '{'.code, '}'.code, '/'.code, '%'.code -> true
        else -> false
    }

    private fun Int.isPdfWhitespace(): Boolean = this == 0 || this == 9 || this == 10 ||
        this == 12 || this == 13 || this == 32

    private fun Int.hexNibble(): Int = when (this) {
        in '0'.code..'9'.code -> this - '0'.code
        in 'a'.code..'f'.code -> this - 'a'.code + 10
        in 'A'.code..'F'.code -> this - 'A'.code + 10
        else -> -1
    }
}
