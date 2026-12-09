package com.copyacgn.ui.reader

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import kotlin.math.min

@Stable
internal class MangaZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    private var viewport by mutableStateOf(IntSize.Zero)
    private var imageSize by mutableStateOf(Size.Zero)

    fun updateViewport(size: IntSize) {
        viewport = size
        offset = clamp(offset, scale)
    }

    fun updateImageSize(size: Size) {
        if (size.width.isFinite() && size.height.isFinite() && size.width > 0f && size.height > 0f) {
            imageSize = size
            offset = clamp(offset, scale)
        }
    }

    fun zoomBy(factor: Float, focus: Offset = Offset(viewport.width / 2f, viewport.height / 2f)) {
        val next = (scale * factor).coerceIn(1f, 5f)
        val ratio = next / scale
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val localFocus = focus - center
        val nextOffset = Offset(
            x = (offset.x - localFocus.x) * ratio + localFocus.x,
            y = (offset.y - localFocus.y) * ratio + localFocus.y,
        )
        scale = next
        offset = if (scale <= 1.01f) Offset.Zero else clamp(nextOffset, scale)
    }

    fun panBy(delta: Offset) {
        if (scale <= 1.01f) return
        offset = clamp(offset + delta, scale)
    }

    /** Applies pinch scale and centroid translation as one transform, then clamps once. */
    fun transformBy(factor: Float, focus: Offset, panDelta: Offset = Offset.Zero) {
        if (!factor.isFinite() || factor <= 0f) return
        val next = (scale * factor).coerceIn(1f, 5f)
        val ratio = next / scale
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val localFocus = focus - center
        val nextOffset = Offset(
            x = (offset.x - localFocus.x) * ratio + localFocus.x + panDelta.x,
            y = (offset.y - localFocus.y) * ratio + localFocus.y + panDelta.y,
        )
        scale = next
        offset = if (scale <= 1.01f) Offset.Zero else clamp(nextOffset, scale)
    }

    /** Restores the saved magnification after a page is reconstructed. Pan intentionally resets. */
    fun restoreScale(value: Float) {
        scale = if (value.isFinite()) value.coerceIn(1f, 5f) else 1f
        offset = clamp(Offset.Zero, scale)
    }

    fun toggleDoubleTap(focus: Offset = Offset(viewport.width / 2f, viewport.height / 2f)) {
        if (scale > 1.1f) {
            reset()
        } else {
            // Zoom around the tapped point so the content under the finger stays anchored.
            zoomBy(2.4f / scale, focus)
        }
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun clamp(value: Offset, zoom: Float): Offset {
        if (viewport.width <= 0 || viewport.height <= 0 ||
            !imageSize.width.isFinite() || !imageSize.height.isFinite() ||
            imageSize.width <= 0f || imageSize.height <= 0f
        ) return value
        val fit = min(viewport.width / imageSize.width, viewport.height / imageSize.height)
        val renderedWidth = imageSize.width * fit * zoom
        val renderedHeight = imageSize.height * fit * zoom
        val maxX = ((renderedWidth - viewport.width) / 2f).coerceAtLeast(0f)
        val maxY = ((renderedHeight - viewport.height) / 2f).coerceAtLeast(0f)
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }
}
