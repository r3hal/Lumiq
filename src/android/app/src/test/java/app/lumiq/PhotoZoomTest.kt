package app.lumiq

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import app.lumiq.library.PhotoViewport
import app.lumiq.library.PhotoZoom
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoZoomTest {
    private val portrait = PhotoViewport(IntSize(1000, 2000), IntSize(1500, 2000))
    private val center = Offset(500f, 1000f)
    private val start = PhotoZoom()

    @Test fun normalSwipeLeavesImageAtRest() {
        assertEquals(start, portrait.transform(start, center, Offset(300f, -80f), 1f))
    }

    @Test fun doubleTapCentersTappedPointAndTogglesBack() {
        val zoom = portrait.doubleTap(start, Offset(600f, 900f))
        assertEquals(PhotoZoom(3f, Offset(-300f, 300f)), zoom)
        assertEquals(start, portrait.doubleTap(zoom, Offset(900f, 1500f)))
    }

    @Test fun pinchTracksMovingFingersInsteadOfZoomingFromScreenCenter() {
        val focus = center + Offset(100f, 50f)
        val moved = portrait.transform(start, focus, Offset(20f, -10f), 2f)
        assertEquals(PhotoZoom(2f, Offset(-80f, -60f)), moved)
        val next = portrait.transform(moved, focus + Offset(20f, -10f), Offset.Zero, 1.5f)
        assertEquals(PhotoZoom(3f, Offset(-180f, -110f)), next)
    }

    @Test fun zoomCapsAtFiveAndSnapsBackToFitAtOne() {
        val max = portrait.transform(start, center, Offset.Zero, 20f)
        assertEquals(PhotoZoom(5f), max)
        assertEquals(max, portrait.transform(max, Offset(20f, 30f), Offset.Zero, 1.5f))
        assertEquals(start, portrait.transform(max, center, Offset(100f, 200f), 0.1f))
    }

    @Test fun panStopsAtFittedPhotoEdges() {
        val moved = portrait.transform(PhotoZoom(3f), center, Offset(9000f, -9000f), 1f)
        assertEquals(1000f, moved.offset.x, 0.001f)
        assertEquals(-1000f, moved.offset.y, 0.001f)
    }

    @Test fun widePhotoStaysCenteredVerticallyUntilItFillsScreen() {
        val wide = PhotoViewport(IntSize(1000, 2000), IntSize(3000, 1500))
        assertEquals(PhotoZoom(3f, Offset(1000f, 0f)), wide.doubleTap(start, Offset.Zero))
        val moved = wide.transform(PhotoZoom(5f), center, Offset(20f, 999f), 1f)
        assertEquals(Offset(20f, 250f), moved.offset)
    }

    @Test fun tallPhotoWithSideMarginsCannotDriftHorizontally() {
        val tall = PhotoViewport(IntSize(1200, 1200), IntSize(300, 1200))
        val moved = tall.transform(PhotoZoom(2f), center, Offset(500f, -300f), 1f)
        assertEquals(Offset(0f, -300f), moved.offset)
    }
}
