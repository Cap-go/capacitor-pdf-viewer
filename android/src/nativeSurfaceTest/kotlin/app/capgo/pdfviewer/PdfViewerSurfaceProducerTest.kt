package app.capgo.pdfviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfViewerSurfaceProducerTest {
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
}
