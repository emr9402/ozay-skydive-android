package com.emr9402.ozayskydive

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etKey = findViewById<EditText>(R.id.etKey)
        tvStatus = findViewById(R.id.tvStatus)

        if (GeminiAgentClient.getApiKey(this).isNotEmpty()) {
            etKey.hint = "Anahtar kayıtlı (değiştirmek için yenisini gir)"
        }

        findViewById<Button>(R.id.btnSaveKey).setOnClickListener {
            val ok = GeminiAgentClient.saveKeyOrInvite(this, etKey.text.toString())
            Toast.makeText(this, if (ok) "Anahtar kaydedildi!" else "Geçerli bir OZAY kodu veya API anahtarı gir.", Toast.LENGTH_SHORT).show()
            if (ok) etKey.text.clear()
            refreshStatus()
        }

        findViewById<Button>(R.id.btnPermMic).setOnClickListener {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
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
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val hasKey = GeminiAgentClient.getApiKey(this).isNotEmpty()
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAcc = OzayAccessibilityService.instance != null
        tvStatus.text = buildString {
            append("• Anahtar: ").append(if (hasKey) "Kayıtlı ✓" else "Girilmedi ✗").append('
')
            append("• Mikrofon: ").append(if (hasMic) "Açık ✓" else "Kapalı ✗").append('
')
            append("• Üstte Göster: ").append(if (hasOverlay) "Açık ✓" else "Kapalı ✗").append('
')
            append("• Ekran Kontrolü (Erişilebilirlik): ").append(if (hasAcc) "Aktif ✓" else "Kapalı ✗")
        }
    }
}
