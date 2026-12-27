package com.pccommandcenter.mobile

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.WifiInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("pccc_mobile", MODE_PRIVATE) }
    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var liveStatus: TextView
    private lateinit var topBar: LinearLayout
    private var keepAwake = false
    private var screenPageActive = false
    private var alwaysAwake = false

    private val scanner = registerForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (contents == null) {
            if (prefs.getString("host", null).isNullOrBlank()) showFirstConnectionChooser()
            return@registerForActivityResult
        }
        acceptQr(contents)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 11, 15)
        window.navigationBarColor = Color.rgb(9, 11, 15)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6))
            setBackgroundColor(Color.rgb(15, 18, 24))
        }
        val title = TextView(this).apply {
            text = "PULSE"
            textSize = 16f
            setTextColor(Color.rgb(65, 210, 255))
            setTypeface(null, android.graphics.Typeface.BOLD)
            setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.rgb(0, 170, 255))
            setPadding(dp(6))
        }
        status = TextView(this).apply {
            text = "Не подключено"
            textSize = 11f
            setTextColor(Color.rgb(150, 160, 175))
            gravity = Gravity.CENTER_VERTICAL
        }
        liveStatus = TextView(this).apply {
            text = "● LIVE · --:--:--"
            textSize = 10f
            setTextColor(Color.rgb(65, 205, 135))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5))
        }
        
        val scan = smallButton("▦ QR") { startScanner() }
        val awake = android.widget.Switch(this).apply { text = "Экран"; textSize = 11f; setTextColor(Color.WHITE); isChecked = alwaysAwake; setOnCheckedChangeListener { _, enabled -> alwaysAwake = enabled; updateKeepAwake(); Toast.makeText(this@MainActivity, if (enabled) "Экран останется включённым" else "Обычный режим экрана", Toast.LENGTH_SHORT).show() } }
        topBar.addView(title, LinearLayout.LayoutParams(0, dp(36), 1f))
        val statusColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(status)
            addView(liveStatus)
        }
        topBar.addView(statusColumn)

        topBar.addView(scan)
        topBar.addView(awake)
        web = WebView(this).apply {
            setBackgroundColor(Color.rgb(9, 11, 15))
            this.settings.javaScriptEnabled = true
            this.settings.domStorageEnabled = true
            this.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            this.settings.minimumFontSize = 1
            clearCache(true)
            this.settings.loadsImagesAutomatically = true
            this.settings.allowContentAccess = true
            this.settings.javaScriptCanOpenWindowsAutomatically = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    if (uri.host == "github.com" || uri.host == "www.github.com") {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                        startActivity(android.content.Intent.createChooser(intent, "Открыть ссылку через"))
                        return true
                    }
                    return false
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    status.text = "Подключено"
                }
                override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                    if (request?.isForMainFrame == true) status.text = "Нет связи с ПК"
                }
            }
            webChromeClient = WebChromeClient()
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        }
        root.addView(topBar)
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION), 1001)
        }
        val savedHost = prefs.getString("host", null)
        if (savedHost.isNullOrBlank()) showFirstConnectionChooser() else loadPanel(savedHost, prefs.getString("token", "") ?: "")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 17f
        minWidth = dp(36)
        minimumWidth = dp(36)
        minHeight = dp(34)
        minimumHeight = dp(34)
        setPadding(dp(4))
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { action() }
    }

    private fun showFirstConnectionChooser() {
        AlertDialog.Builder(this)
            .setTitle("Добро пожаловать в PULSE")
            .setMessage("Выбери способ подключения к компьютеру")
            .setPositiveButton("▦  Сканировать QR-код") { _, _ -> startScanner() }
            .setNegativeButton("Ввести адрес вручную") { _, _ -> showConnectionDialog() }
            .setCancelable(false)
            .show()
    }

    private fun showConnectionDialog() {
        val hostInput = EditText(this).apply {
            hint = "IP ПК, например 192.168.0.16:8765"
            setSingleLine(true)
            setText(prefs.getString("host", "192.168.0.16:8765"))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val tokenInput = EditText(this).apply {
            hint = "Код управления (из окна запуска ПК)"
            setSingleLine(true)
            setText(prefs.getString("token", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20))
            addView(hostInput)
            addView(tokenInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Подключение к компьютеру")
            .setMessage("Убедись, что телефон и ПК находятся в одной Wi-Fi сети, а PC Command Center запущен на компьютере.")
            .setView(layout)
            .setPositiveButton("Подключить") { _, _ ->
                val host = normalizeHost(hostInput.text.toString())
                val token = tokenInput.text.toString().trim()
                if (host == null) {
                    Toast.makeText(this, "Укажи адрес вида 192.168.0.16:8765", Toast.LENGTH_LONG).show()
                } else {
                    prefs.edit().putString("host", host).putString("token", token).apply()
                    loadPanel(host, token)
                }
            }
            .setNeutralButton("Сканировать QR") { _, _ -> startScanner() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun normalizeHost(raw: String): String? {
        var value = raw.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (value.isBlank() || value.contains('/') || value.contains(' ')) return null
        if (!value.contains(':')) value += ":8765"
        return value
    }

    private fun loadPanel(host: String, token: String) {
        val cleanHost = normalizeHost(host) ?: return
        status.text = "Подключаемся…"
        val url = "http://$cleanHost/" + if (token.isNotBlank()) "#token=${java.net.URLEncoder.encode(token, "UTF-8")}" else ""
        web.loadUrl(url)
    }

    private fun startScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Отсканируй QR-код PC Command Center на экране ПК")
            setBeepEnabled(false)
            setOrientationLocked(true)
            setCaptureActivity(PortraitCaptureActivity::class.java)
        }
        scanner.launch(options)
    }

    private fun acceptQr(contents: String) {
        try {
            val uri = android.net.Uri.parse(contents)
            val host = uri.authority ?: throw IllegalArgumentException()
            val token = uri.getQueryParameter("token") ?: uri.fragment?.let {
                android.net.Uri.parse("https://local/?${it.removePrefix("#")}").getQueryParameter("token")
            }.orEmpty()
            val cleanHost = normalizeHost(host) ?: throw IllegalArgumentException()
            prefs.edit().putString("host", cleanHost).putString("token", token).apply()
            loadPanel(cleanHost, token)
        } catch (_: Exception) {
            Toast.makeText(this, "QR-код не распознан. Введи адрес и код вручную.", Toast.LENGTH_LONG).show()
            if (prefs.getString("host", null).isNullOrBlank()) showFirstConnectionChooser()
        }
    }


    private fun comparePulseVersions(a: String, b: String): Int {
        val x = a.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val y = b.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val left = x.getOrElse(i) { 0 }
            val right = y.getOrElse(i) { 0 }
            if (left != right) return left.compareTo(right)
        }
        return 0
    }

    private fun checkPulseUpdates() {
        Thread {
            val result = JSONObject()
            var connection: HttpURLConnection? = null
            try {
                connection = URL("https://api.github.com/repos/ilyaschbnd-design/PULSE-Releases/releases/latest").openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "PULSE-Android")
                val data = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val latest = data.optString("tag_name").removePrefix("v")
                val assets = data.optJSONArray("assets") ?: throw Exception("В релизе нет APK")
                var apkUrl = ""
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name").endsWith(".apk", true)) {
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                }
                if (latest.isBlank() || apkUrl.isBlank()) throw Exception("В релизе не найден APK")
                val current = packageManager.getPackageInfo(packageName, 0).versionName ?: "1.1"
                result.put("ok", true)
                result.put("current", current)
                result.put("latest", latest)
                result.put("updateAvailable", comparePulseVersions(latest, current) > 0)
                result.put("downloadUrl", apkUrl)
                result.put("releaseUrl", data.optString("html_url"))
            } catch (e: Exception) {
                result.put("ok", false)
                result.put("error", e.message ?: "Ошибка проверки")
            } finally {
                connection?.disconnect()
            }
            runOnUiThread {
                if (::web.isInitialized) web.evaluateJavascript("window.onPulseUpdateCheck && window.onPulseUpdateCheck($result)", null)
            }
        }.start()
    }

    private fun downloadPulseUpdate(downloadUrl: String) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val uri = Uri.parse(downloadUrl)
                if (uri.scheme != "https" || uri.host != "github.com" && uri.host != "release-assets.githubusercontent.com") throw Exception("Недопустимый источник APK")
                connection = URL(downloadUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 20000
                connection.readTimeout = 60000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "PULSE-Android")
                if (connection.responseCode !in 200..299) throw Exception("Ошибка загрузки: HTTP ${connection.responseCode}")
                val folder = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: throw Exception("Нет папки для загрузки")
                if (!folder.exists()) folder.mkdirs()
                val apk = File(folder, "PULSE-update.apk")
                connection.inputStream.use { input -> FileOutputStream(apk).use { output -> input.copyTo(output) } }
                if (apk.length() < 100000) throw Exception("Файл APK слишком маленький или повреждён")
                runOnUiThread {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                            Toast.makeText(this, "Разреши установку приложений для PULSE", Toast.LENGTH_LONG).show()
                            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                            return@runOnUiThread
                        }
                        val contentUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apk)
                        val install = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(contentUri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(install)
                    } catch (e: Exception) {
                        Toast.makeText(this, "Не удалось открыть установщик: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Ошибка обновления: ${e.message}", Toast.LENGTH_LONG).show() }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }
    private inner class AndroidBridge {
        @JavascriptInterface
        fun installPulseUpdate(url: String) {
            if (url.startsWith("https://github.com/") || url.startsWith("https://release-assets.githubusercontent.com/")) downloadPulseUpdate(url)
            else runOnUiThread { Toast.makeText(this@MainActivity, "Недопустимая ссылка обновления", Toast.LENGTH_LONG).show() }
        }
        @JavascriptInterface
        fun checkForPulseUpdates() {
            checkPulseUpdates()
        }
        @JavascriptInterface
        fun updateLiveStatus(time: String) {
            runOnUiThread {
                liveStatus.text = "● LIVE · $time"
            }
        }
        @JavascriptInterface
        fun getPhoneStatus(): String {
            val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val wifi = try {
                val modern = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    val network = cm.activeNetwork
                    val caps = network?.let { cm.getNetworkCapabilities(it) }
                    val info = caps?.transportInfo as? WifiInfo
                    if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true && info != null && info.rssi != -127) WifiManager.calculateSignalLevel(info.rssi, 4) else -1
                } else -1
                if (modern >= 0) modern else {
                    val manager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    val info = manager.connectionInfo
                    if (manager.isWifiEnabled && info.rssi != -127) WifiManager.calculateSignalLevel(info.rssi, 4) else -1
                }
            } catch (_: Exception) { -1 }
            val charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0; return JSONObject().put("battery", percent).put("wifi", wifi).put("charging", charging).toString()
        }

        @JavascriptInterface
        fun setAlwaysAwake(enabled: Boolean) {
            runOnUiThread {
                alwaysAwake = enabled
                updateKeepAwake()
            }
        }
        @JavascriptInterface
        fun setKeepAwake(enabled: Boolean) {
            runOnUiThread {
                screenPageActive = enabled
                updateKeepAwake()
                updateImmersiveMode()
            }
        }
    }

    private fun updateImmersiveMode() {
        if (::topBar.isInitialized) topBar.visibility = if (screenPageActive) View.GONE else View.VISIBLE
        if (screenPageActive) {
            window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    private fun updateKeepAwake() {
        if (keepAwake || screenPageActive || alwaysAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun toggleAwake() {
        keepAwake = !keepAwake
        updateKeepAwake()
        Toast.makeText(this, if (keepAwake) "Экран останется включённым" else if (screenPageActive) "Автоматическое удержание экрана активно" else "Обычный режим экрана", Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }
}

class PortraitCaptureActivity : CaptureActivity()
