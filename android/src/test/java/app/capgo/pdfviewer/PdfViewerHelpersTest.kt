package app.capgo.pdfviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun scrollAnchor_keepsPageAndFractionAcrossRelayout() {
        // Narrow (folded) layout: 3 pages of 1000px with an 8px gap.
        val narrowOffsets = floatArrayOf(0f, 1008f, 2016f)
        val narrowHeights = floatArrayOf(1000f, 1000f, 1000f)
        val (index, fraction) = PdfViewerHelpers.scrollAnchor(narrowOffsets, narrowHeights, 1508f)
        assertEquals(1, index)
        assertEquals(0.5f, fraction, 0.0001f)

        // Wide (unfolded) layout: the same pages are twice as tall.
        val wideOffsets = floatArrayOf(0f, 2008f, 4016f)
        val wideHeights = floatArrayOf(2000f, 2000f, 2000f)
        assertEquals(3008f, PdfViewerHelpers.scrollForAnchor(wideOffsets, wideHeights, index, fraction), 0.0001f)
    }

    @Test
    fun scrollAnchor_handlesTopGapAndEmptyLayouts() {
        val offsets = floatArrayOf(0f, 1008f)
        val heights = floatArrayOf(1000f, 1000f)
        // Inside the gap after page 1: clamp to the end of page 1.
        assertEquals(0 to 1f, PdfViewerHelpers.scrollAnchor(offsets, heights, 1004f))
        assertEquals(0 to 0f, PdfViewerHelpers.scrollAnchor(offsets, heights, 0f))
        assertEquals(0 to 0f, PdfViewerHelpers.scrollAnchor(FloatArray(0), FloatArray(0), 50f))
        assertEquals(0f, PdfViewerHelpers.scrollForAnchor(FloatArray(0), FloatArray(0), 2, 0.5f), 0f)
        // Out-of-range page index is clamped to the last page.
        assertEquals(1508f, PdfViewerHelpers.scrollForAnchor(offsets, heights, 9, 0.5f), 0.0001f)
    }

    @Test
    fun viewportMatches_detectsStaleReflow() {
        // Folded 1080px WebView still reporting the unfolded 2076px viewport: not settled yet.
        assertEquals(false, PdfViewerHelpers.viewportMatches(2076, 1080, 6))
        assertEquals(true, PdfViewerHelpers.viewportMatches(1078, 1080, 6))
        // Unknown sizes never block the update.
        assertEquals(true, PdfViewerHelpers.viewportMatches(0, 1080, 6))
        assertEquals(true, PdfViewerHelpers.viewportMatches(1080, 0, 6))
    }

    @Test
    fun resolveBaseColor_prefersConfiguredColor() {
        val configured = 0xFF002444.toInt()
        assertEquals(configured, PdfToBackCompositor.resolveBaseColor(configured, null))
        // No configuration and no colour background: WebView's own white default.
        assertEquals(android.graphics.Color.WHITE, PdfToBackCompositor.resolveBaseColor(null, null))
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
    fun pageSwipeStep_followsDominantAxis() {
        assertEquals(1, PdfViewerHelpers.pageSwipeStep(-900f, 200f))
        assertEquals(-1, PdfViewerHelpers.pageSwipeStep(900f, -200f))
        assertEquals(1, PdfViewerHelpers.pageSwipeStep(100f, -900f))
        assertEquals(-1, PdfViewerHelpers.pageSwipeStep(-100f, 900f))
        assertEquals(0, PdfViewerHelpers.pageSwipeStep(0f, 0f))
    }

    @Test
    fun renderSize_capsOnlyOversizedPages() {
        assertEquals(1080 to 1527, PdfViewerHelpers.renderSize(1080f, 1527f))
        // 1080px wide A4 page at 6x zoom.
        val (w, h) = PdfViewerHelpers.renderSize(6480f, 9165f)
        assertTrue(w.toLong() * h * 4 < 100L * 1024 * 1024)
        assertEquals(6480f / 9165f, w.toFloat() / h, 0.001f)
        assertEquals(1 to 1, PdfViewerHelpers.renderSize(0f, 0f))
    }

    @Test
    fun surfaceProducer_identifiersAndCommands() {
        val producer = PdfViewerSurfaceProducer(null)
        assertEquals("pdf-viewer", producer.producerType)
        assertEquals("pdf-viewer-view", PdfViewerNativeViewProvider.shared.viewType)
        assertEquals(0.5f, PdfViewerSurfaceProducer.clampZoom(0.1f), 0.0001f)
        assertEquals(6.0f, PdfViewerSurfaceProducer.clampZoom(12.0f), 0.0001f)

        val zoomRes = producer.handleCommand("setZoom", mapOf("zoom" to "2.5"))
        assertEquals(true, zoomRes?.get("ok"))
        assertEquals(2.5, zoomRes?.get("zoom") as Double, 0.0001)

        val missingSource = producer.handleCommand("load", emptyMap())
        assertEquals(false, missingSource?.get("ok"))

        val state = producer.handleCommand("getState", emptyMap())
        assertEquals(true, state?.get("ok"))
        assertEquals(1, state?.get("page"))
        assertEquals(0, state?.get("pageCount"))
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
