package com.koala.pdf

import com.koala.pdf.core.LegacyPdfEncryptor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyPdfEncryptorTest {

    @Test
    fun rc4MatchesStandardVectorAndRoundTrips() {
        val key = "Key".toByteArray()
        val plaintext = "Plaintext".toByteArray()
        val encrypted = LegacyPdfEncryptor.rc4(key, plaintext)
        assertEquals("BBF316E8D940AF0AD3", encrypted.toHex())
        assertArrayEquals(plaintext, LegacyPdfEncryptor.rc4(key, encrypted))
    }

    @Test
    fun validatesLegacyPasswordEncodingAndLength() {
        assertTrue(runCatching { LegacyPdfEncryptor.validatePassword("") }.isFailure)
        assertTrue(runCatching { LegacyPdfEncryptor.validatePassword("a".repeat(33)) }.isFailure)
        assertTrue(runCatching { LegacyPdfEncryptor.validatePassword("password✓") }.isFailure)
        assertArrayEquals(
            "pässwörd".toByteArray(Charsets.ISO_8859_1),
            LegacyPdfEncryptor.validatePassword("pässwörd")
        )
    }

    @Test
    fun encryptsLiteralHexAndStreamDataAndWritesValidXrefOffsets() {
        val encrypted = LegacyPdfEncryptor.encrypt(
            samplePdf("HELLO_SECRET_DATA"),
            password = "test",
            fileId = ByteArray(16) { it.toByte() }
        )
        val output = encrypted.toString(Charsets.ISO_8859_1)

        assertFalse(output.contains("HELLO_SECRET_DATA"))
        assertFalse(output.contains("Secret \\(Title\\)"))
        assertFalse(output.contains("536563726574"))
        assertTrue(output.contains("/Title <"))
        assertTrue(output.contains("/Filter /Standard /V 2 /R 3 /Length 128"))
        assertTrue(output.contains("/Root 1 0 R"))
        assertTrue(output.contains("/Info 5 0 R"))
        assertTrue(output.contains("/Encrypt 8 0 R"))
        assertTrue(output.contains("000102030405060708090A0B0C0D0E0F"))
        assertXrefOffsetsAreCorrect(output, encryptionId = 8, presentObjects = setOf(1, 2, 4, 5, 7, 8))
    }

    @Test
    fun ignoresObjectLikeBytesInsideLengthDelimitedStreams() {
        val streamData = "endobj\n99 0 obj\nHELLO"
        assertEquals(21, streamData.toByteArray().size)
        val encrypted = LegacyPdfEncryptor.encrypt(
            samplePdf(streamData),
            password = "test",
            fileId = ByteArray(16) { 0x42 }
        )
        val output = encrypted.toString(Charsets.ISO_8859_1)
        assertFalse(output.contains("99 0 obj"))
        assertTrue(output.contains("/Encrypt 8 0 R"))
        assertXrefOffsetsAreCorrect(output, encryptionId = 8, presentObjects = setOf(1, 2, 4, 5, 7, 8))
    }

    private fun samplePdf(streamData: String): ByteArray {
        val streamLength = streamData.toByteArray(Charsets.ISO_8859_1).size
        return """
            |%PDF-1.4
            |1 0 obj
            |<< /Type /Catalog /Pages 2 0 R /Title (Secret \(Title\)) >>
            |endobj
            |2 0 obj
            |<< /Type /Pages /Kids [4 0 R] /Count 1 >>
            |endobj
            |4 0 obj
            |<< /Type /Page /Parent 2 0 R /Contents 7 0 R >>
            |endobj
            |7 0 obj
            |<< /Length $streamLength >>
            |stream
            |$streamData
            |endstream
            |endobj
            |5 0 obj
            |<< /Title <536563726574> >>
            |endobj
            |trailer
            |<< /Root 1 0 R /Info 5 0 R >>
            |%%EOF
            |
        """.trimMargin().toByteArray(Charsets.ISO_8859_1)
    }

    private fun assertXrefOffsetsAreCorrect(output: String, encryptionId: Int, presentObjects: Set<Int>) {
        val startXref = Regex("startxref\\n(\\d+)").find(output)!!.groupValues[1].toInt()
        assertEquals("xref", output.substring(startXref, startXref + 4))
        val lines = output.substring(startXref).lines()
        assertEquals("0 ${encryptionId + 1}", lines[1])
        for (number in 1..encryptionId) {
            val entry = lines[number + 2]
            if (number in presentObjects) {
                assertTrue(entry.endsWith(" n "))
                val offset = entry.substring(0, 10).trim().toInt()
                val generation = entry.substring(11, 16).trim().toInt()
                val header = "$number $generation obj"
                assertTrue(output.regionMatches(offset, header, 0, header.length))
            } else {
                assertTrue(entry.endsWith(" f "))
            }
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }
}
