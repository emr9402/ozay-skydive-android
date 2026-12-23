package com.emr9402.ozayskydive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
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
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class OzayAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: OzayAccessibilityService? = null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val stopFlag = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    private var wm: WindowManager? = null
    private var overlayView: View? = null
    private var statusTv: TextView? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("tr", "TR")
            }
        }
        if (Settings.canDrawOverlays(this)) {
            showOverlay()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Olaylar anlık gerekmiyor; komut sırasında rootInActiveWindow okunur.
    }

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

    fun toggleOverlay() {
        mainHandler.post {
            if (overlayView == null) showOverlay() else hideOverlay()
        }
    }

    fun showOverlay() {
        if (overlayView != null || !Settings.canDrawOverlays(this)) return
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 180
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6101520"))
                cornerRadius = 36f
                setStroke(2, Color.parseColor("#6690DCFF"))
            }
        }

        val status = TextView(this).apply {
            text = "Özay Hazır"
            setTextColor(Color.parseColor("#90DCFF"))
            textSize = 12f
            maxWidth = 520
        }
        statusTv = status

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10, 0, 0)
        }

        val btnMic = Button(this).apply {
            text = "🎤 Konuş"
            textSize = 12f
            setOnClickListener { startVoiceCommand() }
        }
        val btnStop = Button(this).apply {
            text = "Durdur"
            textSize = 12f
            setOnClickListener { stopTask() }
        }

        row.addView(btnMic)
        row.addView(btnStop)
        box.addView(status)
        box.addView(row)

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        box.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = params.x; startY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (ev.rawX - downX).toInt()
                    params.y = startY + (ev.rawY - downY).toInt()
                    wm?.updateViewLayout(box, params)
                    true
                }
                else -> false
            }
        }

        wm?.addView(box, params)
        overlayView = box
    }

    fun hideOverlay() {
        overlayView?.let { v ->
            try { wm?.removeView(v) } catch (_: Exception) {}
        }
        overlayView = null
        statusTv = null
    }

    private fun setStatus(msg: String) {
        mainHandler.post { statusTv?.text = msg }
    }

    private fun speak(msg: String) {
        if (msg.isNotBlank()) {
            tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "ozay_utt")
        }
    }

    fun stopTask() {
        stopFlag.set(true)
        running.set(false)
        mainHandler.post { speechRecognizer?.cancel() }
        setStatus("Durduruldu")
    }

    private fun startVoiceCommand() {
        if (running.get()) {
            stopTask()
            return
        }
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                setStatus("Ses tanıma servisi yok")
                return@post
            }
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = setStatus("🎤 Dinliyorum...")
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() = setStatus("Çözülüyor...")
                    override fun onError(error: Int) = setStatus("Ses alınamadı ($error)")
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val cmd = list?.firstOrNull()?.trim().orEmpty()
                        if (cmd.isNotEmpty()) {
                            setStatus("Komut: $cmd")
                            runGoal(cmd)
                        } else {
                            setStatus("Komut anlaşılamadı")
                        }
                    }
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            }
            speechRecognizer?.startListening(intent)
        }
    }

    private fun collectUiSummary(): String {
        val root = rootInActiveWindow ?: return "Aktif pencere okunamadı."
        val out = StringBuilder()
        var count = 0
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || count >= 45) return
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val clickable = node.isClickable || node.isEditable
            if (txt.isNotEmpty() || desc.isNotEmpty() || clickable) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 8 && r.height() > 8) {
                    val cx = r.centerX()
                    val cy = r.centerY()
                    val label = if (txt.isNotEmpty()) txt else desc
                    if (label.isNotEmpty() || node.isEditable) {
                        out.append("[x=$cx,y=$cy")
                        if (node.isEditable) out.append(",editable")
                        if (node.isClickable) out.append(",click")
                        out.append("] ").append(label.take(45)).append('
')
                        count++
                    }
                }
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i))
            }
        }
        walk(root)
        return out.toString().ifEmpty { "Ekranda okunabilir öğe bulunamadı." }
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
                                val scaled = Bitmap.createScaledBitmap(sw, 540, (sw.height * 540f / sw.width).toInt().coerceAtLeast(100), true)
                                sw.recycle()
                                val bos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 65, bos)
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
            latch.await(2500, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {}
        return result
    }

    private fun performTap(x: Int, y: Int) {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 80)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performSwipe(dir: String) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val (x1, y1, x2, y2) = when (dir) {
            "up" -> listOf(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f)
            "down" -> listOf(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.72f)
            "left" -> listOf(w * 0.8f, h * 0.5f, w * 0.2f, h * 0.5f)
            else -> listOf(w * 0.2f, h * 0.5f, w * 0.8f, h * 0.5f)
        }
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 260)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performType(text: String) {
        val root = rootInActiveWindow ?: return
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root) ?: return
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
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
        worker.execute {
            val history = mutableListOf<String>()
            try {
                for (step in 1..8) {
                    if (stopFlag.get()) break
                    setStatus("Adım $step/8 · İnceleniyor...")
                    val ui = collectUiSummary()
                    val shot = captureScreenshotBase64()
                    val act = GeminiAgentClient.requestNextAction(this, goal, ui, history, shot)

                    if (act.speak.isNotBlank()) setStatus(act.speak)
                    when (act.action) {
                        "tap" -> {
                            performTap(act.x, act.y)
                            history.add("Adım $step: tap(${act.x},${act.y})")
                        }
                        "type" -> {
                            performType(act.text)
                            history.add("Adım $step: type('${act.text.take(25)}')")
                        }
                        "swipe" -> {
                            performSwipe(act.direction)
                            history.add("Adım $step: swipe(${act.direction})")
                        }
                        "back" -> {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                            history.add("Adım $step: back")
                        }
                        "home" -> {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                            history.add("Adım $step: home")
                        }
                        "wait" -> {
                            Thread.sleep(1000)
                            history.add("Adım $step: wait")
                        }
                        else -> {
                            speak(act.speak.ifBlank { "Tamamlandı." })
                            break
                        }
                    }
                    Thread.sleep(900)
                }
            } catch (e: Exception) {
                setStatus("Hata: ${e.message?.take(60)}")
            } finally {
                running.set(false)
            }
        }
    }
}
