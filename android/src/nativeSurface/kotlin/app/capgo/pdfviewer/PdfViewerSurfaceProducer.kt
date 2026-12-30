package app.capgo.pdfviewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Base64
import android.view.Surface
import app.capgo.nativesurface.core.NativeSurfaceConfig
import app.capgo.nativesurface.core.NativeSurfaceManager
import app.capgo.nativesurface.core.NativeSurfaceProducer
import app.capgo.nativesurface.core.SurfaceInputEvent
import app.capgo.nativesurface.core.SurfaceWire
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfiumCore
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mode A NativeSurface producer (`pdf-viewer`) rendering PDF pages via Pdfium
 * (which, unlike `PdfRenderer`, opens encrypted files on every supported API level) directly onto the hardware MediaCodec [Surface]
 * with interactive pan drag, pinch-to-zoom, page navigation, dynamic loading, and idle heartbeats.
 */
class PdfViewerSurfaceProducer(
    private val appContext: Context? = NativeSurfaceManager.getApplicationContext(),
) : NativeSurfaceProducer {
    override val producerType: String = "pdf-viewer"

    private val running = AtomicBoolean(false)
    private val dirty = AtomicBoolean(true)
    private val loadGeneration = AtomicLong(0)
    private val stateLock = Any()

    private var renderThread: Thread? = null
    private var viewportWidth = 640f
    private var viewportHeight = 480f

    private var pdfDocument: PdfDocument? = null
    private var ownedTempFile: File? = null
    private var pageCount = 0
    private var currentPageIndex = 0
    private var currentPagePointWidth = 0f
    private var currentPagePointHeight = 0f
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var statusMessage = "No PDF loaded"

    private var cachedBitmap: Bitmap? = null
    private var cachedPageIndex = -1
    private var cachedRenderScale = 0f

    private val activeFingers = HashSet<Int>()
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var didMoveGesture = false
    private var lastPinchScale = 1f

    override fun start(config: NativeSurfaceConfig, inputSurface: Surface, onFrameSubmitted: () -> Unit) {
        stop()
        synchronized(stateLock) {
            viewportWidth = config.alignedWidth.toFloat()
            viewportHeight = config.alignedHeight.toFloat()
            val initialZoom = (config.options["zoom"] ?: config.options["scale"])?.toFloatOrNull()
            zoom = clampZoom(initialZoom ?: 1f)
            panX = 0f
            panY = 0f
            currentPageIndex = 0
            pageCount = 0
            statusMessage = "No PDF loaded"
        }

        val initialSource = config.options["source"]
        if (!initialSource.isNullOrBlank()) {
            loadDocumentAsync(config.options)
        }

        running.set(true)
        dirty.set(true)

        val frameIntervalMs = (1000L / config.fps.coerceIn(1, 60)).coerceAtLeast(16L)
        renderThread = Thread({
            var lastPushMs = 0L
            while (running.get() && inputSurface.isValid) {
                val now = SystemClock.elapsedRealtime()
                val heartbeat = now - lastPushMs >= HEARTBEAT_INTERVAL_MS
                if (dirty.getAndSet(false) || heartbeat) {
                    if (drawToSurface(inputSurface)) {
                        lastPushMs = now
                        onFrameSubmitted()
                    }
                }
                try {
                    Thread.sleep(frameIntervalMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "CapgoPdfViewer-SurfaceRender").apply {
            isDaemon = true
            start()
        }
    }

    override fun stop() {
        running.set(false)
        loadGeneration.incrementAndGet()
        try {
            renderThread?.interrupt()
            renderThread?.join(400)
        } catch (_: Throwable) {
        }
        renderThread = null
        synchronized(stateLock) {
            closeDocumentLocked()
            activeFingers.clear()
        }
    }

    override fun handleInput(event: SurfaceInputEvent) {
        synchronized(stateLock) {
            val px = event.x * viewportWidth
            val py = event.y * viewportHeight
            val midX = viewportWidth * 0.5f
            val midY = viewportHeight * 0.5f

            when (event.type) {
                SurfaceWire.INPUT_POINTER_DOWN -> {
                    activeFingers.add(event.pointerId)
                    downX = px
                    downY = py
                    lastX = px
                    lastY = py
                    didMoveGesture = activeFingers.size > 1
                    lastPinchScale = 1f
                }
                SurfaceWire.INPUT_POINTER_MOVE -> {
                    if (activeFingers.size != 1 || lastPinchScale != 1f) return
                    if (!didMoveGesture && hypot((px - downX).toDouble(), (py - downY).toDouble()) < 4.0) {
                        return
                    }
                    didMoveGesture = true
                    panX += px - lastX
                    panY += py - lastY
                    clampPanLocked()
                    lastX = px
                    lastY = py
                    dirty.set(true)
                }
                SurfaceWire.INPUT_PINCH -> {
                    val factor = max(0.01f, event.param1)
                    val ratio = factor / max(0.01f, lastPinchScale)
                    val oldZoom = zoom
                    val newZoom = clampZoom(oldZoom * ratio)
                    val scaleRatio = newZoom / max(0.01f, oldZoom)
                    val relX = px - midX
                    val relY = py - midY
                    panX = relX - (relX - panX) * scaleRatio
                    panY = relY - (relY - panY) * scaleRatio
                    zoom = newZoom
                    clampPanLocked()
                    lastPinchScale = factor
                    didMoveGesture = true
                    dirty.set(true)
                }
                SurfaceWire.INPUT_POINTER_UP, SurfaceWire.INPUT_POINTER_CANCEL -> {
                    activeFingers.remove(event.pointerId)
                    if (activeFingers.isEmpty()) {
                        lastPinchScale = 1f
                    }
                }
                SurfaceWire.INPUT_RESIZE -> {
                    // The Android encoder surface keeps the size it was started with, and pointer
                    // coordinates are normalized, so the viewport must keep matching that canvas.
                    dirty.set(true)
                }
            }
        }
    }

    override fun handleCommand(command: String, payload: Map<String, String>): Map<String, Any>? {
        return when (command) {
            "setPage", "goToPage" -> synchronized(stateLock) {
                val requested = payload["page"]?.toIntOrNull() ?: 1
                if (pageCount > 0) {
                    currentPageIndex = PdfViewerHelpers.pageIndex(requested, pageCount)
                    panX = 0f
                    panY = 0f
                    invalidatePageCacheLocked()
                    dirty.set(true)
                }
                mapOf(
                    "ok" to true,
                    "page" to currentOneBasedPageLocked(),
                    "pageCount" to pageCount,
                )
            }
            "nextPage" -> synchronized(stateLock) {
                if (pageCount > 0 && currentPageIndex + 1 < pageCount) {
                    currentPageIndex += 1
                    panX = 0f
                    panY = 0f
                    invalidatePageCacheLocked()
                    dirty.set(true)
                }
                mapOf(
                    "ok" to true,
                    "page" to currentOneBasedPageLocked(),
                    "pageCount" to pageCount,
                )
            }
            "prevPage", "previousPage" -> synchronized(stateLock) {
                if (pageCount > 0 && currentPageIndex > 0) {
                    currentPageIndex -= 1
                    panX = 0f
                    panY = 0f
                    invalidatePageCacheLocked()
                    dirty.set(true)
                }
                mapOf(
                    "ok" to true,
                    "page" to currentOneBasedPageLocked(),
                    "pageCount" to pageCount,
                )
            }
            "setZoom" -> synchronized(stateLock) {
                val parsed = (payload["zoom"] ?: payload["scale"])?.toFloatOrNull()
                if (parsed == null || !parsed.isFinite()) {
                    mapOf("ok" to false, "error" to "zoom is required")
                } else {
                    zoom = clampZoom(parsed)
                    clampPanLocked()
                    dirty.set(true)
                    mapOf("ok" to true, "zoom" to zoom.toDouble())
                }
            }
            "load" -> {
                val source = payload["source"]
                if (source.isNullOrBlank()) {
                    mapOf("ok" to false, "error" to "source is required")
                } else {
                    loadDocumentAsync(payload)
                    mapOf("ok" to true, "loading" to true)
                }
            }
            "getState" -> synchronized(stateLock) {
                mapOf(
                    "ok" to true,
                    "page" to currentOneBasedPageLocked(),
                    "pageCount" to pageCount,
                    "zoom" to zoom.toDouble(),
                    "loaded" to (pdfDocument != null),
                    "status" to statusMessage,
                )
            }
            "redraw" -> {
                dirty.set(true)
                mapOf("ok" to true)
            }
            else -> mapOf("ok" to false, "error" to "Unknown command '$command'")
        }
    }

    private fun loadDocumentAsync(options: Map<String, String>) {
        val source = options["source"] ?: return
        if (source.isBlank()) return
        val sourceType = PdfViewerHelpers.inferSourceType(source, options["sourceType"])
        val headers = parseHeaders(options["headers"])
        val password = options["password"]
        val requestedPage = options["page"]?.toIntOrNull() ?: 1
        val requestedZoom = (options["zoom"] ?: options["scale"])?.toFloatOrNull()

        val generation = loadGeneration.incrementAndGet()
        synchronized(stateLock) {
            statusMessage = "Loading PDF…"
            dirty.set(true)
        }

        Thread({
            var opened: PdfDocument? = null
            var tempFile: File? = null
            try {
                val resolved = resolvePdfFile(source, sourceType, headers)
                val file = resolved.first
                tempFile = resolved.second
                opened = openDocument(file, password)
                val openedPageCount = opened.getPageCount()

                synchronized(stateLock) {
                    if (generation != loadGeneration.get()) {
                        safeClose(opened, tempFile)
                        return@Thread
                    }
                    closeDocumentLocked()
                    pdfDocument = opened
                    ownedTempFile = tempFile
                    pageCount = openedPageCount
                    currentPageIndex = PdfViewerHelpers.pageIndex(requestedPage, pageCount)
                    if (requestedZoom != null && requestedZoom.isFinite()) {
                        zoom = clampZoom(requestedZoom)
                    }
                    panX = 0f
                    panY = 0f
                    statusMessage = ""
                    invalidatePageCacheLocked()
                    dirty.set(true)
                }
            } catch (error: Throwable) {
                safeClose(opened, tempFile)
                synchronized(stateLock) {
                    if (generation != loadGeneration.get()) return@Thread
                    closeDocumentLocked()
                    statusMessage = error.message ?: "Failed to load PDF"
                    dirty.set(true)
                }
            }
        }, "CapgoPdfViewer-SurfaceLoad").apply {
            isDaemon = true
            start()
        }
    }

    private fun drawToSurface(surface: Surface): Boolean {
        val canvas = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                surface.lockHardwareCanvas()
            } else {
                surface.lockCanvas(null)
            }
        } catch (_: Throwable) {
            try {
                surface.lockCanvas(null)
            } catch (_: Throwable) {
                null
            }
        } ?: return false

        try {
            synchronized(stateLock) {
                drawLocked(canvas)
            }
        } finally {
            try {
                surface.unlockCanvasAndPost(canvas)
            } catch (_: Throwable) {
                return false
            }
        }
        return true
    }

    private fun drawLocked(canvas: Canvas) {
        val width = viewportWidth
        val height = viewportHeight
        canvas.drawColor(Color.rgb(24, 28, 36))

        val document = pdfDocument
        if (document != null && pageCount > 0) {
            val bitmap = ensureRenderedPageBitmapLocked(document)
            if (bitmap != null && !bitmap.isRecycled && currentPagePointWidth > 0f && currentPagePointHeight > 0f) {
                val drawScale = fitScale(currentPagePointWidth, currentPagePointHeight, width, height) * zoom
                val drawW = currentPagePointWidth * drawScale
                val drawH = currentPagePointHeight * drawScale
                val left = (width - drawW) * 0.5f + panX
                val top = (height - drawH) * 0.5f + panY
                val dst = RectF(left, top, left + drawW, top + drawH)
                val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                canvas.drawRect(dst, paperPaint)
                canvas.drawBitmap(bitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            val pct = (zoom * 100f).roundToInt()
            val label = "Page ${currentOneBasedPageLocked()} / $pageCount · $pct%"
            drawPill(canvas, label, width * 0.5f, height - 28f, Color.argb(185, 15, 23, 42), 20f)
        } else if (statusMessage.isNotEmpty()) {
            drawPill(canvas, statusMessage, width * 0.5f, height * 0.5f, Color.argb(200, 15, 23, 42), 22f)
        }
    }

    private fun ensureRenderedPageBitmapLocked(document: PdfDocument): Bitmap? {
        val pageIndex = currentPageIndex.coerceIn(0, max(0, pageCount - 1))
        val desiredScale = zoom.coerceIn(1f, 3f)
        val existing = cachedBitmap
        if (existing != null &&
            !existing.isRecycled &&
            cachedPageIndex == pageIndex &&
            abs(cachedRenderScale - desiredScale) < 0.35f
        ) {
            return existing
        }

        return try {
            document.openPage(pageIndex).use { page ->
                val pageW = max(1, page.getPageWidthPoint()).toFloat()
                val pageH = max(1, page.getPageHeightPoint()).toFloat()
                currentPagePointWidth = pageW
                currentPagePointHeight = pageH

                val baseScale = fitScale(pageW, pageH, viewportWidth, viewportHeight) * desiredScale
                var bmpW = max(1, (pageW * baseScale).roundToInt())
                var bmpH = max(1, (pageH * baseScale).roundToInt())
                val maxSide = max(bmpW, bmpH)
                if (maxSide > MAX_RENDER_BITMAP_PX) {
                    val down = MAX_RENDER_BITMAP_PX.toFloat() / maxSide.toFloat()
                    bmpW = max(1, (bmpW * down).roundToInt())
                    bmpH = max(1, (bmpH * down).roundToInt())
                }

                val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.renderPageBitmap(bitmap, 0, 0, bmpW, bmpH, renderAnnot = true)

                cachedBitmap?.recycle()
                cachedBitmap = bitmap
                cachedPageIndex = pageIndex
                cachedRenderScale = desiredScale
                clampPanLocked()
                bitmap
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun fitScale(pageW: Float, pageH: Float, viewW: Float, viewH: Float): Float {
        val availW = max(1f, viewW - PAGE_MARGIN_PX * 2f)
        val availH = max(1f, viewH - PAGE_MARGIN_PX * 2f)
        return min(availW / max(1f, pageW), availH / max(1f, pageH))
    }

    private fun clampPanLocked() {
        if (currentPagePointWidth <= 0f || currentPagePointHeight <= 0f) {
            panX = 0f
            panY = 0f
            return
        }
        val drawScale = fitScale(currentPagePointWidth, currentPagePointHeight, viewportWidth, viewportHeight) * zoom
        val drawW = currentPagePointWidth * drawScale
        val drawH = currentPagePointHeight * drawScale
        val maxPanX = max(0f, (drawW - viewportWidth) * 0.5f + PAGE_MARGIN_PX)
        val maxPanY = max(0f, (drawH - viewportHeight) * 0.5f + PAGE_MARGIN_PX)
        panX = panX.coerceIn(-maxPanX, maxPanX)
        panY = panY.coerceIn(-maxPanY, maxPanY)
    }

    private fun currentOneBasedPageLocked(): Int {
        if (pageCount <= 0) return 1
        return PdfViewerHelpers.oneBasedPage(currentPageIndex, pageCount)
    }

    private fun invalidatePageCacheLocked() {
        cachedBitmap?.recycle()
        cachedBitmap = null
        cachedPageIndex = -1
        cachedRenderScale = 0f
    }

    private fun closeDocumentLocked() {
        invalidatePageCacheLocked()
        safeClose(pdfDocument, ownedTempFile)
        pdfDocument = null
        ownedTempFile = null
        pageCount = 0
        currentPageIndex = 0
        currentPagePointWidth = 0f
        currentPagePointHeight = 0f
    }

    private fun openDocument(file: File, password: String?): PdfDocument {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            // The returned document owns the descriptor and closes it.
            return PdfiumCore(appContext).newDocument(pfd, password)
        } catch (error: Throwable) {
            pfd.close()
            throw error
        }
    }

    private fun resolvePdfFile(
        source: String,
        sourceType: String,
        headers: Map<String, String>?,
    ): Pair<File, File?> {
        val cacheDir = appContext?.cacheDir
            ?: NativeSurfaceManager.getApplicationContext()?.cacheDir
            ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        return when (sourceType) {
            "url" -> {
                val file = downloadToCache(source, headers, cacheDir)
                file to file
            }
            "base64" -> {
                val bytes = decodeBase64(source)
                val file = writeTempFile(cacheDir) { it.write(bytes) }
                file to file
            }
            else -> {
                val file = if (source.startsWith("file:", ignoreCase = true)) {
                    val path = Uri.parse(source).path ?: throw IllegalArgumentException("Invalid file URL")
                    File(path)
                } else {
                    File(source)
                }
                file to null
            }
        }
    }

    private fun downloadToCache(urlString: String, headers: Map<String, String>?, cacheDir: File): File {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 30_000
            readTimeout = 30_000
            headers?.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Failed to download PDF ($code)")
            }
            return connection.inputStream.use { input ->
                writeTempFile(cacheDir) { output -> input.copyTo(output) }
            }
        } finally {
            connection.disconnect()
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

    private fun drawPill(canvas: Canvas, text: String, cx: Float, cy: Float, bgColor: Int, textSizePx: Float) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val bounds = Rect()
        textPaint.getTextBounds(text, 0, text.length, bounds)
        val padX = 18f
        val padY = 10f
        val pillW = max(bounds.width().toFloat(), textPaint.measureText(text)) + padX * 2f
        val pillH = bounds.height().toFloat() + padY * 2f
        val rect = RectF(cx - pillW * 0.5f, cy - pillH * 0.5f, cx + pillW * 0.5f, cy + pillH * 0.5f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        canvas.drawRoundRect(rect, pillH * 0.5f, pillH * 0.5f, bgPaint)
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, cx, baseline, textPaint)
    }

    companion object {
        private const val MIN_ZOOM = 0.5f
        internal const val MAX_ZOOM = 6.0f
        private const val PAGE_MARGIN_PX = 16f
        private const val MAX_RENDER_BITMAP_PX = 2048
        private const val HEARTBEAT_INTERVAL_MS = 800L

        internal fun clampZoom(value: Float): Float = value.coerceIn(MIN_ZOOM, MAX_ZOOM)

        internal fun parseHeaders(raw: String?): Map<String, String>? {
            if (raw.isNullOrBlank()) return null
            return try {
                val json = JSONObject(raw)
                val map = mutableMapOf<String, String>()
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key, "")
                    if (value.isNotEmpty()) {
                        map[key] = value
                    }
                }
                map.ifEmpty { null }
            } catch (_: Throwable) {
                null
            }
        }

        /** Creates a temp PDF in [cacheDir]; a partially written file is deleted when [write] fails. */
        internal fun writeTempFile(cacheDir: File, write: (OutputStream) -> Unit): File {
            val file = File.createTempFile("capgo-pdf-surface-", ".pdf", cacheDir)
            try {
                FileOutputStream(file).use(write)
            } catch (error: Throwable) {
                file.delete()
                throw error
            }
            return file
        }

        private fun safeClose(document: PdfDocument?, tempFile: File?) {
            try {
                document?.close()
            } catch (_: Throwable) {
            }
            try {
                tempFile?.delete()
            } catch (_: Throwable) {
            }
        }
    }
}
