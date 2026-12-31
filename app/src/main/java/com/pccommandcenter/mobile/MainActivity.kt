package com.pccommandcenter.mobile

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.content.ClipData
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
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.view.View
import android.widget.Button
import android.widget.CalendarView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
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
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("pulse_mobile_session", MODE_PRIVATE) }
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val polling = AtomicBoolean(false)
    private lateinit var statusView: TextView
    private lateinit var clockView: TextView
    private lateinit var welcomeView: LinearLayout
    private val clockTask = object : Runnable {
        override fun run() {
            val now = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date())
            if (::clockView.isInitialized) clockView.text = now
            if (::ecoClock.isInitialized) ecoClock.text = now
            handler.postDelayed(this, 1000)
        }
    }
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
    private var ecoEnabled = false
    private lateinit var ecoOverlay: FrameLayout
    private lateinit var ecoClock: TextView
    private lateinit var ecoButton: TextView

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
                if (ecoEnabled) {
                    ecoEnabled = false
                    updateEcoOverlay()
                    updateEcoButton()
                    return
                }
                if (currentPageKey == "screen") {
                    if (isTileArrangeMode) finishTileArrangeMode(false)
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
            showWelcomeScreen()
        }
    }

    private lateinit var pageHost: LinearLayout
    private lateinit var pageScroll: ScrollView
    private val pages = linkedMapOf<String, LinearLayout>()
    private val tabButtons = linkedMapOf<String, LinearLayout>()
    private lateinit var wifiStatusView: TextView
    private lateinit var batteryStatusView: TextView
    private lateinit var batteryStatusGroup: LinearLayout
    private lateinit var batteryIconView: BatteryIconView
    private lateinit var pcStatusView: TextView
    private lateinit var deviceStatusPanel: LinearLayout
    private var chargeAlertWasActive = false
    private var chargeSpeech: TextToSpeech? = null
    private var offlineMode = false
    private lateinit var screenSettingsContent: LinearLayout
    private lateinit var customEditorHolder: LinearLayout
    private lateinit var chargeAlertView: TextView
    private lateinit var generalSettingsContent: LinearLayout
    private lateinit var componentTabsHolder: LinearLayout
    private lateinit var componentConfigHolder: LinearLayout
    private lateinit var componentPreviewHolder: LinearLayout
    private var selectedConfigWidget = "cpu"
    private var widgetConfigs = JSONObject()
    private lateinit var keepAwakeIndicator: TextView

    private val metricTiles = linkedMapOf<String, TextView>()
    private val screenTiles = linkedMapOf<String, TextView>()
    private val screenTileViews = linkedMapOf<String, View>()
    private val previewTiles = linkedMapOf<String, TextView>()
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
        prefs.getString("screen_widget_order", null)?.let { savedOrder ->
            try {
                val ordered = JSONArray(savedOrder)
                val restored = linkedSetOf<String>()
                for (i in 0 until ordered.length()) {
                    val id = ordered.optString(i)
                    if (selectedWidgets.contains(id)) restored.add(id)
                }
                selectedWidgets.filter { it !in restored }.forEach { restored.add(it) }
                selectedWidgets = restored
            } catch (_: Exception) { }
        }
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
        clockView = TextView(this).apply {
            text = "00:00:00"
            textSize = 14f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor(Color.rgb(85, 215, 255))
            gravity = Gravity.CENTER
            setPadding(dp(15), dp(8), dp(15), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(10, 30, 43))
                setStroke(dp(1), Color.rgb(35, 145, 190))
                cornerRadius = dp(28).toFloat()
            }
            contentDescription = "Текущее время"
        }
        statusView = TextView(this).apply { visibility = View.GONE }
        top.addView(clockView, LinearLayout.LayoutParams(-2, dp(38)))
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
        batteryStatusGroup = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        batteryIconView = BatteryIconView(this)
        batteryStatusGroup.addView(batteryIconView, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(5) })
        batteryStatusView = TextView(this).apply { text = "—%"; textSize = 10f; setTextColor(Color.rgb(170, 185, 202)); gravity = Gravity.CENTER }
        batteryStatusGroup.addView(batteryStatusView)
        pcStatusView = TextView(this).apply { text = "💻  ПК: ожидание"; textSize = 10f; setTextColor(Color.rgb(155, 166, 182)); gravity = Gravity.CENTER_VERTICAL }
        keepAwakeIndicator = TextView(this).apply {
            text = "ВСЕГДА ВКЛ."
            textSize = 7.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0, 205, 255))
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.rgb(8, 40, 52))
                setStroke(dp(1), Color.rgb(0, 175, 225))
                cornerRadius = dp(14).toFloat()
            }
            contentDescription = "Экран всегда включён"
            visibility = View.GONE
        }
        deviceStatus.addView(wifiGroup, LinearLayout.LayoutParams(0, dp(30), 1f))
        deviceStatus.addView(batteryStatusGroup, LinearLayout.LayoutParams(0, dp(30), 1f))
        deviceStatus.addView(pcStatusView, LinearLayout.LayoutParams(0, dp(30), 1f))
        deviceStatus.addView(keepAwakeIndicator, LinearLayout.LayoutParams(-2, dp(22)).apply { leftMargin = dp(12) })
        batteryStatusView.maxLines = 1
        batteryStatusView.ellipsize = android.text.TextUtils.TruncateAt.END
        pcStatusView.maxLines = 1
        pcStatusView.ellipsize = android.text.TextUtils.TruncateAt.END
        deviceStatus.addOnLayoutChangeListener { view, left, topEdge, right, bottom, _, _, _, _ ->
            val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val itemHeight = dp(if (landscape) 34 else 25)
            view.setPadding(dp(if (landscape) 18 else 10), dp(if (landscape) 8 else 7), dp(if (landscape) 18 else 10), dp(if (landscape) 8 else 7))
            (wifiGroup.layoutParams as LinearLayout.LayoutParams).apply {
                width = 0; weight = 1f; height = itemHeight
            }.also { wifiGroup.layoutParams = it }
            (batteryStatusGroup.layoutParams as LinearLayout.LayoutParams).apply {
                width = 0; weight = 1f; height = itemHeight
            }.also { batteryStatusGroup.layoutParams = it }
            (pcStatusView.layoutParams as LinearLayout.LayoutParams).apply {
                width = 0; weight = 1f; height = itemHeight
            }.also { pcStatusView.layoutParams = it }
            (keepAwakeIndicator.layoutParams as LinearLayout.LayoutParams).apply {
                width = -2; weight = 0f; height = dp(22); leftMargin = dp(if (landscape) 6 else 14)
            }.also { keepAwakeIndicator.layoutParams = it }
            wifiGroup.gravity = Gravity.CENTER
            wifiStatusView.gravity = Gravity.CENTER
            batteryStatusView.gravity = Gravity.CENTER
            batteryStatusGroup.gravity = Gravity.CENTER
            pcStatusView.gravity = Gravity.CENTER
            wifiStatusView.textSize = if (landscape) 9f else 10f
            batteryStatusView.textSize = if (landscape) 10f else 10f
            pcStatusView.textSize = if (landscape) 10f else 10f
            keepAwakeIndicator.layoutParams = LinearLayout.LayoutParams(-2, dp(22)).apply { leftMargin = dp(if (landscape) 6 else 14) }
        }
        deviceStatusPanel = deviceStatus
        root.addView(deviceStatus)

        pageHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // Обычная вертикальная прокрутка для всех разделов, включая «О центре».
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isSmoothScrollingEnabled = true
        }
        pageScroll = scroll
        scroll.addView(pageHost)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fun page(key: String): LinearLayout {
            val layout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                if (key == "screen") setPadding(0, 0, 0, 0) else setPadding(dp(14), dp(14), dp(14), dp(22))
                visibility = View.GONE
            }
            pages[key] = layout
            pageHost.addView(layout, LinearLayout.LayoutParams(-1, if (key == "screen") -1 else -2))
            return layout
        }

        // Главная — только компактные плитки основных показателей.
        content = page("home")
        addPageHeading("МОНИТОРИНГ")
        ecoButton = TextView(this).apply {
            text = "◉   ECO  ·  НОЧНОЙ РЕЖИМ"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(132, 196, 232))
            setPadding(dp(18), dp(17), dp(18), dp(17))
            background = GradientDrawable().apply { setColor(Color.rgb(12, 24, 36)); setStroke(dp(1), Color.rgb(35, 91, 126)); cornerRadius = dp(18).toFloat() }
            setOnClickListener { toggleEco() }
        }
        addPanel(ecoButton)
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
        chargeAlertView = TextView(this).apply {
            text = "⚡ Пора поставить телефон на зарядку"
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(255, 205, 95))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply { setColor(Color.rgb(48, 34, 12)); setStroke(dp(1), Color.rgb(190, 130, 35)); cornerRadius = dp(16).toFloat() }
            visibility = View.GONE
        }
        addPanel(chargeAlertView)
        addScreenWidgetGrid()
        templateHost = FrameLayout(this).apply { visibility = View.GONE; minimumHeight = dp(250) }
        addPanel(templateHost)
        templateHost.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        buildTemplatePages()
        tileArrangeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
            visibility = View.GONE
        }
        tileArrangeBar.addView(smallButton("Сохранить") { finishTileArrangeMode(true) }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { rightMargin = dp(6) })
        tileArrangeBar.addView(smallButton("Отмена") { finishTileArrangeMode(false) }, LinearLayout.LayoutParams(0, dp(50), 1f))
        addPanel(tileArrangeBar)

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
        screenMode = prefs.getString("screen_mode", "custom") ?: "custom"
        addCard("РЕЖИМ МОЕГО ЭКРАНА", "Кастомный — редактируй плитки. Шаблонный — три готовые страницы для альбомного режима.")
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeRow.addView(smallButton("КАСТОМНЫЙ") { setScreenMode("custom") }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(5) })
        modeRow.addView(smallButton("ШАБЛОННЫЙ") { setScreenMode("template") }, LinearLayout.LayoutParams(0, dp(46), 1f))
        addPanel(modeRow)
        customEditorHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addPanel(customEditorHolder)
        content = customEditorHolder
        addCard("НАСТРОЙКА КОМПОНЕНТОВ", "Открой отдельную вкладку компонента, чтобы настроить его плитку.")
        val componentScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        componentTabsHolder = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        componentScroll.addView(componentTabsHolder)
        addPanel(componentScroll)
        componentConfigHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addPanel(componentConfigHolder)
        renderComponentSettings()
        addPanel(smallButton("Передвижение плиток") { startTileArrangeMode() })
        addPanel(smallButton("Сбросить экран") {
            selectedWidgets = linkedSetOf("cpu", "gpu", "cpu_temp", "gpu_temp")
            widgetConfigs = JSONObject()
            saveWidgetSettings()
            selectedConfigWidget = "cpu"
            renderComponentSettings()
            rebuildScreenTiles()
            Toast.makeText(this, "Настройки экрана сброшены", Toast.LENGTH_SHORT).show()
        })
        content = screenSettingsContent
        addCard("НАПОМИНАНИЕ О ЗАРЯДКЕ", "Подсказка появится на «Мой экран», если заряд опустится до выбранного уровня и телефон не подключён к зарядке.")
        val chargeThreshold = prefs.getInt("charge_alert_threshold", 20).coerceIn(10, 50)
        val chargeLabel = TextView(this).apply { text = "Порог напоминания: $chargeThreshold%"; textSize = 12f; setTextColor(Color.rgb(148, 160, 178)) }
        addPanel(chargeLabel)
        val chargeSeek = SeekBar(this).apply { max = 8; progress = (chargeThreshold - 10) / 5; progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(72, 190, 255)); thumbTintList = android.content.res.ColorStateList.valueOf(Color.rgb(72, 190, 255)) }
        chargeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { val value = 10 + progress * 5; chargeLabel.text = "Порог напоминания: $value%"; if (fromUser) prefs.edit().putInt("charge_alert_threshold", value).apply() }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        addPanel(chargeSeek)
        content = generalSettingsContent
        addCard("ТЕМА ОФОРМЛЕНИЯ", "Выбери стиль интерфейса PULSE.")
        val themeScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val themeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("dark" to "Тёмная", "light" to "Светлая", "neon" to "Неон", "graphite" to "Графит", "white" to "Белая", "retro" to "Ретро").forEach { (id, label) ->
            themeRow.addView(smallButton(label) { applyTheme(id) }, LinearLayout.LayoutParams(dp(112), dp(44)).apply { rightMargin = dp(5) })
        }
        themeScroll.addView(themeRow)
        addPanel(themeScroll)
        val pairButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pairButtons.addView(smallButton("Сканировать QR") { startScanner() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        pairButtons.addView(smallButton("Отключить ПК") { disconnect() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        addPanel(pairButtons)

        // О центре — в том числе информация об Android-устройстве.
        content = page("about")
        addPageHeading("О ЦЕНТРЕ PULSE")
        updateView = addCard("PULSE MOBILE", "Версия 1.1.7 · Нативное приложение Android")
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
        welcomeView = buildWelcomeView()
        root.addView(welcomeView, LinearLayout.LayoutParams(-1, 0, 1f))
        welcomeView.visibility = View.GONE
        setContentView(root)
        buildEcoOverlay()
        showPage("home")
        showSettingsSection(true)
        rebuildScreenTiles()
        applyTheme(currentTheme)
    }

    private fun buildEcoOverlay() {
        val decor = window.decorView as android.view.ViewGroup
        ecoOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(4, 6, 11))
            visibility = View.GONE
            isClickable = true
            addView(CosmicEyesView(this@MainActivity), FrameLayout.LayoutParams(-1, -1))
        }
        ecoClock = TextView(this).apply {
            text = "12:00 AM"; textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.rgb(145, 190, 218)); gravity = Gravity.CENTER
            setPadding(dp(15), dp(9), dp(15), dp(9))
            background = GradientDrawable().apply { setColor(Color.argb(105, 13, 23, 35)); setStroke(dp(1), Color.argb(105, 65, 111, 145)); cornerRadius = dp(12).toFloat() }
            elevation = dp(5).toFloat()
        }
        ecoOverlay.addView(ecoClock, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply { leftMargin = dp(18); topMargin = dp(18) })
        val ecoBatteryGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply { setColor(Color.argb(115, 13, 23, 35)); setStroke(dp(1), Color.argb(115, 65, 111, 145)); cornerRadius = dp(11).toFloat() }
            elevation = dp(5).toFloat()
        }
        val ecoBatteryIcon = BatteryIconView(this)
        ecoBatteryGroup.addView(ecoBatteryIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(6) })
        val ecoBatteryPercent = TextView(this).apply {
            text = "—%"; textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.rgb(174, 202, 222)); gravity = Gravity.CENTER
        }
        ecoBatteryGroup.addView(ecoBatteryPercent)
        ecoBatteryGroup.tag = Pair(ecoBatteryIcon, ecoBatteryPercent)
        ecoOverlay.addView(ecoBatteryGroup, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT).apply { rightMargin = dp(18); topMargin = dp(18) })
        decor.addView(ecoOverlay, android.view.ViewGroup.LayoutParams(-1, -1))
    }

    private fun toggleEco() {
        ecoEnabled = !ecoEnabled
        updateEcoButton()
        updateEcoOverlay()
        if (ecoEnabled && resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE)
            Toast.makeText(this, "ECO активирован. Заставка включится в альбомном режиме.", Toast.LENGTH_SHORT).show()
    }

    private fun updateEcoButton() {
        if (!::ecoButton.isInitialized) return
        ecoButton.text = if (ecoEnabled) "◉   ECO ВКЛЮЧЁН  ·  ОЖИДАЮ АЛЬБОМНЫЙ РЕЖИМ" else "◉   ECO  ·  НОЧНОЙ РЕЖИМ"
        ecoButton.setTextColor(if (ecoEnabled) Color.rgb(105, 222, 245) else Color.rgb(132, 196, 232))
        ecoButton.background = GradientDrawable().apply {
            setColor(if (ecoEnabled) Color.rgb(10, 34, 43) else Color.rgb(12, 24, 36))
            setStroke(dp(if (ecoEnabled) 2 else 1), if (ecoEnabled) Color.rgb(48, 151, 174) else Color.rgb(35, 91, 126))
            cornerRadius = dp(18).toFloat()
        }
        ecoButton.animate().cancel()
        ecoButton.scaleX = .96f; ecoButton.scaleY = .96f; ecoButton.alpha = .82f
        ecoButton.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320).start()
    }

    private fun updateEcoOverlay() {
        if (!::ecoOverlay.isInitialized) return
        val active = ecoEnabled && resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        ecoOverlay.visibility = if (active) View.VISIBLE else View.GONE
        if (active) {
            // Battery broadcasts are sticky; read the current level immediately on ECO entry.
            val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
            val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val charging = (battery?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val group = (0 until ecoOverlay.childCount).mapNotNull { ecoOverlay.getChildAt(it) as? LinearLayout }.firstOrNull()
            val parts = group?.tag as? Pair<*, *>
            (parts?.first as? BatteryIconView)?.update(percent.coerceAtLeast(0), charging)
            (parts?.second as? TextView)?.text = if (percent >= 0) "$percent%" else "—%"
        }
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        if (active) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val cutoutParams = window.attributes
                cutoutParams.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = cutoutParams
            }
            WindowCompat.setDecorFitsSystemWindows(window, false)
            insets.hide(WindowInsetsCompat.Type.systemBars())
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            if (currentPageKey != "screen") window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.setDecorFitsSystemWindows(window, currentPageKey != "screen")
            if (currentPageKey != "screen") insets.show(WindowInsetsCompat.Type.systemBars())
        }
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
        val holder = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT); minimumHeight = dp(600) }
        addPanel(holder)
        screenWidgetHolder = holder
        rebuildScreenTiles()
    }

    private lateinit var screenWidgetHolder: FrameLayout
    private lateinit var templateHost: FrameLayout
    private lateinit var templatePager: HorizontalScrollView
    private var screenMode = "custom"
    private val templateMetricViews = linkedMapOf<String, TextView>()
    private var templatePageIndex = 0
    private lateinit var mediaSourceView: TextView
    private lateinit var mediaTrackView: TextView
    private lateinit var weatherView: TextView
    private val templatePageIndicators = mutableListOf<LinearLayout>()
    private val metricDetails = linkedMapOf<String, TextView>()
    private val metricGraphs = linkedMapOf<String, MiniGraphView>()
    private val metricHistory = linkedMapOf<String, ArrayDeque<Float>>()
    private lateinit var tileArrangeBar: LinearLayout
    private var isTileArrangeMode = false
    private var originalWidgetOrder = linkedSetOf<String>()
    private var originalWidgetConfigs = JSONObject()
    private fun setScreenMode(mode: String) {
        screenMode = if (mode == "template") "template" else "custom"
        prefs.edit().putString("screen_mode", screenMode).apply()
        updateScreenModeVisibility()
        Toast.makeText(this, if (screenMode == "template") "Шаблонный режим" else "Кастомный режим", Toast.LENGTH_SHORT).show()
    }

    private fun updateScreenModeVisibility() {
        if (!::screenWidgetHolder.isInitialized || !::templateHost.isInitialized) return
        val template = screenMode == "template"
        screenWidgetHolder.visibility = if (template) View.GONE else View.VISIBLE
        templateHost.visibility = if (template) View.VISIBLE else View.GONE
        tileArrangeBar.visibility = if (!template && isTileArrangeMode && currentPageKey == "screen") View.VISIBLE else View.GONE
        if (::customEditorHolder.isInitialized) customEditorHolder.visibility = if (template) View.GONE else View.VISIBLE
        if (template && resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            templateHost.removeAllViews()
            templateHost.addView(TextView(this).apply {
                text = "ШАБЛОННЫЙ РЕЖИМ\n\nПоверни телефон горизонтально"
                textSize = 18f; gravity = Gravity.CENTER; setTextColor(Color.rgb(0, 225, 205))
            }, FrameLayout.LayoutParams(-1, dp(260)))
        } else if (template) buildTemplatePages()
    }

    private fun templatePanel(title: String, subtitle: String = ""): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(when (currentTheme) { "neon" -> Color.rgb(20,34,39); "graphite" -> Color.rgb(31,36,43); "retro" -> Color.rgb(42,36,29); else -> Color.rgb(24,31,40) })
                setStroke(dp(1), when (currentTheme) { "neon" -> Color.rgb(56,111,105); "graphite" -> Color.rgb(67,76,88); "retro" -> Color.rgb(95,78,57); else -> Color.rgb(53,68,82) })
                cornerRadius = dp(18).toFloat()
            }
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
                letterSpacing = .16f; setTextColor(themeAccent())
            })
            if (subtitle.isNotBlank()) addView(TextView(this@MainActivity).apply {
                text = subtitle; textSize = 10f; setTextColor(Color.rgb(150, 170, 190))
            })
        }
    }

    private fun buildTemplatePages() {
        if (!::templateHost.isInitialized || resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) return
        try {
        templateHost.removeAllViews()
        templatePageIndicators.clear()
        templateMetricViews.clear()
        val width = resources.displayMetrics.widthPixels.coerceAtLeast(dp(320))
        val pager = object : HorizontalScrollView(this) {
            private var downX = 0f
            override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
                super.onScrollChanged(l, t, oldl, oldt)
                templatePageIndex = ((l + width / 2) / width).coerceIn(0, 2)
                updateTemplatePageIndicators()
            }
            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downX = event.x; return true }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val delta = event.x - downX
                        val target = when {
                            delta < -width * .14f -> (scrollX / width + 1).coerceAtMost(2)
                            delta > width * .14f -> (scrollX / width - 1).coerceAtLeast(0)
                            else -> ((scrollX + width / 2) / width).coerceIn(0, 2)
                        }
                        templatePageIndex = target
                        smoothScrollTo(target * width, 0)
                        return true
                    }
                }
                return true
            }
        }.apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER; isSmoothScrollingEnabled = true }
        templatePager = pager
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pager.addView(strip, FrameLayout.LayoutParams(-2, -1))
        val page1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(4)) }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val timeDate = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.TOP or Gravity.START; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        val bigTime = TextView(this).apply { textSize = 62f; typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); setTextColor(Color.rgb(225,232,240)); text = "00:00" }
        val date = TextView(this).apply {
            text = java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale("ru")).format(java.util.Date())
            textSize = 14f; setTextColor(Color.rgb(160,174,190))
        }
        weatherView = TextView(this).apply {
            text = "Местоположение · определяю…"; textSize = 12f; setTextColor(Color.rgb(160,190,205))
            maxLines = 2; setPadding(0, dp(5), 0, 0)
            setOnClickListener { requestWeatherLocation(true) }
        }
        timeDate.addView(bigTime); timeDate.addView(date); timeDate.addView(weatherView)
        header.addView(timeDate, LinearLayout.LayoutParams(0, -1, .82f))
        // Компактная карточка плеера: источник, трек и отдельные круглые кнопки.
        val music = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(19, 26, 35))
                setStroke(dp(1), Color.rgb(48, 69, 88))
                cornerRadius = dp(20).toFloat()
            }
            isClickable = true
            isFocusable = true
        }
        val playerTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val musicGlyph = TextView(this).apply {
            text = "♫"; textSize = 17f; gravity = Gravity.CENTER
            setTextColor(Color.rgb(92, 205, 255))
            background = GradientDrawable().apply { setColor(Color.rgb(18, 48, 67)); cornerRadius = dp(9).toFloat() }
        }
        playerTop.addView(musicGlyph, LinearLayout.LayoutParams(dp(30), dp(30)))
        mediaSourceView = TextView(this).apply {
            text = "МЕДИАПЛЕЕР · НЕ ПОДКЛЮЧЁН"; textSize = 9f
            typeface = Typeface.DEFAULT_BOLD; letterSpacing = .06f
            setTextColor(Color.rgb(115, 195, 225)); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(9), 0, 0, 0)
        }
        playerTop.addView(mediaSourceView, LinearLayout.LayoutParams(0, -2, 1f))
        music.addView(playerTop)
        mediaTrackView = TextView(this).apply {
            text = "На компьютере сейчас ничего не играет"; textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.rgb(235, 240, 247))
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(12), 0, dp(2))
        }
        music.addView(mediaTrackView, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf("⏮" to "previous", "Ⅱ" to "play_pause", "⏭" to "next").forEachIndexed { index, (glyph, action) ->
            val control = TextView(this).apply {
                text = glyph; textSize = if (index == 1) 19f else 16f
                gravity = Gravity.CENTER
                setTextColor(if (index == 1) Color.rgb(7, 18, 27) else Color.rgb(200, 218, 232))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (index == 1) Color.rgb(95, 205, 245) else Color.rgb(35, 48, 62))
                    if (index != 1) setStroke(dp(1), Color.rgb(65, 87, 108))
                }
                isClickable = true; isFocusable = true
                setOnClickListener { dispatchMediaCommand(action) }
            }
            controls.addView(control, LinearLayout.LayoutParams(dp(if (index == 1) 44 else 38), dp(if (index == 1) 44 else 38)).apply {
                if (index != 1) setMargins(dp(9), 0, dp(9), 0)
            })
        }
        music.addView(controls, LinearLayout.LayoutParams(-1, dp(46)))
        music.setOnClickListener { refreshSnapshot() }
        header.addView(music, LinearLayout.LayoutParams(0, dp(166), 1.42f).apply { leftMargin = dp(5) })
        header.gravity = Gravity.TOP
        page1.addView(header, LinearLayout.LayoutParams(-1, dp(184)))

        val page2 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(4)) }
        val metricGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        listOf(listOf("cpu" to "CPU", "gpu" to "GPU"), listOf("ram" to "ОЗУ", "network" to "СЕТЬ")).forEach { line ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            line.forEach { (id, label) ->
                val card = templatePanel(label).apply { setPadding(dp(11), dp(8), dp(11), dp(7)) }
                val value = TextView(this@MainActivity).apply { text = "—"; textSize = 22f; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); setTextColor(Color.rgb(225,232,240)); setPadding(0, dp(3), 0, 0) }
                val detail = TextView(this@MainActivity).apply { text = ""; textSize = 9f; setTextColor(Color.rgb(145,160,178)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
                val graph = MiniGraphView(this@MainActivity)
                graph.setSamples(metricHistory[id]?.toList().orEmpty())
                templateMetricViews[id] = value
                metricDetails[id] = detail
                metricGraphs[id] = graph
                card.addView(value)
                card.addView(detail)
                card.addView(graph, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })
                r.addView(card, LinearLayout.LayoutParams(0, dp(126), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            metricGrid.addView(r, LinearLayout.LayoutParams(-1, dp(134)))
        }
        page2.addView(metricGrid, LinearLayout.LayoutParams(-1, 0, 1f))

        val page3 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(5), dp(12), dp(4)) }
        listOf(
            listOf("МИКРОФОН" to "mic_toggle", "БЛОКИРОВКА ПК" to "lock"),
            listOf("POWERSHELL · ADMIN" to "open_powershell", "ПАРАМЕТРЫ WINDOWS" to "open_settings"),
            listOf("ЗВУК ВЫКЛ / ВКЛ" to "mute", " " to "")
        ).forEach { line ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            line.forEach { (label, action) ->
                val button = if (action.isBlank()) View(this).apply { isClickable = false } else smallButton(label) { sendAction(action) }
                r.addView(button, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(3), dp(4), dp(3)) })
            }
            page3.addView(r, LinearLayout.LayoutParams(-1, dp(54)))
        }
        listOf(page1, page2, page3).forEach { strip.addView(it, LinearLayout.LayoutParams(width, -1)) }
        val pagerFrame = FrameLayout(this)
        pagerFrame.addView(pager, FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = dp(30) })
        val sharedIndicator = buildTemplatePageIndicator()
        pagerFrame.addView(sharedIndicator, FrameLayout.LayoutParams(-1, dp(26), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        templateHost.addView(pagerFrame, FrameLayout.LayoutParams(-1, -1))
        pager.post { pager.scrollTo(templatePageIndex.coerceIn(0,2) * width, 0); updateTemplatePageIndicators() }
        updateTemplateClock(bigTime)
        requestWeatherLocation()
        } catch (error: Throwable) {
            templateHost.removeAllViews()
            val message = "${error.javaClass.simpleName}: ${error.message ?: "без описания"}"
            templateHost.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(16), dp(20), dp(16))
                addView(TextView(this@MainActivity).apply {
                    text = "НЕ УДАЛОСЬ ОТКРЫТЬ ШАБЛОН"
                    textSize = 16f
                    setTextColor(Color.rgb(255, 130, 130))
                    gravity = Gravity.CENTER
                })
                addView(TextView(this@MainActivity).apply {
                    text = message
                    textSize = 12f
                    setTextColor(Color.rgb(210, 215, 225))
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(12))
                })
                addView(smallButton("ПОВТОРИТЬ") { buildTemplatePages() })
                addView(smallButton("ВЕРНУТЬСЯ В КАСТОМНЫЙ") { setScreenMode("custom") })
            }, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun buildTemplatePageIndicator(): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(5), 0, dp(3)) }
        repeat(3) { index ->
            val marker = View(this).apply {
                background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(Color.rgb(75,88,103)) }
                isClickable = true
                setOnClickListener { templatePageIndex = index; templatePager.smoothScrollTo(index * resources.displayMetrics.widthPixels, 0); updateTemplatePageIndicators() }
            }
            row.addView(marker, LinearLayout.LayoutParams(dp(20), dp(4)).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        templatePageIndicators.add(row)
        updateTemplatePageIndicators()
        return row
    }

    private fun updateTemplatePageIndicators() {
        templatePageIndicators.forEach { row ->
            for (i in 0 until row.childCount) {
                row.getChildAt(i).background = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(if (i == templatePageIndex) themeAccent() else Color.rgb(75,88,103))
                }
            }
        }
    }

    private fun buildFixedCalendar(): View {
        val today = java.util.Calendar.getInstance()
        val year = today.get(java.util.Calendar.YEAR)
        val month = today.get(java.util.Calendar.MONTH)
        val todayNumber = today.get(java.util.Calendar.DAY_OF_MONTH)
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(5), dp(8), dp(4)) }
        val title = java.text.SimpleDateFormat("LLLL yyyy", java.util.Locale("ru")).format(today.time).replaceFirstChar { it.uppercase() }
        outer.addView(TextView(this).apply { text = title; textSize = 14f; setTextColor(Color.rgb(195,207,220)); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(-1, dp(27)))
        val weekdays = listOf("ПН","ВТ","СР","ЧТ","ПТ","СБ","ВС")
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        weekdays.forEach { label -> head.addView(TextView(this).apply { text = label; gravity = Gravity.CENTER; textSize = 10f; setTextColor(Color.rgb(115,132,150)) }, LinearLayout.LayoutParams(0, dp(22), 1f)) }
        outer.addView(head)
        val cal = java.util.Calendar.getInstance().apply { set(year, month, 1) }
        val offset = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
        val days = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
        val rows = (offset + days + 6) / 7
        var day = 1
        repeat(rows) { rowIndex ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(7) { col ->
                val slot = rowIndex * 7 + col
                if (slot < offset || day > days) row.addView(View(this), LinearLayout.LayoutParams(0, -1, 1f))
                else {
                    val number = day++
                    val cell = TextView(this).apply {
                        text = number.toString(); gravity = Gravity.CENTER; textSize = 14f
                        setTextColor(if (number == todayNumber) Color.WHITE else Color.rgb(160,174,190))
                        if (number == todayNumber) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(47,93,111)); setStroke(dp(1), Color.rgb(91,150,166)) }
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
                }
            }
            outer.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        return outer
    }

    private fun requestWeatherLocation(force: Boolean = false) {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 741)
            if (::weatherView.isInitialized) weatherView.text = "Погода · разреши геолокацию"
            return
        }
        try {
            val manager = getSystemService(LOCATION_SERVICE) as LocationManager
            val location = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .mapNotNull { provider -> try { manager.getLastKnownLocation(provider) } catch (_: SecurityException) { null } }
                .maxByOrNull { it.time }
            if (location != null) fetchWeather(location)
            else {
                if (::weatherView.isInitialized) weatherView.text = "Погода · определяю координаты"
                val listener = object : android.location.LocationListener {
                    override fun onLocationChanged(location: Location) {
                        try { manager.removeUpdates(this) } catch (_: Exception) { }
                        fetchWeather(location)
                    }
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) { }
                    override fun onProviderEnabled(provider: String) { }
                    override fun onProviderDisabled(provider: String) { }
                }
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
            }
        } catch (_: Exception) {
            if (::weatherView.isInitialized) weatherView.text = "Погода · недоступна"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 741 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) requestWeatherLocation(true)
        else if (requestCode == 741 && ::weatherView.isInitialized) weatherView.text = "Погода · геолокация отключена"
    }

    private fun fetchWeather(location: Location) {
        executor.execute {
            try {
                val url = URL("https://api.open-meteo.com/v1/forecast?latitude=" + location.latitude + "&longitude=" + location.longitude + "&current=temperature_2m,apparent_temperature,weather_code&timezone=auto")
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 7000
                connection.readTimeout = 7000
                val result = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                connection.disconnect()
                val current = result.optJSONObject("current") ?: JSONObject()
                val temp = current.optDouble("temperature_2m", Double.NaN)
                val feel = current.optDouble("apparent_temperature", Double.NaN)
                val code = current.optInt("weather_code", -1)
                val condition = when (code) {
                    0 -> "ясно"
                    1, 2 -> "переменная облачность"
                    3 -> "облачно"
                    45, 48 -> "туман"
                    in 51..67 -> "дождь"
                    in 71..77 -> "снег"
                    in 80..82 -> "ливень"
                    in 85..86 -> "снегопад"
                    in 95..99 -> "гроза"
                    else -> "погода"
                }
                val city = try {
                    @Suppress("DEPRECATION")
                    val address = android.location.Geocoder(this, java.util.Locale("ru")).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
                    address?.locality ?: address?.subAdminArea ?: address?.adminArea
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (::weatherView.isInitialized) {
                        val place = city?.takeIf { it.isNotBlank() } ?: "Моё местоположение"
                        weatherView.text = if (temp.isNaN()) place else "$place\n" + String.format(java.util.Locale("ru"), "%.0f° · %s · ощущается %.0f°", temp, condition, feel)
                    }
                }
            } catch (_: Exception) {
                runOnUiThread { if (::weatherView.isInitialized) weatherView.text = "Погода · нет соединения" }
            }
        }
    }

    private fun updateTemplateClock(view: TextView) {
        val task = object : Runnable {
            override fun run() {
                if (!view.isAttachedToWindow || screenMode != "template") return
                view.text = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
                view.postDelayed(this, 1000)
            }
        }
        view.post(task)
    }

    private fun addMetricSample(key: String, value: Double) {
        if (value.isNaN() || value.isInfinite()) return
        val samples = metricHistory.getOrPut(key) { ArrayDeque<Float>() }
        samples.addLast(value.toFloat())
        while (samples.size > 48) samples.removeFirst()
        metricGraphs[key]?.setSamples(samples.toList())
    }

    private inner class MiniGraphView(context: android.content.Context) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private var samples: List<Float> = emptyList()
        fun setSamples(values: List<Float>) { samples = values; invalidate() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (samples.size < 2) return
            val minValue = samples.minOrNull() ?: 0f
            val maxValue = samples.maxOrNull() ?: 100f
            val span = (maxValue - minValue).coerceAtLeast(1f)
            val pad = dp(3).toFloat()
            val path = Path()
            samples.forEachIndexed { index, value ->
                val x = pad + (width - 2 * pad) * index / (samples.size - 1).toFloat()
                val y = height - pad - (value - minValue) / span * (height - 2 * pad)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            line.color = themeAccent()
            canvas.drawPath(path, line)
            val area = Path(path).apply { lineTo(width - pad, height.toFloat()); lineTo(pad, height.toFloat()); close() }
            fill.color = Color.argb(24, Color.red(themeAccent()), Color.green(themeAccent()), Color.blue(themeAccent()))
            canvas.drawPath(area, fill)
        }
    }
    private fun dispatchMediaCommand(action: String) {
        val pcAction = when (action) {
            "previous" -> "previous"
            "next" -> "next"
            else -> "play_pause"
        }
        val host = prefs.getString("host", "").orEmpty()
        val token = prefs.getString("token", "").orEmpty()
        if (host.isBlank() || token.isBlank()) {
            showPairingRequired()
            return
        }
        executor.execute {
            try {
                requestJson("http://$host/api/mobile/media/action", "POST", token, JSONObject().put("action", pcAction))
                handler.post { refreshSnapshot() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, e.message ?: "Не удалось управлять плеером ПК", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun saveWidgetSettings() {
        val order = JSONArray()
        selectedWidgets.forEach { order.put(it) }
        prefs.edit()
            .putStringSet("screen_widgets", selectedWidgets.toSet())
            .putString("screen_widget_order", order.toString())
            .putString("screen_widget_config", widgetConfigs.toString())
            .apply()
    }

    private fun widgetConfig(id: String): JSONObject = widgetConfigs.optJSONObject(id) ?: JSONObject()

    private fun widgetOption(id: String, key: String, fallback: String): String = widgetConfig(id).optString(key, fallback)

    private fun setWidgetOption(id: String, key: String, value: String) {
        val config = widgetConfig(id)
        config.put(key, value)
        if (key == "shape" || key == "size") {
            config.remove("wf")
            config.remove("hf")
        }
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
        addConfigChoices(componentConfigHolder, "ФОРМА ПЛИТКИ", listOf(
            "square" to "Квадрат", "rounded" to "Скруглённая", "oval" to "Овал",
            "capsule" to "Капсула", "wide" to "Широкая"
        ), widgetOption(id, "shape", "square")) { setWidgetOption(id, "shape", it) }
        addConfigChoices(componentConfigHolder, "РАЗМЕР", listOf("small" to "Маленький", "normal" to "Обычный", "large" to "Крупный"), widgetOption(id, "size", "normal")) { setWidgetOption(id, "size", it) }
        addConfigChoices(componentConfigHolder, "СТИЛЬ ДАННЫХ", listOf(
            "classic" to "Классика", "minimal" to "Минимализм", "neon" to "Неон",
            "glass" to "Стекло", "gradient" to "Градиент", "outline" to "Контур", "matrix" to "Matrix", "amber" to "Amber"
        ), widgetOption(id, "style", "classic")) { setWidgetOption(id, "style", it) }
        val scale = widgetConfig(id).optInt("scale", 100).coerceIn(70, 250)
        val scaleLabel = TextView(this).apply { text = "МАСШТАБ ДАННЫХ · $scale%"; textSize = 10f; setTextColor(Color.rgb(148, 160, 178)) }
        componentConfigHolder.addView(scaleLabel)
        val seek = SeekBar(this).apply { max = 180; progress = scale - 70; progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(72, 190, 255)); thumbTintList = android.content.res.ColorStateList.valueOf(Color.rgb(72, 190, 255)) }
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
        parent.addView(sectionTitle(title), LinearLayout.LayoutParams(-1, dp(23)))
        val label = options.firstOrNull { it.first == selected }?.second ?: options.firstOrNull()?.second.orEmpty()
        parent.addView(smallButton("$label  ▾") {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(options.map { it.second }.toTypedArray(), options.indexOfFirst { it.first == selected }) { dialog, which ->
                    onPick(options[which].first); dialog.dismiss()
                }.setNegativeButton("Закрыть", null).show()
        }, LinearLayout.LayoutParams(-1, dp(44)))
    }

    private fun startTileArrangeMode() {
        if (selectedWidgets.isEmpty()) {
            Toast.makeText(this, "Сначала включи хотя бы одну плитку", Toast.LENGTH_SHORT).show()
            return
        }
        originalWidgetOrder = LinkedHashSet(selectedWidgets)
        originalWidgetConfigs = JSONObject(widgetConfigs.toString())
        isTileArrangeMode = true
        configureTileArrangeBar()
        pageScroll.scrollTo(0, 0)
        pageScroll.requestDisallowInterceptTouchEvent(true)
        tileArrangeBar.visibility = View.VISIBLE
        rebuildScreenTiles()
        showPage("screen")
        Toast.makeText(this, "Перетаскивай плитки свободно. Двумя пальцами меняй их размер.", Toast.LENGTH_LONG).show()
    }

    private fun finishTileArrangeMode(save: Boolean) {
        if (!isTileArrangeMode) return
        if (save) {
            persistAllTileGeometry()
            saveWidgetSettings()
            Toast.makeText(this, "Расположение и размеры плиток сохранены", Toast.LENGTH_SHORT).show()
        } else {
            selectedWidgets = LinkedHashSet(originalWidgetOrder)
            widgetConfigs = JSONObject(originalWidgetConfigs.toString())
            saveWidgetSettings()
            Toast.makeText(this, "Изменения отменены", Toast.LENGTH_SHORT).show()
        }
        isTileArrangeMode = false
        configureTileArrangeBar()
        pageScroll.requestDisallowInterceptTouchEvent(false)
        tileArrangeBar.visibility = View.GONE
        rebuildScreenTiles()
        showPage("custom")
        showSettingsSection(true)
        renderComponentSettings()
    }

    private fun configureTileArrangeBar() {
        if (!::tileArrangeBar.isInitialized || !::screenWidgetHolder.isInitialized) return
        val parent = tileArrangeBar.parent as? LinearLayout ?: return
        parent.removeView(tileArrangeBar)
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (landscape && isTileArrangeMode) {
            tileArrangeBar.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            tileArrangeBar.setPadding(dp(4), dp(2), dp(4), dp(2))
            tileArrangeBar.getChildAt(0).layoutParams = LinearLayout.LayoutParams(dp(104), dp(34)).apply { rightMargin = dp(5) }
            tileArrangeBar.getChildAt(1).layoutParams = LinearLayout.LayoutParams(dp(78), dp(34))
            parent.addView(tileArrangeBar, 0)
        } else {
            tileArrangeBar.gravity = Gravity.CENTER
            tileArrangeBar.setPadding(0, dp(8), 0, dp(8))
            tileArrangeBar.getChildAt(0).layoutParams = LinearLayout.LayoutParams(0, dp(50), 1f).apply { rightMargin = dp(6) }
            tileArrangeBar.getChildAt(1).layoutParams = LinearLayout.LayoutParams(0, dp(50), 1f)
            parent.addView(tileArrangeBar)
        }
    }

    private fun persistAllTileGeometry() {
        if (!::screenWidgetHolder.isInitialized) return
        selectedWidgets.forEach { id -> screenTileViews[id]?.let { persistTileGeometry(it, id) } }
    }

    private fun reorderScreenWidget(sourceId: String, targetId: String) {
        if (!isTileArrangeMode || sourceId == targetId) return
        val items = selectedWidgets.toMutableList()
        val from = items.indexOf(sourceId)
        val to = items.indexOf(targetId)
        if (from < 0 || to < 0) return
        val moved = items.removeAt(from)
        items.add(to, moved)
        selectedWidgets = LinkedHashSet(items)
        rebuildScreenTiles()
    }

    private fun screenWidgetName(id: String): String = when (id) {
        "cpu" -> "CPU"; "gpu" -> "GPU"; "cpu_temp" -> "CPU TEMP"; "gpu_temp" -> "GPU TEMP"
        "cpu_voltage" -> "CPU VOLT"; "gpu_voltage" -> "GPU VOLT"; "cpu_power" -> "CPU POWER"; "gpu_power" -> "GPU POWER"
        "frequency" -> "CPU FREQ"; "ram" -> "RAM"; "fans" -> "FANS"; "network" -> "NETWORK"; "disks" -> "DISKS"; else -> "PC"
    }

    private fun rebuildScreenTiles() {
        if (!::screenWidgetHolder.isInitialized) return
        renderScreenCanvas()
    }

    private fun renderScreenCanvas() {
        screenWidgetHolder.removeAllViews()
        themePanels.removeAll(screenTilePanels.toSet())
        screenTilePanels.clear()
        screenTiles.clear()
        screenTileViews.clear()

        val ids = selectedWidgets.toList()
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val orientationKey = if (landscape) "geometry_landscape" else "geometry_portrait"
        val renderIds = if (landscape) {
            ids.sortedBy { id ->
                val cfg = widgetConfig(id)
                (cfg.optJSONObject(orientationKey)?.optInt("z", ids.indexOf(id)) ?: ids.indexOf(id))
            }
        } else ids
        val columns = if (landscape) 3 else 2
        val canvasWidth = resources.displayMetrics.widthPixels.coerceAtLeast(dp(180))

        // Build a collision-free default grid. Each orientation has its own saved geometry,
        // so a 3-column landscape layout cannot be reused as a 2-column portrait layout.
        val defaultPositions = linkedMapOf<String, Pair<Float, Float>>()
        var row = 0
        var column = 0
        ids.forEach { id ->
            val shape = widgetOption(id, "shape", "square")
            val fullRow = shape == "wide" || shape == "capsule" || shape == "oval"
            if (fullRow && column != 0) {
                row++
                column = 0
            }
            val x = when {
                shape == "wide" || shape == "capsule" -> 0f
                shape == "oval" -> 0.5f
                columns <= 1 -> 0f
                else -> column.toFloat() / (columns - 1).toFloat()
            }
            defaultPositions[id] = x to row.toFloat()
            if (fullRow) {
                row++
                column = 0
            } else {
                column++
                if (column >= columns) {
                    row++
                    column = 0
                }
            }
        }

        val rowCount = (row + if (column > 0) 1 else 0).coerceAtLeast(1)
        val rowStep = dp(if (landscape) 78 else 126)
        val canvasHeight = maxOf(dp(if (landscape) 260 else 590), rowCount * rowStep + dp(24))
        screenWidgetHolder.minimumHeight = canvasHeight
        screenWidgetHolder.layoutParams = screenWidgetHolder.layoutParams.apply { height = canvasHeight }

        if (ids.isEmpty()) {
            screenWidgetHolder.addView(TextView(this).apply {
                text = "Добавь плитки в настройках"
                setTextColor(Color.rgb(148,160,178))
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, dp(100)))
            return
        }

        renderIds.forEach { id ->
            val cfg = widgetConfig(id)
            val orientationKey = if (landscape) "geometry_landscape" else "geometry_portrait"
            val savedGeometry = cfg.optJSONObject(orientationKey)
            val legacyMatchesOrientation = cfg.optString("geometry_orientation") == orientationKey
            val geometry = savedGeometry ?: if (legacyMatchesOrientation) cfg else JSONObject()

            val shape = widgetOption(id, "shape", "square")
            val defaultW = when (shape) {
                "wide", "capsule" -> .96f
                "oval" -> .72f
                else -> if (landscape) .30f else .46f
            }
            val sizeHeight = when (widgetOption(id, "size", "normal")) {
                "small" -> .72f
                "large" -> 1.28f
                else -> 1f
            }
            val shapeHeight = when (shape) {
                "oval" -> .92f
                "capsule" -> .64f
                else -> 1f
            }
            val defaultPixelHeight = dp(if (landscape) 68 else 108) * sizeHeight * shapeHeight
            val defaultH = (defaultPixelHeight / canvasHeight.toFloat()).coerceIn(.08f, .8f)
            val wf = geometry.optDouble("wf", defaultW.toDouble()).toFloat().coerceIn(.16f, 1f)
            val hf = geometry.optDouble("hf", defaultH.toDouble()).toFloat().coerceIn(.08f, .8f)
            val width = (canvasWidth * wf).toInt().coerceIn(dp(90), canvasWidth)
            val height = (canvasHeight * hf).toInt().coerceIn(dp(55), canvasHeight)

            val defaultSlot = defaultPositions[id] ?: (0f to 0f)
            val defaultTop = (defaultSlot.second.toInt() * rowStep).coerceAtMost((canvasHeight - height).coerceAtLeast(0))
            val defaultLeft = ((canvasWidth - width).coerceAtLeast(0) * defaultSlot.first).toInt()
            val xFrac = geometry.optDouble("x", if (canvasWidth > width) defaultLeft.toDouble() / (canvasWidth - width).toDouble() else 0.0).toFloat().coerceIn(0f, 1f)
            val yFrac = geometry.optDouble("y", if (canvasHeight > height) defaultTop.toDouble() / (canvasHeight - height).toDouble() else 0.0).toFloat().coerceIn(0f, 1f)
            val x = ((canvasWidth - width).coerceAtLeast(0) * xFrac).toInt()
            val y = ((canvasHeight - height).coerceAtLeast(0) * yFrac).toInt()

            val tile = screenMetricTile(id, false)
            screenTiles[id] = tile.second
            screenTileViews[id] = tile.first
            if (isTileArrangeMode) attachTileGestures(tile.first, id)
            screenWidgetHolder.addView(tile.first, FrameLayout.LayoutParams(width, height).apply {
                leftMargin = x
                topMargin = y
            })
        }
    }

    private fun attachTileGestures(tile: View, id: String) {
        var downRawX = 0f
        var downRawY = 0f
        var startLeft = 0
        var startTop = 0
        var hadMultiplePointers = false
        var rebaseNextMove = false
        val normalBackground = tile.background?.constantState?.newDrawable()?.mutate()
        val minimalStyle = widgetOption(id, "style", "classic") == "minimal"
        val shapeRadius = when (widgetOption(id, "shape", "square")) {
            "oval" -> dp(60).toFloat()
            "capsule" -> dp(100).toFloat()
            "rounded" -> dp(26).toFloat()
            "wide" -> dp(20).toFloat()
            else -> dp(5).toFloat()
        }

        val detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val lp = tile.layoutParams as FrameLayout.LayoutParams
                val centerX = lp.leftMargin + lp.width / 2f
                val centerY = lp.topMargin + lp.height / 2f
                val maxWidth = screenWidgetHolder.width.coerceAtLeast(dp(100))
                val maxHeight = screenWidgetHolder.height.coerceAtLeast(dp(80))
                lp.width = (lp.width * detector.scaleFactor).toInt().coerceIn(dp(90), maxWidth)
                lp.height = (lp.height * detector.scaleFactor).toInt().coerceIn(dp(55), maxHeight)
                lp.leftMargin = (centerX - lp.width / 2f).toInt()
                    .coerceIn(0, (maxWidth - lp.width).coerceAtLeast(0))
                lp.topMargin = (centerY - lp.height / 2f).toInt()
                    .coerceIn(0, (maxHeight - lp.height).coerceAtLeast(0))
                tile.layoutParams = lp
                persistTileGeometry(tile, id)
                return true
            }
        })

        tile.setOnTouchListener { view, event ->
            detector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    val lp = view.layoutParams as FrameLayout.LayoutParams
                    startLeft = lp.leftMargin
                    startTop = lp.topMargin
                    hadMultiplePointers = false
                    rebaseNextMove = false
                    view.bringToFront()
                    persistAllTileGeometry()
                    if (minimalStyle) {
                        view.background = GradientDrawable().apply {
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(2), themeAccent())
                            cornerRadius = shapeRadius
                        }
                        view.elevation = dp(8).toFloat()
                    }
                    pageScroll.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    hadMultiplePointers = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount == 1 && !detector.isInProgress) {
                        val lp = view.layoutParams as FrameLayout.LayoutParams
                        if (hadMultiplePointers || rebaseNextMove) {
                            downRawX = event.rawX
                            downRawY = event.rawY
                            startLeft = lp.leftMargin
                            startTop = lp.topMargin
                            hadMultiplePointers = false
                            rebaseNextMove = false
                        } else {
                            val maxLeft = (screenWidgetHolder.width - lp.width).coerceAtLeast(0)
                            val maxTop = (screenWidgetHolder.height - lp.height).coerceAtLeast(0)
                            lp.leftMargin = (startLeft + event.rawX - downRawX).toInt().coerceIn(0, maxLeft)
                            lp.topMargin = (startTop + event.rawY - downRawY).toInt().coerceIn(0, maxTop)
                            view.layoutParams = lp
                            persistTileGeometry(view, id)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    rebaseNextMove = true
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    persistTileGeometry(view, id)
                    if (minimalStyle) {
                        view.background = normalBackground
                        view.elevation = 0f
                    }
                    pageScroll.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> true
            }
        }
    }

    private fun persistTileGeometry(tile: View, id: String) {
        val lp = tile.layoutParams as FrameLayout.LayoutParams
        val canvasWidth = screenWidgetHolder.width.coerceAtLeast(dp(100))
        val canvasHeight = screenWidgetHolder.height.coerceAtLeast(dp(100))
        val maxX = (canvasWidth - lp.width).coerceAtLeast(1)
        val maxY = (canvasHeight - lp.height).coerceAtLeast(1)
        val geometry = JSONObject().apply {
            put("x", (lp.leftMargin.toFloat() / maxX).coerceIn(0f, 1f).toDouble())
            put("y", (lp.topMargin.toFloat() / maxY).coerceIn(0f, 1f).toDouble())
            put("wf", (lp.width.toFloat() / canvasWidth).coerceIn(.16f, 1f).toDouble())
            put("hf", (lp.height.toFloat() / canvasHeight).coerceIn(.08f, .8f).toDouble())
            put("z", screenWidgetHolder.indexOfChild(tile))
        }
        val cfg = widgetConfig(id)
        val orientationKey = if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            "geometry_landscape"
        } else "geometry_portrait"
        cfg.put(orientationKey, geometry)
        cfg.put("geometry_orientation", orientationKey)
        // Keep legacy root values for compatibility with older builds.
        geometry.keys().forEach { key -> cfg.put(key, geometry.optDouble(key)) }
        widgetConfigs.put(id, cfg)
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
        } else {
            previewTiles.clear()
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
        val columns = if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) 3 else 2
        var index = 0
        while (index < ids.size) {
            val id = ids[index]
            val shape = widgetOption(id, "shape", "square")
            val fullWidth = shape == "wide" || shape == "oval" || shape == "capsule"
            if (fullWidth) {
                val tile = screenMetricTile(id, preview)
                if (preview) previewTiles[id] = tile.second else screenTiles[id] = tile.second
                val height = tileHeight(id)
                val targetHeight = when (shape) {
                    "oval" -> (height * 0.82f).toInt()
                    "capsule" -> (height * 0.58f).toInt()
                    else -> height
                }
                holder.addView(tile.first, LinearLayout.LayoutParams(-1, dp(targetHeight)).apply { bottomMargin = dp(8) })
                index++
            } else {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val rowIds = mutableListOf<String>()
                repeat(columns) {
                    if (index < ids.size && widgetOption(ids[index], "shape", "square") !in setOf("wide", "oval", "capsule")) {
                        rowIds.add(ids[index])
                        index++
                    }
                }
                val rowHeight = rowIds.maxOfOrNull { tileHeight(it) } ?: 136
                rowIds.forEachIndexed { column, tileId ->
                    val tile = screenMetricTile(tileId, preview)
                    if (preview) previewTiles[tileId] = tile.second else screenTiles[tileId] = tile.second
                    row.addView(tile.first, LinearLayout.LayoutParams(0, dp(tileHeight(tileId)), 1f).apply {
                        if (column > 0) leftMargin = dp(4)
                        if (column < columns - 1) rightMargin = dp(4)
                    })
                }
                repeat(columns - rowIds.size) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, dp(rowHeight), 1f))
                }
                holder.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
        }
    }

    private fun tileHeight(id: String): Int = when (widgetOption(id, "size", "normal")) { "small" -> 92; "large" -> 184; else -> 136 }

    private fun screenMetricTile(id: String, preview: Boolean = false): Pair<View, TextView> {
        val shape = widgetOption(id, "shape", "square")
        val style = widgetOption(id, "style", "classic")
        val scale = widgetConfig(id).optInt("scale", 100).coerceIn(70, 250) / 100f
        val sizeFactor = when (widgetOption(id, "size", "normal")) { "small" -> 0.78f; "large" -> 1.12f; else -> 1f }
        val fill = when (style) {
            "minimal", "outline" -> Color.TRANSPARENT
            "neon" -> Color.rgb(5, 32, 38)
            "glass" -> Color.argb(170, 30, 52, 72)
            "gradient" -> Color.rgb(20, 42, 68)
            "matrix" -> Color.rgb(5, 24, 17)
            "amber" -> Color.rgb(38, 27, 10)
            else -> when (currentTheme) { "light", "white" -> Color.rgb(29,35,43); "neon" -> Color.rgb(20,34,39); "graphite" -> Color.rgb(31,36,43); "retro" -> Color.rgb(42,36,29); else -> Color.rgb(24,31,40) }
        }
        val stroke = when (style) {
            "minimal" -> Color.TRANSPARENT
            "neon" -> Color.rgb(0, 255, 205)
            "glass" -> Color.rgb(95, 175, 225)
            "gradient" -> Color.rgb(90, 130, 220)
            "outline" -> Color.rgb(72, 190, 255)
            "matrix" -> Color.rgb(45, 220, 110)
            "amber" -> Color.rgb(240, 170, 55)
            else -> when (currentTheme) { "light", "white" -> Color.rgb(205,214,225); "neon" -> Color.rgb(0,150,130); "graphite" -> Color.rgb(85,96,110); "retro" -> Color.rgb(175,135,80); else -> Color.rgb(38,53,70) }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable(
                if (style == "gradient") GradientDrawable.Orientation.TL_BR else GradientDrawable.Orientation.LEFT_RIGHT,
                if (style == "gradient") intArrayOf(Color.rgb(17, 48, 77), Color.rgb(30, 35, 75)) else intArrayOf(fill, fill)
            ).apply {
                setStroke(dp(if (style == "neon" || style == "outline") 2 else 1), stroke)
                cornerRadius = when (shape) {
                    "oval" -> dp(60).toFloat()
                    "capsule" -> dp(100).toFloat()
                    "rounded" -> dp(26).toFloat()
                    "wide" -> dp(20).toFloat()
                    else -> dp(5).toFloat()
                }
            }
            contentDescription = screenWidgetName(id)
        }
        val title = TextView(this).apply {
            text = screenWidgetName(id); textSize = 11f * scale * sizeFactor; gravity = Gravity.CENTER
            setTextColor(when (style) {
                "neon" -> Color.rgb(90, 235, 205)
                "matrix" -> Color.rgb(80, 255, 135)
                "amber" -> Color.rgb(255, 190, 80)
                else -> when (currentTheme) { "light", "white" -> Color.rgb(80,95,115); "neon" -> Color.rgb(0,220,185); "graphite" -> Color.rgb(185,195,208); "retro" -> Color.rgb(220,190,140); else -> Color.rgb(145,164,184) }
            })
            typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f
        }
        val value = TextView(this).apply {
            text = if (preview) "Ожидание данных" else "—"; textSize = 23f * scale * sizeFactor; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(when (style) {
                "neon" -> Color.rgb(85, 245, 220)
                "matrix" -> Color.rgb(100, 255, 140)
                "amber" -> Color.rgb(255, 190, 80)
                else -> when (currentTheme) { "light", "white" -> Color.rgb(190,205,220); "neon" -> Color.rgb(175,210,205); "graphite" -> Color.rgb(195,205,215); "retro" -> Color.rgb(205,180,145); else -> Color.rgb(185,205,220) }
            })
            setPadding(0, dp(5), 0, 0); maxLines = 2
        }
        panel.addView(title)
        panel.addView(value)
        if (!preview) {
            screenTilePanels.add(panel)
            if (isTileArrangeMode) {
                panel.alpha = 0.94f
                panel.setOnLongClickListener {
                    val clip = ClipData.newPlainText("pulse-widget", id)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) it.startDragAndDrop(clip, View.DragShadowBuilder(it), null, 0)
                    else {
                        @Suppress("DEPRECATION")
                        it.startDrag(clip, View.DragShadowBuilder(it), null, 0)
                    }
                    true
                }
                panel.setOnDragListener { target, event ->
                    when (event.action) {
                        android.view.DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.hasMimeType("text/plain") == true
                        android.view.DragEvent.ACTION_DRAG_ENTERED -> { target.alpha = 0.58f; true }
                        android.view.DragEvent.ACTION_DRAG_EXITED -> { target.alpha = 0.94f; true }
                        android.view.DragEvent.ACTION_DROP -> {
                            target.alpha = 0.94f
                            val source = event.clipData.getItemAt(0).text?.toString().orEmpty()
                            reorderScreenWidget(source, id)
                            true
                        }
                        android.view.DragEvent.ACTION_DRAG_ENDED -> { target.alpha = 1f; true }
                        else -> true
                    }
                }
            }
        }
        return panel to value
    }

    private fun applyTheme(theme: String) {
        currentTheme = theme
        prefs.edit().putString("theme", theme).apply()
        val colors = when (theme) {
            "light", "white" -> Triple(Color.rgb(18,22,28), Color.rgb(29,35,43), Color.rgb(135,175,205))
            "neon" -> Triple(Color.rgb(10,17,23), Color.rgb(22,32,39), Color.rgb(75,190,170))
            "graphite" -> Triple(Color.rgb(15,18,23), Color.rgb(28,33,40), Color.rgb(155,170,188))
            "retro" -> Triple(Color.rgb(23,22,20), Color.rgb(36,33,29), Color.rgb(180,145,100))
            else -> Triple(Color.rgb(12,16,22), Color.rgb(23,29,37), Color.rgb(100,165,205))
        }
        if (::rootLayout.isInitialized) {
            rootLayout.setBackgroundColor(colors.first)
            refreshThemeTree(rootLayout)
        }
        if (::topBar.isInitialized) topBar.setBackgroundColor(colors.second)
        if (::navBar.isInitialized) navBar.setBackgroundColor(colors.second)
        if (::deviceStatusPanel.isInitialized) deviceStatusPanel.setBackgroundColor(colors.second)
        if (::topBar.isInitialized && topBar.childCount > 0) (topBar.getChildAt(0) as? TextView)?.setTextColor(colors.third)
        if (::clockView.isInitialized) clockView.setTextColor(colors.third)
        if (::keepAwakeIndicator.isInitialized) {
            keepAwakeIndicator.setTextColor(colors.third)
            keepAwakeIndicator.background = rounded(Color.rgb(Color.red(colors.third) / 9, Color.green(colors.third) / 9, Color.blue(colors.third) / 9), colors.third)
        }
        val panelStroke = when (theme) { "neon" -> Color.rgb(0,180,155); "graphite" -> Color.rgb(90,102,118); "retro" -> Color.rgb(145,105,55); "light", "white" -> Color.rgb(205,214,225); else -> Color.rgb(42,53,68) }
        themePanels.forEach { panel -> panel.background = rounded(colors.second, panelStroke) }
        tabButtons.forEach { (name, item) ->
            (item.getChildAt(0) as? TextView)?.setTextColor(if (name == currentPageKey) colors.third else if (theme == "light" || theme == "white") Color.rgb(90,105,125) else Color.rgb(155,166,182))
            (item.getChildAt(1) as? TextView)?.setTextColor(if (name == currentPageKey) colors.third else if (theme == "light" || theme == "white") Color.rgb(90,105,125) else Color.rgb(155,166,182))
        }
        if (::screenWidgetHolder.isInitialized) rebuildScreenTiles()
        if (::componentPreviewHolder.isInitialized) rebuildSettingsPreview()
        if (::templateHost.isInitialized && screenMode == "template" && resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) buildTemplatePages()
        window.statusBarColor = colors.first
        window.navigationBarColor = colors.first
        Toast.makeText(this, "Тема: " + when(theme) { "light" -> "Светлая"; "white" -> "Белая"; "neon" -> "Неон"; "graphite" -> "Графит"; "retro" -> "Ретро"; else -> "Тёмная" }, Toast.LENGTH_SHORT).show()
    }

    private fun showPage(key: String) {
        if (ecoEnabled && key != "home") { ecoEnabled = false; updateEcoOverlay(); updateEcoButton() }
        currentPageKey = key
        WindowCompat.setDecorFitsSystemWindows(window, key != "screen")
        val windowParams = window.attributes
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            windowParams.layoutInDisplayCutoutMode = if (key == "screen" && resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            window.attributes = windowParams
        }
        pages.forEach { (name, view) -> view.visibility = if (name == key) View.VISIBLE else View.GONE }
        val showDeviceStatus = key == "home" || key == "screen"
        if (::topBar.isInitialized) topBar.visibility = if (key == "screen") View.GONE else View.VISIBLE
        if (::navBar.isInitialized) navBar.visibility = if (key == "screen") View.GONE else View.VISIBLE
        if (::rootLayout.isInitialized && rootLayout.childCount > 1) rootLayout.getChildAt(1).visibility = if (showDeviceStatus) View.VISIBLE else View.GONE
        if (::keepAwakeIndicator.isInitialized) keepAwakeIndicator.visibility = if (key == "screen") View.VISIBLE else View.GONE
        if (::tileArrangeBar.isInitialized) {
            tileArrangeBar.visibility = if (key == "screen" && isTileArrangeMode) View.VISIBLE else View.GONE
            if (key == "screen" && isTileArrangeMode) configureTileArrangeBar()
        }
        if (key == "screen") window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (key == "screen" && ::chargeAlertView.isInitialized) {
            updateDeviceStatus()
            updateScreenModeVisibility()
        }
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
        wifiStatusView.text = wifiLabel
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val charging = (battery?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        batteryIconView.update(percent.coerceAtLeast(0), charging)
        batteryStatusView.text = if (percent >= 0) "$percent%" else "—%"
        if (::ecoOverlay.isInitialized && ecoOverlay.visibility == View.VISIBLE) {
            val group = (0 until ecoOverlay.childCount).mapNotNull { ecoOverlay.getChildAt(it) as? LinearLayout }.firstOrNull()
            val parts = group?.tag as? Pair<*, *>
            (parts?.first as? BatteryIconView)?.update(percent.coerceAtLeast(0), charging)
            (parts?.second as? TextView)?.text = if (percent >= 0) "$percent%" else "—%"
        }
        if (::chargeAlertView.isInitialized) {
            val threshold = prefs.getInt("charge_alert_threshold", 20).coerceIn(10,50)
            val shouldAlert = percent in 0..threshold && !charging && currentPageKey == "screen"
            chargeAlertView.visibility = if (shouldAlert) View.VISIBLE else View.GONE
            if (shouldAlert && !chargeAlertWasActive) playCyberpunkChargeAlert()
            chargeAlertWasActive = shouldAlert
        }
        pcStatusView.text = if (pcConnected) "💻  ПК: подключён" else "💻  ПК: ожидание"
        pcStatusView.setTextColor(if (pcConnected) Color.rgb(72, 190, 255) else Color.rgb(155, 166, 182))
    }

    private fun playCyberpunkChargeAlert() {
        try {
            val sampleRate = 22050
            val durationSeconds = 1.05
            val count = (sampleRate * durationSeconds).toInt()
            val samples = ShortArray(count)
            for (i in 0 until count) {
                val t = i.toDouble() / sampleRate
                val phase = when {
                    t < 0.28 -> 2.0 * PI * (720.0 * t - 420.0 * t * t)
                    t < 0.56 -> 2.0 * PI * (201.6 + 210.0 * (t - 0.28) - 330.0 * (t - 0.28) * (t - 0.28))
                    else -> 2.0 * PI * (168.0 + 330.0 * (t - 0.56) - 520.0 * (t - 0.56) * (t - 0.56))
                }
                val gate = if (t < 0.28) 1.0 else if (t < 0.56) (if (((t * 18).toInt() % 2) == 0) 1.0 else 0.35) else (1.0 - (t - 0.56) / 0.49).coerceIn(0.0, 1.0)
                val envelope = (minOf(1.0, t * 24.0) * minOf(1.0, (durationSeconds - t) * 5.0)).coerceIn(0.0, 1.0)
                val wave = sin(phase) * 0.72 + sin(phase * 0.503) * 0.22 + sin(phase * 2.01) * 0.06
                samples[i] = (wave * gate * envelope * 27000.0).toInt().coerceIn(-30000, 30000).toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            handler.postDelayed({ try { track.stop() } catch (_: Exception) { }; track.release() }, 1400)
            speakChargeRequestOnce()
        } catch (_: Exception) { }
    }

    private fun speakChargeRequestOnce() {
        if (chargeSpeech == null) {
            chargeSpeech = TextToSpeech(this) { result ->
                if (result == TextToSpeech.SUCCESS) {
                    chargeSpeech?.language = java.util.Locale("ru", "RU")
                    chargeSpeech?.setSpeechRate(0.96f)
                    chargeSpeech?.setPitch(0.98f)
                    chargeSpeech?.speak("Нужно подать питание", TextToSpeech.QUEUE_FLUSH, android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }, "pulse-charge-request")
                }
            }
        } else {
            chargeSpeech?.speak("Нужно подать питание", TextToSpeech.QUEUE_FLUSH, null, "pulse-charge-request")
        }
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

    private fun refreshThemeTree(view: View) {
        if (view is Button) {
            view.setTextColor(Color.rgb(205,214,224))
            view.background = rounded(
                when (currentTheme) {
                    "neon" -> Color.rgb(7,32,38)
                    "graphite" -> Color.rgb(40,45,53)
                    "retro" -> Color.rgb(48,37,25)
                    "light", "white" -> Color.rgb(235,241,248)
                    else -> Color.rgb(30,37,48)
                },
                themeAccent()
            )
        }
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) refreshThemeTree(view.getChildAt(i))
        }
    }

    private fun themeAccent(): Int = when (currentTheme) { "neon" -> Color.rgb(75,190,170); "graphite" -> Color.rgb(155,170,188); "retro" -> Color.rgb(180,145,100); "light" -> Color.rgb(120,165,195); "white" -> Color.rgb(135,175,205); else -> Color.rgb(100,165,205) }

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(if (currentTheme == "light" || currentTheme == "white") Color.rgb(24,42,60) else Color.WHITE)
        background = rounded(when (currentTheme) { "neon" -> Color.rgb(22,39,44); "graphite" -> Color.rgb(34,40,48); "retro" -> Color.rgb(43,37,30); else -> Color.rgb(29,36,45) }, themeAccent())
        setOnClickListener { action() }
    }

    private fun rounded(fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill); setStroke(dp(1), stroke); cornerRadius = dp(13).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun buildWelcomeView(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(34))
            setBackgroundColor(Color.rgb(8, 11, 17))
        }
        val glow = TextView(this).apply {
            text = "P"
            textSize = 54f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(85, 210, 255))
            setShadowLayer(dp(18).toFloat(), 0f, 0f, Color.rgb(0, 115, 220))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(13, 30, 47))
                setStroke(dp(2), Color.rgb(40, 155, 220))
            }
        }
        val iconFrame = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(13, 30, 47))
                setStroke(dp(2), Color.rgb(40, 155, 220))
            }
        }
        val appIcon = ImageView(this).apply {
            try { setImageDrawable(packageManager.getApplicationIcon(packageName)) } catch (_: Exception) { setImageDrawable(null) }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        iconFrame.addView(appIcon, LinearLayout.LayoutParams(dp(104), dp(104)))
        page.addView(iconFrame, LinearLayout.LayoutParams(dp(132), dp(132)).apply { bottomMargin = dp(26) })
        page.addView(TextView(this).apply {
            text = "PULSE"
            textSize = 32f
            letterSpacing = .16f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(82, 195, 255))
        }, LinearLayout.LayoutParams(-1, -2))
        page.addView(TextView(this).apply {
            text = "МОНИТОРИНГ И УПРАВЛЕНИЕ ПК"
            textSize = 10f
            letterSpacing = .18f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(132, 153, 177))
            setPadding(0, dp(8), 0, dp(34))
        }, LinearLayout.LayoutParams(-1, -2))
        val scan = welcomeButton("Подключиться по QR", true) { startScanner() }
        page.addView(scan, LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(12) })
        val manual = welcomeButton("Подключиться вручную", false) { showManualPairDialog() }
        page.addView(manual, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(12) })
        val offline = welcomeButton("Войти без ПК", false) { enterOfflineMode() }
        page.addView(offline, LinearLayout.LayoutParams(-1, dp(56)))
        page.addView(TextView(this).apply {
            text = "Локальное подключение к компьютеру через PULSE Desktop"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(105, 121, 143))
            setPadding(dp(12), dp(28), dp(12), 0)
        }, LinearLayout.LayoutParams(-1, -2))
        return page
    }

    private fun welcomeButton(label: String, primary: Boolean, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (primary) Color.WHITE else Color.rgb(93, 202, 255))
            background = GradientDrawable().apply {
                setColor(if (primary) Color.rgb(20, 112, 174) else Color.rgb(13, 25, 38))
                setStroke(dp(1), if (primary) Color.rgb(62, 177, 235) else Color.rgb(40, 110, 150))
                cornerRadius = dp(17).toFloat()
            }
            setOnClickListener { action() }
        }

    private fun enterOfflineMode() {
        offlineMode = true
        pcConnected = false
        statusView.text = "Автономный режим"
        pcView.text = "Компьютер не подключён"
        connectionView.text = "PULSE работает без компьютера. Данные ПК и удалённое управление недоступны."
        hideWelcomeScreen()
        showPage("home")
        updateDeviceStatus()
        Toast.makeText(this, "Вход без ПК выполнен", Toast.LENGTH_SHORT).show()
    }

    private fun showWelcomeScreen() {
        pcConnected = false
        if (!::welcomeView.isInitialized) return
        topBar.visibility = View.GONE
        rootLayout.getChildAt(1).visibility = View.GONE
        rootLayout.getChildAt(2).visibility = View.GONE
        navBar.visibility = View.GONE
        welcomeView.visibility = View.VISIBLE
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.statusBars())
        updateDeviceStatus()
    }

    private fun hideWelcomeScreen() {
        if (!::welcomeView.isInitialized) return
        welcomeView.visibility = View.GONE
        topBar.visibility = View.VISIBLE
        rootLayout.getChildAt(1).visibility = View.VISIBLE
        rootLayout.getChildAt(2).visibility = View.VISIBLE
        navBar.visibility = View.VISIBLE
        showPage("home")
    }

    private fun showManualPairDialog() {
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        fun field(hint: String, inputType: Int = android.text.InputType.TYPE_CLASS_TEXT): EditText {
            val edit = EditText(this).apply {
                this.hint = hint
                this.inputType = inputType
                setSingleLine(true)
                setTextColor(Color.WHITE)
                setHintTextColor(Color.rgb(120, 137, 158))
            }
            fields.addView(edit, LinearLayout.LayoutParams(-1, dp(52)))
            return edit
        }
        val hostInput = field("IP-адрес компьютера, например 192.168.0.13")
        val codeInput = field("Одноразовый код подключения")
        val pcIdInput = field("ID компьютера из PULSE Desktop")
        val portInput = field("Порт (8765, если не менялся)", android.text.InputType.TYPE_CLASS_NUMBER).apply { setText("8765") }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Ручное подключение")
            .setMessage("Введи адрес, код и ID компьютера из окна подключения PULSE Desktop.")
            .setView(fields)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Подключиться", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val host = hostInput.text.toString().trim().removePrefix("http://").removePrefix("https://").substringBefore("/")
                val code = codeInput.text.toString().trim()
                val pcId = pcIdInput.text.toString().trim()
                val port = portInput.text.toString().trim().toIntOrNull() ?: 8765
                if (host.isBlank() || code.isBlank() || pcId.isBlank() || port !in 1..65535) {
                    Toast.makeText(this, "Заполни адрес, код, ID компьютера и проверь порт", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                dialog.dismiss()
                currentPcId = pcId
                statusView.text = "Подключаюсь…"
                executor.execute { pairWithPc(host.substringBeforeLast(":", host), port, code, pcId, "Компьютер") }
            }
        }
        dialog.show()
    }

    private fun showPairingRequired() {
        pcConnected = false
        pcView.text = "Нет выбранного компьютера"
        connectionView.text = "Открой PULSE Desktop на нужном ПК и отсканируй его QR-код. Код одноразовый и действует 2 минуты."
        statusView.text = "Не подключено"
        updateDeviceStatus()
        showWelcomeScreen()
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
                    .put("app_version", "1.1.11"))
            val result = requestJson("http://$host:$port/api/pair", "POST", null, body)
            if (!result.optBoolean("ok")) throw IOException(result.optString("error", "Не удалось подключиться"))
            val returnedPcId = result.optString("pc_id")
            if (returnedPcId != pcId) throw IOException("Ответ пришёл от другого компьютера. Подключение отменено.")
            val token = result.getString("token")
            prefs.edit().putString("host", "$host:$port").putString("token", token).putString("pc_id", pcId).putString("pc_name", result.optString("pc_name", pcName)).apply()
            runOnUiThread {
                statusView.text = "Подключено"
                connectionView.text = "Подключение подтверждено: $pcName · $host:$port"
                hideWelcomeScreen()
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
        if (offlineMode) return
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
            connection.setRequestProperty("User-Agent", "PULSE-Android/1.1.8 Android")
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
        val media = data.optJSONObject("media") ?: JSONObject()
        if (::mediaSourceView.isInitialized && ::mediaTrackView.isInitialized) {
            val active = media.optBoolean("active", false)
            val playing = media.optBoolean("playing", false)
            val source = media.optString("source", "PULSE PC")
            val title = media.optString("title", "").trim()
            val artist = media.optString("artist", "").trim()
            mediaSourceView.text = if (active) "$source  ·  ${if (playing) "ВОСПРОИЗВОДИТСЯ" else "ПАУЗА"}" else "PULSE PC  ·  ОЖИДАНИЕ"
            mediaTrackView.text = if (active) listOf(title.ifBlank { "Без названия" }, artist).filter { it.isNotBlank() }.joinToString("\n") else "На компьютере сейчас ничего не воспроизводится"
        }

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
        addMetricSample("cpu", cpuData.optDouble("usage", Double.NaN))
        addMetricSample("gpu", gpuData.optDouble("usage", Double.NaN))
        addMetricSample("ram", memory.optDouble("percent", Double.NaN))
        addMetricSample("network", data.optJSONObject("network")?.optDouble("down", Double.NaN) ?: Double.NaN)
        metricDetails["cpu"]?.text = listOf(cpuTemp, display(cpuData, "power", " W", ""), cpuVoltage).filter { it.isNotBlank() && !it.startsWith("Нет датчика") }.joinToString("  ·  ")
        metricDetails["gpu"]?.text = listOf(gpuTemp, display(gpuData, "power", " W", ""), gpuVoltage).filter { it.isNotBlank() && !it.startsWith("Нет датчика") }.joinToString("  ·  ")
        metricDetails["ram"]?.text = if (memory.has("used_gb")) display(memory, "used_gb", " GB", "") else ""
        metricDetails["network"]?.text = data.optJSONObject("network")?.let { display(it, "down", " MB/s", "") + " ↓" }.orEmpty()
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
        values.forEach { (key, value) ->
            metricTiles[key]?.text = value
            templateMetricViews[key]?.text = value
            screenTiles[key]?.text = value
            previewTiles[key]?.text = value
        }
        val ramValue = display(memory, "percent", "%")
        val networkValue = data.optJSONObject("network")?.let { display(it, "down", " MB/s") + " ↓" } ?: "Нет данных"
        val disksValue = if (diskList.length() > 0) diskList.length().toString() + " DRIVES" else "Нет данных"
        val pcValue = pc.optString("name", "Нет подключения")
        listOf("ram" to ramValue, "network" to networkValue, "disks" to disksValue, "pc" to pcValue).forEach { (key, value) ->
            screenTiles[key]?.text = value
            templateMetricViews[key]?.text = value
            previewTiles[key]?.text = value
        }
        val fans = sensors.optJSONArray("fans") ?: JSONArray()
        val validFans = (0 until fans.length()).mapNotNull { i -> fans.optJSONObject(i) }
            .filter { it.optDouble("rpm", 0.0) > 0.0 }
        val fanValue = if (validFans.isEmpty()) "Нет датчика RPM" else validFans.map { it.optDouble("rpm", 0.0) }.average().toInt().toString() + " RPM"
        screenTiles["fans"]?.text = fanValue
        previewTiles["fans"]?.text = fanValue
        fansView.text = if (validFans.isEmpty()) {
            if (sensors.optBoolean("available", false))
                "Нет датчика RPM: компьютер не передаёт обороты вентиляторов. Проверь настройки передачи датчиков в PULSE Desktop."
            else "Ошибка чтения: ${sensorNote ?: "служба датчиков недоступна"}"
        } else validFans.joinToString("\\n") { fan ->
            "${fan.optString("name", "Вентилятор")}: ${fan.opt("rpm")} RPM"
        }
        updateView.text = "PULSE Mobile 1.1.11 · Источник комплектующих: ${hw.optString("source", "Windows WMI")} · Обновление каждые 2,5 секунды"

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

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::templateHost.isInitialized && screenMode == "template") updateScreenModeVisibility()
        if (::ecoOverlay.isInitialized) updateEcoOverlay()
    }

    override fun onResume() { super.onResume(); updateDeviceStatus(); handler.removeCallbacks(pollTask); handler.post(pollTask); handler.removeCallbacks(clockTask); handler.post(clockTask); }
    override fun onPause() { handler.removeCallbacks(pollTask); handler.removeCallbacks(clockTask); super.onPause() }
    override fun onDestroy() { handler.removeCallbacks(pollTask); handler.removeCallbacks(clockTask); chargeSpeech?.stop(); chargeSpeech?.shutdown(); executor.shutdownNow(); super.onDestroy() }
}

class PulseCaptureActivity : CaptureActivity()



private class CosmicEyesView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val density = resources.displayMetrics.density
    private fun color(a: Int, r: Int, g: Int, b: Int) = Color.argb(a, r, g, b)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawColor(Color.rgb(2, 4, 8))
        val portraitT = android.os.SystemClock.uptimeMillis() / 1000f
        val hairShift = kotlin.math.sin(portraitT * .55f) * w * .004f
        val face = Path().apply {
            moveTo(w*.23f, h*.02f)
            cubicTo(w*.12f, h*.24f, w*.17f, h*.78f, w*.34f, h*1.08f)
            cubicTo(w*.43f, h*1.23f, w*.57f, h*1.23f, w*.66f, h*1.08f)
            cubicTo(w*.83f, h*.78f, w*.88f, h*.24f, w*.77f, h*.02f)
            close()
        }
        val hair = Path().apply {
            moveTo(-w*.08f, -h*.2f)
            cubicTo(w*.12f, -h*.42f, w*.38f, -h*.24f, w*.5f, -h*.18f)
            cubicTo(w*.72f, -h*.3f, w*.95f, -h*.18f, w*1.08f, h*.12f)
            lineTo(w*1.08f, h*1.3f); cubicTo(w*.9f, h*1.18f, w*.86f, h*.72f, w*.79f, h*.45f)
            lineTo(w*.76f, h*1.35f); lineTo(w*.24f, h*1.35f)
            lineTo(w*.21f, h*.45f); cubicTo(w*.14f, h*.8f, w*.1f, h*1.16f, -w*.08f, h*1.3f)
            close()
        }
        paint.shader = android.graphics.LinearGradient(0f, 0f, w, h,
            intArrayOf(Color.rgb(9,7,9), Color.rgb(57,35,30), Color.rgb(20,13,13), Color.rgb(6,5,7)),
            floatArrayOf(0f,.28f,.68f,1f), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawPath(hair, paint); paint.shader = null

        paint.shader = android.graphics.LinearGradient(w*.25f, 0f, w*.76f, h,
            intArrayOf(Color.rgb(75,53,51), Color.rgb(177,137,126), Color.rgb(105,72,69)),
            null, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawPath(face, paint); paint.shader = null
        paint.shader = android.graphics.RadialGradient(w*.5f, h*.42f, w*.34f,
            intArrayOf(Color.argb(55,255,219,202), Color.TRANSPARENT),
            null, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawPath(face, paint); paint.shader = null

        val fringeLeft = Path().apply {
            moveTo(w*.04f, -h*.1f)
            cubicTo(w*.23f, -h*.22f, w*.43f, -h*.12f, w*.49f, h*.02f)
            cubicTo(w*.4f, h*.16f, w*.36f, h*.34f, w*.31f, h*.43f)
            cubicTo(w*.29f, h*.29f, w*.24f, h*.18f, w*.04f, h*.16f)
            close()
        }
        val fringeRight = Path().apply {
            moveTo(w*.96f, -h*.1f)
            cubicTo(w*.77f, -h*.22f, w*.57f, -h*.12f, w*.51f, h*.02f)
            cubicTo(w*.6f, h*.16f, w*.64f, h*.34f, w*.69f, h*.43f)
            cubicTo(w*.71f, h*.29f, w*.76f, h*.18f, w*.96f, h*.16f)
            close()
        }
        paint.shader = android.graphics.LinearGradient(0f, 0f, w*.5f, h*.5f,
            intArrayOf(Color.rgb(8,7,9), Color.rgb(69,43,37), Color.rgb(17,12,12)),
            null, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawPath(fringeLeft, paint); canvas.drawPath(fringeRight, paint); paint.shader = null
        for (i in 0..18) {
            val u = i / 18f
            val side = if (i < 9) -1f else 1f
            val startX = if (side < 0f) w*(.08f + u*.39f) else w*(.92f - (u-.5f)*.78f)
            val endX = if (side < 0f) w*(.29f + u*.035f) else w*(.71f - (u-.5f)*.035f)
            val sway = hairShift * (if (side < 0f) 1f else -1f)
            val strand = Path().apply {
                moveTo(startX, -h*.08f)
                cubicTo(startX + sway, h*.12f, endX - sway, h*.19f, endX, h*(.32f + (i%4)*.025f))
            }
            stroke.color = Color.argb(105 + (i%3)*20, 173, 125, 103)
            stroke.strokeWidth = (0.65f + (i%3)*.22f) * density
            canvas.drawPath(strand, stroke)
        }
        stroke.color = Color.argb(48, 45, 26, 28); stroke.strokeWidth = 1.3f*density
        val nose = Path().apply { moveTo(w*.5f, h*.69f); cubicTo(w*.48f,h*.77f,w*.49f,h*.79f,w*.5f,h*.78f) }
        canvas.drawPath(nose, stroke)
        paint.color = Color.argb(85, 104, 49, 58)
        canvas.drawOval(w*.455f,h*.88f,w*.545f,h*.925f,paint)

        val now = android.os.SystemClock.uptimeMillis() / 1000f
        val gazeX = sin(now * .23f) * .19f + sin(now * .071f) * .055f
        val gazeY = sin(now * .17f + .8f) * .065f
        val blinkPhase = now % 6.7f
        val blink = if (blinkPhase > 6.34f) {
            val p = ((blinkPhase - 6.34f) / .36f).coerceIn(0f, 1f)
            if (p < .48f) 1f - (p / .48f) else .08f + ((p - .48f) / .52f) * .92f
        } else 1f
        val midX = w * .5f
        val midY = h * .53f
        val gap = w * .145f
        val eyeW = (w * .27f).coerceAtMost(h * .72f)
        val eyeH = h * .275f

        // Softly lit skin around the eyes, fading into the dark ECO screen.
        paint.shader = android.graphics.RadialGradient(midX, midY, maxOf(w, h) * .54f,
            intArrayOf(color(42, 48, 57, 72), color(20, 25, 32, 45), Color.TRANSPARENT),
            floatArrayOf(0f, .55f, 1f), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        for (side in -1..1 step 2) {
            val cx = midX + side * gap
            val cy = midY + sin(now * .19f + side) * h * .004f
            val left = cx - eyeW * .5f
            val right = cx + eyeW * .5f
            val top = cy - eyeH * .5f
            val bottom = cy + eyeH * .5f

            // Slightly lifted outer corner and tapered inner corner: natural almond eye shape.
            val eyeShape = Path().apply {
                moveTo(left, cy + eyeH * .015f)
                cubicTo(cx - eyeW*.30f, top - eyeH*.12f, cx + eyeW*.24f, top - eyeH*.12f, right, cy - eyeH*.015f)
                cubicTo(cx + eyeW*.27f, bottom + eyeH*.055f, cx - eyeW*.25f, bottom + eyeH*.04f, left, cy + eyeH*.015f)
                close()
            }
            val upperLid = Path().apply {
                moveTo(left, cy)
                cubicTo(cx-eyeW*.30f, top-eyeH*.13f, cx+eyeW*.24f, top-eyeH*.13f, right, cy-eyeH*.015f)
            }
            val lowerLid = Path().apply {
                moveTo(left, cy)
                cubicTo(cx-eyeW*.25f, bottom+eyeH*.05f, cx+eyeW*.25f, bottom+eyeH*.06f, right, cy-eyeH*.015f)
            }

            canvas.save()
            canvas.scale(1f, blink, cx, cy)

            // Eyelid and orbital shadows give the eye depth instead of a flat cartoon outline.
            paint.shader = android.graphics.RadialGradient(cx, cy-eyeH*.12f, eyeW*.72f,
                intArrayOf(color(95, 0, 0, 0), color(55, 22, 31, 44), Color.TRANSPARENT),
                floatArrayOf(.25f, .68f, 1f), android.graphics.Shader.TileMode.CLAMP)
            canvas.drawOval(cx-eyeW*.62f, cy-eyeH*.95f, cx+eyeW*.62f, cy+eyeH*.85f, paint)
            paint.shader = null

            paint.shader = android.graphics.LinearGradient(left, top, right, bottom,
                intArrayOf(Color.rgb(112,126,143), Color.rgb(225,229,234), Color.rgb(154,169,181)),
                null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawPath(eyeShape, paint)
            paint.shader = null
            canvas.save()
            canvas.clipPath(eyeShape)

            // Sclera tint, fine capillaries and soft moist reflections.
            paint.shader = android.graphics.RadialGradient(cx, cy, eyeW*.52f,
                intArrayOf(Color.rgb(242,244,246), Color.rgb(196,207,216), Color.rgb(100,119,139)),
                floatArrayOf(0f,.7f,1f), android.graphics.Shader.TileMode.CLAMP)
            canvas.drawPath(eyeShape, paint)
            paint.shader = null
            for (v in 0 until 16) {
                val edge = if (v % 2 == 0) -1f else 1f
                val q = v / 15f
                val sy = cy + (q-.5f)*eyeH*.58f
                val vein = Path().apply {
                    moveTo(cx+edge*eyeW*.28f, sy)
                    cubicTo(cx+edge*eyeW*.36f, sy-eyeH*.035f, cx+edge*eyeW*.42f, sy+eyeH*.025f, cx+edge*eyeW*.49f, sy+eyeH*.035f)
                }
                stroke.color = color(42, 112, 137, 161)
                stroke.strokeWidth = (.45f + (v%3)*.13f)*density
                canvas.drawPath(vein, stroke)
            }

            val irisX = cx + gazeX * eyeW * .34f
            val irisY = cy + gazeY * eyeH * .62f
            val irisR = eyeH * .405f
            paint.shader = android.graphics.RadialGradient(irisX, irisY, irisR*1.7f,
                intArrayOf(color(95, 28, 116, 190), Color.TRANSPARENT),
                null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(irisX, irisY, irisR*1.7f, paint)
            paint.shader = null

            // Layered blue iris: limbal ring, radial fibers, inner amber/ice ring.
            paint.shader = android.graphics.RadialGradient(irisX-irisR*.18f, irisY-irisR*.2f, irisR*1.45f,
                intArrayOf(Color.rgb(137,207,244), Color.rgb(50,130,194), Color.rgb(15,57,104), Color.rgb(3,14,29)),
                floatArrayOf(0f,.34f,.78f,1f), android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(irisX, irisY, irisR, paint)
            paint.shader = null
            stroke.color = color(220, 4, 17, 34)
            stroke.strokeWidth = 2.2f*density
            canvas.drawCircle(irisX, irisY, irisR*.98f, stroke)
            for (k in 0 until 112) {
                val angle = k * (2f * Math.PI.toFloat() / 112f)
                val inner = irisR * (.28f + (k%5)*.025f)
                val outer = irisR * (.76f + (k%7)*.027f)
                val alpha = 38 + (k%4)*15
                stroke.color = color(alpha, 100+(k%3)*12, 174+(k%4)*10, 224+(k%2)*18)
                stroke.strokeWidth = (if(k%9==0) 1.05f else .48f)*density
                canvas.drawLine(irisX+kotlin.math.cos(angle)*inner, irisY+sin(angle)*inner,
                    irisX+kotlin.math.cos(angle)*outer, irisY+sin(angle)*outer, stroke)
            }
            stroke.color = color(95, 177, 220, 246)
            stroke.strokeWidth = .7f*density
            canvas.drawCircle(irisX, irisY, irisR*.43f, stroke)

            // Realistic dark pupil with a soft edge and two catchlights.
            paint.shader = android.graphics.RadialGradient(irisX, irisY, irisR*.34f,
                intArrayOf(Color.BLACK, Color.rgb(0,4,12)), null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawOval(irisX-irisR*.18f, irisY-irisR*.39f, irisX+irisR*.18f, irisY+irisR*.39f, paint)
            paint.shader = null
            paint.color = Color.argb(235, 248, 252, 255)
            canvas.drawCircle(irisX-irisR*.30f, irisY-irisR*.31f, irisR*.075f, paint)
            paint.color = Color.argb(155, 210, 235, 255)
            canvas.drawCircle(irisX+irisR*.25f, irisY+irisR*.23f, irisR*.035f, paint)
            paint.color = Color.argb(42, 255, 255, 255)
            canvas.drawOval(irisX-irisR*.78f, irisY-irisR*.76f, irisX+irisR*.7f, irisY-irisR*.49f, paint)
            canvas.restore()

            // Upper crease and subtle lower waterline.
            stroke.color = color(125, 12, 19, 30)
            stroke.strokeWidth = 3.8f*density
            canvas.drawPath(upperLid, stroke)
            stroke.color = color(210, 30, 43, 58)
            stroke.strokeWidth = 1.55f*density
            canvas.drawPath(upperLid, stroke)
            stroke.color = color(150, 195, 207, 220)
            stroke.strokeWidth = 1.05f*density
            canvas.drawPath(lowerLid, stroke)

            val crease = Path().apply {
                moveTo(left+eyeW*.08f, cy-eyeH*.20f)
                cubicTo(cx-eyeW*.22f, top-eyeH*.40f, cx+eyeW*.22f, top-eyeH*.34f, right-eyeW*.06f, cy-eyeH*.20f)
            }
            stroke.color = color(70, 112, 133, 153)
            stroke.strokeWidth = 1.25f*density
            canvas.drawPath(crease, stroke)

            // Individual tapered lashes, longer toward the outer corners.
            for (lash in 0..22) {
                val u = lash/22f
                val x = left + eyeW*u
                val arch = 1f-kotlin.math.abs(2f*u-1f)
                val y = cy-eyeH*(.07f + .15f*arch)
                val outer = if (u > .5f) 1f else -1f
                val len = (5f + 13f*arch + if(u>.72f) 4f else 0f)*density
                val path = Path().apply {
                    moveTo(x, y)
                    cubicTo(x+outer*len*.12f, y-len*.42f, x+outer*len*.62f, y-len*.78f, x+outer*len*.88f, y-len)
                }
                stroke.color = color(235, 5, 9, 17)
                stroke.strokeWidth = (1.0f + arch*.55f)*density
                canvas.drawPath(path, stroke)
            }
            canvas.restore()
        }
        postInvalidateDelayed(40)
    }
}

private class BatteryIconView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = 0
    private var charging = false

    fun update(value: Int, isCharging: Boolean) {
        level = value.coerceIn(0, 100)
        charging = isCharging
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val stroke = 1.6f * density
        val terminalW = w * .12f
        val body = android.graphics.RectF(stroke, h * .18f, w - terminalW - stroke, h * .82f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = Color.rgb(135, 165, 190)
        canvas.drawRoundRect(body, 2f * density, 2f * density, paint)
        paint.style = Paint.Style.FILL
        paint.color = if (charging) Color.rgb(70, 220, 170) else Color.rgb(72, 190, 255)
        val inner = android.graphics.RectF(body.left + stroke * 1.5f, body.top + stroke * 1.5f,
            body.left + stroke * 1.5f + (body.width() - stroke * 3f) * level / 100f,
            body.bottom - stroke * 1.5f)
        if (inner.width() > 0f) canvas.drawRoundRect(inner, density, density, paint)
        canvas.drawRoundRect(w - terminalW, h * .36f, w - stroke * .35f, h * .64f, density, density, paint)
        if (charging) {
            paint.color = Color.WHITE
            val bolt = Path().apply {
                moveTo(w * .48f, h * .25f); lineTo(w * .36f, h * .55f)
                lineTo(w * .49f, h * .55f); lineTo(w * .43f, h * .76f)
                lineTo(w * .66f, h * .43f); lineTo(w * .53f, h * .43f); close()
            }
            canvas.drawPath(bolt, paint)
        }
    }
}

private class WifiSignalView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(72, 190, 255)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.STROKE
        fun arc(left: Float, startY: Float, controlY: Float, right: Float, endY: Float) {
            val path = Path().apply {
                moveTo(left, startY)
                quadTo(w / 2f, controlY, right, endY)
            }
            canvas.drawPath(path, paint)
        }
        val cx = w / 2f
        val cy = h * .78f
        fun wifiArc(radius: Float) {
            val bounds = android.graphics.RectF(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawArc(bounds, 225f, 90f, false, paint)
        }
        wifiArc(h * .66f)
        wifiArc(h * .43f)
        wifiArc(h * .20f)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, h * .88f, w * .075f, paint)
    }
}
