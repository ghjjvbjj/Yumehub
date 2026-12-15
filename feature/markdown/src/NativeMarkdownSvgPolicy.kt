package moe.yumeyuka.yumehub.feature.markdown

import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.roundToInt

internal data class SvgPixelSize(val width: Int, val height: Int)

internal fun svgPixelSize(
    cssWidth: Float,
    cssHeight: Float,
    density: Float,
    viewportWidth: Int = 0,
): SvgPixelSize {
    val scale =
        minOf(
            density.toDouble(),
            2048.0 / max(cssWidth, cssHeight).toDouble(),
            if (viewportWidth > 0) viewportWidth.toDouble() / cssWidth else Double.MAX_VALUE,
        )
    return SvgPixelSize(
        max(1, (cssWidth * scale).roundToInt()),
        max(1, (cssHeight * scale).roundToInt()),
    )
}

internal fun svgBoundarySize(cssPixels: Float): Int = max(1, cssPixels.roundToInt())

internal fun svgContentHash(markup: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(markup.toByteArray(Charsets.UTF_8))
    val alphabet = "0123456789abcdef"
    return buildString(64) {
        digest.forEach { byte ->
            val value = byte.toInt() and 255
            append(alphabet[value ushr 4])
            append(alphabet[value and 15])
        }
    }
}

internal fun svgCacheKey(markup: String, pixels: SvgPixelSize): String =
    "${svgContentHash(markup)}:${pixels.width}x${pixels.height}"

internal fun svgCacheKeyFromHash(hash: String, pixels: SvgPixelSize): String =
    "$hash:${pixels.width}x${pixels.height}"
