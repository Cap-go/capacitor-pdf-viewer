package app.capgo.pdfviewer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import app.capgo.nativesurface.core.NativeViewProvider
import io.legere.pdfiumandroid.PdfDocument
import java.util.concurrent.ConcurrentHashMap

/**
 * Mode B NativeViewProvider (`pdf-viewer-view`) hosting a real [PdfViewerView]
 * via `@capgo/capacitor-native-surface`.
 */
class PdfViewerNativeViewProvider internal constructor(private val opener: PdfOpener) : NativeViewProvider {
    companion object {
        @JvmStatic
        val shared = PdfViewerNativeViewProvider(PdfOpener.default)
    }

    override val viewType: String = "pdf-viewer-view"

    /** A mounted view and its single load. Only touched on the main thread, except for the load itself. */
    private class ActiveEntry(val view: PdfViewerView) {
        val load = PdfLoadCancellation()
        var document: PdfDocument? = null

        fun dispose() {
            load.cancel()
            view.release()
            closeQuietly(document)
            document = null
        }
    }

    private val activeEntries = ConcurrentHashMap<String, ActiveEntry>()

    override fun createView(context: Context, surfaceId: String, options: Map<String, String>): View {
        val pdfView = PdfViewerView(context).apply { maxZoom = PdfViewerSurfaceProducer.MAX_ZOOM }
        val entry = ActiveEntry(pdfView)
        activeEntries.put(surfaceId, entry)?.dispose()

        val source = options["source"]
        if (!source.isNullOrBlank()) {
            loadIntoEntry(context.applicationContext, entry, source, options)
        }
        return pdfView
    }

    override fun destroyView(surfaceId: String, view: View) {
        val entry = activeEntries[surfaceId]
        if (entry != null && entry.view === view) {
            activeEntries.remove(surfaceId, entry)
            entry.dispose()
        } else if (view is PdfViewerView) {
            // Already replaced by a remount of the same surfaceId, which must stay alive.
            view.release()
        }
    }

    fun viewer(surfaceId: String): PdfViewerView? = activeEntries[surfaceId]?.view

    private fun loadIntoEntry(
        appContext: Context,
        entry: ActiveEntry,
        source: String,
        options: Map<String, String>,
    ) {
        val sourceType = PdfViewerHelpers.inferSourceType(source, options["sourceType"])
        val headers = PdfViewerSurfaceProducer.parseHeaders(options["headers"])
        val password = options["password"]
        val continuous = (options["scrollMode"] ?: "continuous") != "single"
        val initialPage = options["page"]?.toIntOrNull() ?: 1
        val initialZoom = (options["zoom"] ?: options["scale"])?.toFloatOrNull()

        Thread({
            try {
                val opened = opener.open(appContext, source, sourceType, headers, password, entry.load)
                Handler(Looper.getMainLooper()).post {
                    if (entry.load.isCancelled) {
                        closeQuietly(opened)
                        return@post
                    }
                    entry.document = opened
                    try {
                        entry.view.bind(opened, continuous, initialPage)
                    } catch (_: Throwable) {
                        // Pdfium throws on a page it cannot load; leave the view mounted and empty.
                        entry.document = null
                        entry.view.release()
                        closeQuietly(opened)
                        return@post
                    }
                    if (initialZoom != null && initialZoom.isFinite() && initialZoom > 0f) {
                        entry.view.setZoom(initialZoom)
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

private fun closeQuietly(document: PdfDocument?) {
    try {
        document?.close()
    } catch (_: Throwable) {
    }
}
