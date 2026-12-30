package app.capgo.pdfviewer

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfiumCore
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import android.util.Base64

internal object PdfViewerHelpers {
    /** 96 MB of ARGB_8888 pixels, just under the platform's drawing limit. */
    private const val MAX_PAGE_BITMAP_PIXELS = 24.0 * 1024 * 1024

    fun inferSourceType(source: String, sourceType: String?): String {
        if (!sourceType.isNullOrBlank()) {
            return sourceType
        }
        val trimmed = source.trim()
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            return "base64"
        }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return "url"
        }
        if (!trimmed.contains("://") && looksLikeBase64(trimmed)) {
            return "base64"
        }
        return "file"
    }

    fun pageIndex(fromOneBased: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 0
        val clamped = fromOneBased.coerceIn(1, pageCount)
        return clamped - 1
    }

    /**
     * How much of a system bar / cutout inset (px, from the window edge) still overlaps a view whose edge
     * sits [viewOffsetFromEdge] px from that same window edge. Never negative.
     */
    fun insetOverlap(inset: Int, viewOffsetFromEdge: Int): Int = (inset - viewOffsetFromEdge).coerceAtLeast(0)

    /**
     * The reading position in layout-independent terms: the page at the top of the viewport and how far
     * (0..1 of that page's height) the viewport top sits into it. Used to keep the same spot when the page
     * size changes (rotation, fold / unfold, zoom).
     */
    fun scrollAnchor(pageOffsets: FloatArray, pageHeights: FloatArray, scrollY: Float): Pair<Int, Float> {
        if (pageOffsets.isEmpty() || pageOffsets.size != pageHeights.size) return 0 to 0f
        var index = 0
        for (i in pageOffsets.indices) {
            if (pageOffsets[i] <= scrollY) index = i else break
        }
        val height = pageHeights[index]
        val fraction = if (height > 0f) ((scrollY - pageOffsets[index]) / height).coerceIn(0f, 1f) else 0f
        return index to fraction
    }

    /**
     * Page step for a fling in single-page mode, along its dominant axis: `1` (next) for a swipe left or up,
     * `-1` (previous) for a swipe right or down, `0` when there is no direction.
     */
    fun pageSwipeStep(velocityX: Float, velocityY: Float): Int {
        val velocity = if (kotlin.math.abs(velocityX) >= kotlin.math.abs(velocityY)) velocityX else velocityY
        return when {
            velocity < 0f -> 1
            velocity > 0f -> -1
            else -> 0
        }
    }

    /**
     * Bitmap size for a page laid out at [width] x [height] px. Large zoomed pages are rendered smaller (and
     * scaled up when drawn) because Android refuses to draw bitmaps over about 100 MB.
     */
    fun renderSize(width: Float, height: Float): Pair<Int, Int> {
        val pixels = width.toDouble() * height.toDouble()
        val down = if (pixels > MAX_PAGE_BITMAP_PIXELS) kotlin.math.sqrt(MAX_PAGE_BITMAP_PIXELS / pixels) else 1.0
        return (width * down).toInt().coerceAtLeast(1) to (height * down).toInt().coerceAtLeast(1)
    }

    /** Inverse of [scrollAnchor] for a new layout. */
    fun scrollForAnchor(pageOffsets: FloatArray, pageHeights: FloatArray, index: Int, fraction: Float): Float {
        if (pageOffsets.isEmpty() || pageOffsets.size != pageHeights.size) return 0f
        val clamped = index.coerceIn(0, pageOffsets.size - 1)
        return pageOffsets[clamped] + pageHeights[clamped] * fraction.coerceIn(0f, 1f)
    }

    /**
     * Whether the page's layout viewport (CSS `innerWidth` converted to px) already matches the WebView's
     * width, i.e. the page has reflowed for the current WebView size. An unknown (0) viewport counts as settled.
     */
    fun viewportMatches(viewportWidthPx: Int, webViewWidthPx: Int, tolerancePx: Int): Boolean {
        if (viewportWidthPx <= 0 || webViewWidthPx <= 0) return true
        return kotlin.math.abs(viewportWidthPx - webViewWidthPx) <= tolerancePx
    }

    fun oneBasedPage(fromIndex: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 1
        val clamped = fromIndex.coerceIn(0, pageCount - 1)
        return clamped + 1
    }

    private fun looksLikeBase64(value: String): Boolean {
        val compact = value.replace("\\s".toRegex(), "")
        if (compact.length <= 32) return false
        return compact.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
    }
}

class PdfViewer(private val context: Context) {
    private val pdfium = PdfiumCore(context)

    fun getPluginVersion(): String = "native"

    fun openDocument(
        source: String,
        sourceType: String,
        headers: Map<String, String>?,
        password: String?,
    ): PdfDocument = openDocument(source, sourceType, headers, password, PdfLoadCancellation())

    internal fun openDocument(
        source: String,
        sourceType: String,
        headers: Map<String, String>?,
        password: String?,
        cancellation: PdfLoadCancellation,
    ): PdfDocument {
        return when (sourceType) {
            "url" -> withDownload(source, headers, context.cacheDir, cancellation) { openFile(it, password) }
            "base64" -> pdfium.newDocument(decodeBase64(source), password)
            else -> openFile(resolveFile(source), password)
        }
    }

    private fun openFile(file: File, password: String?): PdfDocument {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            // The returned document owns the descriptor and closes it.
            return pdfium.newDocument(pfd, password)
        } catch (error: Throwable) {
            pfd.close()
            throw error
        }
    }

    private fun decodeBase64(source: String): ByteArray {
        val payload = if (source.startsWith("data:", ignoreCase = true)) {
            source.substringAfter(',')
        } else {
            source
        }.replace("\\s".toRegex(), "")
        return Base64.decode(payload, Base64.DEFAULT)
    }

    private fun resolveFile(source: String): File {
        if (source.startsWith("file:", ignoreCase = true)) {
            val path = Uri.parse(source).path ?: throw IllegalArgumentException("Invalid file URL")
            return File(path)
        }
        return File(source)
    }

    internal companion object {
        /**
         * Downloads [urlString] to a unique temp file and passes it to [open]. The file is always deleted before
         * this returns: a descriptor opened by [open] keeps the content readable, so nothing is left to clean up
         * when the document closes or the app is killed.
         */
        fun <T> withDownload(
            urlString: String,
            headers: Map<String, String>?,
            cacheDir: File,
            cancellation: PdfLoadCancellation,
            open: (File) -> T,
        ): T {
            val file = File.createTempFile("capgo-pdf-", ".pdf", cacheDir)
            try {
                download(urlString, headers, file, cancellation)
                return open(file)
            } finally {
                file.delete()
            }
        }

        private fun download(
            urlString: String,
            headers: Map<String, String>?,
            file: File,
            cancellation: PdfLoadCancellation,
        ) {
            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 30_000
                readTimeout = 30_000
                headers?.forEach { (key, value) -> setRequestProperty(key, value) }
            }
            cancellation.track(connection)
            try {
                cancellation.throwIfCancelled()
                connection.connect()
                // Disconnecting does nothing until the connection is open.
                cancellation.throwIfCancelled()
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Failed to download PDF ($code)")
                }
                connection.inputStream.use { input ->
                    FileOutputStream(file).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            cancellation.throwIfCancelled()
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            } finally {
                cancellation.track(null)
                connection.disconnect()
            }
        }
    }
}

/** Opens a PDF for a native surface; replaced in unit tests, where Pdfium is not available. */
internal fun interface PdfOpener {
    fun open(
        context: Context?,
        source: String,
        sourceType: String,
        headers: Map<String, String>?,
        password: String?,
        cancellation: PdfLoadCancellation,
    ): PdfDocument

    companion object {
        val default = PdfOpener { context, source, sourceType, headers, password, cancellation ->
            val appContext = checkNotNull(context) { "No application context" }
            PdfViewer(appContext).openDocument(source, sourceType, headers, password, cancellation)
        }
    }
}
