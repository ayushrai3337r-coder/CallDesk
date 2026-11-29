package com.ayush.calldesk

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.Chronometer
import android.widget.LinearLayout
import android.widget.TextView

@Suppress("DEPRECATION")
class CallActivity : Activity() {
    private lateinit var name: TextView
    private lateinit var state: TextView
    private lateinit var timer: Chronometer
    private lateinit var toolsRow: LinearLayout
    private lateinit var ringRow: LinearLayout
    private lateinit var endRow: LinearLayout
    private lateinit var speaker: Button
    private lateinit var mute: Button
    private var timerOn = false

    private val BG = Color.parseColor("#14171C")
    private val TX = Color.parseColor("#F1F3F6")
    private val MU = Color.parseColor("#9AA3AF")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        textSize = size; setTextColor(color); gravity = Gravity.CENTER
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun button(label: String, color: Int, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 16f; setTextColor(Color.WHITE)
        background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(color) }
        stateListAnimator = null
        layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(6), 0, dp(6), 0) }
        setOnClickListener { action() }
    }

    private fun row(vararg b: Button) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        b.forEach { addView(it) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.statusBarColor = BG
        window.navigationBarColor = BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
            setPadding(dp(20), dp(80), dp(20), dp(36)); gravity = Gravity.CENTER_HORIZONTAL
        }
        name = text(32f, TX, true)
        state = text(16f, MU).apply { setPadding(0, dp(8), 0, 0) }
        timer = Chronometer(this).apply { textSize = 18f; setTextColor(TX); gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(name); root.addView(state); root.addView(timer)
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val grey = Color.parseColor("#2B313A")
        speaker = button("Speaker", grey) {
            val s = CallService.inst
            val on = s?.callAudioState?.route == CallAudioState.ROUTE_SPEAKER
            s?.setAudioRoute(if (on) CallAudioState.ROUTE_EARPIECE else CallAudioState.ROUTE_SPEAKER)
        }
        mute = button("Mute", grey) {
            CallService.inst?.let { s -> s.setMuted(!(s.callAudioState?.isMuted ?: false)) }
        }
        toolsRow = row(speaker, mute)
        ringRow = row(
            button("Decline", Color.parseColor("#D93025")) { CallService.call?.reject(false, null) },
            button("Answer", Color.parseColor("#1E8E3E")) { CallService.call?.answer(VideoProfile.STATE_AUDIO_ONLY) })
        endRow = row(button("End call", Color.parseColor("#D93025")) { CallService.call?.disconnect() })
        root.addView(toolsRow); root.addView(ringRow); root.addView(endRow)
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        CallService.onChange = { runOnUiThread { refresh() } }
        refresh()
    }

    override fun onDestroy() {
        CallService.onChange = null
        super.onDestroy()
    }

    private fun refresh() {
        val c = CallService.call
        if (c == null) { if (!isFinishing) finish(); return }
        name.text = CallService.label(c)
        val s = c.state
        val ringing = s == Call.STATE_RINGING
        val live = s == Call.STATE_ACTIVE || s == Call.STATE_HOLDING
        ringRow.visibility = if (ringing) View.VISIBLE else View.GONE
        endRow.visibility = if (ringing) View.GONE else View.VISIBLE
        toolsRow.visibility = if (live) View.VISIBLE else View.GONE
        timer.visibility = if (live) View.VISIBLE else View.GONE
        state.text = when {
            ringing -> "Incoming call"
            s == Call.STATE_ACTIVE && CallService.botActive -> "Assistant is taking a message"
            s == Call.STATE_ACTIVE -> "Connected"
            s == Call.STATE_HOLDING -> "On hold"
            s == Call.STATE_DISCONNECTING || s == Call.STATE_DISCONNECTED -> "Call ended"
            else -> "Calling"
        }
        if (live && !timerOn) {
            val t0 = c.details.connectTimeMillis
            timer.base = SystemClock.elapsedRealtime() - (if (t0 > 0) System.currentTimeMillis() - t0 else 0L)
            timer.start(); timerOn = true
        }
        val a = CallService.inst?.callAudioState
        speaker.text = if (a?.route == CallAudioState.ROUTE_SPEAKER) "Speaker on" else "Speaker"
        mute.text = if (a?.isMuted == true) "Muted" else "Mute"
    }
}
