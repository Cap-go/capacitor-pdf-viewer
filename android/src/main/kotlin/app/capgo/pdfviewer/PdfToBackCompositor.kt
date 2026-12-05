package app.capgo.pdfviewer

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.webkit.WebView

/**
 * Policy for Android `toBack` / underWebView compositing behind the Capacitor WebView.
 */
internal object PdfToBackCompositor {
    fun apply(webView: WebView, webViewParent: android.view.ViewGroup?) {
        if (webViewParent != null) {
            webViewParent.background = ColorDrawable(Color.TRANSPARENT)
            webViewParent.requestTransparentRegion(webView)
        }
        // WebView.setBackgroundColor also sets the page's base (canvas) colour. Replacing only the background
        // drawable leaves Chromium painting an opaque canvas (white, or dark with `color-scheme: dark`) over
        // the native PDF.
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.background = ColorDrawable(Color.TRANSPARENT)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    data class SavedState(
        val webViewBackground: Drawable?,
        val parentBackground: Drawable?,
        val layerType: Int,
        /** The WebView's page base colour before [apply]: WebView has no getter, so it is resolved at capture. */
        val baseColor: Int,
    )

    /**
     * @param configuredBaseColor the colour the app configured for the WebView (Capacitor `backgroundColor`),
     * or null when none is configured.
     */
    fun capture(webView: WebView, webViewParent: android.view.ViewGroup?, configuredBaseColor: Int?): SavedState {
        return SavedState(
            webViewBackground = webView.background,
            parentBackground = webViewParent?.background,
            layerType = webView.layerType,
            baseColor = resolveBaseColor(configuredBaseColor, webView.background),
        )
    }

    /**
     * WebView has no getter for its base colour. Use, in order: the colour the app configured (Capacitor applies
     * it with `WebView.setBackgroundColor`), the colour of a plain colour background, then WebView's white default.
     */
    fun resolveBaseColor(configuredBaseColor: Int?, background: Drawable?): Int =
        configuredBaseColor ?: (background as? ColorDrawable)?.color ?: Color.WHITE

    fun restore(webView: WebView, webViewParent: android.view.ViewGroup?, saved: SavedState?) {
        if (saved == null) return
        webView.setBackgroundColor(saved.baseColor)
        webView.background = saved.webViewBackground
        webView.setLayerType(saved.layerType, null)
        webViewParent?.background = saved.parentBackground
    }
}
