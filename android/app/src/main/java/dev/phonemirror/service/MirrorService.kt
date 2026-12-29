package dev.phonemirror.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import dev.phonemirror.Prefs
import dev.phonemirror.capture.AudioCapture
import dev.phonemirror.capture.AudioMode
import dev.phonemirror.capture.ScreenEncoder
import dev.phonemirror.net.PcInfo
import dev.phonemirror.net.StreamClient
import dev.phonemirror.protocol.Framing
import dev.phonemirror.protocol.Hello
import dev.phonemirror.session.MirrorSession
import dev.phonemirror.R
import dev.phonemirror.privacy.Privacy
import dev.phonemirror.session.Preset
import dev.phonemirror.session.SessionState
import dev.phonemirror.ui.Controller
import dev.phonemirror.ui.SessionUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.net.InetAddress

/** Foreground service (type mediaProjection) that owns one mirroring session. */
class MirrorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var projection: MediaProjection? = null
    private var session: MirrorSession? = null
    private var client: StreamClient? = null
    private var audioMode: AudioMode? = null
    /** True once Android reported a captured-content size different from the display (single-app share). */
    private var singleApp = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSession(); return START_NOT_STICKY
        }
        if (intent == null || projection != null) return START_NOT_STICKY
        startInForeground()
        AudioMode(this).restore() // leftover from a session that was killed
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val data: Intent = intent.getParcelableExtra(EXTRA_RESULT_DATA) ?: run { stopSelf(); return START_NOT_STICKY }
        val pc = PcInfo(
            intent.getStringExtra(EXTRA_PC_ID)!!, intent.getStringExtra(EXTRA_PC_NAME)!!,
            InetAddress.getByName(intent.getStringExtra(EXTRA_PC_HOST)), intent.getIntExtra(EXTRA_PC_PORT, Framing.PORT),
        )
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = runCatching { mpm.getMediaProjection(resultCode, data) }.getOrNull()
            ?: run { Controller.state.value = SessionUi.Failed(R.string.error_capture_denied); stopSession(keepUiState = true); return START_NOT_STICKY }
        projection = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSession() }
            override fun onCapturedContentResize(width: Int, height: Int) {
                val (dw, dh, _) = screenSize()
                singleApp = !(width == dw && height == dh) && !(width == dh && height == dw)
                session?.onSourceSizeChanged(width, height)
            }
            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                session?.onVisibilityChanged(isVisible)
            }
        }, Handler(Looper.getMainLooper()))
        connectAndRun(proj, pc)
        return START_NOT_STICKY
    }

    private fun connectAndRun(proj: MediaProjection, pc: PcInfo) = scope.launch(
        kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
            Controller.state.value = SessionUi.Failed(R.string.error_generic, e.message)
            stopSession(keepUiState = true)
        },
    ) {
        val prefs = Prefs(this@MirrorService)
        Controller.state.value = SessionUi.Connecting
        val c = StreamClient()
        client = c
        val ack = try {
            c.connect(pc, Hello(Framing.PROTOCOL_VERSION, prefs.deviceId, Controller.deviceName()))
        } catch (e: Exception) {
            Controller.state.value = SessionUi.Failed(R.string.error_connect, e.message)
            stopSession(keepUiState = true); return@launch
        }
        if (!ack.accepted) {
            Controller.state.value = SessionUi.Failed(Controller.refusal(ack.reason))
            stopSession(keepUiState = true); return@launch
        }
        prefs.lastPcId = pc.id
        val (w, h, dpi) = screenSize()
        val mode = AudioMode(this@MirrorService).also { audioMode = it }
        val s = MirrorSession(
            c, ScreenEncoder(proj, dpi), AudioCapture(proj), w, h, Preset.fromKey(prefs.preset), scope,
            onAudioMode = { m -> prefs.audioMode = m; Controller.audioMode.value = m },
            onPreset = { p -> prefs.preset = p; Controller.preset.value = p },
        )
        session = s
        launch { c.localKeyframeRequests.collect { s.requestKeyframe() } }
        Privacy.state.setPrivateApps(prefs.privateApps)
        s.setPrivate(Privacy.state.isPrivate.value)
        s.start()
        launch { Privacy.state.isPrivate.collect { s.setPrivate(it) } }
        Controller.audioMode.value = prefs.audioMode
        launch { Controller.audioMode.collect { m -> mode.apply(m) } }
        Controller.preset.value = prefs.preset
        launch { Controller.preset.collect { p -> s.setPreset(Preset.fromKey(p)) } }
        val dm = getSystemService(android.hardware.display.DisplayManager::class.java)
        val rotationListener = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) {}
            override fun onDisplayRemoved(id: Int) {}
            override fun onDisplayChanged(id: Int) {
                if (id != android.view.Display.DEFAULT_DISPLAY) return
                val (nw, nh, _) = screenSize()
                // in single-app mode onCapturedContentResize reports the real size; full-screen follows the display
                if (Build.VERSION.SDK_INT < 34 || !singleApp) s.onSourceSizeChanged(nw, nh)
            }
        }
        dm.registerDisplayListener(rotationListener, Handler(Looper.getMainLooper()))
        launch { try { kotlinx.coroutines.awaitCancellation() } finally { dm.unregisterDisplayListener(rotationListener) } }
        Controller.state.value = SessionUi.Running(pc.name)
        val end = s.state.first { it == SessionState.Stopped || it == SessionState.Lost || it == SessionState.Failed }
        when (end) {
            SessionState.Lost -> Controller.state.value = SessionUi.Failed(R.string.error_lost)
            SessionState.Failed -> Controller.state.value = SessionUi.Failed(R.string.error_capture_failed)
            else -> {}
        }
        stopSession(keepUiState = end != SessionState.Stopped)
    }

    private fun screenSize(): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val dpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            Triple(b.width(), b.height(), dpi)
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            Triple(m.widthPixels, m.heightPixels, dpi)
        }
    }

    private fun stopSession(keepUiState: Boolean = false) {
        session?.stop(); session = null
        audioMode?.restore(); audioMode = null
        client?.close(); client = null
        projection?.let { p -> projection = null; runCatching { p.stop() } }
        if (!keepUiState) Controller.state.value = SessionUi.Idle
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (projection != null) stopSession()
        scope.cancel()
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MirrorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mirror)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.notification_stop), stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIFICATION_ID, n)
    }

    companion object {
        const val ACTION_STOP = "dev.phonemirror.STOP"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        const val EXTRA_PC_ID = "pcId"
        const val EXTRA_PC_NAME = "pcName"
        const val EXTRA_PC_HOST = "pcHost"
        const val EXTRA_PC_PORT = "pcPort"
        private const val CHANNEL = "mirror"
        private const val NOTIFICATION_ID = 1

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, MirrorService::class.java).setAction(ACTION_STOP))
        }
    }
}
