package com.emr9402.ozayskydive

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.animation.ValueAnimator
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.text.TextUtils
import android.text.method.ScrollingMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

class OzayAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: OzayAccessibilityService? = null

        private const val CONFIRM_TIMEOUT_SECONDS = 45L
        private const val CONFIRM_VOICE_TIMEOUT_MS = 7000L
        private const val VOICE_SILENCE_COMMIT_MS = 2400L
        private const val WHATSAPP_SEND_WAIT_MS = WhatsAppAutoSendHelper.SEND_WAIT_TIMEOUT_MS
        private const val WHATSAPP_SEND_POLL_MS = WhatsAppAutoSendHelper.SEND_POLL_INTERVAL_MS
        private const val WHATSAPP_SEND_SETTLE_MS = WhatsAppAutoSendHelper.SEND_SETTLE_DELAY_MS
        private const val WHATSAPP_SEND_VERIFY_MS = WhatsAppAutoSendHelper.SEND_VERIFY_DELAY_MS
        private const val SMS_SEND_WAIT_MS = 3000L

        private val WHATSAPP_PACKAGES = setOf(
            WhatsAppAutoSendHelper.WHATSAPP_PKG,
            WhatsAppAutoSendHelper.WHATSAPP_BUSINESS_PKG
        )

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
    private var orbCircleView: FrameLayout? = null
    private var orbCloseBtn: View? = null
    private var dismissTargetWindow: FrameLayout? = null
    private var dismissCircleView: FrameLayout? = null
    private var dismissTargetVisible: Boolean = false
    private var dismissHoverActive: Boolean = false
    private var dismissAnimToken: Int = 0
    private val orbLocBuf = IntArray(2)
    private val dismissLocBuf = IntArray(2)
    private var pillContainer: LinearLayout? = null
    private var confirmContainer: LinearLayout? = null
    private var statusDot: View? = null
    private var statusTv: TextView? = null
    private var btnMic: TextView? = null
    private var btnStop: TextView? = null
    private var inputRow: LinearLayout? = null
    private var etOverlayCmd: EditText? = null
    private var isExpanded = false
    private var isInputOpen = false
    @Volatile
    private var overlayWantedByUser: Boolean = false
    private var snapAnimator: ValueAnimator? = null
    private var screenGuideView: OpenskyOverlayView? = null
    private var screenGuideAttached: Boolean = false
    @Volatile
    private var activeNumberedElements: List<NumberedScreenElement> = emptyList()
    private var highlightAutoHideRunnable: Runnable? = null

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

    private fun dpF(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics
    ).roundToInt().coerceAtLeast(1)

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
        // Lightweight no-op in focused intent-router mode (no visual polling loop).
    }

    override fun onInterrupt() {
        stopTask()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            val v = overlayView ?: return@post
            if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                hideDismissTarget(immediate = true)
                hideScreenGuideOverlay(clearNumbers = true)
                orbCloseBtn?.alpha = 1f
                snapAnimator?.cancel()
                snapAnimator = null
                v.visibility = View.GONE
            } else if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT && overlayWantedByUser) {
                dismissTargetWindow?.visibility = View.GONE
                v.visibility = View.VISIBLE
                clampOverlayPosition(pillContainer?.visibility == View.VISIBLE, animate = false)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTask()
        clearAnnotations()
        removeAnnotationOverlay()
        removeScreenGuideWindow()
        hideOverlay()
        try { cameraManager?.unregisterTorchCallback(torchCallback) } catch (_: Exception) {}
        speechRecognizer?.destroy()
        tts?.shutdown()
        worker.shutdownNow()
        if (instance === this) instance = null
    }

    // Safe no-ops: annotation overlay is disabled in focused intent-router mode.
    private fun clearAnnotations() = Unit

    private fun removeAnnotationOverlay() = Unit

    fun isOverlayVisible(): Boolean = overlayView != null

    fun toggleOverlay() {
        mainHandler.post {
            if (overlayView == null) showOverlay() else hideOverlay()
        }
    }

    fun syncVisionToggleUi() {
        // No-op: visual SoM mode removed in focused intent-router mode.
    }

    fun syncSpeedToggleUi() {
        // No-op: multi-step speed profile removed in focused intent-router mode.
    }

    private fun enqueueOrRunGoal(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        val preParsed = LocalCommandParser.parse(trimmed, hasActiveNumberOverlay = activeNumberedElements.isNotEmpty())
        if (preParsed is LocalCommand.StopCancel) {
            stopTask()
            hideScreenGuideOverlay(clearNumbers = true)
            return
        }
        if (preParsed is LocalCommand.HideNumbers) {
            hideScreenGuideOverlay(clearNumbers = true)
            setStatus("✓ Numaralar gizlendi", "#34D399")
            return
        }
        val clean = TurkishText.fixSpeechTypos(TurkishText.resolveSelfCorrection(trimmed))
        if (clean.isEmpty()) return
        if (running.get()) {
            setStatus("⏳ Önceki komut çalışıyor, ■ ile durdurabilirsin.", "#FBBF24")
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

    fun triggerVoiceFromWidget() {
        mainHandler.post {
            if (overlayView == null && Settings.canDrawOverlays(this)) {
                showOverlay()
            }
            expandPill(true)
            if (!listeningSession.get()) {
                startVoiceCommand()
            }
        }
    }

    fun showOverlay() {
        if (overlayView != null || !Settings.canDrawOverlays(this)) return
        overlayWantedByUser = true
        val dm = resources.displayMetrics
        val orbPx = dp(OrbLayoutHelper.ORB_SIZE_DP.toInt())
        val orbWrapperPx = dp(OrbLayoutHelper.ORB_WRAPPER_SIZE_DP.toInt())
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - orbWrapperPx - dp(OrbLayoutHelper.ORB_EDGE_MARGIN_DP.toInt())
            y = (dm.heightPixels * 0.28f).toInt()
        }
        overlayParams = params

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            visibility = if (OrbLayoutHelper.shouldShowOrbForOrientation(isLandscape, overlayWantedByUser)) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }

        val orbWrapper = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(orbWrapperPx, orbWrapperPx)
            clipChildren = false
            clipToPadding = false
        }

        val orbCircle = FrameLayout(this).apply {
            elevation = dp(10).toFloat()
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#FF38BDF8"), Color.parseColor("#FF4F7DF3"), Color.parseColor("#FF8B5CF6"))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#AAFFFFFF"))
            }
            layoutParams = FrameLayout.LayoutParams(orbPx, orbPx, Gravity.BOTTOM or Gravity.START).apply {
                marginStart = dp(4)
                bottomMargin = dp(4)
            }
            addView(ImageView(this@OzayAccessibilityService).apply {
                setImageResource(R.drawable.ic_skydive_star)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(0, 0, 0, 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            })
        }

        val badgePx = dp(OrbLayoutHelper.ORB_CLOSE_BADGE_SIZE_DP.toInt())
        val closeBtn = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(badgePx, badgePx, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(1)
                marginEnd = dp(1)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#EE111827"))
                setStroke(dp(1), Color.parseColor("#B3F8FAFC"))
            }
            elevation = dp(12).toFloat()
            isClickable = true
            isFocusable = false
            contentDescription = "Yüzen Skydive tuşunu kapat"
            addView(ImageView(this@OzayAccessibilityService).apply {
                setImageResource(R.drawable.ic_orb_close)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(0, 0, 0, 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = FrameLayout.LayoutParams(dp(11), dp(11), Gravity.CENTER)
            })
            setOnClickListener { hideOverlay() }
        }

        orbWrapper.addView(orbCircle)
        orbWrapper.addView(closeBtn)
        orbView = orbWrapper
        orbCircleView = orbCircle
        orbCloseBtn = closeBtn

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
            maxLines = 8
            setLineSpacing(dp(2).toFloat(), 1f)
            ellipsize = TextUtils.TruncateAt.END
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            movementMethod = ScrollingMovementMethod.getInstance()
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

        val stop = makeChip("■", "#451A22", "#FCA5A5") {
            stopTask()
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(6) }
            setPadding(0, 0, 0, 0)
        }
        btnStop = stop

        btnRow.addView(mic)
        btnRow.addView(typeBtn)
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

        root.addView(orbWrapper)
        root.addView(pill)

        attachDragAndTap(orbCircle, root, params) {
            expandPill(true)
            startVoiceCommand()
        }
        attachDragOnly(headerRow, root, params)
        attachDragOrScrollOnStatus(status, root, params)

        createDismissTargetWindow()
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

    private fun buildDismissCircleBackground(active: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (active) {
                setColor(Color.parseColor("#E6DC2626"))
                setStroke(dpF(1.5f), Color.parseColor("#FFFCA5A5"))
            } else {
                setColor(Color.parseColor("#CC1E293B"))
                setStroke(dpF(1.5f), Color.parseColor("#99F87171"))
            }
        }

    private fun removeDismissTargetWindow() {
        dismissTargetWindow?.let { target ->
            target.animate().cancel()
            try { wm?.removeView(target) } catch (_: Exception) {}
        }
        dismissTargetWindow = null
        dismissCircleView = null
        dismissTargetVisible = false
        dismissHoverActive = false
    }

    private fun createDismissTargetWindow() {
        removeDismissTargetWindow()
        val dismissWrapperPx = dp(OrbDismissHelper.DISMISS_WRAPPER_SIZE_DP.toInt())
        val circlePx = dp(OrbDismissHelper.DISMISS_TARGET_SIZE_DP.toInt())
        val wrapper = FrameLayout(this).apply {
            visibility = View.GONE
            alpha = 0f
            translationY = dp(24).toFloat()
            clipChildren = false
            clipToPadding = false
        }
        val circle = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(circlePx, circlePx, Gravity.CENTER)
            background = buildDismissCircleBackground(active = false)
            elevation = dp(8).toFloat()
            addView(ImageView(this@OzayAccessibilityService).apply {
                setImageResource(R.drawable.ic_orb_close)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(0, 0, 0, 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            })
        }
        wrapper.addView(circle)

        val targetParams = WindowManager.LayoutParams(
            dismissWrapperPx,
            dismissWrapperPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (dp(OrbDismissHelper.DISMISS_BOTTOM_MARGIN_DP.toInt()) - (dismissWrapperPx - circlePx) / 2)
                .coerceAtLeast(0)
        }
        try {
            wm?.addView(wrapper, targetParams)
            dismissTargetWindow = wrapper
            dismissCircleView = circle
        } catch (_: Exception) {
            dismissTargetWindow = null
            dismissCircleView = null
        }
    }

    private fun showDismissTarget() {
        val target = dismissTargetWindow ?: return
        if (dismissTargetVisible) return
        dismissTargetVisible = true
        dismissHoverActive = false
        val token = ++dismissAnimToken
        target.animate().cancel()
        if (target.visibility != View.VISIBLE) {
            target.alpha = 0f
            target.translationY = dp(24).toFloat()
            target.visibility = View.VISIBLE
        }
        val circle = dismissCircleView
        circle?.animate()?.cancel()
        circle?.scaleX = 1f
        circle?.scaleY = 1f
        updateDismissTargetHoverUi(active = false)
        target.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(150L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (dismissAnimToken == token) {
                    target.alpha = 1f
                    target.translationY = 0f
                }
            }
            .start()
    }

    private fun hideDismissTarget(immediate: Boolean = false) {
        dismissTargetVisible = false
        dismissHoverActive = false
        val token = ++dismissAnimToken
        val target = dismissTargetWindow
        val circle = dismissCircleView
        circle?.animate()?.cancel()
        circle?.scaleX = 1f
        circle?.scaleY = 1f
        (circle?.background as? GradientDrawable)?.let { bg ->
            bg.setColor(Color.parseColor("#CC1E293B"))
            bg.setStroke(dpF(1.5f), Color.parseColor("#99F87171"))
        }
        if (target == null) return
        target.animate().cancel()
        if (immediate || target.visibility != View.VISIBLE) {
            target.alpha = 0f
            target.translationY = dp(24).toFloat()
            target.visibility = View.GONE
            return
        }
        target.animate()
            .alpha(0f)
            .translationY(dp(24).toFloat())
            .setDuration(130L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (dismissAnimToken == token && !dismissTargetVisible) {
                    target.visibility = View.GONE
                }
            }
            .start()
    }

    private fun updateDismissTargetHoverUi(active: Boolean) {
        val circle = dismissCircleView ?: return
        val targetScale = if (active) OrbDismissHelper.DISMISS_ACTIVE_SCALE else 1f
        circle.animate().cancel()
        circle.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(120L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        val bg = circle.background as? GradientDrawable
        if (bg != null) {
            if (active) {
                bg.setColor(Color.parseColor("#E6DC2626"))
                bg.setStroke(dpF(1.5f), Color.parseColor("#FFFCA5A5"))
            } else {
                bg.setColor(Color.parseColor("#CC1E293B"))
                bg.setStroke(dpF(1.5f), Color.parseColor("#99F87171"))
            }
        } else {
            circle.background = buildDismissCircleBackground(active)
        }
    }

    private fun triggerShortDismissHaptic() {
        var vibrated = false
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(
                        OrbDismissHelper.DISMISS_HAPTIC_MS,
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
                vibrated = true
            }
        } catch (_: Exception) {
            vibrated = false
        }
        if (!vibrated) {
            try {
                overlayView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } catch (_: Exception) {}
        }
    }

    private fun isOrbInDismissZone(params: WindowManager.LayoutParams): Boolean {
        val dm = resources.displayMetrics
        val orbCircle = orbCircleView
        val dismissCircle = dismissCircleView
        val dismissWrapper = dismissTargetWindow
        if (orbCircle != null &&
            dismissCircle != null &&
            dismissWrapper != null &&
            dismissWrapper.visibility == View.VISIBLE &&
            orbCircle.width > 0 &&
            orbCircle.height > 0 &&
            dismissCircle.width > 0 &&
            dismissCircle.height > 0
        ) {
            orbCircle.getLocationOnScreen(orbLocBuf)
            dismissCircle.getLocationOnScreen(dismissLocBuf)
            val orbCenterX = orbLocBuf[0] + (orbCircle.width * orbCircle.scaleX) / 2f
            val orbCenterY = orbLocBuf[1] + (orbCircle.height * orbCircle.scaleY) / 2f
            val targetCenterX = dismissLocBuf[0] + (dismissCircle.width * dismissCircle.scaleX) / 2f
            val targetCenterY = dismissLocBuf[1] + (dismissCircle.height * dismissCircle.scaleY) / 2f -
                dismissWrapper.translationY
            return OrbDismissHelper.isWithinDismissRadius(
                orbCenterX,
                orbCenterY,
                targetCenterX,
                targetCenterY,
                dm.density
            )
        }
        return OrbDismissHelper.isInDismissZoneForWindow(
            params.x,
            params.y,
            dp(OrbLayoutHelper.ORB_WRAPPER_SIZE_DP.toInt()),
            dm.widthPixels,
            dm.heightPixels,
            dm.density
        )
    }

    private fun clampOverlayPosition(expanded: Boolean, animate: Boolean = false) {
        val p = overlayParams ?: return
        val v = overlayView ?: return
        val dm = resources.displayMetrics
        snapAnimator?.cancel()
        snapAnimator = null
        if (expanded) {
            val maxX = (dm.widthPixels - dp(300)).coerceAtLeast(dp(10))
            p.x = p.x.coerceIn(dp(10), maxX)
            val maxY = (dm.heightPixels - dp(180)).coerceAtLeast(dp(40))
            p.y = p.y.coerceIn(dp(40), maxY)
            try {
                wm?.updateViewLayout(v, p)
            } catch (_: Exception) {}
        } else {
            val orbWrapperPx = dp(OrbLayoutHelper.ORB_WRAPPER_SIZE_DP.toInt())
            val targetX = OrbLayoutHelper.computeSmartSnapX(p.x, orbWrapperPx, dm.widthPixels, resources.displayMetrics.density)
            val minTopY = dp(OrbLayoutHelper.ORB_MIN_TOP_MARGIN_DP.toInt())
            val maxY = (dm.heightPixels - dp(OrbLayoutHelper.ORB_BOTTOM_RESERVE_DP.toInt())).coerceAtLeast(minTopY)
            val targetY = p.y.coerceIn(minTopY, maxY)
            p.y = targetY
            if (animate && targetX != p.x) {
                try {
                    wm?.updateViewLayout(v, p)
                } catch (_: Exception) {}
                snapAnimator = ValueAnimator.ofInt(p.x, targetX).apply {
                    duration = 180L
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { anim ->
                        val currentView = overlayView ?: return@addUpdateListener
                        val currentParams = overlayParams ?: return@addUpdateListener
                        currentParams.x = anim.animatedValue as Int
                        try {
                            wm?.updateViewLayout(currentView, currentParams)
                        } catch (_: Exception) {}
                    }
                    start()
                }
            } else {
                p.x = targetX
                try {
                    wm?.updateViewLayout(v, p)
                } catch (_: Exception) {}
            }
        }
    }

    private fun attachDragAndTap(handle: View, root: View, params: WindowManager.LayoutParams, onTap: () -> Unit) {
        val dragSlopPx = dp(OrbDismissHelper.DRAG_SLOP_DP.toInt()).coerceAtLeast(10)
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        handle.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    snapAnimator = null
                    downX = ev.rawX; downY = ev.rawY
                    startX = params.x; startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt()
                    val dy = (ev.rawY - downY).toInt()
                    if (!moved && (abs(dx) > dragSlopPx || abs(dy) > dragSlopPx)) {
                        moved = true
                        orbCloseBtn?.alpha = 0f
                        showDismissTarget()
                    }
                    params.x = startX + dx
                    params.y = startY + dy
                    try { wm?.updateViewLayout(root, params) } catch (_: Exception) {}
                    if (moved) {
                        val inZone = isOrbInDismissZone(params)
                        if (inZone != dismissHoverActive) {
                            dismissHoverActive = inZone
                            updateDismissTargetHoverUi(inZone)
                            if (inZone) {
                                triggerShortDismissHaptic()
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    orbCloseBtn?.alpha = 1f
                    val shouldDismiss = moved && (dismissHoverActive || isOrbInDismissZone(params))
                    hideDismissTarget(immediate = shouldDismiss)
                    if (!moved) {
                        onTap()
                    } else if (shouldDismiss) {
                        hideOverlay()
                    } else {
                        clampOverlayPosition(expanded = false, animate = true)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    orbCloseBtn?.alpha = 1f
                    hideDismissTarget(immediate = true)
                    snapAnimator?.cancel()
                    snapAnimator = null
                    clampOverlayPosition(expanded = false, animate = moved)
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

    private fun attachDragOrScrollOnStatus(tv: TextView, root: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var allowScroll = false
        tv.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    allowScroll = v.canScrollVertically(1) || v.canScrollVertically(-1)
                    downX = ev.rawX; downY = ev.rawY
                    startX = params.x; startY = params.y
                    if (allowScroll) false else true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (allowScroll) {
                        false
                    } else {
                        params.x = startX + (ev.rawX - downX).toInt()
                        params.y = startY + (ev.rawY - downY).toInt()
                        try { wm?.updateViewLayout(root, params) } catch (_: Exception) {}
                        true
                    }
                }
                else -> if (allowScroll) false else true
            }
        }
    }

    private fun expandPill(expand: Boolean) {
        mainHandler.post {
            hideDismissTarget(immediate = true)
            orbCloseBtn?.alpha = 1f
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
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
            }

            val btnCancel = makeStyledActionChip("✕ İptal", "#3A1720", "#88EF4444", "#FCA5A5") {
                finishDecision(false)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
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
        overlayWantedByUser = false
        snapAnimator?.cancel()
        snapAnimator = null
        hideDismissTarget(immediate = true)
        removeDismissTargetWindow()
        cancelPendingConfirm()
        clearAnnotations()
        removeAnnotationOverlay()
        removeScreenGuideWindow()
        overlayView?.let { v ->
            try { wm?.removeView(v) } catch (_: Exception) {}
        }
        overlayView = null
        overlayParams = null
        orbView = null
        orbCircleView = null
        orbCloseBtn = null
        pillContainer = null
        confirmContainer = null
        statusDot = null
        statusTv = null
        btnMic = null
        btnStop = null
        inputRow = null
        etOverlayCmd = null
        isExpanded = false
        isInputOpen = false
    }

    private fun setStatus(msg: String, dotColorHex: String = "#8AD8FF") {
        mainHandler.post {
            statusTv?.text = msg
            statusTv?.scrollTo(0, 0)
            (statusDot?.background as? GradientDrawable)?.setColor(Color.parseColor(dotColorHex))
        }
    }

    private fun setRunningUi(isRunning: Boolean) {
        mainHandler.post {
            btnStop?.visibility = if (isRunning || listeningSession.get()) View.VISIBLE else View.GONE
            if (!listeningSession.get()) {
                btnMic?.text = "🎤 Konuş"
            }
        }
    }

    private fun speak(msg: String) {
        if (msg.isNotBlank() && GeminiAgentClient.isTtsEnabled(this)) {
            tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "ozay_utt")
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
            btnMic?.text = "🎤 Konuş"
            btnStop?.visibility = if (running.get()) View.VISIBLE else View.GONE
        }
    }

    fun stopTask() {
        stopFlag.set(true)
        running.set(false)
        clearAnnotations()
        hideScreenGuideOverlay(clearNumbers = true)
        listeningSession.set(false)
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
            setStatus("🎤 Dinliyorum...", "#34D399")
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
            btnMic?.text = "🎤 Konuş"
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

    // === SAFE TURKISH CONTACTS LOADER (Android Phonebook + Özay Contacts) ===
    private sealed interface ContactResolveResult {
        data class Found(val candidate: ContactMatcher.ContactCandidate) : ContactResolveResult
        data object Cancelled : ContactResolveResult
        data object PermissionRequired : ContactResolveResult
        data object NotFound : ContactResolveResult
    }

    private fun promptContactsPermission() {
        try {
            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_REQUEST_CONTACTS_PERMISSION, true)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }

    private fun resolveContactCandidate(contactQuery: String): ContactResolveResult {
        val hasContactsPerm = ContactLookupHelper.hasContactsPermission(this)
        val devicePhoneContacts = if (hasContactsPerm) ContactLookupHelper.loadAllContacts(this) else emptyList()
        val ozayRawContacts = OzayContextStore.loadContactsAsRaw(this)
        val mergedContacts = OzayContextParser.mergeContacts(
            deviceContacts = ContactLookupHelper.toRawContacts(devicePhoneContacts),
            ozayContacts = ozayRawContacts
        )

        return when (val result = ContactMatcher.matchContacts(contactQuery, mergedContacts)) {
            is ContactMatcher.ContactMatchResult.ExactSingle -> ContactResolveResult.Found(result.candidate)
            is ContactMatcher.ContactMatchResult.Ambiguous -> {
                val chosen = requestCandidateSelection(contactQuery, result.candidates)
                if (chosen == null) ContactResolveResult.Cancelled else ContactResolveResult.Found(chosen)
            }
            ContactMatcher.ContactMatchResult.NotFound -> {
                if (contactQuery.trim().length >= 2) {
                    val allPhoneContacts = mergedContacts.map {
                        ContactLookupHelper.PhoneContact(it.displayName, it.rawPhone)
                    }
                    val partialMatches = ContactLookupHelper.searchContacts(contactQuery, allPhoneContacts)
                    when {
                        partialMatches.size == 1 -> {
                            ContactResolveResult.Found(ContactLookupHelper.toCandidates(partialMatches).first())
                        }
                        partialMatches.size > 1 -> {
                            val chosen = requestCandidateSelection(
                                contactQuery,
                                ContactLookupHelper.toCandidates(partialMatches.take(5))
                            )
                            if (chosen == null) ContactResolveResult.Cancelled else ContactResolveResult.Found(chosen)
                        }
                        !hasContactsPerm -> {
                            promptContactsPermission()
                            ContactResolveResult.PermissionRequired
                        }
                        else -> ContactResolveResult.NotFound
                    }
                } else if (!hasContactsPerm) {
                    promptContactsPermission()
                    ContactResolveResult.PermissionRequired
                } else {
                    ContactResolveResult.NotFound
                }
            }
        }
    }

    private fun findInstalledWhatsAppPackage(): String? {
        val installed = HashSet<String>()
        for (pkg in WHATSAPP_PACKAGES) {
            try {
                packageManager.getPackageInfo(pkg, 0)
                installed.add(pkg)
            } catch (_: Exception) {
                try {
                    if (packageManager.getLaunchIntentForPackage(pkg) != null) {
                        installed.add(pkg)
                    }
                } catch (_: Exception) {}
            }
        }
        return WhatsAppAutoSendHelper.choosePreferredWhatsAppPackage(installed)
    }

    private fun getPhysicalScreenDimensions(): Pair<Int, Int> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val wm = getSystemService(WINDOW_SERVICE) as? WindowManager
                val bounds = wm?.maximumWindowMetrics?.bounds
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    return Pair(bounds.width(), bounds.height())
                }
            }
            val dm = resources.displayMetrics
            Pair(dm.widthPixels.coerceAtLeast(2), dm.heightPixels.coerceAtLeast(2))
        } catch (_: Exception) {
            val dm = resources.displayMetrics
            Pair(dm.widthPixels.coerceAtLeast(2), dm.heightPixels.coerceAtLeast(2))
        }
    }

    private fun getWhatsAppRootNode(): AccessibilityNodeInfo? {
        try {
            val waWindows = windows?.filter { win ->
                if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@filter false
                val pkg = win.root?.packageName?.toString().orEmpty()
                pkg in WHATSAPP_PACKAGES
            }.orEmpty()
            val focusedWa = waWindows.firstOrNull { it.isFocused || it.isActive }?.root
            if (focusedWa != null) return focusedWa
            val topWa = waWindows.maxByOrNull { it.layer }?.root
            if (topWa != null) return topWa
        } catch (_: Exception) {}
        try {
            val directRoot = rootInActiveWindow
            if (directRoot != null && directRoot.packageName?.toString().orEmpty() in WHATSAPP_PACKAGES) {
                return directRoot
            }
        } catch (_: Exception) {}
        return null
    }

    private data class WhatsAppChatState(
        val sendButton: AccessibilityNodeInfo?,
        val sendBounds: Rect?,
        val entryFound: Boolean,
        val entryHasText: Boolean,
        val entryBounds: Rect?
    )

    private fun isValidDirectSendNode(
        node: AccessibilityNodeInfo,
        screenW: Int,
        screenH: Int,
        requiredPackageSet: Set<String>?
    ): Boolean {
        if (!node.isVisibleToUser || !node.isEnabled || node.isEditable) return false
        val nodePkg = node.packageName?.toString().orEmpty()
        if (requiredPackageSet != null && nodePkg.isNotEmpty() && nodePkg !in requiredPackageSet) {
            return false
        }
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.width() <= 4 || r.height() <= 4) return false
        val screenArea = (screenW.toLong() * screenH.toLong()).coerceAtLeast(1L)
        val area = r.width().toLong() * r.height().toLong()
        if (area.toDouble() / screenArea > 0.85) return false
        val el = RawScreenElement(
            bounds = UiBounds(r.left, r.top, r.right, r.bottom),
            text = node.text?.toString().orEmpty().trim(),
            contentDescription = node.contentDescription?.toString().orEmpty().trim(),
            viewId = node.viewIdResourceName.orEmpty().trim(),
            clickable = node.isClickable,
            className = node.className?.toString().orEmpty(),
            editable = node.isEditable,
            focused = node.isFocused,
            enabled = node.isEnabled
        )
        return !UniversalSendFinder.isRejectedNonSend(el)
    }

    private fun findSendButton(
        rootNode: AccessibilityNodeInfo?,
        screenW: Int = getPhysicalScreenDimensions().first,
        screenH: Int = getPhysicalScreenDimensions().second,
        requiredPackageSet: Set<String>? = null,
        preferredEntryBounds: UiBounds? = null
    ): AccessibilityNodeInfo? {
        if (rootNode == null) return null

        // Priority (a-fast): Direct viewId lookup (works even on deep/large WhatsApp chats)
        val directSendIds = listOf(
            "com.whatsapp:id/send",
            "com.whatsapp.w4b:id/send",
            "com.whatsapp:id/send_container",
            "com.whatsapp.w4b:id/send_container"
        )
        for (sendId in directSendIds) {
            val matches = try {
                rootNode.findAccessibilityNodeInfosByViewId(sendId)
            } catch (_: Exception) {
                null
            }.orEmpty()
            for (cand in matches) {
                if (isValidDirectSendNode(cand, screenW, screenH, requiredPackageSet)) {
                    return cand
                }
            }
        }

        // Priority (a)/(b)/(c): Full descendant walk covering all IDs containing "send",
        // text/contentDescription containing "gönder"/"send", and right-of-EditText icon match
        val nodes = ArrayList<AccessibilityNodeInfo>(96)
        val elements = ArrayList<RawScreenElement>(96)
        val tmpRect = Rect()
        val maxNodes = 800
        val maxDepth = 40
        var visited = 0

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > maxDepth || visited >= maxNodes) return
            visited++
            try {
                val nodePkg = node.packageName?.toString().orEmpty()
                if (requiredPackageSet != null && nodePkg.isNotEmpty() && nodePkg !in requiredPackageSet) {
                    return
                }
                if (!node.isVisibleToUser) return

                node.getBoundsInScreen(tmpRect)
                if (tmpRect.width() > 4 && tmpRect.height() > 4) {
                    nodes.add(node)
                    elements.add(
                        RawScreenElement(
                            bounds = UiBounds(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom),
                            text = node.text?.toString().orEmpty().trim(),
                            contentDescription = node.contentDescription?.toString().orEmpty().trim(),
                            viewId = node.viewIdResourceName.orEmpty().trim(),
                            clickable = node.isClickable,
                            className = node.className?.toString().orEmpty(),
                            editable = node.isEditable,
                            focused = node.isFocused,
                            enabled = node.isEnabled
                        )
                    )
                }

                val count = node.childCount
                for (i in 0 until count) {
                    if (visited >= maxNodes) break
                    walk(node.getChild(i), depth + 1)
                }
            } catch (_: Exception) {}
        }

        walk(rootNode, 0)
        val bestIdx = UniversalSendFinder.findBestSendElementIndex(
            elements = elements,
            screenWidth = screenW,
            screenHeight = screenH,
            preferredEntryBounds = preferredEntryBounds
        )
        return if (bestIdx in nodes.indices) nodes[bestIdx] else null
    }

    private fun findComposerEditRect(
        rootNode: AccessibilityNodeInfo?,
        screenW: Int = getPhysicalScreenDimensions().first,
        screenH: Int = getPhysicalScreenDimensions().second,
        requiredPackageSet: Set<String>? = null
    ): Rect? {
        if (rootNode == null) return null

        val directEntryIds = listOf("com.whatsapp:id/entry", "com.whatsapp.w4b:id/entry")
        for (entryId in directEntryIds) {
            val matches = try {
                rootNode.findAccessibilityNodeInfosByViewId(entryId)
            } catch (_: Exception) {
                null
            }.orEmpty()
            for (cand in matches) {
                if (!cand.isVisibleToUser) continue
                val r = Rect()
                cand.getBoundsInScreen(r)
                if (r.width() > 4 && r.height() > 4) return r
            }
        }

        var bestRect: Rect? = null
        var bestScore = Int.MIN_VALUE
        val tmpRect = Rect()
        var visited = 0

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || visited >= 800) return
            visited++
            try {
                val nodePkg = node.packageName?.toString().orEmpty()
                if (requiredPackageSet != null && nodePkg.isNotEmpty() && nodePkg !in requiredPackageSet) {
                    return
                }
                if (!node.isVisibleToUser) return
                val cls = node.className?.toString().orEmpty().lowercase(java.util.Locale.ROOT)
                val isEdit = node.isEditable || cls.contains("edittext") || cls.contains("autocompletetextview")
                if (isEdit && node.isEnabled) {
                    node.getBoundsInScreen(tmpRect)
                    if (tmpRect.width() >= 60 && tmpRect.height() >= 20) {
                        var score = 0
                        if (node.isFocused) score += 50
                        if (tmpRect.centerY() >= screenH / 3) score += 25
                        if (tmpRect.width() < (screenW * 96) / 100) score += 15
                        score += (tmpRect.centerY() * 20) / screenH.coerceAtLeast(1)
                        if (score > bestScore) {
                            bestScore = score
                            bestRect = Rect(tmpRect)
                        }
                    }
                }
                for (i in 0 until node.childCount) {
                    if (visited >= 800) break
                    walk(node.getChild(i), depth + 1)
                }
            } catch (_: Exception) {}
        }

        walk(rootNode, 0)
        return bestRect
    }

    private fun findSendFallbackPoint(
        rootNode: AccessibilityNodeInfo?,
        screenW: Int = getPhysicalScreenDimensions().first,
        screenH: Int = getPhysicalScreenDimensions().second,
        requiredPackageSet: Set<String>? = null,
        knownEntryBounds: Rect? = null
    ): Pair<Int, Int>? {
        val editRect = knownEntryBounds?.takeIf { it.width() > 4 && it.height() > 4 }
            ?: findComposerEditRect(rootNode, screenW, screenH, requiredPackageSet)
            ?: return null
        return UniversalSendFinder.computeSendFallbackPoint(
            editBounds = UiBounds(editRect.left, editRect.top, editRect.right, editRect.bottom),
            screenWidth = screenW,
            rightInsetPx = dp(28)
        )
    }

    private fun inspectWhatsAppChat(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): WhatsAppChatState {
        var entryFound = false
        var entryHasText = false
        var entryBounds: WhatsAppAutoSendHelper.EntryBounds? = null

        fun inspectEntryNode(node: AccessibilityNodeInfo) {
            entryFound = true
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 4 && r.height() > 4) {
                entryBounds = WhatsAppAutoSendHelper.EntryBounds(r.left, r.top, r.right, r.bottom)
            }
            val isShowingHint = try {
                node.isShowingHintText
            } catch (_: Exception) {
                false
            }
            val hint = try {
                node.hintText?.toString()
            } catch (_: Exception) {
                null
            }
            val text = try {
                node.text?.toString()
            } catch (_: Exception) {
                null
            }
            entryHasText = WhatsAppAutoSendHelper.isEntryTextNonEmpty(text, hint, isShowingHint)
        }

        for (entryId in listOf("com.whatsapp:id/entry", "com.whatsapp.w4b:id/entry")) {
            val matches = try {
                root.findAccessibilityNodeInfosByViewId(entryId)
            } catch (_: Exception) {
                null
            }.orEmpty()
            val visibleEntry = matches.firstOrNull { it.isVisibleToUser } ?: matches.firstOrNull()
            if (visibleEntry != null) {
                inspectEntryNode(visibleEntry)
                break
            }
        }

        fun walkEntry(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || entryFound || depth > 40) return
            try {
                val nodePkg = node.packageName?.toString().orEmpty()
                if (nodePkg.isNotEmpty() && nodePkg !in WHATSAPP_PACKAGES) return

                val viewId = node.viewIdResourceName.orEmpty()
                if (WhatsAppAutoSendHelper.isEntryViewId(viewId)) {
                    inspectEntryNode(node)
                    return
                }

                for (i in 0 until node.childCount) {
                    walkEntry(node.getChild(i), depth + 1)
                    if (entryFound) return
                }
            } catch (_: Exception) {}
        }

        if (!entryFound) {
            walkEntry(root, 0)
        }
        val uiEntryBounds = entryBounds?.let { UiBounds(it.left, it.top, it.right, it.bottom) }
        val entryRect = entryBounds?.let { Rect(it.left, it.top, it.right, it.bottom) }
            ?: findComposerEditRect(root, screenW, screenH, WHATSAPP_PACKAGES)
        val bestNode = findSendButton(
            rootNode = root,
            screenW = screenW,
            screenH = screenH,
            requiredPackageSet = WHATSAPP_PACKAGES,
            preferredEntryBounds = uiEntryBounds ?: entryRect?.let {
                UiBounds(it.left, it.top, it.right, it.bottom)
            }
        )
        val bestRect = bestNode?.let {
            val r = Rect()
            it.getBoundsInScreen(r)
            if (r.width() > 4 && r.height() > 4) r else null
        }
        return WhatsAppChatState(
            sendButton = bestNode,
            sendBounds = bestRect,
            entryFound = entryFound,
            entryHasText = entryHasText,
            entryBounds = entryRect
        )
    }

    private fun performClickOnNodeOrAncestor(node: AccessibilityNodeInfo, screenW: Int, screenH: Int): Boolean {
        val screenArea = (screenW.toLong() * screenH.toLong()).coerceAtLeast(1L)
        if (node.isClickable) {
            return try {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } catch (_: Exception) {
                false
            }
        }
        var cur: AccessibilityNodeInfo? = try { node.parent } catch (_: Exception) { null }
        var hops = 0
        while (cur != null && hops < 4) {
            val r = Rect()
            cur.getBoundsInScreen(r)
            val area = r.width().toLong().coerceAtLeast(0L) * r.height().toLong().coerceAtLeast(0L)
            if (cur.isClickable && area <= (screenArea * 85L) / 100L) {
                return try {
                    cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } catch (_: Exception) {
                    false
                }
            }
            cur = try { cur.parent } catch (_: Exception) { null }
            hops++
        }
        return false
    }

    private fun clickNodeOrGesture(node: AccessibilityNodeInfo, screenW: Int, screenH: Int): Boolean {
        if (performClickOnNodeOrAncestor(node, screenW, screenH)) return true
        val rect = Rect()
        try { node.refresh() } catch (_: Exception) {}
        node.getBoundsInScreen(rect)
        if (rect.width() <= 4 || rect.height() <= 4) return false
        return dispatchTapAndWait(rect.centerX(), rect.centerY())
    }

    private fun dispatchTapAndWait(x: Int, y: Int, durationMs: Long = 60L): Boolean {
        val latch = CountDownLatch(1)
        val completed = AtomicBoolean(false)
        return try {
            val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
            val dispatched = dispatchGesture(
                GestureDescription.Builder().addStroke(stroke).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        completed.set(true)
                        latch.countDown()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        latch.countDown()
                    }
                },
                null
            )
            if (!dispatched) return false
            try { latch.await(450L, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
            completed.get()
        } catch (_: Exception) {
            false
        }
    }

    // === DIRECT INTENT EXECUTORS (WhatsApp, Call, SMS, Playlist/Music, Apps, Hardware) ===
    private fun executeWhatsAppSend(contactQuery: String, message: String): String {
        val target = contactQuery.trim()
        if (target.isEmpty()) return "⚠ Kişi adı belirtilmedi."

        val candidate = when (val resolved = resolveContactCandidate(target)) {
            is ContactResolveResult.Found -> resolved.candidate
            ContactResolveResult.Cancelled -> return "CANCELLED"
            ContactResolveResult.PermissionRequired -> return "PERMISSION_REQUIRED"
            ContactResolveResult.NotFound -> return "NOT_FOUND"
        }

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

        val waPkg = findInstalledWhatsAppPackage()
            ?: return "⚠ WhatsApp veya WhatsApp Business yüklü değil."

        val waPhone = ContactLookupHelper.normalizePhoneForWhatsApp(candidate.rawPhone)
            .ifBlank { candidate.normalizedPhone }
        val url = WhatsAppAutoSendHelper.buildDirectSendUrl(waPhone, message)
        val uri = Uri.parse(url)
        val opened = tryStartPackageUri(waPkg, uri)
        if (!opened) return "⚠ WhatsApp açılamadı."

        setStatus("WhatsApp: ${candidate.displayName} açılıyor...", "#38BDF8")
        if (message.isBlank()) {
            return "WhatsApp'ta ${candidate.displayName} sohbeti açıldı."
        }

        val (screenW, screenH) = getPhysicalScreenDimensions()
        // Brief initial pause so Android transitions to the target WhatsApp chat before polling
        sleepInterruptible(200L)
        val pollStart = SystemClock.elapsedRealtime()
        val deadline = pollStart + WHATSAPP_SEND_WAIT_MS
        var lastEntryWithTextBounds: Rect? = null
        var lastEntryFound = false
        var lastEntryHasText = false

        while (SystemClock.elapsedRealtime() < deadline && !stopFlag.get()) {
            val root = getWhatsAppRootNode()
            if (root == null) {
                sleepInterruptible(WHATSAPP_SEND_POLL_MS)
                continue
            }

            val initial = inspectWhatsAppChat(root, screenW, screenH)
            if (initial.entryFound) {
                lastEntryFound = true
                lastEntryHasText = initial.entryHasText
                if (initial.entryHasText && initial.entryBounds != null) {
                    lastEntryWithTextBounds = Rect(initial.entryBounds)
                }
            }
            if (initial.sendButton == null) {
                val waitedMs = SystemClock.elapsedRealtime() - pollStart
                if (waitedMs >= 1600L && initial.entryFound && initial.entryHasText && initial.entryBounds != null) {
                    val fallbackPt = findSendFallbackPoint(
                        rootNode = root,
                        screenW = screenW,
                        screenH = screenH,
                        requiredPackageSet = WHATSAPP_PACKAGES,
                        knownEntryBounds = initial.entryBounds
                    )
                    if (fallbackPt != null) {
                        val tapped = dispatchTapAndWait(fallbackPt.first, fallbackPt.second)
                        sleepInterruptible(WHATSAPP_SEND_VERIFY_MS)
                        val finalRoot = getWhatsAppRootNode()
                        val finalState = finalRoot?.let { inspectWhatsAppChat(it, screenW, screenH) }
                        val cleared = finalState != null &&
                            ((finalState.entryFound && !finalState.entryHasText) || finalState.sendButton == null)
                        return if (cleared || (tapped && (finalState == null || !finalState.entryFound))) {
                            "Mesaj gönderildi"
                        } else {
                            "${candidate.displayName} sohbeti açıldı; lütfen WhatsApp'ı kontrol et."
                        }
                    }
                }
                sleepInterruptible(WHATSAPP_SEND_POLL_MS)
                continue
            }

            // Wait 150ms for WhatsApp layout/animation settle before pressing Send
            sleepInterruptible(WHATSAPP_SEND_SETTLE_MS)
            if (stopFlag.get()) return "CANCELLED"

            val settledRoot = getWhatsAppRootNode()
            if (settledRoot == null) {
                sleepInterruptible(WHATSAPP_SEND_POLL_MS)
                continue
            }
            val settled = inspectWhatsAppChat(settledRoot, screenW, screenH)
            if (settled.entryFound && !settled.entryHasText) {
                return "Mesaj gönderildi"
            }
            val sendBtn = settled.sendButton
            if (sendBtn == null) {
                sleepInterruptible(WHATSAPP_SEND_POLL_MS)
                continue
            }

            // Step 1: ACTION_CLICK on Send button (or nearest clickable ancestor)
            val actionClickOk = performClickOnNodeOrAncestor(sendBtn, screenW, screenH)
            if (actionClickOk) {
                sleepInterruptible(WHATSAPP_SEND_VERIFY_MS)
                if (stopFlag.get()) return "Mesaj gönderildi"
            }

            val afterClickRoot = getWhatsAppRootNode()
            val afterClick = afterClickRoot?.let { inspectWhatsAppChat(it, screenW, screenH) }
            val followUp = WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = actionClickOk,
                entryFound = afterClick?.entryFound ?: false,
                entryStillHasText = afterClick?.entryHasText ?: false,
                sendButtonStillVisible = afterClick?.sendButton != null
            )

            return when (followUp) {
                WhatsAppAutoSendHelper.SendFollowUp.DONE_SENT -> "Mesaj gönderildi"
                WhatsAppAutoSendHelper.SendFollowUp.DONE_UNCONFIRMED ->
                    "${candidate.displayName} sohbeti açıldı; mesaj gönderilemedi, lütfen kontrol et."
                WhatsAppAutoSendHelper.SendFollowUp.FALLBACK_GESTURE_TAP -> {
                    // Step 2 (at most ONCE): dispatchGesture at live exact center of Send button,
                    // or right of composer EditText (screenWidth - dp(28), editRect.centerY())
                    val freshNode = afterClick?.sendButton ?: sendBtn
                    val rect = Rect()
                    try { freshNode.refresh() } catch (_: Exception) {}
                    freshNode.getBoundsInScreen(rect)
                    if (rect.width() <= 4 || rect.height() <= 4) {
                        afterClick?.sendBounds?.let { rect.set(it) }
                        if (rect.width() <= 4 || rect.height() <= 4) {
                            settled.sendBounds?.let { rect.set(it) }
                        }
                    }
                    val tapPoint = if (rect.width() > 4 && rect.height() > 4) {
                        rect.centerX() to rect.centerY()
                    } else {
                        findSendFallbackPoint(
                            rootNode = afterClickRoot ?: settledRoot,
                            screenW = screenW,
                            screenH = screenH,
                            requiredPackageSet = WHATSAPP_PACKAGES,
                            knownEntryBounds = afterClick?.entryBounds ?: settled.entryBounds ?: lastEntryWithTextBounds
                        )
                    }
                    if (tapPoint == null) {
                        "${candidate.displayName} sohbeti açıldı; gönder butonu konumu okunamadı."
                    } else {
                        val tapped = dispatchTapAndWait(tapPoint.first, tapPoint.second)
                        sleepInterruptible(WHATSAPP_SEND_VERIFY_MS)
                        val finalRoot = getWhatsAppRootNode()
                        val finalState = finalRoot?.let { inspectWhatsAppChat(it, screenW, screenH) }
                        val cleared = finalState != null &&
                            ((finalState.entryFound && !finalState.entryHasText) || finalState.sendButton == null)
                        if (cleared || (tapped && (finalState == null || !finalState.entryFound))) {
                            "Mesaj gönderildi"
                        } else {
                            "${candidate.displayName} sohbeti açıldı; lütfen WhatsApp'ı kontrol et."
                        }
                    }
                }
            }
        }
        // Final coordinate fallback if WhatsApp never exposed the Send node before timeout
        val finalEditBounds = lastEntryWithTextBounds
            ?: getWhatsAppRootNode()?.let { findComposerEditRect(it, screenW, screenH, WHATSAPP_PACKAGES) }
        if (lastEntryFound && lastEntryHasText && finalEditBounds != null && !stopFlag.get()) {
            val fallbackPt = UniversalSendFinder.computeSendFallbackPoint(
                editBounds = UiBounds(finalEditBounds.left, finalEditBounds.top, finalEditBounds.right, finalEditBounds.bottom),
                screenWidth = screenW,
                rightInsetPx = dp(28)
            )
            if (fallbackPt != null) {
                val tapped = dispatchTapAndWait(fallbackPt.first, fallbackPt.second)
                sleepInterruptible(WHATSAPP_SEND_VERIFY_MS)
                val finalState = getWhatsAppRootNode()?.let { inspectWhatsAppChat(it, screenW, screenH) }
                val cleared = finalState != null && (finalState.entryFound && !finalState.entryHasText)
                if (cleared || (tapped && finalState == null)) {
                    return "Mesaj gönderildi"
                }
            }
        }
        return "${candidate.displayName} sohbeti açıldı; gönder butonu bulunamadı, lütfen kontrol et."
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

    private fun performTap(x: Int, y: Int, durationMs: Long = 60L) {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun tapNodeOrBounds(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val parent = try { node.parent } catch (_: Exception) { null }
        if (parent != null && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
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

    private fun executeCallContact(contactQuery: String): String {
        val target = contactQuery.trim()
        if (target.isEmpty()) return "⚠ Kişi adı belirtilmedi."

        val candidate = when (val resolved = resolveContactCandidate(target)) {
            is ContactResolveResult.Found -> resolved.candidate
            ContactResolveResult.Cancelled -> return "CANCELLED"
            ContactResolveResult.PermissionRequired -> return "PERMISSION_REQUIRED"
            ContactResolveResult.NotFound -> return "NOT_FOUND"
        }

        val last4 = ContactMatcher.formatLast4(candidate.rawPhone)
        val prompt = "${candidate.displayName} ($last4) aransın mı?"
        if (!requestUserConfirmation(prompt, "Ara")) {
            return "CANCELLED"
        }

        val cleanPhone = ContactLookupHelper.cleanForUri(candidate.rawPhone).ifBlank { candidate.rawPhone }
        val hasCall = ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(cleanPhone)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return if (hasCall) "${candidate.displayName} aranıyor." else "${candidate.displayName} arama ekranı açıldı."
    }

    private fun allowedSmsPackages(): Set<String> {
        val pkgs = mutableSetOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms"
        )
        try {
            Telephony.Sms.getDefaultSmsPackage(this)?.takeIf { it.isNotBlank() }?.let { pkgs.add(it) }
        } catch (_: Exception) {}
        return pkgs
    }

    private fun executeSmsSend(contactQuery: String, message: String): String {
        val target = contactQuery.trim()
        if (target.isEmpty()) return "⚠ Kişi adı belirtilmedi."

        val candidate = when (val resolved = resolveContactCandidate(target)) {
            is ContactResolveResult.Found -> resolved.candidate
            ContactResolveResult.Cancelled -> return "CANCELLED"
            ContactResolveResult.PermissionRequired -> return "PERMISSION_REQUIRED"
            ContactResolveResult.NotFound -> return "NOT_FOUND"
        }

        val last4 = ContactMatcher.formatLast4(candidate.rawPhone)
        val prompt = if (message.isNotBlank()) {
            "${candidate.displayName} ($last4) → SMS: '$message' gönderilsin mi?"
        } else {
            "${candidate.displayName} ($last4) SMS ekranı açılsın mı?"
        }
        if (!requestUserConfirmation(prompt, if (message.isNotBlank()) "Gönder" else "Aç")) {
            return "CANCELLED"
        }

        val cleanPhone = ContactLookupHelper.cleanForUri(candidate.rawPhone).ifBlank { candidate.rawPhone }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(cleanPhone)}")).apply {
            if (message.isNotBlank()) putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            startActivity(intent)
            if (message.isNotBlank()) {
                val smsPkgs = allowedSmsPackages()
                val deadline = SystemClock.elapsedRealtime() + SMS_SEND_WAIT_MS
                while (SystemClock.elapsedRealtime() < deadline && !stopFlag.get()) {
                    if (tapSmsSendButton(smsPkgs)) {
                        return "${candidate.displayName} kişisine SMS gönderildi!"
                    }
                    sleepInterruptible(250L)
                }
                "${candidate.displayName} SMS ekranı açıldı; gönder butonuna basabilirsin."
            } else {
                "${candidate.displayName} SMS ekranı açıldı."
            }
        } catch (_: Exception) {
            "⚠ SMS uygulaması açılamadı."
        }
    }

    private fun tapSmsSendButton(smsPackages: Set<String>): Boolean {
        val root = getActiveAppRootNode() ?: return false
        val rootPkg = root.packageName?.toString().orEmpty()
        if (rootPkg !in smsPackages) return false
        val btn = findNodeRecursive(root) { node ->
            val nodePkg = node.packageName?.toString().orEmpty()
            if (nodePkg !in smsPackages) return@findNodeRecursive false
            if (!node.isVisibleToUser || !node.isEnabled || node.isEditable) return@findNodeRecursive false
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

    private fun executePlaylistOrMusic(act: AgentAction, ozay: OzaySnapshot): String {
        val query = act.playlistName.ifBlank { act.query.ifBlank { act.text } }.trim()
        val preferredHint = act.platform.ifBlank { ozay.musicPlat }
        val matchedPlaylist = if (query.isNotBlank()) {
            OzayContextParser.findBestPlaylist(query, ozay.playlists, preferredHint)
        } else {
            null
        }

        val url = matchedPlaylist?.url?.takeIf { it.isNotBlank() }
            ?: act.url.takeIf { it.isNotBlank() }
        val rawPlat = act.platform.takeIf { it.isNotBlank() }
            ?: OzayContextParser.detectPlatformFromUrl(url.orEmpty()).takeIf { it.isNotBlank() }
            ?: matchedPlaylist?.platform?.takeIf { it.isNotBlank() }
            ?: ozay.musicPlat
        val plat = OzayContextParser.normalizeMusicPlatform(rawPlat)
        val platPkg = OzayContextParser.platformPackage(plat)
        val platDisplay = OzayContextParser.platformDisplayName(plat)
        val displayTitle = matchedPlaylist?.name?.takeIf { it.isNotBlank() } ?: query

        if (!url.isNullOrBlank()) {
            val normalizedUrl = if (
                url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true) ||
                url.startsWith("spotify:", ignoreCase = true)
            ) {
                url
            } else {
                "https://$url"
            }
            val uri = Uri.parse(normalizedUrl)
            val opened = tryStartPackageUri(platPkg, uri) || tryStartGenericUri(uri)
            return if (opened) {
                "♪ ${displayTitle.ifBlank { "Playlist" }} açıldı ($platDisplay)"
            } else {
                "⚠ Playlist bağlantısı açılamadı ($platDisplay)"
            }
        }

        if (displayTitle.isNotBlank()) {
            val ok = executeSearchInApp(plat, displayTitle, play = true)
            return if (ok) {
                "♪ $displayTitle açılıyor ($platDisplay)"
            } else {
                "⚠ $platDisplay açılamadı"
            }
        }

        return if (tryLaunchPackage(platPkg, blockIfForeground = false) || launchAppByName(plat)) {
            "♪ $platDisplay açıldı"
        } else {
            "⚠ $platDisplay uygulaması bulunamadı"
        }
    }

    private fun executeSearchInApp(app: String, query: String, play: Boolean): Boolean {
        val a = TurkishText.foldTrWords(app)
        val q = TurkishText.fixSpeechTypos(query.trim())
        if (q.isEmpty()) return launchAppByName(a)
        val enc = URLEncoder.encode(q, "UTF-8")
        return try {
            when {
                a.contains("ytmusic") || a.contains("youtube music") || a.contains("youtube muzik") || a.contains("yt music") || a.contains("yt muzik") -> {
                    val action = if (play) MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH else Intent.ACTION_SEARCH
                    val i = Intent(action).apply {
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
                    val action = if (play) MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH else Intent.ACTION_SEARCH
                    val i = Intent(action).apply {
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
                else -> launchAppByName(a)
            }
        } catch (_: Exception) {
            launchAppByName(a)
        }
    }

    private enum class AppLaunchResult { LAUNCHED, ALREADY_FOREGROUND, NOT_FOUND }

    private fun refreshInstalledAppsCache() {
        try {
            cachedInstalledApps = AppEcosystemKnowledge.scanInstalledApps(packageManager)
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

    private fun ensureScreenGuideWindow(): OpenskyOverlayView? {
        screenGuideView?.let { existing ->
            if (screenGuideAttached) return existing
        }
        val windowManager = wm ?: (getSystemService(WINDOW_SERVICE) as? WindowManager)?.also { wm = it }
            ?: return null
        val view = screenGuideView ?: OpenskyOverlayView(this).also {
            it.visibility = View.GONE
            screenGuideView = it
        }
        val overlayType = if (Settings.canDrawOverlays(this)) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        return try {
            windowManager.addView(view, params)
            screenGuideAttached = true
            view
        } catch (_: Exception) {
            screenGuideAttached = false
            null
        }
    }

    private fun hideScreenGuideOverlay(clearNumbers: Boolean = true) {
        if (clearNumbers) {
            activeNumberedElements = emptyList()
        }
        mainHandler.post {
            highlightAutoHideRunnable?.let { mainHandler.removeCallbacks(it) }
            highlightAutoHideRunnable = null
            val view = screenGuideView ?: return@post
            if (clearNumbers || !view.hasNumberedItems()) {
                view.clearAll()
                view.visibility = View.GONE
            } else {
                view.clearHighlightOnly()
            }
        }
    }

    private fun removeScreenGuideWindow() {
        activeNumberedElements = emptyList()
        val runCleanup = {
            highlightAutoHideRunnable?.let { mainHandler.removeCallbacks(it) }
            highlightAutoHideRunnable = null
            screenGuideView?.let { view ->
                view.clearAll()
                if (screenGuideAttached) {
                    try { wm?.removeView(view) } catch (_: Exception) {}
                }
            }
            screenGuideView = null
            screenGuideAttached = false
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCleanup()
        } else {
            mainHandler.post(runCleanup)
        }
    }

    private fun collectScreenElements(
        root: AccessibilityNodeInfo?,
        includeNonClickable: Boolean
    ): List<RawScreenElement> {
        if (root == null) return emptyList()
        val result = ArrayList<RawScreenElement>(64)
        val tmpRect = Rect()
        val maxNodes = 600
        val maxDepth = 40

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > maxDepth || result.size >= maxNodes) return
            try {
                if (!node.isVisibleToUser) return
                val isEnabled = node.isEnabled
                val isClickable = node.isClickable && isEnabled
                val text = node.text?.toString().orEmpty().trim()
                val desc = node.contentDescription?.toString().orEmpty().trim()
                val viewId = node.viewIdResourceName.orEmpty().trim()
                val className = node.className?.toString().orEmpty()
                val isImageButton = isEnabled && className.contains("ImageButton", ignoreCase = true)
                val isIconCandidate = isEnabled &&
                    ((UniversalSendFinder.isIconButtonClass(className) && desc.isNotEmpty()) ||
                        UniversalSendFinder.isSendResourceId(viewId))
                val includeNode = isClickable ||
                    isImageButton ||
                    isIconCandidate ||
                    (includeNonClickable && (text.isNotEmpty() || desc.isNotEmpty() || viewId.isNotEmpty()))
                if (includeNode) {
                    node.getBoundsInScreen(tmpRect)
                    if (tmpRect.width() > 4 && tmpRect.height() > 4) {
                        result.add(
                            RawScreenElement(
                                bounds = UiBounds(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom),
                                text = text,
                                contentDescription = desc,
                                viewId = viewId,
                                clickable = isClickable,
                                className = className,
                                editable = node.isEditable,
                                focused = node.isFocused,
                                enabled = isEnabled
                            )
                        )
                    }
                }
                val count = node.childCount
                for (i in 0 until count) {
                    if (result.size >= maxNodes) break
                    visit(node.getChild(i), depth + 1)
                }
            } catch (_: Exception) {}
        }

        visit(root, 0)
        return result
    }

    private fun findLiveClickableNearBounds(
        root: AccessibilityNodeInfo?,
        target: UiBounds
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        val tmpRect = Rect()
        var bestNode: AccessibilityNodeInfo? = null
        var bestDist = Int.MAX_VALUE
        var visited = 0

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || visited >= 600) return
            visited++
            try {
                if (!node.isVisibleToUser) return
                if (node.isClickable && node.isEnabled) {
                    node.getBoundsInScreen(tmpRect)
                    val dx = abs(tmpRect.centerX() - target.centerX)
                    val dy = abs(tmpRect.centerY() - target.centerY)
                    val dist = dx + dy
                    if (dx <= 28 && dy <= 28 && dist < bestDist) {
                        bestDist = dist
                        bestNode = node
                    }
                }
                for (i in 0 until node.childCount) {
                    visit(node.getChild(i), depth + 1)
                }
            } catch (_: Exception) {}
        }

        visit(root, 0)
        return bestNode
    }

    private fun performVerticalScroll(scrollDown: Boolean): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(100f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(200f)
        val x = w * 0.50f
        val startY = if (scrollDown) h * 0.74f else h * 0.28f
        val endY = if (scrollDown) h * 0.28f else h * 0.74f
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 280L)
        val dispatched = try {
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        } catch (_: Exception) {
            false
        }
        if (dispatched) return true

        val root = getActiveAppRootNode() ?: return false
        val scrollable = findNodeRecursive(root) { it.isVisibleToUser && it.isScrollable } ?: return false
        val action = if (scrollDown) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return try {
            scrollable.performAction(action)
        } catch (_: Exception) {
            false
        }
    }

    private fun executeShowNumberedButtons() {
        val root = getActiveAppRootNode()
        val dm = resources.displayMetrics
        val rawElements = collectScreenElements(root, includeNonClickable = false)
        val numbered = OpenskyScreenUtils.filterAndNumberClickableElements(
            candidates = rawElements,
            screenWidth = dm.widthPixels,
            screenHeight = dm.heightPixels
        )
        if (numbered.isEmpty()) {
            setStatus("⚠ Ekranda tıklanabilir öğe bulunamadı.", "#F59E0B")
            return
        }
        activeNumberedElements = numbered
        mainHandler.post {
            highlightAutoHideRunnable?.let { mainHandler.removeCallbacks(it) }
            highlightAutoHideRunnable = null
            val view = ensureScreenGuideWindow() ?: run {
                setStatus("⚠ Numaralandırma katmanı açılamadı.", "#F59E0B")
                return@post
            }
            view.showNumbers(numbered)
            view.visibility = View.VISIBLE
        }
        setStatus("✓ ${numbered.size} buton numaralandı (ör. '3'e bas')", "#34D399")
    }

    private fun executeTapNumberedButton(number: Int) {
        val items = activeNumberedElements
        if (items.isEmpty()) {
            setStatus("⚠ Önce 'numaraları göster' de.", "#F59E0B")
            return
        }
        val target = items.firstOrNull { it.number == number }
        if (target == null) {
            setStatus("⚠ $number numarası ekranda yok (1-${items.size}).", "#F59E0B")
            return
        }
        hideScreenGuideOverlay(clearNumbers = true)
        sleepInterruptible(60L)
        val liveNode = findLiveClickableNearBounds(getActiveAppRootNode(), target.bounds)
        val tapped = if (liveNode != null) {
            tapNodeOrBounds(liveNode)
        } else {
            performTap(target.bounds.centerX, target.bounds.centerY)
            true
        }
        val labelSuffix = target.label.takeIf { it.isNotBlank() }?.let { " (${it.take(24)})" }.orEmpty()
        setStatus(
            if (tapped) "✓ #$number$labelSuffix tıklandı" else "⚠ #$number tıklanamadı.",
            if (tapped) "#34D399" else "#F59E0B"
        )
    }

    private fun executeHighlightElement(query: String) {
        val root = getActiveAppRootNode()
        val (physW, physH) = getPhysicalScreenDimensions()
        val sendMatchBounds: UiBounds? = if (OpenskyScreenUtils.isSendQuery(query)) {
            findSendButton(root, physW, physH)?.let { sendNode ->
                val r = Rect()
                sendNode.getBoundsInScreen(r)
                if (r.width() > 4 && r.height() > 4) {
                    UiBounds(r.left, r.top, r.right, r.bottom)
                } else null
            }
        } else null

        val targetBounds: UiBounds
        val displayLabel: String
        if (sendMatchBounds != null) {
            targetBounds = sendMatchBounds
            displayLabel = "Gönder"
        } else {
            val dm = resources.displayMetrics
            val elements = collectScreenElements(root, includeNonClickable = true)
            val match = OpenskyScreenUtils.findBestHighlightMatch(
                query = query,
                candidates = elements,
                screenWidth = dm.widthPixels,
                screenHeight = dm.heightPixels
            )
            if (match == null) {
                setStatus("⚠ Ekranda '$query' bulunamadı.", "#F59E0B")
                return
            }
            targetBounds = match.element.bounds
            displayLabel = match.label.ifBlank { query }
        }

        mainHandler.post {
            highlightAutoHideRunnable?.let { mainHandler.removeCallbacks(it) }
            val view = ensureScreenGuideWindow() ?: run {
                setStatus("⚠ İşaretleme katmanı açılamadı.", "#F59E0B")
                return@post
            }
            view.showHighlight(targetBounds, displayLabel)
            view.visibility = View.VISIBLE
            val hideRunnable = Runnable {
                highlightAutoHideRunnable = null
                val curView = screenGuideView ?: return@Runnable
                if (activeNumberedElements.isNotEmpty() && curView.hasNumberedItems()) {
                    curView.clearHighlightOnly()
                } else {
                    curView.clearAll()
                    curView.visibility = View.GONE
                }
            }
            highlightAutoHideRunnable = hideRunnable
            mainHandler.postDelayed(hideRunnable, OpenskyScreenUtils.HIGHLIGHT_DURATION_MS)
        }
        setStatus("✦ '$displayLabel' işaretlendi (3 sn)", "#34D399")
    }

    private fun tryInstantLocalCommand(goal: String): Boolean {
        val cmd = LocalCommandParser.parse(
            rawInput = goal,
            hasActiveNumberOverlay = activeNumberedElements.isNotEmpty()
        ) ?: return false
        return when (cmd) {
            LocalCommand.StopCancel -> {
                stopTask()
                hideScreenGuideOverlay(clearNumbers = true)
                true
            }
            LocalCommand.ScrollDown -> {
                val ok = performVerticalScroll(scrollDown = true)
                setStatus(
                    if (ok) "↓ Aşağı kaydırıldı" else "⚠ Aşağı kaydırılamadı.",
                    if (ok) "#34D399" else "#F59E0B"
                )
                true
            }
            LocalCommand.ScrollUp -> {
                val ok = performVerticalScroll(scrollDown = false)
                setStatus(
                    if (ok) "↑ Yukarı kaydırıldı" else "⚠ Yukarı kaydırılamadı.",
                    if (ok) "#34D399" else "#F59E0B"
                )
                true
            }
            LocalCommand.GoBack -> {
                val ok = performGlobalAction(GLOBAL_ACTION_BACK)
                setStatus(if (ok) "← Geri gidildi" else "⚠ Geri gidilemedi.", if (ok) "#34D399" else "#F59E0B")
                true
            }
            LocalCommand.GoHome -> {
                hideScreenGuideOverlay(clearNumbers = true)
                val ok = performGlobalAction(GLOBAL_ACTION_HOME)
                setStatus(if (ok) "⌂ Ana ekrana dönüldü" else "⚠ Ana ekrana dönülemedi.", if (ok) "#34D399" else "#F59E0B")
                true
            }
            LocalCommand.OpenRecents -> {
                hideScreenGuideOverlay(clearNumbers = true)
                val ok = performGlobalAction(GLOBAL_ACTION_RECENTS)
                setStatus(if (ok) "▢ Son uygulamalar açıldı" else "⚠ Son uygulamalar açılamadı.", if (ok) "#34D399" else "#F59E0B")
                true
            }
            LocalCommand.OpenNotifications -> {
                val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                setStatus(if (ok) "🔔 Bildirimler açıldı" else "⚠ Bildirimler açılamadı.", if (ok) "#34D399" else "#F59E0B")
                true
            }
            LocalCommand.VolumeUp -> {
                showActionOutcome(executeSetVolume("media", "up", -1), speakOnSuccess = false)
                true
            }
            LocalCommand.VolumeDown -> {
                showActionOutcome(executeSetVolume("media", "down", -1), speakOnSuccess = false)
                true
            }
            LocalCommand.VolumeMute -> {
                showActionOutcome(executeSetVolume("media", "mute", 0), speakOnSuccess = false)
                true
            }
            is LocalCommand.Flashlight -> {
                showActionOutcome(executeToggleFlashlight(if (cmd.turnOn) "on" else "off"))
                true
            }
            LocalCommand.TakeScreenshot -> {
                val ok = takeAndSaveScreenshot()
                setStatus(
                    if (ok) "✓ Ekran görüntüsü kaydedildi" else "⚠ Ekran görüntüsü alınamadı.",
                    if (ok) "#34D399" else "#F59E0B"
                )
                true
            }
            LocalCommand.ShowNumbers -> {
                executeShowNumberedButtons()
                true
            }
            LocalCommand.HideNumbers -> {
                hideScreenGuideOverlay(clearNumbers = true)
                setStatus("✓ Numaralar gizlendi", "#34D399")
                true
            }
            is LocalCommand.TapNumber -> {
                executeTapNumberedButton(cmd.number)
                true
            }
            is LocalCommand.HighlightTarget -> {
                executeHighlightElement(cmd.query)
                true
            }
            LocalCommand.PressSend -> {
                hideScreenGuideOverlay(clearNumbers = true)
                val (screenW, screenH) = getPhysicalScreenDimensions()
                val activeRoot = getActiveAppRootNode()
                val sendNode = findSendButton(activeRoot, screenW, screenH)
                if (sendNode != null) {
                    val clicked = clickNodeOrGesture(sendNode, screenW, screenH)
                    setStatus(
                        if (clicked) "✓ Gönder butonuna basıldı" else "⚠ Gönder butonuna basılamadı.",
                        if (clicked) "#34D399" else "#F59E0B"
                    )
                } else {
                    val fallbackPt = findSendFallbackPoint(activeRoot, screenW, screenH)
                    if (fallbackPt != null) {
                        val tapped = dispatchTapAndWait(fallbackPt.first, fallbackPt.second)
                        setStatus(
                            if (tapped) "✓ Gönder butonuna basıldı" else "⚠ Gönder butonuna basılamadı.",
                            if (tapped) "#34D399" else "#F59E0B"
                        )
                    } else {
                        setStatus("⚠ Ekranda Gönder butonu bulunamadı.", "#F59E0B")
                    }
                }
                true
            }
            is LocalCommand.OpenApp -> {
                when (launchAppByNameWithStatus(cmd.appName)) {
                    AppLaunchResult.LAUNCHED -> {
                        setStatus("✓ ${cmd.appName} açıldı", "#34D399")
                        speak("${cmd.appName} açıldı.")
                        true
                    }
                    AppLaunchResult.ALREADY_FOREGROUND -> {
                        setStatus("✓ Zaten ${cmd.appName} içindesin", "#34D399")
                        true
                    }
                    AppLaunchResult.NOT_FOUND -> false
                }
            }
        }
    }

    private fun getActiveAppRootNode(): AccessibilityNodeInfo? {
        try {
            val appWindows = windows?.filter {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    it.root != null &&
                    it.root?.packageName?.toString() != packageName
            }.orEmpty()
            val focusedWa = appWindows.firstOrNull {
                (it.isFocused || it.isActive) && it.root?.packageName?.toString().orEmpty() in WHATSAPP_PACKAGES
            }
            if (focusedWa?.root != null) return focusedWa.root
            val focused = appWindows.firstOrNull { it.isFocused || it.isActive }
            if (focused?.root != null) return focused.root
            val top = appWindows.maxByOrNull { it.layer }
            if (top?.root != null) return top.root
        } catch (_: Exception) {}
        return try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        }
    }

    private fun setOverlayVisibilitySync(visible: Boolean) {
        val v = overlayView ?: return
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                val shouldShow = OrbLayoutHelper.shouldShowOrbForOrientation(isLandscape, overlayWantedByUser)
                v.visibility = when {
                    visible && shouldShow -> View.VISIBLE
                    visible -> View.GONE
                    shouldShow -> View.INVISIBLE
                    else -> View.GONE
                }
            } catch (_: Exception) {}
            latch.countDown()
        }
        try { latch.await(150L, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
    }

    private fun sleepInterruptible(ms: Long) {
        val end = SystemClock.elapsedRealtime() + ms
        while (!stopFlag.get() && SystemClock.elapsedRealtime() < end) {
            val slice = (end - SystemClock.elapsedRealtime()).coerceIn(1L, 80L)
            try { Thread.sleep(slice) } catch (_: InterruptedException) { break }
        }
    }

    private fun takeAndSaveScreenshot(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val wasVisible = overlayView?.visibility == View.VISIBLE
        if (wasVisible) {
            setOverlayVisibilitySync(false)
            sleepInterruptible(80L)
        }
        return try {
            val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            sleepInterruptible(260L)
            ok
        } catch (_: Exception) {
            false
        } finally {
            if (wasVisible) setOverlayVisibilitySync(true)
        }
    }

    private fun showActionOutcome(res: String, speakOnSuccess: Boolean = true) {
        val isWarn = res.startsWith("⚠")
        val text = if (isWarn || res.startsWith("✓") || res.startsWith("♪")) res else "✓ $res"
        setStatus(text, if (isWarn) "#F59E0B" else "#34D399")
        if (speakOnSuccess && !isWarn) speak(res)
    }

    private fun executeSetVolume(streamName: String, mode: String, level: Int): String {
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return "⚠ Ses yöneticisi kullanılamıyor."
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
            "⚠ Rahatsız Etme izni nedeniyle $label sesi değiştirilemedi."
        } catch (e: Exception) {
            "⚠ Ses ayarlanamadı: ${e.message?.take(40)}"
        }
    }

    private fun executeToggleFlashlight(state: String): String {
        val cm = cameraManager ?: (getSystemService(CAMERA_SERVICE) as? CameraManager)?.also {
            cameraManager = it
        } ?: return "⚠ Kamera servisi bulunamadı."
        val camId = rearFlashCameraId ?: return "⚠ Bu cihazda el feneri bulunamadı."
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
            "⚠ El feneri kontrol edilemedi (kamera kullanımda olabilir)."
        }
    }

    private fun executeSetAlarm(hour: Int, minute: Int, label: String): String {
        if (hour !in 0..23 || minute !in 0..59) {
            return "⚠ Geçerli bir alarm saati (0-23 saat, 0-59 dakika) belirtilmedi."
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
            "⚠ Alarm uygulaması açılamadı."
        }
    }

    private fun executeSetTimer(seconds: Int, label: String): String {
        if (seconds <= 0) {
            return "⚠ Geçerli bir sayaç süresi belirtilmedi."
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
            "⚠ Sayaç açılamadı."
        }
    }

    private fun executeRoutedAction(
        act: AgentAction,
        cleanGoal: String,
        ozay: OzaySnapshot,
        modelSession: ModelChainSession,
        allowAskUser: Boolean
    ) {
        if (stopFlag.get()) return
        when (act.action) {
            "call_contact" -> {
                val target = act.contact.ifBlank { act.query }.trim()
                when (val res = executeCallContact(target)) {
                    "CANCELLED" -> setStatus("✕ İşlem iptal edildi", "#F59E0B")
                    "PERMISSION_REQUIRED" -> setStatus("⚠ Rehber izni gerekli — izin penceresini onayla.", "#F59E0B")
                    "NOT_FOUND" -> setStatus("⚠ '$target' rehberde veya Özay kişilerinde bulunamadı.", "#F59E0B")
                    else -> showActionOutcome(res)
                }
            }
            "whatsapp_send" -> {
                val target = act.contact.ifBlank { act.query }.trim()
                when (val res = executeWhatsAppSend(target, act.text)) {
                    "CANCELLED" -> setStatus("✕ İşlem iptal edildi", "#F59E0B")
                    "PERMISSION_REQUIRED" -> setStatus("⚠ Rehber izni gerekli — izin penceresini onayla.", "#F59E0B")
                    "NOT_FOUND" -> setStatus("⚠ '$target' rehberde veya Özay kişilerinde bulunamadı.", "#F59E0B")
                    else -> showActionOutcome(res)
                }
            }
            "sms_send" -> {
                val target = act.contact.ifBlank { act.query }.trim()
                when (val res = executeSmsSend(target, act.text)) {
                    "CANCELLED" -> setStatus("✕ İşlem iptal edildi", "#F59E0B")
                    "PERMISSION_REQUIRED" -> setStatus("⚠ Rehber izni gerekli — izin penceresini onayla.", "#F59E0B")
                    "NOT_FOUND" -> setStatus("⚠ '$target' rehberde veya Özay kişilerinde bulunamadı.", "#F59E0B")
                    else -> showActionOutcome(res)
                }
            }
            "open_playlist", "play_music" -> {
                showActionOutcome(executePlaylistOrMusic(act, ozay))
            }
            "answer_from_ozay" -> {
                val answerText = act.answer.ifBlank { act.reply }.ifBlank { "Özay'da bu bilgiye ulaşılamadı." }
                setStatus(answerText, "#34D399")
                speak(answerText)
            }
            "open_app" -> {
                val appName = act.app.trim()
                if (appName.isEmpty()) {
                    setStatus("⚠ Uygulama adı belirtilmedi.", "#F59E0B")
                    return
                }
                when (launchAppByNameWithStatus(appName)) {
                    AppLaunchResult.LAUNCHED -> {
                        setStatus("✓ $appName açıldı", "#34D399")
                        speak("$appName açıldı.")
                    }
                    AppLaunchResult.ALREADY_FOREGROUND -> {
                        setStatus("✓ Zaten $appName içindesin", "#34D399")
                    }
                    AppLaunchResult.NOT_FOUND -> {
                        setStatus("⚠ '$appName' uygulaması bulunamadı.", "#F59E0B")
                    }
                }
            }
            "set_alarm" -> showActionOutcome(executeSetAlarm(act.hour, act.minute, act.label))
            "set_timer" -> showActionOutcome(executeSetTimer(act.seconds, act.label))
            "toggle_flashlight" -> showActionOutcome(executeToggleFlashlight(act.state))
            "set_volume" -> showActionOutcome(executeSetVolume(act.stream, act.mode, act.level))
            "save_screenshot", "capture_shot" -> {
                val ok = takeAndSaveScreenshot()
                setStatus(
                    if (ok) "✓ Ekran görüntüsü kaydedildi" else "⚠ Ekran görüntüsü alınamadı.",
                    if (ok) "#34D399" else "#F59E0B"
                )
            }
            "ask_user" -> {
                val question = act.question.ifBlank { act.reply }.ifBlank { "Biraz daha detay verir misin?" }
                if (!allowAskUser) {
                    setStatus(question, "#FBBF24")
                    return
                }
                val reply = requestUserInput(question, timeoutSeconds = 90L)
                if (reply == null) {
                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                    return
                }
                val combinedGoal = "$cleanGoal ($reply)"
                setStatus("Düşünüyorum...", "#A78BFA")
                val refreshedOzay = OzayContextStore.loadSnapshot(this)
                val nextAct = GeminiAgentClient.routeIntent(
                    ctx = this,
                    goal = combinedGoal,
                    ozayContext = refreshedOzay,
                    installedAppNames = cachedInstalledApps.map { it.displayName },
                    modelSession = modelSession,
                    shouldAbort = { stopFlag.get() },
                    onModelSwitch = null,
                    onRetryStatus = null
                )
                executeRoutedAction(nextAct, combinedGoal, refreshedOzay, modelSession, allowAskUser = false)
            }
            else -> {
                setStatus(
                    "Bu komut için kısa bir hedef yaz (arama, mesaj, playlist, Özay bilgisi, alarm vb.).",
                    "#FBBF24"
                )
            }
        }
    }

    private fun runGoal(goal: String) {
        if (running.getAndSet(true)) return
        stopFlag.set(false)
        setRunningUi(true)

        worker.execute {
            val modelSession = GeminiAgentClient.createModelChainSession(this)
            try {
                val cleanGoal = TurkishText.fixSpeechTypos(TurkishText.resolveSelfCorrection(goal))
                if (cleanGoal != goal) {
                    setStatus(if (cleanGoal.length > 140) "⚡ …${cleanGoal.takeLast(130)}" else "⚡ $cleanGoal", "#38BDF8")
                }
                if (tryInstantLocalCommand(cleanGoal)) return@execute

                val ozay = OzayContextStore.loadSnapshot(this)
                if (cachedInstalledApps.isEmpty()) refreshInstalledAppsCache()

                setStatus("Düşünüyorum...", "#A78BFA")
                val act = GeminiAgentClient.routeIntent(
                    ctx = this,
                    goal = cleanGoal,
                    ozayContext = ozay,
                    installedAppNames = cachedInstalledApps.map { it.displayName },
                    modelSession = modelSession,
                    shouldAbort = { stopFlag.get() },
                    onModelSwitch = null,
                    onRetryStatus = null
                )
                executeRoutedAction(act, cleanGoal, ozay, modelSession, allowAskUser = true)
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
                voiceBuffer.clear()
                pendingPartialChunk = ""
                running.set(false)
                setRunningUi(false)
            }
        }
    }
}
