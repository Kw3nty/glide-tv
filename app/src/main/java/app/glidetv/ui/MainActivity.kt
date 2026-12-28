package app.glidetv.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.glidetv.AppGraph
import app.glidetv.GlideApp
import app.glidetv.R
import app.glidetv.engine.EngineKind
import app.glidetv.ui.home.ThemesActivity
import app.glidetv.ui.widgets.MATCH
import app.glidetv.ui.widgets.Palette
import app.glidetv.ui.widgets.TvScrollView
import app.glidetv.ui.widgets.Type
import app.glidetv.ui.widgets.WRAP
import app.glidetv.ui.widgets.chip
import app.glidetv.ui.widgets.dp
import app.glidetv.ui.widgets.focusBackground
import app.glidetv.ui.widgets.horizontal
import app.glidetv.ui.widgets.icon
import app.glidetv.ui.widgets.lp
import app.glidetv.ui.widgets.onFocusColors
import app.glidetv.ui.widgets.setChipColor
import app.glidetv.ui.widgets.text
import app.glidetv.ui.widgets.vertical
import app.glidetv.util.Locales
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Слева — навигация, справа — текущий экран.
 * Back с любого экрана возвращает на «Главную», с «Главной» — выход на home screen ТВ (TV-DB).
 */
class MainActivity : Activity() {
    lateinit var graph: AppGraph
        private set
    val scope = MainScope()

    private lateinit var content: FrameLayout
    private lateinit var turboBadge: TextView
    private val navItems = mutableListOf<Pair<TextView, () -> Screen>>()
    private var current: Screen? = null
    private val screens = HashMap<String, Screen>()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Locales.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        graph = GlideApp.graph(this)
        setContentView(buildLayout())
        show("dashboard")
        scope.launch {
            graph.engines.state.collectLatest { st ->
                val on = st.kind != EngineKind.NONE
                turboBadge.text = when {
                    st.connecting -> getString(R.string.turbo_connecting)
                    st.kind == EngineKind.ADB -> getString(R.string.turbo_on_adb)
                    st.kind == EngineKind.ROOT -> getString(R.string.turbo_on_root)
                    else -> getString(R.string.turbo_off)
                }
                val color = if (on) Palette.OK else Palette.TEXT_DIM
                turboBadge.setChipColor(color)
                turboBadge.setCompoundDrawables(
                    icon(R.drawable.ic_bolt, ColorStateList.valueOf(color)).apply { setBounds(0, 0, dp(18), dp(18)) },
                    null, null, null,
                )
            }
        }
        scope.launch { graph.engines.restore() }
    }

    /**
     * Колонка, из которой фокус не уходит кнопками вверх/вниз. Без этого «вниз» с последней кнопки экрана
     * перепрыгивает на пункт меню слева, который случайно оказался ниже (и наоборот).
     * Между меню и экраном фокус переходит только влево/вправо.
     */
    private class Column(context: Context, private val menu: (() -> View?)? = null) : FrameLayout(context) {
        override fun focusSearch(focused: View?, direction: Int): View? {
            val next = super.focusSearch(focused, direction)
            if (focused == null || next === focused) return next
            if (direction == View.FOCUS_LEFT && menu != null && (next == null || !contains(next) || !sameRow(focused, next))) {
                return menu() ?: next
            }
            if (next == null) return null
            return when (direction) {
                View.FOCUS_UP, View.FOCUS_DOWN -> if (contains(next)) next else focused
                // «Вправо» с последней кнопки ряда не перескакивает на кнопку из другого ряда
                // (экран при этом ещё и прокручивался бы к ней)
                View.FOCUS_RIGHT -> if (contains(next) && !sameRow(focused, next)) focused else next
                else -> next
            }
        }

        private fun contains(view: View): Boolean {
            var v: View? = view
            while (v != null && v !== this) v = v.parent as? View
            return v === this
        }

        private fun sameRow(a: View, b: View): Boolean {
            val pa = IntArray(2).also { a.getLocationOnScreen(it) }
            val pb = IntArray(2).also { b.getLocationOnScreen(it) }
            return pa[1] < pb[1] + b.height && pb[1] < pa[1] + a.height
        }
    }

    private fun buildLayout(): View {
        content = Column(this) { navItems.firstOrNull { it.first.isSelected }?.first }
        val nav = vertical {
            setPadding(0, dp(6), dp(14), dp(6))
            addView(horizontal {
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_glide) }, lp(dp(40), dp(40)))
                addView(text(getString(R.string.app_name), 24f, bold = true), lp(WRAP).apply { leftMargin = dp(9) })
            }, lp().apply { leftMargin = dp(9); bottomMargin = dp(23) })
            addNav(this, R.string.nav_dashboard, R.drawable.ic_home, "dashboard") { DashboardScreen(this@MainActivity) }
            addNav(this, R.string.nav_clean, R.drawable.ic_clean, "clean") { CleanScreen(this@MainActivity) }
            addNav(this, R.string.nav_apps, R.drawable.ic_apps, "apps") { DebloatScreen(this@MainActivity) }
            addNav(this, R.string.nav_home, R.drawable.ic_tv, "home") { HomeScreen(this@MainActivity) }
            val themes = navButton(R.string.nav_themes, R.drawable.ic_scene) { ThemesActivity.open(this@MainActivity) }
            addView(themes, lp().apply { bottomMargin = dp(4) })
            addNav(this, R.string.nav_turbo, R.drawable.ic_bolt, "turbo") { TurboScreen(this@MainActivity) }
            addNav(this, R.string.nav_settings, R.drawable.ic_settings, "settings") { SettingsScreen(this@MainActivity) }
            addView(View(context), lp(MATCH, 0, 1f))
            turboBadge = chip().apply { compoundDrawablePadding = dp(5) }.also {
                addView(it, lp(WRAP).apply { leftMargin = dp(6); topMargin = dp(12) })
            }
        }
        // Меню в ScrollView: на ТВ с крупным масштабом интерфейса нижние пункты не обрезаются, а прокручиваются
        val navScroll = TvScrollView(this).apply {
            isFillViewport = true
            addView(nav)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TR_BL,
                intArrayOf(0xff173743.toInt(), Palette.BG, Palette.BG_DEEP))
            // Безопасная зона overscan ~5 % (TV-OV)
            setPadding(dp(48), dp(27), dp(48), dp(27))
            addView(Column(context).apply { addView(navScroll, FrameLayout.LayoutParams(MATCH, MATCH)) },
                LinearLayout.LayoutParams(dp(200), MATCH))
            addView(content, LinearLayout.LayoutParams(0, MATCH, 1f))
        }
    }

    /** Пункт меню: иконка + подпись. Выбранный — подложка и циан, в фокусе — белая заливка. */
    private fun addNav(parent: LinearLayout, label: Int, iconRes: Int, key: String, factory: () -> Screen) {
        val item = navButton(label, iconRes) { show(key) }.apply { tag = key }
        parent.addView(item, lp().apply { bottomMargin = dp(4) })
        navItems += item to factory
    }

    private fun navButton(label: Int, iconRes: Int, action: () -> Unit): TextView {
        val colors = onFocusColors(Palette.TEXT_DIM, selected = Palette.ACCENT)
        return text(getString(label), 17f, bold = true).apply {
            isFocusable = true
            isClickable = true
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(46)
            setPadding(dp(15), dp(7), dp(8), dp(7))
            setTextColor(colors)
            background = focusBackground(context, Color.TRANSPARENT, radiusDp = 16, selected = 0x2072ead2)
            setCompoundDrawables(icon(iconRes, colors).apply { setBounds(0, 0, dp(22), dp(22)) }, null, null, null)
            compoundDrawablePadding = dp(12)
            setOnClickListener { action() }
        }
    }

    fun show(key: String) {
        val screen = screens.getOrPut(key) {
            navItems.first { it.first.tag == key }.second()
        }
        if (screen === current) {
            screen.defaultFocus()?.requestFocus()
            return
        }
        current?.onHide()
        current = screen
        navItems.forEach { (v, _) -> v.isSelected = v.tag == key }
        content.removeAllViews()
        (screen.view.parent as? FrameLayout)?.removeView(screen.view)
        // Поле 12dp вокруг экрана: увеличенная в фокусе кнопка или карточка не обрезается краем
        val view = screen.view
        if (view is TvScrollView) {
            view.setContentPadding(dp(12), dp(8), dp(12), dp(8))
            // Экраны кешируются: без сброса экран открылся бы прокрученным там, где его оставили, без заголовка
            view.scrollTo(0, 0)
        } else {
            view.setPadding(dp(12), dp(8), dp(12), dp(8))
            (view as? ViewGroup)?.clipToPadding = false
        }
        content.addView(screen.view, FrameLayout.LayoutParams(MATCH, MATCH))
        screen.onShow()
        screen.view.post { screen.defaultFocus()?.requestFocus() }
    }

    fun recreateScreens() {
        current?.onHide()
        current = null
        screens.clear()
        recreate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && current !is DashboardScreen) {
            show("dashboard")
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private var paused = false

    override fun onPause() {
        super.onPause()
        paused = true
        current?.onPause()
    }

    override fun onResume() {
        super.onResume()
        graph.debloatUpdates.check()
        // Вернулись из системных настроек (например, после включения отладки) — обновляем экран
        if (paused) {
            paused = false
            current?.onResume()
        }
    }

    override fun onDestroy() {
        current?.onHide()
        scope.cancel()
        super.onDestroy()
    }
}
