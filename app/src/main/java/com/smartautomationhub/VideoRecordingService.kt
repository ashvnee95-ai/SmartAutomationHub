package com.smartautomationhub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Size
import android.view.Surface
import android.widget.Toast
import java.io.File

class VideoRecordingService : Service() {
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var recorder: MediaRecorder? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var output: File? = null
    @Volatile private var stopRequested = false
    private val channelId = "hub_video_recording"

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopCapture() else if (intent?.action == ACTION_START) startCapture()
        return START_NOT_STICKY
    }

    private fun startCapture() {
        if (camera != null || recorder != null) return
        stopRequested = false
        createChannel()
        val stop = Intent(this, VideoRecordingService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 43, stop, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = newNotificationBuilder()
        val built = notification.setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Smart Hub video recording")
            .setContentText("Camera recording is active. Tap Stop to finish.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", pending).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(43, built, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(43, built)

        try {
            worker = HandlerThread("HubVideoCamera").also { it.start() }
            handler = Handler(worker!!.looper)
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.first()
            val characteristics = manager.getCameraCharacteristics(cameraId)
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
            val size = sizes.firstOrNull { it.width == 1280 && it.height == 720 } ?: sizes.maxByOrNull { it.width * it.height }
                ?: Size(640, 480)

            val dir = File(getExternalFilesDir(null), "Recordings").apply { mkdirs() }
            output = File(dir, "Video_${System.currentTimeMillis()}.mp4")
            val mr = newRecorder()
            recorder = mr
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setOutputFile(output!!.absolutePath)
            mr.setVideoEncodingBitRate(5_000_000)
            mr.setVideoFrameRate(30)
            mr.setVideoSize(size.width, size.height)
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(128000)
            mr.setAudioSamplingRate(44100)
            mr.prepare()

            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (stopRequested || recorder !== mr) { device.close(); return }
                    camera = device
                    val surface = mr.surface
                    device.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(configured: CameraCaptureSession) {
                            if (stopRequested || recorder !== mr || camera !== device) { configured.close(); return }
                            session = configured
                            try {
                                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                                    addTarget(surface)
                                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                }.build()
                                configured.setRepeatingRequest(request, null, handler)
                                mr.start()
                            } catch (_: Exception) { stopCapture() }
                        }
                        override fun onConfigureFailed(failed: CameraCaptureSession) { stopCapture() }
                    }, handler)
                }
                override fun onDisconnected(device: CameraDevice) { device.close(); stopCapture() }
                override fun onError(device: CameraDevice, error: Int) { device.close(); stopCapture() }
            }, handler)
        } catch (_: Exception) {
            stopCapture()
            Toast.makeText(this, "Video could not start. Check camera/microphone permission.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun newNotificationBuilder(): Notification.Builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()

    private fun stopCapture() {
        stopRequested = true
        val wasRecording = recorder != null
        try { session?.stopRepeating() } catch (_: Exception) { }
        try { session?.close() } catch (_: Exception) { }
        session = null
        try { camera?.close() } catch (_: Exception) { }
        camera = null
        var saved = false
        try {
            recorder?.stop()
            saved = output?.let { it.exists() && it.length() > 0L } == true
        } catch (_: Exception) { output?.delete() }
        try { recorder?.reset(); recorder?.release() } catch (_: Exception) { }
        recorder = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        worker?.quitSafely()
        worker = null
        handler = null
        if (saved) Toast.makeText(this, "Video saved in Smart Automation Hub/Recordings.", Toast.LENGTH_LONG).show()
        else if (wasRecording) Toast.makeText(this, "Video could not be saved. Please try again.", Toast.LENGTH_LONG).show()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "Video recording", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        if (camera != null || recorder != null) stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.smartautomationhub.VIDEO_START"
        const val ACTION_STOP = "com.smartautomationhub.VIDEO_STOP"
    }
}
