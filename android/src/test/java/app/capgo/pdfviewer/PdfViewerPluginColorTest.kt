package app.capgo.pdfviewer

import android.widget.FrameLayout
import com.getcapacitor.JSObject
import com.getcapacitor.PluginCall
import org.junit.Assert.assertEquals
import org.junit.Test

/** Color calls must reject when a viewer is retained without a document, as after a failed inline open(). */
class PdfViewerPluginColorTest {
    private class RecordingCall(private val color: String? = null) :
        PluginCall(null, "PdfViewer", "1", "test", null) {
        var rejection: String? = null

        override fun getString(name: String): String? = if (name == "color") color else null

        override fun reject(msg: String?) {
            rejection = msg
        }

        override fun resolve(data: JSObject?) = throw AssertionError("call resolved")

        override fun resolve() = throw AssertionError("call resolved")
    }

    private fun pluginWithoutDocument() = PdfViewerPlugin().also {
        setField(it, "viewer", allocate(PdfViewerView::class.java))
        setField(it, "host", allocate(FrameLayout::class.java))
    }

    @Test
    fun setBackgroundColor_rejectsWithoutDocument() {
        val call = RecordingCall("#335577")
        pluginWithoutDocument().setBackgroundColor(call)
        assertEquals("No PDF is open", call.rejection)
    }

    @Test
    fun getViewerBackgroundColor_rejectsWithoutDocument() {
        val call = RecordingCall()
        pluginWithoutDocument().getViewerBackgroundColor(call)
        assertEquals("No PDF is open", call.rejection)
    }

    private fun setField(target: Any, name: String, value: Any) {
        PdfViewerPlugin::class.java.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
    }

    /** Android view constructors are stubs on the JVM, so create the instances without running them. */
    private fun allocate(type: Class<*>): Any {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return unsafeClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type)
    }
}
