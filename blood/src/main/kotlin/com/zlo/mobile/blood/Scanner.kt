package com.zlo.mobile.blood

import android.app.Activity
import android.app.Dialog
import android.graphics.Outline
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.TextView

/** The camera over the page, until it has seen a code or the person closes it. */
class Scanner(activity: Activity, private val gone: () -> Unit, private val found: (String) -> Unit) {
    private val picture = TextureView(activity)
    private val camera = QrCamera(activity, picture) { text -> close(); found(text) }
    private val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar)

    init {
        val dp = activity.resources.displayMetrics.density
        fun px(n: Int) = (n * dp).toInt()
        fun words(text: String, size: Float, ink: Int) = TextView(activity).apply { this.text = text; textSize = size; setTextColor(ink); gravity = Gravity.CENTER; setPadding(px(24), px(16), px(24), px(16)) }
        val side = minOf(activity.resources.displayMetrics.widthPixels, activity.resources.displayMetrics.heightPixels) - px(48)
        picture.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, 20 * dp)
        }
        picture.clipToOutline = true
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF050505.toInt())
            addView(picture, LinearLayout.LayoutParams(side, side))
            addView(words("Point at the QR code in ZLO → Settings → Computers.", 15f, 0xFF9E9E9E.toInt()))
            addView(words("Cancel", 16f, 0xFFEDEDED.toInt()).apply { isClickable = true; setOnClickListener { dialog.dismiss() } })
        }
        dialog.setContentView(column)
        dialog.setOnDismissListener { camera.stop(); gone() }
        dialog.show()
    }

    fun start() = camera.start()
    fun stop() = camera.stop()
    fun close() = dialog.dismiss()
}
