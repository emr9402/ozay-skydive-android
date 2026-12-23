package com.emr9402.ozayskydive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class OzayAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: OzayAccessibilityService? = null

        private val APP_ALIASES = mapOf(
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "wp" to listOf("com.whatsapp"),
            "instagram" to listOf("com.instagram.android"),
            "insta" to listOf("com.instagram.android"),
            "youtube" to listOf("com.google.android.youtube"),
            "yt" to listOf("com.google.android.youtube"),
            "youtube music" to listOf("com.google.android.apps.youtube.music"),
            "yt music" to listOf("com.google.android.apps.youtube.music"),
            "spotify" to listOf("com.spotify.music"),
            "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
            "chrome" to listOf("com.android.chrome"),
            "ayarlar" to listOf("com.android.settings"),
            "haritalar" to listOf("com.google.android.apps.maps"),
            "maps" to listOf("com.google.android.apps.maps"),
            "kamera" to listOf("com.sec.android.app.camera", "com.android.camera", "com.google.android.GoogleCamera"),
            "galeri" to listOf("com.sec.android.gallery3d", "com.google.android.apps.photos"),
            "fotoğraflar" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d"),
            "gmail" to listOf("com.google.android.gm"),
            "telegram" to listOf("org.telegram.messenger"),
            "discord" to listOf("com.discord"),
            "twitter" to listOf("com.twitter.android"),
            "x" to listOf("com.twitter.android"),
            "play store" to listOf("com.android.vending"),
            "mesajlar" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"),
            "telefon" to listOf("com.samsung.android.dialer", "com.google.android.dialer"),
            "hesap makinesi" to listOf("com.sec.android.app.popupcalculator", "com.google.android.calculator"),
            "saat" to listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock"),
            "alarm" to listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock"),
            "notlar" to listOf("com.samsung.android.app.notes", "com.google.android.keep"),
            "trendyol" to listOf("trendyol.com"),
            "hepsiburada" to listOf("com.pozitron.hepsiburada"),
            "sahibinden" to listOf("com.sahibinden"),
            "yemeksepeti" to listOf("com.inovel.app.yemeksepeti"),
            "getir" to listOf("com.getir"),
            "netflix" to listOf("com.netflix.mediaclient"),
            "e-devlet" to listOf("tr.gov.turkiye.edevlet.kapisi")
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
    private var statusDot: View? = null
    private var statusTv: TextView? = null
    private var btnMic: TextView? = null
    private var btnStop: TextView? = null
    private var btnVision: TextView? = null
    private var inputRow: LinearLayout? = null
    private var etOverlayCmd: EditText? = null
    private var isExpanded = false
    private var isInputOpen = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var cachedApps: List<Pair<String, String>> = emptyList()
    private val listeningSession = AtomicBoolean(false)
    private val voiceBuffer = StringBuilder()
    private var commitRunnable: Runnable? = null
    private val voiceSilenceCommitMs = 2400L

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
        if (instance === this) instance = null
    }

    fun isOverlayVisible(): Boolean = overlayView != null

    fun toggleOverlay() {
        mainHandler.post {
            if (overlayView == null) showOverlay() else hideOverlay()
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
            y = (dm.heightPixels * 0.24f).toInt()
        }
        overlayParams = params

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // 1) Compact Glowing Orb (default docked state)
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

        // 2) Expanded Glassmorphic Dynamic Pill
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

        // Top status row
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(8)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#34D399"))
            }
        }
        statusDot = dot

        val status = TextView(this).apply {
            text = "Özay Skydive Hazır"
            setTextColor(Color.parseColor("#E8F6FF"))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            maxWidth = dp(220)
            maxLines = 2
        }
        statusTv = status

        val btnMin = makeChip("−", "#1E293B", "#94A3B8") {
            closeInputMode()
            expandPill(false)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(26)).apply {
                marginStart = dp(10)
            }
            setPadding(0, 0, 0, 0)
        }

        headerRow.addView(dot)
        headerRow.addView(status)
        headerRow.addView(btnMin)

        // Action buttons row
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
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(6)
        }
        val typeLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)
        ).apply { marginStart = dp(6) }
        typeBtn.layoutParams = typeLp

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

        // Inline Text Command Row (hidden until ⌨️ Yaz is tapped)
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
            layoutParams = LinearLayout.LayoutParams(dp(185), dp(36))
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
                        // Snap orb smoothly to nearest screen edge
                        val dm = resources.displayMetrics
                        params.x = if (params.x + dp(27) < dm.widthPixels / 2) dp(10) else dm.widthPixels - dp(64)
                        try { wm?.updateViewLayout(root, params) } catch (_: Exception) {}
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
            if (expand) {
                val p = overlayParams ?: return@post
                val v = overlayView ?: return@post
                val dm = resources.displayMetrics
                if (p.x > dm.widthPixels - dp(280)) {
                    p.x = (dm.widthPixels - dp(286)).coerceAtLeast(dp(10))
                    try { wm?.updateViewLayout(v, p) } catch (_: Exception) {}
                }
            }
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

    fun hideOverlay() {
        overlayView?.let { v ->
            try { wm?.removeView(v) } catch (_: Exception) {}
        }
        overlayView = null
        overlayParams = null
        orbView = null
        pillContainer = null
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
            if (voiceBuffer.isNotBlank()) {
                commitVoiceBuffer()
            } else {
                stopTask()
            }
            return
        }
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                setStatus("Ses tanıma yok", "#EF4444")
                return@post
            }
            voiceBuffer.clear()
            commitRunnable?.let { mainHandler.removeCallbacks(it) }
            commitRunnable = null
            listeningSession.set(true)
            btnMic?.text = "➤ Gönder"
            btnStop?.visibility = View.VISIBLE
            setStatus("🎤 Dinliyorum...", "#34D399")
            listenNextChunk()
        }
    }

    private fun scheduleVoiceCommit() {
        commitRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { commitVoiceBuffer() }
        commitRunnable = r
        mainHandler.postDelayed(r, voiceSilenceCommitMs)
    }

    private fun commitVoiceBuffer() {
        if (!listeningSession.getAndSet(false)) return
        commitRunnable?.let { mainHandler.removeCallbacks(it) }
        commitRunnable = null
        mainHandler.post {
            speechRecognizer?.cancel()
            btnMic?.text = "🎤 Konuş"
            val cmd = voiceBuffer.toString().trim()
            voiceBuffer.clear()
            if (cmd.isNotEmpty()) {
                setStatus("⚡ $cmd", "#38BDF8")
                runGoal(cmd)
            } else {
                btnStop?.visibility = View.GONE
                setStatus("Özay Skydive Hazır", "#34D399")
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
                        commitRunnable?.let { mainHandler.removeCallbacks(it) }
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            commitRunnable?.let { mainHandler.removeCallbacks(it) }
                            val preview = (voiceBuffer.toString().trim() + " " + partial).trim()
                            setStatus("🎤 $preview", "#34D399")
                        }
                    }
                    override fun onError(error: Int) {
                        if (!listeningSession.get()) return
                        if (voiceBuffer.isNotBlank()) {
                            commitVoiceBuffer()
                        } else if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            listeningSession.set(false)
                            btnMic?.text = "🎤 Konuş"
                            btnStop?.visibility = View.GONE
                            setStatus("Ses duyulmadı", "#F59E0B")
                        } else {
                            listeningSession.set(false)
                            btnMic?.text = "🎤 Konuş"
                            btnStop?.visibility = View.GONE
                            setStatus("Ses alınamadı ($error)", "#F59E0B")
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        if (!listeningSession.get()) return
                        val chunk = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        if (chunk.isNotEmpty()) {
                            if (voiceBuffer.isNotEmpty()) voiceBuffer.append(" ")
                            voiceBuffer.append(chunk)
                            setStatus("🎤 ${voiceBuffer.toString().trim()} · devam edebilirsin", "#34D399")
                            scheduleVoiceCommit()
                            mainHandler.postDelayed({
                                if (listeningSession.get()) listenNextChunk()
                            }, 180)
                        } else if (voiceBuffer.isNotBlank()) {
                            commitVoiceBuffer()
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
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2600L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3500L)
            }
            speechRecognizer?.startListening(intent)
        }
    }

    private fun refreshInstalledAppsCache() {
        try {
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(mainIntent, 0)
            cachedApps = resolved.mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                val lbl = ri.loadLabel(pm)?.toString()?.lowercase(Locale("tr", "TR"))?.trim().orEmpty()
                if (lbl.isEmpty()) null else Pair(lbl, pkg)
            }
        } catch (_: Exception) {}
    }

    private fun launchAppByName(nameOrPkg: String): Boolean {
        val q = nameOrPkg.lowercase(Locale("tr", "TR")).trim()
        if (q.isEmpty()) return false
        val pm = packageManager

        // 1. Direct package name
        if (q.contains(".")) {
            pm.getLaunchIntentForPackage(q)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(it)
                return true
            }
        }

        // 2. Built-in fast Turkish aliases
        APP_ALIASES[q]?.forEach { pkg ->
            pm.getLaunchIntentForPackage(pkg)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(it)
                return true
            }
        }

        // 3. Installed launcher apps fuzzy match
        if (cachedApps.isEmpty()) refreshInstalledAppsCache()
        val exact = cachedApps.firstOrNull { it.first == q }
            ?: cachedApps.firstOrNull { it.first.contains(q) || q.contains(it.first) }
        if (exact != null) {
            pm.getLaunchIntentForPackage(exact.second)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(it)
                return true
            }
        }
        return false
    }

    private fun resolveSelfCorrection(raw: String): String {
        val lower = raw.lowercase(Locale("tr", "TR")).trim()
        val correctionRegex = Regex("\\b(ah+|ay+|pardon|yok|hayır|dur|vazgeçtim|değil)\\b[,\\s]*")
        val matches = correctionRegex.findAll(lower).toList()
        if (matches.isNotEmpty()) {
            val tail = raw.substring(matches.last().range.last + 1).trim()
            if (tail.length >= 3) return tail
        }
        return raw.trim()
    }

    private fun tryInstantLocalCommand(goal: String): Boolean {
        val g = resolveSelfCorrection(goal).lowercase(Locale("tr", "TR")).trim()
        return when {
            g == "ana ekran" || g == "ana ekrana dön" || g == "ana sayfaya dön" -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
                setStatus("Ana ekrana dönüldü", "#34D399")
                speak("Ana ekrana döndüm.")
                true
            }
            g == "geri" || g == "geri git" -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                setStatus("Geri gidildi", "#34D399")
                true
            }
            g == "bildirimleri aç" || g == "bildirimler" -> {
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                setStatus("Bildirimler açıldı", "#34D399")
                true
            }
            g == "son uygulamalar" -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
                setStatus("Son uygulamalar", "#34D399")
                true
            }
            Regex("^(.+?)('?[ıiuü] )?(aç|uygulamasını aç)$").matches(g) && !g.contains(" ve ") && !g.contains("ara") && !g.contains("yaz") && !g.contains("çal") -> {
                val appName = g
                    .replace("uygulamasını aç", "")
                    .replace(Regex("'[ıiuü]\\s+aç$"), "")
                    .replace(Regex("\\s+aç$"), "")
                    .trim()
                if (launchAppByName(appName)) {
                    setStatus("$appName açıldı ✓", "#34D399")
                    speak("$appName açıldı.")
                    true
                } else false
            }
            else -> false
        }
    }

    private fun collectUiSummary(): Pair<String, Int> {
        val root = rootInActiveWindow ?: return Pair("Aktif pencere okunamadı.", 0)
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
            val clickable = node.isClickable || node.isEditable || node.isCheckable
            if (txt.isNotEmpty() || desc.isNotEmpty() || clickable) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 8 && r.height() > 8 && r.bottom > 0 && r.top < sh && r.right > 0 && r.left < sw) {
                    val cx = r.centerX().coerceIn(1, sw - 1)
                    val cy = r.centerY().coerceIn(1, sh - 1)
                    val label = if (txt.isNotEmpty()) txt else desc
                    if (label.isNotEmpty() || node.isEditable) {
                        val key = "${cx / 18}_${cy / 18}_${label.take(18)}"
                        if (seen.add(key)) {
                            out.append("[").append(cx).append(",").append(cy)
                            val flags = mutableListOf<String>()
                            if (node.isEditable) flags.add("edit")
                            if (node.isClickable) flags.add("click")
                            if (node.isScrollable) flags.add("scroll")
                            if (node.isChecked) flags.add("checked")
                            if (flags.isNotEmpty()) out.append("|").append(flags.joinToString(","))
                            out.append("] ").append(label.replace("\n", " ").take(48)).append(" ; ")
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
            latch.await(1800, TimeUnit.MILLISECONDS)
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
        val (x1, y1, x2, y2) = when (dir.lowercase()) {
            "up" -> listOf(w * 0.5f, h * 0.74f, w * 0.5f, h * 0.24f)
            "down" -> listOf(w * 0.5f, h * 0.26f, w * 0.5f, h * 0.76f)
            "left" -> listOf(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
            else -> listOf(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
        }
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 210L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performType(text: String, submit: Boolean = false) {
        val root = rootInActiveWindow ?: return
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root) ?: return
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            try {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ozay", text))
                target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            } catch (_: Exception) {}
        }
        if (submit) {
            Thread.sleep(160)
            pressEnterOnFocused()
        }
    }

    private fun pressEnterOnFocused() {
        val root = rootInActiveWindow ?: return
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
        if (target != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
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
                val cleanGoal = resolveSelfCorrection(goal)
                if (cleanGoal != goal) setStatus("⚡ $cleanGoal", "#38BDF8")
                // 0ms Ultra-fast local shortcut for simple commands
                if (tryInstantLocalCommand(cleanGoal)) return@execute

                val dm = resources.displayMetrics
                val alwaysVision = GeminiAgentClient.isAlwaysVision(this)

                for (step in 1..12) {
                    if (stopFlag.get()) break
                    val (ui, nodeCount) = collectUiSummary()
                    val pkg = rootInActiveWindow?.packageName?.toString() ?: "bilinmiyor"
                    val screenInfo = "${dm.widthPixels}x${dm.heightPixels} paket=$pkg"
                    val uiSig = "${pkg}_${ui.take(120)}"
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

                    if (act.speak.isNotBlank()) setStatus("✦ ${act.speak}", "#38BDF8")

                    when (act.action) {
                        "open_app" -> {
                            val ok = launchAppByName(act.app)
                            history.add("Adım $step: open_app(${act.app})=${if (ok) "ok" else "bulunamadı"}")
                            Thread.sleep(if (ok) 850 else 250)
                        }
                        "open_url" -> {
                            try {
                                val u = if (act.url.startsWith("http")) act.url else "https://${act.url}"
                                val i = Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                startActivity(i)
                                history.add("Adım $step: open_url($u)")
                                Thread.sleep(850)
                            } catch (_: Exception) {
                                history.add("Adım $step: open_url hata")
                            }
                        }
                        "tap" -> {
                            performTap(act.x, act.y)
                            history.add("Adım $step: tap(${act.x},${act.y})")
                            Thread.sleep(380)
                        }
                        "long_press" -> {
                            performTap(act.x, act.y, 600L)
                            history.add("Adım $step: long_press(${act.x},${act.y})")
                            Thread.sleep(450)
                        }
                        "tap_and_type" -> {
                            performTap(act.x, act.y)
                            Thread.sleep(260)
                            performType(act.text, act.submit)
                            history.add("Adım $step: tap_and_type(${act.x},${act.y},'${act.text.take(20)}',submit=${act.submit})")
                            Thread.sleep(450)
                        }
                        "type" -> {
                            performType(act.text, act.submit)
                            history.add("Adım $step: type('${act.text.take(25)}',submit=${act.submit})")
                            Thread.sleep(350)
                        }
                        "press_enter" -> {
                            pressEnterOnFocused()
                            history.add("Adım $step: press_enter")
                            Thread.sleep(400)
                        }
                        "swipe" -> {
                            performSwipe(act.direction)
                            history.add("Adım $step: swipe(${act.direction})")
                            Thread.sleep(420)
                        }
                        "back" -> {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                            history.add("Adım $step: back")
                            Thread.sleep(380)
                        }
                        "home" -> {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                            history.add("Adım $step: home")
                            Thread.sleep(500)
                        }
                        "recents" -> {
                            performGlobalAction(GLOBAL_ACTION_RECENTS)
                            history.add("Adım $step: recents")
                            Thread.sleep(450)
                        }
                        "notifications" -> {
                            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                            history.add("Adım $step: notifications")
                            Thread.sleep(400)
                        }
                        "wait" -> {
                            Thread.sleep(900)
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
            } catch (e: Exception) {
                setStatus("Hata: ${e.message?.take(60)}", "#EF4444")
            } finally {
                running.set(false)
                setRunningUi(false)
            }
        }
    }
}
