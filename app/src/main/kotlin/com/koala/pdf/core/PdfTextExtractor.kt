package com.koala.pdf.core

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.util.regex.Pattern
import java.util.zip.Inflater

object PdfTextExtractor {

    private val STREAM_PATTERN = Pattern.compile("stream[\r\n]+(.*?)[\r\n]+endstream", Pattern.DOTALL)
    private val TJ_PATTERN = Pattern.compile("\\(((?:[^()\\\\]|\\\\.)*)\\)\\s*(?:Tj|'|\")")
    private val TJ_ARRAY_PATTERN = Pattern.compile("\\[(.*?)\\]\\s*TJ")
    private val STRING_IN_ARRAY_PATTERN = Pattern.compile("\\(((?:[^()\\\\]|\\\\.)*)\\)")

    suspend fun extractTextFromPage(
        page: PdfRenderer.Page?,
        pageIndex: Int,
        source: PdfDocumentSource,
        context: Context
    ): String = withContext(Dispatchers.IO) {
        // 1. Try Android 15+ (API 35+) native text extraction first
        if (Build.VERSION.SDK_INT >= 35 && page != null) {
            try {
                val textContents = page.textContents
                if (!textContents.isNullOrEmpty()) {
                    val sb = StringBuilder()
                    for (content in textContents) {
                        val text = content.text?.trim()
                        if (!text.isNullOrEmpty()) {
                            sb.append(text).append("\n")
                        }
                    }
                    val nativeResult = sb.toString().trim()
                    if (nativeResult.isNotEmpty()) {
                        return@withContext nativeResult
                    }
                }
            } catch (e: Throwable) {
                // Fall back to stream extraction if vendor implementation has issues
            }
        }

        // 2. Stream-based fallback extraction (pure zero-dependency parser)
        try {
            source.openFileDescriptor(context)?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val bytes = fis.readBytes()
                    val streams = extractStreams(bytes)
                    if (pageIndex in streams.indices) {
                        val pageStream = streams[pageIndex]
                        val parsed = parseStreamText(pageStream)
                        if (parsed.isNotBlank()) {
                            return@withContext parsed
                        }
                    } else if (streams.isNotEmpty()) {
                        // Fallback: if single unified stream or index mismatch
                        val sb = StringBuilder()
                        for (s in streams) {
                            val t = parseStreamText(s)
                            if (t.isNotBlank()) sb.append(t).append("\n\n")
                        }
                        if (sb.isNotBlank()) {
                            return@withContext sb.toString().trim()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        "No selectable text found on this page."
    }

    private fun extractStreams(bytes: ByteArray): List<ByteArray> {
        val streamList = mutableListOf<ByteArray>()
        val text = String(bytes, Charsets.ISO_8859_1)
        val matcher = STREAM_PATTERN.matcher(text)

        while (matcher.find()) {
            val start = matcher.start(1)
            val end = matcher.end(1)
            if (start in bytes.indices && end <= bytes.size && start < end) {
                val streamBytes = bytes.copyOfRange(start, end)
                streamList.add(streamBytes)
            }
        }
        return streamList
    }

    private fun parseStreamText(streamBytes: ByteArray): String {
        val decompressed = tryDecompress(streamBytes)
        val content = String(decompressed, Charsets.ISO_8859_1)

        val lines = mutableListOf<String>()

        // Match (string) Tj or ' or "
        val tjMatcher = TJ_PATTERN.matcher(content)
        while (tjMatcher.find()) {
            val raw = tjMatcher.group(1) ?: continue
            val decoded = decodePdfString(raw)
            if (decoded.isNotBlank()) {
                lines.add(decoded)
            }
        }

        // Match [(str1) 120 (str2)] TJ
        val arrayMatcher = TJ_ARRAY_PATTERN.matcher(content)
        while (arrayMatcher.find()) {
            val arrayBody = arrayMatcher.group(1) ?: continue
            val strMatcher = STRING_IN_ARRAY_PATTERN.matcher(arrayBody)
            val lineSb = StringBuilder()
            while (strMatcher.find()) {
                val part = strMatcher.group(1) ?: continue
                lineSb.append(decodePdfString(part))
            }
            val res = lineSb.toString().trim()
            if (res.isNotBlank()) {
                lines.add(res)
            }
        }

        return lines.joinToString("\n").trim()
    }

    private fun tryDecompress(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val output = ByteArrayOutputStream(data.size * 2)
        val buffer = ByteArray(4096)

        return try {
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) break
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } catch (e: Exception) {
            data // Return original if not compressed
        } finally {
            inflater.end()
        }
    }

    private fun decodePdfString(raw: String): String {
        return raw.replace("\\(", "(")
            .replace("\\)", ")")
            .replace("\\\\", "\\")
            .replace("\\r", "\r")
            .replace("\\n", "\n")
            .replace("\\t", "\t")
    }
}
