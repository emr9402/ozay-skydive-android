package com.emr9402.ozayskydive

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class ReleaseInfo(
    val tagName: String,
    val versionCode: Int,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkName: String,
    val apkSizeBytes: Long
)

object UpdateChecker {
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/emr9402/ozay-skydive-android/releases/latest"
    private const val PREFERRED_APK_NAME = "ozay-skydive.apk"
    private const val MIN_VALID_APK_BYTES = 100L * 1024L
    private const val MAX_REDIRECTS = 6

    private val MINOR_TAG_REGEX = Regex("^v?\\d+\\.(\\d+)", RegexOption.IGNORE_CASE)
    private val SIMPLE_TAG_REGEX = Regex("^v?(\\d+)$", RegexOption.IGNORE_CASE)

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val executor by lazy { Executors.newSingleThreadExecutor() }
    private val checking = AtomicBoolean(false)
    private val downloading = AtomicBoolean(false)
    private val cancelDownload = AtomicBoolean(false)

    @Volatile
    private var pendingInstallRelease: ReleaseInfo? = null
    private var activeDialogRef: WeakReference<Dialog>? = null

    fun parseVersionCodeFromTag(tag: String): Int? {
        val cleaned = tag.trim()
        if (cleaned.isEmpty()) return null
        MINOR_TAG_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        SIMPLE_TAG_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return null
    }

    fun parseLatestReleaseJson(jsonText: String): ReleaseInfo? {
        return try {
            val obj = JSONObject(jsonText)
            if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) {
                return null
            }
            val tag = obj.optString("tag_name", "").trim()
            val versionCode = parseVersionCodeFromTag(tag) ?: return null
            val notes = obj.optString("body", "").trim()
            val assets = obj.optJSONArray("assets") ?: return null

            var preferredUrl = ""
            var preferredName = ""
            var preferredSize = 0L

            var fallbackUrl = ""
            var fallbackName = ""
            var fallbackSize = 0L

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "").trim()
                val dlUrl = asset.optString("browser_download_url", "").trim()
                val size = asset.optLong("size", 0L)
                if (dlUrl.isEmpty() || !name.lowercase(Locale.ROOT).endsWith(".apk")) continue
                if (name.equals(PREFERRED_APK_NAME, ignoreCase = true)) {
                    preferredUrl = dlUrl
                    preferredName = name
                    preferredSize = size
                    break
                }
                if (fallbackUrl.isEmpty()) {
                    fallbackUrl = dlUrl
                    fallbackName = name
                    fallbackSize = size
                }
            }

            val chosenUrl = preferredUrl.ifEmpty { fallbackUrl }
            val chosenName = preferredName.ifEmpty { fallbackName }
            val chosenSize = if (preferredUrl.isNotEmpty()) preferredSize else fallbackSize
            if (chosenUrl.isEmpty()) return null

            ReleaseInfo(
                tagName = tag,
                versionCode = versionCode,
                releaseNotes = notes,
                apkDownloadUrl = chosenUrl,
                apkName = chosenName,
                apkSizeBytes = chosenSize
            )
        } catch (_: Exception) {
            null
        }
    }

    fun checkForUpdates(
        activity: Activity,
        silent: Boolean,
        onStatus: ((label: String, hasUpdate: Boolean) -> Unit)? = null
    ) {
        if (downloading.get()) {
            if (!silent) {
                Toast.makeText(activity, "Güncelleme zaten indiriliyor...", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!checking.compareAndSet(false, true)) {
            if (!silent) {
                Toast.makeText(activity, "Güncelleme kontrol ediliyor...", Toast.LENGTH_SHORT).show()
            }
            return
        }

        val activityRef = WeakReference(activity)
        if (!silent) {
            mainHandler.post { onStatus?.invoke("Kontrol ediliyor...", false) }
        }

        executor.execute {
            try {
                val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "OzaySkydive-Android/${BuildConfig.VERSION_NAME}")
                    connectTimeout = 8000
                    readTimeout = 12000
                }
                val code: Int
                val body: String
                try {
                    code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    body = if (stream != null) {
                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                    } else {
                        ""
                    }
                } finally {
                    conn.disconnect()
                }

                if (code !in 200..299) {
                    handleCheckFailure(activityRef, silent, onStatus)
                    return@execute
                }

                val release = parseLatestReleaseJson(body)
                mainHandler.post {
                    val act = activityRef.get() ?: return@post
                    if (act.isFinishing || act.isDestroyed) return@post

                    if (release != null && release.versionCode > BuildConfig.VERSION_CODE) {
                        onStatus?.invoke("Yeni: ${release.tagName}", true)
                        showUpdateDialog(act, release)
                    } else {
                        onStatus?.invoke("Güncel ✓", false)
                        if (!silent) {
                            Toast.makeText(act, "Uygulama güncel (v${BuildConfig.VERSION_NAME}).", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } catch (_: Exception) {
                handleCheckFailure(activityRef, silent, onStatus)
            } finally {
                checking.set(false)
            }
        }
    }

    fun resumePendingInstallIfPermitted(activity: Activity) {
        val release = pendingInstallRelease ?: return
        if (!activity.packageManager.canRequestPackageInstalls()) return
        pendingInstallRelease = null
        if (activity.isFinishing || activity.isDestroyed) return
        showUpdateDialog(activity, release, autoStartDownload = true)
    }

    private fun handleCheckFailure(
        activityRef: WeakReference<Activity>,
        silent: Boolean,
        onStatus: ((label: String, hasUpdate: Boolean) -> Unit)?
    ) {
        if (silent) return
        mainHandler.post {
            onStatus?.invoke("Kontrol Et", false)
            val act = activityRef.get() ?: return@post
            if (!act.isFinishing && !act.isDestroyed) {
                Toast.makeText(
                    act,
                    "Güncelleme kontrol edilemedi. İnternet bağlantını kontrol et.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun dp(activity: Activity, v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics
    ).toInt()

    private fun formatMb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

    private fun dismissActiveDialog() {
        try {
            activeDialogRef?.get()?.dismiss()
        } catch (_: Exception) {}
        activeDialogRef = null
    }

    private fun showUpdateDialog(
        activity: Activity,
        release: ReleaseInfo,
        autoStartDownload: Boolean = false
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        dismissActiveDialog()

        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(true)
            setCanceledOnTouchOutside(false)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(activity, 20)
            val padV = dp(activity, 18)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#F00D1322"), Color.parseColor("#F0181532"))
            ).apply {
                cornerRadius = dp(activity, 22).toFloat()
                setStroke(dp(activity, 1), Color.parseColor("#668AD8FF"))
            }
        }

        val titleTv = TextView(activity).apply {
            text = "✨ Yeni Özay Skydive Güncellemesi Hazır"
            setTextColor(Color.parseColor("#E8F6FF"))
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setLineSpacing(dp(activity, 2).toFloat(), 1f)
        }

        val versionText = buildString {
            append("Mevcut: v").append(BuildConfig.VERSION_NAME)
            append("  →  Yeni: ").append(release.tagName)
            if (release.apkSizeBytes > 0L) {
                append(" (").append(formatMb(release.apkSizeBytes)).append(")")
            }
        }
        val versionTv = TextView(activity).apply {
            text = versionText
            setTextColor(Color.parseColor("#8AD8FF"))
            textSize = 13f
            setPadding(0, dp(activity, 8), 0, 0)
        }

        card.addView(titleTv)
        card.addView(versionTv)

        val notesSnippet = release.releaseNotes
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(4)
            .joinToString("\n")
            .take(220)
        if (notesSnippet.isNotEmpty()) {
            val notesTv = TextView(activity).apply {
                text = notesSnippet
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 12.5f
                setPadding(0, dp(activity, 8), 0, 0)
                setLineSpacing(dp(activity, 2).toFloat(), 1f)
            }
            card.addView(notesTv)
        }

        val progressContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(activity, 14), 0, 0)
        }

        val progressTv = TextView(activity).apply {
            text = "İndirme başlatılıyor..."
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
        }

        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(activity, 8)
            ).apply { topMargin = dp(activity, 8) }
        }

        progressContainer.addView(progressTv)
        progressContainer.addView(progressBar)
        card.addView(progressContainer)

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(activity, 18) }
        }

        val btnLater = TextView(activity).apply {
            text = "Sonra"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF1A2234"))
                cornerRadius = dp(activity, 14).toFloat()
                setStroke(dp(activity, 1), Color.parseColor("#3394A3B8"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(activity, 44), 1f).apply {
                marginEnd = dp(activity, 8)
            }
        }

        val btnUpdate = TextView(activity).apply {
            text = "Şimdi Güncelle"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#FF38BDF8"),
                    Color.parseColor("#FF4F7DF3"),
                    Color.parseColor("#FF8B5CF6")
                )
            ).apply {
                cornerRadius = dp(activity, 14).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(activity, 44), 1.35f)
        }

        btnRow.addView(btnLater)
        btnRow.addView(btnUpdate)
        card.addView(btnRow)

        val startDownloadFlow = {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                pendingInstallRelease = release
                Toast.makeText(
                    activity,
                    "Güncelleme için 'Bu kaynaktan izin ver' iznini aç; geri dönünce indirme başlayacak.",
                    Toast.LENGTH_LONG
                ).show()
                openUnknownSourcesSettings(activity)
                dialog.dismiss()
            } else {
                btnUpdate.visibility = View.GONE
                btnLater.text = "İptal"
                (btnLater.layoutParams as LinearLayout.LayoutParams).marginEnd = 0
                progressContainer.visibility = View.VISIBLE
                dialog.setCancelable(false)
                startApkDownload(activity, release, dialog, progressTv, progressBar)
            }
        }

        btnLater.setOnClickListener {
            if (downloading.get()) {
                cancelDownload.set(true)
            }
            dialog.dismiss()
        }
        btnUpdate.setOnClickListener { startDownloadFlow() }

        dialog.setContentView(card)
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.90f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.setOnDismissListener {
            if (activeDialogRef?.get() === dialog) activeDialogRef = null
        }
        activeDialogRef = WeakReference(dialog)
        dialog.show()

        if (autoStartDownload) {
            startDownloadFlow()
        }
    }

    private fun openUnknownSourcesSettings(activity: Activity) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(intent)
        } catch (_: Exception) {
            try {
                activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            } catch (_: Exception) {}
        }
    }

    private fun openUrlWithRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0 until MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "OzaySkydive-Android/${BuildConfig.VERSION_NAME}")
                connectTimeout = 10000
                readTimeout = 25000
            }
            val code = conn.responseCode
            if (code in listOf(
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308
                )
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw RuntimeException("Yönlendirme adresi boş.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            return conn
        }
        throw RuntimeException("Çok fazla yönlendirme.")
    }

    private fun isValidApkFile(file: File): Boolean {
        if (!file.exists() || file.length() < MIN_VALID_APK_BYTES) return false
        return try {
            FileInputStream(file).use { fis ->
                val b0 = fis.read()
                val b1 = fis.read()
                b0 == 0x50 && b1 == 0x4B // ZIP / APK magic bytes "PK"
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun startApkDownload(
        activity: Activity,
        release: ReleaseInfo,
        dialog: Dialog,
        progressTv: TextView,
        progressBar: ProgressBar
    ) {
        if (!downloading.compareAndSet(false, true)) return
        cancelDownload.set(false)
        val activityRef = WeakReference(activity)
        val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
        val tmpFile = File(updatesDir, "$PREFERRED_APK_NAME.tmp")
        val finalFile = File(updatesDir, PREFERRED_APK_NAME)

        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                if (tmpFile.exists()) tmpFile.delete()
                conn = openUrlWithRedirects(release.apkDownloadUrl)
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw RuntimeException("HTTP $code")
                }

                val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                var downloadedBytes = 0L
                var lastUiUpdateMs = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            if (cancelDownload.get()) {
                                throw InterruptedException("CANCELLED")
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdateMs >= 100L) {
                                lastUiUpdateMs = now
                                val snapshot = downloadedBytes
                                mainHandler.post {
                                    if (!dialog.isShowing) return@post
                                    if (totalBytes > 0L) {
                                        val pct = ((snapshot * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                        progressBar.isIndeterminate = false
                                        progressBar.progress = pct
                                        progressTv.text = "İndiriliyor... %$pct (${formatMb(snapshot)} / ${formatMb(totalBytes)})"
                                    } else {
                                        progressBar.isIndeterminate = true
                                        progressTv.text = "İndiriliyor... ${formatMb(snapshot)}"
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (!isValidApkFile(tmpFile)) {
                    throw RuntimeException("İndirilen APK geçersiz.")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }

                mainHandler.post {
                    try { if (dialog.isShowing) dialog.dismiss() } catch (_: Exception) {}
                    val act = activityRef.get() ?: return@post
                    if (!act.isFinishing && !act.isDestroyed) {
                        launchPackageInstaller(act, finalFile)
                    }
                }
            } catch (_: InterruptedException) {
                tmpFile.delete()
                mainHandler.post {
                    try { if (dialog.isShowing) dialog.dismiss() } catch (_: Exception) {}
                    val act = activityRef.get() ?: return@post
                    if (!act.isFinishing && !act.isDestroyed) {
                        Toast.makeText(act, "İndirme iptal edildi.", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                tmpFile.delete()
                mainHandler.post {
                    try { if (dialog.isShowing) dialog.dismiss() } catch (_: Exception) {}
                    val act = activityRef.get() ?: return@post
                    if (!act.isFinishing && !act.isDestroyed) {
                        Toast.makeText(
                            act,
                            "Güncelleme indirilemedi. Daha sonra tekrar dene.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
                downloading.set(false)
            }
        }
    }

    private fun launchPackageInstaller(activity: Activity, apkFile: File) {
        try {
            val apkUri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val resolved = activity.packageManager.queryIntentActivities(
                intent,
                PackageManager.MATCH_DEFAULT_ONLY
            )
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                activity.grantUriPermission(pkg, apkUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(
                activity,
                "Paket yükleyici açılamadı. Dosyayı tekrar indirmeyi dene.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
