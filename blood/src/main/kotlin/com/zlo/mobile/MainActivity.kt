package com.zlo.mobile

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import com.zlo.mobile.blood.Bridge
import com.zlo.mobile.blood.Engine
import com.zlo.mobile.blood.Monitor
import com.zlo.mobile.blood.Screen
import org.bloodlang.ui.BloodView

/** The app's one window. Blood draws all of it and keeps its state (`phone/`). */
class MainActivity : Activity() {
    private lateinit var screen: Screen
    private lateinit var view: BloodView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        System.loadLibrary("zlo")
        Bridge.keep(cacheDir.resolve("garden.vk").path)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        val engine = Engine.of(this)
        view = BloodView(this, BloodView.Blending.SRGB)
        // The screen's highest rate is asked for only while the camera flies (`RATE`).
        view.setBoostAnimations(false)
        view.setDarkStatusBarIcons(isLight(resources.configuration))
        screen = Screen(this, engine, view, view::postEvent)
        Bridge.screen = screen
        setContentView(view)
        screen.begin(isLight(resources.configuration), if (state == null) intent?.dataString else null)
        if (engine.alerts.preferences.value.backgroundMonitorEnabled) Monitor.sync(this, true)
    }

    private fun isLight(c: Configuration) = c.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        window.setBackgroundDrawableResource(R.color.ground)
        view.setDarkStatusBarIcons(isLight(c))
        screen.light(isLight(c))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let(screen::linked)
    }

    override fun onStart() { super.onStart(); screen.show() }
    override fun onStop() { screen.hide(); super.onStop() }

    override fun onDestroy() {
        if (Bridge.screen === screen) Bridge.screen = null
        screen.end()
        super.onDestroy()
    }

    @Deprecated("The replacement needs a library this app does without")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) { if (result == RESULT_OK) screen.chosen(request, data) }

    override fun onRequestPermissionsResult(request: Int, names: Array<out String>, granted: IntArray) =
        screen.allowed(request, granted.firstOrNull() == PackageManager.PERMISSION_GRANTED)
}
