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
