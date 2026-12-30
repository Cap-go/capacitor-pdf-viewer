package app.capgo.pdfviewer

import android.content.Context
import app.capgo.nativesurface.core.NativeSurfaceRegistry

/** Registers the PDF producer and view provider with `@capgo/capacitor-native-surface`. */
internal object PdfViewerNativeSurface {
    fun register(context: Context) {
        NativeSurfaceRegistry.registerProducer("pdf-viewer") {
            PdfViewerSurfaceProducer(context)
        }
        NativeSurfaceRegistry.registerViewProvider(PdfViewerNativeViewProvider.shared)
    }
}
