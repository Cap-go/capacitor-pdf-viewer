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
    )

    fun capture(webView: WebView, webViewParent: android.view.ViewGroup?): SavedState {
        return SavedState(
            webViewBackground = webView.background,
            parentBackground = webViewParent?.background,
            layerType = webView.layerType,
        )
    }

    /** WebView has no getter for its base colour: reuse the saved background colour, else WebView's white default. */
    fun restoredBaseColor(savedBackground: Drawable?): Int = (savedBackground as? ColorDrawable)?.color ?: Color.WHITE

    fun restore(webView: WebView, webViewParent: android.view.ViewGroup?, saved: SavedState?) {
        if (saved == null) return
        webView.setBackgroundColor(restoredBaseColor(saved.webViewBackground))
        webView.background = saved.webViewBackground
        webView.setLayerType(saved.layerType, null)
        webViewParent?.background = saved.parentBackground
    }
}
