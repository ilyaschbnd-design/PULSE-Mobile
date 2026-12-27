package com.pccommandcenter.mobile

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("pulse_mobile_session", MODE_PRIVATE) }
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val polling = AtomicBoolean(false)
    private lateinit var statusView: TextView
    private lateinit var pcView: TextView
    private lateinit var connectionView: TextView
    private lateinit var hardwareView: TextView
    private lateinit var metricsView: TextView
    private lateinit var fansView: TextView
    private lateinit var updateView: TextView
    private lateinit var content: LinearLayout
    private var currentPcId = ""

    private val scanner = registerForActivityResult(ScanContract()) { result ->
        val value = result.contents
        if (value.isNullOrBlank()) {
            statusView.text = "Ожидаю QR-код компьютера"
        } else {
            acceptQr(value)
        }
    }

    private val pollTask = object : Runnable {
        override fun run() {
            refreshSnapshot()
            handler.postDelayed(this, 2500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 10, 14)
        window.navigationBarColor = Color.rgb(8, 10, 14)
        buildInterface()
        val savedToken = prefs.getString("token", "").orEmpty()
        val savedHost = prefs.getString("host", "").orEmpty()
        if (savedToken.isNotBlank() && savedHost.isNotBlank()) {
            statusView.text = "Проверяю сохранённое подключение…"
            refreshSnapshot()
        } else {
            showPairingRequired()
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(8, 10, 14))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(16, 20, 27))
        }
        val title = TextView(this).apply {
            text = "PULSE"
            textSize = 20f
            setTextColor(Color.rgb(72, 190, 255))
            typeface = Typeface.DEFAULT_BOLD
        }
        statusView = TextView(this).apply {
            text = "Не подключено"
            textSize = 11f
            setTextColor(Color.rgb(155, 166, 182))
            gravity = Gravity.CENTER_VERTICAL
        }
        val scan = smallButton("QR") { startScanner() }
        top.addView(title, LinearLayout.LayoutParams(0, dp(40), 1f))
        top.addView(statusView)
        top.addView(scan)
        root.addView(top)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        pcView = addCard("КОМПЬЮТЕР", "Пока нет подключения")
        connectionView = addCard("СОСТОЯНИЕ ПОДКЛЮЧЕНИЯ", "Отсканируй QR-код в приложении PULSE на компьютере.")
        val pairButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        pairButtons.addView(smallButton("Сканировать QR") { startScanner() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        pairButtons.addView(smallButton("Отключить") { disconnect() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        content.addView(pairButtons)
        hardwareView = addCard("ОБНАРУЖЕННЫЕ КОМПЛЕКТУЮЩИЕ", "Ожидаю данные компьютера…")
        metricsView = addCard("МОНИТОРИНГ", "Ожидаю показания датчиков…")
        fansView = addCard("ВЕНТИЛЯТОРЫ", "Данные появятся, если материнская плата или видеокарта предоставляет RPM.")
        updateView = addCard("СОСТОЯНИЕ", "PULSE Mobile 1.0.0 · Нативное приложение Android")

        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        actions.addView(sectionTitle("УПРАВЛЕНИЕ ПК"))
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(smallButton("Блокировка") { sendAction("lock") }, LinearLayout.LayoutParams(0, dp(44), 1f))
        row1.addView(smallButton("Сон") { sendAction("sleep") }, LinearLayout.LayoutParams(0, dp(44), 1f))
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(smallButton("Перезагрузка") { sendAction("restart") }, LinearLayout.LayoutParams(0, dp(44), 1f))
        row2.addView(smallButton("Выключить") { confirmShutdown() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        actions.addView(row1); actions.addView(row2)
        addPanel(actions)
        setContentView(root)
    }

    private fun addCard(title: String, initial: String): TextView {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(Color.rgb(17, 21, 28), Color.rgb(42, 48, 59))
        }
        val heading = sectionTitle(title)
        val body = TextView(this).apply {
            text = initial
            textSize = 13f
            setTextColor(Color.rgb(222, 228, 237))
            setPadding(0, dp(10), 0, 0)
            setTextIsSelectable(true)
        }
        panel.addView(heading); panel.addView(body)
        addPanel(panel)
        return body
    }

    private fun addPanel(view: View) {
        val params = LinearLayout.LayoutParams(-1, -2)
        params.bottomMargin = dp(12)
        content.addView(view, params)
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.12f
        setTextColor(Color.rgb(148, 160, 178))
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.rgb(30, 37, 48))
        setOnClickListener { action() }
    }

    private fun rounded(fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill); setStroke(dp(1), stroke); cornerRadius = dp(13).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun showPairingRequired() {
        pcView.text = "Нет выбранного компьютера"
        connectionView.text = "Открой PULSE Desktop на нужном ПК и отсканируй его QR-код. Код одноразовый и действует 2 минуты."
        statusView.text = "Не подключено"
    }

    private fun startScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Сканируй QR-код именно того компьютера, к которому хочешь подключиться")
            setBeepEnabled(false)
            setOrientationLocked(true)
            setCaptureActivity(PulseCaptureActivity::class.java)
        }
        scanner.launch(options)
    }

    private fun acceptQr(value: String) {
        try {
            val uri = Uri.parse(value)
            if (uri.scheme != "pulse" || uri.host != "pair") throw IllegalArgumentException("Это не QR-код подключения PULSE")
            val host = uri.getQueryParameter("host")?.trim().orEmpty()
            val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8765
            val code = uri.getQueryParameter("code").orEmpty()
            val pcId = uri.getQueryParameter("pc").orEmpty()
            val pcName = uri.getQueryParameter("name").orEmpty()
            if (host.isBlank() || code.isBlank() || pcId.isBlank() || port !in 1..65535) throw IllegalArgumentException("В QR-коде не хватает данных")
            prefs.edit().clear().apply()
            currentPcId = pcId
            statusView.text = "Подключаюсь к $pcName…"
            connectionView.text = "Проверяю одноразовый код и идентификатор компьютера…"
            executor.execute { pairWithPc(host, port, code, pcId, pcName) }
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "QR-код не распознан", Toast.LENGTH_LONG).show()
            showPairingRequired()
        }
    }

    private fun pairWithPc(host: String, port: Int, code: String, pcId: String, pcName: String) {
        try {
            val body = JSONObject()
                .put("code", code)
                .put("pc_id", pcId)
                .put("device", JSONObject()
                    .put("manufacturer", Build.MANUFACTURER.orEmpty())
                    .put("model", Build.MODEL.orEmpty())
                    .put("android_version", Build.VERSION.RELEASE.orEmpty())
                    .put("app_version", "1.0.0"))
            val result = requestJson("http://$host:$port/api/pair", "POST", null, body)
            if (!result.optBoolean("ok")) throw IOException(result.optString("error", "Не удалось подключиться"))
            val returnedPcId = result.optString("pc_id")
            if (returnedPcId != pcId) throw IOException("Ответ пришёл от другого компьютера. Подключение отменено.")
            val token = result.getString("token")
            prefs.edit().putString("host", "$host:$port").putString("token", token).putString("pc_id", pcId).putString("pc_name", result.optString("pc_name", pcName)).apply()
            runOnUiThread {
                statusView.text = "Подключено"
                connectionView.text = "Подключение подтверждено: $pcName · $host:$port"
                Toast.makeText(this, "PULSE подключён к $pcName", Toast.LENGTH_LONG).show()
                refreshSnapshot()
            }
        } catch (e: Exception) {
            runOnUiThread {
                statusView.text = "Нет связи с ПК"
                connectionView.text = e.message ?: "Ошибка подключения"
                Toast.makeText(this, "Не удалось подключиться. Обнови QR-код на нужном ПК.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshSnapshot() {
        val host = prefs.getString("host", "").orEmpty()
        val token = prefs.getString("token", "").orEmpty()
        val expectedPc = prefs.getString("pc_id", "").orEmpty()
        if (host.isBlank() || token.isBlank()) return
        if (!polling.compareAndSet(false, true)) return
        executor.execute {
            try {
                val data = requestJson("http://$host/api/mobile/snapshot", "GET", token)
                val pc = data.optJSONObject("pc") ?: JSONObject()
                val actualPc = pc.optString("id")
                if (actualPc.isBlank() || actualPc != expectedPc) throw IOException("Обнаружен другой компьютер. Повторно отсканируй его QR-код.")
                runOnUiThread { renderSnapshot(data) }
            } catch (e: Exception) {
                runOnUiThread {
                    if (e.message?.contains("401") == true || e.message?.contains("Сессия") == true || e.message?.contains("другой компьютер") == true) {
                        prefs.edit().clear().apply()
                        showPairingRequired()
                    } else {
                        statusView.text = "Нет связи с ПК"
                        connectionView.text = "Компьютер: ${prefs.getString("pc_name", "PULSE")} · ${e.message ?: "Сеть недоступна"}"
                    }
                }
            } finally { polling.set(false) }
        }
    }

    private fun requestJson(url: String, method: String, token: String?, body: JSONObject? = null): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5000
            connection.readTimeout = 9000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "PULSE-Android/1.0.0 Android")
            if (!token.isNullOrBlank()) connection.setRequestProperty("X-PULSE-Token", token)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = try { JSONObject(raw).optString("error", "HTTP $code") } catch (_: Exception) { "HTTP $code" }
                throw IOException("$message (HTTP $code)")
            }
            return if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } finally { connection.disconnect() }
    }

    private fun renderSnapshot(data: JSONObject) {
        val pc = data.optJSONObject("pc") ?: JSONObject()
        val hw = data.optJSONObject("hardware") ?: JSONObject()
        val cpu = hw.optJSONObject("cpu") ?: JSONObject()
        val board = hw.optJSONObject("motherboard") ?: JSONObject()
        val gpuList = hw.optJSONArray("gpu") ?: JSONArray()
        val ramList = hw.optJSONArray("memory") ?: JSONArray()
        val diskList = hw.optJSONArray("disks") ?: JSONArray()
        val gpu = if (gpuList.length() > 0) gpuList.optJSONObject(0) ?: JSONObject() else JSONObject()
        pcView.text = "${pc.optString("name", "Компьютер")}\nОС: ${pc.optString("os", "—")}\nАдрес: ${pc.optString("ip", "—")}:8765"
        connectionView.text = "● Подключено к этому ПК\nID компьютера проверен\nПоследнее обновление: ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale("ru", "RU")).format(java.util.Date())}"

        val hardwareLines = mutableListOf<String>()
        hardwareLines += "Процессор: ${cpu.optString("name", "Не определён")}"
        hardwareLines += "Материнская плата: ${listOf(board.optString("manufacturer", ""), board.optString("model", "")).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Не определена" }}"
        hardwareLines += "Видеокарты: " + if (gpuList.length() == 0) "не определены" else (0 until gpuList.length()).mapNotNull { gpuList.optJSONObject(it)?.optString("name") }.joinToString("; ")
        val ramNames = (0 until ramList.length()).mapNotNull { index -> ramList.optJSONObject(index)?.let { r -> listOf(r.optString("manufacturer", ""), r.optString("part_number", ""), r.optString("capacity_bytes", "").toLongOrNull()?.let { String.format(java.util.Locale.US, "%.1f GB", it / 1024.0 / 1024.0 / 1024.0) } ?: "", r.optString("speed_mhz", "").let { if (it.isNotBlank()) "$it MHz" else "" }).filter { it.isNotBlank() }.joinToString(" ") } }
        hardwareLines += "Модули памяти: " + if (ramNames.isEmpty()) "не определены" else ramNames.joinToString("; ")
        val diskNames = (0 until diskList.length()).mapNotNull { diskList.optJSONObject(it)?.optString("model")?.takeIf { it.isNotBlank() } }
        hardwareLines += "Накопители: " + if (diskNames.isEmpty()) "не определены" else diskNames.joinToString("; ")
        hardwareView.text = hardwareLines.joinToString("\n")

        val cpuData = data.optJSONObject("cpu") ?: JSONObject()
        val gpuData = data.optJSONObject("gpu") ?: JSONObject()
        val memory = data.optJSONObject("memory") ?: JSONObject()
        val sensors = data.optJSONObject("sensors") ?: JSONObject()
        val metrics = mutableListOf<String>()
        metrics += "CPU: ${cpuData.optDouble("usage", 0.0).toInt()}% · ${cpuData.optString("frequency", "—")} MHz · ${sensors.opt("cpu_temp")?.toString() ?: "—"} °C · ${cpuData.optString("power", "—")} W"
        metrics += "GPU: ${gpuData.opt("usage") ?: "—"}% · ${gpuData.opt("temperature") ?: "—"} °C · VRAM ${gpuData.opt("memory_used") ?: "—"} / ${gpuData.opt("memory_total") ?: "—"} GB"
        metrics += "RAM: ${memory.opt("used") ?: "—"} / ${memory.opt("total") ?: "—"} GB (${memory.opt("percent") ?: "—"}%)"
        val disks = data.optJSONArray("disks") ?: JSONArray()
        for (i in 0 until disks.length()) {
            val disk = disks.optJSONObject(i) ?: continue
            metrics += "Диск ${disk.optString("name")}: ${disk.opt("used")} / ${disk.opt("total")} GB · ${disk.opt("percent")}%"
        }
        metricsView.text = metrics.joinToString("\n")

        val fans = sensors.optJSONArray("fans") ?: JSONArray()
        fansView.text = if (fans.length() == 0) "Датчики оборотов не предоставлены материнской платой или видеокартой." else (0 until fans.length()).mapNotNull { i -> fans.optJSONObject(i)?.let { "${it.optString("name", "Вентилятор")}: ${it.optInt("rpm")} RPM" } }.joinToString("\n")
        updateView.text = "PULSE Mobile 1.0.0 · Источник комплектующих: ${hw.optString("source", "Windows WMI")} · Обновление каждые 2,5 секунды"
        statusView.text = "Подключено"
    }

    private fun sendAction(action: String) {
        val host = prefs.getString("host", "").orEmpty()
        val token = prefs.getString("token", "").orEmpty()
        if (host.isBlank() || token.isBlank()) { showPairingRequired(); return }
        executor.execute {
            try {
                val result = requestJson("http://$host/api/action", "POST", token, JSONObject().put("action", action))
                runOnUiThread { Toast.makeText(this, result.optString("message", "Команда отправлена"), Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) { runOnUiThread { Toast.makeText(this, e.message ?: "Нет связи", Toast.LENGTH_LONG).show() } }
        }
    }

    private fun confirmShutdown() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Выключить компьютер?")
            .setMessage("PULSE отправит команду выключения с задержкой 30 секунд.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Выключить") { _, _ -> sendAction("shutdown") }
            .show()
    }

    private fun disconnect() {
        val host = prefs.getString("host", "").orEmpty()
        val token = prefs.getString("token", "").orEmpty()
        if (host.isNotBlank() && token.isNotBlank()) {
            executor.execute { try { requestJson("http://$host/api/mobile/disconnect", "POST", token, JSONObject()) } catch (_: Exception) {} }
        }
        prefs.edit().clear().apply()
        showPairingRequired()
        Toast.makeText(this, "Телефон отключён от компьютера", Toast.LENGTH_SHORT).show()
    }

    override fun onResume() { super.onResume(); handler.removeCallbacks(pollTask); handler.post(pollTask) }
    override fun onPause() { handler.removeCallbacks(pollTask); super.onPause() }
    override fun onDestroy() { handler.removeCallbacks(pollTask); executor.shutdownNow(); super.onDestroy() }
}

class PulseCaptureActivity : CaptureActivity()
