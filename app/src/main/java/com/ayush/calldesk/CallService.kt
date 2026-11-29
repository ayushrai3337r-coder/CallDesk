package com.ayush.calldesk

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import org.json.JSONObject
import java.io.File
import java.util.Locale

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class CallService : InCallService() {
    companion object {
        var inst: CallService? = null
        var call: Call? = null
        var botActive = false
        var onChange: (() -> Unit)? = null
        const val CH = "incoming"
        const val NOTIF = 11
        const val CLOSING = "Thank you. I will pass your message to Ayush. Goodbye."
        fun label(c: Call): String {
            val n = c.details.handle?.schemeSpecificPart
            return if (n.isNullOrBlank()) "Unknown" else n
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var am: AudioManager
    private lateinit var nm: NotificationManager
    private lateinit var pm: PowerManager
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var botCall: Call? = null
    private var engaged = false
    private var saved = false
    private var rec: MediaRecorder? = null
    private var recFile: File? = null
    private var recStart = 0L
    private var srcIdx = 0
    private var number = "Unknown"
    private var ringAt = 0L
    private var wl: PowerManager.WakeLock? = null
    private var oldVoice = -1
    private var oldMusic = -1
    private var voiceRoute = true

    private val sources = intArrayOf(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC,
        MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.CAMCORDER)

    private val answerTask = Runnable {
        val c = call ?: return@Runnable
        if (c.state == Call.STATE_RINGING && Store.settings(this).optBoolean("enabled")) {
            botCall = c; botActive = true; engaged = false; saved = false
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calldesk:call").also { it.acquire(4 * 60 * 1000L) }
            c.answer(VideoProfile.STATE_AUDIO_ONLY)
            onChange?.invoke()
        }
    }
    private val greetTask = Runnable { greet() }
    private val startTask = Runnable { startAudio() }
    private val primeTask = Runnable { try { rec?.maxAmplitude } catch (e: Exception) { } }
    private val probeTask = Runnable {
        val amp = try { rec?.maxAmplitude ?: -1 } catch (e: Exception) { -1 }
        if (rec != null && amp == 0 && srcIdx + 1 < sources.size) startRecording(srcIdx + 1)
    }
    private val stopTask = Runnable {
        saveEntry()
        say(CLOSING, "c")
        h.postDelayed(hangTask, 8000)
    }
    private val hangTask = Runnable { hang() }

    private val cb = object : Call.Callback() {
        override fun onStateChanged(c: Call, state: Int) {
            if (state != Call.STATE_RINGING) { h.removeCallbacks(answerTask); nm.cancel(NOTIF) }
            if (c === botCall && state == Call.STATE_ACTIVE && !engaged) { engaged = true; h.postDelayed(greetTask, 800) }
            if (c === botCall && state == Call.STATE_DISCONNECTED) { saveEntry(); cleanup() }
            onChange?.invoke()
        }
    }

    private val ttsListener = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onError(id: String?) { h.post { spoken(id) } }
        override fun onDone(id: String?) { h.post { spoken(id) } }
    }

    override fun onCreate() {
        super.onCreate()
        inst = this
        am = getSystemService(AudioManager::class.java)
        nm = getSystemService(NotificationManager::class.java)
        pm = getSystemService(PowerManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Incoming calls", NotificationManager.IMPORTANCE_HIGH)
            .apply { setSound(null, null) })
        tts = TextToSpeech(applicationContext) { s ->
            ttsReady = s == TextToSpeech.SUCCESS
            if (ttsReady) tts?.setOnUtteranceProgressListener(ttsListener)
        }
    }

    override fun onDestroy() {
        inst = null
        h.removeCallbacksAndMessages(null)
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onCallAdded(c: Call) {
        super.onCallAdded(c)
        call = c
        c.registerCallback(cb)
        if (c.state == Call.STATE_RINGING) {
            number = label(c); ringAt = System.currentTimeMillis()
            val st = Store.settings(this)
            if (st.optBoolean("enabled")) h.postDelayed(answerTask, st.optInt("ringSeconds", 15) * 1000L)
            showIncoming()
        } else openUi()
        onChange?.invoke()
    }

    override fun onCallRemoved(c: Call) {
        super.onCallRemoved(c)
        c.unregisterCallback(cb)
        if (c === botCall) { saveEntry(); cleanup() }
        if (call === c) call = null
        h.removeCallbacks(answerTask); nm.cancel(NOTIF)
        onChange?.invoke()
    }

    override fun onCallAudioStateChanged(a: CallAudioState?) { onChange?.invoke() }

    private fun uiIntent() = Intent(this, CallActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

    private fun openUi() { try { startActivity(uiIntent()) } catch (e: Exception) { } }

    private fun showIncoming() {
        val pi = PendingIntent.getActivity(this, 0, uiIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIF, Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Incoming call").setContentText(number)
            .setCategory(Notification.CATEGORY_CALL).setOngoing(true)
            .setContentIntent(pi).setFullScreenIntent(pi, true).build())
        openUi()
    }

    private fun greet() {
        val c = botCall ?: return
        if (c.state != Call.STATE_ACTIVE) return
        voiceRoute = Store.settings(this).optString("route", "voice") == "voice"
        oldVoice = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
        oldMusic = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        try {
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL), 0)
            if (!voiceRoute) am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        } catch (e: Exception) { }
        setMuted(false)
        setAudioRoute(CallAudioState.ROUTE_SPEAKER)
        h.postDelayed(startTask, 500)
    }

    private fun startAudio() {
        if (botCall == null) return
        val st = Store.settings(this)
        startRecording(0)
        tts?.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(if (voiceRoute) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts?.language = Locale.forLanguageTag(st.optString("lang", "en-IN"))
        tts?.setSpeechRate(0.95f)
        say(st.optString("greeting"), "g")
    }

    private fun say(text: String, id: String) {
        if (!ttsReady) { spoken(id); return }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun spoken(id: String?) {
        if (botCall == null) return
        if (id == "g") {
            try {
                val tg = ToneGenerator(if (voiceRoute) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC, 100)
                tg.startTone(ToneGenerator.TONE_PROP_BEEP, 250)
                h.postDelayed({ tg.release() }, 500)
            } catch (e: Exception) { }
            h.postDelayed(stopTask, Store.settings(this).optInt("recordSeconds", 30) * 1000L)
        } else if (id == "c") hang()
    }

    private fun startRecording(idx: Int) {
        try { rec?.stop() } catch (e: Exception) { }
        try { rec?.release() } catch (e: Exception) { }
        rec = null
        h.removeCallbacks(primeTask); h.removeCallbacks(probeTask)
        try {
            val file = File(Store.recDir(this), "r$ringAt.m4a")
            file.delete()
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            r.setAudioSource(sources[idx])
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(48000)
            r.setOutputFile(file.absolutePath)
            r.prepare(); r.start()
            rec = r; recFile = file; srcIdx = idx
            if (recStart == 0L) recStart = System.currentTimeMillis()
            h.postDelayed(primeTask, 700)
            h.postDelayed(probeTask, 2500)
        } catch (e: Exception) {
            rec = null
            if (idx + 1 < sources.size) startRecording(idx + 1)
        }
    }

    private fun saveEntry() {
        if (saved || botCall == null) return
        saved = true
        h.removeCallbacks(stopTask); h.removeCallbacks(probeTask); h.removeCallbacks(primeTask)
        val had = rec != null
        try { rec?.stop() } catch (e: Exception) { }
        try { rec?.release() } catch (e: Exception) { }
        rec = null
        val ok = had && recFile?.exists() == true
        val dur = if (had) ((System.currentTimeMillis() - recStart) / 1000).toInt() else 0
        Store.add(this, JSONObject()
            .put("id", ringAt.toString()).put("number", number).put("time", ringAt)
            .put("duration", dur).put("file", if (ok) recFile!!.name else ""))
    }

    private fun hang() {
        saveEntry()
        try { botCall?.disconnect() } catch (e: Exception) { }
        cleanup()
    }

    private fun cleanup() {
        h.removeCallbacks(stopTask); h.removeCallbacks(hangTask); h.removeCallbacks(greetTask)
        h.removeCallbacks(startTask); h.removeCallbacks(primeTask); h.removeCallbacks(probeTask)
        tts?.stop()
        try {
            if (oldVoice >= 0) am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, oldVoice, 0)
            if (oldMusic >= 0) am.setStreamVolume(AudioManager.STREAM_MUSIC, oldMusic, 0)
        } catch (e: Exception) { }
        oldVoice = -1; oldMusic = -1
        try { if (wl?.isHeld == true) wl?.release() } catch (e: Exception) { }
        botCall = null; botActive = false; engaged = false; saved = false; recStart = 0L; recFile = null
    }
}
