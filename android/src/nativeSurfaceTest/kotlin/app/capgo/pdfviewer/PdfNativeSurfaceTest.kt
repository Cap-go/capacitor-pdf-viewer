package app.capgo.pdfviewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import app.capgo.nativesurface.core.NativeSurfaceConfig
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PdfNativeSurfaceTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    /** Opens fake documents by source; a source listed in [held] only opens once its latch is released. */
    private class FakeOpener(
        private val documents: Map<String, PdfDocument>,
        private val held: Map<String, CountDownLatch> = emptyMap(),
    ) : PdfOpener {
        val loads = ConcurrentHashMap<String, PdfLoadCancellation>()

        override fun open(
            context: Context?,
            source: String,
            sourceType: String,
            headers: Map<String, String>?,
            password: String?,
            cancellation: PdfLoadCancellation,
        ): PdfDocument {
            loads[source] = cancellation
            held[source]?.await()
            return documents.getValue(source)
        }
    }

    private fun fakeDocument(pages: Int = 3): PdfDocument {
        val page = mock(PdfPage::class.java)
        `when`(page.getPageWidthPoint()).thenReturn(500)
        `when`(page.getPageHeightPoint()).thenReturn(1000)
        val document = mock(PdfDocument::class.java)
        `when`(document.getPageCount()).thenReturn(pages)
        `when`(document.openPage(anyInt())).thenReturn(page)
        return document
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("timed out: $message", System.nanoTime() < deadline)
            Thread.sleep(5)
        }
    }

    private fun options(source: String) = mapOf("source" to source, "sourceType" to "file")

    private fun View.layoutAt(width: Int, height: Int) = layout(0, 0, width, height)

    private fun View.tap(x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            onTouchEvent(event)
            event.recycle()
        }
    }

    @Test
    fun initialPageIsAppliedWhenLayoutComesAfterBind() {
        val laidOutFirst = PdfViewerView(context).apply {
            layoutAt(500, 800)
            bind(fakeDocument(), continuous = true, initialPage = 3)
        }
        val boundFirst = PdfViewerView(context).apply {
            bind(fakeDocument(), continuous = true, initialPage = 3)
            layoutAt(500, 800)
        }
        assertTrue(laidOutFirst.contentScrollY() >= 2000f)
        assertEquals(laidOutFirst.contentScrollY(), boundFirst.contentScrollY(), 0.01f)
        assertEquals(3, boundFirst.currentOneBasedPage())
    }

    @Test
    fun rebindingBeforeLayoutUsesTheNewDocument() {
        val view = PdfViewerView(context)
        view.layoutAt(500, 800)
        view.bind(fakeDocument(pages = 3), continuous = true, initialPage = 1)
        view.layoutAt(0, 0)
        view.bind(fakeDocument(pages = 3), continuous = true, initialPage = 2)
        view.layoutAt(500, 800)
        assertTrue(view.contentScrollY() >= 1000f)
        assertEquals(2, view.currentOneBasedPage())
    }

    @Test
    fun destroyingAReplacedViewKeepsItsReplacement() {
        val first = fakeDocument()
        val second = fakeDocument()
        val provider = PdfViewerNativeViewProvider(FakeOpener(mapOf("/a.pdf" to first, "/b.pdf" to second)))

        val firstView = provider.createView(context, "remount", options("/a.pdf")) as PdfViewerView
        firstView.layoutAt(500, 800)
        waitUntil("first document") { firstView.isBound() }
        val secondView = provider.createView(context, "remount", options("/b.pdf")) as PdfViewerView
        verify(first).close()
        waitUntil("second document") { secondView.isBound() }

        provider.destroyView("remount", firstView)
        assertSame(secondView, provider.viewer("remount"))
        assertTrue(secondView.isBound())
        verify(second, never()).close()

        provider.destroyView("remount", secondView)
        assertNull(provider.viewer("remount"))
        assertFalse(secondView.isBound())
        verify(second).close()
    }

    @Test
    fun destroyingAViewCancelsItsLoadAndClosesALateDocument() {
        val document = fakeDocument()
        val release = CountDownLatch(1)
        val opener = FakeOpener(mapOf("/a.pdf" to document), mapOf("/a.pdf" to release))
        val provider = PdfViewerNativeViewProvider(opener)

        val view = provider.createView(context, "late", options("/a.pdf")) as PdfViewerView
        waitUntil("load start") { opener.loads.containsKey("/a.pdf") }
        provider.destroyView("late", view)
        assertTrue(opener.loads.getValue("/a.pdf").isCancelled)

        release.countDown()
        waitUntil("late document closed") { runCatching { verify(document).close() }.isSuccess }
        assertFalse(view.isBound())
    }

    @Test
    fun anUnloadablePageLeavesTheViewEmptyAndClosesTheDocument() {
        val document = fakeDocument()
        `when`(document.openPage(1)).thenThrow(IllegalStateException("cannot load page"))
        val provider = PdfViewerNativeViewProvider(FakeOpener(mapOf("/a.pdf" to document)))

        val view = provider.createView(context, "broken", options("/a.pdf") + ("zoom" to "2")) as PdfViewerView
        view.layoutAt(500, 800)
        waitUntil("broken document closed") { runCatching { verify(document).close() }.isSuccess }
        assertFalse(view.isBound())
        assertEquals(1f, view.currentZoom(), 0f)
        assertSame(view, provider.viewer("broken"))

        provider.destroyView("broken", view)
        verify(document).close()
    }

    @Test
    fun tappingASinglePageViewThatFailedToBindDoesNothing() {
        val document = fakeDocument()
        `when`(document.openPage(0)).thenThrow(IllegalStateException("cannot load page"))
        val provider = PdfViewerNativeViewProvider(FakeOpener(mapOf("/a.pdf" to document)))

        val view =
            provider.createView(context, "broken", options("/a.pdf") + ("scrollMode" to "single")) as PdfViewerView
        view.layoutAt(500, 800)
        waitUntil("broken document closed") { runCatching { verify(document).close() }.isSuccess }
        assertFalse(view.isBound())

        view.tap(100f, 100f)

        provider.destroyView("broken", view)
    }

    @Test
    fun producerIsNotReadyWhileAReplacementLoads() {
        val first = fakeDocument()
        val second = fakeDocument(pages = 7)
        val third = fakeDocument()
        val releaseSecond = CountDownLatch(1)
        val releaseThird = CountDownLatch(1)
        val opener = FakeOpener(
            mapOf("/a.pdf" to first, "/b.pdf" to second, "/c.pdf" to third),
            mapOf("/b.pdf" to releaseSecond, "/c.pdf" to releaseThird),
        )
        val producer = PdfViewerSurfaceProducer(context, opener)
        fun state(key: String) = producer.handleCommand("getState", emptyMap())?.get(key)
        assertEquals(false, state("ready"))
        assertEquals(false, state("loading"))

        producer.handleCommand("load", options("/a.pdf"))
        waitUntil("first document") { state("ready") == true }

        producer.handleCommand("load", options("/b.pdf"))
        assertEquals(true, state("loaded"))
        assertEquals(true, state("loading"))
        assertEquals(false, state("ready"))
        releaseSecond.countDown()
        waitUntil("replacement") { state("ready") == true }
        assertEquals(7, state("pageCount"))
        verify(first).close()

        producer.handleCommand("load", options("/c.pdf"))
        waitUntil("third load start") { opener.loads.containsKey("/c.pdf") }
        producer.stop()
        assertTrue(opener.loads.getValue("/c.pdf").isCancelled)
        assertEquals(false, state("loading"))
        releaseThird.countDown()
        waitUntil("late document closed") { runCatching { verify(third).close() }.isSuccess }
        assertEquals(false, state("ready"))
    }

    @Test
    fun nonFiniteInitialZoomFallsBackToOneAndKeepsRendering() {
        val surface = mock(Surface::class.java)
        `when`(surface.isValid).thenReturn(true)
        `when`(surface.lockHardwareCanvas()).thenAnswer {
            Canvas(Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888))
        }
        for (key in listOf("zoom", "scale")) {
            for (value in listOf("NaN", "Infinity", "-Infinity")) {
                val producer = PdfViewerSurfaceProducer(context, FakeOpener(mapOf("/a.pdf" to fakeDocument())))
                fun state(name: String) = producer.handleCommand("getState", emptyMap())?.get(name)
                val frames = AtomicInteger()
                val config = NativeSurfaceConfig("zoom", options = options("/a.pdf") + (key to value))
                try {
                    producer.start(config, surface) { frames.incrementAndGet() }
                    waitUntil("document with $key=$value") { state("ready") == true }
                    assertEquals("$key=$value", 1.0, state("zoom"))
                    // The page badge is drawn once the document is loaded. A crash there ends the render thread.
                    val framesWhenReady = frames.get()
                    waitUntil("page frames with $key=$value") {
                        producer.handleCommand("redraw", emptyMap())
                        frames.get() >= framesWhenReady + 2
                    }

                    assertEquals(false, producer.handleCommand("setZoom", mapOf(key to value))?.get("ok"))
                    assertEquals("$key=$value", 1.0, state("zoom"))
                } finally {
                    producer.stop()
                }
            }
        }
    }
}
