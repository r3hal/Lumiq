package app.lumiq.library

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min

internal data class PhotoZoom(val scale: Float = 1f, val offset: Offset = Offset.Zero)

// Coordinates are in the untransformed viewport. The image is centered with ContentScale.Fit.
internal class PhotoViewport(private val size: IntSize, image: IntSize) {
    private val fit = min(size.width.toFloat() / image.width, size.height.toFloat() / image.height)
    private val width = image.width * fit
    private val height = image.height * fit
    private val center = Offset(size.width / 2f, size.height / 2f)

    fun bounded(scale: Float, offset: Offset): PhotoZoom {
        if (scale <= 1f) return PhotoZoom()
        val x = ((width * scale - size.width) / 2f).coerceAtLeast(0f)
        val y = ((height * scale - size.height) / 2f).coerceAtLeast(0f)
        return PhotoZoom(scale, Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y)))
    }

    fun transform(current: PhotoZoom, focus: Offset, pan: Offset, factor: Float): PhotoZoom {
        val scale = (current.scale * factor).coerceIn(1f, 5f)
        val anchor = focus - center
        // Keep the same point on the photo under the moving fingers, even at the zoom limit.
        val next = anchor + (current.offset - anchor) * (scale / current.scale) + pan
        return bounded(scale, next)
    }

    fun doubleTap(current: PhotoZoom, tap: Offset): PhotoZoom =
        if (current.scale > 1f) PhotoZoom() else bounded(3f, (center - tap) * 3f)
}
