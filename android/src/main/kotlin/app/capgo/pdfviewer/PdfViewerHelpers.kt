package app.capgo.pdfviewer

internal object PdfViewerHelpers {
    fun inferSourceType(source: String, sourceType: String?): String {
        if (!sourceType.isNullOrBlank()) {
            return sourceType
        }
        val trimmed = source.trim()
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            return "base64"
        }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return "url"
        }
        if (!trimmed.contains("://") && looksLikeBase64(trimmed)) {
            return "base64"
        }
        return "file"
    }

    fun pageIndex(fromOneBased: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 0
        val clamped = fromOneBased.coerceIn(1, pageCount)
        return clamped - 1
    }

    /**
     * How much of a system bar / cutout inset (px, from the window edge) still overlaps a view whose edge
     * sits [viewOffsetFromEdge] px from that same window edge. Never negative.
     */
    fun insetOverlap(inset: Int, viewOffsetFromEdge: Int): Int = (inset - viewOffsetFromEdge).coerceAtLeast(0)

    /**
     * The reading position in layout-independent terms: the page at the top of the viewport and how far
     * (0..1 of that page's height) the viewport top sits into it. Used to keep the same spot when the page
     * size changes (rotation, fold / unfold, zoom).
     */
    fun scrollAnchor(pageOffsets: FloatArray, pageHeights: FloatArray, scrollY: Float): Pair<Int, Float> {
        if (pageOffsets.isEmpty() || pageOffsets.size != pageHeights.size) return 0 to 0f
        var index = 0
        for (i in pageOffsets.indices) {
            if (pageOffsets[i] <= scrollY) index = i else break
        }
        val height = pageHeights[index]
        val fraction = if (height > 0f) ((scrollY - pageOffsets[index]) / height).coerceIn(0f, 1f) else 0f
        return index to fraction
    }

    /** Inverse of [scrollAnchor] for a new layout. */
    fun scrollForAnchor(pageOffsets: FloatArray, pageHeights: FloatArray, index: Int, fraction: Float): Float {
        if (pageOffsets.isEmpty() || pageOffsets.size != pageHeights.size) return 0f
        val clamped = index.coerceIn(0, pageOffsets.size - 1)
        return pageOffsets[clamped] + pageHeights[clamped] * fraction.coerceIn(0f, 1f)
    }

    /**
     * Whether the page's layout viewport (CSS `innerWidth` converted to px) already matches the WebView's
     * width, i.e. the page has reflowed for the current WebView size. An unknown (0) viewport counts as settled.
     */
    fun viewportMatches(viewportWidthPx: Int, webViewWidthPx: Int, tolerancePx: Int): Boolean {
        if (viewportWidthPx <= 0 || webViewWidthPx <= 0) return true
        return kotlin.math.abs(viewportWidthPx - webViewWidthPx) <= tolerancePx
    }

    fun oneBasedPage(fromIndex: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 1
        val clamped = fromIndex.coerceIn(0, pageCount - 1)
        return clamped + 1
    }

    /**
     * Parse `#RRGGBB` or `#AARRGGBB`. Returns `null` when the string is absent or invalid.
     */
    fun parseArgbHex(hex: String?): Int? {
        if (hex.isNullOrBlank()) return null
        var cleaned = hex.trim()
        if (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1)
        }
        if (cleaned.length != 6 && cleaned.length != 8) return null
        if (!cleaned.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
        val value = cleaned.toLongOrNull(16) ?: return null
        return when (cleaned.length) {
            6 -> (0xFF000000 or value).toInt()
            8 -> value.toInt()
            else -> null
        }
    }

    fun formatArgbHex(color: Int): String =
        String.format("#%08x", color.toLong() and 0xffffffffL)

    private fun looksLikeBase64(value: String): Boolean {
        val compact = value.replace("\\s".toRegex(), "")
        if (compact.length <= 32) return false
        return compact.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
    }
}