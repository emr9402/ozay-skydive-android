package com.emr9402.ozayskydive

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: View
    private lateinit var webView: WebView
    private lateinit var skydivePanel: View
    private lateinit var etKey: EditText
    private lateinit var etQuickCmd: EditText
    private lateinit var btnToggleBubble: TextView
    private lateinit var badgeKey: TextView
    private lateinit var badgeMic: TextView
    private lateinit var badgeOverlay: TextView
    private lateinit var badgeAcc: TextView
    private lateinit var badgeVision: TextView
    private lateinit var badgeTts: TextView
    private lateinit var badgeSpeed: TextView
    private lateinit var tvVisionSub: TextView
    private lateinit var tvVersionSub: TextView
    private lateinit var tvCurrentVersion: TextView
    private lateinit var badgeUpdate: TextView

    private val syncHandler = Handler(Looper.getMainLooper())
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var swipeTracking: Boolean = false
    private var swipeDownX: Float = 0f
    private var swipeDownY: Float = 0f
    private var swipeFromPanel: Boolean = false
    private var swipeStartedInInput: Boolean = false
    private val touchRect = Rect()
    private var panelAnimToken: Int = 0
    private var webPageLoaded = false
    private var pendingFocusChatInput = false
    private var pomoReceiverRegistered = false

    private val pomoWidgetReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != PomodoroWidgetProvider.ACTION_POMO_STATE_CHANGED) return
            runOnUiThread {
                if (webPageLoaded && !isFinishing && !isDestroyed) {
                    pushPomodoroStateToWebView()
                }
            }
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun makeBox(fill: String, stroke: String, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(stroke))
        }

    private fun makeGradient(start: String, center: String, end: String, radiusDp: Int): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor(start), Color.parseColor(center), Color.parseColor(end))
        ).apply {
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun applyModernTheme() {
        findViewById<View>(R.id.btnCloseSkydive).background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#FF1A2234"))
            setStroke(dp(1), Color.parseColor("#338AD8FF"))
        }
        btnToggleBubble.background = makeGradient("#FF38BDF8", "#FF4F7DF3", "#FF8B5CF6", 16)
        findViewById<View>(R.id.btnRunQuickCmd).background = makeGradient("#FF38BDF8", "#FF4F7DF3", "#FF8B5CF6", 14)

        listOf(R.id.cardQuick, R.id.cardPerms, R.id.cardPerf, R.id.cardUpdate, R.id.cardKey).forEach { id ->
            findViewById<View>(id).background = makeBox("#FF121724", "#268AD8FF", 20)
        }
        listOf(R.id.etQuickCmd, R.id.etKey).forEach { id ->
            findViewById<View>(id).background = makeBox("#FF0B0F19", "#338AD8FF", 14)
        }
        listOf(R.id.btnPermMic, R.id.btnPermOverlay, R.id.btnPermAcc, R.id.btnSaveKey).forEach { id ->
            findViewById<View>(id).background = makeBox("#FF1A2234", "#3394A3B8", 14)
        }
        findViewById<View>(R.id.btnCheckUpdate).background = makeBox("#FF1A2234", "#338AD8FF", 14)
    }

    private val ozaySyncLock = Any()

    private val keySyncRunnable = object : Runnable {
        override fun run() {
            syncOzayFromWebView()
            val delayMs = if (GeminiAgentClient.getApiKey(this@MainActivity).isEmpty()) 3000L else 15000L
            syncHandler.postDelayed(this, delayMs)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(R.layout.activity_main)

        rootContainer = findViewById(R.id.rootContainer)
        webView = findViewById(R.id.webView)
        skydivePanel = findViewById(R.id.skydivePanel)
        etKey = findViewById(R.id.etKey)
        etQuickCmd = findViewById(R.id.etQuickCmd)
        btnToggleBubble = findViewById(R.id.btnToggleBubble)
        badgeKey = findViewById(R.id.badgeKey)
        badgeMic = findViewById(R.id.badgeMic)
        badgeOverlay = findViewById(R.id.badgeOverlay)
        badgeAcc = findViewById(R.id.badgeAcc)
        badgeVision = findViewById(R.id.badgeVision)
        badgeTts = findViewById(R.id.badgeTts)
        badgeSpeed = findViewById(R.id.badgeSpeed)
        tvVisionSub = findViewById(R.id.tvVisionSub)
        tvVersionSub = findViewById(R.id.tvVersionSub)
        tvCurrentVersion = findViewById(R.id.tvCurrentVersion)
        badgeUpdate = findViewById(R.id.badgeUpdate)

        tvVersionSub.text = "v${BuildConfig.VERSION_NAME} · Hızlı & Odaklı Asistan"
        tvCurrentVersion.text = "Mevcut Sürüm: v${BuildConfig.VERSION_NAME}"
        badgeUpdate.background = makeBox("#2638BDF8", "#6638BDF8", 999)
        badgeUpdate.setTextColor(Color.parseColor("#8AD8FF"))

        // Android 15 edge-to-edge fix: keep WebView & top dock cleanly below status bar/cutout and above nav bar/IME.
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(rootContainer)

        applyModernTheme()
        setupWebView()
        setupSkydivePanel()
        val intentWillRequestContacts = intent?.getBooleanExtra(EXTRA_REQUEST_CONTACTS_PERMISSION, false) == true
        handleWidgetIntent(intent)
        if (!intentWillRequestContacts && !ContactLookupHelper.hasContactsPermission(this)) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_CONTACTS),
                REQ_CONTACTS_PERMISSION
            )
        }

        UpdateChecker.checkForUpdates(this, silent = true) { label, hasUpdate ->
            applyUpdateBadge(label, hasUpdate)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (skydivePanel.visibility == View.VISIBLE) {
                    closeSkydivePanelSmooth()
                } else if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    private fun handleWidgetIntent(intent: Intent?) {
        if (intent == null) return
        val openChat = intent.getBooleanExtra(OzayWidgetProvider.EXTRA_OPEN_CHAT, false)
        val triggerVoice = intent.getBooleanExtra(OzayWidgetProvider.EXTRA_TRIGGER_SKYDIVE_VOICE, false)
        val toggleOrb = intent.getBooleanExtra(OzayWidgetProvider.EXTRA_TOGGLE_SKYDIVE_ORB, false)
        val reqContactsPerm = intent.getBooleanExtra(EXTRA_REQUEST_CONTACTS_PERMISSION, false)
        val hasOpenSection = intent.hasExtra("open_section")
        val openSection = if (hasOpenSection) intent.getStringExtra("open_section") else null

        if (openChat) intent.removeExtra(OzayWidgetProvider.EXTRA_OPEN_CHAT)
        if (triggerVoice) intent.removeExtra(OzayWidgetProvider.EXTRA_TRIGGER_SKYDIVE_VOICE)
        if (toggleOrb) intent.removeExtra(OzayWidgetProvider.EXTRA_TOGGLE_SKYDIVE_ORB)
        if (reqContactsPerm) intent.removeExtra(EXTRA_REQUEST_CONTACTS_PERMISSION)
        if (hasOpenSection) intent.removeExtra("open_section")

        if (reqContactsPerm && !ContactLookupHelper.hasContactsPermission(this)) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_CONTACTS),
                REQ_CONTACTS_PERMISSION
            )
        }

        if (!openSection.isNullOrBlank() && skydivePanel.visibility == View.VISIBLE) {
            closeSkydivePanelSmooth()
        }

        if (openChat) {
            if (skydivePanel.visibility == View.VISIBLE) {
                closeSkydivePanelSmooth()
            }
            if (webPageLoaded) {
                syncHandler.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        focusWebChatInput()
                    }
                }, 120L)
            } else {
                pendingFocusChatInput = true
            }
        }

        if (triggerVoice) {
            val svc = OzayAccessibilityService.instance
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val hasOverlay = Settings.canDrawOverlays(this)
            if (svc != null && hasMic && hasOverlay) {
                syncOzayFromWebView()
                svc.triggerVoiceFromWidget()
            } else {
                val missing = buildList {
                    if (!hasMic) add("1. Mikrofon izni")
                    if (!hasOverlay) add("2. Üstte Gösterme izni")
                    if (svc == null) add("3. Erişilebilirlik izni")
                }.joinToString(", ")
                openSkydivePanelSmooth()
                Toast.makeText(
                    this,
                    "Sesli Skydive için eksik izinleri aç: $missing.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        if (toggleOrb) {
            val svc = OzayAccessibilityService.instance
            val hasOverlay = Settings.canDrawOverlays(this)
            if (svc != null && hasOverlay) {
                syncOzayFromWebView()
                svc.toggleOverlay()
                if (skydivePanel.visibility == View.VISIBLE) {
                    closeSkydivePanelSmooth()
                }
            } else {
                val missing = buildList {
                    if (!hasOverlay) add("2. Üstte Gösterme izni")
                    if (svc == null) add("3. Erişilebilirlik izni")
                }.joinToString(", ")
                openSkydivePanelSmooth()
                Toast.makeText(
                    this,
                    "Yüzen balon için eksik izinleri aç: $missing.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun focusWebChatInput() {
        if (isFinishing || isDestroyed) return
        webView.requestFocus()
        webView.evaluateJavascript(FOCUS_CHAT_INPUT_JS) {
            if (isFinishing || isDestroyed) return@evaluateJavascript
            webView.requestFocus()
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun startPeriodicKeySync() {
        syncHandler.removeCallbacks(keySyncRunnable)
        syncHandler.postDelayed(keySyncRunnable, 2500L)
    }

    private fun stopPeriodicKeySync() {
        syncHandler.removeCallbacks(keySyncRunnable)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.setBackgroundColor(Color.parseColor("#080B12"))
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.addJavascriptInterface(OzayBridge(), "OzayBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (url.startsWith("https://emr9402.github.io/ozay-asistan")) {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, request.url))
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                super.onPageCommitVisible(view, url)
                view.evaluateJavascript(OZAY_UI_CLEANUP_JS, null)
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                webPageLoaded = true
                webView.evaluateJavascript(OZAY_UI_CLEANUP_JS, null)
                webView.evaluateJavascript(OZAY_WIDGET_HOOK_JS, null)
                if (PomodoroStore.isDirtyForWeb(this@MainActivity)) {
                    pushPomodoroStateToWebView()
                }
                syncOzayFromWebView()
                if (pendingFocusChatInput) {
                    pendingFocusChatInput = false
                    syncHandler.postDelayed({
                        if (!isFinishing && !isDestroyed) {
                            focusWebChatInput()
                        }
                    }, 250L)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread { request.grant(request.resources) }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback
            ) {
                callback.invoke(origin, true, false)
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        webView.loadUrl("https://emr9402.github.io/ozay-asistan/")
    }

    inner class OzayBridge {
        @JavascriptInterface
        fun updateWidgetData(json: String?) {
            saveOzayContextJson(json.orEmpty())
        }

        @JavascriptInterface
        fun syncOzayContext(json: String) {
            saveOzayContextJson(json)
        }

        @JavascriptInterface
        fun webSearch(query: String?): String {
            return OzayWebSearch.searchJson(query.orEmpty())
        }

        @JavascriptInterface
        fun searchContacts(query: String?): String {
            return ContactLookupHelper.searchContactsJson(this@MainActivity, query.orEmpty())
        }

        @JavascriptInterface
        fun hasContactsPermission(): Boolean {
            return ContactLookupHelper.hasContactsPermission(this@MainActivity)
        }
    }

    private fun optCleanString(obj: JSONObject, key: String): String =
        if (!obj.has(key) || obj.isNull(key)) "" else obj.optString(key, "").trim()

    private fun saveOzayContextJson(json: String) {
        try {
            val trimmed = json.trim()
            if (trimmed.length < 2 || !trimmed.startsWith("{")) return
            val root = JSONObject(trimmed)
            if (root.length() == 0) return

            var keyChanged = false
            var shouldPushPomoToWeb = false
            synchronized(ozaySyncLock) {
                val snapshot = OzayContextStore.mergeAndSaveRawJson(this@MainActivity, trimmed)
                try {
                    val hasStructuredTimer = root.has("running") &&
                        (root.has("phase") || root.has("endTime") || root.has("endAtMs") || root.has("remainingMs"))
                    val timerChanged = root.optBoolean("__timerChanged", false)
                    val timerExplicit = root.optBoolean("__timerExplicit", false)
                    val hasNonNullTimer = root.has("timer") && !root.isNull("timer") &&
                        root.optString("timer", "").let { it.isNotBlank() && it != "null" }
                    val hasTimerPayload = timerChanged || timerExplicit || hasNonNullTimer || hasStructuredTimer
                    if (hasTimerPayload) {
                        if (PomodoroStore.isDirtyForWeb(this@MainActivity) && !timerChanged) {
                            shouldPushPomoToWeb = true
                        } else {
                            val nowMs = System.currentTimeMillis()
                            val currentPomo = PomodoroStore.load(this@MainActivity)
                            val updatedPomo = PomodoroSyncParser.parseTimerSyncPayload(trimmed, currentPomo, nowMs)
                            if (updatedPomo != null) {
                                PomodoroStore.save(this@MainActivity, updatedPomo, markDirtyForWeb = false)
                                try {
                                    PomodoroWidgetProvider.syncAlarmForState(this@MainActivity, updatedPomo, nowMs)
                                } catch (_: Exception) {}
                                try {
                                    PomodoroWidgetProvider.requestUpdateAll(
                                        this@MainActivity,
                                        notifyPickerLists = !updatedPomo.isSessionActive
                                    )
                                } catch (_: Exception) {}
                            }
                        }
                    }
                } catch (_: Exception) {}
                try {
                    OzayWidgetBroadcaster.broadcastUpdateAll(this@MainActivity)
                } catch (_: Exception) {}
                try {
                    OzayWidgetProvider.requestUpdateAll(this@MainActivity)
                } catch (_: Exception) {}
                val cfgObj: JSONObject? = when (val rawCfg = root.opt("cfg")) {
                    is JSONObject -> rawCfg
                    is String -> rawCfg.trim()
                        .takeIf { it.startsWith("{") }
                        ?.let { runCatching { JSONObject(it) }.getOrNull() }
                    else -> null
                }
                val key = cfgObj?.let { optCleanString(it, "key") }.orEmpty()
                val rawModel = if (cfgObj != null) {
                    optCleanString(cfgObj, "model")
                } else {
                    snapshot.cfgModel.trim()
                }
                if (key.isNotEmpty() && GeminiAgentClient.getApiKey(this@MainActivity) != key) {
                    val explicitModel = rawModel.takeIf { it.isNotEmpty() }?.let {
                        GeminiAgentClient.sanitizeModel(it)
                    }
                    GeminiAgentClient.saveKeyOrInvite(this@MainActivity, key, explicitModel)
                    keyChanged = true
                } else if (rawModel.isNotEmpty()) {
                    val sanitizedModel = GeminiAgentClient.sanitizeModel(rawModel)
                    if (GeminiAgentClient.getModel(this@MainActivity) != sanitizedModel) {
                        GeminiAgentClient.setModel(this@MainActivity, sanitizedModel)
                    }
                }
            }
            if (shouldPushPomoToWeb) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && webPageLoaded) {
                        pushPomodoroStateToWebView()
                    }
                }
            }
            if (keyChanged) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) refreshStatus()
                }
            }
        } catch (_: Exception) {}
    }

    private fun pushPomodoroStateToWebView() {
        if (!webPageLoaded || isFinishing || isDestroyed) return
        val state = PomodoroStore.load(this)
        val webTimerJson = PomodoroSyncParser.toWebTimerJson(state, System.currentTimeMillis())
        PomodoroStore.clearDirtyForWeb(this)
        webView.evaluateJavascript(buildPushTimerToWebJs(webTimerJson), null)
    }

    private fun buildPushTimerToWebJs(timerJson: String?): String {
        val payloadExpr = timerJson?.takeIf { it.isNotBlank() } ?: "null"
        return "(function(){" +
            "try{" +
                "window.__ozaySuppressTimerSync=true;" +
                "var payload=$payloadExpr;" +
                "if(!payload){" +
                    "if(typeof stop==='function'){stop();}" +
                    "else{try{localStorage.setItem('timer','null');}catch(_l){}try{T=null;}catch(_t){}if(typeof pill==='function')pill();}" +
                "}else{" +
                    "try{localStorage.setItem('timer',JSON.stringify(payload));}catch(_l){}" +
                    "try{T=payload;}catch(_t){}" +
                    "if(typeof pill==='function')pill();" +
                    "if(typeof syncFsWakeLock==='function')syncFsWakeLock();" +
                "}" +
            "}catch(_e){}" +
            "finally{setTimeout(function(){window.__ozaySuppressTimerSync=false;},250);}" +
        "})()"
    }

    private fun syncOzayFromWebView() {
        webView.evaluateJavascript(OZAY_SYNC_JS) { raw ->
            try {
                if (raw == null || raw == "null" || raw.length < 4) return@evaluateJavascript
                val unquoted = JSONObject("{\"v\":$raw}").getString("v")
                if (unquoted.isNotBlank()) {
                    saveOzayContextJson(unquoted)
                }
            } catch (_: Exception) {}
        }
    }

    private fun isPointInView(view: View, rawX: Float, rawY: Float): Boolean {
        if (!view.isShown) return false
        if (!view.getGlobalVisibleRect(touchRect)) return false
        return touchRect.contains(rawX.toInt(), rawY.toInt())
    }

    private fun openOzaySideMenu() {
        if (isFinishing || isDestroyed || !webPageLoaded) return
        webView.evaluateJavascript(OPEN_OZAY_MENU_JS, null)
    }

    private fun handleLeftSwipeOnMain() {
        if (isFinishing || isDestroyed) return
        if (!webPageLoaded) {
            openSkydivePanelSmooth()
            return
        }
        webView.evaluateJavascript(LEFT_SWIPE_MAIN_JS) { raw ->
            if (isFinishing || isDestroyed) return@evaluateJavascript
            if (raw == null || raw == "null" || raw.contains("open_skydive")) {
                openSkydivePanelSmooth()
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeTracking = ::skydivePanel.isInitialized && ::etKey.isInitialized && ::etQuickCmd.isInitialized
                swipeDownX = ev.rawX
                swipeDownY = ev.rawY
                swipeFromPanel = swipeTracking && skydivePanel.visibility == View.VISIBLE
                swipeStartedInInput = swipeFromPanel &&
                    (isPointInView(etKey, ev.rawX, ev.rawY) || isPointInView(etQuickCmd, ev.rawX, ev.rawY))
            }
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_CANCEL -> {
                swipeTracking = false
            }
            MotionEvent.ACTION_UP -> {
                if (swipeTracking) {
                    swipeTracking = false
                    val density = resources.displayMetrics.density
                    val screenWidth = resources.displayMetrics.widthPixels.toFloat()
                    if (!swipeFromPanel) {
                        val shouldOpenOzayMenu = UiGestureMath.isOzayMenuOpenSwipe(
                            startX = swipeDownX,
                            endX = ev.rawX,
                            startY = swipeDownY,
                            endY = ev.rawY,
                            screenWidthPx = screenWidth,
                            density = density
                        )
                        val shouldOpenSkydive = UiGestureMath.isPanelOpenSwipe(
                            startX = swipeDownX,
                            endX = ev.rawX,
                            startY = swipeDownY,
                            endY = ev.rawY,
                            screenWidthPx = screenWidth,
                            density = density
                        )
                        if (shouldOpenOzayMenu || shouldOpenSkydive) {
                            val cancelEv = MotionEvent.obtain(ev)
                            try {
                                cancelEv.action = MotionEvent.ACTION_CANCEL
                                super.dispatchTouchEvent(cancelEv)
                            } finally {
                                cancelEv.recycle()
                            }
                            if (shouldOpenOzayMenu) openOzaySideMenu() else handleLeftSwipeOnMain()
                            return true
                        }
                    } else if (!swipeStartedInInput) {
                        val shouldClosePanel = UiGestureMath.isPanelCloseSwipe(
                            startX = swipeDownX,
                            endX = ev.rawX,
                            startY = swipeDownY,
                            endY = ev.rawY,
                            density = density
                        )
                        if (shouldClosePanel) {
                            val cancelEv = MotionEvent.obtain(ev)
                            try {
                                cancelEv.action = MotionEvent.ACTION_CANCEL
                                super.dispatchTouchEvent(cancelEv)
                            } finally {
                                cancelEv.recycle()
                            }
                            closeSkydivePanelSmooth()
                            return true
                        }
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun openSkydivePanelSmooth() {
        val token = ++panelAnimToken
        skydivePanel.animate().withEndAction(null).cancel()
        syncOzayFromWebView()
        refreshStatus()
        val panelWidth = skydivePanel.width.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()
        if (skydivePanel.visibility != View.VISIBLE) {
            skydivePanel.translationX = panelWidth * 0.28f
            skydivePanel.alpha = 0f
            skydivePanel.visibility = View.VISIBLE
        }
        skydivePanel.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (token != panelAnimToken) return@withEndAction
                skydivePanel.translationX = 0f
                skydivePanel.alpha = 1f
            }
            .start()
    }

    private fun closeSkydivePanelSmooth() {
        val token = ++panelAnimToken
        skydivePanel.animate().withEndAction(null).cancel()
        if (skydivePanel.visibility != View.VISIBLE) {
            skydivePanel.translationX = 0f
            skydivePanel.alpha = 1f
            return
        }
        val panelWidth = skydivePanel.width.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()
        skydivePanel.animate()
            .translationX(panelWidth * 0.28f)
            .alpha(0f)
            .setDuration(200L)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                if (token != panelAnimToken) return@withEndAction
                skydivePanel.visibility = View.GONE
                skydivePanel.translationX = 0f
                skydivePanel.alpha = 1f
            }
            .start()
    }

    private fun setupSkydivePanel() {
        findViewById<View>(R.id.btnCloseSkydive).setOnClickListener {
            closeSkydivePanelSmooth()
        }

        findViewById<View>(R.id.btnSaveKey).setOnClickListener {
            val ok = GeminiAgentClient.saveKeyOrInvite(this, etKey.text.toString())
            Toast.makeText(
                this,
                if (ok) "Anahtar kaydedildi!" else "Geçerli bir OZAY kodu veya API anahtarı gir.",
                Toast.LENGTH_SHORT
            ).show()
            if (ok) etKey.text.clear()
            refreshStatus()
        }

        val runQuick = {
            val cmd = etQuickCmd.text.toString().trim()
            val svc = OzayAccessibilityService.instance
            when {
                cmd.isEmpty() -> Toast.makeText(this, "Önce bir komut yaz.", Toast.LENGTH_SHORT).show()
                svc == null -> Toast.makeText(this, "Önce 3. adımdan Erişilebilirlik iznini aç.", Toast.LENGTH_LONG).show()
                else -> {
                    syncOzayFromWebView()
                    etQuickCmd.text.clear()
                    closeSkydivePanelSmooth()
                    svc.runExternalGoal(cmd)
                }
            }
        }

        findViewById<View>(R.id.btnRunQuickCmd).setOnClickListener { runQuick() }
        etQuickCmd.setHorizontallyScrolling(false)
        etQuickCmd.setOnTouchListener { v, event ->
            if (v.canScrollVertically(1) || v.canScrollVertically(-1)) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            false
        }
        etQuickCmd.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                runQuick()
                true
            } else false
        }

        findViewById<View>(R.id.btnPermMic).setOnClickListener {
            val perms = mutableListOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CAMERA,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE
            )
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        }

        findViewById<View>(R.id.btnPermOverlay).setOnClickListener {
            val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(i)
        }

        findViewById<View>(R.id.btnPermAcc).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<View>(R.id.rowVisionMode).setOnClickListener {
            val next = !GeminiAgentClient.isAlwaysVision(this)
            GeminiAgentClient.setAlwaysVision(this, next)
            OzayAccessibilityService.instance?.syncVisionToggleUi()
            refreshStatus()
        }

        findViewById<View>(R.id.rowTtsMode).setOnClickListener {
            val next = !GeminiAgentClient.isTtsEnabled(this)
            GeminiAgentClient.setTtsEnabled(this, next)
            refreshStatus()
        }

        findViewById<View>(R.id.rowSpeedMode).setOnClickListener {
            val next = GeminiAgentClient.getActionSpeed(this).next()
            GeminiAgentClient.setActionSpeed(this, next)
            OzayAccessibilityService.instance?.syncSpeedToggleUi()
            refreshStatus()
        }

        findViewById<View>(R.id.btnCheckUpdate).setOnClickListener {
            UpdateChecker.checkForUpdates(this, silent = false) { label, hasUpdate ->
                applyUpdateBadge(label, hasUpdate)
            }
        }

        btnToggleBubble.setOnClickListener {
            val svc = OzayAccessibilityService.instance
            if (svc == null) {
                Toast.makeText(this, "Önce 3. adımdan Erişilebilirlik iznini aç.", Toast.LENGTH_LONG).show()
            } else if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Önce 2. adımdan Üstte Gösterme iznini aç.", Toast.LENGTH_LONG).show()
            } else {
                syncOzayFromWebView()
                svc.toggleOverlay()
                closeSkydivePanelSmooth()
            }
        }
    }

    private fun applyUpdateBadge(label: String, hasUpdate: Boolean) {
        badgeUpdate.text = label
        when {
            hasUpdate -> {
                badgeUpdate.background = makeBox("#26F59E0B", "#66F59E0B", 999)
                badgeUpdate.setTextColor(Color.parseColor("#FBBF24"))
            }
            label.contains("✓") -> {
                badgeUpdate.background = makeBox("#2610B981", "#6610B981", 999)
                badgeUpdate.setTextColor(Color.parseColor("#34D399"))
            }
            else -> {
                badgeUpdate.background = makeBox("#2638BDF8", "#6638BDF8", 999)
                badgeUpdate.setTextColor(Color.parseColor("#8AD8FF"))
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    override fun onStart() {
        super.onStart()
        if (!pomoReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                pomoWidgetReceiver,
                IntentFilter(PomodoroWidgetProvider.ACTION_POMO_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            pomoReceiverRegistered = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (pomoReceiverRegistered) {
            try {
                unregisterReceiver(pomoWidgetReceiver)
            } catch (_: IllegalArgumentException) {}
            pomoReceiverRegistered = false
        }
    }

    override fun onResume() {
        super.onResume()
        if (webPageLoaded && PomodoroStore.isDirtyForWeb(this)) {
            pushPomodoroStateToWebView()
        }
        syncOzayFromWebView()
        refreshStatus()
        startPeriodicKeySync()
        UpdateChecker.resumePendingInstallIfPermitted(this)
    }

    override fun onPause() {
        super.onPause()
        stopPeriodicKeySync()
        syncOzayFromWebView()
    }

    override fun onDestroy() {
        super.onDestroy()
        panelAnimToken++
        if (::skydivePanel.isInitialized) {
            skydivePanel.animate().withEndAction(null).cancel()
        }
        stopPeriodicKeySync()
        syncHandler.removeCallbacksAndMessages(null)
    }

    private fun setBadge(view: TextView, ok: Boolean, okText: String, warnText: String) {
        view.text = if (ok) okText else warnText
        view.background = if (ok) makeBox("#2610B981", "#6610B981", 999) else makeBox("#26F59E0B", "#66F59E0B", 999)
        view.setTextColor(Color.parseColor(if (ok) "#34D399" else "#FBBF24"))
    }

    private fun refreshStatus() {
        val hasKey = GeminiAgentClient.getApiKey(this).isNotEmpty()
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasCam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val hasContacts = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val hasCall = ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val allPerms = hasMic && hasCam && hasContacts && hasCall
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAcc = OzayAccessibilityService.instance != null

        setBadge(badgeKey, hasKey, "Hazır ✓", "Giriş Yap")
        val missingText = when {
            !hasMic -> "Mikrofon Eksik"
            !hasContacts -> "Rehber Eksik"
            !hasCam -> "Kamera Eksik"
            !hasCall -> "Arama Eksik"
            else -> "Tümü Açık ✓"
        }
        setBadge(badgeMic, allPerms, "Tümü Açık ✓", missingText)
        setBadge(badgeOverlay, hasOverlay, "Açık ✓", "Aç")
        setBadge(badgeAcc, hasAcc, "Aktif ✓", "Aç")

        val bubbleOn = OzayAccessibilityService.instance?.isOverlayVisible() == true
        btnToggleBubble.text = if (bubbleOn) "✦ Yüzen Skydive Balonunu Gizle" else "✦ Yüzen Skydive Balonunu Başlat"

        badgeVision.text = "⚡ Hızlı Mod"
        badgeVision.background = makeBox("#2638BDF8", "#6638BDF8", 999)
        badgeVision.setTextColor(Color.parseColor("#8AD8FF"))
        tvVisionSub.text = "Metin tabanlı hızlı JSON yönlendirici · Özay canlı veri köprüsü aktif"

        val ttsOn = GeminiAgentClient.isTtsEnabled(this)
        setBadge(badgeTts, ttsOn, "Açık", "Sessiz")

        val speed = GeminiAgentClient.getActionSpeed(this)
        badgeSpeed.text = "${speed.icon} ${speed.labelTr}"
        when (speed) {
            ActionSpeedProfile.SLOW -> {
                badgeSpeed.background = makeBox("#26F59E0B", "#66F59E0B", 999)
                badgeSpeed.setTextColor(Color.parseColor("#FBBF24"))
            }
            ActionSpeedProfile.NORMAL -> {
                badgeSpeed.background = makeBox("#2638BDF8", "#6638BDF8", 999)
                badgeSpeed.setTextColor(Color.parseColor("#8AD8FF"))
            }
            ActionSpeedProfile.TURBO -> {
                badgeSpeed.background = makeBox("#26A855F7", "#66A855F7", 999)
                badgeSpeed.setTextColor(Color.parseColor("#C084FC"))
            }
        }
    }

    companion object {
        const val EXTRA_REQUEST_CONTACTS_PERMISSION = "request_contacts_permission"
        private const val REQ_CONTACTS_PERMISSION = 102
        private const val OZAY_SYNC_JS =
            "(function(){" +
                "var keys=['playlists','musicPlat','contacts','notes','todos','homeworks','sched','schedProfile','cfg','timer'];" +
                "var out={};" +
                "for(var i=0;i<keys.length;i++){" +
                    "var k=keys[i];" +
                    "try{" +
                        "var v=localStorage.getItem(k);" +
                        "if(v!==null&&v!==undefined){" +
                            "try{out[k]=JSON.parse(v);}catch(_e){out[k]=v;}" +
                        "}" +
                    "}catch(_e){}" +
                "}" +
                "if(out.timer&&typeof out.timer==='object'){out.__timerExplicit=true;}" +
                "if(Object.keys(out).length===0)return '';" +
                "var s=JSON.stringify(out);" +
                "try{" +
                    "if(window.OzayBridge&&typeof window.OzayBridge.updateWidgetData==='function'){" +
                        "window.OzayBridge.updateWidgetData(s);" +
                    "}else if(window.OzayBridge&&typeof window.OzayBridge.syncOzayContext==='function'){" +
                        "window.OzayBridge.syncOzayContext(s);" +
                    "}" +
                "}catch(_e){}" +
                "return s;" +
            "})()"

        private const val OZAY_WIDGET_HOOK_JS =
            "(function(){" +
                "if(window.__ozayWidgetHookInstalled)return;" +
                "if(typeof Storage==='undefined'||!Storage.prototype)return;" +
                "window.__ozayWidgetHookInstalled=true;" +
                "var keys=['sched','schedProfile','homeworks','todos','notes','playlists','musicPlat','contacts','cfg','timer'];" +
                "var watched={};" +
                "for(var i=0;i<keys.length;i++){watched[keys[i]]=1;}" +
                "var removed={};" +
                "var timerMutated=false;" +
                "var timer=null;" +
                "function isWatched(k){return Object.prototype.hasOwnProperty.call(watched,String(k));}" +
                "function isLocal(ctx){try{return ctx===window.localStorage;}catch(_e){return false;}}" +
                "function pushNow(){" +
                    "if(timer!==null){clearTimeout(timer);timer=null;}" +
                    "try{" +
                        "var out={};" +
                        "var hasAny=false;" +
                        "for(var i=0;i<keys.length;i++){" +
                            "var k=keys[i];" +
                            "var v=window.localStorage.getItem(k);" +
                            "if(v!==null&&v!==undefined){" +
                                "hasAny=true;" +
                                "try{out[k]=JSON.parse(v);}catch(_e){out[k]=v;}" +
                            "}else if(Object.prototype.hasOwnProperty.call(removed,k)){" +
                                "hasAny=true;" +
                                "out[k]=null;" +
                            "}" +
                        "}" +
                        "if(timerMutated){" +
                            "out.__timerChanged=true;" +
                            "if(!Object.prototype.hasOwnProperty.call(out,'timer')){out.timer=null;}" +
                            "hasAny=true;" +
                        "}" +
                        "if(!hasAny){removed={};timerMutated=false;return;}" +
                        "var s=JSON.stringify(out);" +
                        "if(window.OzayBridge&&typeof window.OzayBridge.updateWidgetData==='function'){" +
                            "window.OzayBridge.updateWidgetData(s);" +
                            "removed={};" +
                            "timerMutated=false;" +
                        "}else if(window.OzayBridge&&typeof window.OzayBridge.syncOzayContext==='function'){" +
                            "window.OzayBridge.syncOzayContext(s);" +
                            "removed={};" +
                            "timerMutated=false;" +
                        "}" +
                    "}catch(_e){}" +
                "}" +
                "function scheduleSync(){" +
                    "if(timer!==null){clearTimeout(timer);}" +
                    "timer=setTimeout(pushNow,120);" +
                "}" +
                "var origSet=Storage.prototype.setItem;" +
                "if(typeof origSet==='function'){" +
                    "Storage.prototype.setItem=function(k,v){" +
                        "var res=origSet.apply(this,arguments);" +
                        "try{" +
                            "var ks=String(k);" +
                            "if(isLocal(this)&&isWatched(ks)){" +
                                "if(ks==='timer'){" +
                                    "if(!window.__ozaySuppressTimerSync){delete removed[ks];timerMutated=true;scheduleSync();}" +
                                "}else{" +
                                    "delete removed[ks];scheduleSync();" +
                                "}" +
                            "}" +
                        "}catch(_e){}" +
                        "return res;" +
                    "};" +
                "}" +
                "var origRemove=Storage.prototype.removeItem;" +
                "if(typeof origRemove==='function'){" +
                    "Storage.prototype.removeItem=function(k){" +
                        "var res=origRemove.apply(this,arguments);" +
                        "try{" +
                            "var ks=String(k);" +
                            "if(isLocal(this)&&isWatched(ks)){" +
                                "if(ks==='timer'){" +
                                    "if(!window.__ozaySuppressTimerSync){removed[ks]=1;timerMutated=true;scheduleSync();}" +
                                "}else{" +
                                    "removed[ks]=1;scheduleSync();" +
                                "}" +
                            "}" +
                        "}catch(_e){}" +
                        "return res;" +
                    "};" +
                "}" +
                "var origClear=Storage.prototype.clear;" +
                "if(typeof origClear==='function'){" +
                    "Storage.prototype.clear=function(){" +
                        "var res=origClear.apply(this,arguments);" +
                        "try{" +
                            "if(isLocal(this)){" +
                                "for(var i=0;i<keys.length;i++){" +
                                    "var ck=keys[i];" +
                                    "if(ck==='timer'){" +
                                        "if(!window.__ozaySuppressTimerSync){removed[ck]=1;timerMutated=true;}" +
                                    "}else{" +
                                        "removed[ck]=1;" +
                                    "}" +
                                "}" +
                                "scheduleSync();" +
                            "}" +
                        "}catch(_e){}" +
                        "return res;" +
                    "};" +
                "}" +
                "try{" +
                    "window.addEventListener('storage',function(e){" +
                        "try{" +
                            "if(e&&e.storageArea&&!isLocal(e.storageArea))return;" +
                            "if(!e||e.key===null){" +
                                "for(var i=0;i<keys.length;i++){" +
                                    "var sk=keys[i];" +
                                    "if(sk==='timer'){" +
                                        "if(!window.__ozaySuppressTimerSync){removed[sk]=1;timerMutated=true;}" +
                                    "}else{" +
                                        "removed[sk]=1;" +
                                    "}" +
                                "}" +
                                "scheduleSync();" +
                            "}else if(isWatched(e.key)){" +
                                "var ek=String(e.key);" +
                                "if(ek==='timer'){" +
                                    "if(!window.__ozaySuppressTimerSync){" +
                                        "if(e.newValue===null){removed[ek]=1;}else{delete removed[ek];}" +
                                        "timerMutated=true;" +
                                        "scheduleSync();" +
                                    "}" +
                                "}else{" +
                                    "if(e.newValue===null){removed[ek]=1;}else{delete removed[ek];}" +
                                    "scheduleSync();" +
                                "}" +
                            "}" +
                        "}catch(_e){}" +
                    "});" +
                "}catch(_e){}" +
                "try{" +
                    "document.addEventListener('visibilitychange',function(){" +
                        "try{if(document.visibilityState==='hidden'){pushNow();}else{scheduleSync();}}catch(_e){}" +
                    "});" +
                "}catch(_e){}" +
            "})()"

        private const val FOCUS_CHAT_INPUT_JS =
            "(function(){" +
                "try{" +
                    "var el=document.querySelector('#msg, #chatInput, #chat-input, #prompt, textarea, input[type=\"text\"], input:not([type])');" +
                    "if(!el)return false;" +
                    "try{el.scrollIntoView({block:'center'});}catch(_s){if(typeof el.scrollIntoView==='function')el.scrollIntoView();}" +
                    "if(typeof el.click==='function'){el.click();}" +
                    "if(typeof el.focus==='function'){el.focus();}" +
                    "return true;" +
                "}catch(_e){return false;}" +
            "})()"

        private const val OZAY_UI_CLEANUP_JS =
            "(function(){" +
                "try{" +
                    "if(typeof document==='undefined')return;" +
                    "var styleId='ozay-android-ui-cleanup';" +
                    "if(!document.getElementById(styleId)){" +
                        "var st=document.createElement('style');" +
                        "st.id=styleId;" +
                        "st.textContent='#top-cloud-btn,#top-cloud-btn.show,#cloud-pop,#cloud-pop.open{display:none!important;visibility:hidden!important;pointer-events:none!important;}';" +
                        "var host=document.head||document.documentElement;" +
                        "if(host)host.appendChild(st);" +
                    "}" +
                    "var cp=document.getElementById('cloud-pop');" +
                    "if(cp&&cp.classList){cp.classList.remove('open');}" +
                    "if(!window.__ozayAndroidSwipeGuardInstalled){" +
                        "window.__ozaySwipeBlocked=false;" +
                        "document.addEventListener('touchstart',function(e){" +
                            "try{" +
                                "var t=e&&e.target;" +
                                "if(t&&t.nodeType!==1&&t.parentElement){t=t.parentElement;}" +
                                "window.__ozaySwipeBlocked=!!(t&&t.closest&&t.closest('.sw-strip,.chips,.mtbl-wrap,input,textarea,select'));" +
                            "}catch(_e){window.__ozaySwipeBlocked=false;}" +
                        "},{passive:true,capture:true});" +
                        "window.__ozayAndroidSwipeGuardInstalled=true;" +
                    "}" +
                "}catch(_e){}" +
            "})()"

        private const val OPEN_OZAY_MENU_JS =
            "(function(){" +
                "try{" +
                    "if(window.__ozaySwipeBlocked||(typeof vmodeOpen!=='undefined'&&vmodeOpen))return 'blocked';" +
                    "var dr=document.getElementById('drawer');" +
                    "if(dr&&dr.classList&&dr.classList.contains('open'))return 'noop';" +
                    "if(typeof dw==='function'){" +
                        "dw(1);" +
                        "if(typeof pushBackGuard==='function'){try{pushBackGuard(1);}catch(_e){}}" +
                        "return 'opened';" +
                    "}" +
                    "var sc=document.getElementById('scrim');" +
                    "if(dr&&dr.classList){" +
                        "dr.classList.add('open');" +
                        "if(sc&&sc.classList)sc.classList.add('open');" +
                        "return 'opened';" +
                    "}" +
                    "var mn=document.getElementById('menu');" +
                    "if(mn&&typeof mn.click==='function'){" +
                        "mn.click();" +
                        "return 'opened';" +
                    "}" +
                    "return 'noop';" +
                "}catch(_e){return 'noop';}" +
            "})()"

        private const val LEFT_SWIPE_MAIN_JS =
            "(function(){" +
                "try{" +
                    "var dr=document.getElementById('drawer');" +
                    "if(dr&&dr.classList&&dr.classList.contains('open')){" +
                        "if(typeof dw==='function'){" +
                            "try{dw(0);}catch(_e){" +
                                "dr.classList.remove('open');" +
                                "var scFallback=document.getElementById('scrim');" +
                                "if(scFallback&&scFallback.classList)scFallback.classList.remove('open');" +
                            "}" +
                        "}else{" +
                            "dr.classList.remove('open');" +
                            "var sc=document.getElementById('scrim');" +
                            "if(sc&&sc.classList)sc.classList.remove('open');" +
                        "}" +
                        "return 'closed_drawer';" +
                    "}" +
                    "if(window.__ozaySwipeBlocked||(typeof vmodeOpen!=='undefined'&&vmodeOpen))return 'blocked';" +
                    "return 'open_skydive';" +
                "}catch(_e){return 'open_skydive';}" +
            "})()"
    }
}
