package app.capgo.pdfviewer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import io.legere.pdfiumandroid.PdfDocument
import kotlin.math.abs
import kotlin.math.max

internal data class PageLink(
    val pageIndex: Int,
    val bounds: RectF,
    val url: String,
)

class PdfViewerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onPageChanged(page: Int, pageCount: Int)
        fun onLinkTapped(url: String)
        fun onZoomChanged(scale: Float)
    }

    var listener: Listener? = null

    /** Upper bound applied to [setZoom] and pinch gestures. */
    var maxZoom = DEFAULT_MAX_ZOOM

    private var document: PdfDocument? = null
    private var pageCount = 0
    private var continuous = true
    private var currentPage = 0
    private var userScale = 1f
    private var fitScale = 1f
    private var scrollY = 0f
    private var pointWidths = FloatArray(0)
    private var pointHeights = FloatArray(0)
    private var pageWidths = FloatArray(0)
    private var pageHeights = FloatArray(0)
    private var pageOffsets = FloatArray(0)
    private var contentHeight = 0f
    private val bitmaps = mutableMapOf<Int, Bitmap>()
    private val links = mutableListOf<PageLink>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var multiTouchGesture = false
    private val scroller = OverScroller(context)
    private val density = resources.displayMetrics.density
    private var canvasBackgroundColor = Color.BLACK

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                userScale = (userScale * detector.scaleFactor).coerceIn(MIN_ZOOM, maxZoom)
                rebuildLayout()
                invalidate()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                emitZoom()
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                scroller.forceFinished(true)
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (continuous) {
                    scrollY = (scrollY + distanceY).coerceIn(0f, maxScroll())
                    updateCurrentPageFromScroll()
                    invalidate()
                }
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float,
            ): Boolean {
                if (!continuous) {
                    if (multiTouchGesture) return false
                    when (PdfViewerHelpers.pageSwipeStep(velocityX, velocityY)) {
                        1 -> nextPage()
                        -1 -> previousPage()
                    }
                    return true
                }
                scroller.fling(
                    0,
                    scrollY.toInt(),
                    0,
                    -velocityY.toInt(),
                    0,
                    0,
                    0,
                    maxScroll().toInt(),
                )
                postInvalidateOnAnimation()
                return true
            }

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                handleTap(e.x, e.y)
                return true
            }
        },
    )

    fun bind(document: PdfDocument, continuous: Boolean, initialPage: Int) {
        clearBitmaps()
        this.document = document
        this.continuous = continuous
        pageCount = document.getPageCount()
        currentPage = PdfViewerHelpers.pageIndex(initialPage, pageCount)
        userScale = 1f
        scrollY = 0f
        scroller.forceFinished(true)
        // Drop the previous document's layout, so the first rebuildLayout() with a width scrolls to currentPage.
        pageWidths = FloatArray(0)
        pageHeights = FloatArray(0)
        pageOffsets = FloatArray(0)
        readPageMetrics()
        rebuildLayout()
        invalidate()
        emitPage()
    }

    fun goToPage(oneBased: Int) {
        currentPage = PdfViewerHelpers.pageIndex(oneBased, pageCount)
        if (continuous) {
            scrollY = pageOffsets.getOrElse(currentPage) { 0f }
        }
        clearBitmaps()
        renderVisiblePages()
        invalidate()
        emitPage()
    }

    fun setZoom(scale: Float) {
        userScale = scale.coerceIn(MIN_ZOOM, maxZoom)
        rebuildLayout()
        invalidate()
        emitZoom()
    }

    fun currentZoom(): Float = userScale

    internal fun contentScrollY(): Float = scrollY

    internal fun isBound(): Boolean = document != null

    fun currentOneBasedPage(): Int = PdfViewerHelpers.oneBasedPage(currentPage, pageCount)

    fun nextPage() {
        if (currentPage + 1 >= pageCount) return
        goToPage(PdfViewerHelpers.oneBasedPage(currentPage + 1, pageCount))
    }

    fun previousPage() {
        if (currentPage <= 0) return
        goToPage(PdfViewerHelpers.oneBasedPage(currentPage - 1, pageCount))
    }

    fun release() {
        clearBitmaps()
        document = null
        pageCount = 0
        links.clear()
    }

    fun setCanvasBackgroundColor(color: Int) {
        canvasBackgroundColor = color
        invalidate()
    }

    fun canvasBackgroundColor(): Int = canvasBackgroundColor

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (document != null && w > 0) {
            rebuildLayout()
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat()
            updateCurrentPageFromScroll()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(canvasBackgroundColor)
        if (pageCount == 0 || width == 0) return

        if (continuous) {
            for (i in 0 until pageCount) {
                val top = pageOffsets[i] - scrollY
                if (top + pageHeights[i] >= 0 && top <= height) {
                    drawPage(canvas, i, top)
                }
            }
        } else {
            drawPage(canvas, currentPage, 0f)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> multiTouchGesture = false
            MotionEvent.ACTION_POINTER_DOWN -> multiTouchGesture = true
        }
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        return true
    }

    private fun drawPage(canvas: Canvas, index: Int, top: Float) {
        val bitmap = bitmaps[index] ?: run {
            renderPage(index)
            bitmaps[index]
        } ?: return
        val left = ((width - pageWidths[index]) / 2f).coerceAtLeast(0f)
        val target = RectF(left, top, left + max(1f, pageWidths[index]), top + max(1f, pageHeights[index]))
        canvas.drawBitmap(bitmap, null, target, paint)
    }

    private fun readPageMetrics() {
        val doc = document ?: return
        pointWidths = FloatArray(pageCount)
        pointHeights = FloatArray(pageCount)
        links.clear()
        for (i in 0 until pageCount) {
            doc.openPage(i).use { page ->
                pointWidths[i] = page.getPageWidthPoint().toFloat()
                pointHeights[i] = page.getPageHeightPoint().toFloat()
                page.getPageLinks().forEach { link ->
                    val url = link.uri ?: return@forEach
                    links.add(PageLink(i, RectF(link.bounds), url))
                }
            }
        }
    }

    private fun rebuildLayout() {
        if (width <= 0 || pageCount == 0 || pointWidths.isEmpty()) return
        val maxPageWidth = pointWidths.maxOrNull() ?: return
        // Remember where the reader is before the page sizes change, so a rotation, fold / unfold or zoom
        // keeps the same page and spot instead of keeping a stale pixel offset.
        val hadLayout = pageOffsets.size == pageCount && pageHeights.size == pageCount
        val anchor = if (hadLayout) PdfViewerHelpers.scrollAnchor(pageOffsets, pageHeights, scrollY) else null
        fitScale = (width.toFloat() / maxPageWidth).coerceAtLeast(0.01f)
        val scale = fitScale * userScale
        pageWidths = FloatArray(pageCount)
        pageHeights = FloatArray(pageCount)
        pageOffsets = FloatArray(pageCount)
        var offset = 0f
        for (i in 0 until pageCount) {
            pageWidths[i] = pointWidths[i] * scale
            pageHeights[i] = pointHeights[i] * scale
            pageOffsets[i] = offset
            offset += pageHeights[i] + pageGap()
        }
        contentHeight = offset
        if (anchor != null && continuous) {
            scroller.forceFinished(true)
            scrollY = PdfViewerHelpers.scrollForAnchor(pageOffsets, pageHeights, anchor.first, anchor.second)
        }
        scrollY = if (hadLayout || !continuous) {
            scrollY.coerceIn(0f, maxScroll())
        } else {
            // First layout of this document, which can come after bind() when the view had no size yet.
            pageOffsets[currentPage]
        }
        clearBitmaps()
        renderVisiblePages()
    }

    private fun renderVisiblePages() {
        if (document == null || width <= 0 || pageCount == 0) return
        val targets = if (continuous) {
            (0 until pageCount).filter { i ->
                val top = pageOffsets[i] - scrollY
                top + pageHeights[i] >= -height && top <= height * 2
            }
        } else {
            listOf(currentPage)
        }
        bitmaps.keys.filter { it !in targets }.forEach { index ->
            bitmaps.remove(index)?.recycle()
        }
        targets.forEach { renderPage(it) }
    }

    private fun renderPage(index: Int) {
        if (bitmaps.containsKey(index)) return
        val doc = document ?: return
        val (w, h) = PdfViewerHelpers.renderSize(pageWidths[index], pageHeights[index])
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        doc.openPage(index).use { page ->
            page.renderPageBitmap(bitmap, 0, 0, w, h, renderAnnot = true)
        }
        bitmaps[index] = bitmap
    }

    private fun handleTap(x: Float, y: Float) {
        // Nothing to hit without a laid out document, for example when it failed to load.
        if (document == null || pageWidths.isEmpty()) return
        val scale = fitScale * userScale
        val pageIndex = if (continuous) {
            pageOffsets.indices.firstOrNull { i ->
                val top = pageOffsets[i] - scrollY
                y >= top && y <= top + pageHeights[i]
            } ?: return
        } else {
            currentPage
        }
        val top = if (continuous) pageOffsets[pageIndex] - scrollY else 0f
        val left = ((width - pageWidths[pageIndex]) / 2f).coerceAtLeast(0f)
        val localX = (x - left) / scale
        val localY = pointHeights[pageIndex] - ((y - top) / scale)

        links.filter { it.pageIndex == pageIndex }.forEach { link ->
            if (link.bounds.contains(localX, localY)) {
                listener?.onLinkTapped(link.url)
                return
            }
        }
    }

    private fun updateCurrentPageFromScroll() {
        if (!continuous || pageCount == 0) return
        val center = scrollY + height / 2f
        var best = 0
        var bestDist = Float.MAX_VALUE
        for (i in 0 until pageCount) {
            val mid = pageOffsets[i] + pageHeights[i] / 2f
            val dist = abs(mid - center)
            if (dist < bestDist) {
                bestDist = dist
                best = i
            }
        }
        if (best != currentPage) {
            currentPage = best
            emitPage()
        }
        renderVisiblePages()
    }

    private fun emitPage() {
        listener?.onPageChanged(
            PdfViewerHelpers.oneBasedPage(currentPage, pageCount),
            pageCount,
        )
    }

    private fun emitZoom() {
        listener?.onZoomChanged(userScale)
    }

    private fun clearBitmaps() {
        bitmaps.values.forEach { it.recycle() }
        bitmaps.clear()
    }

    private fun maxScroll(): Float = max(0f, contentHeight - height)

    private fun pageGap(): Float = 8f * density

    companion object {
        private const val MIN_ZOOM = 0.5f
        private const val DEFAULT_MAX_ZOOM = 4f
    }
}
