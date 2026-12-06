package app.capgo.pdfviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfViewerHelpersTest {
    @Test
    fun inferSourceType_url() {
        assertEquals("url", PdfViewerHelpers.inferSourceType("https://example.com/a.pdf", null))
    }

    @Test
    fun inferSourceType_base64DataUri() {
        assertEquals(
            "base64",
            PdfViewerHelpers.inferSourceType("data:application/pdf;base64,AAA", null),
        )
    }

    @Test
    fun inferSourceType_explicitWins() {
        assertEquals("file", PdfViewerHelpers.inferSourceType("https://example.com/a.pdf", "file"))
    }

    @Test
    fun inferSourceType_path() {
        assertEquals("file", PdfViewerHelpers.inferSourceType("/tmp/doc.pdf", null))
    }

    @Test
    fun pageIndex_clamping() {
        assertEquals(0, PdfViewerHelpers.pageIndex(1, 5))
        assertEquals(4, PdfViewerHelpers.pageIndex(5, 5))
        assertEquals(0, PdfViewerHelpers.pageIndex(0, 5))
        assertEquals(4, PdfViewerHelpers.pageIndex(99, 5))
    }

    @Test
    fun insetOverlap_edgeToEdgeContainerGetsFullInset() {
        assertEquals(96, PdfViewerHelpers.insetOverlap(96, 0))
    }

    @Test
    fun insetOverlap_containerBelowStatusBarGetsNone() {
        assertEquals(0, PdfViewerHelpers.insetOverlap(96, 96))
        assertEquals(0, PdfViewerHelpers.insetOverlap(96, 140))
    }

    @Test
    fun insetOverlap_partialOverlap() {
        assertEquals(40, PdfViewerHelpers.insetOverlap(96, 56))
    }

    @Test
    fun oneBasedPage() {
        assertEquals(1, PdfViewerHelpers.oneBasedPage(0, 3))
        assertEquals(3, PdfViewerHelpers.oneBasedPage(2, 3))
    }

    @Test
    fun parseArgbHex_rrggbb() {
        assertEquals(0xFF1A2B3C.toInt(), PdfViewerHelpers.parseArgbHex("#1a2b3c"))
    }

    @Test
    fun parseArgbHex_aarrggbb() {
        assertEquals(0x80112233.toInt(), PdfViewerHelpers.parseArgbHex("#80112233"))
    }

    @Test
    fun parseArgbHex_invalid() {
        assertEquals(null, PdfViewerHelpers.parseArgbHex("not-a-color"))
        assertEquals(null, PdfViewerHelpers.parseArgbHex("#12345"))
        assertEquals(null, PdfViewerHelpers.parseArgbHex(null))
    }

    @Test
    fun formatArgbHex_e2eColors() {
        assertEquals("#ff224466", PdfViewerHelpers.formatArgbHex(0xFF224466.toInt()))
        assertEquals("#ff335577", PdfViewerHelpers.formatArgbHex(0xFF335577.toInt()))
    }

    @Test
    fun formatArgbHex_roundtrip_rrggbb() {
        val parsed = PdfViewerHelpers.parseArgbHex("#335577")!!
        assertEquals("#ff335577", PdfViewerHelpers.formatArgbHex(parsed))
    }
}
