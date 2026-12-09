package com.copyacgn.ui.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MangaZoomStateTest {
    @Test
    fun panningIsClampedToTheRenderedImageBounds() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(1_000, 1_000))
        state.updateImageSize(Size(1_000f, 500f))
        state.zoomBy(2f)
        state.panBy(Offset(900f, 700f))

        assertEquals(500f, state.offset.x)
        assertEquals(0f, state.offset.y)
    }

    @Test
    fun restoredMagnificationIsClampedAndStartsWithCenteredPan() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(800, 1_200))
        state.updateImageSize(Size(800f, 1_200f))
        state.restoreScale(9f)

        assertEquals(5f, state.scale)
        assertEquals(Offset.Zero, state.offset)

        state.restoreScale(Float.NaN)
        assertEquals(1f, state.scale)
    }

    @Test
    fun doubleTapTogglesBetweenZoomAndReset() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(800, 1_200))
        state.updateImageSize(Size(800f, 1_200f))

        state.toggleDoubleTap()
        assertTrue(state.scale > 2f)
        state.toggleDoubleTap()
        assertEquals(1f, state.scale)
        assertEquals(Offset.Zero, state.offset)
    }

    @Test
    fun zoomAndPanCanBeAppliedWithoutDoubleCountingCentroidMovement() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(1_000, 1_000))
        state.updateImageSize(Size(1_000f, 1_000f))

        state.zoomBy(2f, Offset(250f, 250f))
        assertEquals(Offset(250f, 250f), state.offset)

        state.panBy(Offset(20f, -15f))
        assertEquals(Offset(270f, 235f), state.offset)
    }

    @Test
    fun doubleTapZoomKeepsTheTappedPointAnchored() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(800, 1_200))
        state.updateImageSize(Size(800f, 1_200f))

        state.toggleDoubleTap(Offset(100f, 300f))

        assertEquals(2.4f, state.scale)
        assertEquals(Offset(420f, 420f), state.offset)
    }

    @Test
    fun combinedPinchAndCentroidMovementAreAppliedBeforeSingleClamp() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(1_000, 1_000))
        state.updateImageSize(Size(1_000f, 1_000f))

        state.transformBy(2f, Offset(250f, 250f), Offset(20f, -15f))

        assertEquals(Offset(270f, 235f), state.offset)
        assertEquals(2f, state.scale)
    }

    @Test
    fun zoomAtAFocusPointKeepsThePanWithinBounds() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(800, 1_200))
        state.updateImageSize(Size(1_200f, 1_800f))
        state.zoomBy(3f, Offset(50f, 50f))

        // The image initially fits the 800x1,200 viewport. At 3x zoom,
        // its rendered size is 2,400x3,600, so the focus-preserving pan is
        // (700, 1,100) and the maximum pan bounds are +/-800 and +/-1,200.
        assertTrue(state.offset.x in 699.9f..700.1f)
        assertTrue(state.offset.y in 1_099.9f..1_100.1f)

        state.panBy(Offset(-10_000f, 10_000f))
        assertTrue(state.offset.x in -800.1f..-799.9f)
        assertTrue(state.offset.y in 1_199.9f..1_200.1f)
    }

    @Test
    fun longStripUsesAStableTopLeftTransformOriginWhenTheVisibleSliceMoves() {
        val state = MangaZoomState()
        state.updateLayerSize(IntSize(400, 3_000))
        state.updateLongStripViewport(IntSize(400, 800), itemVisibleTop = 1_200f, itemVisibleBottom = 2_000f)
        state.updateImageSize(Size(800f, 6_000f))

        assertEquals(0f, state.transformOrigin.pivotFractionX)
        assertEquals(0f, state.transformOrigin.pivotFractionY)

        // The point under the centroid (200, 1,600) remains fixed after the pinch.
        state.zoomBy(2f, Offset(200f, 1_600f))
        assertEquals(2f, state.scale)
        assertEquals(Offset(-200f, -1_600f), state.offset)

        // Scrolling changes only the visible clip; it must not move the image's transform origin.
        state.updateLongStripViewport(IntSize(400, 800), itemVisibleTop = 1_500f, itemVisibleBottom = 2_300f)
        assertEquals(0f, state.transformOrigin.pivotFractionX)
        assertEquals(0f, state.transformOrigin.pivotFractionY)
        assertEquals(Offset(-200f, -1_600f), state.offset)
    }

    @Test
    fun restoringLongStripZoomAnchorsTheCurrentVisibleSliceCentre() {
        val state = MangaZoomState()
        state.restoreScale(2f)
        state.updateLayerSize(IntSize(400, 3_000))
        state.updateLongStripViewport(IntSize(400, 800), itemVisibleTop = 1_200f, itemVisibleBottom = 2_000f)
        state.updateImageSize(Size(800f, 6_000f))

        assertEquals(Offset(-200f, -1_600f), state.offset)
    }

    @Test
    fun longStripFillWidthUsesTheFullPageHeightAndClampsTheVisibleWindow() {
        val state = MangaZoomState()
        state.updateLayerSize(IntSize(400, 3_000))
        state.updateLongStripViewport(IntSize(400, 800), itemVisibleTop = 0f, itemVisibleBottom = 800f)
        state.updateImageSize(Size(800f, 6_000f))
        state.zoomBy(2f, Offset(200f, 400f))
        state.panBy(Offset(0f, -20_000f))

        // FillWidth is 400 x 3,000 before zoom, so the bottom edge is clamped to y=800.
        assertEquals(-5_200f, state.offset.y, 0.01f)
    }

    @Test
    fun longStripPanAtTheBottomCannotExposeSpaceBelowThePage() {
        val state = MangaZoomState()
        state.updateLayerSize(IntSize(400, 3_000))
        state.updateLongStripViewport(IntSize(400, 800), itemVisibleTop = 2_200f, itemVisibleBottom = 3_000f)
        state.updateImageSize(Size(800f, 6_000f))
        state.zoomBy(2f, Offset(200f, 2_600f))
        state.panBy(Offset(0f, -20_000f))

        assertEquals(-3_000f, state.offset.y, 0.01f)
    }


    @Test
    fun pointerCountChangesResetTheCentroidBaselineWithoutMovingTheImage() {
        val state = MangaZoomState()
        state.updateViewport(IntSize(100, 100))
        state.updateImageSize(Size(100f, 100f))
        state.zoomBy(2f)

        val tracker = MangaGestureTracker()
        assertEquals(false, tracker.update(state, 2, Offset(50f, 50f), 20f))
        assertEquals(true, tracker.update(state, 2, Offset(55f, 50f), 20f))
        val offsetAfterPinch = state.offset

        // One finger remains after the other is lifted. Its new centroid is not a pan delta.
        assertEquals(false, tracker.update(state, 1, Offset(100f, 50f), 0f))
        assertEquals(offsetAfterPinch, state.offset)

        // Movement after the new one-finger baseline is established remains a valid pan.
        assertEquals(true, tracker.update(state, 1, Offset(105f, 50f), 0f))
        assertEquals(offsetAfterPinch + Offset(5f, 0f), state.offset)
    }

}
