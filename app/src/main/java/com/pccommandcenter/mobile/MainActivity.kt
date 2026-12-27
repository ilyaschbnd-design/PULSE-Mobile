package com.pccommandcenter.mobile

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
import android.widget.HorizontalScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
    private var pcConnected = false
    private var currentPageKey = "home"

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
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentPageKey == "screen") {
                    showPage("home")
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
        val savedToken = prefs.getString("token", "").orEmpty()
        val savedHost = prefs.getString("host", "").orEmpty()
        if (savedToken.isNotBlank() && savedHost.isNotBlank()) {
            statusView.text = "Проверяю сохранённое подключение…"
            refreshSnapshot()
        } else {
            showPairingRequired()
        }
    }

    private lateinit var pageHost: LinearLayout
    private val pages = linkedMapOf<String, LinearLayout>()
    private val tabButtons = linkedMapOf<String, LinearLayout>()
    private lateinit var wifiStatusView: TextView
    private lateinit var batteryStatusView: TextView
    private lateinit var pcStatusView: TextView
    private lateinit var screenSettingsContent: LinearLayout
    private lateinit var generalSettingsContent: LinearLayout
    private lateinit var componentTabsHolder: LinearLayout
    private lateinit var componentConfigHolder: LinearLayout
    private lateinit var componentPreviewHolder: LinearLayout
    private var selectedConfigWidget = "cpu"
    private var widgetConfigs = JSONObject()
    private lateinit var keepAwakeIndicator: TextView

    private val metricTiles = linkedMapOf<String, TextView>()
    private val screenTiles = linkedMapOf<String, TextView>()
    private val widgetLabels = linkedMapOf(
        "cpu" to "Процессор", "gpu" to "Видеокарта", "cpu_temp" to "Температура CPU",
        "gpu_temp" to "Температура GPU", "cpu_voltage" to "Напряжение CPU",
        "gpu_voltage" to "Напряжение GPU", "cpu_power" to "Мощность CPU",
        "gpu_power" to "Мощность GPU", "frequency" to "Частота CPU",
        "ram" to "Оперативная память", "fans" to "Вентиляторы",
        "network" to "Сеть", "disks" to "Накопители", "pc" to "Компьютер"
    )
    private var selectedWidgets = linkedSetOf("cpu", "gpu", "cpu_temp", "gpu_temp")
    private var currentTheme = "dark"
    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var navBar: LinearLayout
    private val themePanels = mutableListOf<View>()
    private val screenTilePanels = mutableListOf<View>()

    private fun buildInterface() {
        selectedWidgets = LinkedHashSet(
            prefs.getStringSet("screen_widgets", null)
                ?: setOf("cpu", "gpu", "cpu_temp", "gpu_temp")
        )
        widgetConfigs = try { JSONObject(prefs.getString("screen_widget_config", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        currentTheme = prefs.getString("theme", "dark") ?: "dark"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(8, 10, 14))
        }
        rootLayout = root
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setBackgroundColor(Color.rgb(16, 20, 27))
        }
        topBar = top
        val title = TextView(this).apply {
            text = "PULSE"
            textSize = 21f
            setTextColor(Color.rgb(72, 190, 255))
            typeface = Typeface.DEFAULT_BOLD
        }
        statusView = TextView(this).apply {
            text = "Не подключено"; textSize = 11f
            setTextColor(Color.rgb(155, 166, 182))
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(title, LinearLayout.LayoutParams(0, dp(42), 1f))
        top.addView(statusView)
        top.addView(smallButton("QR") { startScanner() })
        root.addView(top)
        val deviceStatus = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setBackgroundColor(Color.rgb(12, 16, 22))
        }
        val wifiGroup = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        wifiStatusView = TextView(this).apply { text = "Wi-Fi: —"; textSize = 10f; setTextColor(Color.rgb(105, 190, 255)); gravity = Gravity.CENTER_VERTICAL }
        wifiGroup.addView(WifiSignalView(this), LinearLayout.LayoutParams(dp(19), dp(19)).apply { rightMargin = dp(5) })
        wifiGroup.addView(wifiStatusView)
        batteryStatusView = TextView(this).apply { text = "🔋  —%"; textSize = 10f; setTextColor(Color.rgb(170, 185, 202)); gravity = Gravity.CENTER_VERTICAL }
        pcStatusView = TextView(this).apply { text = "💻  ПК: ожидание"; textSize = 10f; setTextColor(Color.rgb(155, 166, 182)); gravity = Gravity.CENTER_VERTICAL }
        keepAwakeIndicator = TextView(this).apply {
            text = "☀"
            textSize = 17f
            setTextColor(Color.rgb(72, 190, 255))
            gravity = Gravity.CENTER
            contentDescription = "Экран не гаснет"
            visibility = View.GONE
        }
        deviceStatus.addView(wifiGroup, LinearLayout.LayoutParams(-2, dp(25)).apply { rightMargin = dp(18) })
        deviceStatus.addView(batteryStatusView, LinearLayout.LayoutParams(-2, dp(25)).apply { rightMargin = dp(18) })
        deviceStatus.addView(pcStatusView, LinearLayout.LayoutParams(-2, dp(25)))
        deviceStatus.addView(keepAwakeIndicator, LinearLayout.LayoutParams(dp(26), dp(25)).apply { leftMargin = dp(12) })
        root.addView(deviceStatus)

        pageHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(pageHost)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fun page(key: String): LinearLayout {
            val layout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(22))
                visibility = View.GONE
            }
            pages[key] = layout
            pageHost.addView(layout, LinearLayout.LayoutParams(-1, -2))
            return layout
        }

        // Главная — только компактные плитки основных показателей.
        content = page("home")
        addPageHeading("МОНИТОРИНГ")
        addMetricGrid(listOf(
            "cpu" to "CPU · Загрузка", "cpu_temp" to "CPU · Температура",
            "cpu_voltage" to "CPU · Напряжение", "gpu" to "GPU · Загрузка",
            "gpu_temp" to "GPU · Температура", "gpu_voltage" to "GPU · Напряжение"
        ))
        // Вентиляторы.
        content = page("fans")
        addPageHeading("СИСТЕМА ОХЛАЖДЕНИЯ")
        fansView = addCard("ОБОРОТЫ ВЕНТИЛЯТОРОВ", "Ожидаю данные датчиков…")

        // Управление.
        content = page("control")
        addPageHeading("УПРАВЛЕНИЕ ПК")
        val actionRows = listOf(
            listOf("Блокировка" to { sendAction("lock") }, "Режим сна" to { sendAction("sleep") }),
            listOf("Перезагрузка" to { sendAction("restart") }, "Выключить" to { confirmShutdown() })
        )
        actionRows.forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { (label, action) ->
                line.addView(smallButton(label, action), LinearLayout.LayoutParams(0, dp(54), 1f))
            }
            addPanel(line)
        }
        addCard("ПОДКЛЮЧЕНИЕ", "Команды отправляются на выбранный компьютер через локальную сеть.")

        // Мой экран — только плитки мониторинга.
        content = page("screen")
        addScreenWidgetGrid()

        // Настройки разделены на два внутренних экрана.
        content = page("custom")
        addPageHeading("НАСТРОЙКИ")
        val innerTabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        innerTabs.addView(smallButton("Мой экран") { showSettingsSection(true) }, LinearLayout.LayoutParams(0, dp(44), 1f))
        innerTabs.addView(smallButton("Общие") { showSettingsSection(false) }, LinearLayout.LayoutParams(0, dp(44), 1f))
        addPanel(innerTabs)
        screenSettingsContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        generalSettingsContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        addPanel(screenSettingsContent)
        addPanel(generalSettingsContent)

        content = screenSettingsContent
        addCard("НАСТРОЙКА КОМПОНЕНТОВ", "Открой отдельную вкладку компонента, чтобы настроить его плитку.")
        val componentScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        componentTabsHolder = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        componentScroll.addView(componentTabsHolder)
        addPanel(componentScroll)
        componentConfigHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addPanel(componentConfigHolder)
        renderComponentSettings()
        addPanel(smallButton("Сбросить экран") {
            selectedWidgets = linkedSetOf("cpu", "gpu", "cpu_temp", "gpu_temp")
            widgetConfigs = JSONObject()
            saveWidgetSettings()
            selectedConfigWidget = "cpu"
            renderComponentSettings()
            rebuildScreenTiles()
            Toast.makeText(this, "Настройки экрана сброшены", Toast.LENGTH_SHORT).show()
        })
        addCard("ОРИЕНТАЦИЯ", "Положение экрана мониторинга.")
        val orientationRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        orientationRow.addView(smallButton("Авто") { requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }, LinearLayout.LayoutParams(0, dp(44), 1f))
        orientationRow.addView(smallButton("Портрет") { requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }, LinearLayout.LayoutParams(0, dp(44), 1f))
        orientationRow.addView(smallButton("Альбом") { requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }, LinearLayout.LayoutParams(0, dp(44), 1f))
        addPanel(orientationRow)
        content = generalSettingsContent
        addCard("ТЕМА ОФОРМЛЕНИЯ", "Выбери стиль интерфейса PULSE.")
        val themeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("dark" to "Тёмная", "light" to "Светлая", "neon" to "Неон", "graphite" to "Графит").forEach { (id, label) ->
            themeRow.addView(smallButton(label) { applyTheme(id) }, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
        addPanel(themeRow)
        val pairButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pairButtons.addView(smallButton("Сканировать QR") { startScanner() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        pairButtons.addView(smallButton("Отключить ПК") { disconnect() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        addPanel(pairButtons)

        // О центре — в том числе информация об Android-устройстве.
        content = page("about")
        addPageHeading("О ЦЕНТРЕ PULSE")
        updateView = addCard("PULSE MOBILE", "Версия 1.0.9 · Нативное приложение Android")
        pcView = addCard("КОМПЬЮТЕР", "Ожидаю подключение")
        connectionView = addCard("ПОДКЛЮЧЕНИЕ", "Отсканируй QR-код компьютера.")
        hardwareView = addCard("КОМПЛЕКТУЮЩИЕ ПК", "Данные появятся после подключения.")
        val batteryIntent = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val batteryLevel = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val batteryScale = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryText = if (batteryLevel >= 0 && batteryScale > 0) "${batteryLevel * 100 / batteryScale}%" else "Недоступно"
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val activeNetwork = connectivity.activeNetwork
        val capabilities = if (activeNetwork != null) connectivity.getNetworkCapabilities(activeNetwork) else null
        val networkText = when {
            capabilities == null -> "Нет подключения"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "Мобильная сеть"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Подключено"
        }
        val deviceInfo = "Устройство: ${Build.MANUFACTURER} ${Build.MODEL}\\nAndroid: ${Build.VERSION.RELEASE}\\nSDK: ${Build.VERSION.SDK_INT}\\nАрхитектура: ${Build.SUPPORTED_ABIS.joinToString()}\\nБатарея: $batteryText\\nСеть: $networkText"
        addCard("ИНФОРМАЦИЯ О ТЕЛЕФОНЕ", deviceInfo)
        addCard("О ПРОЕКТЕ", "PULSE Mobile — приложение-компаньон для PULSE Desktop. Мониторинг и управление компьютером работают по локальной сети.")
        addPanel(smallButton("GitHub · PULSE Mobile") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ilyaschbnd-design/PULSE-Mobile")))
        })
        addPanel(smallButton("GitHub · PULSE Desktop") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ilyaschbnd-design/PULSE-Desktop")))
        })

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(5), dp(3), dp(5))
            setBackgroundColor(Color.rgb(16, 20, 27))
        }
        val tabs = listOf(
            Triple("home", "⌂", "Главная"), Triple("fans", "◉", "Вентиляторы"),
            Triple("control", "⌘", "Управление"), Triple("screen", "▦", "Мой экран"),
            Triple("custom", "⚙", "Настройки"), Triple("about", "ⓘ", "О центре")
        )
        navBar = nav
        tabs.forEach { (key, glyph, label) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setOnClickListener { showPage(key) }
            }
            val icon = TextView(this).apply { text = glyph; textSize = 25f; gravity = Gravity.CENTER; setTextColor(Color.rgb(155, 166, 182)) }
            val caption = TextView(this).apply { text = label; textSize = 8f; gravity = Gravity.CENTER; maxLines = 1; setTextColor(Color.rgb(155, 166, 182)) }
            item.addView(icon, LinearLayout.LayoutParams(-1, dp(30)))
            item.addView(caption, LinearLayout.LayoutParams(-1, dp(16)))
            tabButtons[key] = item
            nav.addView(item, LinearLayout.LayoutParams(0, dp(54), 1f))
        }
        root.addView(nav, LinearLayout.LayoutParams(-1, dp(58)))
        setContentView(root)
        showPage("home")
        showSettingsSection(true)
        rebuildScreenTiles()
        applyTheme(currentTheme)
    }

    private fun addPageHeading(value: String) {
        val heading = TextView(this).apply {
            text = value; textSize = 11f; letterSpacing = .14f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(148, 160, 178))
            setPadding(dp(2), dp(2), 0, dp(12))
        }
        addPanel(heading)
    }

    private fun addMetricGrid(items: List<Pair<String, String>>) {
        var index = 0
        while (index < items.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (offset in 0..1) {
                val itemIndex = index + offset
                if (itemIndex >= items.size) break
                val (id, label) = items[itemIndex]
                val tile = metricTile("▣  $label")
                metricTiles[id] = tile.second
                row.addView(tile.first, LinearLayout.LayoutParams(0, dp(112), 1f).apply {
                    if (offset == 0) rightMargin = dp(6) else leftMargin = dp(6)
                })
            }
            addPanel(row)
            index += 2
        }
    }

    private fun metricTile(label: String): Pair<View, TextView> {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(Color.rgb(17, 23, 32), Color.rgb(38, 53, 70))
        }
        val title = TextView(this).apply {
            text = label; textSize = 10f; setTextColor(Color.rgb(145, 164, 184))
        }
        val value = TextView(this).apply {
            text = "—"; textSize = 19f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(72, 190, 255)); setPadding(0, dp(8), 0, 0)
            maxLines = 2
        }
        panel.addView(title); panel.addView(value)
        themePanels.add(panel)
        return panel to value
    }

    private fun addScreenWidgetGrid() {
        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addPanel(holder)
        screenWidgetHolder = holder
        rebuildScreenTiles()
    }

    private lateinit var screenWidgetHolder: LinearLayout
    private fun saveWidgetSettings() {
        prefs.edit().putStringSet("screen_widgets", selectedWidgets.toSet()).putString("screen_widget_config", widgetConfigs.toString()).apply()
    }

    private fun widgetConfig(id: String): JSONObject = widgetConfigs.optJSONObject(id) ?: JSONObject()

    private fun widgetOption(id: String, key: String, fallback: String): String = widgetConfig(id).optString(key, fallback)

    private fun setWidgetOption(id: String, key: String, value: String) {
        val config = widgetConfig(id)
        config.put(key, value)
        widgetConfigs.put(id, config)
        saveWidgetSettings()
        rebuildScreenTiles()
        renderComponentSettings()
    }

    private fun renderComponentSettings() {
        if (!::componentTabsHolder.isInitialized || !::componentConfigHolder.isInitialized) return
        componentTabsHolder.removeAllViews()
        widgetLabels.keys.forEach { id ->
            val label = screenWidgetName(id)
            val button = smallButton((if (selectedConfigWidget == id) "● " else "") + label) {
                selectedConfigWidget = id
                renderComponentSettings()
            }
            button.textSize = 10f
            componentTabsHolder.addView(button, LinearLayout.LayoutParams(-2, dp(40)).apply { rightMargin = dp(6) })
        }
        componentConfigHolder.removeAllViews()
        val id = selectedConfigWidget
        val enabled = android.widget.CheckBox(this).apply {
            text = "Показывать на «Мой экран»"; textSize = 13f
            setTextColor(Color.rgb(222, 228, 237))
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.rgb(72, 190, 255))
            isChecked = selectedWidgets.contains(id)
            setOnCheckedChangeListener { _, checked ->
                if (checked) selectedWidgets.add(id) else selectedWidgets.remove(id)
                saveWidgetSettings()
                rebuildScreenTiles()
                renderComponentSettings()
            }
        }
        componentConfigHolder.addView(enabled, LinearLayout.LayoutParams(-1, dp(44)))
        addConfigChoices(componentConfigHolder, "ФОРМА ПЛИТКИ", listOf("square" to "Квадрат", "round" to "Круг", "oval" to "Овал", "wide" to "Широкая"), widgetOption(id, "shape", "square")) { setWidgetOption(id, "shape", it) }
        addConfigChoices(componentConfigHolder, "РАЗМЕР", listOf("small" to "Маленький", "normal" to "Обычный", "large" to "Крупный"), widgetOption(id, "size", "normal")) { setWidgetOption(id, "size", it) }
        addConfigChoices(componentConfigHolder, "СТИЛЬ ДАННЫХ", listOf("classic" to "Классика", "minimal" to "Минимализм", "neon" to "Неон"), widgetOption(id, "style", "classic")) { setWidgetOption(id, "style", it) }
        val scale = widgetConfig(id).optInt("scale", 100).coerceIn(70, 150)
        val scaleLabel = TextView(this).apply { text = "МАСШТАБ ДАННЫХ · $scale%"; textSize = 10f; setTextColor(Color.rgb(148, 160, 178)) }
        componentConfigHolder.addView(scaleLabel)
        val seek = SeekBar(this).apply { max = 80; progress = scale - 70; progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(72, 190, 255)); thumbTintList = android.content.res.ColorStateList.valueOf(Color.rgb(72, 190, 255)) }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    scaleLabel.text = "МАСШТАБ ДАННЫХ · " + (progress + 70) + "%"
                    val config = widgetConfig(id)
                    config.put("scale", progress + 70)
                    widgetConfigs.put(id, config)
                    rebuildSettingsPreview()
                }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) { setWidgetOption(id, "scale", (bar?.progress?.plus(70) ?: 100).toString()) }
        })
        componentConfigHolder.addView(seek, LinearLayout.LayoutParams(-1, dp(40)))
        val order = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        order.addView(smallButton("↑ Вверх") { moveScreenWidget(id, -1) }, LinearLayout.LayoutParams(0, dp(42), 1f))
        order.addView(smallButton("↓ Вниз") { moveScreenWidget(id, 1) }, LinearLayout.LayoutParams(0, dp(42), 1f))
        componentConfigHolder.addView(order)
        componentConfigHolder.addView(sectionTitle("ПРЕДПРОСМОТР МОЕГО ЭКРАНА"), LinearLayout.LayoutParams(-1, dp(30)))
        componentConfigHolder.addView(TextView(this).apply {
            text = "Так будут выглядеть плитки с текущими настройками. Изменения отображаются сразу."
            textSize = 10f
            setTextColor(Color.rgb(148, 160, 178))
            setPadding(0, 0, 0, dp(8))
        })
        componentPreviewHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(2))
            background = rounded(if (currentTheme == "light") Color.rgb(238,242,247) else Color.rgb(8,10,14), if (currentTheme == "light") Color.rgb(205,214,225) else Color.rgb(42,53,68))
        }
        componentConfigHolder.addView(componentPreviewHolder, LinearLayout.LayoutParams(-1, -2))
        rebuildSettingsPreview()
    }

    private fun addConfigChoices(parent: LinearLayout, title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
        parent.addView(sectionTitle(title), LinearLayout.LayoutParams(-1, dp(25)))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEach { (value, label) ->
            val button = smallButton(label) { onPick(value) }
            button.textSize = 9f
            button.setTextColor(if (value == selected) Color.rgb(72, 190, 255) else Color.WHITE)
            row.addView(button, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(3) })
        }
        parent.addView(row, LinearLayout.LayoutParams(-1, dp(44)))
    }

    private fun moveScreenWidget(id: String, step: Int) {
        val items = selectedWidgets.toMutableList()
        val index = items.indexOf(id)
        val target = index + step
        if (index < 0 || target !in items.indices) return
        val value = items.removeAt(index)
        items.add(target, value)
        selectedWidgets = LinkedHashSet(items)
        saveWidgetSettings()
        rebuildScreenTiles()
        rebuildSettingsPreview()
        renderComponentSettings()
    }

    private fun screenWidgetName(id: String): String = when (id) {
        "cpu" -> "CPU"; "gpu" -> "GPU"; "cpu_temp" -> "CPU TEMP"; "gpu_temp" -> "GPU TEMP"
        "cpu_voltage" -> "CPU VOLT"; "gpu_voltage" -> "GPU VOLT"; "cpu_power" -> "CPU POWER"; "gpu_power" -> "GPU POWER"
        "frequency" -> "CPU FREQ"; "ram" -> "RAM"; "fans" -> "FANS"; "network" -> "NETWORK"; "disks" -> "DISKS"; else -> "PC"
    }

    private fun rebuildScreenTiles() {
        if (!::screenWidgetHolder.isInitialized) return
        renderWidgetGrid(screenWidgetHolder, false)
    }

    private fun rebuildSettingsPreview() {
        if (!::componentPreviewHolder.isInitialized) return
        renderWidgetGrid(componentPreviewHolder, true)
    }

    private fun renderWidgetGrid(holder: LinearLayout, preview: Boolean) {
        holder.removeAllViews()
        if (!preview) {
            themePanels.removeAll(screenTilePanels.toSet())
            screenTilePanels.clear()
            screenTiles.clear()
        }
        val ids = selectedWidgets.toList()
        if (ids.isEmpty()) {
            holder.addView(TextView(this).apply {
                text = if (preview) "Нет включённых плиток" else "Добавь плитки в настройках"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(148, 160, 178))
                setPadding(0, dp(18), 0, dp(18))
            })
            return
        }
        var index = 0
        while (index < ids.size) {
            val id = ids[index]
            val shape = widgetOption(id, "shape", "square")
            if (shape == "wide" || shape == "oval") {
                val tile = screenMetricTile(id, preview)
                if (!preview) screenTiles[id] = tile.second
                val height = tileHeight(id)
                holder.addView(tile.first, LinearLayout.LayoutParams(-1, dp(if (shape == "oval") minOf(height, 110) else height)).apply { bottomMargin = dp(8) })
                index++
            } else {
                val nextId = ids.getOrNull(index + 1)?.takeIf { widgetOption(it, "shape", "square") != "wide" && widgetOption(it, "shape", "square") != "oval" }
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val rowHeight = maxOf(tileHeight(id), nextId?.let { tileHeight(it) } ?: 0)
                val first = screenMetricTile(id, preview)
                if (!preview) screenTiles[id] = first.second
                row.addView(first.first, LinearLayout.LayoutParams(0, dp(rowHeight), 1f).apply { rightMargin = dp(4) })
                if (nextId != null) {
                    val second = screenMetricTile(nextId, preview)
                    if (!preview) screenTiles[nextId] = second.second
                    row.addView(second.first, LinearLayout.LayoutParams(0, dp(rowHeight), 1f).apply { leftMargin = dp(4) })
                    index += 2
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, dp(rowHeight), 1f).apply { leftMargin = dp(4) })
                    index++
                }
                holder.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
        }
    }

    private fun tileHeight(id: String): Int = when (widgetOption(id, "size", "normal")) { "small" -> 108; "large" -> 190; else -> 148 }

    private fun screenMetricTile(id: String, preview: Boolean = false): Pair<View, TextView> {
        val shape = widgetOption(id, "shape", "square")
        val style = widgetOption(id, "style", "classic")
        val scale = widgetConfig(id).optInt("scale", 100).coerceIn(70, 150) / 100f
        val fill = when (style) {
            "minimal" -> Color.TRANSPARENT
            "neon" -> Color.rgb(8, 24, 31)
            else -> if (currentTheme == "light") Color.WHITE else Color.rgb(17, 23, 32)
        }
        val stroke = when (style) {
            "minimal" -> Color.TRANSPARENT
            "neon" -> Color.rgb(45, 220, 190)
            else -> if (currentTheme == "light") Color.rgb(205, 214, 225) else Color.rgb(38, 53, 70)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply { setColor(fill); setStroke(dp(if (style == "neon") 2 else 1), stroke); cornerRadius = when (shape) { "round" -> dp(tileHeight(id) / 2).toFloat(); "oval" -> dp(60).toFloat(); "wide" -> dp(24).toFloat(); else -> dp(15).toFloat() } }
            contentDescription = screenWidgetName(id)
        }
        val title = TextView(this).apply {
            text = screenWidgetName(id); textSize = 11f * scale; gravity = Gravity.CENTER
            setTextColor(if (style == "neon") Color.rgb(90, 235, 205) else if (currentTheme == "light") Color.rgb(80, 95, 115) else Color.rgb(145, 164, 184))
            typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f
        }
        val value = TextView(this).apply {
            text = if (preview) previewMetricValue(id) else "—"; textSize = 23f * scale; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setTextColor(if (currentTheme == "light") Color.rgb(30, 115, 190) else Color.rgb(72, 190, 255))
            setPadding(0, dp(7), 0, 0); maxLines = 2
        }
        panel.addView(title)
        panel.addView(value)
        if (!preview) screenTilePanels.add(panel)
        return panel to value
    }

    private fun previewMetricValue(id: String): String = when (id) {
        "cpu", "gpu" -> "42%"
        "cpu_temp", "gpu_temp" -> "48°C"
        "cpu_voltage", "gpu_voltage" -> "1.02 V"
        "cpu_power", "gpu_power" -> "65 W"
        "frequency" -> "4.6 GHz"
        "ram" -> "16 / 32 GB"
        "fans" -> "1250 RPM"
        "network" -> "12 MB/s"
        "disks" -> "3 DRIVES"
        else -> "PULSE PC"
    }

    private fun applyTheme(theme: String) {
        currentTheme = theme
        prefs.edit().putString("theme", theme).apply()
        val colors = when (theme) {
            "light" -> Triple(Color.rgb(238,242,247), Color.rgb(255,255,255), Color.rgb(28,38,52))
            "neon" -> Triple(Color.rgb(5,12,20), Color.rgb(12,24,34), Color.rgb(0,220,190))
            "graphite" -> Triple(Color.rgb(19,21,25), Color.rgb(31,34,40), Color.rgb(170,180,195))
            else -> Triple(Color.rgb(8,10,14), Color.rgb(17,21,28), Color.rgb(72,190,255))
        }
        if (::rootLayout.isInitialized) rootLayout.setBackgroundColor(colors.first)
        if (::topBar.isInitialized) topBar.setBackgroundColor(colors.second)
        if (::navBar.isInitialized) navBar.setBackgroundColor(colors.second)
        themePanels.forEach { panel ->
            panel.background = rounded(colors.second, if (theme == "light") Color.rgb(205,214,225) else Color.rgb(42,53,68))
        }
        if (::screenWidgetHolder.isInitialized) rebuildScreenTiles()
        window.statusBarColor = colors.first
        window.navigationBarColor = colors.first
        Toast.makeText(this, "Тема: " + when(theme) { "light" -> "Светлая"; "neon" -> "Неон"; "graphite" -> "Графит"; else -> "Тёмная" }, Toast.LENGTH_SHORT).show()
    }

    private fun showPage(key: String) {
        currentPageKey = key
        pages.forEach { (name, view) -> view.visibility = if (name == key) View.VISIBLE else View.GONE }
        val showDeviceStatus = key == "home" || key == "screen"
        if (::topBar.isInitialized) topBar.visibility = if (key == "screen") View.GONE else View.VISIBLE
        if (::navBar.isInitialized) navBar.visibility = if (key == "screen") View.GONE else View.VISIBLE
        if (::rootLayout.isInitialized && rootLayout.childCount > 1) rootLayout.getChildAt(1).visibility = if (showDeviceStatus) View.VISIBLE else View.GONE
        if (::keepAwakeIndicator.isInitialized) keepAwakeIndicator.visibility = if (key == "screen") View.VISIBLE else View.GONE
        if (key == "screen") window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        if (key == "screen") {
            insets.hide(WindowInsetsCompat.Type.statusBars())
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            insets.show(WindowInsetsCompat.Type.statusBars())
        }
        tabButtons.forEach { (name, item) ->
            val color = if (name == key) Color.rgb(72, 190, 255) else Color.rgb(155, 166, 182)
            for (i in 0 until item.childCount) (item.getChildAt(i) as? TextView)?.setTextColor(color)
        }
    }

    private fun showSettingsSection(screen: Boolean) {
        if (!::screenSettingsContent.isInitialized || !::generalSettingsContent.isInitialized) return
        screenSettingsContent.visibility = if (screen) View.VISIBLE else View.GONE
        generalSettingsContent.visibility = if (screen) View.GONE else View.VISIBLE
    }

    private fun updateDeviceStatus() {
        if (!::wifiStatusView.isInitialized) return
        val manager = getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val network = manager.activeNetwork
        val caps = if (network != null) manager.getNetworkCapabilities(network) else null
        val wifi = if (caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true) wifiSignalLevel() else -1
        val wifiLabel = when (wifi) { 0 -> "слабый"; 1 -> "средний"; 2 -> "хороший"; 3 -> "отличный"; else -> "нет связи" }
        wifiStatusView.text = "Wi-Fi: $wifiLabel"
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val charging = (battery?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        batteryStatusView.text = if (percent >= 0) (if (charging) "⚡🔋 " else "🔋 ") + "$percent%" else "🔋 —%"
        pcStatusView.text = if (pcConnected) "💻  ПК: подключён" else "💻  ПК: ожидание"
        pcStatusView.setTextColor(if (pcConnected) Color.rgb(72, 190, 255) else Color.rgb(155, 166, 182))
    }

    @Suppress("DEPRECATION")
    private fun wifiSignalLevel(): Int {
        return try {
            val manager = getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val network = manager.activeNetwork
            val caps = if (network != null) manager.getNetworkCapabilities(network) else null
            val modernInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) caps?.transportInfo as? android.net.wifi.WifiInfo else null
            val rssi = modernInfo?.rssi ?: run {
                val wifi = applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager
                if (wifi.isWifiEnabled) wifi.connectionInfo?.rssi ?: -127 else -127
            }
            if (rssi == -127) -1 else android.net.wifi.WifiManager.calculateSignalLevel(rssi, 4)
        } catch (_: Exception) { -1 }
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
        themePanels.add(panel)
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
        pcConnected = false
        pcView.text = "Нет выбранного компьютера"
        connectionView.text = "Открой PULSE Desktop на нужном ПК и отсканируй его QR-код. Код одноразовый и действует 2 минуты."
        statusView.text = "Не подключено"
        updateDeviceStatus()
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
                    .put("app_version", "1.0.9"))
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
                        pcConnected = false
                        updateDeviceStatus()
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
            connection.setRequestProperty("User-Agent", "PULSE-Android/1.0.9 Android")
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
        val sensorNote = sensors.optString("note", "").takeIf { it.isNotBlank() }
        fun reading(obj: JSONObject, key: String, unit: String, missing: String): String {
            if (!obj.has(key) || obj.isNull(key)) return missing
            val value = obj.opt(key)
            if (value == null || value == JSONObject.NULL || value.toString().isBlank()) return missing
            return "${value}${unit}"
        }
        fun missingSensor(label: String): String {
            val note = sensorNote.orEmpty()
            return when {
                note.contains("не запущена", true) || note.contains("нет связи", true) -> "Ошибка чтения: служба датчиков недоступна"
                note.contains("не найден", true) && label.contains("CPU", true) -> "Нет датчика: $note"
                else -> "Нет данных: проверь датчик и его передачу в настройках PULSE Desktop"
            }
        }
        fun display(obj: JSONObject, key: String, unit: String, missing: String = "Нет датчика"): String {
            val value = obj.opt(key)
            if (value == null || value == JSONObject.NULL || value.toString().isBlank()) return missing
            val number = value.toString().toDoubleOrNull()
            if (number != null && number == 0.0 && (key.contains("voltage") || key == "rpm")) return missing
            return if (number != null) String.format(java.util.Locale.US, "%.1f%s", number, unit) else "$value$unit"
        }
        val cpuTemp = display(sensors, "cpu_temp", " °C", missingSensor("CPU"))
        val cpuVoltage = display(sensors, "cpu_voltage", " V", "Нет датчика напряжения CPU")
        val gpuTemp = display(gpuData, "temperature", " °C", missingSensor("GPU"))
        val gpuVoltage = display(gpuData, "voltage", " V", "Нет датчика напряжения GPU")
        val frequencyValue = if (cpuData.has("frequency")) display(cpuData, "frequency", " MHz") else display(cpuData, "frequency_mhz", " MHz")
        val values = mapOf(
            "cpu" to display(cpuData, "usage", "%", "Нет данных"),
            "cpu_temp" to cpuTemp,
            "cpu_voltage" to cpuVoltage,
            "cpu_power" to display(cpuData, "power", " W"),
            "frequency" to frequencyValue,
            "gpu" to display(gpuData, "usage", "%", missingSensor("GPU")),
            "gpu_temp" to gpuTemp,
            "gpu_voltage" to gpuVoltage,
            "gpu_power" to display(gpuData, "power", " W")
        )
        values.forEach { (key, value) -> metricTiles[key]?.text = value; screenTiles[key]?.text = value }
        screenTiles["ram"]?.text = display(memory, "percent", "%")
        screenTiles["network"]?.text = data.optJSONObject("network")?.let { display(it, "down", " MB/s") + " ↓" } ?: "Нет данных"
        screenTiles["disks"]?.text = if (diskList.length() > 0) diskList.length().toString() + " DRIVES" else "No data"
        screenTiles["pc"]?.text = pc.optString("name", "Not connected")
        val fans = sensors.optJSONArray("fans") ?: JSONArray()
        val validFans = (0 until fans.length()).mapNotNull { i -> fans.optJSONObject(i) }
            .filter { it.optDouble("rpm", 0.0) > 0.0 }
        screenTiles["fans"]?.text = if (validFans.isEmpty()) "No RPM sensor" else validFans.map { it.optDouble("rpm", 0.0) }.average().toInt().toString() + " RPM"
        fansView.text = if (validFans.isEmpty()) {
            if (sensors.optBoolean("available", false))
                "Нет датчика RPM: компьютер не передаёт обороты вентиляторов. Проверь настройки передачи датчиков в PULSE Desktop."
            else "Ошибка чтения: ${sensorNote ?: "служба датчиков недоступна"}"
        } else validFans.joinToString("\\n") { fan ->
            "${fan.optString("name", "Вентилятор")}: ${fan.opt("rpm")} RPM"
        }
        updateView.text = "PULSE Mobile 1.0.9 · Источник комплектующих: ${hw.optString("source", "Windows WMI")} · Обновление каждые 2,5 секунды"

        statusView.text = "Подключено"
        pcConnected = true
        updateDeviceStatus()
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
        pcConnected = false
        showPairingRequired()
        Toast.makeText(this, "Телефон отключён от компьютера", Toast.LENGTH_SHORT).show()
    }

    override fun onResume() { super.onResume(); updateDeviceStatus(); handler.removeCallbacks(pollTask); handler.post(pollTask) }
    override fun onPause() { handler.removeCallbacks(pollTask); super.onPause() }
    override fun onDestroy() { handler.removeCallbacks(pollTask); executor.shutdownNow(); super.onDestroy() }
}

class PulseCaptureActivity : CaptureActivity()


private class WifiSignalView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(72, 190, 255)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.8f
        strokeCap = Paint.Cap.ROUND
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h * .78f
        val radius = w * .39f
        for (fraction in listOf(.48f, .76f, 1f)) {
            val r = radius * fraction
            val path = Path().apply {
                moveTo(cx - r, cy - r * .78f)
                quadTo(cx, cy - r * 1.48f, cx + r, cy - r * .78f)
            }
            canvas.drawPath(path, paint)
        }
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, w * .085f, paint)
    }
}
