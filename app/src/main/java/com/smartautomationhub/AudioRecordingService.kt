package com.smartautomationhub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.widget.Toast
import java.io.File

class AudioRecordingService : Service() {
    private var recorder: MediaRecorder? = null
    private var output: File? = null
    private val channelId = "hub_audio_recording"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_START -> startRecording()
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (recorder != null) return
        createChannel()
        val stopIntent = Intent(this, AudioRecordingService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 42, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Smart Hub audio recording")
            .setContentText("Recording is active. Tap Stop to finish.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", pending)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(42, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(42, notification)

        try {
            val dir = File(getExternalFilesDir(null), "Recordings").apply { mkdirs() }
            output = File(dir, "Audio_${System.currentTimeMillis()}.m4a")
            val r = newRecorder()
            recorder = r
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128000)
            r.setAudioSamplingRate(44100)
            r.setOutputFile(output!!.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            try { recorder?.reset(); recorder?.release() } catch (_: Exception) { }
            recorder = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            Toast.makeText(this, "Audio recording could not start. Check microphone permission.", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopRecording() {
        val wasRecording = recorder != null
        var saved = false
        try {
            recorder?.stop()
            saved = output?.let { it.exists() && it.length() > 0L } == true
        } catch (_: Exception) { output?.delete() }
        try { recorder?.reset(); recorder?.release() } catch (_: Exception) { }
        recorder = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        if (saved) Toast.makeText(this, "Recording saved in Smart Automation Hub/Recordings.", Toast.LENGTH_LONG).show()
        else if (wasRecording) Toast.makeText(this, "Recording could not be saved. Please try again.", Toast.LENGTH_LONG).show()
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "Audio recording", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        if (recorder != null) stopRecording()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.smartautomationhub.AUDIO_START"
        const val ACTION_STOP = "com.smartautomationhub.AUDIO_STOP"
    }
}
