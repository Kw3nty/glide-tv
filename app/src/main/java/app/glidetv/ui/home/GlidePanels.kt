package app.glidetv.ui.home

import android.Manifest
import android.app.AlertDialog
import android.app.Dialog
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.text.InputFilter
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import app.glidetv.R
import app.glidetv.home.HomeBackground
import app.glidetv.home.HomeConfig
import app.glidetv.home.Place
import app.glidetv.home.RecentSlot
import app.glidetv.home.WatchNext
import app.glidetv.home.Weather
import app.glidetv.ui.MainActivity
import app.glidetv.ui.widgets.MATCH
import app.glidetv.ui.widgets.Palette
import app.glidetv.ui.widgets.WRAP
import app.glidetv.ui.widgets.addSpaced
import app.glidetv.ui.widgets.dp
import app.glidetv.ui.widgets.focusBackground
import app.glidetv.ui.widgets.horizontal
import app.glidetv.ui.widgets.icon
import app.glidetv.ui.widgets.lp
import app.glidetv.ui.widgets.onFocusColors
import app.glidetv.ui.widgets.rounded
import app.glidetv.ui.widgets.text
import app.glidetv.ui.widgets.vertical
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.reflect.KMutableProperty0

/** Панели пульта. OK меняет значение на месте; «Назад» возвращает на предыдущий уровень. */
internal class GlidePanels(
    private val host: HomeActivity,
    private val config: HomeConfig,
    private val scope: CoroutineScope,
) {
    private var dialog: Dialog? = null
    var libraryOpen = false
        private set
    private fun s(id: Int) = host.getString(id)
    private fun dp(v: Int) = host.dp(v)
    private fun toast(id: Int) = Toast.makeText(host, id, Toast.LENGTH_LONG).show()

    fun close() {
        dialog?.dismiss()
        dialog = null
    }

    private fun panel(title: String, note: String = "", wide: Boolean = false, back: (() -> Unit)? = null,
                      body: LinearLayout.() -> Unit) {
        close()
        val popup = Dialog(host, android.R.style.Theme_Material_Dialog_NoActionBar).also { dialog = it }
        popup.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val items = host.vertical { body() }
        val frame = host.vertical(20) {
            // vertical() разрешает рисование за границами для анимации фокуса. У ScrollView
            // границы обязательны: прокрученные ряды иначе рисуются поверх заголовка.
            clipChildren = true
            background = if (!wide) rounded(0xf019293e.toInt(), dp(25).toFloat(), 0x55ffffff, 1) else
                GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xc1324b69.toInt(), 0xbf0d1b2b.toInt())).apply {
                    cornerRadius = dp(28).toFloat()
                    setStroke(1, 0x66ffffff)
                }
            addSpaced(host.text(title, 23f, Color.WHITE, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, if (note.isEmpty()) 14 else 6)
            if (note.isNotEmpty()) addSpaced(host.text(note, 14f, 0xffc5d6ed.toInt()), 14)
            val scroll = if (wide) object : ScrollView(host) {
                // В окне всегда целое число рядов. При перелистывании не остаётся подписи от предыдущего ряда.
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val height = MeasureSpec.getSize(heightMeasureSpec)
                    if (height > 0) {
                        val rows = (height / dp(110)).coerceAtLeast(1)
                        for (i in 0 until items.childCount) items.getChildAt(i).layoutParams.height = height / rows
                    }
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                }
            } else ScrollView(host)
            addView(scroll.apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(items)
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        popup.setContentView(frame)
        if (wide) {
            libraryOpen = true
            host.showLibrary(true)
            popup.setOnDismissListener {
                libraryOpen = false
                host.showLibrary(false)
            }
        }
        popup.setOnCancelListener { back?.invoke() }
        popup.show()
        popup.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(if (wide) .46f else .24f)
            setGravity(Gravity.CENTER_VERTICAL or if (wide) Gravity.CENTER_HORIZONTAL else Gravity.END)
            val metrics = host.resources.displayMetrics
            attributes = attributes.apply {
                x = if (wide) 0 else dp(30)
                width = if (wide) metrics.widthPixels - dp(124) else minOf(dp(382), metrics.widthPixels - dp(60))
                height = metrics.heightPixels - dp(62)
            }
        }
        items.post { items.requestFocus(View.FOCUS_DOWN) }
    }

    private fun LinearLayout.item(title: String, glyph: Int = 0, value: (() -> String)? = null,
                                  action: () -> Unit) {
        val colors = onFocusColors(Color.WHITE)
        val row = host.horizontal {
            background = focusBackground(context, 0x18ffffff, radiusDp = 13)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            minimumHeight = dp(46)
            isFocusable = true
            if (glyph != 0) addView(ImageView(context).apply {
                isDuplicateParentStateEnabled = true
                setImageDrawable(context.icon(glyph, colors))
            }, LinearLayout.LayoutParams(dp(21), dp(21)).apply { rightMargin = dp(11) })
            addView(context.text(title, 16f, bold = true).apply {
                isDuplicateParentStateEnabled = true
                setTextColor(colors)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            val detail = context.text(value?.invoke() ?: "", 15f).apply {
                isDuplicateParentStateEnabled = true
                maxWidth = dp(145)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(onFocusColors(Palette.ACCENT))
                if (value == null) setCompoundDrawablesWithIntrinsicBounds(null, null, context.icon(R.drawable.ic_chevron, colors), null)
            }
            addView(detail, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
            setOnClickListener {
                val stamp = config.stamp
                action()
                if (config.stamp != stamp) host.render()
                if (value != null) detail.text = value()
            }
        }
        addSpaced(row, 6)
    }

    private fun LinearLayout.toggle(title: Int, property: KMutableProperty0<Boolean>) =
        item(s(title), value = { s(if (property.get()) R.string.gh_on else R.string.gh_off) }) {
            property.set(!property.get())
        }

    private fun LinearLayout.cycle(title: Int, property: KMutableProperty0<Int>, values: List<Int>,
                                   format: (Int) -> String = Int::toString) =
        item(s(title), value = { format(property.get()) }) {
            property.set(values[(values.indexOf(property.get()) + 1) % values.size])
        }

    private fun minutes(n: Int) = if (n == 0) s(R.string.gh_off) else host.getString(R.string.gh_minutes, n)

    fun main(): Unit = panel(s(R.string.gh_customize)) {
        item(s(R.string.gh_wallpaper), R.drawable.ic_scene) { backgrounds() }
        item(s(R.string.gh_widgets), R.drawable.ic_gauge) { widgets() }
        item(s(R.string.gh_dock), R.drawable.ic_apps) { dock() }
        item(s(R.string.gh_saver), R.drawable.ic_tv) { saver() }
        item(s(R.string.gh_look), R.drawable.ic_settings) { appearance() }
        item(s(R.string.home_tv_settings), R.drawable.ic_terminal) {
            close(); host.open(Intent(Settings.ACTION_SETTINGS), s(R.string.home_tv_settings))
        }
        item(s(R.string.app_name), R.drawable.ic_bolt) { close(); host.open(Intent(host, MainActivity::class.java)) }
    }

    private fun widgets(): Unit = panel(s(R.string.gh_widgets), back = ::main) {
        item(s(R.string.gh_recent), R.drawable.ic_restore) { recent() }
        toggle(R.string.gh_clock, config::clock)
        toggle(R.string.gh_greeting, config::greeting)
        toggle(R.string.gh_weather, config::weather)
        item(s(R.string.gh_city), value = { config.city?.name ?: s(R.string.gh_choose_city) }) { city() }
        toggle(R.string.gh_ram_widget, config::ram)
        toggle(R.string.gh_storage, config::storage)
    }

    private fun LinearLayout.accessButton() = item(s(R.string.gh_access), R.drawable.ic_tv) {
        close()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            host.requestPermissions(arrayOf(WatchNext.PERMISSION), READ_LISTINGS)
        }
    }

    fun recentAccess(app: HomeApp) = panel(app.label, s(R.string.gh_access_note)) {
        accessButton()
        item(s(R.string.gh_open), R.drawable.ic_apps) { close(); host.openRecent(app, null) }
    }

    fun recent(): Unit = panel(s(R.string.gh_recent), s(R.string.gh_recent_note), back = ::widgets) {
        if (WatchNext.supported && !WatchNext.hasPermission(host)) {
            accessButton()
        }
        item(s(R.string.gh_recent_visible), value = { s(if (config.recent) R.string.gh_on else R.string.gh_off) }) {
            config.recent = !config.recent
            host.reload()
        }
        val apps = host.recentApps()
        RecentSlot.values().forEach { slot ->
            item(host.getString(R.string.gh_recent_slot, slot.ordinal + 1), value = {
                apps.firstOrNull { it.pkg == config.recentApp(slot) }?.label ?: slot.title
            }) { chooseRecent(slot) }
        }
    }

    fun chooseRecent(slot: RecentSlot): Unit = panel(host.getString(R.string.gh_recent_slot, slot.ordinal + 1),
        if (WatchNext.supported && !WatchNext.hasPermission(host)) s(R.string.gh_access_note) else "", back = ::recent) {
        fun select(pkg: String?) {
            config.setRecentApp(slot, pkg)
            config.recent = true
            close()
            host.reload()
        }
        item(host.getString(R.string.gh_recent_auto, slot.title), R.drawable.ic_restore) { select(null) }
        val apps = host.recentApps().sortedBy { it.label.lowercase() }
        val duplicates = apps.groupingBy { it.label }.eachCount()
        apps.forEach { app ->
            val name = if (duplicates[app.label] == 1) app.label else "${app.label} · ${app.pkg}"
            item(name, value = { if (config.recentApp(slot) == app.pkg) "✓" else "" }) { select(app.pkg) }
        }
    }

    private fun dock() = panel(s(R.string.gh_dock), s(R.string.gh_manage), back = ::main) {
        cycle(R.string.gh_capacity, config::columns, (HomeConfig.MIN_COLUMNS..HomeConfig.MAX_COLUMNS).toList())
        cycle(R.string.gh_size, config::iconSize, listOf(50, 56, 62, 70))
        toggle(R.string.gh_labels, config::labels)
        item(s(R.string.gh_auto), R.drawable.ic_restore) { config.favorites = emptyList() }
        if (config.hidden.isNotEmpty()) item(host.getString(R.string.home_show_hidden, config.hidden.size)) {
            config.hidden = emptySet(); close()
        }
    }

    private fun appearance() = panel(s(R.string.gh_look), back = ::main) {
        cycle(R.string.gh_tint, config::tint, listOf(0, 1, 2, 3)) { host.resources.getStringArray(R.array.gh_colors)[it] }
        cycle(R.string.gh_opacity, config::glass, listOf(20, 45, 65, 85)) { "$it%" }
        cycle(R.string.gh_dim, config::dim, listOf(0, 10, 20, 35, 50, 65)) { "$it%" }
        cycle(R.string.gh_clock_size, config::clockSize, listOf(76, 88, 100, 112))
        toggle(R.string.gh_left, config::leftClock)
    }

    private fun backgrounds() = panel(s(R.string.gh_wallpaper), s(R.string.gh_photos_note), back = ::main) {
        item(s(R.string.gh_next), R.drawable.ic_scene) {
            close()
            if (config.videoWallpaper) {
                config.videoWallpaper = false
                host.window.decorView.post { host.nextPhoto() }
            } else host.nextPhoto()
        }
        cycle(R.string.gh_rotate, config::rotationMinutes, listOf(0, 1, 5, 15, 30, 60)) { minutes(it) }
        toggle(R.string.gh_motion, config::motion)
        item(s(R.string.nav_themes), R.drawable.ic_scene) { close(); ThemesActivity.open(host) }
        item(s(R.string.gh_live_video), value = {
            s(if (config.videoWallpaper && config.wallpaperScene == null) R.string.gh_on else R.string.gh_off)
        }) {
            if (config.videoWallpaper && config.wallpaperScene == null) config.videoWallpaper = false else config.useWallpaper(null)
        }
        item(s(R.string.gh_peaks), R.drawable.ic_home) {
            config.videoWallpaper = false; config.rotationMinutes = 0; config.scene = 0; close()
        }
        item(s(R.string.gh_gradients), R.drawable.ic_globe) { gradients() }
    }

    private fun gradients() = panel(s(R.string.gh_gradients), back = ::backgrounds) {
        val names = listOf(R.string.home_bg_navy, R.string.home_bg_black, R.string.home_bg_graphite,
            R.string.home_bg_aurora, R.string.home_bg_sunset, R.string.home_bg_ocean)
        HomeBackground.values().forEachIndexed { i, bg ->
            item(s(names[i])) { config.videoWallpaper = false; config.scene = -1; config.background = bg; close() }
        }
    }

    private fun saver(): Unit = panel(s(R.string.gh_saver), s(R.string.gh_saver_note), back = ::main) {
        item(s(R.string.gh_saver_now), R.drawable.ic_tv) { close(); host.startSaver() }
        cycle(R.string.gh_idle, config::idleMinutes, listOf(0, 1, 2, 5, 10, 15, 30)) { minutes(it) }
        toggle(R.string.gh_time, config::saverClock)
        item(s(R.string.nav_themes), R.drawable.ic_scene) { close(); ThemesActivity.open(host) }
        item(s(R.string.gh_slides), value = { if (!config.video) "✓" else "" }) { config.useSlides(); saver() }
        val local = config.video && config.saverScene == null
        item(s(R.string.gh_aurora), value = { if (local && config.videoUri.isEmpty()) "✓" else "" }) {
            releaseOldVideo(); config.useFile(""); saver()
        }
        item(s(R.string.gh_movie), value = { if (local && config.videoUri.isNotEmpty() && !config.customGif) "✓" else "" }) {
            close(); chooseVideo(false)
        }
        item(s(R.string.gh_gif), value = { if (local && config.customGif) "✓" else "" }) {
            close(); chooseVideo(true)
        }
        item(s(R.string.gh_system), R.drawable.ic_settings) {
            val target = Intent(Settings.ACTION_DREAM_SETTINGS)
            close()
            host.open(if (target.resolveActivity(host.packageManager) != null) target else Intent(Settings.ACTION_SETTINGS), s(R.string.gh_system))
        }
    }

    fun apps(all: List<HomeApp>) = panel(s(R.string.gh_all_apps), s(R.string.gh_manage), wide = true) {
        val columns = (host.resources.displayMetrics.widthPixels - dp(164)).div(dp(112)).coerceIn(4, 8)
        all.sortedBy { it.label.lowercase() }.chunked(columns).forEach { group ->
            addSpaced(host.horizontal {
                group.forEach { app ->
                    val card = host.vertical {
                        gravity = Gravity.CENTER
                        setPadding(dp(6), dp(10), dp(6), dp(6))
                        isFocusable = true
                        contentDescription = app.label
                        val icon = host.appIcon(app, dp(62), config.focusColor).apply { isDuplicateParentStateEnabled = true }
                        addView(icon, lp(dp(62), dp(62)))
                        val label = context.text(app.label, 13f, Color.WHITE, true).apply {
                            setSingleLine()
                            ellipsize = TextUtils.TruncateAt.END
                            marqueeRepeatLimit = -1
                            gravity = Gravity.CENTER
                        }
                        addView(label, lp().apply { topMargin = dp(9) })
                        setOnFocusChangeListener { _, focused ->
                            icon.glideFocus(focused)
                            label.ellipsize = if (focused) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
                            label.isSelected = focused
                            label.alpha = if (focused) 1f else .85f
                        }
                        setOnClickListener { close(); host.open(app.launch, app.label) }
                        setOnLongClickListener { host.showMenu(app); true }
                        setOnKeyListener { _, key, event ->
                            if (key != KeyEvent.KEYCODE_MENU) false else {
                                if (event.action == KeyEvent.ACTION_DOWN) host.showMenu(app)
                                true
                            }
                        }
                    }
                    addView(card, lp(0, WRAP, 1f))
                }
                repeat(columns - group.size) { addView(View(context), lp(0, 1, 1f)) }
            }, 0)
        }
    }

    fun appMenu(app: HomeApp, actions: List<Pair<String, () -> Unit>>) = panel(app.label) {
        actions.forEach { (label, callback) ->
            item(label) { close(); host.remember(app.pkg); callback() }
        }
    }

    fun city() = panel(s(R.string.gh_city), s(R.string.gh_weather_note), back = ::widgets) {
        item(s(R.string.gh_search), R.drawable.ic_search) { search() }
        val names = host.resources.getStringArray(R.array.gh_places)
        val coords = listOf(55.75 to 37.62, 59.94 to 30.31, 53.9 to 27.57, 43.24 to 76.93, 50.45 to 30.52)
        coords.forEachIndexed { i, (lat, lon) ->
            item(names[i]) { config.city = Place(names[i], lat, lon); close() }
        }
        if (config.city != null) item(s(R.string.gh_forget)) { config.city = null; close() }
    }

    private fun search() {
        close()
        val field = EditText(host).apply {
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(100))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val prompt = AlertDialog.Builder(host, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(s(R.string.gh_search)).setView(field)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> find(field.text.toString()) }.show()
        dialog = prompt
        field.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); true } else false
        }
        field.requestFocus()
    }

    private fun find(query: String) {
        if (query.isBlank()) return
        panel(s(R.string.gh_loading), back = ::city) {}
        val waiting = dialog
        @Suppress("DEPRECATION") val language = host.resources.configuration.locale.language
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Weather.find(query, language) }.getOrNull() }
            if (dialog !== waiting || waiting?.isShowing != true) return@launch
            if (result.isNullOrEmpty()) { toast(R.string.gh_no_city); city(); return@launch }
            panel(s(R.string.gh_city), back = ::city) {
                result.forEach { place ->
                    item(listOf(place.name, place.region).filter { it.isNotBlank() }.joinToString(", ")) {
                        config.city = place; close()
                    }
                }
            }
        }
    }

    private fun chooseVideo(gif: Boolean) {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).setType(if (gif) "image/gif" else "video/*").addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        // На Android TV может отвечать DocumentsStub: он показывает только «Нет приложения».
        val picker = pick.resolveActivity(host.packageManager)
        if (picker != null && picker.packageName != "com.android.tv.frameworkpackagestubs" &&
            runCatching { host.startActivityForResult(pick, if (gif) PICK_GIF else PICK_VIDEO) }.isSuccess) return
        // У части телевизоров нет DocumentsUI. Только по явному действию пользователя читаем медиатеку.
        val permission = when {
            Build.VERSION.SDK_INT < 33 -> Manifest.permission.READ_EXTERNAL_STORAGE
            gif -> Manifest.permission.READ_MEDIA_IMAGES
            else -> Manifest.permission.READ_MEDIA_VIDEO
        }
        if (Build.VERSION.SDK_INT >= 23 && host.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            host.requestPermissions(arrayOf(permission), if (gif) READ_GIFS else READ_VIDEOS)
        } else videos(gif)
    }

    fun videos(gif: Boolean) {
        val media = if (gif) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        scope.launch {
            val files = withContext(Dispatchers.IO) {
                runCatching {
                    val filter = if (gif) "mime_type='image/gif'" else null
                    host.contentResolver.query(media, arrayOf("_id", "_display_name"), filter, null, "date_added DESC")?.use { rows ->
                        buildList {
                            while (size < 100 && rows.moveToNext()) {
                                add(rows.getString(1).orEmpty() to ContentUris.withAppendedId(media, rows.getLong(0)))
                            }
                        }
                    }
                }.getOrNull().orEmpty()
            }
            if (files.isEmpty()) { toast(if (gif) R.string.gh_no_gif else R.string.gh_no_video); return@launch }
            panel(s(if (gif) R.string.gh_gif else R.string.gh_movie), back = ::saver) {
                files.forEach { (name, uri) -> item(name) { close(); releaseOldVideo(uri); config.useFile(uri.toString(), gif) } }
            }
        }
    }

    fun useVideo(uri: Uri, gif: Boolean) {
        if (uri.scheme != "content") { toast(R.string.gh_video_error); return }
        val resolver = host.contentResolver
        val grant = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(uri, grant)
            releaseOldVideo(uri)
            config.useFile(uri.toString(), gif)
            host.render()
        } catch (_: SecurityException) { toast(R.string.gh_video_error) }
    }

    private fun releaseOldVideo(next: Uri? = null) {
        val old = Uri.parse(config.videoUri)
        if (old != next && old.scheme == "content" && old.authority != MediaStore.AUTHORITY) {
            runCatching { host.contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    companion object {
        const val PICK_VIDEO = 51
        const val READ_VIDEOS = 52
        const val READ_LISTINGS = 53
        const val PICK_GIF = 54
        const val READ_GIFS = 55
    }
}
