package app.glidetv.ui.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.glidetv.GlideApp
import app.glidetv.R
import app.glidetv.home.Commons
import app.glidetv.home.HomePreset
import app.glidetv.home.MediaKind
import app.glidetv.home.Pixabay
import app.glidetv.home.Provider
import app.glidetv.home.Scene
import app.glidetv.home.SceneSearch
import app.glidetv.ui.widgets.*
import app.glidetv.util.Locales
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Общая галерея для приложения и лаунчера. Настройки меняются только после удачного предпросмотра. */
class ThemesActivity : Activity() {
    private val jobs = MainScope()
    private val config by lazy { GlideApp.graph(this).homeConfig }
    private val groups = linkedMapOf("fire" to R.string.theme_fire, "winter" to R.string.theme_winter,
        "space" to R.string.theme_space, "night" to R.string.theme_night,
        "ocean" to R.string.theme_ocean, "alpine" to R.string.theme_alpine)
    private val tabs = mutableMapOf<String, TextView>()
    private val cards = mutableMapOf<Scene, Poster>()
    private val feeds = mutableMapOf<Pair<String, MediaKind?>, SceneSearch.Feed>()
    private var scenes = emptyList<Scene>()
    private var group = ""
    private var filter: MediaKind? = null
    private var useLibrary = false
    private var libraryMode = false
    private var searchStatus: Int? = null
    private var search: Job? = null
    private var drawingGrid = false
    private var covers: Job? = null
    private lateinit var root: FrameLayout
    private lateinit var gallery: LinearLayout
    private lateinit var grid: LinearLayout
    private lateinit var credit: TextView
    private lateinit var types: TextView
    private lateinit var source: TextView
    private val sourceDialog by lazy { VideoSources(this, jobs, config, { group }) {
        search?.cancel()
        feeds.clear()
        useLibrary = false
        filter = MediaKind.VIDEO
        showSelection()
    } }
    private lateinit var previousPage: TextView
    private lateinit var more: TextView
    private var player: GlideSaver? = null
    private var previous: View? = null
    private var actions: View? = null
    private var focusedScene: Scene? = null

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Locales.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        setContentView(root)
        jobs.launch {
            scenes = withContext(Dispatchers.IO) { Scene.catalog(this@ThemesActivity) }
            buildGallery()
        }
    }

    private fun buildGallery() {
        gallery = vertical {
            setPadding(dp(48), dp(26), dp(48), dp(25))
            background = GradientDrawable(GradientDrawable.Orientation.TR_BL,
                intArrayOf(0xff173743.toInt(), Palette.BG, Palette.BG_DEEP))
            addSpaced(horizontal {
                addView(text(getString(R.string.nav_themes), Type.TITLE, bold = true), lp(0, WRAP, 1f))
                addSpaced(text(getString(R.string.theme_help), 14f, Palette.TEXT_DIM), 18)
                source = actionButton("", iconRes = R.drawable.ic_scene) { sourceDialog.show() }
                    .apply {
                        textSize = 15f; minHeight = dp(40)
                        setOnKeyListener { _, code, event ->
                            if (code != KeyEvent.KEYCODE_DPAD_DOWN) false else {
                                if (event.action == KeyEvent.ACTION_DOWN) tabs[group]?.requestFocus()
                                true
                            }
                        }
                    }
                addView(source, lp(WRAP, dp(41)))
            }, 12)
            addSpaced(horizontal {
                groups.entries.forEachIndexed { i, (key, title) ->
                    val tab = context.text(getString(title), 16f, bold = true).apply {
                        gravity = Gravity.CENTER
                        isFocusable = true
                        setTextColor(onFocusColors(Palette.TEXT_DIM, selected = Palette.ACCENT))
                        background = focusBackground(context, Color.TRANSPARENT, radiusDp = 21, selected = 0x2872ead2)
                        // При возврате из видео Android кратко фокусирует первую вкладку.
                        // За это время нельзя перестраивать сетку с сохранённой карточкой.
                        setOnFocusChangeListener { _, focused -> if (focused && player == null && !drawingGrid) showGroup(key) }
                        setOnClickListener { showGroup(key); cards.values.firstOrNull()?.requestFocus() }
                    }
                    tabs[key] = tab
                    addSpaced(tab, if (i == groups.size - 1) 0 else 6, lp(0, dp(42), 1f))
                }
            }, 16)
            grid = vertical().also { addView(it, lp(MATCH, 0, 1f)) }
            credit = context.text("", 14f, Palette.TEXT_DIM).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(horizontal {
                addSpaced(credit, 14, lp(0, WRAP, 1f))
                types = actionButton(getString(R.string.theme_search_filters), iconRes = R.drawable.ic_search) { filters() }
                    .apply { textSize = 15f; minHeight = dp(40) }
                addSpaced(types, 8, lp(WRAP, dp(41)))
                previousPage = actionButton(getString(R.string.theme_previous)) {
                    if (!libraryMode && feed.index > 0) {
                        if (feed.index == 1) more.requestFocus()
                        searchStatus = null
                        feed.index--
                        render(feed.pages[feed.index])
                    }
                }.apply { textSize = 15f; minHeight = dp(40) }
                addSpaced(previousPage, 8, lp(WRAP, dp(41)))
                more = actionButton(getString(R.string.theme_more), iconRes = R.drawable.ic_chevron) { more() }
                    .apply { textSize = 15f; minHeight = dp(40) }
                addSpaced(more, 8, lp(WRAP, dp(41)))
                addView(actionButton(getString(R.string.theme_options), iconRes = R.drawable.ic_settings) { settings() }
                    .apply { textSize = 15f; minHeight = dp(40) }, lp(WRAP, dp(41)))
            }, lp().apply { topMargin = dp(13) })
        }
        root.addView(gallery, FrameLayout.LayoutParams(MATCH, MATCH))
        val start = (config.savedScenes() + scenes).firstOrNull { it.id == config.saverScene }?.group
            ?.takeIf { it in groups } ?: groups.keys.first()
        showGroup(start)
        tabs.getValue(start).requestFocus()
    }

    private fun showGroup(key: String) {
        if (group == key) return
        group = key
        tabs.forEach { (k, t) -> t.isSelected = k == key }
        showSelection()
    }

    private val feed get() = feeds.getOrPut(group to filter) { SceneSearch.Feed() }

    private fun fallback(): List<Scene> {
        val starter = scenes.filter { it.group == group }
        if (useLibrary) return starter
        return (config.savedScenes().filter { it.group == group } + starter).distinctBy { it.id }.filter {
            when (filter) {
                MediaKind.VIDEO -> it.kind == filter && it.provider == videoProvider
                MediaKind.PHOTO -> it.provider == Provider.WALLHAVEN
                MediaKind.GIF -> it.kind == filter
                null -> it.provider == Provider.WALLHAVEN || it.provider == videoProvider && it.kind == MediaKind.VIDEO
            }
        }.take(6)
    }

    private fun showSelection() {
        search?.cancel()
        searchStatus = null
        libraryMode = useLibrary || feed.pages.isEmpty()
        if (libraryMode) render(fallback()) else render(feed.pages[feed.index])
        if (!useLibrary && feed.pages.isEmpty()) loadPage(automatic = true)
    }

    private fun more() {
        if (libraryMode && useLibrary) {
            useLibrary = false
            showSelection()
        } else if (!libraryMode && feed.index < feed.pages.lastIndex) {
            feed.index++
            render(feed.pages[feed.index])
        } else {
            if (libraryMode && !feed.canLoadMore) feeds.remove(group to filter)
            loadPage()
        }
    }

    private fun loadPage(automatic: Boolean = false) {
        if (search?.isActive == true || player != null) return
        val current = feed
        val key = group
        val kind = filter
        val count = current.pages.size
        searchStatus = R.string.theme_searching
        refresh()
        search = jobs.launch {
            try {
                if (automatic) delay(400) // Быстрое перелистывание вкладок не запускает поиск по каждой из них.
                val usePixabay = config.pixabay
                current.load(key, kind) { topic, format, cursor ->
                    SceneSearch.fetch(applicationContext, topic, format, cursor, usePixabay)
                }
                searchStatus = when {
                    current.partialError is Pixabay.KeyRejected -> R.string.pixa_rejected
                    current.pages.size > count -> null
                    current.canLoadMore -> R.string.theme_search_empty
                    else -> R.string.theme_search_end
                }
                if (player == null && current.pages.size > count) {
                    libraryMode = false
                    render(current.pages[current.index])
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Commons.Busy) {
                searchStatus = R.string.theme_search_busy
            } catch (_: Pixabay.KeyRejected) {
                searchStatus = R.string.pixa_rejected
            } catch (_: Exception) {
                searchStatus = R.string.theme_search_error
            }
            refresh()
        }
    }

    private val videoProvider get() = if (config.pixabay) Provider.PIXABAY else Provider.COMMONS

    private fun filters() {
        val saved = config.savedScenes().filter { it.group == group }
        val options = listOf(getString(R.string.theme_all_formats), "${getString(R.string.theme_photo)} · Wallhaven",
            "${getString(R.string.theme_video)} · ${videoProvider.label}", "GIF · Wikimedia Commons",
            getString(R.string.theme_starter)) + saved.map { "✓  ${it.title}" }
        val kinds = arrayOf(null, MediaKind.PHOTO, MediaKind.VIDEO, MediaKind.GIF)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.theme_search_filters)
            .setSingleChoiceItems(options.toTypedArray(), if (useLibrary) 4 else kinds.indexOf(filter)) { dialog, index ->
                if (index >= 5) {
                    dialog.dismiss()
                    preview(saved[index - 5])
                    return@setSingleChoiceItems
                }
                useLibrary = index == 4
                if (!useLibrary) filter = kinds[index]
                dialog.dismiss()
                showSelection()
            }.show()
    }

    private fun render(entries: List<Scene>) {
        val gridFocused = grid.hasFocus()
        val focus = focusedScene?.takeIf { cards[it]?.hasFocus() == true }
        val key = group
        drawingGrid = true
        grid.removeAllViews()
        cards.clear()
        focusedScene = null
        if (entries.isEmpty()) {
            covers?.cancel()
            val starter = actionButton(getString(R.string.theme_starter), iconRes = R.drawable.ic_scene) {
                useLibrary = true
                showSelection()
                cards.values.firstOrNull()?.requestFocus()
            }
            grid.addView(vertical {
                gravity = Gravity.CENTER
                addSpaced(context.text(getString(R.string.theme_empty_hint), 17f, Palette.TEXT_DIM).apply { gravity = Gravity.CENTER }, 16)
                addView(starter, lp(WRAP, WRAP))
            }, lp(MATCH, MATCH))
            if (gridFocused) starter.requestFocus()
            drawingGrid = false
            refresh()
            return
        }
        List(6) { entries.getOrNull(it) }.chunked(3).forEachIndexed { row, items ->
            grid.addSpaced(horizontal {
                items.forEachIndexed cell@{ col, scene ->
                    val params = lp(0, MATCH, 1f)
                    if (scene == null) {
                        addSpaced(View(context), if (col == 2) 0 else 15, params)
                        return@cell
                    }
                    val badge = if (scene.provider == Provider.PIXABAY) "Pixabay · MP4" else getString(when (scene.kind) {
                        MediaKind.VIDEO -> R.string.theme_video
                        MediaKind.GIF -> R.string.theme_gif
                        MediaKind.PHOTO -> if (scene.snow) R.string.theme_snow else R.string.theme_photo
                    })
                    val tile = Poster(context, scene.caption(), badge = badge).apply {
                        val scale = onFocusChangeListener
                        setOnFocusChangeListener { v, has ->
                            scale?.onFocusChange(v, has)
                            if (has) focusedScene = scene
                            if (!drawingGrid) refresh()
                        }
                        setOnClickListener { preview(scene) }
                        setOnLongClickListener { details(scene); true }
                        setOnKeyListener { _, code, event ->
                            when {
                                row == 0 && code == KeyEvent.KEYCODE_DPAD_UP -> {
                                    if (event.action == KeyEvent.ACTION_DOWN) tabs.getValue(key).requestFocus()
                                    true
                                }
                                code == KeyEvent.KEYCODE_MENU -> {
                                    if (event.action == KeyEvent.ACTION_DOWN) details(scene)
                                    true
                                }
                                else -> false
                            }
                        }
                    }
                    cards[scene] = tile
                    addSpaced(tile, if (col == 2) 0 else 15, params)
                }
            }, if (row == 0) 14 else 0, lp(MATCH, 0, 1f))
        }
        if (gridFocused) (cards.entries.firstOrNull { it.key.id == focus?.id }?.value ?: cards.values.firstOrNull())?.requestFocus()
        drawingGrid = false
        refresh()
        covers?.cancel()
        covers = jobs.launch {
            for (scene in entries) {
                try {
                    val bitmap = withContext(Dispatchers.IO) { Commons.cover(this@ThemesActivity, scene) }
                    cards[scene]?.cover?.setImageBitmap(bitmap)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    cards[scene]?.cover?.apply {
                        setImageResource(R.drawable.ic_scene)
                        scaleType = ImageView.ScaleType.CENTER_INSIDE
                    }
                }
            }
        }
    }

    private fun refresh() {
        source.text = "${getString(R.string.theme_video)} · ${if (config.pixabay) "Pixabay" else "Wikimedia"}  ▾"
        val saver = config.saverScene
        val wall = if (!config.videoWallpaper) null else config.wallpaperScene ?: saver
        cards.forEach { (scene, tile) -> tile.mark(scene.id == saver || scene.id == wall) }
        val item = focusedScene?.takeIf { cards[it]?.hasFocus() == true }
        val provider = item?.provider?.label ?: when (filter) {
            MediaKind.PHOTO -> "Wallhaven"
            MediaKind.VIDEO -> videoProvider.label
            MediaKind.GIF -> Provider.COMMONS.label
            null -> "Wallhaven + ${if (config.pixabay) "Pixabay" else "Wikimedia"}"
        }
        val indicator = when {
            searchStatus != null -> getString(searchStatus!!)
            libraryMode -> getString(R.string.theme_starter)
            else -> getString(R.string.theme_search_page, provider, feed.index + 1)
        }
        credit.text = if (item == null || searchStatus != null) indicator else buildString {
            if (item.id == saver) append(getString(R.string.gh_saver)).append("  ·  ")
            if (item.id == wall) append(getString(R.string.gh_wallpaper)).append("  ·  ")
            append(indicator)
            if (item.provider == Provider.COMMONS) append("  ·  ${item.license}")
            if (item.artist.isNotBlank()) append("  ·  ${item.artist}")
        }
        previousPage.visibility = if (!libraryMode && feed.index > 0) View.VISIBLE else View.GONE
        previousPage.isEnabled = searchStatus != R.string.theme_searching
        more.setText(if (libraryMode && (useLibrary || searchStatus != R.string.theme_searching)) R.string.theme_find_online else R.string.theme_more)
        more.isEnabled = searchStatus != R.string.theme_searching && (libraryMode || feed.index < feed.pages.lastIndex || feed.canLoadMore)
    }

    private fun details(scene: Scene) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(scene.title)
            .setMessage("${scene.original}\n${scene.artist}\n\n${scene.provider.label}\n${scene.source}\n" +
                (if (scene.provider == Provider.WALLHAVEN) getString(R.string.wallhaven_rights) else scene.license) + "\n${scene.terms}\n\n" +
                getString(R.string.theme_credits))
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun Scene.caption(): String = if (provider == Provider.WALLHAVEN)
        "${getString(groups.getValue(this.group))}  ·  ${title.substringBefore("  ·")}" else title

    private fun settings() {
        val minutes = intArrayOf(0, 1, 2, 5, 10, 15, 30)
        fun duration(n: Int) = if (n == 0) getString(R.string.gh_off) else getString(R.string.gh_minutes, n)
        val clock = getString(if (config.saverClock) R.string.gh_on else R.string.gh_off)
        val options = arrayOf(getString(R.string.theme_timer, duration(config.idleMinutes)),
            "${getString(R.string.gh_time)} · $clock", getString(R.string.gh_slides),
            getString(R.string.theme_clear_wall), getString(R.string.gh_system))
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(R.string.theme_options)
            .setItems(options) { _, index ->
                when (index) {
                    0 -> {
                        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                            .setTitle(R.string.gh_idle)
                            .setSingleChoiceItems(minutes.map(::duration).toTypedArray(), minutes.indexOf(config.idleMinutes)) { dialog, i ->
                                config.idleMinutes = minutes[i]
                                dialog.dismiss()
                                settings()
                            }.show()
                        return@setItems
                    }
                    1 -> { config.saverClock = !config.saverClock; settings(); return@setItems }
                    2 -> config.useSlides()
                    3 -> config.videoWallpaper = false
                    else -> {
                        val intent = Intent(android.provider.Settings.ACTION_DREAM_SETTINGS)
                        runCatching { startActivity(intent) }.onFailure {
                            runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
                        }
                        return@setItems
                    }
                }
                refresh()
                Toast.makeText(this, options[index], Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun preview(scene: Scene) {
        if (search?.isActive == true) {
            search?.cancel()
            searchStatus = null
        }
        previous = currentFocus
        gallery.visibility = View.INVISIBLE
        val loading = text(getString(R.string.theme_loading), Type.BODY).apply {
            gravity = Gravity.CENTER
            setPadding(dp(30), dp(16), dp(30), dp(16))
            background = rounded(0xdd111e2d.toInt(), dp(18).toFloat())
        }
        val surface = GlideSaver(this, preview = scene).apply {
            val placeholder = ImageView(context).apply {
                setImageDrawable(cards[scene]?.cover?.drawable)
                scaleType = ImageView.ScaleType.CENTER_CROP
                alpha = .42f
            }
            addView(placeholder, FrameLayout.LayoutParams(MATCH, MATCH))
            onProgress = { percent -> loading.text = "${getString(R.string.theme_loading)}  $percent%" }
            onReady = {
                removeView(placeholder)
                loading.visibility = View.GONE
                actions?.visibility = View.VISIBLE
                actions?.requestFocus()
            }
            onError = { reason ->
                loading.setText(reason)
                loading.visibility = View.VISIBLE
                actions?.visibility = View.GONE
            }
        }
        player = surface
        actions = vertical {
            setPadding(dp(48), dp(50), dp(48), dp(30))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, 0xc909111c.toInt(), 0xea09111c.toInt()))
            addSpaced(text(scene.caption(), Type.TITLE, Color.WHITE, true).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, 12)
            addView(horizontal {
                addButtons(actionButton(getString(R.string.theme_full), iconRes = R.drawable.ic_tv) {
                    actions?.visibility = View.INVISIBLE
                }, actionButton(getString(R.string.theme_set_saver), true, R.drawable.ic_scene) {
                    config.useSaver(scene)
                    confirm(R.string.theme_saved)
                }, actionButton(getString(R.string.theme_set_wall), iconRes = R.drawable.ic_home) {
                    config.useWallpaper(scene)
                    confirm(if (config.preset == HomePreset.GLIDE) R.string.theme_wall_saved else R.string.theme_wall_later)
                }, actionButton(getString(R.string.theme_info), iconRes = R.drawable.ic_info) { details(scene) })
            })
            visibility = View.GONE
        }
        root.addView(loading, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        root.addView(actions, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        root.addView(surface, 1, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun confirm(message: Int) {
        endPreview()
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun endPreview() {
        if (player == null) return
        root.removeViews(1, root.childCount - 1)
        actions = null
        gallery.visibility = View.VISIBLE
        previous?.requestFocus()
        player = null
        previous = null
        refresh()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (actions?.visibility == View.INVISIBLE) {
            actions?.visibility = View.VISIBLE
            actions?.requestFocus()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && player != null) { endPreview(); return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        sourceDialog.close()
        endPreview()
        super.onPause()
    }

    override fun onDestroy() {
        jobs.cancel()
        super.onDestroy()
    }

    companion object {
        fun open(activity: Activity) = activity.startActivity(Intent(activity, ThemesActivity::class.java))
    }
}
