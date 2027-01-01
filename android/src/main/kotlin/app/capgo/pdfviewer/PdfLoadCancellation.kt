package app.capgo.pdfviewer

import java.net.HttpURLConnection
import java.util.concurrent.CancellationException

/** Cancels one PDF load: aborts its download when there is one, and marks its result as unwanted. */
internal class PdfLoadCancellation {
    private var connection: HttpURLConnection? = null

    @Volatile
    var isCancelled = false
        private set

    fun throwIfCancelled() {
        if (isCancelled) throw CancellationException("PDF load was cancelled")
    }

    /** Lets [cancel] abort [connection]; pass `null` once the download is over. */
    @Synchronized
    fun track(connection: HttpURLConnection?) {
        this.connection = connection
    }

    fun cancel() {
        val active = synchronized(this) {
            isCancelled = true
            connection.also { connection = null }
        } ?: return
        // Closing a connection may block, and callers are on the main thread.
        Thread({ active.disconnect() }, "CapgoPdfViewer-CancelDownload").apply {
            isDaemon = true
            start()
        }
    }
}
