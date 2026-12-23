package app.dualdeck.hanjm.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderZoomTest {
    @Test fun panningCannotMoveThePageOutsideItsZoomedBounds() {
        val size = IntSize(400, 600)
        assertEquals(Offset(200f, -300f), readerZoomOffset(Offset(900f, -900f), 2f, size))
        assertEquals(Offset.Zero, readerZoomOffset(Offset(200f, 300f), 1f, size))
        assertEquals(Offset(800f, 1200f), readerZoomOffset(Offset(9000f, 9000f), 20f, size))
        assertEquals(Offset.Zero, readerZoomOffset(Offset(10f, 10f), 2f, IntSize.Zero))
    }

    @Test fun doubleTapCentersTheTappedPartOfThePage() {
        val size = IntSize(400, 600)
        assertEquals(Offset.Zero, readerDoubleTapOffset(Offset(200f, 300f), size))
        assertEquals(Offset(300f, 450f), readerDoubleTapOffset(Offset.Zero, size))
        assertEquals(Offset(-300f, -450f), readerDoubleTapOffset(Offset(400f, 600f), size))
    }

    @Test fun pinchKeepsItsFocusPointUnderTheFingers() {
        val size = IntSize(400, 600)
        val centroid = Offset(90f, 120f)
        val next = readerPinchOffset(
            currentOffset = Offset.Zero,
            currentScale = 1f,
            nextScale = 2f,
            centroid = centroid,
            pan = Offset.Zero,
            size = size
        )
        assertEquals(Offset(110f, 180f), next)
        assertEquals(
            Offset(90f, 120f),
            Offset(200f, 300f) + (centroid - Offset(200f, 300f)) * 2f + next
        )
    }
}
