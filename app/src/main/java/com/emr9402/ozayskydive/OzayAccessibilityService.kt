package com.emr9402.ozayskydive

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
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
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

class OzayAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: OzayAccessibilityService? = null

        private const val CONFIRM_TIMEOUT_SECONDS = 45L
        private const val CONFIRM_VOICE_TIMEOUT_MS = 7000L
        private const val VOICE_SILENCE_COMMIT_MS = 2400L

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

        private val MULTI_STEP_KEYWORDS_REGEX = Regex(
            "(?<!\\p{L})(?:ve|ara|yaz|çal|cal|gönder|gonder|mesaj|izle|dinle|bul)(?!\\p{L})",
            RegexOption.IGNORE_CASE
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
    private var inputRow: LinearLayout? = null
    private var etOverlayCmd: EditText? = null
    private var isExpanded = false
    private var isInputOpen = false

    @Volatile
    private var activeConfirmLatch: CountDownLatch? = null
    @Volatile
    private var activeConfirmCancel: (() -> Unit)? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var cachedApps: List<Pair<String, String>> = emptyList()
    private val listeningSession = AtomicBoolean(false)
    private val voiceBuffer = StringBuilder()
    private var commitRunnable: Runnable? = null
    @Volatile
    private var lastSpeechActivityAtMs = 0L

    private val confirmVoiceActive = AtomicBoolean(false)
    private var confirmVoiceStartRunnable: Runnable? = null
    private var confirmVoiceTimeoutRunnable: Runnable? = null
    @Volatile
    private var confirmVoiceDeadlineMs = 0L

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("tr", "TR")
                tts?.setSpeechRate(1.12f)
            }
        }
        worker.execute { refreshInstalledAppsCache() }
        if (Settings.canDrawOverlays(this)) {
            showOverlay()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        stopTask()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTask()
        hideOverlay()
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

    fun runExternalGoal(goal: String) {
        mainHandler.post {
            if (overlayView == null && Settings.canDrawOverlays(this)) showOverlay()
            expandPill(true)
            setStatus("⚡ $goal", "#38BDF8")
            runGoal(goal)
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
            text = "Özay Skydive v3.0 Hazır"
            setTextColor(Color.parseColor("#E8F6FF"))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            maxWidth = dp(245)
            maxLines = 3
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
            setStatus(if (next) "Tam Görsel Mod" else "Turbo Hibrit Mod", "#8AD8FF")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(32)).apply { marginStart = dp(6) }
            setPadding(0, 0, 0, 0)
        }
        btnVision = visionBtn

        val stop = makeChip("⏹", "#451A22", "#FCA5A5") {
            stopTask()
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(32)).apply { marginStart = dp(6) }
            setPadding(0, 0, 0, 0)
        }
        btnStop = stop

        btnRow.addView(mic)
        btnRow.addView(typeBtn)
        btnRow.addView(visionBtn)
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
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF080C15"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#448AD8FF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(195), dp(36))
        }
        etOverlayCmd = et

        val sendCmd = {
            val txt = et.text.toString().trim()
            if (txt.isNotEmpty()) {
                et.text.clear()
                closeInputMode()
                setStatus("⚡ $txt", "#38BDF8")
                runGoal(txt)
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
            isInputOpen = true
            inputRow?.visibility = View.VISIBLE
            setOverlayFocusable(true)
            etOverlayCmd?.requestFocus()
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

    fun hideOverlay() {
        cancelPendingConfirm()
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
            btnStop?.visibility = if (isRunning) View.VISIBLE else View.GONE
            btnMic?.text = if (isRunning) "⚡ Çalışıyor" else "🎤 Konuş"
        }
    }

    private fun speak(msg: String) {
        if (msg.isNotBlank() && GeminiAgentClient.isTtsEnabled(this)) {
            tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "ozay_utt")
        }
    }

    private fun showTapRipple(x: Int, y: Int) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(this)) return@post
            val size = dp(38)
            val ring = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#4438BDF8"))
                    setStroke(dp(2), Color.parseColor("#FF8AD8FF"))
                }
            }
            val rp = WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = (x - size / 2).coerceAtLeast(0)
                this.y = (y - size / 2).coerceAtLeast(0)
            }
            try {
                wm?.addView(ring, rp)
                ring.animate().scaleX(1.6f).scaleY(1.6f).alpha(0f).setDuration(320).withEndAction {
                    try { wm?.removeView(ring) } catch (_: Exception) {}
                }.start()
            } catch (_: Exception) {}
        }
    }

    fun stopTask() {
        stopFlag.set(true)
        running.set(false)
        listeningSession.set(false)
        cancelPendingConfirm()
        commitRunnable?.let { mainHandler.removeCallbacks(it) }
        commitRunnable = null
        voiceBuffer.clear()
        setRunningUi(false)
        mainHandler.post { speechRecognizer?.cancel() }
        setStatus("Durduruldu", "#F59E0B")
    }

    private fun startVoiceCommand() {
        if (running.get()) {
            stopTask()
            return
        }
        if (listeningSession.get()) {
            if (voiceBuffer.isNotBlank()) commitVoiceBuffer() else stopTask()
            return
        }
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                setStatus("Ses tanıma yok", "#EF4444")
                return@post
            }
            voiceBuffer.clear()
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
            val resolved = TurkishText.resolveSelfCorrection(voiceBuffer.toString().trim())
            val cmd = TurkishText.fixSpeechTypos(resolved)
            voiceBuffer.clear()
            if (cmd.isNotEmpty()) {
                setStatus("⚡ $cmd", "#38BDF8")
                runGoal(cmd)
            } else {
                btnStop?.visibility = View.GONE
                setStatus("Özay Skydive v3.0 Hazır", "#34D399")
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
                        setStatus(if (cur.isEmpty()) "🎤 Dinliyorum..." else "🎤 $cur ...", "#34D399")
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
                            lastSpeechActivityAtMs = SystemClock.elapsedRealtime()
                            commitRunnable?.let { mainHandler.removeCallbacks(it) }
                            val preview = TurkishText.fixSpeechTypos((voiceBuffer.toString().trim() + " " + partial).trim())
                            setStatus("🎤 $preview", "#34D399")
                        }
                    }
                    override fun onError(error: Int) {
                        if (!listeningSession.get()) return
                        when (error) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                listeningSession.set(false)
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
                                if (voiceBuffer.isNotBlank()) {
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
                                if (voiceBuffer.isNotBlank()) {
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
                            lastSpeechActivityAtMs = SystemClock.elapsedRealtime()
                            if (voiceBuffer.isNotEmpty()) voiceBuffer.append(" ")
                            voiceBuffer.append(TurkishText.fixSpeechTypos(chunk))
                            setStatus("🎤 ${voiceBuffer.toString().trim()} · devam edebilirsin", "#34D399")
                            scheduleVoiceCommit(VOICE_SILENCE_COMMIT_MS)
                            mainHandler.postDelayed({
                                if (listeningSession.get()) listenNextChunk()
                            }, 160L)
                        } else if (voiceBuffer.isNotBlank()) {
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
            matchedChatTitle = scrollAndFindAndTap(contactQuery, "up", 5)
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

    private fun scrollAndFindAndTap(targetText: String, direction: String = "up", maxScrolls: Int = 5): String? {
        val targetCompact = TurkishText.foldTrCompact(targetText)
        if (targetCompact.length < 2) return null

        for (attempt in 0..maxScrolls) {
            if (stopFlag.get()) return null
            val root = getActiveAppRootNode() ?: return null
            var matchedRect: Rect? = null
            var matchedLabel: String? = null

            fun searchNode(node: AccessibilityNodeInfo?) {
                if (node == null || matchedRect != null) return
                if (node.packageName?.toString() == packageName) return
                if (node.isEditable) return
                val rawT = node.text?.toString()?.trim().orEmpty()
                val rawD = node.contentDescription?.toString()?.trim().orEmpty()
                val hitT = rawT.isNotEmpty() && ContactMatcher.matchesUiLabelSafely(targetText, rawT)
                val hitD = !hitT && rawD.isNotEmpty() && ContactMatcher.matchesUiLabelSafely(targetText, rawD)
                if (hitT || hitD) {
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    if (r.width() > 8 && r.height() > 8) {
                        matchedRect = r
                        matchedLabel = if (hitT) rawT else rawD
                        return
                    }
                }
                for (i in 0 until node.childCount) {
                    searchNode(node.getChild(i))
                }
            }
            searchNode(root)
            if (matchedRect != null) {
                performTap(matchedRect!!.centerX(), matchedRect!!.centerY())
                return matchedLabel ?: targetText
            }
            if (attempt < maxScrolls) {
                performSwipe(direction)
                Thread.sleep(520L)
            }
        }
        return null
    }

    private fun refreshInstalledAppsCache() {
        try {
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(mainIntent, 0)
            cachedApps = resolved.mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                val lbl = TurkishText.foldTrWords(ri.loadLabel(pm)?.toString().orEmpty())
                if (lbl.isEmpty()) null else Pair(lbl, pkg)
            }
        } catch (_: Exception) {}
    }

    private fun tryLaunchPackage(pkg: String): Boolean {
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

    private fun launchSingleAppCandidate(rawQuery: String): Boolean {
        val qTrim = rawQuery.trim()
        if (qTrim.isEmpty()) return false
        if (qTrim.contains(".") && !qTrim.contains(" ") && tryLaunchPackage(qTrim.lowercase(Locale.ROOT))) {
            return true
        }
        val q = TurkishText.foldTrWords(qTrim)
        if (q.isEmpty()) return false

        APP_ALIASES[q]?.forEach { pkg ->
            if (tryLaunchPackage(pkg)) return true
        }

        if (q == "kamera") {
            try {
                startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: Exception) {}
        }

        if (cachedApps.isEmpty()) refreshInstalledAppsCache()
        val apps = cachedApps
        val exact = apps.firstOrNull { it.first == q }
        if (exact != null && tryLaunchPackage(exact.second)) return true

        val qTokens = q.split(" ").filter { it.isNotEmpty() }
        val wholeWordOrPrefix = apps.firstOrNull { (label, _) ->
            val lTokens = label.split(" ").filter { it.isNotEmpty() }
            if (qTokens.size == 1) {
                val qt = qTokens[0]
                lTokens.any { it == qt } || (qt.length >= 3 && lTokens.any { it.startsWith(qt) })
            } else {
                qTokens.all { qt -> lTokens.any { it == qt || (qt.length >= 3 && it.startsWith(qt)) } }
            }
        }
        if (wholeWordOrPrefix != null && tryLaunchPackage(wholeWordOrPrefix.second)) return true

        if (q.length >= 3) {
            val forwardContains = apps.firstOrNull { it.first.contains(q) }
            if (forwardContains != null && tryLaunchPackage(forwardContains.second)) return true
        }
        return false
    }

    private fun launchAppByName(nameOrPkg: String): Boolean {
        val fixed = TurkishText.fixSpeechTypos(nameOrPkg.trim())
        if (launchSingleAppCandidate(fixed)) return true
        val stripped = TurkishText.stripTurkishAccusative(fixed)
        if (stripped != fixed && launchSingleAppCandidate(stripped)) return true
        return false
    }

    private fun tryInstantLocalCommand(goal: String): Boolean {
        val g = TurkishText.foldTrWords(TurkishText.resolveSelfCorrection(goal))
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
            Regex("^(.+?)\\s+(?:ac|uygulamasini ac)$").matches(g) &&
                !MULTI_STEP_KEYWORDS_REGEX.containsMatchIn(g) -> {
                val appName = g
                    .replace(Regex("\\s+uygulamasini\\s+ac$"), "")
                    .replace(Regex("\\s+ac$"), "")
                    .trim()
                if (launchAppByName(appName)) {
                    setStatus("✓ $appName açıldı", "#34D399")
                    speak("$appName açıldı.")
                    true
                } else false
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

    private fun collectUiSummary(): Pair<String, Int> {
        val root = getActiveAppRootNode() ?: return Pair("Aktif pencere okunamadı.", 0)
        val pkg = root.packageName?.toString().orEmpty()
        val out = StringBuilder()
        val dm = resources.displayMetrics
        val sw = dm.widthPixels
        val sh = dm.heightPixels
        val seen = HashSet<String>()
        var count = 0

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || count >= 75) return
            if (node.packageName?.toString() == packageName && pkg != packageName) return
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val resId = node.viewIdResourceName?.substringAfterLast("/")?.take(22).orEmpty()
            val clickable = node.isClickable || node.isEditable || node.isCheckable
            if (txt.isNotEmpty() || desc.isNotEmpty() || clickable) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 8 && r.height() > 8 && r.bottom > 0 && r.top < sh && r.right > 0 && r.left < sw) {
                    val cx = r.centerX().coerceIn(1, sw - 1)
                    val cy = r.centerY().coerceIn(1, sh - 1)
                    val label = if (txt.isNotEmpty()) txt else desc
                    if (label.isNotEmpty() || node.isEditable || resId.isNotEmpty()) {
                        val key = "${cx / 18}_${cy / 18}_${label.take(16)}_${resId.take(12)}"
                        if (seen.add(key)) {
                            out.append("[").append(cx).append(",").append(cy)
                            val flags = mutableListOf<String>()
                            if (node.isEditable) flags.add("edit")
                            if (node.isClickable) flags.add("click")
                            if (node.isScrollable) flags.add("scroll")
                            if (resId.isNotEmpty()) flags.add("id=$resId")
                            if (flags.isNotEmpty()) out.append("|").append(flags.joinToString(","))
                            out.append("] ").append(label.replace("\n", " ").take(45)).append(" ; ")
                            count++
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i))
            }
        }
        walk(root)
        val summary = out.toString().ifEmpty { "Ekranda okunabilir öğe yok." }
        return Pair(summary, count)
    }

    private fun captureScreenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val latch = CountDownLatch(1)
        var result: String? = null
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hw = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                            screenshot.hardwareBuffer.close()
                            if (hw != null) {
                                val sw = hw.copy(Bitmap.Config.ARGB_8888, false)
                                hw.recycle()
                                val targetW = 384
                                val targetH = (sw.height * targetW.toFloat() / sw.width).toInt().coerceAtLeast(100)
                                val scaled = Bitmap.createScaledBitmap(sw, targetW, targetH, true)
                                sw.recycle()
                                val bos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 55, bos)
                                scaled.recycle()
                                result = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                            }
                        } catch (_: Exception) {}
                        latch.countDown()
                    }
                    override fun onFailure(errorCode: Int) {
                        latch.countDown()
                    }
                }
            )
            latch.await(1800L, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {}
        return result
    }

    private fun performTap(x: Int, y: Int, durationMs: Long = 55L) {
        showTapRipple(x, y)
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performSwipe(dir: String) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val (x1, y1, x2, y2) = when (dir.lowercase(Locale.ROOT)) {
            "up" -> listOf(w * 0.5f, h * 0.74f, w * 0.5f, h * 0.24f)
            "down" -> listOf(w * 0.5f, h * 0.26f, w * 0.5f, h * 0.76f)
            "left" -> listOf(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
            else -> listOf(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
        }
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 210L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performTypeOnNode(target: AccessibilityNodeInfo, text: String, submit: Boolean): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            try {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ozay", text))
                ok = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            } catch (_: Exception) {}
        }
        if (submit) {
            Thread.sleep(160L)
            pressEnterOnFocused()
        }
        return ok
    }

    private fun performType(text: String, submit: Boolean = false) {
        val root = getActiveAppRootNode() ?: return
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root) ?: return
        performTypeOnNode(target, text, submit)
    }

    private fun pressEnterOnFocused() {
        val root = getActiveAppRootNode() ?: return
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
        var sent = false
        if (target != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sent = target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        if (!sent) {
            val actionBtn = findNodeRecursive(root) { node ->
                if (node.packageName?.toString() == packageName) return@findNodeRecursive false
                if (!node.isClickable && node.contentDescription == null) return@findNodeRecursive false
                val d = TurkishText.foldTrWords(node.contentDescription?.toString().orEmpty())
                val t = TurkishText.foldTrWords(node.text?.toString().orEmpty())
                d == "ara" || d == "search" || d == "gonder" || d == "send" ||
                    t == "ara" || t == "search" || t == "gonder" || t == "send"
            }
            if (actionBtn != null) {
                tapNodeOrBounds(actionBtn)
            }
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.packageName?.toString() == packageName) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun runGoal(goal: String) {
        if (running.getAndSet(true)) return
        stopFlag.set(false)
        setRunningUi(true)

        worker.execute {
            val history = mutableListOf<String>()
            var forceVisionNext = false
            var lastUiSig = ""
            try {
                val cleanGoal = TurkishText.fixSpeechTypos(TurkishText.resolveSelfCorrection(goal))
                if (cleanGoal != goal) setStatus("⚡ $cleanGoal", "#38BDF8")
                if (tryInstantLocalCommand(cleanGoal)) return@execute

                val dm = resources.displayMetrics
                val alwaysVision = GeminiAgentClient.isAlwaysVision(this)

                for (step in 1..12) {
                    if (stopFlag.get()) break
                    val (ui, nodeCount) = collectUiSummary()
                    val pkg = getActiveAppRootNode()?.packageName?.toString() ?: "bilinmiyor"
                    val screenInfo = "${dm.widthPixels}x${dm.heightPixels} paket=$pkg"
                    val uiSig = "${pkg}_${nodeCount}_${ui.hashCode()}"
                    val stuck = step > 1 && uiSig == lastUiSig
                    lastUiSig = uiSig

                    val needShot = alwaysVision || forceVisionNext || nodeCount < 6 || stuck
                    forceVisionNext = false

                    setStatus(if (needShot) "👁 $step/12 · Görsel analiz..." else "⚡ $step/12 · Düşünüyor...", "#A78BFA")
                    val shot = if (needShot) captureScreenshotBase64() else null
                    val act = GeminiAgentClient.requestNextAction(this, cleanGoal, screenInfo, ui, history, shot)

                    if (act.needVision) {
                        forceVisionNext = true
                        history.add("Adım $step: görsel istendi")
                        continue
                    }

                    if (act.speak.isNotBlank() && act.action != "whatsapp_send" && act.action != "call_contact") {
                        setStatus("✦ ${act.speak}", "#38BDF8")
                    }

                    when (act.action) {
                        "whatsapp_send" -> {
                            val res = executeWhatsAppSend(act.contact.ifBlank { act.query }, act.text, act.autoSend)
                            when (res) {
                                "CANCELLED" -> {
                                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                    break
                                }
                                "NOT_FOUND_IN_WA" -> {
                                    history.add("Adım $step: whatsapp_send(${act.contact}) listede bulunamadı, arama çubuğuyla ara")
                                    Thread.sleep(450L)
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
                            when (res) {
                                "CANCELLED" -> {
                                    setStatus("✕ İşlem iptal edildi", "#F59E0B")
                                    break
                                }
                                "NOT_FOUND" -> {
                                    launchAppByName("telefon")
                                    history.add("Adım $step: rehberde bulunamadı, Telefon uygulaması açıldı")
                                    Thread.sleep(700L)
                                }
                                else -> {
                                    setStatus("✓ $res", "#34D399")
                                    speak(res)
                                    break
                                }
                            }
                        }
                        "search_in_app" -> {
                            val ok = executeSearchInApp(act.app, act.query.ifBlank { act.text }, act.play)
                            history.add("Adım $step: search_in_app(${act.app}, '${act.query}')=${if (ok) "ok" else "hata"}")
                            Thread.sleep(800L)
                        }
                        "scroll_and_find" -> {
                            val target = act.text.ifBlank { act.query }.ifBlank { act.contact }
                            val hitLabel = scrollAndFindAndTap(target, act.direction, 5)
                            history.add("Adım $step: scroll_and_find('$target')=${if (hitLabel != null) "bulundu($hitLabel) ve tıklandı" else "bulunamadı"}")
                            Thread.sleep(450L)
                        }
                        "open_app" -> {
                            val ok = launchAppByName(act.app)
                            history.add("Adım $step: open_app(${act.app})=${if (ok) "ok" else "bulunamadı"}")
                            Thread.sleep(if (ok) 800L else 350L)
                        }
                        "open_url" -> {
                            try {
                                val u = if (act.url.startsWith("http")) act.url else "https://${act.url}"
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                history.add("Adım $step: open_url($u)")
                                Thread.sleep(800L)
                            } catch (_: Exception) {
                                history.add("Adım $step: open_url hata")
                            }
                        }
                        "tap" -> {
                            performTap(act.x, act.y)
                            history.add("Adım $step: tap(${act.x},${act.y})")
                            Thread.sleep(380L)
                        }
                        "long_press" -> {
                            performTap(act.x, act.y, 600L)
                            history.add("Adım $step: long_press(${act.x},${act.y})")
                            Thread.sleep(450L)
                        }
                        "tap_and_type" -> {
                            performTap(act.x, act.y)
                            Thread.sleep(260L)
                            performType(act.text, act.submit)
                            history.add("Adım $step: tap_and_type(${act.x},${act.y},'${act.text.take(20)}',submit=${act.submit})")
                            Thread.sleep(450L)
                        }
                        "type" -> {
                            performType(act.text, act.submit)
                            history.add("Adım $step: type('${act.text.take(25)}',submit=${act.submit})")
                            Thread.sleep(350L)
                        }
                        "press_enter" -> {
                            pressEnterOnFocused()
                            history.add("Adım $step: press_enter")
                            Thread.sleep(400L)
                        }
                        "swipe" -> {
                            performSwipe(act.direction)
                            history.add("Adım $step: swipe(${act.direction})")
                            Thread.sleep(420L)
                        }
                        "back" -> {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                            history.add("Adım $step: back")
                            Thread.sleep(380L)
                        }
                        "home" -> {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                            history.add("Adım $step: home")
                            Thread.sleep(500L)
                        }
                        "recents" -> {
                            performGlobalAction(GLOBAL_ACTION_RECENTS)
                            history.add("Adım $step: recents")
                            Thread.sleep(450L)
                        }
                        "notifications" -> {
                            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                            history.add("Adım $step: notifications")
                            Thread.sleep(400L)
                        }
                        "wait" -> {
                            Thread.sleep(750L)
                            history.add("Adım $step: wait")
                        }
                        else -> {
                            val msg = act.speak.ifBlank { "Tamamlandı." }
                            setStatus("✓ $msg", "#34D399")
                            speak(msg)
                            break
                        }
                    }
                }
            } catch (e: QuotaExceededException) {
                val warn = e.message ?: "Gemini API kotası doldu (429). Biraz bekleyip tekrar dene."
                setStatus("⚠ $warn", "#F59E0B")
                speak("API kotası doldu, biraz bekleyip tekrar dene.")
            } catch (e: Exception) {
                setStatus("Hata: ${e.message?.take(70)}", "#EF4444")
            } finally {
                cancelPendingConfirm()
                running.set(false)
                setRunningUi(false)
            }
        }
    }
}
