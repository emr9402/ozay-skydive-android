package com.emr9402.ozayskydive

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var skydivePanel: ScrollView
    private lateinit var tvStatus: TextView
    private lateinit var etKey: EditText
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val uris = WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data)
            fileCallback?.onReceiveValue(uris)
            fileCallback = null
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        skydivePanel = findViewById(R.id.skydivePanel)
        tvStatus = findViewById(R.id.tvStatus)
        etKey = findViewById(R.id.etKey)

        requestCorePermissionsIfNeeded()
        setupWebView()
        setupSkydivePanel()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (skydivePanel.visibility == View.VISIBLE) {
                    skydivePanel.visibility = View.GONE
                } else if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    private fun requestCorePermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA)
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("https://emr9402.github.io/")) return false
                return try {
                    val intent = if (url.startsWith("intent://")) {
                        Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    } else {
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    }
                    startActivity(intent)
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                syncKeyFromWebView()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                runOnUiThread {
                    request?.grant(request.resources)
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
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

    private fun syncKeyFromWebView() {
        webView.evaluateJavascript("(function(){try{return localStorage.getItem('cfg')||''}catch(e){return ''}})()") { raw ->
            try {
                if (raw == null || raw == "null" || raw.length < 4) return@evaluateJavascript
                val unquoted = JSONObject("{"v":$raw}").getString("v")
                if (unquoted.isNotBlank()) {
                    val cfg = JSONObject(unquoted)
                    val key = cfg.optString("key", "").trim()
                    if (key.isNotEmpty() && GeminiAgentClient.getApiKey(this) != key) {
                        GeminiAgentClient.saveKeyOrInvite(this, key)
                        refreshStatus()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun setupSkydivePanel() {
        findViewById<Button>(R.id.btnOpenSkydive).setOnClickListener {
            syncKeyFromWebView()
            refreshStatus()
            skydivePanel.visibility = View.VISIBLE
        }

        findViewById<Button>(R.id.btnCloseSkydive).setOnClickListener {
            skydivePanel.visibility = View.GONE
        }

        findViewById<Button>(R.id.btnSaveKey).setOnClickListener {
            val ok = GeminiAgentClient.saveKeyOrInvite(this, etKey.text.toString())
            Toast.makeText(
                this,
                if (ok) "Anahtar kaydedildi!" else "Geçerli bir OZAY kodu veya API anahtarı gir.",
                Toast.LENGTH_SHORT
            ).show()
            if (ok) etKey.text.clear()
            refreshStatus()
        }

        findViewById<Button>(R.id.btnPermMic).setOnClickListener {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA),
                101
            )
        }

        findViewById<Button>(R.id.btnPermOverlay).setOnClickListener {
            val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(i)
        }

        findViewById<Button>(R.id.btnPermAcc).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnToggleBubble).setOnClickListener {
            val svc = OzayAccessibilityService.instance
            if (svc == null) {
                Toast.makeText(this, "Önce 3. adımdan Erişilebilirlik iznini aç.", Toast.LENGTH_LONG).show()
            } else if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Önce 2. adımdan Üstte Göster iznini aç.", Toast.LENGTH_LONG).show()
            } else {
                svc.toggleOverlay()
                skydivePanel.visibility = View.GONE
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncKeyFromWebView()
        refreshStatus()
    }

    private fun refreshStatus() {
        val hasKey = GeminiAgentClient.getApiKey(this).isNotEmpty()
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAcc = OzayAccessibilityService.instance != null
        tvStatus.text = buildString {
            append("• Anahtar: ").append(if (hasKey) "Kayıtlı ✓" else "Özay'a giriş yapınca otomatik alınır").append('
')
            append("• Mikrofon: ").append(if (hasMic) "Açık ✓" else "Kapalı ✗").append('
')
            append("• Üstte Göster: ").append(if (hasOverlay) "Açık ✓" else "Kapalı ✗").append('
')
            append("• Ekran Kontrolü (Erişilebilirlik): ").append(if (hasAcc) "Aktif ✓" else "Kapalı ✗")
        }
    }
}
