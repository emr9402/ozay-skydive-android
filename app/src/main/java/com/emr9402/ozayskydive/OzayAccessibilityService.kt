package com.emr9402.ozayskydive

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class OzayAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: OzayAccessibilityService? = null

        private const val CONFIRM_TIMEOUT_SECONDS = 45L
        private const val CONFIRM_VOICE_TIMEOUT_MS = 7000L
        private const val VOICE_SILENCE_COMMIT_MS = 2400L
        private const val MAX_AGENT_STEPS = 20
        private const val SOM_TARGET_WIDTH = 720
        private const val SOM_JPEG_QUALITY = 72
        private const val MAX_SOM_NODES = 65

        private val APP_ALIASES: Map<String, List<String>> = mapOf(
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "whatsapp business" to listOf("com.whatsapp.w4b", "com.whatsapp"),
            "wp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "instagram" to listOf("com.instagram.android"),
            "insta" to listOf("com.instagram.android"),
            "youtube" to listOf("com.google.android.youtube"),
            "yt" to listOf("com.google.android.youtube"),
            "youtube music" to listOf("com.google.android.apps.youtube.music"),
            "youtube muzik" to listOf("com.google.android.apps.youtube.music"),
            "yt music" to listOf("com.google.android.apps.youtube.music"),
            "yt muzik" to listOf("com.google.android.apps.youtube.music"),
            "ytmusic" to listOf("com.google.android.apps.youtube.music"),
            "spotify" to listOf("com.spotify.music"),
            "spoti" to listOf("com.spotify.music"),
            "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
            "tik tok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
            "chrome" to listOf("com.android.chrome"),
            "ayarlar" to listOf("com.android.settings"),
            "haritalar" to listOf("com.google.android.apps.maps"),
            "google haritalar" to listOf("com.google.android.apps.maps"),
            "google maps" to listOf("com.google.android.apps.maps"),
            "maps" to listOf("com.google.android.apps.maps"),
            "kamera" to listOf("com.sec.android.app.camera", "com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera"),
            "galeri" to listOf("com.sec.android.gallery3d", "com.google.android.apps.photos"),
            "fotograflar" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d"),
            "gmail" to listOf("com.google.android.gm"),
            "mail" to listOf("com.google.android.gm"),
            "e posta" to listOf("com.google.android.gm"),
            "eposta" to listOf("com.google.android.gm"),
            "telegram" to listOf("org.telegram.messenger"),
            "discord" to listOf("com.discord"),
            "twitter" to listOf("com.twitter.android"),
            "x" to listOf("com.twitter.android"),
            "play store" to listOf("com.android.vending"),
            "playstore" to listOf("com.android.vending"),
            "mesajlar" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"),
            "telefon" to listOf("com.samsung.android.dialer", "com.google.android.dialer", "com.android.dialer"),
            "rehber" to listOf("com.samsung.android.app.contacts", "com.google.android.contacts", "com.android.contacts"),
            "kisiler" to listOf("com.samsung.android.app.contacts", "com.google.android.contacts", "com.android.contacts"),
            "dosyalar" to listOf("com.sec.android.app.myfiles", "com.google.android.apps.nbu.files", "com.android.documentsui"),
            "takvim" to listOf("com.samsung.android.calendar", "com.google.android.calendar"),
            "hesap makinesi" to listOf("com.sec.android.app.popupcalculator", "com.google.android.calculator"),
            "saat" to listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock"),
            "alarm" to listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock"),
            "notlar" to listOf("com.samsung.android.app.notes", "com.google.android.keep"),
            "not" to listOf("com.samsung.android.app.notes", "com.google.android.keep"),
            "trendyol" to listOf("trendyol.com"),
            "hepsiburada" to listOf("com.pozitron.hepsiburada"),
            "sahibinden" to listOf("com.sahibinden"),
            "yemeksepeti" to listOf("com.inovel.app.yemeksepeti"),
            "getir" to listOf("com.getir"),
            "netflix" to listOf("com.netflix.mediaclient"),
            "e devlet" to listOf("tr.gov.turkiye.edevlet.kapisi"),
            "edevlet" to listOf("tr.gov.turkiye.edevlet.kapisi")
        )
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val stopFlag = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    private var wm: WindowManager? = null
    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var orbView: View? = null
    private var pillContainer: LinearLayout? = null
    private var confirmContainer: LinearLayout? = null
    private var statusDot: View? = null
    private var statusTv: TextView? = null
    private var btnMic: TextView? = null
    private var btnStop: TextView? = null
    private var btnVision: TextView? = null
    private var btnSpeed: TextView? = null
    private var btnClearAnnot: TextView? = null
    private var inputRow: LinearLayout? = null
    private var etOverlayCmd: EditText? = null
    private var isExpanded = false
    private var isInputOpen = false

    private var annotationOverlayView: SkydiveAnnotationView? = null
    private var annotationAutoDismissRunnable: Runnable? = null
    @Volatile
    private var activeAnnotationsCount = 0

    private val steeringQueue = ConcurrentLinkedQueue<String>()
    @Volatile
    private var pendingSteeringWake = false

    @Volatile
    private var activeConfirmLatch: CountDownLatch? = null
    @Volatile
    private var activeConfirmCancel: (() -> Unit)? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var cachedInstalledApps: List<InstalledAppInfo> = emptyList()
    private val listeningSession = AtomicBoolean(false)
    private val voiceBuffer = StringBuilder()
    private var pendingPartialChunk = ""
    private var commitRunnable: Runnable? = null
    @Volatile
    private var lastSpeechActivityAtMs = 0L

    private val confirmVoiceActive = AtomicBoolean(false)
    private var confirmVoiceStartRunnable: Runnable? = null
    private var confirmVoiceTimeoutRunnable: Runnable? = null
    @Volatile
    private var confirmVoiceDeadlineMs = 0L

    private val uiEventMonitor = Object()
    @Volatile
    private var lastWindowChangeMs = 0L
    @Volatile
    private var lastContentChangeMs = 0L

    private var cameraManager: CameraManager? = null
    private var rearFlashCameraId: String? = null
    @Volatile
    private var isTorchOn = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == rearFlashCameraId) {
                isTorchOn = enabled
            }
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        initFlashlightController()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("tr", "TR")
                tts?.setSpeechRate(1.12f)
            }
        }
        worker.execute {
            purgeExpiredCachedShots(maxAgeMs = 10L * 60L * 1000L)
            refreshInstalledAppsCache()
        }
        if (Settings.canDrawOverlays(this)) {
            showOverlay()
        }
    }

    private fun initFlashlightController() {
        try {
            val cm = getSystemService(CAMERA_SERVICE) as? CameraManager ?: return
            cameraManager = cm
            rearFlashCameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            cm.registerTorchCallback(torchCallback, mainHandler)
        } catch (_: Exception) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val evPkg = ev.packageName?.toString().orEmpty()
        if (evPkg == packageName && running.get()) return
        val now = SystemClock.elapsedRealtime()
        when (ev.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                lastWindowChangeMs = now
                lastContentChangeMs = now
                synchronized(uiEventMonitor) { uiEventMonitor.notifyAll() }
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                lastContentChangeMs = now
                synchronized(uiEventMonitor) { uiEventMonitor.notifyAll() }
            }
        }
    }

    override fun onInterrupt() {
        stopTask()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTask()
        clearAllAnnotations()
        purgeExpiredCachedShots(maxAgeMs = 0L)
        hideOverlay()
        try { cameraManager?.unregisterTorchCallback(torchCallback) } catch (_: Exception) {}
        speechRecognizer?.destroy()
        tts?.shutdown()
        worker.shutdownNow()
        if (instance === this) instance = null
    }

    fun isOverlayVisible(): Boolean = overlayView != null

    fun toggleOverlay() {
        mainHandler.post {
            if (overlayView == null) showOverlay() else hideOverlay()
        }
    }

    fun syncVisionToggleUi() {
        mainHandler.post {
            val alwaysVision = GeminiAgentClient.isAlwaysVision(this)
            btnVision?.text = if (alwaysVision) "👁" else "⚡"
        }
    }

    fun syncSpeedToggleUi() {
        mainHandler.post {
            val profile = GeminiAgentClient.getActionSpeed(this)
            btnSpeed?.text = profile.icon
        }
    }

    private fun enqueueOrRunGoal(rawText: String) {
        val clean = TurkishText.fixSpeechTypos(TurkishText.resolveSelfCorrection(rawText.trim()))
        if (clean.isEmpty()) return
        if (running.get()) {
            steeringQueue.offer(clean)
            pendingSteeringWake = true
            synchronized(uiEventMonitor) { uiEventMonitor.notifyAll() }
            setStatus("🧭 Yönlendirme eklendi: ${clean.take(90)}", "#34D399")
        } else {
            runGoal(clean)
        }
    }

    fun runExternalGoal(goal: String) {
        mainHandler.post {
            if (overlayView == null && Settings.canDrawOverlays(this)) showOverlay()
            expandPill(true)
            setStatus(if (goal.length > 140) "⚡ …${goal.takeLast(130)}" else "⚡ $goal", "#38BDF8")
            enqueueOrRunGoal(goal)
        }
    }

    fun showOverlay() {
        if (overlayView != null || !Settings.canDrawOverlays(this)) return
        val dm = resources.displayMetrics
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - dp(68)
            y = (dm.heightPixels * 0.28f).toInt()
        }
        overlayParams = params

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val orb = TextView(this).apply {
            text = "✦"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            elevation = dp(10).toFloat()
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#FF38BDF8"), Color.parseColor("#FF4F7DF3"), Color.parseColor("#FF8B5CF6"))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#AAFFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
        }
        orbView = orb

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            elevation = dp(12).toFloat()
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#EE0B101D"), Color.parseColor("#EE15132B"))
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#668AD8FF"))
            }
        }
        pillContainer = pill

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#34D399"))
            }
        }
        statusDot = dot

        val status = TextView(this).apply {
            text = "Özay Skydive v${BuildConfig.VERSION_NAME} Hazır"
            setTextColor(Color.parseColor("#E8F6FF"))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            maxWidth = dp(245)
            maxLines = 4
        }
        statusTv = status

        val btnMin = makeChip("−", "#1E293B", "#94A3B8") {
            closeInputMode()
            expandPill(false)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(26)).apply { marginStart = dp(10) }
            setPadding(0, 0, 0, 0)
        }

        headerRow.addView(dot)
        headerRow.addView(status)
        headerRow.addView(btnMin)

        val confirmCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(9) }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF0F172A"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#558AD8FF"))
            }
        }
        confirmContainer = confirmCard

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, 0)
        }

        val mic = makeGradientChip("🎤 Konuş", "#38BDF8", "#6366F1") {
            closeInputMode()
            startVoiceCommand()
        }
        btnMic = mic

        val typeBtn = makeChip("⌨️ Yaz", "#1A2234", "#CBD5E1") {
            toggleInputMode()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                marginStart = dp(6)
            }
        }

        val visionBtn = makeChip(if (GeminiAgentClient.isAlwaysVision(this)) "👁" else "⚡", "#1A2234", "#8AD8FF") {
            val next = !GeminiAgentClient.isAlwaysVision(this)
            GeminiAgentClient.setAlwaysVision(this, next)
            btnVision?.text = if (next) "👁" else "⚡"
            setStatus(if (next) "Canlı SoM Görsel Mod" else "Canlı SoM Mod", "#8AD8FF")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(5) }
            setPadding(0, 0, 0, 0)
        }
        btnVision = visionBtn

        val speedBtn = makeChip(GeminiAgentClient.getActionSpeed(this).icon, "#1A2234", "#FDE68A") {
            val next = GeminiAgentClient.getActionSpeed(this).next()
            GeminiAgentClient.setActionSpeed(this, next)
            btnSpeed?.text = next.icon
            setStatus("Hız: ${next.icon} ${next.labelTr}", "#8AD8FF")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(5) }
            setPadding(0, 0, 0, 0)
        }
        btnSpeed = speedBtn

        val clearAnnotBtn = makeChip("🧹", "#1A2234", "#34D399") {
            clearAllAnnotations()
            setStatus("Çizimler temizlendi", "#34D399")
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(5) }
            setPadding(0, 0, 0, 0)
        }
        btnClearAnnot = clearAnnotBtn

        val stop = makeChip("■", "#451A22", "#FCA5A5") {
            stopTask()
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(5) }
            setPadding(0, 0, 0, 0)
        }
        btnStop = stop

        btnRow.addView(mic)
        btnRow.addView(typeBtn)
        btnRow.addView(visionBtn)
        btnRow.addView(speedBtn)
        btnRow.addView(clearAnnotBtn)
        btnRow.addView(stop)

        val inRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        val et = EditText(this).apply {
            hint = "Komut yaz..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = false
            setHorizontallyScrolling(false)
            maxLines = 4
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_ALWAYS
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            minHeight = dp(36)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF080C15"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#448AD8FF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(195), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        etOverlayCmd = et

        val sendCmd = {
            val txt = et.text.toString().trim()
            if (txt.isNotEmpty()) {
                et.text.clear()
                closeInputMode()
                if (!running.get()) {
                    setStatus(if (txt.length > 140) "⚡ …${txt.takeLast(130)}" else "⚡ $txt", "#38BDF8")
                }
                enqueueOrRunGoal(txt)
            }
        }
        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                sendCmd()
                true
            } else false
        }

        val btnGo = makeGradientChip("➤", "#38BDF8", "#6366F1") { sendCmd() }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(36)).apply { marginStart = dp(6) }
            setPadding(0, 0, 0, 0)
        }

        inRow.addView(et)
        inRow.addView(btnGo)
        inputRow = inRow

        pill.addView(headerRow)
        pill.addView(confirmCard)
        pill.addView(btnRow)
        pill.addView(inRow)

        root.addView(orb)
        root.addView(pill)

        attachDragAndTap(orb, root, params) {
            expandPill(true)
            startVoiceCommand()
        }
        attachDragOnly(headerRow, root, params)

        wm?.addView(root, params)
        overlayView = root
    }

    private fun makeChip(label: String, bgHex: String, txtHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(txtHex))
            gravity = Gravity.CENTER
            setPadding(dp(11), 0, dp(11), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#3394A3B8"))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeGradientChip(label: String, startHex: String, endHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(13), 0, dp(13), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor(startHex), Color.parseColor(endHex))
            ).apply {
                cornerRadius = dp(16).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeStyledActionChip(
        label: String,
        fillHex: String,
        strokeHex: String,
        txtHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(txtHex))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(fillHex))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun clampOverlayPosition(expanded: Boolean) {
        val p = overlayParams ?: return
        val v = overlayView ?: return
        val dm = resources.displayMetrics
        if (expanded) {
            val maxX = (dm.widthPixels - dp(300)).coerceAtLeast(dp(10))
            p.x = p.x.coerceIn(dp(10), maxX)
            val maxY = (dm.heightPixels - dp(180)).coerceAtLeast(dp(40))
            p.y = p.y.coerceIn(dp(40), maxY)
        } else {
            p.x = if (p.x + dp(27) < dm.widthPixels / 2) dp(10) else dm.widthPixels - dp(64)
            val maxY = (dm.heightPixels - dp(120)).coerceAtLeast(dp(40))
            p.y = p.y.coerceIn(dp(40), maxY)
        }
        try {
            wm?.updateViewLayout(v, p)
        } catch (_: Exception) {}
    }

    private fun attachDragAndTap(handle: View, root: View, params: WindowManager.LayoutParams, onTap: () -> Unit) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        handle.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = params.x; startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt()
                    val dy = (ev.rawY - downY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    try { wm?.updateViewLayout(root, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onTap()
                    } else {
                        clampOverlayPosition(false)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun attachDragOnly(handle: View, root: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        handle.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = params.x; startY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (ev.rawX - downX).toInt()
                    params.y = startY + (ev.rawY - downY).toInt()
                    try { wm?.updateViewLayout(root, params) } catch (_: Exception) {}
                    true
                }
                else -> false
            }
        }
    }

    private fun expandPill(expand: Boolean) {
        mainHandler.post {
            isExpanded = expand
            orbView?.visibility = if (expand) View.GONE else View.VISIBLE
            pillContainer?.visibility = if (expand) View.VISIBLE else View.GONE
            clampOverlayPosition(expand)
        }
    }

    private fun toggleInputMode() {
        if (isInputOpen) {
            closeInputMode()
        } else {
            val spokenDraft = if (listeningSession.get()) {
                val tail = pendingPartialChunk.trim()
                val buf = voiceBuffer.toString().trim()
                val combined = when {
                    tail.isNotEmpty() && !buf.endsWith(tail, ignoreCase = true) ->
                        (if (buf.isEmpty()) tail else "$buf $tail")
                    else -> buf
                }
                stopListeningOnly()
                TurkishText.fixSpeechTypos(combined)
            } else ""

            isInputOpen = true
            inputRow?.visibility = View.VISIBLE
            setOverlayFocusable(true)
            etOverlayCmd?.let { et ->
                if (spokenDraft.isNotEmpty() && et.text.isNullOrBlank()) {
                    et.setText(spokenDraft)
                    et.setSelection(spokenDraft.length)
                }
                et.requestFocus()
            }
            mainHandler.postDelayed({
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                etOverlayCmd?.let { imm.showSoftInput(it, InputMethodManager.SHOW_IMPLICIT) }
            }, 80)
        }
    }

    private fun closeInputMode() {
        if (!isInputOpen) return
        isInputOpen = false
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        etOverlayCmd?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
        inputRow?.visibility = View.GONE
        setOverlayFocusable(false)
    }

    private fun setOverlayFocusable(focusable: Boolean) {
        val p = overlayParams ?: return
        val v = overlayView ?: return
        p.flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        try { wm?.updateViewLayout(v, p) } catch (_: Exception) {}
    }

    private fun clearConfirmationCard() {
        mainHandler.post {
            confirmContainer?.removeAllViews()
            confirmContainer?.visibility = View.GONE
        }
    }

    private fun canStartHandsFreeVoice(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            SpeechRecognizer.isRecognitionAvailable(this)

    private fun stopConfirmVoiceListening() {
        confirmVoiceActive.set(false)
        val cleanup = {
            confirmVoiceStartRunnable?.let { mainHandler.removeCallbacks(it) }
            confirmVoiceStartRunnable = null
            confirmVoiceTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            confirmVoiceTimeoutRunnable = null
            try { speechRecognizer?.cancel() } catch (_: Exception) {}
            try { speechRecognizer?.destroy() } catch (_: Exception) {}
            speechRecognizer = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            mainHandler.post(cleanup)
        }
    }

    private fun startConfirmVoiceListening(
        fallbackStatusText: String,
        onSpeechText: (String) -> Boolean
    ) {
        val launch: () -> Unit = {
            if (!canStartHandsFreeVoice() || stopFlag.get()) {
                setStatus(fallbackStatusText, "#FBBF24")
            } else {
                stopConfirmVoiceListening()
                confirmVoiceActive.set(true)
                confirmVoiceDeadlineMs = SystemClock.elapsedRealtime() + CONFIRM_VOICE_TIMEOUT_MS

                val timeoutTask = Runnable {
                    if (confirmVoiceActive.get()) {
                        stopConfirmVoiceListening()
                        setStatus(fallbackStatusText, "#FBBF24")
                    }
                }
                confirmVoiceTimeoutRunnable = timeoutTask
                mainHandler.postDelayed(timeoutTask, CONFIRM_VOICE_TIMEOUT_MS)

                lateinit var launchRecognizer: () -> Unit

                fun scheduleRestart(delayMs: Long) {
                    if (!confirmVoiceActive.get() || stopFlag.get()) return
                    if (SystemClock.elapsedRealtime() >= confirmVoiceDeadlineMs - 700L) {
                        stopConfirmVoiceListening()
                        setStatus(fallbackStatusText, "#FBBF24")
                        return
                    }
                    confirmVoiceStartRunnable?.let { mainHandler.removeCallbacks(it) }
                    val r = Runnable { launchRecognizer() }
                    confirmVoiceStartRunnable = r
                    mainHandler.postDelayed(r, delayMs)
                }

                fun handleResultsBundle(bundle: Bundle?, isFinal: Boolean) {
                    if (!confirmVoiceActive.get() || stopFlag.get()) return
                    val texts = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    for (raw in texts.take(3)) {
                        val t = raw.trim()
                        if (t.isNotEmpty() && onSpeechText(t)) {
                            stopConfirmVoiceListening()
                            return
                        }
                    }
                    if (isFinal) {
                        scheduleRestart(180L)
                    }
                }

                launchRecognizer = {
                    if (!confirmVoiceActive.get() || stopFlag.get()) {
                        // Cancelled or timed out before recognizer started
                    } else {
                        try { speechRecognizer?.cancel() } catch (_: Exception) {}
                        try { speechRecognizer?.destroy() } catch (_: Exception) {}
                        speechRecognizer = null
                        try {
                            val sr = SpeechRecognizer.createSpeechRecognizer(this)
                            sr.setRecognitionListener(object : RecognitionListener {
                                override fun onReadyForSpeech(params: Bundle?) {}
                                override fun onBeginningOfSpeech() {}
                                override fun onRmsChanged(rmsdB: Float) {}
                                override fun onBufferReceived(buffer: ByteArray?) {}
                                override fun onEndOfSpeech() {}
                                override fun onEvent(eventType: Int, params: Bundle?) {}
                                override fun onPartialResults(partialResults: Bundle?) {
                                    handleResultsBundle(partialResults, isFinal = false)
                                }
                                override fun onResults(results: Bundle?) {
                                    handleResultsBundle(results, isFinal = true)
                                }
                                override fun onError(error: Int) {
                                    if (!confirmVoiceActive.get() || stopFlag.get()) return
                                    when (error) {
                                        SpeechRecognizer.ERROR_NO_MATCH,
                                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(220L)
                                        else -> {
                                            stopConfirmVoiceListening()
                                            setStatus(fallbackStatusText, "#FBBF24")
                                        }
                                    }
                                }
                            })
                            speechRecognizer = sr
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
                            }
                            sr.startListening(intent)
                        } catch (_: Exception) {
                            stopConfirmVoiceListening()
                            setStatus(fallbackStatusText, "#FBBF24")
                        }
                    }
                }

                val startTask = Runnable { launchRecognizer() }
                confirmVoiceStartRunnable = startTask
                mainHandler.postDelayed(startTask, 200L)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            launch()
        } else {
            mainHandler.post(launch)
        }
    }

    private fun cancelPendingConfirm() {
        stopConfirmVoiceListening()
        activeConfirmCancel?.invoke()
        activeConfirmLatch?.countDown()
        activeConfirmCancel = null
        activeConfirmLatch = null
        clearConfirmationCard()
    }

    private fun requestUserConfirmation(
        promptText: String,
        confirmLabel: String
    ): Boolean {
        if (stopFlag.get() || !Settings.canDrawOverlays(this)) return false
        val confirmed = AtomicBoolean(false)
        val decided = AtomicBoolean(false)
        val latch = CountDownLatch(1)

        fun finishDecision(approve: Boolean) {
            if (!decided.compareAndSet(false, true)) return
            confirmed.set(approve)
            stopConfirmVoiceListening()
            latch.countDown()
        }

        activeConfirmCancel = { finishDecision(false) }
        activeConfirmLatch = latch

        mainHandler.post {
            if (overlayView == null && Settings.canDrawOverlays(this)) {
                showOverlay()
            }
            closeInputMode()
            expandPill(true)
            val container = confirmContainer ?: run {
                finishDecision(false)
                return@post
            }
            container.removeAllViews()

            val msgTv = TextView(this).apply {
                text = promptText
                setTextColor(Color.parseColor("#F1F5F9"))
                textSize = 12.5f
                maxWidth = dp(255)
                setLineSpacing(dp(2).toFloat(), 1f)
            }

            val actionsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(9) }
            }

            val btnConfirm = makeStyledActionChip("✓ $confirmLabel", "#2610B981", "#8810B981", "#34D399") {
                finishDecision(true)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    dp(34),
                    1f
                ).apply { marginEnd = dp(6) }
            }

            val btnCancel = makeStyledActionChip("✕ İptal", "#3A1720", "#88EF4444", "#FCA5A5") {
                finishDecision(false)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    dp(34),
                    1f
                )
            }

            actionsRow.addView(btnConfirm)
            actionsRow.addView(btnCancel)
            container.addView(msgTv)
            container.addView(actionsRow)
            container.visibility = View.VISIBLE
            clampOverlayPosition(true)

            if (canStartHandsFreeVoice()) {
                setStatus("🎤 '$confirmLabel' veya 'İptal' de...", "#34D399")
                startConfirmVoiceListening("Onay bekleniyor...") { spoken ->
                    when (VoiceConfirmParser.parseConfirmDecision(spoken)) {
                        VoiceConfirmDecision.CONFIRM -> {
                            finishDecision(true)
                            true
                        }
                        VoiceConfirmDecision.CANCEL -> {
                            finishDecision(false)
                            true
                        }
                        VoiceConfirmDecision.NONE -> false
                    }
                }
            } else {
                setStatus("Onay bekleniyor...", "#FBBF24")
            }
        }

        return try {
            val completed = latch.await(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            completed && confirmed.get() && !stopFlag.get()
        } catch (_: InterruptedException) {
            false
        } finally {
            stopConfirmVoiceListening()
            activeConfirmCancel = null
            activeConfirmLatch = null
            clearConfirmationCard()
        }
    }

    private fun requestCandidateSelection(
        queryName: String,
        candidates: List<ContactMatcher.ContactCandidate>
    ): ContactMatcher.ContactCandidate? {
        if (stopFlag.get() || candidates.isEmpty() || !Settings.canDrawOverlays(this)) return null
        val visibleCandidates = candidates.take(5)
        val selected = AtomicReference<ContactMatcher.ContactCandidate?>(null)
        val decided = AtomicBoolean(false)
        val latch = CountDownLatch(1)

        fun finishSelection(cand: ContactMatcher.ContactCandidate?) {
            if (!decided.compareAndSet(false, true)) return
            selected.set(cand)
            stopConfirmVoiceListening()
            latch.countDown()
        }

        activeConfirmCancel = { finishSelection(null) }
        activeConfirmLatch = latch

        mainHandler.post {
            if (overlayView == null && Settings.canDrawOverlays(this)) {
                showOverlay()
            }
            closeInputMode()
            expandPill(true)
            val container = confirmContainer ?: run {
                finishSelection(null)
                return@post
            }
            container.removeAllViews()

            val titleTv = TextView(this).apply {
                text = "Birden fazla eşleşme ($queryName) — seç:"
                setTextColor(Color.parseColor("#FDE68A"))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                maxWidth = dp(255)
            }
            container.addView(titleTv)

            visibleCandidates.forEachIndexed { idx, cand ->
                val label = "${idx + 1}. ${cand.displayName} (${ContactMatcher.formatLast4(cand.rawPhone)})"
                val btn = makeStyledActionChip(label, "#FF17223B", "#558AD8FF", "#E8F6FF") {
                    finishSelection(cand)
                }.apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    maxLines = 1
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                }
                container.addView(btn)
            }

            val btnCancel = makeStyledActionChip("✕ İptal", "#3A1720", "#88EF4444", "#FCA5A5") {
                finishSelection(null)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(34)
                ).apply { topMargin = dp(8) }
            }
            container.addView(btnCancel)
            container.visibility = View.VISIBLE
            clampOverlayPosition(true)

            if (canStartHandsFreeVoice()) {
                setStatus("🎤 'Birinci', isim veya 'İptal' de...", "#34D399")
                startConfirmVoiceListening("Kişi seçin...") { spoken ->
                    when (val res = VoiceConfirmParser.parseCandidateChoice(spoken, visibleCandidates)) {
                        is CandidateVoiceResult.Selected -> {
                            finishSelection(res.candidate)
                            true
                        }
                        CandidateVoiceResult.Cancel -> {
                            finishSelection(null)
                            true
                        }
                        CandidateVoiceResult.None -> false
                    }
                }
            } else {
                setStatus("Birden fazla eşleşme bulundu", "#FBBF24")
            }
        }

        return try {
            val completed = latch.await(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (completed && !stopFlag.get()) selected.get() else null
        } catch (_: InterruptedException) {
            null
        } finally {
            stopConfirmVoiceListening()
            activeConfirmCancel = null
            activeConfirmLatch = null
            clearConfirmationCard()
        }
    }

    private fun requestUserInput(
        question: String,
        allowQuickResume: Boolean = false,
        timeoutSeconds: Long = CONFIRM_TIMEOUT_SECONDS
    ): String? {
        if (stopFlag.get() || !Settings.canDrawOverlays(this)) return null
        val answerRef = AtomicReference<String?>(null)
        val decided = AtomicBoolean(false)
        val latch = CountDownLatch(1)

        fun finishAnswer(ans: String?) {
            if (!decided.compareAndSet(false, true)) return
            answerRef.set(ans?.trim()?.takeIf { it.isNotEmpty() })
            stopConfirmVoiceListening()
            mainHandler.post { setOverlayFocusable(false) }
            latch.countDown()
        }

        activeConfirmCancel = { finishAnswer(null) }
        activeConfirmLatch = latch

        mainHandler.post {
            if (overlayView == null && Settings.canDrawOverlays(this)) showOverlay()
            closeInputMode()
            expandPill(true)
            setStatus("Yanıt bekleniyor...", "#38BDF8")
            val container = confirmContainer ?: run {
                finishAnswer(null)
                return@post
            }
            container.removeAllViews()

            val qTv = TextView(this).apply {
                text = question
                setTextColor(Color.parseColor("#E8F6FF"))
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                maxWidth = dp(255)
            }
            container.addView(qTv)

            val inputRowLocal = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }

            val etAns = EditText(this).apply {
                hint = "Yanıt yaz..."
                setHintTextColor(Color.parseColor("#64748B"))
                setTextColor(Color.WHITE)
                textSize = 12.5f
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                isSingleLine = false
                setHorizontallyScrolling(false)
                maxLines = 4
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_ALWAYS
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                minHeight = dp(36)
                imeOptions = EditorInfo.IME_ACTION_SEND
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF080C15"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#448AD8FF"))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            etAns.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) setOverlayFocusable(true)
            }
            etAns.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.hideSoftInputFromWindow(etAns.windowToken, 0)
                    finishAnswer(etAns.text.toString())
                    true
                } else false
            }

            val btnSend = makeGradientChip("➤", "#38BDF8", "#6366F1") {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(etAns.windowToken, 0)
                finishAnswer(etAns.text.toString())
            }.apply {
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(36)).apply { marginStart = dp(6) }
                setPadding(0, 0, 0, 0)
            }

            inputRowLocal.addView(etAns)
            inputRowLocal.addView(btnSend)
            container.addView(inputRowLocal)

            if (allowQuickResume) {
                val btnResume = makeGradientChip("▶ Devam Et", "#059669", "#10B981") {
                    finishAnswer("devam")
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(36)
                    ).apply { topMargin = dp(8) }
                }
                container.addView(btnResume)
            }

            val btnRowLocal = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }

            val btnVoiceAns = makeStyledActionChip("🎤 Cevapla", "#1A2234", "#5538BDF8", "#8AD8FF") {
                if (canStartHandsFreeVoice()) {
                    setStatus("🎤 Yanıtını söyle...", "#34D399")
                    startConfirmVoiceListening("Yanıt bekleniyor...") { spoken ->
                        if (VoiceConfirmParser.parseConfirmDecision(spoken) == VoiceConfirmDecision.CANCEL) {
                            finishAnswer(null)
                            true
                        } else if (spoken.trim().length >= 2) {
                            finishAnswer(spoken)
                            true
                        } else false
                    }
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
            }

            val btnCancel = makeStyledActionChip("✕ İptal", "#3A1720", "#88EF4444", "#FCA5A5") {
                finishAnswer(null)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
            }

            btnRowLocal.addView(btnVoiceAns)
            btnRowLocal.addView(btnCancel)
            container.addView(btnRowLocal)
            container.visibility = View.VISIBLE
            clampOverlayPosition(true)
        }

        return try {
            val completed = latch.await(timeoutSeconds.coerceAtLeast(10L), TimeUnit.SECONDS)
            if (completed && !stopFlag.get()) answerRef.get() else null
        } catch (_: InterruptedException) {
            null
        } finally {
            stopConfirmVoiceListening()
            mainHandler.post { setOverlayFocusable(false) }
            activeConfirmCancel = null
            activeConfirmLatch = null
            clearConfirmationCard()
        }
    }

    fun hideOverlay() {
        cancelPendingConfirm()
        clearAllAnnotations()
        overlayView?.let { v ->
            try { wm?.removeView(v) } catch (_: Exception) {}
        }
        overlayView = null
        overlayParams = null
        orbView = null
        pillContainer = null
        confirmContainer = null
        statusDot = null
        statusTv = null
        btnMic = null
        btnStop = null
        btnVision = null
        btnSpeed = null
        btnClearAnnot = null
        inputRow = null
        etOverlayCmd = null
        isExpanded = false
        isInputOpen = false
    }

    private fun setStatus(msg: String, dotColorHex: String = "#8AD8FF") {
        mainHandler.post {
            statusTv?.text = msg
            (statusDot?.background as? GradientDrawable)?.setColor(Color.parseColor(dotColorHex))
        }
    }

    private fun setRunningUi(isRunning: Boolean) {
        mainHandler.post {
            btnStop?.visibility = if (isRunning || listeningSession.get()) View.VISIBLE else View.GONE
            if (!listeningSession.get()) {
                btnMic?.text = if (isRunning) "🎤 Yönlendir" else "🎤 Konuş"
            }
        }
    }

    private fun speak(msg: String) {
        if (msg.isNotBlank() && GeminiAgentClient.isTtsEnabled(this)) {
            tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "ozay_utt")
        }
    }

    private fun showTapRipple(x: Int, y: Int) {
        val duration = GeminiAgentClient.getActionSpeed(this).rippleDurationMs
        mainHandler.post {
            if (!Settings.canDrawOverlays(this)) return@post
            val outerSize = dp(44)
            val innerSize = dp(12)
            val container = android.widget.FrameLayout(this)
            val outerRing = View(this).apply {
                layoutParams = android.widget.FrameLayout.LayoutParams(outerSize, outerSize, Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#3338BDF8"))
                    setStroke(dp(2), Color.parseColor("#FF8AD8FF"))
                }
            }
            val glowRing = View(this).apply {
                layoutParams = android.widget.FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#228B5CF6"))
                    setStroke(dp(1), Color.parseColor("#CCA78BFA"))
                }
            }
            val core = View(this).apply {
                layoutParams = android.widget.FrameLayout.LayoutParams(innerSize, innerSize, Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#FFE0F2FE"))
                }
            }
            container.addView(outerRing)
            container.addView(glowRing)
            container.addView(core)

            val rp = WindowManager.LayoutParams(
                outerSize, outerSize,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = (x - outerSize / 2).coerceAtLeast(0)
                this.y = (y - outerSize / 2).coerceAtLeast(0)
            }
            try {
                wm?.addView(container, rp)
                outerRing.animate().scaleX(1.55f).scaleY(1.55f).alpha(0f).setDuration(duration).start()
                glowRing.animate().scaleX(1.85f).scaleY(1.85f).alpha(0f).setDuration((duration * 0.9f).toLong()).start()
                core.animate().scaleX(0.3f).scaleY(0.3f).alpha(0f).setDuration(duration).withEndAction {
                    try { wm?.removeView(container) } catch (_: Exception) {}
                }.start()
            } catch (_: Exception) {}
        }
    }

    private fun stopListeningOnly() {
        listeningSession.set(false)
        commitRunnable?.let { mainHandler.removeCallbacks(it) }
        commitRunnable = null
        voiceBuffer.clear()
        pendingPartialChunk = ""
        mainHandler.post {
            try { speechRecognizer?.cancel() } catch (_: Exception) {}
            btnMic?.text = if (running.get()) "🎤 Yönlendir" else "🎤 Konuş"
            btnStop?.visibility = if (running.get()) View.VISIBLE else View.GONE
        }
    }

    fun stopTask() {
        stopFlag.set(true)
        running.set(false)
        steeringQueue.clear()
        pendingSteeringWake = false
        clearAllAnnotations()
        listeningSession.set(false)
        synchronized(uiEventMonitor) { uiEventMonitor.notifyAll() }
        cancelPendingConfirm()
        commitRunnable?.let { mainHandler.removeCallbacks(it) }
        commitRunnable = null
        voiceBuffer.clear()
        pendingPartialChunk = ""
        setRunningUi(false)
        mainHandler.post { speechRecognizer?.cancel() }
        setStatus("Durduruldu", "#F59E0B")
    }

    private fun startVoiceCommand() {
        if (listeningSession.get()) {
            if (voiceBuffer.isNotBlank() || pendingPartialChunk.isNotBlank()) {
                commitVoiceBuffer()
            } else {
                stopListeningOnly()
                if (!running.get()) {
                    setStatus("Özay Skydive v${BuildConfig.VERSION_NAME} Hazır", "#34D399")
                }
            }
            return
        }
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                setStatus("Ses tanıma yok", "#EF4444")
                return@post
            }
            voiceBuffer.clear()
            pendingPartialChunk = ""
            lastSpeechActivityAtMs = SystemClock.elapsedRealtime()
            commitRunnable?.let { mainHandler.removeCallbacks(it) }
            commitRunnable = null
            listeningSession.set(true)
            btnMic?.text = "➤ Gönder"
            btnStop?.visibility = View.VISIBLE
            setStatus(if (running.get()) "🎤 Yönlendirme dinleniyor..." else "🎤 Dinliyorum...", "#34D399")
            listenNextChunk()
        }
    }

    private fun formatVoicePreview(text: String, suffix: String = ""): String {
        val compact = text.trim()
        val display = if (compact.length > 140) "…${compact.takeLast(130)}" else compact
        return if (suffix.isEmpty()) "🎤 $display" else "🎤 $display$suffix"
    }

    private fun scheduleVoiceCommit(delayMs: Long = VOICE_SILENCE_COMMIT_MS) {
        commitRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { commitVoiceBuffer() }
        commitRunnable = r
        mainHandler.postDelayed(r, delayMs.coerceAtLeast(150L))
    }

    private fun commitVoiceBuffer() {
        if (!listeningSession.getAndSet(false)) return
        commitRunnable?.let { mainHandler.removeCallbacks(it) }
        commitRunnable = null
        mainHandler.post {
            speechRecognizer?.cancel()
            btnMic?.text = if (running.get()) "🎤 Yönlendir" else "🎤 Konuş"
            val tail = pendingPartialChunk.trim()
            pendingPartialChunk = ""
            if (tail.isNotEmpty() && !voiceBuffer.toString().trim().endsWith(tail, ignoreCase = true)) {
                if (voiceBuffer.isNotEmpty()) voiceBuffer.append(" ")
                voiceBuffer.append(TurkishText.fixSpeechTypos(tail))
            }
            val resolved = TurkishText.resolveSelfCorrection(voiceBuffer.toString().trim())
            val cmd = TurkishText.fixSpeechTypos(resolved)
            voiceBuffer.clear()
            if (cmd.isNotEmpty()) {
                if (!running.get()) {
                    setStatus(if (cmd.length > 140) "⚡ …${cmd.takeLast(130)}" else "⚡ $cmd", "#38BDF8")
                }
                enqueueOrRunGoal(cmd)
            } else if (!running.get()) {
                btnStop?.visibility = View.GONE
                setStatus("Özay Skydive v${BuildConfig.VERSION_NAME} Hazır", "#34D399")
            }
        }
    }

    private fun listenNextChunk() {
        if (!listeningSession.get()) return
        mainHandler.post {
            if (!listeningSession.get()) return@post
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        val cur = voiceBuffer.toString().trim()
                        setStatus(if (cur.isEmpty()) "🎤 Dinliyorum..." else formatVoicePreview(cur, " ..."), "#34D399")
                    }
                    override fun onBeginningOfSpeech() {
                        lastSpeechActivityAtMs = SystemClock.elapsedRealtime()
                        commitRunnable?.let { mainHandler.removeCallbacks(it) }
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            pendingPartialChunk = partial
                            lastSpeechActivityAtMs = SystemClock.elapsedRealtime()
                            commitRunnable?.let { mainHandler.removeCallbacks(it) }
                            val preview = TurkishText.fixSpeechTypos((voiceBuffer.toString().trim() + " " + partial).trim())
                            setStatus(formatVoicePreview(preview), "#34D399")
                        }
                    }
                    override fun onError(error: Int) {
                        if (!listeningSession.get()) return
                        when (error) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                listeningSession.set(false)
                                pendingPartialChunk = ""
                                btnMic?.text = "🎤 Konuş"
                                btnStop?.visibility = View.GONE
                                setStatus("Mikrofon izni gerekli", "#EF4444")
                            }
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                                mainHandler.postDelayed({
                                    if (listeningSession.get()) listenNextChunk()
                                }, 250L)
                            }
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                if (voiceBuffer.isNotBlank() || pendingPartialChunk.isNotBlank()) {
                                    val elapsed = SystemClock.elapsedRealtime() - lastSpeechActivityAtMs
                                    val remaining = VOICE_SILENCE_COMMIT_MS - elapsed
                                    if (remaining > 400L) {
                                        scheduleVoiceCommit(remaining)
                                        mainHandler.postDelayed({
                                            if (listeningSession.get()) listenNextChunk()
                                        }, 120L)
                                    } else {
                                        commitVoiceBuffer()
                                    }
                                } else {
                                    listeningSession.set(false)
                                    btnMic?.text = "🎤 Konuş"
                                    btnStop?.visibility = View.GONE
                                    setStatus("Ses duyulmadı", "#F59E0B")
                                }
                            }
                            else -> {
                                if (voiceBuffer.isNotBlank() || pendingPartialChunk.isNotBlank()) {
                                    commitVoiceBuffer()
                                } else {
                                    listeningSession.set(false)
                                    btnMic?.text = "🎤 Konuş"
                                    btnStop?.visibility = View.GONE
                                    setStatus("Ses alınamadı ($error)", "#F59E0B")
                                }
                            }
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        if (!listeningSession.get()) return
                        val chunk = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        if (chunk.isNotEmpty()) {
                            pendingPartialChunk = ""
                            lastSpeechActivityAtMs = SystemClock.elapsedRealtime()
                            val fixedChunk = TurkishText.fixSpeechTypos(chunk)
                            val existing = voiceBuffer.toString().trim()
                            if (!existing.endsWith(fixedChunk, ignoreCase = true)) {
                                if (voiceBuffer.isNotEmpty()) voiceBuffer.append(" ")
                                voiceBuffer.append(fixedChunk)
                            }
                            setStatus(formatVoicePreview(voiceBuffer.toString(), " · devam edebilirsin"), "#34D399")
                            scheduleVoiceCommit(VOICE_SILENCE_COMMIT_MS)
                            mainHandler.postDelayed({
                                if (listeningSession.get()) listenNextChunk()
                            }, 160L)
                        } else if (voiceBuffer.isNotBlank() || pendingPartialChunk.isNotBlank()) {
                            val elapsed = SystemClock.elapsedRealtime() - lastSpeechActivityAtMs
                            val remaining = VOICE_SILENCE_COMMIT_MS - elapsed
                            if (remaining > 400L) {
                                scheduleVoiceCommit(remaining)
                                mainHandler.postDelayed({
                                    if (listeningSession.get()) listenNextChunk()
                                }, 140L)
                            } else {
                                commitVoiceBuffer()
                            }
                        } else {
                            listeningSession.set(false)
                            btnMic?.text = "🎤 Konuş"
                            btnStop?.visibility = View.GONE
                            setStatus("Komut anlaşılamadı", "#F59E0B")
                        }
                    }
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2600L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3500L)
            }
            speechRecognizer?.startListening(intent)
        }
    }

    // === SAFE TURKISH CONTACTS LOADER ===
    private fun loadDeviceContacts(): List<ContactMatcher.RawContact> {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val list = ArrayList<ContactMatcher.RawContact>()
        try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numIdx < 0) return emptyList()
                while (c.moveToNext()) {
                    val name = c.getString(nameIdx)?.trim().orEmpty()
                    val num = c.getString(numIdx)?.trim().orEmpty()
                    if (name.isNotEmpty() && num.isNotEmpty()) {
                        list.add(ContactMatcher.RawContact(name, num))
                    }
                }
            }
        } catch (_: Exception) {}
        return list
    }

    private fun resolveContactCandidate(contactQuery: String): Pair<Boolean, ContactMatcher.ContactCandidate?> {
        val contacts = loadDeviceContacts()
        return when (val result = ContactMatcher.matchContacts(contactQuery, contacts)) {
            is ContactMatcher.ContactMatchResult.ExactSingle -> Pair(false, result.candidate)
            is ContactMatcher.ContactMatchResult.Ambiguous -> {
                val chosen = requestCandidateSelection(contactQuery, result.candidates)
                if (chosen == null) Pair(true, null) else Pair(false, chosen)
            }
            ContactMatcher.ContactMatchResult.NotFound -> Pair(false, null)
        }
    }

    private fun waitForPackages(packages: Set<String>, timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline && !stopFlag.get()) {
            val activePkg = getActiveAppRootNode()?.packageName?.toString().orEmpty()
            if (activePkg in packages) return true
            Thread.sleep(150L)
        }
        return false
    }

    // === DIRECT SUPER ACTIONS: WhatsApp, Call, App Search, Auto Scroll-and-Find ===
    private fun executeWhatsAppSend(contactQuery: String, message: String, autoSend: Boolean): String {
        val (cancelledDuringPick, candidate) = resolveContactCandidate(contactQuery)
        if (cancelledDuringPick) return "CANCELLED"

        if (candidate != null) {
            val last4 = ContactMatcher.formatLast4(candidate.rawPhone)
            val prompt = if (message.isNotBlank()) {
                "${candidate.displayName} ($last4) → '$message' gönderilsin mi?"
            } else {
                "${candidate.displayName} ($last4) WhatsApp sohbeti açılsın mı?"
            }
            val confirmLabel = if (message.isNotBlank()) "Gönder" else "Aç"
            if (!requestUserConfirmation(prompt, confirmLabel)) {
                return "CANCELLED"
            }

            val url = if (message.isNotBlank()) {
                val encMsg = URLEncoder.encode(message, "UTF-8")
                "https://api.whatsapp.com/send?phone=${candidate.normalizedPhone}&text=$encMsg"
            } else {
                "https://api.whatsapp.com/send?phone=${candidate.normalizedPhone}"
            }
            val uri = Uri.parse(url)
            val opened = tryStartPackageUri("com.whatsapp", uri) ||
                tryStartPackageUri("com.whatsapp.w4b", uri) ||
                tryStartGenericUri(uri)
            if (!opened) return "WhatsApp açılamadı."

            setStatus("WhatsApp: ${candidate.displayName} açılıyor...", "#38BDF8")
            if (message.isNotBlank() && autoSend) {
                waitForPackages(setOf("com.whatsapp", "com.whatsapp.w4b"), 1800L)
                val deadline = SystemClock.elapsedRealtime() + 2800L
                while (SystemClock.elapsedRealtime() < deadline && !stopFlag.get()) {
                    if (tapWhatsAppSendButton()) {
                        return "WhatsApp'ta ${candidate.displayName} kişisine mesaj gönderildi!"
                    }
                    Thread.sleep(300L)
                }
                return "${candidate.displayName} sohbeti açıldı ve mesaj yazıldı; gönder butonuna basabilirsin."
            }
            return "WhatsApp'ta ${candidate.displayName} sohbeti açıldı."
        }

        // Not found in phonebook (e.g. WhatsApp group or no READ_CONTACTS permission):
        if (!launchAppByName("whatsapp")) return "NOT_FOUND_IN_WA"
        waitForPackages(setOf("com.whatsapp", "com.whatsapp.w4b"), 1500L)

        var matchedChatTitle: String? = null
        val (searchOpened, searchHitTitle) = openWhatsAppChatViaSearch(contactQuery)
        if (searchHitTitle != null) {
            matchedChatTitle = searchHitTitle
        } else {
            if (searchOpened) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                Thread.sleep(350L)
            }
            val findRes = scrollAndFindAndTap(contactQuery, "down", 6)
            matchedChatTitle = if (findRes.found) findRes.matchedLabel ?: contactQuery else null
        }

        if (matchedChatTitle == null) return "NOT_FOUND_IN_WA"

        Thread.sleep(550L)
        val headerName = readWhatsAppHeaderName()?.takeIf { it.isNotBlank() } ?: matchedChatTitle
        if (message.isNotBlank()) {
            val prompt = "WhatsApp: $headerName → '$message' gönderilsin mi?"
            if (!requestUserConfirmation(prompt, "Gönder")) {
                return "CANCELLED"
            }
            if (focusWhatsAppEntryAndType(message)) {
                Thread.sleep(260L)
                if (autoSend) {
                    val deadline = SystemClock.elapsedRealtime() + 1200L
                    while (SystemClock.elapsedRealtime() < deadline && !stopFlag.get()) {
                        if (tapWhatsAppSendButton()) {
                            return "WhatsApp'ta $headerName sohbetine mesaj gönderildi!"
                        }
                        Thread.sleep(260L)
                    }
                }
                return "$headerName sohbetinde mesaj yazıldı; gönder butonuna basabilirsin."
            }
            return "$headerName sohbeti açıldı."
        }
        return "WhatsApp'ta $headerName sohbeti açıldı."
    }

    private fun tryStartPackageUri(pkg: String, uri: Uri): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun tryStartGenericUri(uri: Uri): Boolean {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun openWhatsAppChatViaSearch(query: String): Pair<Boolean, String?> {
        val root = getActiveAppRootNode() ?: return Pair(false, null)
        val searchNode = findNodeRecursive(root) { node ->
            if (node.packageName?.toString() == packageName) return@findNodeRecursive false
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val desc = TurkishText.foldTrWords(node.contentDescription?.toString().orEmpty())
            val txt = TurkishText.foldTrWords(node.text?.toString().orEmpty())
            id.endsWith(":id/menuitem_search") ||
                id.endsWith(":id/search_bar") ||
                id.endsWith(":id/my_search_bar") ||
                desc == "ara" || desc == "search" || txt == "ara" || txt == "search"
        } ?: return Pair(false, null)

        tapNodeOrBounds(searchNode)
        Thread.sleep(350L)
        performType(query, false)
        Thread.sleep(700L)

        val postRoot = getActiveAppRootNode() ?: return Pair(true, null)
        val dm = resources.displayMetrics
        val hit = findNodeRecursive(postRoot) { node ->
            if (node.packageName?.toString() == packageName) return@findNodeRecursive false
            if (node.isEditable) return@findNodeRecursive false
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            if (id.contains("search_src_text") || id.contains("search_input") || id.contains("toolbar")) {
                return@findNodeRecursive false
            }
            val rawText = node.text?.toString()?.trim().orEmpty()
            val rawDesc = node.contentDescription?.toString()?.trim().orEmpty()
            val label = rawText.ifEmpty { rawDesc }
            if (label.isEmpty()) return@findNodeRecursive false
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() <= 8 || r.height() <= 8 || r.top < (dm.heightPixels * 0.12f).toInt()) {
                return@findNodeRecursive false
            }
            ContactMatcher.matchesUiLabelSafely(query, label)
        } ?: return Pair(true, null)

        val matchedLabel = hit.text?.toString()?.trim()?.ifEmpty { null }
            ?: hit.contentDescription?.toString()?.trim()?.ifEmpty { null }
            ?: query
        tapNodeOrBounds(hit)
        return Pair(true, matchedLabel)
    }

    private fun readWhatsAppHeaderName(): String? {
        val root = getActiveAppRootNode() ?: return null
        val header = findNodeRecursive(root) { node ->
            if (node.packageName?.toString() == packageName) return@findNodeRecursive false
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            id.endsWith(":id/conversation_contact_name")
        }
        return header?.text?.toString()?.trim()
    }

    private fun focusWhatsAppEntryAndType(message: String): Boolean {
        val root = getActiveAppRootNode() ?: return false
        val entry = findNodeRecursive(root) { node ->
            if (node.packageName?.toString() == packageName) return@findNodeRecursive false
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            id.endsWith(":id/entry")
        } ?: findFirstEditable(root) ?: return false
        entry.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        tapNodeOrBounds(entry)
        Thread.sleep(160L)
        return performTypeOnNode(entry, message, false)
    }

    private fun tapNodeOrBounds(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.width() > 4 && r.height() > 4) {
            performTap(r.centerX(), r.centerY())
            return true
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findNodeRecursive(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val found = findNodeRecursive(node.getChild(i), predicate)
            if (found != null) return found
        }
        return null
    }

    private fun tapWhatsAppSendButton(): Boolean {
        val root = getActiveAppRootNode() ?: return false
        val btn = findNodeRecursive(root) { node ->
            if (node.packageName?.toString() == packageName) return@findNodeRecursive false
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val desc = TurkishText.foldTrWords(node.contentDescription?.toString().orEmpty())
            id.endsWith(":id/send") || desc == "gonder" || desc == "send"
        } ?: return false
        return tapNodeOrBounds(btn)
    }

    private fun executeCallContact(contactQuery: String): String {
        val (cancelledDuringPick, candidate) = resolveContactCandidate(contactQuery)
        if (cancelledDuringPick) return "CANCELLED"
        if (candidate == null) return "NOT_FOUND"

        val last4 = ContactMatcher.formatLast4(candidate.rawPhone)
        val prompt = "${candidate.displayName} ($last4) aransın mı?"
        if (!requestUserConfirmation(prompt, "Ara")) {
            return "CANCELLED"
        }

        val hasCall = ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(candidate.rawPhone)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return if (hasCall) "${candidate.displayName} aranıyor." else "${candidate.displayName} arama ekranı açıldı."
    }

    private fun executeSearchInApp(app: String, query: String, play: Boolean): Boolean {
        val a = TurkishText.foldTrWords(app)
        val q = TurkishText.fixSpeechTypos(query.trim())
        if (q.isEmpty()) return launchAppByName(a)
        val enc = URLEncoder.encode(q, "UTF-8")
        return try {
            when {
                a.contains("ytmusic") || a.contains("youtube music") || a.contains("youtube muzik") || a.contains("yt music") || a.contains("yt muzik") -> {
                    val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                        setPackage("com.google.android.apps.youtube.music")
                        putExtra(SearchManager.QUERY, q)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        startActivity(i)
                        true
                    } catch (_: Exception) {
                        val webUri = Uri.parse("https://music.youtube.com/search?q=$enc")
                        tryStartPackageUri("com.google.android.apps.youtube.music", webUri) || tryStartGenericUri(webUri)
                    }
                }
                a.contains("spotify") || a.contains("spoti") -> {
                    val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                        setPackage("com.spotify.music")
                        putExtra(SearchManager.QUERY, q)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        startActivity(i)
                        true
                    } catch (_: Exception) {
                        tryStartPackageUri("com.spotify.music", Uri.parse("spotify:search:$enc")) ||
                            tryStartGenericUri(Uri.parse("https://open.spotify.com/search/$enc"))
                    }
                }
                a.contains("youtube") || a == "yt" -> {
                    val i = Intent(Intent.ACTION_SEARCH).apply {
                        setPackage("com.google.android.youtube")
                        putExtra(SearchManager.QUERY, q)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        startActivity(i)
                        true
                    } catch (_: Exception) {
                        val webUri = Uri.parse("https://www.youtube.com/results?search_query=$enc")
                        tryStartPackageUri("com.google.android.youtube", webUri) || tryStartGenericUri(webUri)
                    }
                }
                a.contains("map") || a.contains("harita") -> {
                    val geoUri = Uri.parse("geo:0,0?q=$enc")
                    tryStartPackageUri("com.google.android.apps.maps", geoUri) ||
                        tryStartGenericUri(Uri.parse("https://www.google.com/maps/search/?api=1&query=$enc"))
                }
                a.contains("instagram") || a.contains("insta") -> {
                    val cleanHandle = q.removePrefix("@").trim()
                    val igUri = when {
                        q.startsWith("#") -> {
                            val tag = URLEncoder.encode(q.removePrefix("#").trim(), "UTF-8")
                            Uri.parse("https://www.instagram.com/explore/tags/$tag/")
                        }
                        !cleanHandle.contains(" ") && cleanHandle.matches(Regex("^[A-Za-z0-9._]{2,30}$")) -> {
                            Uri.parse("https://www.instagram.com/$cleanHandle/")
                        }
                        else -> Uri.parse("https://www.instagram.com/explore/search/keyword/?q=$enc")
                    }
                    tryStartPackageUri("com.instagram.android", igUri) ||
                        tryStartGenericUri(igUri) ||
                        launchAppByName("instagram")
                }
                a.contains("tiktok") || a.contains("tik tok") -> {
                    val ttUri = if (q.startsWith("@") && !q.contains(" ")) {
                        val handle = q.removePrefix("@").trim()
                        Uri.parse("https://www.tiktok.com/@$handle")
                    } else {
                        Uri.parse("https://www.tiktok.com/search?q=$enc")
                    }
                    tryStartPackageUri("com.zhiliaoapp.musically", ttUri) ||
                        tryStartPackageUri("com.ss.android.ugc.trill", ttUri) ||
                        tryStartGenericUri(ttUri) ||
                        launchAppByName("tiktok")
                }
                a.contains("play") -> {
                    tryStartPackageUri("com.android.vending", Uri.parse("market://search?q=$enc&c=apps")) ||
                        tryStartGenericUri(Uri.parse("https://play.google.com/store/search?q=$enc&c=apps"))
                }
                a.contains("chrome") || a.contains("google") || a.contains("tarayici") -> {
                    val targetUri = if (!q.contains(" ") && (q.startsWith("http://") || q.startsWith("https://") || q.contains("."))) {
                        val normalized = if (q.startsWith("http://") || q.startsWith("https://")) q else "https://$q"
                        Uri.parse(normalized)
                    } else {
                        Uri.parse("https://www.google.com/search?q=$enc")
                    }
                    tryStartPackageUri("com.android.chrome", targetUri) || tryStartGenericUri(targetUri)
                }
                else -> {
                    launchAppByName(a)
                }
            }
        } catch (_: Exception) {
            launchAppByName(a)
        }
    }

    private data class ScrollFindResult(
        val found: Boolean,
        val matchedLabel: String? = null,
        val reachedEnd: Boolean = false,
        val scrollsDone: Int = 0
    )

    private fun tapMatchedNodeSmart(node: AccessibilityNodeInfo, physW: Int, physH: Int): Boolean {
        val screenArea = physW.toLong().coerceAtLeast(1L) * physH.toLong().coerceAtLeast(1L)
        val maxContainerArea = (screenArea * 0.85).toLong()

        var targetClickable: AccessibilityNodeInfo? = null
        val selfIsClickable = try { node.isClickable } catch (_: Exception) { false }
        if (selfIsClickable) {
            targetClickable = node
        } else {
            var cur: AccessibilityNodeInfo? = try { node.parent } catch (_: Exception) { null }
            var hops = 0
            while (cur != null && hops < 6) {
                val curClickable = try { cur.isClickable } catch (_: Exception) { false }
                if (curClickable) {
                    val pr = Rect()
                    val pArea = try {
                        cur.getBoundsInScreen(pr)
                        pr.width().toLong().coerceAtLeast(0L) * pr.height().toLong().coerceAtLeast(0L)
                    } catch (_: Exception) {
                        Long.MAX_VALUE
                    }
                    if (pArea in 1L..maxContainerArea) {
                        targetClickable = cur
                    }
                    break
                }
                cur = try { cur.parent } catch (_: Exception) { null }
                hops++
            }
        }

        val liveRect = Rect()
        var hasLiveBounds = false
        val boundsSource = node
        try {
            boundsSource.refresh()
            boundsSource.getBoundsInScreen(liveRect)
            if (liveRect.width() > 4 && liveRect.height() > 4 &&
                liveRect.right > 0 && liveRect.left < physW &&
                liveRect.bottom > 0 && liveRect.top < physH
            ) {
                hasLiveBounds = true
            }
        } catch (_: Exception) {}

        if (!hasLiveBounds && targetClickable != null) {
            try {
                targetClickable.refresh()
                targetClickable.getBoundsInScreen(liveRect)
                if (liveRect.width() > 4 && liveRect.height() > 4 &&
                    liveRect.right > 0 && liveRect.left < physW &&
                    liveRect.bottom > 0 && liveRect.top < physH
                ) {
                    hasLiveBounds = true
                }
            } catch (_: Exception) {}
        }

        if (hasLiveBounds) {
            showTapRipple(
                liveRect.centerX().coerceIn(1, (physW - 1).coerceAtLeast(1)),
                liveRect.centerY().coerceIn(1, (physH - 1).coerceAtLeast(1))
            )
        }

        val clickedByNode = if (targetClickable != null) {
            try {
                targetClickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        if (clickedByNode) return true

        if (hasLiveBounds) {
            val tapX = liveRect.centerX().coerceIn(1, (physW - 1).coerceAtLeast(1))
            val tapY = liveRect.centerY().coerceIn(1, (physH - 1).coerceAtLeast(1))
            performTap(tapX, tapY, showRipple = false)
            return true
        }
        return false
    }

    private fun scrollAndFindAndTap(
        targetText: String,
        direction: String = "down",
        maxScrolls: Int = 6
    ): ScrollFindResult {
        val targetCompact = TurkishText.foldTrCompact(targetText)
        if (targetCompact.length < 2) return ScrollFindResult(found = false)

        val (physW, physH) = getPhysicalScreenSize()
        val w = physW.toFloat()
        val h = physH.toFloat()
        val dirNorm = direction.trim().lowercase(Locale.ROOT)
        // "up" scrolls back up (25% -> 78%); default "down" / "scroll_down" scrolls down the list (78% -> 25%)
        val scrollBackUp = dirNorm == "up" || dirNorm == "scroll_up"
        val swipeX = (w * 0.5f).toInt()
        val swipeStartY = if (scrollBackUp) (h * 0.25f).toInt() else (h * 0.78f).toInt()
        val swipeEndY = if (scrollBackUp) (h * 0.78f).toInt() else (h * 0.25f).toInt()

        for (attempt in 0..maxScrolls) {
            if (stopFlag.get()) return ScrollFindResult(found = false, scrollsDone = attempt)
            val root = getActiveAppRootNode() ?: return ScrollFindResult(found = false, scrollsDone = attempt)
            var matchedNode: AccessibilityNodeInfo? = null
            var matchedLabel: String? = null

            fun searchNode(node: AccessibilityNodeInfo?) {
                if (node == null || matchedNode != null) return
                if (node.packageName?.toString() == packageName) return
                if (node.isEditable) return
                val rawT = node.text?.toString()?.trim().orEmpty()
                val rawD = node.contentDescription?.toString()?.trim().orEmpty()
                val hitT = rawT.isNotEmpty() && ContactMatcher.matchesUiLabelSafely(targetText, rawT)
                val hitD = !hitT && rawD.isNotEmpty() && ContactMatcher.matchesUiLabelSafely(targetText, rawD)
                if (hitT || hitD) {
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    if (r.width() > 8 && r.height() > 8 &&
                        r.bottom > 0 && r.top < physH &&
                        r.right > 0 && r.left < physW
                    ) {
                        matchedNode = node
                        matchedLabel = if (hitT) rawT else rawD
                        return
                    }
                }
                for (i in 0 until node.childCount) {
                    searchNode(node.getChild(i))
                }
            }
            searchNode(root)
            if (matchedNode != null) {
                tapMatchedNodeSmart(matchedNode!!, physW, physH)
                return ScrollFindResult(
                    found = true,
                    matchedLabel = matchedLabel ?: targetText,
                    scrollsDone = attempt
                )
            }
            if (attempt < maxScrolls) {
                val beforeSig = collectLightScreenSig()
                performCustomSwipe(swipeX, swipeStartY, swipeX, swipeEndY)
                sleepInterruptible(560L)
                if (stopFlag.get()) {
                    return ScrollFindResult(found = false, scrollsDone = attempt + 1)
                }
                val afterSig = collectLightScreenSig()
                if (afterSig == beforeSig) {
                    return ScrollFindResult(
                        found = false,
                        reachedEnd = true,
                        scrollsDone = attempt + 1
                    )
                }
            }
        }
        return ScrollFindResult(found = false, reachedEnd = false, scrollsDone = maxScrolls)
    }

    private enum class AppLaunchResult { LAUNCHED, ALREADY_FOREGROUND, NOT_FOUND }

    private fun refreshInstalledAppsCache() {
        try {
            val scanned = AppEcosystemKnowledge.scanInstalledApps(packageManager)
            cachedInstalledApps = scanned
            val defaultLauncher = getDefaultLauncherPackage()
            for (app in scanned) {
                val cleanPkg = app.packageName.trim()
                if (cleanPkg.isEmpty()) continue
                val rawLabel = app.displayName.trim()
                if (rawLabel.isEmpty()) continue
                val finalLabel = if (AppNavigationGuard.isLauncherPackage(cleanPkg, defaultLauncher) &&
                    !app.foldedName.contains("ana ekran") &&
                    !app.foldedName.contains("launcher")
                ) {
                    "$rawLabel (Ana Ekran)"
                } else {
                    rawLabel
                }
                appLabelCache[cleanPkg] = finalLabel
            }
        } catch (_: Exception) {}
    }

    private fun isPackageInForeground(pkg: String): Boolean {
        val cleanPkg = pkg.trim()
        if (cleanPkg.isEmpty()) return false
        val livePkg = getActiveAppRootNode()?.packageName?.toString().orEmpty().trim()
        return livePkg.isNotEmpty() && livePkg.equals(cleanPkg, ignoreCase = true)
    }

    private fun tryLaunchPackage(pkg: String, blockIfForeground: Boolean = true): Boolean {
        if (blockIfForeground && isPackageInForeground(pkg)) {
            return false
        }
        return try {
            packageManager.getLaunchIntentForPackage(pkg)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(it)
                true
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun launchSingleAppCandidate(rawQuery: String): AppLaunchResult {
        val qTrim = rawQuery.trim()
        if (qTrim.isEmpty()) return AppLaunchResult.NOT_FOUND
        if (qTrim.contains(".") && !qTrim.contains(" ")) {
            val pkg = qTrim.lowercase(Locale.ROOT)
            if (isPackageInForeground(pkg)) return AppLaunchResult.ALREADY_FOREGROUND
            if (tryLaunchPackage(pkg, blockIfForeground = true)) return AppLaunchResult.LAUNCHED
        }
        val q = TurkishText.foldTrWords(qTrim)
        if (q.isEmpty()) return AppLaunchResult.NOT_FOUND

        val currentActivePkg = getActiveAppRootNode()?.packageName?.toString().orEmpty().trim()
        APP_ALIASES[q]?.let { candidates ->
            if (currentActivePkg.isNotBlank() && candidates.any { it.equals(currentActivePkg, ignoreCase = true) }) {
                return AppLaunchResult.ALREADY_FOREGROUND
            }
            for (pkg in candidates) {
                if (tryLaunchPackage(pkg, blockIfForeground = true)) return AppLaunchResult.LAUNCHED
            }
        }

        if (cachedInstalledApps.isEmpty()) refreshInstalledAppsCache()
        val matched = AppEcosystemKnowledge.findBestMatchingApp(
            rawQuery = qTrim,
            installedApps = cachedInstalledApps,
            preferredCurrentPkg = currentActivePkg,
            extraAliases = APP_ALIASES
        )
        if (matched != null) {
            if (isPackageInForeground(matched.packageName)) return AppLaunchResult.ALREADY_FOREGROUND
            if (tryLaunchPackage(matched.packageName, blockIfForeground = true)) return AppLaunchResult.LAUNCHED
        }

        if (q == "kamera") {
            if (currentActivePkg.contains("camera", ignoreCase = true)) {
                return AppLaunchResult.ALREADY_FOREGROUND
            }
            try {
                startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return AppLaunchResult.LAUNCHED
            } catch (_: Exception) {}
        }
        return AppLaunchResult.NOT_FOUND
    }

    private val appLabelCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun getDefaultLauncherPackage(): String? {
        return try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName?.takeIf { it.isNotBlank() && it != "android" }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveAppDisplayName(pkg: String): String {
        val cleanPkg = pkg.trim()
        if (cleanPkg.isEmpty() || cleanPkg == "bilinmiyor") return "Bilinmiyor"
        appLabelCache[cleanPkg]?.let { return it }
        val defaultLauncher = getDefaultLauncherPackage()
        val label = try {
            val info = packageManager.getApplicationInfo(cleanPkg, 0)
            packageManager.getApplicationLabel(info)?.toString()?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }.ifEmpty {
            AppNavigationGuard.knownAppNameForPackage(cleanPkg, defaultLauncher)
        }
        val finalLabel = if (AppNavigationGuard.isLauncherPackage(cleanPkg, defaultLauncher) &&
            !TurkishText.foldTrWords(label).contains("ana ekran") &&
            !TurkishText.foldTrWords(label).contains("launcher")
        ) {
            "$label (Ana Ekran)"
        } else {
            label
        }
        appLabelCache[cleanPkg] = finalLabel
        return finalLabel
    }

    private fun resolveSingleAppPackage(rawQuery: String, currentActivePkg: String): String? {
        val qTrim = rawQuery.trim()
        if (qTrim.isEmpty()) return null
        if (qTrim.contains(".") && !qTrim.contains(" ")) {
            return qTrim.lowercase(Locale.ROOT)
        }
        val q = TurkishText.foldTrWords(qTrim)
        if (q.isEmpty()) return null

        if (cachedInstalledApps.isEmpty()) refreshInstalledAppsCache()
        AppEcosystemKnowledge.findBestMatchingApp(
            rawQuery = qTrim,
            installedApps = cachedInstalledApps,
            preferredCurrentPkg = currentActivePkg,
            extraAliases = APP_ALIASES
        )?.let { return it.packageName.lowercase(Locale.ROOT) }

        APP_ALIASES[q]?.let { candidates ->
            if (currentActivePkg.isNotBlank() && candidates.any { it.equals(currentActivePkg, ignoreCase = true) }) {
                return currentActivePkg.lowercase(Locale.ROOT)
            }
            candidates.firstOrNull { pkg ->
                try { packageManager.getLaunchIntentForPackage(pkg) != null } catch (_: Exception) { false }
            }?.let { return it.lowercase(Locale.ROOT) }
            candidates.firstOrNull()?.let { return it.lowercase(Locale.ROOT) }
        }
        return null
    }

    private fun resolveTargetPackageForApp(nameOrPkg: String, currentActivePkg: String = ""): String? {
        val fixed = TurkishText.fixSpeechTypos(nameOrPkg.trim())
        resolveSingleAppPackage(fixed, currentActivePkg)?.let { return it }
        val stripped = TurkishText.stripTurkishAccusative(fixed)
        if (stripped != fixed) {
            resolveSingleAppPackage(stripped, currentActivePkg)?.let { return it }
        }
        return null
    }

    private fun launchAppByNameWithStatus(nameOrPkg: String): AppLaunchResult {
        val fixed = TurkishText.fixSpeechTypos(nameOrPkg.trim())
        val firstRes = launchSingleAppCandidate(fixed)
        if (firstRes != AppLaunchResult.NOT_FOUND) return firstRes
        val stripped = TurkishText.stripTurkishAccusative(fixed)
        if (stripped != fixed) {
            return launchSingleAppCandidate(stripped)
        }
        return AppLaunchResult.NOT_FOUND
    }

    private fun launchAppByName(nameOrPkg: String): Boolean {
        return launchAppByNameWithStatus(nameOrPkg) != AppLaunchResult.NOT_FOUND
    }

    private fun tryInstantLocalCommand(goal: String): Boolean {
        val resolved = TurkishText.resolveSelfCorrection(goal)
        val g = TurkishText.foldTrWords(resolved)
        if (!LocalShortcutGuard.isShortSingleCommand(resolved, g)) return false
        return when {
            g == "ana ekran" || g == "ana ekrana don" || g == "ana sayfaya don" || g == "ana sayfaya git" -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
                setStatus("✓ Ana ekrana dönüldü", "#34D399")
                speak("Ana ekrana döndüm.")
                true
            }
            g == "geri" || g == "geri git" || g == "geri don" -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                setStatus("✓ Geri gidildi", "#34D399")
                true
            }
            g == "bildirimleri ac" || g == "bildirimler" || g == "bildirim panelini ac" -> {
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                setStatus("✓ Bildirimler açıldı", "#34D399")
                true
            }
            g == "son uygulamalar" || g == "son uygulamalari ac" -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
                setStatus("✓ Son uygulamalar", "#34D399")
                true
            }
            g == "hizli ayarlari ac" || g == "hizli ayarlar" || g == "kontrol merkezini ac" -> {
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                setStatus("✓ Hızlı ayarlar açıldı", "#34D399")
                true
            }
            g == "el fenerini ac" || g == "feneri ac" || g == "flasi ac" || g == "fener ac" -> {
                val res = executeToggleFlashlight("on")
                setStatus("✓ $res", "#34D399")
                true
            }
            g == "el fenerini kapat" || g == "feneri kapat" || g == "flasi kapat" || g == "fener kapat" -> {
                val res = executeToggleFlashlight("off")
                setStatus("✓ $res", "#34D399")
                true
            }
            LocalShortcutGuard.isLocalScreenshotCommand(g) -> {
                val activePkg = getActiveAppRootNode()?.packageName?.toString().orEmpty()
                val (ok, msg) = executeCaptureShot(activePkg, saveToGallery = true)
                setStatus(
                    if (ok) "✓ Ekran görüntüsü kaydedildi" else "⚠ $msg",
                    if (ok) "#34D399" else "#F59E0B"
                )
                true
            }
            Regex("^(.+?)\\s+(?:ac|uygulamasini ac)$").matches(g) &&
                LocalShortcutGuard.canUseOpenAppShortcut(resolved, g) -> {
                val appName = g
                    .replace(Regex("\\s+uygulamasini\\s+ac$"), "")
                    .replace(Regex("\\s+ac$"), "")
                    .trim()
                when (launchAppByNameWithStatus(appName)) {
                    AppLaunchResult.LAUNCHED -> {
                        setStatus("✓ $appName açıldı", "#34D399")
                        speak("$appName açıldı.")
                        true
                    }
                    AppLaunchResult.ALREADY_FOREGROUND -> {
                        setStatus("✓ Zaten $appName içindesin", "#34D399")
                        true
                    }
                    AppLaunchResult.NOT_FOUND -> false
                }
            }
            else -> false
        }
    }

    private fun getActiveAppRootNode(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        val activePkg = activeRoot?.packageName?.toString().orEmpty()
        if (activeRoot != null && activePkg.isNotEmpty() && activePkg != packageName) {
            return activeRoot
        }
        try {
            val appWindows = windows?.filter {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    it.root != null &&
                    it.root?.packageName?.toString() != packageName
            }.orEmpty()
            val focused = appWindows.firstOrNull { it.isFocused || it.isActive }
            if (focused?.root != null) return focused.root
            val top = appWindows.maxByOrNull { it.layer }
            if (top?.root != null) return top.root
        } catch (_: Exception) {}
        return activeRoot
    }

    private fun getPhysicalScreenSize(): Pair<Int, Int> {
        val winMgr = wm ?: (getSystemService(WINDOW_SERVICE) as? WindowManager)
        if (winMgr != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val bounds = winMgr.maximumWindowMetrics.bounds
                    if (bounds.width() >= 2 && bounds.height() >= 2) {
                        return Pair(bounds.width(), bounds.height())
                    }
                } catch (_: Exception) {}
            }
            try {
                val metrics = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                val d: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try { this.display } catch (_: Exception) { null } ?: winMgr.defaultDisplay
                } else {
                    winMgr.defaultDisplay
                }
                @Suppress("DEPRECATION")
                d?.getRealMetrics(metrics)
                if (metrics.widthPixels >= 2 && metrics.heightPixels >= 2) {
                    return Pair(metrics.widthPixels, metrics.heightPixels)
                }
            } catch (_: Exception) {}
        }
        return Pair(1080, 2400)
    }

    private data class SomObservation(
        val activePackage: String,
        val activeAppName: String,
        val screenWidth: Int,
        val screenHeight: Int,
        val nodes: List<SomNode>,
        val passiveTexts: List<String>,
        val uiSummaryText: String,
        val uiHash: String,
        val somNodeRefs: Map<Int, AccessibilityNodeInfo> = emptyMap(),
        val activeAppCategory: AppCategory = AppCategory.GENERAL,
        val hasScrollableContainer: Boolean = false,
        val isAppHomeScreen: Boolean = false
    )

    private data class ScreenshotCaptureResult(
        val base64: String?,
        val visualHash: String,
        val isSecureBlack: Boolean,
        val failureCode: Int,
        val bitmapWidth: Int = 0,
        val bitmapHeight: Int = 0
    )

    private fun collectLightScreenSig(): String {
        val snap = collectSomObservation(includeSummaryAndCategory = false)
        return "${snap.activePackage}|${snap.uiHash}"
    }

    private fun collectSomObservation(includeSummaryAndCategory: Boolean = true): SomObservation {
        val (physW, physH) = getPhysicalScreenSize()
        val sw = physW.coerceAtLeast(2)
        val sh = physH.coerceAtLeast(2)
        val root = getActiveAppRootNode()
            ?: return SomObservation(
                activePackage = "bilinmiyor",
                activeAppName = "Bilinmiyor",
                screenWidth = sw,
                screenHeight = sh,
                nodes = emptyList(),
                passiveTexts = emptyList(),
                uiSummaryText = "Aktif pencere okunamadı.",
                uiHash = "empty",
                somNodeRefs = emptyMap(),
                activeAppCategory = AppCategory.GENERAL
            )
        val pkg = root.packageName?.toString().orEmpty().ifEmpty { "bilinmiyor" }
        val appName = if (includeSummaryAndCategory) resolveAppDisplayName(pkg) else ""
        val nodes = ArrayList<SomNode>()
        val nodeRefs = if (includeSummaryAndCategory) HashMap<Int, AccessibilityNodeInfo>() else null
        val passiveTexts = ArrayList<String>()
        val seenInteractive = HashSet<String>()
        val seenPassive = HashSet<String>()
        var hasScrollable = false

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.packageName?.toString() == packageName && pkg != packageName) return
            if (!hasScrollable && node.isVisibleToUser) {
                val cls = node.className?.toString().orEmpty()
                if (node.isScrollable ||
                    cls.contains("RecyclerView", ignoreCase = true) ||
                    cls.contains("ListView", ignoreCase = true) ||
                    cls.contains("ScrollView", ignoreCase = true) ||
                    cls.contains("NestedScrollView", ignoreCase = true) ||
                    cls.contains("ViewPager", ignoreCase = true)
                ) {
                    val sr = Rect()
                    node.getBoundsInScreen(sr)
                    if (sr.width() > 10 && sr.height() > 10 && sr.bottom > 0 && sr.top < sh && sr.right > 0 && sr.left < sw) {
                        hasScrollable = true
                    }
                }
            }
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val resId = node.viewIdResourceName?.substringAfterLast("/")?.take(32).orEmpty()
            val label = txt.ifEmpty { desc }
            val interactive = node.isClickable || node.isEditable || node.isCheckable || node.isLongClickable

            if (interactive && nodes.size < MAX_SOM_NODES) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 10 && r.height() > 10 && r.bottom > 0 && r.top < sh && r.right > 0 && r.left < sw) {
                    val left = r.left.coerceIn(0, sw - 1)
                    val top = r.top.coerceIn(0, sh - 1)
                    val right = r.right.coerceIn(left + 1, sw)
                    val bottom = r.bottom.coerceIn(top + 1, sh)
                    val cx = ((left + right) / 2).coerceIn(1, sw - 1)
                    val cy = ((top + bottom) / 2).coerceIn(1, sh - 1)
                    val dedupKey = "${cx / 16}_${cy / 16}_${resId.take(14)}_${label.take(16)}"
                    if (seenInteractive.add(dedupKey)) {
                        val nextId = nodes.size + 1
                        nodes.add(
                            SomNode(
                                id = nextId,
                                left = left,
                                top = top,
                                right = right,
                                bottom = bottom,
                                centerX = cx,
                                centerY = cy,
                                normX = NormalizedCoords.toNormX(cx, sw),
                                normY = NormalizedCoords.toNormY(cy, sh),
                                label = label,
                                resId = resId,
                                clickable = node.isClickable,
                                editable = node.isEditable,
                                scrollable = node.isScrollable,
                                checkable = node.isCheckable,
                                checked = node.isChecked
                            )
                        )
                        nodeRefs?.put(nextId, node)
                    }
                }
            } else if (!interactive && label.length >= 2 && passiveTexts.size < 25) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 6 && r.height() > 6 && r.bottom > 0 && r.top < sh && r.right > 0 && r.left < sw) {
                    val shortLbl = label.replace("\n", " ").take(45)
                    if (seenPassive.add(shortLbl)) {
                        passiveTexts.add(shortLbl)
                    }
                }
            }

            for (i in 0 until node.childCount) {
                walk(node.getChild(i))
            }
        }

        walk(root)
        val summary = if (includeSummaryAndCategory) SomFormatter.formatForPrompt(nodes, passiveTexts) else ""
        val hash = SomFormatter.computeUiHash(pkg, nodes, passiveTexts)
        val activeCategory = if (includeSummaryAndCategory) {
            AppEcosystemKnowledge.resolveCategoryForPackage(
                pm = packageManager,
                pkg = pkg,
                displayName = appName,
                installedApps = cachedInstalledApps
            )
        } else {
            AppCategory.GENERAL
        }
        val appHome = if (includeSummaryAndCategory) {
            AppNavigationGuard.isLikelyAppHomeScreen(pkg, nodes, passiveTexts, sh)
        } else {
            false
        }
        return SomObservation(
            activePackage = pkg,
            activeAppName = appName,
            screenWidth = sw,
            screenHeight = sh,
            nodes = nodes,
            passiveTexts = passiveTexts,
            uiSummaryText = summary,
            uiHash = hash,
            somNodeRefs = nodeRefs ?: emptyMap(),
            activeAppCategory = activeCategory,
            hasScrollableContainer = hasScrollable,
            isAppHomeScreen = appHome
        )
    }

    private data class RenderedAnnotation(
        val shape: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val cx: Float,
        val cy: Float,
        val x2: Float,
        val y2: Float,
        val radiusPx: Float,
        val label: String,
        val strokeColor: Int,
        val textColor: Int,
        val bgColor: Int
    )

    private fun safeParseColor(hex: String, fallback: Int): Int = try {
        Color.parseColor(hex)
    } catch (_: Exception) {
        fallback
    }

    private inner class SkydiveAnnotationView(ctx: android.content.Context) : View(ctx) {
        private var items: List<RenderedAnnotation> = emptyList()

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#B3050811")
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 13.5f, resources.displayMetrics
            )
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val drawRect = RectF()
        private val glowRect = RectF()
        private val cardRect = RectF()
        private val arrowPath = Path()

        fun setAnnotations(newItems: List<RenderedAnnotation>) {
            items = newItems
            invalidate()
        }

        fun clear() {
            items = emptyList()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat().coerceAtLeast(100f)
            val h = height.toFloat().coerceAtLeast(100f)
            val pad = dp(12).toFloat()
            val maxCardW = dp(250).coerceAtMost((w - pad * 2).toInt()).coerceAtLeast(dp(120))
            val cardPadH = dp(12).toFloat()
            val cardPadV = dp(8).toFloat()

            for (item in items) {
                val baseRgb = item.strokeColor and 0x00FFFFFF
                when (item.shape) {
                    "highlight" -> {
                        drawRect.set(
                            (item.left - dp(4)).coerceAtLeast(2f),
                            (item.top - dp(4)).coerceAtLeast(2f),
                            (item.right + dp(4)).coerceAtMost(w - 2f),
                            (item.bottom + dp(4)).coerceAtMost(h - 2f)
                        )
                        fillPaint.color = (0x38 shl 24) or baseRgb
                        canvas.drawRoundRect(drawRect, dp(12).toFloat(), dp(12).toFloat(), fillPaint)
                        outlinePaint.strokeWidth = dp(5).toFloat()
                        canvas.drawRoundRect(drawRect, dp(12).toFloat(), dp(12).toFloat(), outlinePaint)
                        strokePaint.color = item.strokeColor
                        strokePaint.strokeWidth = dp(3).toFloat()
                        canvas.drawRoundRect(drawRect, dp(12).toFloat(), dp(12).toFloat(), strokePaint)
                    }
                    "arrow" -> {
                        val tx = item.cx
                        val ty = item.cy
                        val sx: Float
                        val sy: Float
                        if (item.x2 >= 0f && item.y2 >= 0f) {
                            sx = item.x2
                            sy = item.y2
                        } else {
                            val offset = dp(96).toFloat()
                            sx = (if (tx > w * 0.5f) tx - offset else tx + offset).coerceIn(pad, w - pad)
                            sy = (if (ty > h * 0.35f) ty - offset else ty + offset).coerceIn(pad * 3, h - pad * 3)
                        }
                        val dx = tx - sx
                        val dy = ty - sy
                        val angle = atan2(dy.toDouble(), dx.toDouble())
                        val headLen = dp(18).toFloat()
                        val endX = if (hypot(dx.toDouble(), dy.toDouble()) > headLen) {
                            tx - (cos(angle) * dp(6)).toFloat()
                        } else tx
                        val endY = if (hypot(dx.toDouble(), dy.toDouble()) > headLen) {
                            ty - (sin(angle) * dp(6)).toFloat()
                        } else ty

                        outlinePaint.strokeWidth = dp(7).toFloat()
                        canvas.drawLine(sx, sy, endX, endY, outlinePaint)
                        strokePaint.color = item.strokeColor
                        strokePaint.strokeWidth = dp(4).toFloat()
                        canvas.drawLine(sx, sy, endX, endY, strokePaint)

                        val wingAngle = 0.52
                        val p1x = tx - (headLen * cos(angle - wingAngle)).toFloat()
                        val p1y = ty - (headLen * sin(angle - wingAngle)).toFloat()
                        val p2x = tx - (headLen * cos(angle + wingAngle)).toFloat()
                        val p2y = ty - (headLen * sin(angle + wingAngle)).toFloat()
                        arrowPath.reset()
                        arrowPath.moveTo(tx, ty)
                        arrowPath.lineTo(p1x, p1y)
                        arrowPath.lineTo(p2x, p2y)
                        arrowPath.close()
                        outlinePaint.strokeWidth = dp(2).toFloat()
                        canvas.drawPath(arrowPath, outlinePaint)
                        fillPaint.color = item.strokeColor
                        canvas.drawPath(arrowPath, fillPaint)

                        strokePaint.color = (0x88 shl 24) or baseRgb
                        strokePaint.strokeWidth = dp(2).toFloat()
                        canvas.drawCircle(tx, ty, dp(14).toFloat(), strokePaint)
                    }
                    "circle" -> {
                        val halfW = ((item.right - item.left) / 2f).coerceAtLeast(item.radiusPx)
                        val halfH = ((item.bottom - item.top) / 2f).coerceAtLeast(item.radiusPx * 0.8f)
                        drawRect.set(
                            (item.cx - halfW - dp(6)).coerceAtLeast(4f),
                            (item.cy - halfH - dp(6)).coerceAtLeast(4f),
                            (item.cx + halfW + dp(6)).coerceAtMost(w - 4f),
                            (item.cy + halfH + dp(6)).coerceAtMost(h - 4f)
                        )
                        glowRect.set(drawRect.left - dp(4), drawRect.top - dp(4), drawRect.right + dp(4), drawRect.bottom + dp(4))
                        strokePaint.color = (0x4D shl 24) or baseRgb
                        strokePaint.strokeWidth = dp(7).toFloat()
                        canvas.drawOval(glowRect, strokePaint)
                        outlinePaint.strokeWidth = dp(5).toFloat()
                        canvas.drawOval(drawRect, outlinePaint)
                        strokePaint.color = item.strokeColor
                        strokePaint.strokeWidth = 3.5f * resources.displayMetrics.density
                        canvas.drawOval(drawRect, strokePaint)
                        fillPaint.color = item.strokeColor
                        canvas.drawCircle(drawRect.right - dp(4), drawRect.top + dp(4), dp(4).toFloat(), fillPaint)
                    }
                }

                if (item.label.isNotBlank()) {
                    textPaint.color = item.textColor
                    val innerMaxW = (maxCardW - cardPadH * 2).toInt().coerceAtLeast(dp(60))
                    val layout = StaticLayout.Builder
                        .obtain(item.label, 0, item.label.length, textPaint, innerMaxW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(dp(2).toFloat(), 1f)
                        .setIncludePad(false)
                        .build()
                    var maxLineW = 0f
                    for (i in 0 until layout.lineCount) {
                        val lw = layout.getLineWidth(i)
                        if (lw > maxLineW) maxLineW = lw
                    }
                    val cardW = (maxLineW + cardPadH * 2).coerceIn(dp(68).toFloat(), maxCardW.toFloat())
                    val cardH = layout.height + cardPadV * 2
                    val cardLeft = (item.cx - cardW / 2f).coerceIn(pad, (w - cardW - pad).coerceAtLeast(pad))
                    val anchorTop = if (item.shape == "callout") item.cy - cardH / 2f else item.top - cardH - dp(16)
                    val cardTop = if (item.shape != "callout" && item.top < dp(130)) {
                        (item.bottom + dp(16)).coerceAtMost((h - cardH - pad).coerceAtLeast(pad))
                    } else {
                        anchorTop.coerceIn(dp(36).toFloat(), (h - cardH - pad).coerceAtLeast(dp(36).toFloat()))
                    }
                    cardRect.set(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH)
                    fillPaint.color = item.bgColor
                    canvas.drawRoundRect(cardRect, dp(14).toFloat(), dp(14).toFloat(), fillPaint)
                    strokePaint.color = item.strokeColor
                    strokePaint.strokeWidth = 1.5f * resources.displayMetrics.density
                    canvas.drawRoundRect(cardRect, dp(14).toFloat(), dp(14).toFloat(), strokePaint)

                    canvas.save()
                    canvas.translate(cardRect.left + cardPadH, cardRect.top + cardPadV)
                    layout.draw(canvas)
                    canvas.restore()
                }
            }
        }
    }

    private fun ensureAnnotationOverlay(): SkydiveAnnotationView? {
        if (!Settings.canDrawOverlays(this)) return null
        annotationOverlayView?.let { return it }
        val view = SkydiveAnnotationView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        return try {
            wm?.addView(view, lp)
            annotationOverlayView = view
            view
        } catch (_: Exception) {
            null
        }
    }

    private fun showScreenAnnotations(rawList: List<ScreenAnnotation>, obs: SomObservation) {
        if (rawList.isEmpty()) return
        val sw = obs.screenWidth.coerceAtLeast(2)
        val sh = obs.screenHeight.coerceAtLeast(2)
        val resolved = rawList.map { ann ->
            val node = if (ann.targetId > 0) obs.nodes.firstOrNull { it.id == ann.targetId } else null
            val defaultRad = (minOf(sw, sh) * (ann.radius.toFloat() / 1000f)).coerceIn(dp(24).toFloat(), dp(160).toFloat())
            val l: Float
            val t: Float
            val r: Float
            val b: Float
            val cx: Float
            val cy: Float
            if (node != null) {
                l = node.left.toFloat()
                t = node.top.toFloat()
                r = node.right.toFloat()
                b = node.bottom.toFloat()
                cx = node.centerX.toFloat()
                cy = node.centerY.toFloat()
            } else {
                cx = NormalizedCoords.toPixelX(ann.x, sw).toFloat()
                cy = NormalizedCoords.toPixelY(ann.y, sh).toFloat()
                l = (cx - defaultRad).coerceAtLeast(0f)
                t = (cy - defaultRad).coerceAtLeast(0f)
                r = (cx + defaultRad).coerceAtMost(sw.toFloat())
                b = (cy + defaultRad).coerceAtMost(sh.toFloat())
            }
            val x2Px = if (ann.x2 in 0..1000) NormalizedCoords.toPixelX(ann.x2, sw).toFloat() else -1f
            val y2Px = if (ann.y2 in 0..1000) NormalizedCoords.toPixelY(ann.y2, sh).toFloat() else -1f
            RenderedAnnotation(
                shape = ann.shape,
                left = l,
                top = t,
                right = r,
                bottom = b,
                cx = cx,
                cy = cy,
                x2 = x2Px,
                y2 = y2Px,
                radiusPx = defaultRad,
                label = ann.label,
                strokeColor = safeParseColor(ann.strokeColorHex, Color.parseColor("#38BDF8")),
                textColor = safeParseColor(ann.textColorHex, Color.parseColor("#F8FAFC")),
                bgColor = safeParseColor(ann.bgColorHex, Color.parseColor("#EB0F172A"))
            )
        }
        val dismissMs = rawList.maxOfOrNull { it.autoDismissMs } ?: 15000L
        activeAnnotationsCount = resolved.size
        mainHandler.post {
            val view = ensureAnnotationOverlay() ?: return@post
            view.setAnnotations(resolved)
            view.visibility = View.VISIBLE
            btnClearAnnot?.visibility = View.VISIBLE
            annotationAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            val r = Runnable { clearAllAnnotations() }
            annotationAutoDismissRunnable = r
            mainHandler.postDelayed(r, dismissMs)
        }
    }

    private fun clearAllAnnotations() {
        activeAnnotationsCount = 0
        mainHandler.post {
            annotationAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            annotationAutoDismissRunnable = null
            annotationOverlayView?.clear()
            annotationOverlayView?.visibility = View.GONE
            btnClearAnnot?.visibility = View.GONE
        }
    }

    private fun purgeExpiredCachedShots(maxAgeMs: Long) {
        try {
            val dir = File(cacheDir, "skydive_shots")
            if (!dir.exists()) return
            val now = System.currentTimeMillis()
            dir.listFiles()?.forEach { file ->
                if (file.isFile && (maxAgeMs <= 0L || now - file.lastModified() >= maxAgeMs)) {
                    file.delete()
                }
            }
            if (maxAgeMs <= 0L || !AgentState.hasSavedScreenshot()) {
                AgentState.clearScreenshot()
            }
        } catch (_: Exception) {}
    }

    @Volatile
    private var savedAnnotVisibleForShot = false

    private fun setOverlayVisibilitySync(visible: Boolean) {
        val v = overlayView
        val av = annotationOverlayView
        if (v == null && av == null) return
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                if (!visible) {
                    savedAnnotVisibleForShot = av != null && av.visibility == View.VISIBLE
                    v?.visibility = View.INVISIBLE
                    if (savedAnnotVisibleForShot) av?.visibility = View.INVISIBLE
                } else {
                    v?.visibility = View.VISIBLE
                    if (savedAnnotVisibleForShot) {
                        av?.visibility = View.VISIBLE
                        savedAnnotVisibleForShot = false
                    }
                }
            } catch (_: Exception) {}
            latch.countDown()
        }
        try { latch.await(150L, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
    }

    private fun captureSomScreenshot(
        nodes: List<SomNode>,
        screenW: Int,
        screenH: Int
    ): ScreenshotCaptureResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return ScreenshotCaptureResult(null, "noapi", isSecureBlack = false, failureCode = -1)
        }

        val wasVisible = overlayView?.visibility == View.VISIBLE || annotationOverlayView?.visibility == View.VISIBLE
        if (wasVisible) {
            setOverlayVisibilitySync(false)
            try { Thread.sleep(55L) } catch (_: InterruptedException) {}
        }

        val latch = CountDownLatch(1)
        var base64Result: String? = null
        var visualHash = "noshot"
        var isSecure = false
        var failCode = 0
        var capturedBitmapW = 0
        var capturedBitmapH = 0

        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var hw: Bitmap? = null
                        var sw: Bitmap? = null
                        var scaled: Bitmap? = null
                        try {
                            hw = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                            screenshot.hardwareBuffer.close()
                            if (hw != null) {
                                sw = hw.copy(Bitmap.Config.ARGB_8888, false)
                                hw.recycle()
                                hw = null

                                val origW = sw.width.coerceAtLeast(1)
                                val origH = sw.height.coerceAtLeast(1)
                                capturedBitmapW = origW
                                capturedBitmapH = origH
                                val targetW = origW.coerceAtMost(SOM_TARGET_WIDTH)
                                val targetH = (origH * targetW.toFloat() / origW).roundToInt().coerceAtLeast(120)
                                val rawScaled = Bitmap.createScaledBitmap(sw, targetW, targetH, true)
                                sw.recycle()
                                sw = null
                                scaled = if (rawScaled.isMutable) {
                                    rawScaled
                                } else {
                                    val mut = rawScaled.copy(Bitmap.Config.ARGB_8888, true)
                                    rawScaled.recycle()
                                    mut
                                }

                                // Sample 16x16 interior grid BEFORE drawing SoM labels
                                val sampleRgb = IntArray(256)
                                val grayGrid = IntArray(256)
                                val sxMin = (scaled.width * 0.08f).toInt()
                                val sxSpan = (scaled.width * 0.84f).toInt().coerceAtLeast(1)
                                val syMin = (scaled.height * 0.08f).toInt()
                                val sySpan = (scaled.height * 0.84f).toInt().coerceAtLeast(1)
                                var idx = 0
                                for (gy in 0 until 16) {
                                    val py = (syMin + (gy * sySpan) / 15).coerceIn(0, scaled.height - 1)
                                    for (gx in 0 until 16) {
                                        val px = (sxMin + (gx * sxSpan) / 15).coerceIn(0, scaled.width - 1)
                                        val pixel = scaled.getPixel(px, py)
                                        sampleRgb[idx] = pixel
                                        val r = (pixel shr 16) and 0xFF
                                        val g = (pixel shr 8) and 0xFF
                                        val b = pixel and 0xFF
                                        grayGrid[idx] = (r * 30 + g * 59 + b * 11) / 100
                                        idx++
                                    }
                                }

                                visualHash = ScreenFrameAnalyzer.computeVisualGridHash(grayGrid)
                                if (ScreenFrameAnalyzer.isLikelySecureBlackFrame(sampleRgb)) {
                                    isSecure = true
                                } else {
                                    drawSomBadgesOnBitmap(scaled, nodes, origW, origH)
                                    val bos = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, SOM_JPEG_QUALITY, bos)
                                    base64Result = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                                }
                            }
                        } catch (_: Exception) {
                            failCode = -2
                        } finally {
                            try { hw?.recycle() } catch (_: Exception) {}
                            try { sw?.recycle() } catch (_: Exception) {}
                            try { scaled?.recycle() } catch (_: Exception) {}
                            if (wasVisible) setOverlayVisibilitySync(true)
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        failCode = errorCode
                        // API 34+ ERROR_TAKE_SCREENSHOT_SECURE_WINDOW == 6
                        if (Build.VERSION.SDK_INT >= 34 && errorCode == 6) {
                            isSecure = true
                        }
                        if (wasVisible) setOverlayVisibilitySync(true)
                        latch.countDown()
                    }
                }
            )
            latch.await(2500L, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            failCode = -3
        } finally {
            if (wasVisible) {
                mainHandler.post {
                    try {
                        overlayView?.visibility = View.VISIBLE
                        if (savedAnnotVisibleForShot) {
                            annotationOverlayView?.visibility = View.VISIBLE
                            savedAnnotVisibleForShot = false
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        return ScreenshotCaptureResult(
            base64 = base64Result,
            visualHash = visualHash,
            isSecureBlack = isSecure,
            failureCode = failCode,
            bitmapWidth = capturedBitmapW,
            bitmapHeight = capturedBitmapH
        )
    }

    private fun drawSomBadgesOnBitmap(
        bitmap: Bitmap,
        nodes: List<SomNode>,
        screenW: Int,
        screenH: Int
    ) {
        if (nodes.isEmpty()) return
        val canvas = Canvas(bitmap)
        val scaleX = bitmap.width.toFloat() / screenW.coerceAtLeast(1).toFloat()
        val scaleY = bitmap.height.toFloat() / screenH.coerceAtLeast(1).toFloat()

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.0f
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = 1.5f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val placedBadges = ArrayList<RectF>()
        val fm = textPaint.fontMetrics

        for (n in nodes) {
            val l = (n.left * scaleX).coerceIn(0f, bitmap.width - 2f)
            val t = (n.top * scaleY).coerceIn(0f, bitmap.height - 2f)
            val r = (n.right * scaleX).coerceIn(l + 2f, bitmap.width.toFloat())
            val b = (n.bottom * scaleY).coerceIn(t + 2f, bitmap.height.toFloat())

            val color = when {
                n.editable -> Color.parseColor("#E60077B6")
                n.scrollable || n.checkable -> Color.parseColor("#E67B2CBF")
                else -> Color.parseColor("#E6D90429")
            }
            boxPaint.color = color
            bgPaint.color = color
            canvas.drawRect(l, t, r, b, boxPaint)

            val label = n.id.toString()
            val textW = textPaint.measureText(label)
            val badgeW = (textW + 12f).coerceAtLeast(24f)
            val badgeH = 22f
            var bx = l.coerceIn(0f, (bitmap.width - badgeW).coerceAtLeast(0f))
            var by = (t - 2f).coerceIn(0f, (bitmap.height - badgeH).coerceAtLeast(0f))

            var rect = RectF(bx, by, bx + badgeW, by + badgeH)
            var tries = 0
            while (tries < 4 && placedBadges.any { RectF.intersects(it, rect) }) {
                by = (by + badgeH + 2f).coerceAtMost((bitmap.height - badgeH).coerceAtLeast(0f))
                if (by + badgeH >= bitmap.height - 1f) {
                    bx = (bx + badgeW + 2f).coerceAtMost((bitmap.width - badgeW).coerceAtLeast(0f))
                }
                rect = RectF(bx, by, bx + badgeW, by + badgeH)
                tries++
            }
            placedBadges.add(rect)
            canvas.drawRoundRect(rect, 6f, 6f, bgPaint)
            canvas.drawRoundRect(rect, 6f, 6f, borderPaint)
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, rect.centerX(), baseline, textPaint)
        }
    }

    private fun waitForScreenToSettle(actionStartMs: Long, minSettleMs: Long, maxWaitMs: Long) {
        val deadline = actionStartMs + maxWaitMs
        var sawWindowEvent = false
        var sawAnyEvent = false

        while (!stopFlag.get()) {
            val now = SystemClock.elapsedRealtime()
            if (pendingSteeringWake && now >= actionStartMs + 250L) return
            if (lastWindowChangeMs > actionStartMs) {
                sawWindowEvent = true
                sawAnyEvent = true
                break
            }
            if (lastContentChangeMs > actionStartMs) {
                sawAnyEvent = true
                break
            }
            if (now >= actionStartMs + minSettleMs || now >= deadline) break
            synchronized(uiEventMonitor) {
                try { uiEventMonitor.wait(60L) } catch (_: InterruptedException) {}
            }
        }

        if (stopFlag.get() || pendingSteeringWake) return
        val extraSettleMs = when {
            sawWindowEvent -> 750L
            sawAnyEvent -> 600L
            else -> 250L
        }
        val settleUntil = (SystemClock.elapsedRealtime() + extraSettleMs).coerceAtMost(deadline)
        while (!stopFlag.get() && !pendingSteeringWake && SystemClock.elapsedRealtime() < settleUntil) {
            val remaining = (settleUntil - SystemClock.elapsedRealtime()).coerceIn(1L, 80L)
            synchronized(uiEventMonitor) {
                try { uiEventMonitor.wait(remaining) } catch (_: InterruptedException) {}
            }
        }
    }

    private fun sleepInterruptible(ms: Long) {
        val end = SystemClock.elapsedRealtime() + ms
        while (!stopFlag.get() && SystemClock.elapsedRealtime() < end) {
            val slice = (end - SystemClock.elapsedRealtime()).coerceIn(1L, 80L)
            try { Thread.sleep(slice) } catch (_: InterruptedException) { break }
        }
    }

    private fun performTap(x: Int, y: Int, durationMs: Long = -1L, showRipple: Boolean = true) {
        val resolvedMs = if (durationMs > 0L) durationMs else GeminiAgentClient.getActionSpeed(this).tapDurationMs
        if (showRipple) showTapRipple(x, y)
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, resolvedMs)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun refreshLiveNodeIfValid(ref: AccessibilityNodeInfo?, physW: Int, physH: Int): AccessibilityNodeInfo? {
        if (ref == null) return null
        val ok = try { ref.refresh() } catch (_: Exception) { false }
        if (!ok) return null
        return try {
            val r = Rect()
            ref.getBoundsInScreen(r)
            if (r.width() > 4 && r.height() > 4 &&
                r.right > 0 && r.left < physW &&
                r.bottom > 0 && r.top < physH
            ) {
                ref
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun relocateNodeForSom(somNode: SomNode, physW: Int, physH: Int): AccessibilityNodeInfo? {
        val root = getActiveAppRootNode() ?: return null
        val rootPkg = try { root.packageName?.toString().orEmpty() } catch (_: Exception) { "" }
        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0
        val r = Rect()

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            try {
                val nPkg = node.packageName?.toString().orEmpty()
                if (nPkg == packageName && rootPkg != packageName) return
                node.getBoundsInScreen(r)
                if (r.width() > 4 && r.height() > 4 &&
                    r.right > 0 && r.left < physW &&
                    r.bottom > 0 && r.top < physH
                ) {
                    val resId = node.viewIdResourceName?.substringAfterLast("/")?.take(32).orEmpty()
                    val txt = node.text?.toString()?.trim().orEmpty()
                    val desc = node.contentDescription?.toString()?.trim().orEmpty()
                    val label = txt.ifEmpty { desc }
                    var score = 0
                    val boundsMatch = abs(r.left - somNode.left) <= 12 &&
                        abs(r.top - somNode.top) <= 12 &&
                        abs(r.right - somNode.right) <= 12 &&
                        abs(r.bottom - somNode.bottom) <= 12
                    if (boundsMatch) score += 50
                    if (somNode.resId.isNotEmpty() && resId == somNode.resId) score += 40
                    if (somNode.label.isNotEmpty() && label.equals(somNode.label, ignoreCase = true)) score += 35
                    val dist = hypot(
                        (r.centerX() - somNode.centerX).toDouble(),
                        (r.centerY() - somNode.centerY).toDouble()
                    )
                    if (dist < 60.0) score += 20 else if (dist < 120.0) score += 8
                    if (node.isClickable == somNode.clickable && node.isEditable == somNode.editable) {
                        score += 10
                    }
                    if (score >= 40 && score > bestScore) {
                        bestScore = score
                        bestNode = node
                    }
                }
                val count = node.childCount
                for (i in 0 until count) {
                    walk(node.getChild(i))
                }
            } catch (_: Exception) {}
        }

        walk(root)
        return bestNode
    }

    private fun resolveLiveNodeCenter(
        cachedRef: AccessibilityNodeInfo?,
        somNode: SomNode,
        physW: Int,
        physH: Int
    ): Pair<Int, Int> {
        val liveNode = refreshLiveNodeIfValid(cachedRef, physW, physH)
            ?: relocateNodeForSom(somNode, physW, physH)
        if (liveNode != null) {
            try {
                val rect = Rect()
                liveNode.getBoundsInScreen(rect)
                if (rect.width() > 4 && rect.height() > 4 &&
                    rect.right > 0 && rect.left < physW &&
                    rect.bottom > 0 && rect.top < physH
                ) {
                    return Pair(
                        rect.centerX().coerceIn(1, (physW - 1).coerceAtLeast(1)),
                        rect.centerY().coerceIn(1, (physH - 1).coerceAtLeast(1))
                    )
                }
            } catch (_: Exception) {}
        }
        return Pair(
            somNode.centerX.coerceIn(1, (physW - 1).coerceAtLeast(1)),
            somNode.centerY.coerceIn(1, (physH - 1).coerceAtLeast(1))
        )
    }

    private fun performPrecisionTapId(
        somNode: SomNode,
        cachedRef: AccessibilityNodeInfo?,
        physW: Int,
        physH: Int
    ): Boolean {
        val liveNode = refreshLiveNodeIfValid(cachedRef, physW, physH)
            ?: relocateNodeForSom(somNode, physW, physH)
        val screenArea = physW.toLong().coerceAtLeast(1L) * physH.toLong().coerceAtLeast(1L)
        val maxContainerArea = (screenArea * 0.85).toLong()

        var targetClickable: AccessibilityNodeInfo? = null
        if (liveNode != null) {
            val selfIsClickable = try { liveNode.isClickable } catch (_: Exception) { false }
            if (selfIsClickable) {
                targetClickable = liveNode
            } else {
                var cur: AccessibilityNodeInfo? = try { liveNode.parent } catch (_: Exception) { null }
                var hops = 0
                while (cur != null && hops < 6) {
                    val curClickable = try { cur.isClickable } catch (_: Exception) { false }
                    if (curClickable) {
                        val pr = Rect()
                        val pArea = try {
                            cur.getBoundsInScreen(pr)
                            pr.width().toLong().coerceAtLeast(0L) * pr.height().toLong().coerceAtLeast(0L)
                        } catch (_: Exception) {
                            Long.MAX_VALUE
                        }
                        if (pArea in 1L..maxContainerArea) {
                            targetClickable = cur
                        }
                        break
                    }
                    cur = try { cur.parent } catch (_: Exception) { null }
                    hops++
                }
            }
        }

        val liveRect = Rect()
        var hasLiveBounds = false
        val boundsSource = liveNode ?: targetClickable
        if (boundsSource != null) {
            try {
                boundsSource.getBoundsInScreen(liveRect)
                if (liveRect.width() > 4 && liveRect.height() > 4 &&
                    liveRect.right > 0 && liveRect.left < physW &&
                    liveRect.bottom > 0 && liveRect.top < physH
                ) {
                    hasLiveBounds = true
                }
            } catch (_: Exception) {}
        }

        val tapX = (if (hasLiveBounds) liveRect.centerX() else somNode.centerX)
            .coerceIn(1, (physW - 1).coerceAtLeast(1))
        val tapY = (if (hasLiveBounds) liveRect.centerY() else somNode.centerY)
            .coerceIn(1, (physH - 1).coerceAtLeast(1))

        showTapRipple(tapX, tapY)
        val clickedByNode = if (targetClickable != null) {
            try {
                targetClickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        if (clickedByNode) return true

        performTap(tapX, tapY, showRipple = false)
        return false
    }

    private fun performDoubleTap(x: Int, y: Int) {
        showTapRipple(x, y)
        val p1 = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val s1 = GestureDescription.StrokeDescription(p1, 0L, 45L)
        val p2 = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val s2 = GestureDescription.StrokeDescription(p2, 110L, 45L)
        dispatchGesture(
            GestureDescription.Builder().addStroke(s1).addStroke(s2).build(),
            null,
            null
        )
    }

    private fun performCustomSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = -1L) {
        val resolvedMs = if (durationMs > 0L) durationMs else GeminiAgentClient.getActionSpeed(this).swipeDurationMs
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, resolvedMs)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performSwipe(dir: String) {
        val (physW, physH) = getPhysicalScreenSize()
        val w = physW.toFloat()
        val h = physH.toFloat()
        val (x1, y1, x2, y2) = when (dir.lowercase(Locale.ROOT)) {
            "up" -> listOf(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.25f)
            "down" -> listOf(w * 0.5f, h * 0.25f, w * 0.5f, h * 0.78f)
            "left" -> listOf(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
            else -> listOf(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
        }
        performCustomSwipe(x1.toInt(), y1.toInt(), x2.toInt(), y2.toInt())
    }

    private data class TextWriteOutcome(
        val success: Boolean,
        val usedPasteFallback: Boolean,
        val detail: String
    )

    private fun hasWebViewAncestor(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = try { node.parent } catch (_: Exception) { null }
        var depth = 0
        while (cur != null && depth < 12) {
            val cls = cur.className?.toString().orEmpty()
            if (cls.contains("WebView", ignoreCase = true)) return true
            cur = try { cur.parent } catch (_: Exception) { null }
            depth++
        }
        return false
    }

    private fun collectApplicationRoots(): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        getActiveAppRootNode()
            ?.takeIf { it.packageName?.toString() != packageName }
            ?.let { roots.add(it) }
        try {
            windows?.forEach { w ->
                if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    val r = w.root
                    if (r != null && r.packageName?.toString() != packageName && roots.none { it == r }) {
                        roots.add(r)
                    }
                }
            }
        } catch (_: Exception) {}
        return roots
    }

    private fun findActiveEditableNode(targetX: Int? = null, targetY: Int? = null): AccessibilityNodeInfo? {
        val roots = collectApplicationRoots()
        if (roots.isEmpty()) return null

        // (a) Currently focused input node
        for (root in roots) {
            val focused = try { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (_: Exception) { null }
            if (focused != null &&
                focused.packageName?.toString() != packageName &&
                focused.isEnabled &&
                focused.isEditable
            ) {
                return focused
            }
        }

        // (b) Visible editable / EditText / AutoCompleteTextView with priority viewIds, and (c) coordinate fallback
        val nodeList = ArrayList<AccessibilityNodeInfo>()
        val infoList = ArrayList<EditableCandidateInfo>()
        val seenKeys = HashSet<String>()

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.packageName?.toString() == packageName) return
            val cls = node.className?.toString().orEmpty()
            val isCandidate = TextInputHelper.isEditableOrTextInput(node.isEditable, cls)
            if (isCandidate && node.isEnabled) {
                val r = Rect()
                node.getBoundsInScreen(r)
                val vid = node.viewIdResourceName.orEmpty()
                val dedupKey = "$vid|${r.left},${r.top},${r.right},${r.bottom}|$cls"
                if (r.width() > 4 && r.height() > 4 && seenKeys.add(dedupKey)) {
                    val idx = nodeList.size
                    nodeList.add(node)
                    infoList.add(
                        EditableCandidateInfo(
                            index = idx,
                            viewId = vid,
                            className = cls,
                            isEditable = node.isEditable,
                            isFocused = node.isFocused,
                            isVisibleToUser = node.isVisibleToUser,
                            isEnabled = node.isEnabled,
                            left = r.left,
                            top = r.top,
                            right = r.right,
                            bottom = r.bottom
                        )
                    )
                }
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i))
            }
        }

        for (root in roots) {
            walk(root)
        }

        val bestIdx = TextInputHelper.selectBestEditableIndex(infoList, targetX, targetY)
        if (bestIdx >= 0 && bestIdx < nodeList.size) {
            return nodeList[bestIdx]
        }

        // Final (c) coordinate fallback directly on active root
        if (targetX != null && targetY != null) {
            return findNodeAtCoords(roots.first(), targetX, targetY, preferEditable = true)
        }
        return null
    }

    private fun waitForEditableNode(
        targetX: Int?,
        targetY: Int?,
        timeoutMs: Long = 550L,
        pollMs: Long = 100L,
        initialDelayMs: Long = 100L
    ): AccessibilityNodeInfo? {
        if (initialDelayMs > 0L) {
            sleepInterruptible(initialDelayMs)
        }
        val startMs = SystemClock.elapsedRealtime()
        val deadline = startMs + timeoutMs
        while (!stopFlag.get()) {
            val candidate = findActiveEditableNode(targetX, targetY)
            val elapsed = SystemClock.elapsedRealtime() - startMs
            if (candidate != null) {
                val vid = candidate.viewIdResourceName.orEmpty()
                if (candidate.isFocused || TextInputHelper.isPriorityInputViewId(vid) || elapsed >= 250L) {
                    return candidate
                }
            }
            if (SystemClock.elapsedRealtime() >= deadline) break
            sleepInterruptible(pollMs)
        }
        return findActiveEditableNode(targetX, targetY)
    }

    private fun readNonHintTextLength(node: AccessibilityNodeInfo): Int {
        val isHint = node.isShowingHintText
        return if (isHint) 0 else (node.text?.length ?: 0)
    }

    private fun restoreClipboardLater(
        cm: ClipboardManager,
        prevClip: ClipData?,
        tempLabel: String?,
        delayMs: Long
    ) {
        mainHandler.postDelayed({
            try {
                if (tempLabel == null || cm.primaryClipDescription?.label?.toString() == tempLabel) {
                    if (prevClip != null) {
                        cm.setPrimaryClip(prevClip)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        cm.clearPrimaryClip()
                    }
                }
            } catch (_: Exception) {}
        }, delayMs)
    }

    private fun performClearNodeText(target: AccessibilityNodeInfo): Boolean {
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        try { target.refresh() } catch (_: Exception) {}
        val curLen = readNonHintTextLength(target)
        if (curLen <= 0) return true

        val selArgs = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, curLen)
        }
        target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)

        val emptyArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, emptyArgs)
        sleepInterruptible(80L)
        try { target.refresh() } catch (_: Exception) {}
        val remainingLen = readNonHintTextLength(target)
        if (remainingLen == 0) return true

        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val prevClip = try { cm?.primaryClip } catch (_: Exception) { null }
            val reSel = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, remainingLen)
            }
            target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, reSel)
            target.performAction(AccessibilityNodeInfo.ACTION_CUT)
            if (cm != null) {
                restoreClipboardLater(cm, prevClip, tempLabel = null, delayMs = 300L)
            }
        } catch (_: Exception) {}
        sleepInterruptible(60L)
        try { target.refresh() } catch (_: Exception) {}
        return readNonHintTextLength(target) == 0
    }

    private fun pasteTextWithClipboardRestore(
        target: AccessibilityNodeInfo,
        text: String,
        selectExistingFirst: Boolean
    ): Boolean {
        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        val prevClip: ClipData? = try { cm.primaryClip } catch (_: Exception) { null }
        val tempLabel = "ozay_paste_tmp"
        return try {
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (selectExistingFirst) {
                try { target.refresh() } catch (_: Exception) {}
                val len = readNonHintTextLength(target)
                if (len > 0) {
                    val selArgs = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                    }
                    target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                }
            }
            cm.setPrimaryClip(ClipData.newPlainText(tempLabel, text))
            sleepInterruptible(40L)
            val pasted = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            restoreClipboardLater(cm, prevClip, tempLabel, 400L)
            pasted
        } catch (_: Exception) {
            restoreClipboardLater(cm, prevClip, tempLabel, 400L)
            false
        }
    }

    private fun performSafeTextInput(
        target: AccessibilityNodeInfo,
        text: String,
        clearFirst: Boolean = false,
        submit: Boolean = false
    ): TextWriteOutcome {
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!target.isFocused) {
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            sleepInterruptible(60L)
            try { target.refresh() } catch (_: Exception) {}
        }

        if (clearFirst) {
            performClearNodeText(target)
        }

        val setTextStartMs = SystemClock.elapsedRealtime()
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val setTextReturnedOk = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        sleepInterruptible(150L)
        val refreshed = try { target.refresh() } catch (_: Exception) { false }
        val verifyNode = if (refreshed) target else (findActiveEditableNode() ?: target)

        val actualText = verifyNode.text?.toString()
        val isShowingHint = verifyNode.isShowingHintText
        val hintText = verifyNode.hintText?.toString()
        val textOk = TextInputHelper.didTextWriteSucceed(text, actualText, isShowingHint, hintText)

        val vid = verifyNode.viewIdResourceName.orEmpty()
        val pkg = verifyNode.packageName?.toString().orEmpty()
        val cls = verifyNode.className?.toString().orEmpty()
        val isWebFormInput = !TextInputHelper.isNativeBrowserBarId(vid) &&
            TextInputHelper.isWebOrBrowserContext(pkg, cls, hasWebViewAncestor(verifyNode))
        val webChanged = lastContentChangeMs >= setTextStartMs
        val needsPaste = !setTextReturnedOk || !textOk || (isWebFormInput && !webChanged)

        var finalOk = setTextReturnedOk && textOk
        if (needsPaste) {
            val pasted = pasteTextWithClipboardRestore(
                target = verifyNode,
                text = text,
                selectExistingFirst = textOk || clearFirst
            )
            sleepInterruptible(120L)
            try { verifyNode.refresh() } catch (_: Exception) {}
            val afterText = verifyNode.text?.toString()
            val afterHintShowing = verifyNode.isShowingHintText
            val afterHint = verifyNode.hintText?.toString()
            finalOk = pasted || TextInputHelper.didTextWriteSucceed(text, afterText, afterHintShowing, afterHint)
        }

        if (submit) {
            sleepInterruptible(200L)
            pressEnterOnFocused(verifyNode)
        }

        val detail = when {
            finalOk && needsPaste -> "ok (paste)"
            finalOk -> "ok (set_text)"
            else -> "doğrulanamadı"
        }
        return TextWriteOutcome(success = finalOk, usedPasteFallback = needsPaste, detail = detail)
    }

    private fun executeTapAndType(
        px: Int,
        py: Int,
        text: String,
        clearFirst: Boolean,
        submit: Boolean
    ): TextWriteOutcome {
        performTap(px, py)
        var target = waitForEditableNode(
            targetX = px,
            targetY = py,
            timeoutMs = 550L,
            pollMs = 100L,
            initialDelayMs = 120L
        )
        if (target == null && !stopFlag.get()) {
            performTap(px, py)
            target = waitForEditableNode(
                targetX = px,
                targetY = py,
                timeoutMs = 300L,
                pollMs = 100L,
                initialDelayMs = 100L
            )
        }
        if (target == null) {
            return TextWriteOutcome(success = false, usedPasteFallback = false, detail = "yazılabilir alan bulunamadı")
        }
        return performSafeTextInput(target, text, clearFirst = clearFirst, submit = submit)
    }

    private fun executeTypeText(
        text: String,
        clearFirst: Boolean,
        submit: Boolean
    ): TextWriteOutcome {
        val target = waitForEditableNode(
            targetX = null,
            targetY = null,
            timeoutMs = 350L,
            pollMs = 100L,
            initialDelayMs = 0L
        ) ?: return TextWriteOutcome(success = false, usedPasteFallback = false, detail = "odaklı metin kutusu bulunamadı")
        return performSafeTextInput(target, text, clearFirst = clearFirst, submit = submit)
    }

    private fun performTypeOnNode(target: AccessibilityNodeInfo, text: String, submit: Boolean): Boolean {
        return performSafeTextInput(target, text, clearFirst = false, submit = submit).success
    }

    private fun performType(text: String, submit: Boolean = false) {
        executeTypeText(text, clearFirst = false, submit = submit)
    }

    private fun clearTargetOrFocusedText(targetSom: SomNode?): Boolean {
        val targetNode = if (targetSom != null) {
            findActiveEditableNode(targetSom.centerX, targetSom.centerY)
        } else {
            findActiveEditableNode()
        } ?: return false
        return performClearNodeText(targetNode)
    }

    private fun pressEnterOnFocused(preferredTarget: AccessibilityNodeInfo? = null) {
        val target = preferredTarget ?: findActiveEditableNode()
        var sent = false
        if (target != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sent = target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        if (!sent) {
            // Try IME keyboard action buttons first (Ara/Search/Git/Go/Tamam/Enter)
            try {
                val imeRoots = windows
                    ?.filter { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root != null }
                    ?.mapNotNull { it.root }
                    .orEmpty()
                for (imeRoot in imeRoots) {
                    val imeBtn = findNodeRecursive(imeRoot) { node ->
                        if (node.packageName?.toString() == packageName) return@findNodeRecursive false
                        if (!node.isClickable && node.contentDescription == null && node.text == null) {
                            return@findNodeRecursive false
                        }
                        val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
                        val d = TurkishText.foldTrWords(node.contentDescription?.toString().orEmpty())
                        val t = TurkishText.foldTrWords(node.text?.toString().orEmpty())
                        val labelHit = d in setOf("ara", "search", "git", "go", "tamam", "done", "ileri", "next", "enter") ||
                            t in setOf("ara", "search", "git", "go", "tamam", "done", "ileri", "next", "enter")
                        val idHit = id.contains("ime_action") || id.endsWith(":id/enter") ||
                            id.contains("key_pos_ime_action") || id.endsWith(":id/search") || id.endsWith(":id/go")
                        labelHit || idHit
                    }
                    if (imeBtn != null && tapNodeOrBounds(imeBtn)) {
                        sent = true
                        break
                    }
                }
            } catch (_: Exception) {}
        }
        if (!sent) {
            val root = getActiveAppRootNode() ?: return
            val actionBtn = findNodeRecursive(root) { node ->
                if (node.packageName?.toString() == packageName) return@findNodeRecursive false
                if (!node.isClickable && node.contentDescription == null) return@findNodeRecursive false
                val rawLabel = node.text?.toString()?.trim().orEmpty().ifEmpty {
                    node.contentDescription?.toString()?.trim().orEmpty()
                }
                val resId = node.viewIdResourceName.orEmpty()
                val pkg = node.packageName?.toString().orEmpty()
                // Never bypass confirmation for messaging send/call/delete/purchase buttons
                if (SensitiveActionGuard.getSensitiveReason(rawLabel, resId, pkg, false) != null) {
                    return@findNodeRecursive false
                }
                val lowerId = resId.lowercase(Locale.ROOT)
                val d = TurkishText.foldTrWords(node.contentDescription?.toString().orEmpty())
                val t = TurkishText.foldTrWords(node.text?.toString().orEmpty())
                lowerId.endsWith(":id/search_go_btn") ||
                    lowerId.endsWith(":id/search_submit") ||
                    lowerId.endsWith(":id/search_button") ||
                    d in setOf("ara", "search", "git", "go") ||
                    t in setOf("ara", "search", "git", "go")
            }
            if (actionBtn != null) {
                tapNodeOrBounds(actionBtn)
            }
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.packageName?.toString() == packageName) return null
        if (TextInputHelper.isEditableOrTextInput(node.isEditable, node.className?.toString().orEmpty())) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun findSomNodeAt(nodes: List<SomNode>, px: Int, py: Int): SomNode? {
        return nodes
            .filter { px in it.left..it.right && py in it.top..it.bottom }
            .minByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top).toLong() }
    }

    private fun findNodeAtCoords(
        root: AccessibilityNodeInfo,
        px: Int,
        py: Int,
        preferEditable: Boolean = false
    ): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = Long.MAX_VALUE
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.packageName?.toString() == packageName) return
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.contains(px, py) && r.width() > 4 && r.height() > 4) {
                val area = r.width().toLong() * r.height().toLong()
                val matchesPref = !preferEditable ||
                    TextInputHelper.isEditableOrTextInput(node.isEditable, node.className?.toString().orEmpty())
                if (matchesPref && area <= bestArea) {
                    best = node
                    bestArea = area
                }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(root)
        return best
    }

    private fun confirmIfSensitiveTap(
        somNode: SomNode?,
        px: Int,
        py: Int,
        pkg: String,
        act: AgentAction,
        extraContext: String = ""
    ): Boolean {
        val label = somNode?.label.orEmpty().ifBlank { act.stepLabel }
        val resId = somNode?.resId.orEmpty()
        val reason = SensitiveActionGuard.getSensitiveReason(label, resId, pkg, act.confirmRequired)
            ?: return true
        val desc = when {
            extraContext.isNotBlank() && (reason == "Mesaj gönderme onayı" || act.confirmRequired) ->
                "$extraContext gönderilsin mi?"
            act.confirmText.isNotBlank() -> act.confirmText
            label.isNotBlank() -> "'$label' işlemine devam edilsin mi?"
            else -> "Bu hassas işleme devam edilsin mi?"
        }
        return requestUserConfirmation("$reason: $desc", if (reason == "Mesaj gönderme onayı") "Gönder" else "Onayla")
    }

    private fun executeSetVolume(streamName: String, mode: String, level: Int): String {
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return "Ses yöneticisi kullanılamıyor."
        val streamType = when (streamName) {
            "ring", "zil" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification", "bildirim" -> AudioManager.STREAM_NOTIFICATION
            else -> AudioManager.STREAM_MUSIC
        }
        val label = when (streamType) {
            AudioManager.STREAM_RING -> "Zil"
            AudioManager.STREAM_ALARM -> "Alarm"
            AudioManager.STREAM_NOTIFICATION -> "Bildirim"
            else -> "Medya"
        }
        return try {
            val maxVol = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
            val minVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                am.getStreamMinVolume(streamType)
            } else {
                0
            }
            val curVol = am.getStreamVolume(streamType)
            val step = (maxVol / 5).coerceAtLeast(1)
            val targetVol = when {
                mode == "mute" || mode == "sessiz" -> minVol
                mode == "unmute" || mode == "ac" -> (maxVol / 2).coerceAtLeast(minVol + 1)
                mode == "up" || mode == "artir" -> (curVol + step).coerceAtMost(maxVol)
                mode == "down" || mode == "azalt" -> (curVol - step).coerceAtLeast(minVol)
                level in 0..100 -> (minVol + ((maxVol - minVol) * level) / 100).coerceIn(minVol, maxVol)
                else -> curVol
            }
            am.setStreamVolume(streamType, targetVol, AudioManager.FLAG_SHOW_UI)
            val pct = (((targetVol - minVol).toFloat() / (maxVol - minVol).coerceAtLeast(1)) * 100f).roundToInt()
            "$label sesi %$pct olarak ayarlandı."
        } catch (_: SecurityException) {
            "Rahatsız Etme izni nedeniyle $label sesi değiştirilemedi."
        } catch (e: Exception) {
            "Ses ayarlanamadı: ${e.message?.take(40)}"
        }
    }

    private fun executeToggleFlashlight(state: String): String {
        val cm = cameraManager ?: (getSystemService(CAMERA_SERVICE) as? CameraManager)?.also {
            cameraManager = it
        } ?: return "Kamera servisi bulunamadı."
        val camId = rearFlashCameraId ?: return "Bu cihazda el feneri bulunamadı."
        val targetOn = when (state.lowercase(Locale.ROOT).trim()) {
            "on", "ac", "open", "true" -> true
            "off", "kapat", "close", "false" -> false
            else -> !isTorchOn
        }
        return try {
            cm.setTorchMode(camId, targetOn)
            isTorchOn = targetOn
            if (targetOn) "El feneri açıldı." else "El feneri kapatıldı."
        } catch (_: Exception) {
            "El feneri kontrol edilemedi (kamera kullanımda olabilir)."
        }
    }

    private fun executeMediaControl(command: String): String {
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return "Ses yöneticisi yok."
        val keyCode = when (command.lowercase(Locale.ROOT).trim()) {
            "next", "sonraki" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "onceki" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "play", "oynat" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause", "duraklat" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "stop", "durdur" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return try {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> "Sonraki parçaya geçildi."
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Önceki parçaya geçildi."
                KeyEvent.KEYCODE_MEDIA_PLAY -> "Medya oynatılıyor."
                KeyEvent.KEYCODE_MEDIA_PAUSE -> "Medya duraklatıldı."
                KeyEvent.KEYCODE_MEDIA_STOP -> "Medya durduruldu."
                else -> "Oynat / duraklat gönderildi."
            }
        } catch (_: Exception) {
            "Medya komutu gönderilemedi."
        }
    }

    private fun executeOpenSettings(setting: String): Boolean {
        val key = TurkishText.foldTrWords(setting)
        val action = when {
            key == "internet panel" || key == "internet_panel" ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS
            key == "volume panel" || key == "volume_panel" || key == "ses paneli" ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS
            key.contains("wifi") || key.contains("wi fi") -> Settings.ACTION_WIFI_SETTINGS
            key.contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS
            key.contains("display") || key.contains("ekran") -> Settings.ACTION_DISPLAY_SETTINGS
            key.contains("sound") || key.contains("ses") -> Settings.ACTION_SOUND_SETTINGS
            key.contains("battery") || key.contains("pil") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            key.contains("app") || key.contains("uygulama") -> Settings.ACTION_APPLICATION_SETTINGS
            key.contains("location") || key.contains("konum") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            key.contains("airplane") || key.contains("ucak") -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            key.contains("nfc") -> Settings.ACTION_NFC_SETTINGS
            key.contains("dnd") || key.contains("rahatsiz") -> Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            key.contains("accessibility") || key.contains("erisilebilirlik") -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return try {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun executeSetAlarm(hour: Int, minute: Int, label: String): String {
        if (hour !in 0..23 || minute !in 0..59) {
            return "Geçerli bir alarm saati (0-23 saat, 0-59 dakika) belirtilmedi."
        }
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            String.format(Locale.ROOT, "%02d:%02d alarmı açıldı.", hour, minute)
        } catch (_: Exception) {
            "Alarm uygulaması açılamadı."
        }
    }

    private fun executeSetTimer(seconds: Int, label: String): String {
        if (seconds <= 0) {
            return "Geçerli bir sayaç süresi belirtilmedi."
        }
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            "$seconds saniyelik sayaç başlatıldı."
        } catch (_: Exception) {
            "Sayaç açılamadı."
        }
    }

    private fun executeSmsSend(contactQuery: String, message: String, autoSend: Boolean): String {
        val (cancelledDuringPick, candidate) = resolveContactCandidate(contactQuery)
        if (cancelledDuringPick) return "CANCELLED"
        if (candidate == null) return "NOT_FOUND"

        val last4 = ContactMatcher.formatLast4(candidate.rawPhone)
        val prompt = if (message.isNotBlank()) {
            "${candidate.displayName} ($last4) → SMS: '$message' gönderilsin mi?"
        } else {
            "${candidate.displayName} ($last4) SMS ekranı açılsın mı?"
        }
        if (!requestUserConfirmation(prompt, if (message.isNotBlank()) "Gönder" else "Aç")) {
            return "CANCELLED"
        }

        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(candidate.rawPhone)}")).apply {
            if (message.isNotBlank()) putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            startActivity(intent)
            if (message.isNotBlank() && autoSend) {
                waitForPackages(
                    setOf(
                        "com.google.android.apps.messaging",
                        "com.samsung.android.messaging",
                        "com.android.mms"
                    ),
                    1800L
                )
                val deadline = SystemClock.elapsedRealtime() + 2200L
                while (SystemClock.elapsedRealtime() < deadline && !stopFlag.get()) {
                    if (tapSmsSendButton()) {
                        return "${candidate.displayName} kişisine SMS gönderildi!"
                    }
                    sleepInterruptible(300L)
                }
                "${candidate.displayName} SMS ekranı açıldı; gönder butonuna basabilirsin."
            } else {
                "${candidate.displayName} SMS ekranı açıldı."
            }
        } catch (_: Exception) {
            "SMS uygulaması açılamadı."
        }
    }

    private fun tapSmsSendButton(): Boolean {
        val root = getActiveAppRootNode() ?: return false
        val btn = findNodeRecursive(root) { node ->
            if (node.packageName?.toString() == packageName) return@findNodeRecursive false
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val desc = TurkishText.foldTrWords(node.contentDescription?.toString().orEmpty())
            val txt = TurkishText.foldTrWords(node.text?.toString().orEmpty())
            id.endsWith(":id/send_message_button_icon") ||
                id.endsWith(":id/send_button") ||
                id.endsWith(":id/send") ||
                desc == "gonder" || desc == "send" || desc == "sms gonder" ||
                txt == "gonder" || txt == "sms gonder"
        } ?: return false
        return tapNodeOrBounds(btn)
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun saveJpegToGallery(jpegBytes: ByteArray): Boolean {
        return try {
            val fileName = "ozay_skydive_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Skydive")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            contentResolver.openOutputStream(uri)?.use { it.write(jpegBytes) } ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                contentResolver.update(uri, doneValues, null, null)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun executeCaptureShot(activePackage: String, saveToGallery: Boolean): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val ok = takeAndSaveScreenshot()
            return if (ok) {
                Pair(true, "Ekran görüntüsü kaydedildi (sistem yakalama)")
            } else {
                Pair(false, "Ekran görüntüsü alınamadı.")
            }
        }

        val wasVisible = overlayView?.visibility == View.VISIBLE || annotationOverlayView?.visibility == View.VISIBLE
        if (wasVisible) {
            setOverlayVisibilitySync(false)
            sleepInterruptible(65L)
        }

        val latch = CountDownLatch(1)
        val timedOut = AtomicBoolean(false)
        val bitmapRef = AtomicReference<Bitmap?>(null)
        var isSecure = false
        var failCode = 0
        var completed = false

        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var hw: Bitmap? = null
                        try {
                            val buffer = screenshot.hardwareBuffer
                            if (timedOut.get()) {
                                buffer.close()
                                return
                            }
                            hw = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            buffer.close()
                            if (hw != null) {
                                bitmapRef.set(hw.copy(Bitmap.Config.ARGB_8888, false))
                            }
                        } catch (_: Exception) {
                            failCode = -2
                        } finally {
                            try { hw?.recycle() } catch (_: Exception) {}
                            if (wasVisible) setOverlayVisibilitySync(true)
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        failCode = errorCode
                        if (Build.VERSION.SDK_INT >= 34 && errorCode == 6) {
                            isSecure = true
                        }
                        if (wasVisible) setOverlayVisibilitySync(true)
                        latch.countDown()
                    }
                }
            )
            completed = try {
                latch.await(2500L, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                false
            }
            if (!completed) {
                timedOut.set(true)
            }
        } catch (_: Exception) {
            failCode = -3
        } finally {
            if (wasVisible) {
                mainHandler.post {
                    try {
                        overlayView?.visibility = View.VISIBLE
                        if (savedAnnotVisibleForShot) {
                            annotationOverlayView?.visibility = View.VISIBLE
                            savedAnnotVisibleForShot = false
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        val captured = bitmapRef.getAndSet(null)
        if (isSecure) {
            try { captured?.recycle() } catch (_: Exception) {}
            return Pair(false, "Güvenli ekran (FLAG_SECURE) nedeniyle ekran görüntüsü alınamadı.")
        }
        if (!completed || failCode != 0 || captured == null) {
            try { captured?.recycle() } catch (_: Exception) {}
            val fallbackOk = try { takeAndSaveScreenshot() } catch (_: Exception) { false }
            return if (fallbackOk) {
                Pair(true, "Ekran görüntüsü kaydedildi (sistem yakalama)")
            } else {
                Pair(false, "Ekran görüntüsü alınamadı (kod: ${if (!completed) -4 else failCode}).")
            }
        }

        return try {
            val sampleRgb = IntArray(256)
            val sxMin = (captured.width * 0.08f).toInt()
            val sxSpan = (captured.width * 0.84f).toInt().coerceAtLeast(1)
            val syMin = (captured.height * 0.08f).toInt()
            val sySpan = (captured.height * 0.84f).toInt().coerceAtLeast(1)
            var idx = 0
            for (gy in 0 until 16) {
                val py = (syMin + (gy * sySpan) / 15).coerceIn(0, captured.height - 1)
                for (gx in 0 until 16) {
                    val px = (sxMin + (gx * sxSpan) / 15).coerceIn(0, captured.width - 1)
                    sampleRgb[idx++] = captured.getPixel(px, py)
                }
            }
            if (ScreenFrameAnalyzer.isLikelySecureBlackFrame(sampleRgb)) {
                return Pair(false, "Güvenli ekran (FLAG_SECURE) nedeniyle ekran görüntüsü alınamadı.")
            }

            val bos = ByteArrayOutputStream()
            captured.compress(Bitmap.CompressFormat.JPEG, 90, bos)
            val jpegBytes = bos.toByteArray()

            val shotsDir = File(cacheDir, "skydive_shots").apply { mkdirs() }
            val outFile = File(shotsDir, "last_shot.jpg")
            FileOutputStream(outFile).use { it.write(jpegBytes) }
            AgentState.recordScreenshot(outFile.absolutePath, activePackage)

            val gallerySaved = if (saveToGallery) saveJpegToGallery(jpegBytes) else false
            val suffix = when {
                saveToGallery && gallerySaved -> " ve galeriye kaydedildi"
                saveToGallery -> " (galeri kaydı atlandı)"
                else -> ""
            }
            Pair(true, "Ekran görüntüsü hafızaya kaydedildi (last_shot.jpg)$suffix")
        } catch (_: Exception) {
            val fallbackOk = try { takeAndSaveScreenshot() } catch (_: Exception) { false }
            if (fallbackOk) {
                Pair(true, "Ekran görüntüsü kaydedildi (sistem yakalama)")
            } else {
                Pair(false, "Ekran görüntüsü hafızaya kaydedilemedi.")
            }
        } finally {
            try { captured.recycle() } catch (_: Exception) {}
        }
    }

    private data class ShareShotOutcome(
        val status: String,
        val cancelled: Boolean = false,
        val pendingConfirmContext: String = ""
    )

    private fun resolvePackageForShare(targetApp: String): String? {
        if (targetApp.isEmpty() || targetApp == "share" || targetApp == "paylas") return null
        APP_ALIASES[targetApp]?.firstOrNull { isPackageInstalled(it) }?.let { return it }
        if (cachedInstalledApps.isEmpty()) refreshInstalledAppsCache()
        val activePkg = getActiveAppRootNode()?.packageName?.toString().orEmpty()
        val matched = AppEcosystemKnowledge.findBestMatchingApp(
            rawQuery = targetApp,
            installedApps = cachedInstalledApps,
            preferredCurrentPkg = activePkg,
            extraAliases = APP_ALIASES
        )
        return matched?.packageName?.takeIf { isPackageInstalled(it) }
    }

    private fun executeShareLastShot(app: String, contactName: String, caption: String): ShareShotOutcome {
        val shotFile = AgentState.lastScreenshotPath
            ?.let { File(it) }
            ?.takeIf { it.exists() && it.length() > 0L }
            ?: File(cacheDir, "skydive_shots/last_shot.jpg").takeIf { it.exists() && it.length() > 0L }
            ?: return ShareShotOutcome("Hafızada kayıtlı ekran görüntüsü yok. Önce capture_shot çağır.")

        val contentUri = try {
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", shotFile)
        } catch (_: Exception) {
            return ShareShotOutcome("Ekran görüntüsü paylaşım bağlantısı oluşturulamadı.")
        }

        val candidate = if (contactName.isNotBlank()) {
            val (cancelledDuringPick, resolved) = resolveContactCandidate(contactName)
            if (cancelledDuringPick) return ShareShotOutcome("CANCELLED", cancelled = true)
            resolved
        } else {
            null
        }

        val targetApp = TurkishText.foldTrWords(app)
        val confirmTarget = when {
            candidate != null -> "${candidate.displayName} (${ContactMatcher.formatLast4(candidate.rawPhone)})"
            contactName.isNotBlank() -> contactName
            else -> targetApp.ifBlank { "seçilen alıcı" }
        }
        val pendingContext = "$confirmTarget → ekran görüntüsü${if (caption.isNotBlank()) " ('$caption')" else ""}"

        return try {
            when {
                targetApp.contains("whatsapp") || targetApp == "wp" -> {
                    val waPkg = when {
                        targetApp.contains("business") && isPackageInstalled("com.whatsapp.w4b") -> "com.whatsapp.w4b"
                        isPackageInstalled("com.whatsapp") -> "com.whatsapp"
                        isPackageInstalled("com.whatsapp.w4b") -> "com.whatsapp.w4b"
                        else -> null
                    }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, contentUri)
                        if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
                        clipData = ClipData.newRawUri("skydive_shot", contentUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (waPkg != null) setPackage(waPkg)
                        if (candidate != null) {
                            val digits = candidate.normalizedPhone.replace(Regex("[^0-9]"), "")
                            if (digits.isNotEmpty()) putExtra("jid", "$digits@s.whatsapp.net")
                        }
                    }
                    if (waPkg != null) {
                        try { grantUriPermission(waPkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                        startActivity(intent)
                        val msg = if (candidate != null) {
                            "WhatsApp paylaşımı açıldı (kişi: ${candidate.displayName}, jid eklendi). Yeni ekranı kontrol et: kişi seçici açıldıysa '${candidate.displayName}' seç, önizleme açıldıysa yeşil Gönder butonuna confirm_required=true ile bas."
                        } else if (contactName.isNotBlank()) {
                            "WhatsApp paylaşımı açıldı (rehberde numara bulunamadı). 'Şuna gönder' ekranında '$contactName' kişisini/grubunu ara ve seç, ardından yeşil Gönder butonuna confirm_required=true ile bas."
                        } else {
                            "WhatsApp paylaşımı açıldı. Yeni ekranı gözlemleyip alıcıyı seç ve gönder tuşuna basmadan önce confirm_required=true kullan."
                        }
                        ShareShotOutcome(msg, pendingConfirmContext = pendingContext)
                    } else {
                        val chooser = Intent.createChooser(intent, "Ekran görüntüsünü paylaş").apply {
                            clipData = ClipData.newRawUri("skydive_shot", contentUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(chooser)
                        ShareShotOutcome("WhatsApp yüklü bulunamadı, sistem paylaşım menüsü açıldı.", pendingConfirmContext = pendingContext)
                    }
                }
                targetApp == "sms" || targetApp.contains("mesaj") -> {
                    val smsPkg = listOfNotNull(
                        Telephony.Sms.getDefaultSmsPackage(this),
                        "com.google.android.apps.messaging",
                        "com.samsung.android.messaging"
                    ).firstOrNull { isPackageInstalled(it) }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, contentUri)
                        if (caption.isNotBlank()) {
                            putExtra("sms_body", caption)
                            putExtra(Intent.EXTRA_TEXT, caption)
                        }
                        if (candidate != null) putExtra("address", candidate.rawPhone)
                        clipData = ClipData.newRawUri("skydive_shot", contentUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (smsPkg != null) setPackage(smsPkg)
                    }
                    if (smsPkg != null) {
                        try { grantUriPermission(smsPkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                        startActivity(intent)
                    } else {
                        startActivity(Intent.createChooser(intent, "SMS ile paylaş").apply {
                            clipData = ClipData.newRawUri("skydive_shot", contentUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                    ShareShotOutcome(
                        "SMS paylaşımı açıldı. Yeni ekranı gözlemle; gerekiyorsa alıcıyı seç ve gönder butonuna confirm_required=true ile bas.",
                        pendingConfirmContext = pendingContext
                    )
                }
                else -> {
                    val targetPkg = resolvePackageForShare(targetApp)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, contentUri)
                        if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
                        clipData = ClipData.newRawUri("skydive_shot", contentUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (targetPkg != null) setPackage(targetPkg)
                    }
                    if (targetPkg != null) {
                        try { grantUriPermission(targetPkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                        startActivity(intent)
                        ShareShotOutcome("Paylaşım ekranı açıldı ($targetApp). Yeni ekranı kontrol ederek devam et.", pendingConfirmContext = pendingContext)
                    } else {
                        startActivity(Intent.createChooser(intent, "Ekran görüntüsünü paylaş").apply {
                            clipData = ClipData.newRawUri("skydive_shot", contentUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                        ShareShotOutcome("Sistem paylaşım menüsü açıldı. Yeni ekranı kontrol ederek devam et.", pendingConfirmContext = pendingContext)
                    }
                }
            }
        } catch (_: Exception) {
            ShareShotOutcome("Ekran görüntüsü paylaşımı başlatılamadı.")
        }
    }

    private fun takeAndSaveScreenshot(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val wasVisible = overlayView?.visibility == View.VISIBLE || annotationOverlayView?.visibility == View.VISIBLE
        if (wasVisible) {
            setOverlayVisibilitySync(false)
            sleepInterruptible(80L)
        }
        return try {
            val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            sleepInterruptible(260L)
            ok
        } finally {
            if (wasVisible) setOverlayVisibilitySync(true)
        }
    }

    private fun buildShortActionDesc(act: AgentAction): String = when (act.action) {
        "tap_id" -> "Öğe [${act.id}] tıklanıyor..."
        "tap_xy" -> "(${act.x},${act.y}) dokunuluyor..."
        "long_press_id" -> "Öğe [${act.id}] uzun basılıyor..."
        "long_press_xy" -> "(${act.x},${act.y}) uzun basılıyor..."
        "double_tap_xy" -> "(${act.x},${act.y}) çift dokunuluyor..."
        "tap_and_type" -> "Metin yazılıyor..."
        "type_text" -> "Metin giriliyor..."
        "clear_text" -> "Metin temizleniyor..."
        "press_enter" -> "Enter gönderiliyor..."
        "swipe" -> "Ekran kaydırılıyor..."
        "scroll_and_find" -> "'${act.text.ifBlank { act.query }.take(18)}' aranıyor..."
        "open_app" -> "${act.app} açılıyor..."
        "open_url" -> "Bağlantı açılıyor..."
        "search_in_app" -> "${act.app} içinde aranıyor..."
        "open_settings" -> "Ayarlar açılıyor..."
        "quick_settings" -> "Hızlı ayarlar açılıyor..."
        "notifications" -> "Bildirimler açılıyor..."
        "toggle_flashlight" -> "El feneri değiştiriliyor..."
        "set_volume" -> "Ses ayarlanıyor..."
        "media_control" -> "Medya kontrol ediliyor..."
        "set_alarm" -> "Alarm kuruluyor..."
        "set_timer" -> "Sayaç kuruluyor..."
        "capture_shot" -> "Ekran görüntüsü hafızaya kaydediliyor..."
        "share_last_shot" -> "Ekran görüntüsü paylaşılıyor..."
        "annotate_screen" -> "Ekranda işaretleniyor..."
        "clear_annotations" -> "Çizimler temizleniyor..."
        "save_screenshot" -> "Ekran görüntüsü alınıyor..."
        "lock_screen" -> "Ekran kilitleniyor..."
        "whatsapp_send" -> "WhatsApp hazırlanıyor..."
        "sms_send" -> "SMS hazırlanıyor..."
        "call_contact" -> "Arama hazırlanıyor..."
        "ask_user" -> "Bilgi bekleniyor..."
        "back" -> "Geri gidiliyor..."
        "home" -> "Ana ekrana dönülüyor..."
        "recents" -> "Son uygulamalar açılıyor..."
        "wait" -> "Ekran bekleniyor..."
        "done" -> "Tamamlandı."
        else -> act.action
    }

    private fun isImeWindowVisible(): Boolean {
        return try {
            windows?.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } == true
        } catch (_: Exception) {
            false
        }
    }

    private fun hideSoftKeyboardForRecovery(): Boolean {
        if (!isImeWindowVisible()) return false
        return try {
            val ok = performGlobalAction(GLOBAL_ACTION_BACK)
            if (ok) sleepInterruptible(350L)
            ok
        } catch (_: Exception) {
            false
        }
    }

    private fun runGoal(goal: String) {
        if (running.getAndSet(true)) return
        stopFlag.set(false)
        steeringQueue.clear()
        pendingSteeringWake = false
        setRunningUi(true)

        worker.execute {
            val completedSteps = mutableListOf<String>()
            val steeringInstructions = mutableListOf<String>()
            var currentPlan: List<String> = emptyList()
            val loopGuard = LoopGuard()
            val navGuard = AppNavigationGuard()
            val recoveryPlanner = RecoveryPlanner()
            val modelSession = GeminiAgentClient.createModelChainSession(this)
            val handedOffScreenSigs = HashSet<String>()
            val defaultLauncherPkg = getDefaultLauncherPackage()
            var lastActionDesc = ""
            var pendingExtraWarning: String? = null
            var pendingShareConfirmContext = ""
            var prevScreenSig: String? = null
            var lastReportedProgress = ""
            var effectiveMaxSteps = MAX_AGENT_STEPS
            var launcherAutoRecoverCount = 0

            fun drainSteering(stepNum: Int) {
                var added = false
                val newSteeringTexts = mutableListOf<String>()
                while (true) {
                    val next = steeringQueue.poll() ?: break
                    steeringInstructions.add(next)
                    newSteeringTexts.add(next)
                    completedSteps.add("Adım $stepNum: kullanıcı canlı yönlendirme ekledi -> '$next'")
                    added = true
                }
                if (added) {
                    pendingSteeringWake = false
                    loopGuard.resetOnUserSteering()
                    navGuard.resetOnUserSteering()
                    val lockedPkg = navGuard.sessionTargetPackage
                    if (lockedPkg != null) {
                        val lockedAppName = resolveAppDisplayName(lockedPkg)
                        val candidateAppNames = (cachedInstalledApps.map { it.displayName } + APP_ALIASES.keys).distinct()
                        val shouldUnlock = newSteeringTexts.any { s ->
                            navGuard.goalMentionsOtherApp(s, lockedPkg, lockedAppName, candidateAppNames) ||
                                navGuard.isLauncherReturnAllowedByGoal(s)
                        }
                        if (shouldUnlock) {
                            navGuard.clearSessionTargetPackage()
                        }
                    }
                    recoveryPlanner.resetOnUserSteeringOrHandoff()
                    handedOffScreenSigs.clear()
                    prevScreenSig = null
                    lastReportedProgress = ""
                    effectiveMaxSteps = (effectiveMaxSteps + 4).coerceAtMost(28)
                }
            }

            try {
                val cleanGoal = TurkishText.fixSpeechTypos(TurkishText.resolveSelfCorrection(goal))
                if (cleanGoal != goal) {
                    setStatus(if (cleanGoal.length > 140) "⚡ …${cleanGoal.takeLast(130)}" else "⚡ $cleanGoal", "#38BDF8")
                }
                if (tryInstantLocalCommand(cleanGoal)) return@execute

                if (cachedInstalledApps.isEmpty()) refreshInstalledAppsCache()
                val startPkg = getActiveAppRootNode()?.packageName?.toString().orEmpty().trim()
                val candidateAppNames = (cachedInstalledApps.map { it.displayName } + APP_ALIASES.keys).distinct()
                if (startPkg.isNotEmpty() && startPkg != "bilinmiyor" && !AppNavigationGuard.isLauncherPackage(startPkg, defaultLauncherPkg)) {
                    val mentionsOther = navGuard.goalMentionsOtherApp(
                        goal = cleanGoal,
                        currentPkg = startPkg,
                        currentAppName = resolveAppDisplayName(startPkg),
                        candidateAppNames = candidateAppNames
                    )
                    if (!mentionsOther) {
                        navGuard.lockSessionTargetPackage(startPkg, defaultLauncherPkg)
                    }
                }

                var step = 1
                while (step <= effectiveMaxSteps && !stopFlag.get()) {
                    drainSteering(step)
                    var effectiveGoal = steeringInstructions.lastOrNull()?.takeIf { it.isNotBlank() } ?: cleanGoal

                    // 1. OBSERVE: fresh UI tree + fresh 720p SoM screenshot every step
                    val backupSuffix = if (modelSession.isUsingFallback) " · Yedek model: ${modelSession.currentModel}" else ""
                    setStatus("Adım $step/$effectiveMaxSteps · Ekran inceleniyor$backupSuffix...", "#A78BFA")
                    var obs = collectSomObservation()

                    val recoverPkg = navGuard.shouldRecoverSessionAppFromLauncher(obs.activePackage, effectiveGoal, defaultLauncherPkg)
                    if (recoverPkg != null && launcherAutoRecoverCount < 2) {
                        launcherAutoRecoverCount++
                        navGuard.recordLauncherDropFromBack(recoverPkg)
                        tryLaunchPackage(recoverPkg, blockIfForeground = true)
                        completedSteps.add("Adım $step: ekran ana ekrana düştüğü için $recoverPkg geri açıldı ve back kilitlendi")
                        pendingExtraWarning = "UYARI: Ekran ana ekrana (launcher) düştü; $recoverPkg geri açıldı ve bu görev boyunca 'back' kilitlendi. Aşağı kaydır veya arama çubuğunu kullan."
                        sleepInterruptible(850L)
                        step++
                        continue
                    }

                    var shot = captureSomScreenshot(obs.nodes, obs.screenWidth, obs.screenHeight)
                    var screenSig = "${obs.activePackage}|${obs.uiHash}|${shot.visualHash}"
                    val screenChanged = (prevScreenSig == null || prevScreenSig != screenSig)
                    prevScreenSig = screenSig

                    loopGuard.observeScreen(screenSig)
                    navGuard.observeScreen(obs.activePackage, obs.uiHash, defaultLauncherPkg)
                    recoveryPlanner.observeNewScreen(screenSig, screenChanged, lastReportedProgress)

                    // Automatic recovery: hide keyboard if it blocks unchanged screen (without counting as navGuard back)
                    var imeVisible = isImeWindowVisible()
                    if (!screenChanged && recoveryPlanner.shouldAutoHideKeyboard(imeVisible, loopGuard.unchangedCount)) {
                        if (hideSoftKeyboardForRecovery()) {
                            recoveryPlanner.recordAutoKeyboardHidden()
                            completedSteps.add("Adım $step: otomatik kurtarma -> ekranı kapatan klavye gizlendi")
                            obs = collectSomObservation()
                            shot = captureSomScreenshot(obs.nodes, obs.screenWidth, obs.screenHeight)
                            screenSig = "${obs.activePackage}|${obs.uiHash}|${shot.visualHash}"
                            prevScreenSig = screenSig
                            imeVisible = isImeWindowVisible()
                            loopGuard.observeScreen(screenSig)
                            navGuard.observeScreen(obs.activePackage, obs.uiHash, defaultLauncherPkg)
                        }
                    }

                    // Clean human takeover/handoff for CAPTCHA, password/OTP, or unreadable FLAG_SECURE screens
                    val obstacle = ScreenObstacleDetector.detectHumanHandoffObstacle(
                        activePackage = obs.activePackage,
                        nodes = obs.nodes,
                        passiveTexts = obs.passiveTexts,
                        isSecureBlack = shot.isSecureBlack
                    )
                    if (obstacle != null && screenSig !in handedOffScreenSigs) {
                        handedOffScreenSigs.add(screenSig)
                        setStatus("🔒 Kullanıcı devri bekleniyor...", "#FBBF24")
                        val handoffAns = requestUserInput(
                            question = obstacle.userPrompt,
                            allowQuickResume = true,
                            timeoutSeconds = 120L
                        )
                        if (handoffAns == null) {
                            setStatus("✕ İşlem iptal edildi", "#F59E0B")
                            break
                        }
                        completedSteps.add("Adım $step: kullanıcı engeli (${obstacle.code}) tamamladı -> '$handoffAns'")
                        loopGuard.resetOnUserSteering()
                        navGuard.resetOnUserSteering()
                        recoveryPlanner.resetOnUserSteeringOrHandoff()
                        prevScreenSig = null
                        lastReportedProgress = ""
                        sleepInterruptible(400L)
                        continue
                    }

                    val secureWarning = if (shot.isSecureBlack) {
                        "FLAG_SECURE korumalı ekran — görüntü alınamadı, sadece UI düğüm listesini kullan."
                    } else null
                    if (shot.isSecureBlack) {
                        setStatus("Adım $step/$effectiveMaxSteps · 🔒 Güvenli ekran", "#FBBF24")
                        if (obs.nodes.isEmpty() && obs.passiveTexts.isEmpty()) {
                            setStatus("🔒 Güvenli ekran nedeniyle okunamıyor", "#F59E0B")
                            break
                        }
                    }

                    val interruptHint = ScreenObstacleDetector.detectRecoverableInterrupt(
                        activePackage = obs.activePackage,
                        nodes = obs.nodes,
                        passiveTexts = obs.passiveTexts,
                        imeVisible = imeVisible,
                        lastActionName = recoveryPlanner.lastExecutedActionName,
                        unchangedCount = loopGuard.unchangedCount
                    )
                    val recoveryHint = recoveryPlanner.buildPromptRecoveryContext(
                        unchangedCount = loopGuard.unchangedCount,
                        hasInAppSearch = AppNavigationGuard.hasInAppSearchNode(obs.nodes),
                        interruptHint = interruptHint
                    )
                    val loopWarning = loopGuard.buildStuckWarning(lastActionDesc)
                    val physW = if (shot.bitmapWidth > 0) shot.bitmapWidth else obs.screenWidth
                    val physH = if (shot.bitmapHeight > 0) shot.bitmapHeight else obs.screenHeight
                    val screenInfo = "${physW}x${physH} (koordinatlar 0..1000 normalize)"

                    drainSteering(step)

                    // 2. THINK & PLAN: Ask Gemini via automatic free MODEL_CHAIN failover
                    val act = GeminiAgentClient.requestNextAction(
                        ctx = this,
                        goal = cleanGoal,
                        step = step,
                        maxSteps = effectiveMaxSteps,
                        activeAppName = obs.activeAppName,
                        activePackage = obs.activePackage,
                        screenInfo = screenInfo,
                        uiSummary = obs.uiSummaryText,
                        currentPlan = currentPlan,
                        completedSteps = completedSteps,
                        hasSavedScreenshot = AgentState.hasSavedScreenshot(),
                        savedScreenshotPackage = AgentState.lastScreenshotPackage,
                        screenshotBase64 = shot.base64,
                        steeringInstructions = steeringInstructions,
                        activeAnnotationsCount = activeAnnotationsCount,
                        loopWarning = loopWarning,
                        secureScreenWarning = secureWarning,
                        recoveryHint = recoveryHint,
                        extraWarning = pendingExtraWarning,
                        modelSession = modelSession,
                        shouldAbort = { stopFlag.get() },
                        onModelSwitch = { nextModel, code ->
                            val codeTag = if (code != null && code > 0) " (HTTP $code)" else ""
                            setStatus("🔄 Yedek model: $nextModel$codeTag", "#FBBF24")
                        },
                        onRetryStatus = { msg -> setStatus("⏳ $msg", "#FBBF24") },
                        deviceEcosystem = AppEcosystemKnowledge.detectCurrentDeviceEcosystem(),
                        activeAppCategory = obs.activeAppCategory,
                        isScrollableScreen = obs.hasScrollableContainer,
                        isAppHomeScreen = obs.isAppHomeScreen,
                        sessionTargetPackage = navGuard.sessionTargetPackage.orEmpty()
                    )
                    pendingExtraWarning = null
                    lastReportedProgress = act.progress

                    if (act.plan.isNotEmpty()) {
                        currentPlan = act.plan
                    }

                    effectiveGoal = steeringInstructions.lastOrNull()?.takeIf { it.isNotBlank() } ?: cleanGoal

                    // Block consecutive capture_shot / save_screenshot when screen did not change
                    if (loopGuard.shouldBlockConsecutiveCapture(act.action)) {
                        completedSteps.add("Adım $step: ${act.action} engellendi (ekran görüntüsü zaten hafızada: last_shot.jpg)")
                        pendingExtraWarning = "UYARI: Ekran görüntüsü az önce zaten çekilip hafızaya kaydedildi (last_shot.jpg) ve ekran değişmedi. Tekrar capture_shot/save_screenshot çağırma; doğrudan sıradaki share_last_shot veya tıklama adımına geç!"
                        sleepInterruptible(150L)
                        step++
                        continue
                    }

                    // Code-level exit-reenter (çık-gir) & same-screen guard for back, home, and open_app
                    var resolvedOpenAppPkg: String? = null
                    var postActionNavWarning: String? = null
                    if (act.action == "back") {
                        val navDec = navGuard.evaluateBack(
                            goal = effectiveGoal,
                            activePkg = obs.activePackage,
                            activeAppName = obs.activeAppName,
                            hasInAppSearch = AppNavigationGuard.hasInAppSearchNode(obs.nodes),
                            defaultLauncherPkg = defaultLauncherPkg,
                            isAppHomeScreen = obs.isAppHomeScreen
                        )
                        if (!navDec.allowed) {
                            completedSteps.add("Adım $step: back engellendi (${navDec.logNote ?: "çık-gir koruması"})")
                            pendingExtraWarning = navDec.warningForPrompt
                            sleepInterruptible(150L)
                            step++
                            continue
                        }
                    } else if (act.action == "home") {
                        val homeDec = navGuard.evaluateHome(
                            goal = effectiveGoal,
                            activePkg = obs.activePackage,
                            defaultLauncherPkg = defaultLauncherPkg
                        )
                        if (!homeDec.allowed) {
                            completedSteps.add("Adım $step: home engellendi (${homeDec.logNote ?: "uygulama kilidi"})")
                            pendingExtraWarning = homeDec.warningForPrompt
                            sleepInterruptible(120L)
                            step++
                            continue
                        }
                    } else if (act.action == "open_app") {
                        val liveFgPkg = getActiveAppRootNode()?.packageName?.toString().orEmpty().trim()
                        val effectiveFgPkg = liveFgPkg.ifEmpty { obs.activePackage }
                        resolvedOpenAppPkg = resolveTargetPackageForApp(act.app, effectiveFgPkg)
                        if (!resolvedOpenAppPkg.isNullOrBlank() &&
                            (resolvedOpenAppPkg.equals(liveFgPkg, ignoreCase = true) ||
                                resolvedOpenAppPkg.equals(obs.activePackage, ignoreCase = true))
                        ) {
                            val sameAppMsg = "Zaten bu uygulamanın içindesin, mevcut ekranda devam et"
                            completedSteps.add("Adım $step: open_app(${act.app}) engellendi ($sameAppMsg)")
                            pendingExtraWarning = sameAppMsg
                            sleepInterruptible(150L)
                            step++
                            continue
                        }
                        val navDec = navGuard.evaluateOpenApp(
                            goal = effectiveGoal,
                            requestedApp = act.app,
                            resolvedTargetPkg = resolvedOpenAppPkg,
                            activePkg = effectiveFgPkg,
                            activeAppName = obs.activeAppName,
                            defaultLauncherPkg = defaultLauncherPkg
                        )
                        if (!navDec.allowed) {
                            completedSteps.add("Adım $step: open_app(${act.app}) engellendi (${navDec.logNote ?: "çık-gir koruması"})")
                            pendingExtraWarning = navDec.warningForPrompt
                            sleepInterruptible(150L)
                            step++
                            continue
                        }
                        postActionNavWarning = navDec.warningForPrompt
                    }

                    val actionSig = "${act.action}:${act.id}:${act.x / 15}:${act.y / 15}:${act.direction}:${act.text.take(16)}:${act.app}:${act.contact.take(16)}:${act.url.take(20)}"
                    val recDec = recoveryPlanner.evaluateBeforeExecution(
                        screenSig = screenSig,
                        actionName = act.action,
                        actionSig = actionSig,
                        unchangedCount = loopGuard.unchangedCount,
                        hasInAppSearch = AppNavigationGuard.hasInAppSearchNode(obs.nodes)
                    )
                    if (!recDec.allowExecution) {
                        completedSteps.add("Adım $step: ${act.action} engellendi (${recDec.logNote ?: "kurtarma koruması"})")
                        if (recDec.escalateToHandoff) {
                            val ans = requestUserInput(
                                question = "⚠ Ekran değişmediği için durakladım. Engeli geçip 'Devam Et'e basabilir veya yeni talimat yazabilirsin.",
                                allowQuickResume = true,
                                timeoutSeconds = 120L
                            )
                            if (ans == null) {
                                setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                break
                            }
                            completedSteps.add("Adım $step: kullanıcı takılma devrini tamamladı -> '$ans'")
                            loopGuard.resetOnUserSteering()
                            navGuard.resetOnUserSteering()
                            recoveryPlanner.resetOnUserSteeringOrHandoff()
                            prevScreenSig = null
                            lastReportedProgress = ""
                            sleepInterruptible(350L)
                            continue
                        }
                        pendingExtraWarning = recDec.warningForPrompt
                        sleepInterruptible(120L)
                        step++
                        continue
                    }

                    if (loopGuard.shouldBlockRepeatedAction(actionSig)) {
                        completedSteps.add("Adım $step: aynı aksiyon ($actionSig) takılma nedeniyle engellendi")
                        if (loopGuard.unchangedCount >= 4) {
                            setStatus("⚠ Ekran değişmediği için durduruldu", "#F59E0B")
                            break
                        }
                        pendingExtraWarning = "UYARI: Aynı aksiyon üst üste ekranı değiştirmedi ve engellendi. Farklı buton, koordinat, kaydırma veya uygulama içi arama çubuğuna tap_and_type dene."
                        step++
                        continue
                    }
                    loopGuard.recordAction(actionSig)

                    val pillDesc = act.stepLabel.ifBlank { act.speak.ifBlank { buildShortActionDesc(act) } }
                    lastActionDesc = pillDesc
                    if (act.action !in setOf("whatsapp_send", "sms_send", "call_contact", "ask_user")) {
                        setStatus("Adım $step/$effectiveMaxSteps · $pillDesc", "#38BDF8")
                    }

                    val speedProfile = GeminiAgentClient.getActionSpeed(this)
                    if (speedProfile.preActionPauseMs > 0L && act.action !in setOf("done", "ask_user")) {
                        sleepInterruptible(speedProfile.preActionPauseMs)
                        if (stopFlag.get()) break
                    }

                    fun confirmTap(node: SomNode?, px: Int, py: Int): Boolean {
                        val ok = confirmIfSensitiveTap(node, px, py, obs.activePackage, act, pendingShareConfirmContext)
                        if (ok && pendingShareConfirmContext.isNotBlank()) {
                            val reason = SensitiveActionGuard.getSensitiveReason(
                                node?.label.orEmpty(),
                                node?.resId.orEmpty(),
                                obs.activePackage,
                                act.confirmRequired
                            )
                            if (reason == "Mesaj gönderme onayı" || act.confirmRequired) {
                                pendingShareConfirmContext = ""
                            }
                        }
                        return ok
                    }

                    // 3. ACT + VERIFY settle timing (scaled by ActionSpeedProfile)
                    val actionStartMs = SystemClock.elapsedRealtime()
                    val isVerifiableTap = act.action in setOf("tap_id", "tap_xy", "double_tap_xy")
                    val preTapSig = "${obs.activePackage}|${obs.uiHash}"
                    val preTapWindowMs = lastWindowChangeMs
                    val preTapContentMs = lastContentChangeMs
                    var tapActuallyExecuted = false
                    var minSettleMs = 800L
                    var maxWaitMs = 1300L

                    when (act.action) {
                        "tap_id" -> {
                            val node = obs.nodes.firstOrNull { it.id == act.id }
                            if (node != null) {
                                if (!confirmTap(node, node.centerX, node.centerY)) {
                                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                    break
                                }
                                val usedActionClick = performPrecisionTapId(
                                    somNode = node,
                                    cachedRef = obs.somNodeRefs[node.id],
                                    physW = physW,
                                    physH = physH
                                )
                                tapActuallyExecuted = true
                                completedSteps.add(
                                    "Adım $step: tap_id([${act.id}] '${node.label.take(24)}') ok (${if (usedActionClick) "action_click" else "gesture"})"
                                )
                            } else {
                                completedSteps.add("Adım $step: tap_id([${act.id}]) bulunamadı")
                                minSettleMs = 350L
                                maxWaitMs = 600L
                            }
                            loopGuard.recordExecutedAction(act.action)
                        }
                        "tap_xy" -> {
                            val px = NormalizedCoords.toPixelX(act.x, physW)
                            val py = NormalizedCoords.toPixelY(act.y, physH)
                            val hitNode = findSomNodeAt(obs.nodes, px, py)
                            if (!confirmTap(hitNode, px, py)) {
                                setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                break
                            }
                            performTap(px, py)
                            tapActuallyExecuted = true
                            completedSteps.add("Adım $step: tap_xy(${act.x},${act.y}) ok")
                            loopGuard.recordExecutedAction(act.action)
                        }
                        "long_press_id" -> {
                            val node = obs.nodes.firstOrNull { it.id == act.id }
                            if (node != null) {
                                if (!confirmTap(node, node.centerX, node.centerY)) {
                                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                    break
                                }
                                val (lpX, lpY) = resolveLiveNodeCenter(obs.somNodeRefs[node.id], node, physW, physH)
                                performTap(lpX, lpY, 600L)
                                completedSteps.add("Adım $step: long_press_id([${act.id}]) ok")
                            } else {
                                completedSteps.add("Adım $step: long_press_id([${act.id}]) bulunamadı")
                                minSettleMs = 350L
                                maxWaitMs = 600L
                            }
                            loopGuard.recordExecutedAction(act.action)
                        }
                        "long_press_xy" -> {
                            val px = NormalizedCoords.toPixelX(act.x, physW)
                            val py = NormalizedCoords.toPixelY(act.y, physH)
                            val hitNode = findSomNodeAt(obs.nodes, px, py)
                            if (!confirmTap(hitNode, px, py)) {
                                setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                break
                            }
                            performTap(px, py, 600L)
                            completedSteps.add("Adım $step: long_press_xy(${act.x},${act.y}) ok")
                            loopGuard.recordExecutedAction(act.action)
                        }
                        "double_tap_xy" -> {
                            val px = NormalizedCoords.toPixelX(act.x, physW)
                            val py = NormalizedCoords.toPixelY(act.y, physH)
                            val hitNode = findSomNodeAt(obs.nodes, px, py)
                            if (!confirmTap(hitNode, px, py)) {
                                setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                break
                            }
                            performDoubleTap(px, py)
                            tapActuallyExecuted = true
                            completedSteps.add("Adım $step: double_tap_xy(${act.x},${act.y}) ok")
                            loopGuard.recordExecutedAction(act.action)
                        }
                        "tap_and_type" -> {
                            val node = if (act.id > 0) obs.nodes.firstOrNull { it.id == act.id } else null
                            val livePt = node?.let { resolveLiveNodeCenter(obs.somNodeRefs[it.id], it, physW, physH) }
                            val px = livePt?.first ?: NormalizedCoords.toPixelX(act.x, physW)
                            val py = livePt?.second ?: NormalizedCoords.toPixelY(act.y, physH)
                            if (act.confirmRequired && !confirmTap(node, px, py)) {
                                setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                break
                            }
                            val outcome = executeTapAndType(
                                px = px,
                                py = py,
                                text = act.text,
                                clearFirst = act.clearFirst,
                                submit = act.submit
                            )
                            completedSteps.add(
                                "Adım $step: tap_and_type(id=${act.id},'${act.text.take(24)}',clear=${act.clearFirst},submit=${act.submit}) -> ${outcome.detail}"
                            )
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = if (act.submit) 950L else 750L
                            maxWaitMs = if (act.submit) 1500L else 1200L
                        }
                        "type_text" -> {
                            val outcome = executeTypeText(
                                text = act.text,
                                clearFirst = act.clearFirst,
                                submit = act.submit
                            )
                            completedSteps.add(
                                "Adım $step: type_text('${act.text.take(28)}',clear=${act.clearFirst},submit=${act.submit}) -> ${outcome.detail}"
                            )
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = if (act.submit) 950L else 750L
                            maxWaitMs = if (act.submit) 1500L else 1200L
                        }
                        "clear_text" -> {
                            val node = if (act.id > 0) obs.nodes.firstOrNull { it.id == act.id } else null
                            val ok = clearTargetOrFocusedText(node)
                            completedSteps.add("Adım $step: clear_text=${if (ok) "ok" else "hata"}")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 700L
                            maxWaitMs = 1000L
                        }
                        "press_enter" -> {
                            pressEnterOnFocused()
                            completedSteps.add("Adım $step: press_enter")
                            loopGuard.recordExecutedAction(act.action)
                        }
                        "swipe" -> {
                            if (act.x1 in 0..1000 && act.y1 in 0..1000 && act.x2 in 0..1000 && act.y2 in 0..1000) {
                                performCustomSwipe(
                                    NormalizedCoords.toPixelX(act.x1, physW),
                                    NormalizedCoords.toPixelY(act.y1, physH),
                                    NormalizedCoords.toPixelX(act.x2, physW),
                                    NormalizedCoords.toPixelY(act.y2, physH)
                                )
                                completedSteps.add("Adım $step: swipe(${act.x1},${act.y1}->${act.x2},${act.y2})")
                            } else {
                                performSwipe(act.direction)
                                completedSteps.add("Adım $step: swipe(${act.direction})")
                            }
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 750L
                            maxWaitMs = 1200L
                        }
                        "scroll_and_find" -> {
                            val target = act.text.ifBlank { act.query }.ifBlank { act.contact }
                            val res = scrollAndFindAndTap(target, act.direction.ifBlank { "down" }, 6)
                            if (res.found) {
                                val hitLabel = res.matchedLabel ?: target
                                completedSteps.add("Adım $step: scroll_and_find('$target')=bulundu('$hitLabel', ${res.scrollsDone} kaydırma) ve tıklandı")
                            } else if (res.reachedEnd) {
                                completedSteps.add("Adım $step: scroll_and_find('$target')=listenin sonuna ulaşıldı (${res.scrollsDone} kaydırma, bulunamadı)")
                                pendingExtraWarning = "UYARI: '$target' için kaydırma listenin sonuna ulaştı (${res.scrollsDone} kaydırma, ekran değişmedi). Şimdi uygulamadaki arama çubuğuna / büyüteç ikonuna tap_and_type ile '$target' yazıp bul!"
                            } else {
                                completedSteps.add("Adım $step: scroll_and_find('$target')=bulunamadı (${res.scrollsDone} kaydırma)")
                                pendingExtraWarning = "UYARI: '$target' ${res.scrollsDone} kaydırmada bulunamadı. Şimdi uygulamadaki arama çubuğuna / büyüteç ikonuna tap_and_type ile '$target' yazıp bul!"
                            }
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 750L
                            maxWaitMs = 1300L
                        }
                        "wait" -> {
                            sleepInterruptible(act.durationMs.coerceIn(200L, 5000L))
                            completedSteps.add("Adım $step: wait(${act.durationMs}ms)")
                            loopGuard.recordExecutedAction(act.action)
                            navGuard.recordActionExecuted(act.action, obs.activePackage)
                            step++
                            continue
                        }
                        "back" -> {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                            completedSteps.add("Adım $step: back")
                            loopGuard.recordExecutedAction(act.action)
                            navGuard.recordActionExecuted("back", obs.activePackage)
                            minSettleMs = 700L
                            maxWaitMs = 1100L
                        }
                        "home" -> {
                            val homeDec = navGuard.evaluateHome(
                                goal = effectiveGoal,
                                activePkg = obs.activePackage,
                                defaultLauncherPkg = defaultLauncherPkg
                            )
                            if (!homeDec.allowed) {
                                completedSteps.add("Adım $step: home engellendi (${homeDec.logNote ?: "uygulama kilidi"})")
                                pendingExtraWarning = homeDec.warningForPrompt
                                minSettleMs = 120L
                                maxWaitMs = 200L
                            } else {
                                performGlobalAction(GLOBAL_ACTION_HOME)
                                completedSteps.add("Adım $step: home")
                                loopGuard.recordExecutedAction(act.action)
                                minSettleMs = 950L
                                maxWaitMs = 1500L
                            }
                        }
                        "recents" -> {
                            performGlobalAction(GLOBAL_ACTION_RECENTS)
                            completedSteps.add("Adım $step: recents")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 750L
                            maxWaitMs = 1200L
                        }
                        "notifications" -> {
                            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                            completedSteps.add("Adım $step: notifications")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 750L
                            maxWaitMs = 1200L
                        }
                        "quick_settings" -> {
                            performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                            completedSteps.add("Adım $step: quick_settings")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 800L
                            maxWaitMs = 1300L
                        }
                        "lock_screen" -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                                setStatus("✓ Ekran kilitlendi", "#34D399")
                                break
                            } else {
                                completedSteps.add("Adım $step: lock_screen desteklenmiyor (API<28)")
                                loopGuard.recordExecutedAction(act.action)
                            }
                        }
                        "capture_shot", "save_screenshot" -> {
                            val saveGallery = act.saveToGallery || act.action == "save_screenshot"
                            val (ok, msg) = executeCaptureShot(obs.activePackage, saveGallery)
                            completedSteps.add("Adım $step: ${act.action} -> $msg")
                            if (ok) {
                                setStatus("Adım $step/$effectiveMaxSteps · $msg", "#34D399")
                            } else {
                                setStatus("Adım $step/$effectiveMaxSteps · ⚠ $msg", "#FBBF24")
                            }
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 700L
                            maxWaitMs = 1000L
                        }
                        "annotate_screen" -> {
                            if (act.annotations.isNotEmpty()) {
                                val clearFirst = act.annotations.first().clearPrevious
                                if (clearFirst) clearAllAnnotations()
                                showScreenAnnotations(act.annotations, obs)
                                val summaryLabels = act.annotations.mapNotNull { it.label.takeIf(String::isNotBlank) }.joinToString(", ")
                                completedSteps.add("Adım $step: annotate_screen(${act.annotations.size} çizim${if (summaryLabels.isNotEmpty()) ": '$summaryLabels'" else ""})")
                            } else {
                                completedSteps.add("Adım $step: annotate_screen boş liste")
                            }
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 450L
                            maxWaitMs = 700L
                        }
                        "clear_annotations" -> {
                            clearAllAnnotations()
                            completedSteps.add("Adım $step: clear_annotations ok")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 300L
                            maxWaitMs = 500L
                        }
                        "share_last_shot" -> {
                            val outcome = executeShareLastShot(
                                app = act.app,
                                contactName = act.contact.ifBlank { act.query },
                                caption = act.caption.ifBlank { act.text }
                            )
                            if (outcome.cancelled) {
                                setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                break
                            }
                            pendingShareConfirmContext = outcome.pendingConfirmContext
                            completedSteps.add("Adım $step: share_last_shot -> ${outcome.status}")
                            loopGuard.recordExecutedAction("share_last_shot")
                            // Continue loop so Skydive observes WhatsApp/SMS preview or recipient picker and confirms before Send
                            minSettleMs = 1100L
                            maxWaitMs = 1500L
                        }
                        "set_volume" -> {
                            val res = executeSetVolume(act.stream, act.mode, act.level)
                            completedSteps.add("Adım $step: set_volume($res)")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 700L
                            maxWaitMs = 1000L
                        }
                        "toggle_flashlight" -> {
                            val res = executeToggleFlashlight(act.state)
                            completedSteps.add("Adım $step: toggle_flashlight($res)")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 700L
                            maxWaitMs = 1000L
                        }
                        "media_control" -> {
                            val res = executeMediaControl(act.command)
                            completedSteps.add("Adım $step: media_control($res)")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 700L
                            maxWaitMs = 1000L
                        }
                        "open_settings" -> {
                            val ok = executeOpenSettings(act.setting)
                            completedSteps.add("Adım $step: open_settings(${act.setting})=${if (ok) "ok" else "hata"}")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 1000L
                            maxWaitMs = 1500L
                        }
                        "open_app" -> {
                            when (launchAppByNameWithStatus(act.app)) {
                                AppLaunchResult.ALREADY_FOREGROUND -> {
                                    val sameAppMsg = "Zaten bu uygulamanın içindesin, mevcut ekranda devam et"
                                    completedSteps.add("Adım $step: open_app(${act.app}) engellendi ($sameAppMsg)")
                                    pendingExtraWarning = sameAppMsg
                                    loopGuard.recordExecutedAction(act.action)
                                    minSettleMs = 350L
                                    maxWaitMs = 600L
                                }
                                AppLaunchResult.LAUNCHED -> {
                                    completedSteps.add("Adım $step: open_app(${act.app})=ok")
                                    loopGuard.recordExecutedAction(act.action)
                                    navGuard.recordActionExecuted("open_app", obs.activePackage, resolvedOpenAppPkg, act.app)
                                    if (postActionNavWarning != null) {
                                        pendingExtraWarning = postActionNavWarning
                                    }
                                    minSettleMs = 1100L
                                    maxWaitMs = 1500L
                                }
                                AppLaunchResult.NOT_FOUND -> {
                                    completedSteps.add("Adım $step: open_app(${act.app})=bulunamadı")
                                    loopGuard.recordExecutedAction(act.action)
                                    minSettleMs = 700L
                                    maxWaitMs = 950L
                                }
                            }
                        }
                        "open_url" -> {
                            try {
                                val u = if (act.url.startsWith("http")) act.url else "https://${act.url}"
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                completedSteps.add("Adım $step: open_url($u)")
                                minSettleMs = 1100L
                                maxWaitMs = 1500L
                            } catch (_: Exception) {
                                completedSteps.add("Adım $step: open_url hata")
                            }
                            loopGuard.recordExecutedAction(act.action)
                        }
                        "search_in_app" -> {
                            val ok = executeSearchInApp(act.app, act.query.ifBlank { act.text }, act.play)
                            completedSteps.add("Adım $step: search_in_app(${act.app}, '${act.query}')=${if (ok) "ok" else "hata"}")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 1100L
                            maxWaitMs = 1500L
                        }
                        "set_alarm" -> {
                            val res = executeSetAlarm(act.hour, act.minute, act.label)
                            completedSteps.add("Adım $step: set_alarm($res)")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 950L
                            maxWaitMs = 1500L
                        }
                        "set_timer" -> {
                            val res = executeSetTimer(act.seconds, act.label)
                            completedSteps.add("Adım $step: set_timer($res)")
                            loopGuard.recordExecutedAction(act.action)
                            minSettleMs = 950L
                            maxWaitMs = 1500L
                        }
                        "whatsapp_send" -> {
                            val res = executeWhatsAppSend(act.contact.ifBlank { act.query }, act.text, act.autoSend)
                            loopGuard.recordExecutedAction(act.action)
                            when (res) {
                                "CANCELLED" -> {
                                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                    break
                                }
                                "NOT_FOUND_IN_WA" -> {
                                    completedSteps.add("Adım $step: whatsapp_send(${act.contact}) listede bulunamadı, arama çubuğuyla ara")
                                    minSettleMs = 700L
                                    maxWaitMs = 1100L
                                }
                                else -> {
                                    setStatus("✓ $res", "#34D399")
                                    speak(res)
                                    break
                                }
                            }
                        }
                        "sms_send" -> {
                            val res = executeSmsSend(act.contact.ifBlank { act.query }, act.text, act.autoSend)
                            loopGuard.recordExecutedAction(act.action)
                            when (res) {
                                "CANCELLED" -> {
                                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                    break
                                }
                                "NOT_FOUND" -> {
                                    completedSteps.add("Adım $step: sms_send(${act.contact}) rehberde bulunamadı")
                                    minSettleMs = 700L
                                    maxWaitMs = 1000L
                                }
                                else -> {
                                    setStatus("✓ $res", "#34D399")
                                    speak(res)
                                    break
                                }
                            }
                        }
                        "call_contact" -> {
                            val res = executeCallContact(act.contact.ifBlank { act.query })
                            loopGuard.recordExecutedAction(act.action)
                            when (res) {
                                "CANCELLED" -> {
                                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                    break
                                }
                                "NOT_FOUND" -> {
                                    launchAppByName("telefon")
                                    completedSteps.add("Adım $step: rehberde bulunamadı, Telefon uygulaması açıldı")
                                    minSettleMs = 1000L
                                    maxWaitMs = 1500L
                                }
                                else -> {
                                    setStatus("✓ $res", "#34D399")
                                    speak(res)
                                    break
                                }
                            }
                        }
                        "ask_user" -> {
                            val q = act.question.ifBlank { act.speak.ifBlank { "Devam etmek için bilgi verir misin?" } }
                            val answer = requestUserInput(q, allowQuickResume = true, timeoutSeconds = 120L)
                            loopGuard.recordExecutedAction(act.action)
                            navGuard.recordActionExecuted(act.action, obs.activePackage)
                            if (answer == null) {
                                setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                break
                            }
                            completedSteps.add("Adım $step: ask_user('$q') -> kullanıcı yanıtı: '$answer'")
                            loopGuard.resetOnUserSteering()
                            recoveryPlanner.resetOnUserSteeringOrHandoff()
                            prevScreenSig = null
                            lastReportedProgress = ""
                            step++
                            continue
                        }
                        "done" -> {
                            val msg = act.speak.ifBlank { act.stepLabel.ifBlank { "Tamamlandı." } }
                            setStatus("✓ $msg", "#34D399")
                            speak(msg)
                            break
                        }
                        else -> {
                            completedSteps.add("Adım $step: bilinmeyen aksiyon '${act.action}' atlandı")
                            pendingExtraWarning = "UYARI: '${act.action}' geçerli bir aksiyon değil. Sadece sistem isteminde tanımlı aksiyonları kullan."
                            minSettleMs = 350L
                            maxWaitMs = 600L
                        }
                    }

                    if (act.action !in setOf("back", "open_app")) {
                        navGuard.recordActionExecuted(act.action, obs.activePackage)
                    }
                    recoveryPlanner.recordExecuted(
                        screenSig = screenSig,
                        actionName = act.action,
                        actionSig = actionSig,
                        actionDesc = pillDesc,
                        expectedScreen = act.expectedScreen
                    )

                    if (isVerifiableTap && tapActuallyExecuted && !stopFlag.get() && !pendingSteeringWake) {
                        sleepInterruptible(500L)
                        val eventsChanged = lastWindowChangeMs > preTapWindowMs || lastContentChangeMs > preTapContentMs
                        val postTapSig = collectLightScreenSig()
                        if (!eventsChanged && postTapSig == preTapSig) {
                            completedSteps.add("Adım $step: 500ms sonra ekran değişmedi (${act.action})")
                            pendingExtraWarning = "UYARI: ${act.action} aksiyonundan 500ms sonra ekran değişmedi (aynı paket/UI ve yeni pencere/içerik olayı yok). Aynı noktaya körü körüne tekrar tıklama; alternatif buton, farklı koordinat, kaydırma (swipe) veya uygulama içi arama çubuğu dene."
                        }
                    }

                    waitForScreenToSettle(
                        actionStartMs,
                        speedProfile.scaleMinSettle(minSettleMs),
                        speedProfile.scaleMaxWait(maxWaitMs)
                    )

                    if (act.action == "back" && !stopFlag.get()) {
                        val postBackPkg = getActiveAppRootNode()?.packageName?.toString().orEmpty().trim()
                        if (postBackPkg.isNotEmpty() &&
                            AppNavigationGuard.isLauncherPackage(postBackPkg, defaultLauncherPkg) &&
                            obs.activePackage.isNotBlank() &&
                            obs.activePackage != "bilinmiyor" &&
                            !AppNavigationGuard.isLauncherPackage(obs.activePackage, defaultLauncherPkg)
                        ) {
                            navGuard.recordLauncherDropFromBack(obs.activePackage)
                            val lockedPkg = navGuard.sessionTargetPackage
                            if (lockedPkg != null &&
                                launcherAutoRecoverCount < 2 &&
                                !navGuard.isLauncherReturnAllowedByGoal(effectiveGoal)
                            ) {
                                launcherAutoRecoverCount++
                                tryLaunchPackage(lockedPkg, blockIfForeground = true)
                                sleepInterruptible(850L)
                                val reopenWarn = "UYARI: 'back' aksiyonu '${obs.activeAppName}' (${obs.activePackage}) uygulamasından Ana Ekrana düşürdü! $lockedPkg geri açıldı ve bu görev boyunca 'back' kalıcı olarak kilitlendi. Uygulama içinde ASLA tekrar back basma; aşağı kaydır veya uygulama içi arama çubuğunu/menüleri kullan."
                                postActionNavWarning = reopenWarn
                                completedSteps.add("Adım $step: back sonrası ana ekrana düşüldü (${obs.activePackage} -> $postBackPkg), $lockedPkg geri açıldı ve back kilitlendi")
                                pendingExtraWarning = if (pendingExtraWarning.isNullOrBlank()) reopenWarn else "$pendingExtraWarning\n$reopenWarn"
                            } else {
                                val dropWarn = "UYARI: 'back' aksiyonu '${obs.activeAppName}' (${obs.activePackage}) uygulamasından Ana Ekrana düşürdü! Çık-gir döngüsünü önlemek için bu uygulamada 'back' kilitlendi. Uygulamaya tekrar dönüldüğünde ASLA tekrar back basma; uygulama içi arama çubuğunu veya menüleri kullan."
                                postActionNavWarning = dropWarn
                                completedSteps.add("Adım $step: back sonrası ana ekrana düşüldü (${obs.activePackage} -> $postBackPkg), back kilitlendi")
                                pendingExtraWarning = if (pendingExtraWarning.isNullOrBlank()) postActionNavWarning else "$pendingExtraWarning\n$postActionNavWarning"
                            }
                        }
                    }
                    step++
                }
            } catch (_: AgentAbortedException) {
                // User stopped the task; preserve "Durduruldu" status
            } catch (e: QuotaExceededException) {
                val warn = AgentErrorFormatter.toTurkishMessage(e)
                setStatus("⚠ $warn", "#F59E0B")
                speak("API kotası doldu, biraz bekleyip tekrar dene.")
            } catch (e: Throwable) {
                if (e !is Exception && e !is OutOfMemoryError) throw e
                val friendly = AgentErrorFormatter.toTurkishMessage(e)
                setStatus("⚠ $friendly", "#F59E0B")
            } finally {
                cancelPendingConfirm()
                steeringQueue.clear()
                pendingSteeringWake = false
                voiceBuffer.clear()
                pendingPartialChunk = ""
                purgeExpiredCachedShots(maxAgeMs = 10L * 60L * 1000L)
                running.set(false)
                setRunningUi(false)
            }
        }
    }
}

