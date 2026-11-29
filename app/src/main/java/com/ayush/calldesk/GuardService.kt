package com.ayush.calldesk

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import org.json.JSONObject
import java.io.File
import java.util.Locale

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class GuardService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var tm: TelephonyManager
    private lateinit var telecom: TelecomManager
    private lateinit var am: AudioManager
    private lateinit var pm: PowerManager
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var rec: MediaRecorder? = null
    private var recFile: File? = null
    private var recStart = 0L
    private var srcIdx = 0
    private var number = "Unknown"
    private var ringAt = 0L
    private var answered = false
    private var engaged = false
    private var saved = false
    private var wl: PowerManager.WakeLock? = null
    private var oldVoice = -1
    private var oldMusic = -1
    private var voiceRoute = true

    private val sources = intArrayOf(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC,
        MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.CAMCORDER)

    private val answerTask = Runnable { answer() }
    private val greetTask = Runnable { greet() }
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

    private val listener = object : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, n: String?) {
            when (state) {
                TelephonyManager.CALL_STATE_RINGING -> if (!answered) {
                    number = if (n.isNullOrBlank()) "Unknown" else n
                    ringAt = System.currentTimeMillis()
                    h.removeCallbacks(answerTask)
                    h.postDelayed(answerTask, Store.settings(this@GuardService).optInt("ringSeconds", 15) * 1000L)
                }
                TelephonyManager.CALL_STATE_OFFHOOK -> {
                    if (answered && !engaged) { engaged = true; h.postDelayed(greetTask, 700) }
                    else if (!answered) h.removeCallbacks(answerTask)
                }
                TelephonyManager.CALL_STATE_IDLE -> {
                    h.removeCallbacks(answerTask)
                    if (answered) { saveEntry(); cleanup() }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        telecom = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        tts = TextToSpeech(this) { ttsReady = it == TextToSpeech.SUCCESS }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onError(id: String?) { h.post { spoken(id) } }
            override fun onDone(id: String?) { h.post { spoken(id) } }
        })
        val ch = "guard"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "Call answering", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, ch)
            .setContentTitle("CallDesk is on")
            .setSmallIcon(android.R.drawable.sym_call_incoming).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
    }

    override fun onStartCommand(i: Intent?, f: Int, s: Int) = START_STICKY
    override fun onBind(i: Intent?): IBinder? = null

    private fun answer() {
        try {
            if (Store.settings(this).optBoolean("enabled")) {
                telecom.acceptRingingCall()
                answered = true; engaged = false; saved = false
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calldesk:call").also { it.acquire(4 * 60 * 1000L) }
            }
        } catch (e: Exception) { }
    }

    private fun route(on: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                if (on) am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let { am.setCommunicationDevice(it) }
                else am.clearCommunicationDevice()
            } else am.isSpeakerphoneOn = on
        } catch (e: Exception) { }
    }

    private fun greet() {
        if (!answered) return
        val st = Store.settings(this)
        voiceRoute = st.optString("route", "voice") == "voice"
        oldVoice = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
        oldMusic = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        try {
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL), 0)
            if (!voiceRoute) am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        } catch (e: Exception) { }
        route(true)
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
        if (!answered) return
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
        if (saved || !answered) return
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
        if (Build.VERSION.SDK_INT >= 28) try { telecom.endCall() } catch (e: Exception) { }
        cleanup()
    }

    private fun cleanup() {
        h.removeCallbacks(stopTask); h.removeCallbacks(hangTask); h.removeCallbacks(greetTask)
        h.removeCallbacks(primeTask); h.removeCallbacks(probeTask)
        tts?.stop()
        route(false)
        try {
            if (oldVoice >= 0) am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, oldVoice, 0)
            if (oldMusic >= 0) am.setStreamVolume(AudioManager.STREAM_MUSIC, oldMusic, 0)
        } catch (e: Exception) { }
        oldVoice = -1; oldMusic = -1
        try { if (wl?.isHeld == true) wl?.release() } catch (e: Exception) { }
        answered = false; engaged = false; saved = false; recStart = 0L; recFile = null
    }

    override fun onDestroy() {
        tm.listen(listener, PhoneStateListener.LISTEN_NONE)
        h.removeCallbacksAndMessages(null)
        tts?.shutdown()
        super.onDestroy()
    }

    companion object { const val CLOSING = "Thank you. I will pass your message to Ayush. Goodbye." }
}
