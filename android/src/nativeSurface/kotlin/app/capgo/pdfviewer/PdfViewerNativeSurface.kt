package app.capgo.pdfviewer

import android.content.Context
import app.capgo.nativesurface.core.NativeSurfaceRegistry
import app.capgo.nativesurface.plugin.CapacitorNativeSurfacePlugin
import com.getcapacitor.Bridge

/** Registers the PDF producer and view provider with `@capgo/capacitor-native-surface`. */
internal object PdfViewerNativeSurface {
    fun register(context: Context, bridge: Bridge?) {
        // Apps turn this on with plugins.PdfViewer.nativeSurface; they never register NativeSurface themselves.
        CapacitorNativeSurfacePlugin.ensureRegistered(bridge)
        NativeSurfaceRegistry.registerProducer("pdf-viewer") {
            PdfViewerSurfaceProducer(context)
        }
        NativeSurfaceRegistry.registerViewProvider(PdfViewerNativeViewProvider.shared)
    }
}
