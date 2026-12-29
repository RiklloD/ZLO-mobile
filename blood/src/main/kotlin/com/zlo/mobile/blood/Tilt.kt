package com.zlo.mobile.blood

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs

/**
 * How far the phone leans from the way it is held, in thousandths of a radian sideways and back: the garden's camera
 * leans with it, so its depth is felt. It listens only while the garden asks (`TILT`), and tells of real moves only.
 */
class Tilt(context: Context, private val tell: (Int, Int) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private var on = false
    private var x = 0f
    private var y = 0f
    private var restX = 0f
    private var restY = 0f
    private var told = 0 to 0
    private var first = true

    fun start() {
        if (on || sensor == null) return
        on = true
        first = true
        manager?.registerListener(this, sensor, 33_000)
    }

    fun stop() {
        if (!on) return
        on = false
        manager?.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val nowX = e.values[0] / SensorManager.GRAVITY_EARTH
        val nowY = e.values[1] / SensorManager.GRAVITY_EARTH
        if (first) { first = false; x = nowX; y = nowY; restX = nowX; restY = nowY; return }
        x += (nowX - x) * 0.2f
        y += (nowY - y) * 0.2f
        // The way it is held becomes the new rest, slowly.
        restX += (x - restX) * 0.01f
        restY += (y - restY) * 0.01f
        val next = (((x - restX) * 2600).toInt().coerceIn(-1000, 1000)) to (((y - restY) * 2600).toInt().coerceIn(-1000, 1000))
        if (abs(next.first - told.first) < 25 && abs(next.second - told.second) < 25) return
        told = next
        tell(next.first, next.second)
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
}
