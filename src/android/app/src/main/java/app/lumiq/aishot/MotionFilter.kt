package app.lumiq.aishot

import kotlin.math.PI
import kotlin.math.abs

class OneEuroFilter(
    private val minCutoff: Double,
    private val beta: Double,
    private val derivativeCutoff: Double = 1.0,
) {
    private var value = 0.0
    private var speed = 0.0
    private var lastTime = Double.NaN

    val isPrimed get() = !lastTime.isNaN()

    fun reset(to: Double? = null, time: Double = Double.NaN) {
        speed = 0.0
        if (to == null) { lastTime = Double.NaN; return }
        value = to
        lastTime = time
    }

    fun filter(input: Double, time: Double): Double {
        if (lastTime.isNaN()) {
            value = input; speed = 0.0; lastTime = time
            return input
        }
        val dt = (time - lastTime).coerceIn(1e-3, 0.5)
        lastTime = time
        val rawSpeed = (input - value) / dt
        speed += alpha(derivativeCutoff, dt) * (rawSpeed - speed)
        val cutoff = minCutoff + beta * abs(speed)
        value += alpha(cutoff, dt) * (input - value)
        return value
    }

    private fun alpha(cutoff: Double, dt: Double): Double {
        val tau = 1.0 / (2 * PI * cutoff)
        return 1.0 / (1.0 + tau / dt)
    }
}

data class DeviceTilt(val base: Float = 0f, val tilt: Float = 0f) {
    val isLevel: Boolean get() = abs(tilt) < 1.5f
}

object LevelMath {
    fun wrap(degrees: Float): Float {
        var a = degrees % 360f
        if (a <= -180f) a += 360f
        if (a > 180f) a -= 360f
        return a
    }

    fun smooth(previous: Float, measured: Float, alpha: Float): Float = wrap(previous + wrap(measured - previous) * alpha)

    fun base(roll: Float, previousBase: Float): Float {
        if (abs(wrap(roll - previousBase)) <= 55f) return previousBase
        return wrap(Math.round(roll / 90f) * 90f)
    }

    fun tilt(roll: Float, previousBase: Float): DeviceTilt {
        val base = base(roll, previousBase)
        return DeviceTilt(base, wrap(roll - base))
    }
}
