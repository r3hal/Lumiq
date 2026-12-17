package app.lumiq

import app.lumiq.aishot.AIShotModel
import app.lumiq.aishot.LumaFrame
import app.lumiq.aishot.NRect
import app.lumiq.aishot.TemplateTracker
import app.lumiq.aishot.labelTop
import app.lumiq.camera.PreviewCrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class CameraGuidanceTest {
    @Test fun tallPreviewCropsBothSidesEqually() {
        val crop = PreviewCrop(0.75, 0.6)
        assertEquals(0.1, crop.x(0.0), 1e-8)
        assertEquals(0.9, crop.x(1.0), 1e-8)
        assertEquals(0.5, crop.x(0.5), 1e-8)
        assertEquals(0.0, crop.y(0.0), 1e-8)
    }

    @Test fun widePreviewCropsVerticallyAndUnsetPreviewUsesTheFullFrame() {
        val crop = PreviewCrop(0.6, 0.75)
        assertEquals(0.1, crop.y(0.0), 1e-8)
        assertEquals(0.9, crop.y(1.0), 1e-8)
        assertEquals(0.0, crop.x(0.0), 1e-8)
        assertEquals(0.75, PreviewCrop(0.75, 0.0).aspect, 1e-8)
    }

    @Test fun labelMovesAboveLowTargetsAndAvoidsControls() {
        fun label(y: Double, h: Double) = labelTop(NRect(0.1, y, 0.3, h), 600, 70, 550, 32, 8)
        assertEquals(308, label(0.2, 0.3))
        assertEquals(320, label(0.6, 0.3))
        assertEquals(70, label(0.0, 1.0))
    }

    @Test fun automaticZoomDoesNotTellTheUserToZoomAgain() {
        assertEquals("Center the yellow box", AIShotModel.phoneTip("Zoom in on the picture frame", false))
        assertEquals("Hold steady and tap the shutter", AIShotModel.phoneTip("Zoom in on the picture frame", true))
        assertEquals("Keep the shelf level", AIShotModel.phoneTip("Keep the shelf level", true))
    }

    @Test fun blankFramesDoNotDragTheTargetToACorner() {
        val target = NRect(0.3, 0.3, 0.4, 0.4)
        val scene = LumaFrame(200, 260, Random(45).nextBytes(200 * 260))
        val blank = LumaFrame(200, 260, ByteArray(200 * 260))
        val tracker = TemplateTracker()
        tracker.seed(scene, target)
        repeat(5) { assertNull(tracker.update(blank)) }
        val found = tracker.update(scene)!!.rect
        assertEquals(0.5, found.midX, 0.01)
        assertEquals(0.5, found.midY, 0.01)
    }
}
