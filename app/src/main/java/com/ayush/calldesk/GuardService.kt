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
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var rec: MediaRecorder? = null
    private var recFile: File? = null
    private var number = "Unknown"
    private var ringAt = 0L
    private var answered = false
    private var engaged = false
    private var recStartedAt = 0L

    private val answerTask = Runnable { answer() }
    private val stopTask = Runnable { finish(true) }

    private val listener = object : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, n: String?) {
            when (state) {
                TelephonyManager.CALL_STATE_RINGING -> if (!answered) {
                    number = if (n.isNullOrBlank()) "Unknown" else n
                    ringAt = System.currentTimeMillis()
                    h.removeCallbacks(answerTask)
                    val s = Store.settings(this@GuardService).optInt("ringSeconds", 15)
                    h.postDelayed(answerTask, s * 1000L)
                }
                TelephonyManager.CALL_STATE_OFFHOOK -> {
                    if (answered && !engaged) { engaged = true; h.postDelayed({ greet() }, 900) }
                    else if (!answered) h.removeCallbacks(answerTask)
                }
                TelephonyManager.CALL_STATE_IDLE -> {
                    h.removeCallbacks(answerTask)
                    if (answered) finish(false)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        telecom = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        tts = TextToSpeech(this) { ttsReady = it == TextToSpeech.SUCCESS }
        tts?.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        val ch = "guard"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ch, "Call guard", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, ch)
            .setContentTitle("CallDesk is on")
            .setContentText("Missed calls will be answered automatically")
            .setSmallIcon(android.R.drawable.sym_call_incoming).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
    }

    override fun onStartCommand(i: Intent?, f: Int, s: Int) = START_STICKY
    override fun onBind(i: Intent?): IBinder? = null

    private fun answer() {
        try {
            if (Store.settings(this).optBoolean("enabled")) { telecom.acceptRingingCall(); answered = true; engaged = false }
        } catch (e: Exception) { }
    }

    private fun greet() {
        val st = Store.settings(this)
        am.mode = AudioManager.MODE_IN_CALL
        am.isSpeakerphoneOn = true
        if (!ttsReady) { startRecording(); return }
        tts?.language = Locale.forLanguageTag(st.optString("lang", "en-IN"))
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onError(id: String?) { h.post { startRecording() } }
            override fun onDone(id: String?) { h.post { startRecording() } }
        })
        tts?.speak(st.optString("greeting"), TextToSpeech.QUEUE_FLUSH, null, "g")
    }

    private fun startRecording() {
        if (!answered || rec != null) return
        try {
            val file = File(Store.recDir(this), "r" + System.currentTimeMillis() + ".m4a")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(48000)
            r.setOutputFile(file.absolutePath)
            r.prepare(); r.start()
            rec = r; recFile = file; recStartedAt = System.currentTimeMillis()
            val secs = Store.settings(this).optInt("recordSeconds", 30)
            h.postDelayed(stopTask, secs * 1000L)
        } catch (e: Exception) { rec = null }
    }

    private fun finish(hangUp: Boolean) {
        if (!answered) return
        h.removeCallbacks(stopTask)
        tts?.stop()
        var dur = 0
        try { rec?.stop() } catch (e: Exception) { }
        try { rec?.release() } catch (e: Exception) { }
        if (rec != null) dur = ((System.currentTimeMillis() - recStartedAt) / 1000).toInt()
        val ok = rec != null && recFile?.exists() == true
        rec = null
        am.isSpeakerphoneOn = false
        am.mode = AudioManager.MODE_NORMAL
        Store.add(this, JSONObject()
            .put("id", ringAt.toString())
            .put("number", number)
            .put("time", ringAt)
            .put("duration", dur)
            .put("file", if (ok) recFile!!.name else ""))
        recFile = null
        answered = false; engaged = false
        if (hangUp && Build.VERSION.SDK_INT >= 28) try { telecom.endCall() } catch (e: Exception) { }
    }

    override fun onDestroy() {
        tm.listen(listener, PhoneStateListener.LISTEN_NONE)
        h.removeCallbacksAndMessages(null)
        tts?.shutdown()
        super.onDestroy()
    }
}
