package app.capgo.pdfviewer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import app.capgo.nativesurface.core.NativeViewProvider
import io.legere.pdfiumandroid.PdfDocument
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Mode B NativeViewProvider (`pdf-viewer-view`) hosting a real [PdfViewerView]
 * via `@capgo/capacitor-native-surface`.
 */
class PdfViewerNativeViewProvider private constructor() : NativeViewProvider {
    companion object {
        @JvmStatic
        val shared = PdfViewerNativeViewProvider()
    }

    override val viewType: String = "pdf-viewer-view"

    private class ActiveEntry(
        val view: PdfViewerView,
        val generation: AtomicLong = AtomicLong(0),
        @Volatile var document: PdfDocument? = null,
    )

    private val activeEntries = ConcurrentHashMap<String, ActiveEntry>()

    override fun createView(context: Context, surfaceId: String, options: Map<String, String>): View {
        val pdfView = PdfViewerView(context).apply { maxZoom = PdfViewerSurfaceProducer.MAX_ZOOM }
        val entry = ActiveEntry(pdfView)
        activeEntries.put(surfaceId, entry)?.let { previous ->
            previous.generation.incrementAndGet()
            previous.view.release()
            previous.document?.close()
            previous.document = null
        }

        val source = options["source"]
        if (!source.isNullOrBlank()) {
            loadIntoEntry(context.applicationContext, surfaceId, entry, options)
        }
        return pdfView
    }

    override fun destroyView(surfaceId: String, view: View) {
        val entry = activeEntries.remove(surfaceId)
        if (entry != null) {
            entry.generation.incrementAndGet()
            entry.view.release()
            try {
                entry.document?.close()
            } catch (_: Throwable) {
            }
            entry.document = null
        } else if (view is PdfViewerView) {
            view.release()
        }
    }

    fun viewer(surfaceId: String): PdfViewerView? = activeEntries[surfaceId]?.view

    private fun loadIntoEntry(
        appContext: Context,
        surfaceId: String,
        entry: ActiveEntry,
        options: Map<String, String>,
    ) {
        val source = options["source"] ?: return
        val sourceType = PdfViewerHelpers.inferSourceType(source, options["sourceType"])
        val headers = PdfViewerSurfaceProducer.parseHeaders(options["headers"])
        val password = options["password"]
        val continuous = (options["scrollMode"] ?: "continuous") != "single"
        val initialPage = options["page"]?.toIntOrNull() ?: 1
        val initialZoom = (options["zoom"] ?: options["scale"])?.toFloatOrNull()
        val generation = entry.generation.incrementAndGet()

        Thread({
            try {
                val loader = PdfViewer(appContext)
                val opened = loader.openDocument(source, sourceType, headers, password)
                Handler(Looper.getMainLooper()).post {
                    if (activeEntries[surfaceId] !== entry || entry.generation.get() != generation) {
                        opened.close()
                        return@post
                    }
                    val previous = entry.document
                    entry.document = opened
                    entry.view.bind(opened, continuous, initialPage)
                    if (initialZoom != null && initialZoom.isFinite() && initialZoom > 0f) {
                        entry.view.setZoom(initialZoom)
                    }
                    try {
                        previous?.close()
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
                // Leave view mounted and empty if initial source fails to open
            }
        }, "CapgoPdfViewer-NativeViewLoad").apply {
            isDaemon = true
            start()
        }
    }
}
