package app.lumiq.aishot

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiq.ui.Haptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

interface AIShotCamera {
    val zoom: Double
    val minimumZoom: Double
    val maximumZoom: Double
    fun setZoom(value: Double, animated: Boolean = true)
    val zoomsByHand: Boolean get() = false
    suspend fun snapshot(): CameraSnapshot?
    fun setAIShotTracker(tracker: AIShotTracker?)
    fun settingsContext(intent: ShotIntent): SettingsContext? = null
}

class CameraSnapshot(val jpeg: ByteArray, val luma: LumaFrame)

data class Vec(val dx: Double, val dy: Double)

class AIShotModel(private val config: AIShotConfig, private val haptics: Haptics, private val learning: AIShotLearning? = null) {
    sealed class Phase {
        object Idle : Phase()
        object Finding : Phase()
        object Aiming : Phase()
        object Zooming : Phase()
        object Ready : Phase()
        data class Failed(val message: String) : Phase()

        val isActive get() = this != Idle
        val isLocked get() = this == Aiming || this == Zooming || this == Ready
    }

    var phase by mutableStateOf<Phase>(Phase.Idle); private set
    var suggestion by mutableStateOf<AIShotSuggestion?>(null); private set
    var frame by mutableStateOf<NRect?>(null); private set
    var instruction by mutableStateOf(""); private set
    var direction by mutableStateOf<Vec?>(null); private set
    var zoomedIn by mutableStateOf(false); private set
    var targetPinned by mutableStateOf(false); private set
    var closeness by mutableStateOf(0f); private set
    var intent by mutableStateOf(ShotIntent.Auto)

    private val scope: CoroutineScope = MainScope()
    private val service = AIShotService(config)
    private val tracker = AIShotTracker()
    private var camera: AIShotCamera? = null
    private var job: Job? = null
    private var token = 0
    private var trackedZoom = 1.0
    private var zoomRequested = false
    private var zoomSettleUntil = 0.0
    private var zoomStartedAt = 0.0
    private var lowConfidenceSince: Double? = null
    private var centeredSince: Double? = null
    private var lastGuidanceChange = 0.0
    private var startZoom = 1.0
    private var aspect = 0.75
    private var lockedAt = 0.0
    private var readyAt: Double? = null
    private var reported = true
    private val smoothX = OneEuroFilter(minCutoff = 0.6, beta = 4.0)
    private val smoothY = OneEuroFilter(minCutoff = 0.6, beta = 4.0)

    private val readyEnter = 0.045
    private val readyExit = 0.085
    private val zoomWhenWithin = 0.12
    private val readyHold = 0.35
    private var lastZoom = 1.0

    init {
        tracker.onObservation = { observation, generation -> observe(observation, generation) }
    }

    private fun now() = SystemClock.uptimeMillis() / 1000.0

    fun start(camera: AIShotCamera, previewAspect: Double) {
        finish(ShotOutcome.NewShot)
        cancelWork()
        this.camera = camera
        if (!config.isConfigured) { fail(AIShotError.NotConfigured.userMessage); return }
        camera.setAIShotTracker(tracker)
        phase = Phase.Finding
        instruction = "Finding your shot…"
        suggestion = null; frame = null; direction = null; closeness = 0f
        haptics.soft()
        val zoom = camera.zoom
        val minimum = camera.minimumZoom
        val maximum = if (camera.zoomsByHand) zoom * HAND_ZOOM_LIMIT else min(camera.maximumZoom, 6.0)
        job = scope.launch {
            try {
                val snapshot = camera.snapshot() ?: run { fail(AIShotError.NoFrame.userMessage); return@launch }
                val visibleAspect = if (camera.zoomsByHand) previewAspect else snapshot.luma.width.toDouble() / snapshot.luma.height
                val request = AIShotRequest(snapshot.jpeg, visibleAspect, zoom, minimum, max(zoom, maximum), learning?.guidance.orEmpty(), camera.zoomsByHand, camera.settingsContext(intent))
                startZoom = zoom; aspect = visibleAspect
                val result = withContext(Dispatchers.IO) { service.suggest(request) }
                ensureActive()
                lock(result, snapshot.luma, zoom)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AIShotError) {
                fail(e.userMessage)
            } catch (e: Exception) {
                fail(AIShotError.InvalidResponse.userMessage)
            }
        }
    }

    fun photoTaken() = finish(ShotOutcome.Taken)

    fun stop(outcome: ShotOutcome? = null) {
        if (outcome != null) finish(outcome)
        reported = true
        cancelWork()
        camera?.setAIShotTracker(null)
        phase = Phase.Idle; suggestion = null; frame = null; instruction = ""; direction = null
        zoomedIn = false; targetPinned = false
    }

    fun dispose() { stop(); scope.cancel() }

    private fun lock(s: AIShotSuggestion, reference: LumaFrame, zoom: Double) {
        suggestion = s
        lockedAt = now(); readyAt = null; reported = false
        lastZoom = zoom; trackedZoom = zoom; zoomRequested = false; centeredSince = null; lowConfidenceSince = null
        frame = s.frame
        resetSmoothing(s.frame)
        zoomedIn = false; targetPinned = false
        instruction = if (camera?.zoomsByHand == true) s.tip else phoneTip(s.tip, zoomed = false)
        if (isWholeView(s, zoom)) {
            tracker.stop(); token = -1
            if (camera?.zoomsByHand == false) instruction = phoneTip(s.tip, zoomed = true)
            targetPinned = true
            phase = Phase.Ready; direction = null
            readyAt = lockedAt
            haptics.medium()
            return
        }
        phase = Phase.Aiming
        updateDirection(s.frame.midX - 0.5, s.frame.midY - 0.5, lockedAt)
        haptics.success()
        token = tracker.track(trackedPart(s.frame), reference)
    }

    private fun observe(observation: TemplateTracker.Observation?, generation: Int) {
        val s = suggestion ?: return
        val current = frame ?: return
        val camera = camera ?: return
        if (generation != token || !phase.isLocked) return
        val now = now()

        val zoomRatio = camera.zoom / max(0.01, trackedZoom)
        if (abs(zoomRatio - 1) > 0.02) {
            // The zoom animation lasts longer than 300 ms. Don't re-seed on an intermediate frame.
            if (zoomSettleUntil == 0.0 || abs(camera.zoom - lastZoom) > 0.001) {
                lastZoom = camera.zoom
                zoomSettleUntil = now + 0.15
            }
            if (now < zoomSettleUntil) return
            zoomSettleUntil = 0.0
            centeredSince = null
            lowConfidenceSince = null
            val scaled = rescale(current, zoomRatio)
            trackedZoom = camera.zoom
            frame = scaled
            resetSmoothing(scaled, now)
            token = tracker.track(trackedPart(scaled))
            if (phase == Phase.Zooming) phase = Phase.Aiming
            return
        }

        zoomSettleUntil = 0.0
        if (phase == Phase.Zooming && now - zoomStartedAt < 1.2) return
        if (observation == null || observation.confidence < 0.3) {
            centeredSince = null
            if (lowConfidenceSince == null) lowConfidenceSince = now
            if (now - (lowConfidenceSince ?: now) > 1.5) fail("Lost the shot. Tap ↻ to find a new one.")
            return
        }
        lowConfidenceSince = null

        val measured = shot(observation.rect, current)
        val smoothed = NRect(
            smoothX.filter(measured.midX, now) - current.width / 2,
            smoothY.filter(measured.midY, now) - current.height / 2,
            current.width, current.height,
        )
        frame = smoothed

        val dx = smoothed.midX - 0.5
        val dy = smoothed.midY - 0.5
        val offset = max(abs(dx), abs(dy))
        val needsZoom = s.zoom / max(0.01, camera.zoom) > 1.1 && camera.zoom < camera.maximumZoom - 0.05
        closeness = ((1.0 - min(1.0, offset / 0.4)) * (if (needsZoom && !zoomRequested) 0.85 else 1.0)).toFloat()

        val zoomStep = min(s.zoom, camera.maximumZoom) / max(0.01, camera.zoom)
        val zoomWithin = max(0.025, min(zoomWhenWithin, readyExit * 0.8 / max(1.0, zoomStep)))
        // The filtered frame can still be centered after the subject has moved past it.
        val measuredOffset = max(abs(measured.midX - 0.5), abs(measured.midY - 0.5))
        if (needsZoom && !zoomRequested && max(offset, measuredOffset) < zoomWithin) {
            zoomRequested = true; zoomStartedAt = now
            phase = Phase.Zooming; direction = null
            zoomedIn = true; targetPinned = true
            instruction = "Hold steady"
            camera.setZoom(min(s.zoom, camera.maximumZoom))
            return
        }

        // The pre-zoom centering tolerance allows up to 6.8% offset at the final zoom.
        val centered = offset < (if (zoomedIn) readyExit * 0.8 else readyEnter)
        val zoomDone = !needsZoom || zoomRequested
        if (phase == Phase.Zooming && now - zoomStartedAt > 1.2) phase = Phase.Aiming
        if (phase == Phase.Ready) {
            if (offset > readyExit) { phase = Phase.Aiming; centeredSince = null }
        } else if (zoomDone && centered) {
            if (centeredSince == null) centeredSince = now
            if (now - (centeredSince ?: now) >= readyHold) {
                phase = Phase.Ready; direction = null
                instruction = if (camera.zoomsByHand) s.tip else phoneTip(s.tip, zoomedIn)
                if (readyAt == null) readyAt = now
                haptics.medium()
                val handZoom = s.zoom / max(0.01, camera.zoom)
                if (camera.zoomsByHand && handZoom > 1.1) {
                    instruction = handZoomInstruction(handZoom, s.tip)
                    tracker.stop(); token = -1
                    targetPinned = true
                }
            }
        } else {
            centeredSince = null
        }

        if (zoomedIn) {
            targetPinned = phase == Phase.Ready || centered
            if (phase == Phase.Aiming) instruction = if (targetPinned) "Hold steady" else "Follow the arrow"
        }
        if (phase == Phase.Aiming) updateDirection(dx, dy, now)
    }

    private fun updateDirection(dx: Double, dy: Double, now: Double) {
        val length = hypot(dx, dy)
        if (length <= 0.025) { direction = null; return }
        if (now - lastGuidanceChange <= 0.25 && direction != null) return
        direction = Vec(dx / length, dy / length)
        lastGuidanceChange = now
    }

    private fun handZoomInstruction(ratio: Double, tip: String): String {
        val zoom = String.format(java.util.Locale.US, "%.1f", ratio)
        return if (tip.isBlank()) "Zoom the lens in about ${zoom}×, then shoot." else "Zoom the lens in about ${zoom}×. $tip"
    }

    private fun resetSmoothing(rect: NRect, time: Double = Double.NaN) {
        smoothX.reset(rect.midX, time)
        smoothY.reset(rect.midY, time)
    }

    private fun finish(outcome: ShotOutcome) {
        val s = suggestion ?: return
        if (reported) return
        reported = true
        learning?.report(
            ShotResult(
                model = s.provider, technique = s.technique, subject = s.subject, aiZoom = s.zoom, startZoom = startZoom,
                crop = s.frame.width, aspect = aspect, outcome = outcome, reachedReady = readyAt != null,
                secondsToReady = readyAt?.let { it - lockedAt }, userZoom = camera?.zoom,
            ),
        )
    }

    private fun fail(message: String) {
        if (phase.isLocked) finish(ShotOutcome.Lost)
        tracker.stop(); token = -1
        camera?.setAIShotTracker(null)
        phase = Phase.Failed(message); instruction = message; direction = null; frame = null
        zoomedIn = false; targetPinned = false
        haptics.warning()
    }

    private fun cancelWork() {
        job?.cancel(); job = null
        tracker.stop(); token = -1
        zoomRequested = false; zoomSettleUntil = 0.0; centeredSince = null; lowConfidenceSince = null
    }

    companion object {
        const val HAND_ZOOM_LIMIT = 4.0

        internal fun phoneTip(tip: String, zoomed: Boolean): String =
            if (tip.contains(Regex("\\bzoom(?:ing)?\\b", RegexOption.IGNORE_CASE))) {
                if (zoomed) "Hold steady and tap the shutter" else "Center the yellow box"
            } else tip

        fun trackedPart(frame: NRect): NRect {
            val w = max(0.12, frame.width * 0.65)
            val h = max(0.12, frame.height * 0.65)
            return NRect(frame.midX - w / 2, frame.midY - h / 2, w, h)
        }

        fun shot(part: NRect, like: NRect): NRect =
            NRect(part.midX - like.width / 2, part.midY - like.height / 2, like.width, like.height)

        fun isWholeView(s: AIShotSuggestion, zoom: Double): Boolean =
            s.frame.width >= 0.92 && s.frame.height >= 0.92 && s.zoom <= zoom * 1.1

        fun rescale(rect: NRect, ratio: Double): NRect =
            NRect(0.5 + (rect.x - 0.5) * ratio, 0.5 + (rect.y - 0.5) * ratio, rect.width * ratio, rect.height * ratio)
    }
}
