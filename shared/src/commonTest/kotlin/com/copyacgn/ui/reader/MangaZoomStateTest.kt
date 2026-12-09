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
}
