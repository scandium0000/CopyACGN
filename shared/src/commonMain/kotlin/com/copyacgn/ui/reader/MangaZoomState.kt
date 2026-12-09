package com.copyacgn.ui.reader

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntSize
import kotlin.math.min

@Stable
internal class MangaZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    private var viewport by mutableStateOf(IntSize.Zero)
    private var layerSize by mutableStateOf(IntSize.Zero)
    private var imageSize by mutableStateOf(Size.Zero)
    private var fillWidth by mutableStateOf(false)
    private var visibleTop by mutableFloatStateOf(0f)
    private var visibleBottom by mutableFloatStateOf(0f)

    /**
     * Long-strip images use a fixed top-left origin so scrolling the LazyColumn changes only
     * the visible clip, never the transform pivot. Single pages keep a centered origin.
     */
    val transformOrigin: TransformOrigin
        get() {
            if (fillWidth) return TransformOrigin(0f, 0f)
            val pivot = pivot()
            return TransformOrigin(
                pivotFractionX = if (layerSize.width > 0) pivot.x / layerSize.width else 0.5f,
                pivotFractionY = if (layerSize.height > 0) pivot.y / layerSize.height else 0.5f,
            )
        }

    /** Single-page and image-preview mode: the viewport and layer share one coordinate space. */
    fun updateViewport(size: IntSize) {
        viewport = size
        layerSize = size
        fillWidth = false
        visibleTop = 0f
        visibleBottom = size.height.toFloat()
        offset = clamp(offset)
    }

    /** Long-strip mode: clip is the device viewport, while the transformed layer is a full page. */
    fun updateLongStripViewport(size: IntSize, itemVisibleTop: Float, itemVisibleBottom: Float) {
        if (size == IntSize.Zero || itemVisibleBottom <= itemVisibleTop) return
        val enteringLongStrip = !fillWidth
        viewport = size
        fillWidth = true
        // Store item-local clip coordinates even before the image's final height is measured.
        visibleTop = itemVisibleTop.coerceAtLeast(0f)
        visibleBottom = itemVisibleBottom.coerceAtLeast(visibleTop)
        if (enteringLongStrip && scale > 1.01f) {
            // When restoring a saved zoom, keep the current visible slice centre anchored.
            val anchor = Offset(size.width / 2f, (visibleTop + visibleBottom) / 2f)
            offset = Offset((1f - scale) * anchor.x, (1f - scale) * anchor.y)
        }
        offset = if (scale <= 1.01f) Offset.Zero else clamp(offset)
    }

    fun updateLayerSize(size: IntSize) {
        layerSize = size
        if (fillWidth) {
            visibleTop = visibleTop.coerceIn(0f, size.height.toFloat())
            visibleBottom = visibleBottom.coerceIn(visibleTop, size.height.toFloat())
        }
        offset = clamp(offset)
    }

    fun updateImageSize(size: Size) {
        if (size.width.isFinite() && size.height.isFinite() && size.width > 0f && size.height > 0f) {
            imageSize = size
            offset = clamp(offset)
        }
    }

    fun zoomBy(factor: Float, focus: Offset = pivot()) = transformBy(factor, focus)

    /** Scale around focus, apply centroid pan, and clamp once in the same coordinate system. */
    fun transformBy(factor: Float, focus: Offset, panDelta: Offset = Offset.Zero) {
        if (!factor.isFinite() || factor <= 0f) return
        val next = (scale * factor).coerceIn(1f, 5f)
        val ratio = next / scale
        val localFocus = focus - pivot()
        val nextOffset = Offset(
            x = (offset.x - localFocus.x) * ratio + localFocus.x + panDelta.x,
            y = (offset.y - localFocus.y) * ratio + localFocus.y + panDelta.y,
        )
        scale = next
        offset = if (scale <= 1.01f) Offset.Zero else clamp(nextOffset)
    }

    fun panBy(delta: Offset) {
        if (scale <= 1.01f) return
        offset = clamp(offset + delta)
    }

    /** Restores magnification only; long-strip mode anchors its visible slice when its viewport arrives. */
    fun restoreScale(value: Float) {
        scale = if (value.isFinite()) value.coerceIn(1f, 5f) else 1f
        offset = clamp(Offset.Zero)
    }

    fun toggleDoubleTap(focus: Offset = pivot()) {
        if (scale > 1.1f) reset() else zoomBy(2.4f / scale, focus)
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun pivot(): Offset = if (fillWidth) {
        // A fixed page-local origin avoids pivot drift when the visible LazyColumn slice moves.
        Offset.Zero
    } else {
        Offset(viewport.width / 2f, viewport.height / 2f)
    }

    private data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
    }

    private fun baseRect(): Rect? {
        if (viewport.width <= 0 || viewport.height <= 0 || layerSize.width <= 0 || layerSize.height <= 0 ||
            !imageSize.width.isFinite() || !imageSize.height.isFinite() || imageSize.width <= 0f || imageSize.height <= 0f
        ) return null
        val renderedWidth: Float
        val renderedHeight: Float
        if (fillWidth) {
            // ContentScale.FillWidth: do not fit the full, multi-screen image into the visible screen height.
            val fit = viewport.width / imageSize.width
            renderedWidth = imageSize.width * fit
            renderedHeight = imageSize.height * fit
        } else {
            val fit = min(viewport.width / imageSize.width, viewport.height / imageSize.height)
            renderedWidth = imageSize.width * fit
            renderedHeight = imageSize.height * fit
        }
        val left = (layerSize.width - renderedWidth) / 2f
        val top = (layerSize.height - renderedHeight) / 2f
        return Rect(left, top, left + renderedWidth, top + renderedHeight)
    }

    private fun clamp(candidate: Offset): Offset {
        val base = baseRect() ?: return candidate
        val pivot = pivot()
        val left = pivot.x + (base.left - pivot.x) * scale
        val right = pivot.x + (base.right - pivot.x) * scale
        val top = pivot.y + (base.top - pivot.y) * scale
        val bottom = pivot.y + (base.bottom - pivot.y) * scale
        val clipTop = if (fillWidth) visibleTop else 0f
        val clipBottom = if (fillWidth) visibleBottom else viewport.height.toFloat()
        val clipLeft = 0f
        val clipRight = viewport.width.toFloat()
        val clipWidth = (clipRight - clipLeft).coerceAtLeast(0f)
        val clipHeight = (clipBottom - clipTop).coerceAtLeast(0f)

        val x = if (right - left <= clipWidth) {
            (clipLeft + clipRight - left - right) / 2f
        } else {
            candidate.x.coerceIn(clipRight - right, clipLeft - left)
        }
        val y = if (bottom - top <= clipHeight) {
            (clipTop + clipBottom - top - bottom) / 2f
        } else {
            candidate.y.coerceIn(clipBottom - bottom, clipTop - top)
        }
        return Offset(x, y)
    }
}


/**
 * Tracks pointer geometry without interpreting a pointer-count change as finger movement.
 * In particular, the centroid jumps when a two-pointer gesture becomes a one-pointer gesture.
 */
internal class MangaGestureTracker {
    private var previousPointerCount = 0
    private var previousCentroid: Offset? = null
    private var previousSpan = 0f

    /** Returns true when a stable pointer set produced a transform. */
    fun update(
        zoomState: MangaZoomState,
        pointerCount: Int,
        centroid: Offset,
        span: Float,
    ): Boolean {
        if (pointerCount <= 0) {
            reset()
            return false
        }

        val previous = previousCentroid
        val samePointerCount = pointerCount == previousPointerCount
        val shouldTransform = samePointerCount && (pointerCount >= 2 || zoomState.scale > 1.01f)
        if (shouldTransform) {
            val panDelta = previous?.let { centroid - it } ?: Offset.Zero
            val zoomFactor = if (pointerCount >= 2 && previousSpan > 0f && span > 0f) {
                span / previousSpan
            } else {
                1f
            }
            zoomState.transformBy(zoomFactor, previous ?: centroid, panDelta)
        }

        // Always establish a fresh baseline after a count change. Never apply the centroid jump.
        previousPointerCount = pointerCount
        previousCentroid = centroid
        previousSpan = span
        return shouldTransform
    }

    fun reset() {
        previousPointerCount = 0
        previousCentroid = null
        previousSpan = 0f
    }
}
