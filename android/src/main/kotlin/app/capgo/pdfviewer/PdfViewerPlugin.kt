package app.capgo.pdfviewer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.util.WebColor
import io.legere.pdfiumandroid.PdfDocument
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

@CapacitorPlugin(name = "PdfViewer")
class PdfViewerPlugin : Plugin() {

    private lateinit var implementation: PdfViewer
    private val openGeneration = AtomicLong(0)
    private var document: PdfDocument? = null
    private var host: FrameLayout? = null
    private var viewer: PdfViewerView? = null
    private var pageCount = 0
    private var currentPage = 1
    private var underWebView = false
    private var layoutCss = LayoutCss()
    private var webViewVisualState: PdfToBackCompositor.SavedState? = null
    private var touchRouter: PdfUnderWebViewTouchRouter? = null
    private var underWebViewLayoutListener: View.OnLayoutChangeListener? = null
    private var e2eHarnessLabel: TextView? = null
    private val e2ePrefs by lazy {
        context.getSharedPreferences("capgo_pdfviewer_e2e_harness", Context.MODE_PRIVATE)
    }
    private var inlineLayoutListener: View.OnLayoutChangeListener? = null
    private val inlineRemeasure = Runnable { remeasureInline() }
    private var inlineRemeasureAttempts = 0
    private var lastInlineRect: IntArray? = null
    private var inlineElementId: String? = null
    private var backCallback: OnBackPressedCallback? = null

    override fun load() {
        implementation = PdfViewer(context)
    }

    @PluginMethod
    fun open(call: PluginCall) {
        val source = call.getString("source")
        if (source.isNullOrBlank()) {
            call.reject("source is required")
            return
        }

        val sourceType = PdfViewerHelpers.inferSourceType(source, call.getString("sourceType"))
        val toBack = call.getBoolean("toBack", false) == true
        val modeRaw = call.getString("mode") ?: "fullscreen"
        val mode = if (toBack || modeRaw == "underWebView") "underWebView" else modeRaw
        val elementId = call.getString("elementId")
        val password = call.getString("password")
        val page = call.getInt("page") ?: 1
        val scrollMode = call.getString("scrollMode") ?: "continuous"
        val headers = stringMap(call.getObject("headers"))
        val nativeUi = call.getBoolean("nativeUi", mode != "underWebView") == true
        val requestedLayout = readLayout(call.getObject("layout"))
        val backgroundColorHex = call.getString("backgroundColor")

        if (mode == "inline" && elementId.isNullOrBlank()) {
            val message = "elementId is required when mode is inline"
            notifyListeners("error", JSObject().put("message", message))
            call.reject(message)
            return
        }

        val generation = openGeneration.incrementAndGet()
        Thread {
            try {
                val opened = implementation.openDocument(source, sourceType, headers, password)
                bridge.activity.runOnUiThread {
                    if (generation != openGeneration.get()) {
                        opened.close()
                        call.reject("PDF open was superseded")
                        return@runOnUiThread
                    }
                    try {
                        present(
                            opened,
                            mode,
                            elementId,
                            page,
                            scrollMode,
                            nativeUi,
                            requestedLayout,
                            backgroundColorHex,
                            call,
                        )
                    } catch (error: Exception) {
                        val owned = document === opened
                        dismiss(emitClose = false)
                        if (!owned) {
                            opened.close()
                        }
                        val message = error.message ?: "Failed to present PDF"
                        notifyListeners("error", JSObject().put("message", message))
                        call.reject(message)
                    }
                }
            } catch (error: Exception) {
                val message = error.message ?: "Failed to open PDF"
                bridge.activity.runOnUiThread {
                    if (generation != openGeneration.get()) {
                        call.reject("PDF open was superseded")
                        return@runOnUiThread
                    }
                    notifyListeners("error", JSObject().put("message", message))
                    call.reject(message)
                }
            }
        }.start()
    }

    @PluginMethod
    fun close(call: PluginCall) {
        openGeneration.incrementAndGet()
        bridge.activity.runOnUiThread {
            dismiss(emitClose = true)
            call.resolve()
        }
    }

    @PluginMethod
    fun goToPage(call: PluginCall) {
        val page = call.getInt("page") ?: 1
        val active = viewer
        if (active == null) {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            active.goToPage(page)
            call.resolve()
        }
    }

    @PluginMethod
    fun nextPage(call: PluginCall) {
        val active = viewer ?: run {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            active.nextPage()
            call.resolve()
        }
    }

    @PluginMethod
    fun previousPage(call: PluginCall) {
        val active = viewer ?: run {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            active.previousPage()
            call.resolve()
        }
    }

    @PluginMethod
    fun setZoom(call: PluginCall) {
        val scale = call.getFloat("scale") ?: 1f
        val active = viewer
        if (active == null) {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            active.setZoom(scale)
            call.resolve()
        }
    }

    @PluginMethod
    fun setE2eHarnessLabel(call: PluginCall) {
        val text = call.getString("text") ?: ""
        bridge.activity.runOnUiThread {
            val label = ensureE2eHarnessLabel()
            label.text = text
            label.contentDescription = text
            label.bringToFront()
            call.resolve()
        }
    }

    private fun ensureE2eHarnessLabel(): TextView {
        e2eHarnessLabel?.let { return it }
        val activity = bridge.activity
        val label =
            TextView(activity).apply {
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundColor(0xEB00162A.toInt())
                setPadding(24, 16, 24, 16)
                isClickable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }
        label.elevation = 10_000f
        label.translationZ = 10_000f
        val params =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.TOP }
        activity.window.addContentView(label, params)
        label.bringToFront()
        e2eHarnessLabel = label
        return label
    }

    @PluginMethod
    fun setE2eHarnessState(call: PluginCall) {
        val autoPassComplete = call.getBoolean("autoPassComplete", false) == true
        e2ePrefs.edit().putBoolean("auto_pass_complete", autoPassComplete).apply()
        call.resolve()
    }

    @PluginMethod
    fun getE2eHarnessState(call: PluginCall) {
        call.resolve(
            JSObject().put(
                "autoPassComplete",
                e2ePrefs.getBoolean("auto_pass_complete", false),
            ),
        )
    }

    @PluginMethod
    fun getViewerBackgroundColor(call: PluginCall) {
        val activeViewer = viewer
        if (activeViewer == null) {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            val color = activeViewer.canvasBackgroundColor()
            call.resolve(JSObject().put("color", PdfViewerHelpers.formatArgbHex(color)))
        }
    }

    @PluginMethod
    fun setBackgroundColor(call: PluginCall) {
        val colorHex = call.getString("color")
        val parsed = PdfViewerHelpers.parseArgbHex(colorHex)
        if (parsed == null) {
            call.reject("Invalid color; expected #RRGGBB or #AARRGGBB")
            return
        }
        val activeViewer = viewer
        val container = host
        if (activeViewer == null || container == null) {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            activeViewer.setCanvasBackgroundColor(parsed)
            if (!underWebView) {
                // The canvas owns the requested color; painting the container too would composite a
                // translucent color twice in the page gaps.
                container.setBackgroundColor(Color.TRANSPARENT)
            }
            call.resolve()
        }
    }

    @PluginMethod
    fun getPageCount(call: PluginCall) {
        if (document == null || viewer == null) {
            call.reject("No PDF is open")
            return
        }
        call.resolve(JSObject().put("pageCount", pageCount))
    }

    @PluginMethod
    fun getCurrentPage(call: PluginCall) {
        val active = viewer
        if (active == null) {
            call.reject("No PDF is open")
            return
        }
        call.resolve(JSObject().put("page", active.currentOneBasedPage()))
    }

    @PluginMethod
    fun hide(call: PluginCall) {
        val container = host
        if (container == null) {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            container.visibility = View.INVISIBLE
            touchRouter?.setRoutingEnabled(false)
            // A hidden viewer must not swallow Back: let the app's own back handling run.
            backCallback?.isEnabled = false
            call.resolve()
        }
    }

    @PluginMethod
    fun show(call: PluginCall) {
        val container = host
        if (container == null) {
            call.reject("No PDF is open")
            return
        }
        bridge.activity.runOnUiThread {
            container.visibility = View.VISIBLE
            touchRouter?.setRoutingEnabled(true)
            backCallback?.isEnabled = true
            touchRouter?.refreshOverlayRegions()
            call.resolve()
        }
    }

    @PluginMethod
    fun updateLayout(call: PluginCall) {
        bridge.activity.runOnUiThread {
            if (!underWebView) {
                call.reject("updateLayout is only supported in underWebView / toBack mode")
                return@runOnUiThread
            }
            val container = host
            if (container == null) {
                call.reject("No PDF is open")
                return@runOnUiThread
            }
            layoutCss = readLayout(call)
            applyUnderWebViewLayout(container)
            installUnderWebViewLayoutListener(container)
            touchRouter?.refreshOverlayRegions()
            call.resolve()
        }
    }

    @PluginMethod
    fun getPluginVersion(call: PluginCall) {
        val ret = JSObject().put("version", implementation.getPluginVersion())
        call.resolve(ret)
    }

    private fun present(
        opened: PdfDocument,
        mode: String,
        elementId: String?,
        page: Int,
        scrollMode: String,
        nativeUi: Boolean,
        requestedLayout: LayoutCss,
        backgroundColorHex: String?,
        call: PluginCall,
    ) {
        dismiss(emitClose = false)
        layoutCss = requestedLayout
        document = opened
        pageCount = opened.getPageCount()
        currentPage = PdfViewerHelpers.oneBasedPage(
            PdfViewerHelpers.pageIndex(page, pageCount),
            pageCount,
        )
        underWebView = mode == "underWebView"

        val pdfView = PdfViewerView(context)
        pdfView.listener = object : PdfViewerView.Listener {
            override fun onPageChanged(page: Int, pageCount: Int) {
                currentPage = page
                notifyListeners(
                    "pageChange",
                    JSObject().put("page", page).put("pageCount", pageCount),
                )
            }

            override fun onLinkTapped(url: String) {
                notifyListeners("linkTap", JSObject().put("url", url))
            }

            override fun onZoomChanged(scale: Float) {
                notifyListeners("zoomChange", JSObject().put("scale", scale.toDouble()))
            }
        }

        val parsedBackground = PdfViewerHelpers.parseArgbHex(backgroundColorHex)
        val defaultCanvasColor = when {
            underWebView -> Color.TRANSPARENT
            else -> Color.BLACK
        }
        val canvasColor = parsedBackground ?: defaultCanvasColor

        val container = FrameLayout(context)
        container.setBackgroundColor(
            when {
                underWebView -> Color.TRANSPARENT
                parsedBackground != null -> Color.TRANSPARENT
                else -> Color.BLACK
            },
        )
        pdfView.setCanvasBackgroundColor(canvasColor)
        container.addView(
            pdfView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        if (mode == "fullscreen" && nativeUi) {
            container.addView(createCloseButton(container), closeButtonLayoutParams())
        }

        viewer = pdfView
        host = container

        if (mode == "inline") {
            measureElement(elementId!!) { rect ->
                if (rect == null) {
                    opened.close()
                    document = null
                    val message = "Inline element not found"
                    notifyListeners("error", JSObject().put("message", message))
                    call.reject(message)
                    return@measureElement
                }
                attachHost(container, rect, behindWebView = false)
                installInlineLayoutListener(container)
                inlineElementId = elementId
                pdfView.bind(opened, scrollMode != "single", page)
                finishOpen(call)
            }
        } else if (underWebView) {
            applyUnderWebViewVisualState()
            attachHost(container, null, behindWebView = true)
            pdfView.bind(opened, scrollMode != "single", page)
            val router = PdfUnderWebViewTouchRouter(bridge.webView, pdfView)
            router.install()
            touchRouter = router
            bridge.webView.postDelayed({ touchRouter?.refreshOverlayRegions() }, 500)
            finishOpen(call)
        } else {
            attachHost(container, null, behindWebView = false)
            pdfView.bind(opened, scrollMode != "single", page)
            if (mode == "fullscreen") {
                fadeIn(container)
                if (nativeUi) {
                    installBackHandler()
                }
            }
            finishOpen(call)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /**
     * Material close affordance: 48dp touch target, ripple, TalkBack label. The white icon sits on a
     * translucent dark circular scrim so it stays legible over any page content (white pages included).
     */
    private fun createCloseButton(container: FrameLayout): ImageButton {
        val close = ImageButton(context)
        close.setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
        close.imageTintList = ColorStateList.valueOf(Color.WHITE)
        close.scaleType = ImageView.ScaleType.CENTER
        close.minimumWidth = dp(CLOSE_TARGET_DP)
        close.minimumHeight = dp(CLOSE_TARGET_DP)
        close.contentDescription = context.getString(R.string.capgo_pdf_viewer_close)
        close.tooltipText = close.contentDescription
        val scrim = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(CLOSE_SCRIM_COLOR)
        }
        close.background = RippleDrawable(ColorStateList.valueOf(CLOSE_RIPPLE_COLOR), scrim, null)
        close.setOnClickListener { dismiss(emitClose = true) }

        // The container is added to the WebView's parent, which may be drawn edge-to-edge: keep the button
        // clear of the status bar and display cutout by the amount they actually overlap the container.
        ViewCompat.setOnApplyWindowInsetsListener(close) { view, insets ->
            applyCloseButtonInsets(view, container, insets)
            insets
        }
        container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            ViewCompat.getRootWindowInsets(close)?.let { applyCloseButtonInsets(close, container, it) }
        }
        return close
    }

    private fun closeButtonLayoutParams(): FrameLayout.LayoutParams {
        val lp = FrameLayout.LayoutParams(dp(CLOSE_TARGET_DP), dp(CLOSE_TARGET_DP))
        lp.gravity = Gravity.TOP or Gravity.END
        lp.topMargin = dp(CLOSE_MARGIN_DP)
        lp.marginEnd = dp(CLOSE_MARGIN_DP)
        return lp
    }

    private fun applyCloseButtonInsets(button: View, container: View, insets: WindowInsetsCompat) {
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
        )
        val location = IntArray(2)
        container.getLocationInWindow(location)
        val windowWidth = container.rootView.width
        val overlapTop = PdfViewerHelpers.insetOverlap(bars.top, location[1])
        val rightEdgeGap = if (windowWidth > 0) windowWidth - (location[0] + container.width) else 0
        val overlapRight = PdfViewerHelpers.insetOverlap(bars.right, rightEdgeGap)
        val overlapLeft = PdfViewerHelpers.insetOverlap(bars.left, location[0])
        val lp = button.layoutParams as? FrameLayout.LayoutParams ?: return
        val isRtl = container.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val top = dp(CLOSE_MARGIN_DP) + overlapTop
        val end = dp(CLOSE_MARGIN_DP) + if (isRtl) overlapLeft else overlapRight
        if (lp.topMargin != top || lp.marginEnd != end) {
            lp.topMargin = top
            lp.marginEnd = end
            button.layoutParams = lp
        }
    }

    private fun fadeIn(view: View) {
        // ViewPropertyAnimator honours the system animator duration scale (0 when animations are off).
        view.alpha = 0f
        view.animate()
            .alpha(1f)
            .setDuration(FADE_IN_MS)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun installBackHandler() {
        removeBackHandler()
        val activity = bridge.activity ?: return
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                dismiss(emitClose = true)
            }
        }
        activity.onBackPressedDispatcher.addCallback(activity, callback)
        backCallback = callback
    }

    private fun removeBackHandler() {
        backCallback?.remove()
        backCallback = null
    }

    private fun finishOpen(call: PluginCall) {
        val payload = JSObject()
            .put("pageCount", pageCount)
            .put("page", currentPage)
        notifyListeners("load", payload)
        notifyListeners(
            "zoomChange",
            JSObject().put("scale", (viewer?.currentZoom() ?: 1f).toDouble()),
        )
        call.resolve(payload)
    }

    private fun attachHost(container: FrameLayout, rect: IntArray?, behindWebView: Boolean) {
        val webView = bridge.webView
        val parent = webView.parent as ViewGroup
        val params = if (rect == null) {
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        } else {
            FrameLayout.LayoutParams(rect[2], rect[3]).apply {
                leftMargin = rect[0]
                topMargin = rect[1]
            }
        }
        if (behindWebView) {
            val index = parent.indexOfChild(webView)
            parent.addView(container, index, params)
            applyUnderWebViewLayout(container)
            installUnderWebViewLayoutListener(container)
            webView.post { applyUnderWebViewLayout(container) }
        } else {
            parent.addView(container, params)
        }
    }

    private fun layoutDimensionPx(css: Double?, density: Float, webViewSize: Int): Int {
        if (css == null || css <= 0.0) {
            return webViewSize.takeIf { it > 0 } ?: ViewGroup.LayoutParams.MATCH_PARENT
        }
        return (css * density).toInt().coerceAtLeast(1)
    }

    private fun applyUnderWebViewLayout(container: FrameLayout) {
        val webView = bridge.webView
        val density = resources.displayMetrics.density
        val lp = (container.layoutParams as? ViewGroup.MarginLayoutParams)
            ?: FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        lp.width = layoutDimensionPx(layoutCss.width, density, webView.width)
        lp.height = layoutDimensionPx(layoutCss.height, density, webView.height)
        lp.leftMargin = ((layoutCss.x ?: 0.0) * density).toInt() + webView.left
        lp.topMargin = ((layoutCss.y ?: 0.0) * density).toInt() + webView.top
        container.layoutParams = lp
    }

    private fun installUnderWebViewLayoutListener(container: FrameLayout) {
        removeUnderWebViewLayoutListener()
        val webView = bridge.webView
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val active = host
            if (!underWebView || active !== container) {
                return@OnLayoutChangeListener
            }
            applyUnderWebViewLayout(container)
            touchRouter?.refreshOverlayRegions()
        }
        webView.addOnLayoutChangeListener(listener)
        underWebViewLayoutListener = listener
    }

    /**
     * An inline viewer is a native view placed over a DOM element. When the WebView changes size (rotation,
     * fold / unfold, multi-window resize) the page reflows, so measure the element again and follow it.
     */
    private fun installInlineLayoutListener(container: FrameLayout) {
        removeInlineLayoutListener()
        val webView = bridge.webView
        val listener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (host !== container || inlineElementId == null) {
                return@OnLayoutChangeListener
            }
            val resized = (right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)
            val moved = left != oldLeft || top != oldTop
            if (resized || moved) {
                // The page reflows asynchronously after the WebView resizes: poll until it has settled.
                inlineRemeasureAttempts = 0
                lastInlineRect = null
                webView.removeCallbacks(inlineRemeasure)
                webView.postDelayed(inlineRemeasure, INLINE_REMEASURE_INTERVAL_MS)
            }
        }
        webView.addOnLayoutChangeListener(listener)
        inlineLayoutListener = listener
    }

    private fun removeInlineLayoutListener() {
        val webView = bridge.webView
        inlineLayoutListener?.let { webView.removeOnLayoutChangeListener(it) }
        inlineLayoutListener = null
        webView.removeCallbacks(inlineRemeasure)
        inlineElementId = null
        lastInlineRect = null
    }

    /**
     * Measure the inline element and move the viewer onto it. Keeps polling while the page still reports the
     * old viewport width, and until two readings agree, so a slow reflow after a fold is not missed.
     */
    private fun remeasureInline() {
        val container = host ?: return
        val elementId = inlineElementId ?: return
        val webView = bridge.webView
        measureElement(elementId) { rect ->
            if (rect == null || host !== container || inlineElementId == null) return@measureElement
            val viewportSettled = PdfViewerHelpers.viewportMatches(rect[4], webView.width, dp(2))
            if (viewportSettled) {
                // The WebView's parent is not always a FrameLayout (e.g. CoordinatorLayout), so use margins.
                val lp = container.layoutParams as? ViewGroup.MarginLayoutParams ?: return@measureElement
                if (lp.leftMargin != rect[0] || lp.topMargin != rect[1] || lp.width != rect[2] || lp.height != rect[3]) {
                    lp.leftMargin = rect[0]
                    lp.topMargin = rect[1]
                    lp.width = rect[2]
                    lp.height = rect[3]
                    container.layoutParams = lp
                }
            }
            val stable = viewportSettled && lastInlineRect?.contentEquals(rect) == true
            lastInlineRect = rect
            inlineRemeasureAttempts += 1
            if (!stable && inlineRemeasureAttempts < INLINE_REMEASURE_MAX_ATTEMPTS) {
                webView.removeCallbacks(inlineRemeasure)
                webView.postDelayed(inlineRemeasure, INLINE_REMEASURE_INTERVAL_MS)
            }
        }
    }

    private fun removeUnderWebViewLayoutListener() {
        underWebViewLayoutListener?.let { bridge.webView.removeOnLayoutChangeListener(it) }
        underWebViewLayoutListener = null
    }

    private fun applyUnderWebViewVisualState() {
        val webView = bridge.webView
        val parent = webView.parent as? ViewGroup
        if (webViewVisualState == null) {
            webViewVisualState = PdfToBackCompositor.capture(webView, parent, configuredWebViewBaseColor())
        }
        PdfToBackCompositor.apply(webView, parent)
    }

    /** The WebView colour configured through Capacitor's `backgroundColor`, if any and valid. */
    private fun configuredWebViewBaseColor(): Int? {
        val raw = bridge.config?.backgroundColor ?: return null
        return try {
            WebColor.parseColor(raw)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun measureElement(elementId: String, completion: (IntArray?) -> Unit) {
        val webView = bridge.webView
        val escaped = elementId.replace("\\", "\\\\").replace("'", "\\'")
        val js = """
            (function(){
              var el = document.getElementById('$escaped');
              if (!el) return null;
              var r = el.getBoundingClientRect();
              return JSON.stringify({x:r.left,y:r.top,width:r.width,height:r.height,vw:window.innerWidth});
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            if (raw == null || raw == "null") {
                completion(null)
                return@evaluateJavascript
            }
            try {
                val unquoted = raw.trim().removeSurrounding("\"")
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                val json = JSONObject(unquoted)
                val density = resources.displayMetrics.density
                val left = (json.getDouble("x") * density).toInt() + webView.left
                val top = (json.getDouble("y") * density).toInt() + webView.top
                val width = (json.getDouble("width") * density).toInt()
                val height = (json.getDouble("height") * density).toInt()
                val viewportWidth = (json.optDouble("vw", 0.0) * density).toInt()
                completion(intArrayOf(left, top, width, height, viewportWidth))
            } catch (_: Exception) {
                completion(null)
            }
        }
    }

    private fun dismiss(emitClose: Boolean) {
        removeBackHandler()
        host?.animate()?.cancel()
        removeUnderWebViewLayoutListener()
        removeInlineLayoutListener()
        touchRouter?.release()
        touchRouter = null
        viewer?.release()
        viewer = null
        host?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        host = null
        document?.close()
        document = null
        underWebView = false
        if (webViewVisualState != null) {
            val webView = bridge.webView
            PdfToBackCompositor.restore(webView, webView.parent as? ViewGroup, webViewVisualState)
            webViewVisualState = null
        }
        if (emitClose) {
            notifyListeners("close", JSObject())
        }
    }

    private fun readLayout(call: PluginCall): LayoutCss {
        call.getObject("layout")?.let { return readLayout(it) }
        return LayoutCss(
            x = optionalDouble(call, "x"),
            y = optionalDouble(call, "y"),
            width = optionalDouble(call, "width"),
            height = optionalDouble(call, "height"),
        )
    }

    private fun readLayout(obj: JSObject?): LayoutCss {
        if (obj == null) return LayoutCss()
        return LayoutCss(
            x = optionalDouble(obj, "x"),
            y = optionalDouble(obj, "y"),
            width = optionalDouble(obj, "width"),
            height = optionalDouble(obj, "height"),
        )
    }

    private fun optionalDouble(obj: JSObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val value = obj.optDouble(key, Double.NaN)
        return if (value.isNaN()) null else value
    }

    private fun optionalDouble(call: PluginCall, key: String): Double? {
        val data = call.getData()
        if (!data.has(key) || data.isNull(key)) return null
        val value = data.optDouble(key, Double.NaN)
        return if (value.isNaN()) null else value
    }

    private data class LayoutCss(
        val x: Double? = null,
        val y: Double? = null,
        val width: Double? = null,
        val height: Double? = null,
    )

    private fun stringMap(obj: JSObject?): Map<String, String>? {
        if (obj == null) return null
        val result = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.getString(key) ?: continue
            result[key] = value
        }
        return result.ifEmpty { null }
    }

    private val resources get() = context.resources

    private companion object {
        const val CLOSE_TARGET_DP = 48
        const val CLOSE_MARGIN_DP = 8
        const val FADE_IN_MS = 220L
        const val INLINE_REMEASURE_INTERVAL_MS = 100L
        const val INLINE_REMEASURE_MAX_ATTEMPTS = 30
        const val CLOSE_SCRIM_COLOR = 0x8C000000.toInt() // black @ 55%
        const val CLOSE_RIPPLE_COLOR = 0x40FFFFFF // white @ 25%
    }
}
