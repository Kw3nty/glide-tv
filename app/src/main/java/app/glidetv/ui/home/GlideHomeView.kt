package app.glidetv.ui.home

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.ConnectivityManager
import android.provider.Settings
import android.text.TextUtils
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.glidetv.GlideApp
import app.glidetv.R
import app.glidetv.home.Weather
import app.glidetv.home.WatchItem
import app.glidetv.ui.widgets.MATCH
import app.glidetv.ui.widgets.WRAP
import app.glidetv.ui.widgets.dp
import app.glidetv.ui.widgets.horizontal
import app.glidetv.ui.widgets.icon
import app.glidetv.ui.widgets.onFocusColors
import app.glidetv.ui.widgets.rounded
import app.glidetv.ui.widgets.scaleOnFocus
import app.glidetv.ui.widgets.text
import app.glidetv.ui.widgets.vertical
import app.glidetv.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/** Матовая подложка: маленькая копия фото и градиент блика. Нет захвата экрана или размытия каждого кадра. */
private class Frost(context: Context) : View(context) {
    private var sample: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val position = IntArray(2)
    private val src = Rect()
    private val dest = RectF()
    fun update(photo: Bitmap) {
        val thumb = Bitmap.createScaledBitmap(photo, 144, 81, true)
        sample = Bitmap.createScaledBitmap(thumb, 32, 18, true)
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val image = sample ?: return
        getLocationInWindow(position)
        val size = resources.displayMetrics
        val x = position[0] * image.width / size.widthPixels
        val y = position[1] * image.height / size.heightPixels
        src.set(x, y, x + maxOf(1, width * image.width / size.widthPixels), y + maxOf(1, height * image.height / size.heightPixels))
        dest.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(image, src, dest, paint)
    }
}

internal class GlideHomeView(
    private val host: HomeActivity,
    private val dock: List<HomeApp>,
    private val all: List<HomeApp>,
    private val preview: Boolean,
    watch: List<WatchItem>,
) : FrameLayout(host) {
    private val graph = GlideApp.graph(host)
    private val config = graph.homeConfig
    private val wall = PhotoWall(context, config)
    private val accent = config.focusColor
    private val cards = if (config.recent) GlideCards(host, config, all, watch) else null
    private val clock = label("", config.clockSize * .74f).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        letterSpacing = -.055f
    }
    private val date = label("", 17f, true)
    private val greeting = label("", 14f, true).apply { alpha = .82f }
    private val weather = label("", 15f, true)
    private val caption = label("", 14f, true).apply { gravity = Gravity.CENTER; maxWidth = dp(420) }
    private val tip = label("", 14f, true).apply { gravity = Gravity.END; alpha = .9f }
    private val frost = Frost(context)
    private val network = tool(R.drawable.ic_wifi, R.string.home_wifi, true) { host.openWifi() }
    private val memory = tool(R.drawable.ic_memory, R.string.gh_ram, config.ram) { host.cleanRam() }
    private val storage = tool(R.drawable.ic_storage, R.string.gh_storage, true) {
        host.open(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), resources.getString(R.string.gh_storage))
    }
    private var active: kotlinx.coroutines.CoroutineScope? = null
    private var liveVideo: GlideSaver? = null
    private val controls = FrameLayout(context).apply { clipChildren = false }

    init {
        clipChildren = false
        clipToPadding = false
        addView(wall, LayoutParams(MATCH, MATCH))
        wall.onPhoto = frost::update
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
                0x60142339, 0x180c1830, 0x08051526, 0x37081526, 0x91071120.toInt(),
            ))
        }, LayoutParams(MATCH, MATCH))
        addView(View(context).apply { setBackgroundColor(Color.argb(config.dim * 255 / 100, 3, 9, 21)) }, LayoutParams(MATCH, MATCH))
        addView(controls, LayoutParams(MATCH, MATCH))
        controls.addView(toolbar(), LayoutParams(MATCH, dp(102), Gravity.TOP).apply { setMargins(dp(36), dp(10), dp(36), 0) })
        controls.addView(tip, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { topMargin = dp(91); rightMargin = dp(44) })
        controls.addView(context.vertical {
            gravity = Gravity.CENTER_HORIZONTAL
            cards?.let {
                val width = minOf(dp(720), resources.displayMetrics.widthPixels - dp(96))
                addView(it, line(width, WRAP).apply { bottomMargin = dp(23) })
            }
            addView(dockBar(), line(WRAP, WRAP))
            if (!config.labels) addView(caption, line(WRAP, dp(22)).apply { topMargin = dp(3) })
        }, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(when { !config.labels -> 12; preview -> 37; else -> 26 })
        })
        if (preview) controls.addView(label(resources.getString(R.string.gh_preview), 11f).apply { alpha = .76f },
            LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(16); leftMargin = dp(33) })
        tick()
    }

    fun showLibrary(open: Boolean) { controls.alpha = if (open) 0f else 1f }

    private fun line(width: Int, height: Int) = LinearLayout.LayoutParams(width, height)

    private fun label(value: String, size: Float, medium: Boolean = false) = context.text(value, size, Color.WHITE, medium).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setShadowLayer(dp(8).toFloat(), 0f, dp(1).toFloat(), 0x90111b30.toInt())
    }

    private fun glass(radius: Int, strong: Boolean = false) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (strong) intArrayOf(0x4dffffff, 0x25d3edff, 0x3be4f2ff) else intArrayOf(0x38ffffff, 0x15ecf6ff),
    ).apply {
        cornerRadius = dp(radius).toFloat()
        setStroke(maxOf(1, dp(1) / 2), 0x80ffffff.toInt())
    }

    private fun tool(icon: Int, title: Int, wide: Boolean = false, action: () -> Unit) = context.text("", 14f, bold = true).apply {
        contentDescription = resources.getString(title)
        isFocusable = true
        gravity = Gravity.CENTER
        val colors = onFocusColors(Color.WHITE)
        setTextColor(colors)
        val glyph = context.icon(icon, colors).apply { setBounds(0, 0, dp(22), dp(22)) }
        setCompoundDrawables(glyph, null, null, null)
        val padding = dp(if (wide) 14 else 10)
        setPadding(padding, 0, padding, 0)
        if (wide) compoundDrawablePadding = dp(7)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(accent, dp(22).toFloat()))
            addState(intArrayOf(), glass(22))
        }
        layoutParams = line(WRAP, dp(42)).apply { leftMargin = dp(10) }
        setOnClickListener { action() }
        setOnFocusChangeListener { _, has -> if (has) tip.text = contentDescription else tip.text = "" }
        scaleOnFocus(1.08f)
    }

    private fun toolbar() = context.horizontal {
        // Отступы внутри панели оставляют место для всех четырёх краёв увеличенной кнопки.
        setPadding(dp(8), dp(6), dp(8), dp(6))
        if (config.clock && config.leftClock) addView(clock, line(WRAP, WRAP).apply { rightMargin = dp(18) })
        addView(context.vertical {
            if (config.greeting) addView(greeting, line(WRAP, WRAP).apply { bottomMargin = dp(3) })
            if (config.clock) addView(date, line(WRAP, WRAP))
            if (config.weather) addView(weather.apply {
                isFocusable = true
                setPadding(dp(6), dp(3), dp(6), dp(3))
                setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_weather, 0, 0, 0)
                compoundDrawablePadding = dp(6)
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), rounded(0x6617283e, dp(10).toFloat(), accent, dp(2)))
                }
                setOnClickListener { host.panels.city() }
            }, line(WRAP, WRAP).apply { leftMargin = -dp(6) })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(10) })
        if (config.clock && !config.leftClock) addView(clock, line(WRAP, WRAP).apply { rightMargin = dp(24) })
        addView(network)
        if (config.storage) addView(storage)
        addView(memory)
        addView(tool(R.drawable.ic_scene, R.string.gh_saver_now) { host.startSaver() })
        addView(tool(R.drawable.ic_settings, R.string.gh_customize) { host.panels.main() })
    }

    private fun dockBar(): View {
        val count = dock.size + 1
        val gaps = (dock.size - 1).coerceAtLeast(0) * dp(if (config.labels) 6 else 15)
        val available = resources.displayMetrics.widthPixels - dp(80 + 36 + 29) - gaps
        val size = minOf(dp(config.iconSize), available / count - if (config.labels) dp(10) else 0)
        val shape = dp(30).toFloat()
        val row = context.horizontal {
            setPadding(dp(18), dp(11), dp(18), dp(11))
            gravity = Gravity.TOP
            fun item(view: View, text: String, gap: Int) {
                addView(context.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(view, line(size, size))
                    if (config.labels) addView(label(text, 12f, true).apply { gravity = Gravity.CENTER },
                        line(size + dp(10), WRAP).apply { topMargin = dp(8) })
                }, line(WRAP, WRAP).apply { leftMargin = dp(gap) })
            }
            item(dockIcon(null, size), resources.getString(R.string.gh_apps), 0)
            if (dock.isNotEmpty()) addView(View(context).apply { setBackgroundColor(0x55ffffff) }, line(dp(1), size * 2 / 3).apply {
                setMargins(dp(14), size / 6, dp(14), 0)
            })
            dock.forEachIndexed { i, app -> item(dockIcon(app, size), app.label, if (i == 0) 0 else if (config.labels) 6 else 15) }
        }
        return object : FrameLayout(context) {
            // Размер задают значки. Полноразмерные слои стекла в wrap_content иначе растянут док на весь ТВ.
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                measureChild(row, widthMeasureSpec, heightMeasureSpec)
                super.onMeasure(MeasureSpec.makeMeasureSpec(row.measuredWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(row.measuredHeight, MeasureSpec.EXACTLY))
            }
        }.apply {
            background = rounded(0x333d5169, shape)
            clipToOutline = true
            addView(frost.apply { alpha = config.glass / 100f }, LayoutParams(MATCH, MATCH))
            addView(View(context).apply { setBackgroundColor(Color.argb(config.glass * 2, 15, 29, 51)) }, LayoutParams(MATCH, MATCH))
            addView(View(context).apply { background = glass(30, true) }, LayoutParams(MATCH, MATCH))
            addView(row, LayoutParams(WRAP, WRAP))
        }
    }

    private fun dockIcon(app: HomeApp?, size: Int) = context.appIcon(app, size, accent).apply {
        isFocusable = true
        contentDescription = app?.label ?: resources.getString(R.string.gh_all_apps)
        tag = app?.pkg ?: "@library"
        setOnFocusChangeListener { v, has ->
            if (has) {
                host.remember(tag.toString())
                caption.text = contentDescription
            } else caption.text = ""
            v.glideFocus(has)
        }
        if (app == null) setOnClickListener { host.panels.apps(all) } else {
            setOnClickListener { host.open(app.launch, app.label) }
            setOnLongClickListener { host.showMenu(app); true }
        }
    }

    fun tick() {
        val now = Date()
        val time = android.text.format.DateFormat.getTimeFormat(context).format(now)
        clock.text = SpannableString(time).apply {
            val suffix = time.indexOfFirst { it.isLetter() }
            if (suffix > 0) setSpan(RelativeSizeSpan(.45f), suffix, time.length, 0)
        }
        @Suppress("DEPRECATION") val locale = resources.configuration.locale
        date.text = SimpleDateFormat("EEEE, d MMMM", locale).format(now).replaceFirstChar { it.titlecase(locale) }
        greeting.setText(when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> R.string.gh_morning
            in 12..17 -> R.string.gh_day
            in 18..22 -> R.string.gh_evening
            else -> R.string.gh_night
        })
    }

    @Suppress("DEPRECATION")
    private fun connection(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return when (runCatching { cm.activeNetworkInfo?.type }.getOrNull()) {
            null -> resources.getString(R.string.gh_offline)
            ConnectivityManager.TYPE_WIFI -> "Wi-Fi"
            ConnectivityManager.TYPE_ETHERNET -> "LAN"
            else -> resources.getString(R.string.gh_online)
        }
    }

    fun refreshStats() {
        active?.launch {
            network.text = connection()
            if (config.ram) {
                val info = withContext(Dispatchers.IO) { graph.memory.snapshot() }
                memory.text = "RAM  ${Format.percent(info.usedBytes, info.totalBytes)}%"
            }
            if (config.storage) {
                val info = withContext(Dispatchers.IO) { graph.storage.internal() }
                storage.text = Format.bytes(context, info.freeBytes)
            }
        }
    }

    fun start() {
        if (active != null) return
        val jobs = MainScope().also { active = it }
        cards?.loadCovers(jobs)
        if (config.videoWallpaper) {
            liveVideo = GlideSaver(context, wallpaper = true).also { addView(it, 1, LayoutParams(MATCH, MATCH)) }
        } else wall.start(jobs)
        jobs.launch {
            while (isActive) { refreshStats(); delay(30_000L) }
        }
        if (config.weather) jobs.launch {
            val city = config.city
            weather.text = city?.name ?: resources.getString(R.string.gh_choose_city)
            if (city == null) return@launch
            while (isActive) {
                val value = withContext(Dispatchers.IO) { Weather.current(context, city) }
                weather.text = if (value == null) "${city.name}   —" else {
                    val condition = when (value.code) {
                        0 -> R.string.gh_clear
                        in 1..3 -> R.string.gh_clouds
                        45, 48 -> R.string.gh_fog
                        in 71..77, 85, 86 -> R.string.gh_snow
                        in 95..99 -> R.string.gh_storm
                        else -> R.string.gh_rain
                    }
                    weather.setCompoundDrawablesWithIntrinsicBounds(when (condition) {
                        R.string.gh_snow -> R.drawable.ic_snow
                        R.string.gh_rain, R.string.gh_storm -> R.drawable.ic_rain
                        R.string.gh_clear -> R.drawable.ic_sun
                        else -> R.drawable.ic_weather
                    }, 0, 0, 0)
                    val description = resources.getString(condition)
                    "${city.name}   ${if (value.stale) "≈" else ""}${value.temperature}°  $description"
                }
                delay(if (value == null || value.stale) 5 * 60_000L else 30 * 60_000L)
            }
        }
    }

    fun nextPhoto() { active?.let { wall.start(it, advance = true) } }

    fun stop() {
        active?.cancel()
        active = null
        liveVideo?.let(::removeView)
        liveVideo = null
        wall.stop()
    }
}
