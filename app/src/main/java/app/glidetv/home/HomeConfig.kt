package app.glidetv.home

import android.content.Context
import android.content.SharedPreferences

/** Раскладка главного экрана: чем пресеты отличаются по-настоящему, а не только цветом. */
enum class HomeLayout { GLIDE, GRID, SHELF, LIST, TILES, ROWS }

/** Как выглядит ряд избранного. */
enum class DockStyle { BAND, NONE, GLASS }

/** Однотонные и градиентные фоны, доступные без сети. */
enum class HomeBackground(val key: String) {
    NAVY("navy"), BLACK("black"), GRAPHITE("graphite"), AURORA("aurora"), SUNSET("sunset"), OCEAN("ocean");

    companion object {
        fun of(key: String?): HomeBackground? = values().firstOrNull { it.key == key }
    }
}

/**
 * Пресет — набор значений по умолчанию. Выбор пресета сбрасывает колонки, фон и подписи
 * к значениям пресета; после этого каждое из них можно поменять отдельно.
 */
enum class HomePreset(
    val key: String,
    val layout: HomeLayout,
    val columns: Int,
    val background: HomeBackground,
    val dock: DockStyle,
    val labels: Boolean,
) {
    GLIDE("glide", HomeLayout.GLIDE, 6, HomeBackground.AURORA, DockStyle.GLASS, false),

    /** Полоса избранного и сетка под ней. */
    DOCK("dock", HomeLayout.GRID, 5, HomeBackground.NAVY, DockStyle.BAND, true),

    /** Чистый чёрный для OLED: без полосы и подписей, название только у приложения в фокусе. */
    OLED("oled", HomeLayout.GRID, 6, HomeBackground.BLACK, DockStyle.NONE, false),

    /** Полупрозрачная «стеклянная» полоса поверх нарисованного фона. */
    GLASS("glass", HomeLayout.GRID, 5, HomeBackground.AURORA, DockStyle.GLASS, true),

    /** Название приложения крупно, свечение в его цвете, одна лента внизу (верхняя полка CleanYourTV). */
    CINEMA("cinema", HomeLayout.SHELF, 6, HomeBackground.BLACK, DockStyle.NONE, false),

    /** Только часы и список названий, без иконок (форк Zen list). */
    ZEN("zen", HomeLayout.LIST, 5, HomeBackground.SUNSET, DockStyle.NONE, false),

    /** Плоские цветные плитки с названием внутри (форк Retro Launchers, тема Retro Metro). */
    METRO("metro", HomeLayout.TILES, 5, HomeBackground.BLACK, DockStyle.NONE, true),

    /** Горизонтальные ряды с заголовками (форк Retro Launchers, Leanback Launcher 2014 года). */
    ROWS("rows", HomeLayout.ROWS, 5, HomeBackground.GRAPHITE, DockStyle.NONE, true);

    companion object {
        fun of(key: String?): HomePreset? = values().firstOrNull { it.key == key }
    }
}

/**
 * Настройки главного экрана Glide TV и запись о том, что было до его включения.
 * Хранятся отдельно от остальных настроек: главный экран читает их при каждом показе.
 */
class HomeConfig(context: Context) : HomeStore {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("glide_home", Context.MODE_PRIVATE)

    /** Растёт при каждом изменении вида: главный экран перерисовывается, только если значение изменилось. */
    val stamp: Int get() = sp.getInt(K_STAMP, 0)

    private fun change(block: (SharedPreferences.Editor) -> Unit) {
        val editor = sp.edit()
        block(editor)
        editor.putInt(K_STAMP, stamp + 1)
        editor.apply()
    }

    init {
        // Раньше «Док» мог работать без явного выбора пресета. Сохраняем этот вид при обновлении.
        if (!sp.contains(K_PRESET)) {
            val initial = if (sp.all.isEmpty()) HomePreset.GLIDE else HomePreset.DOCK
            sp.edit().putString(K_PRESET, initial.key).apply()
        }
    }

    val preset: HomePreset get() = HomePreset.of(sp.getString(K_PRESET, null)) ?: HomePreset.GLIDE

    /** Выбрать пресет: колонки, фон и подписи возвращаются к его значениям. Избранное не трогаем. */
    fun applyPreset(preset: HomePreset) = change {
        it.putString(K_PRESET, preset.key)
        it.remove(K_COLUMNS).remove(K_BACKGROUND).remove(K_LABELS)
    }

    var columns: Int
        get() = sp.getInt(K_COLUMNS, preset.columns).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        set(v) = change { it.putInt(K_COLUMNS, v.coerceIn(MIN_COLUMNS, MAX_COLUMNS)) }

    var background: HomeBackground
        get() = HomeBackground.of(sp.getString(K_BACKGROUND, null)) ?: preset.background
        set(v) = change { it.putString(K_BACKGROUND, v.key) }

    /** Подписи под всеми приложениями. Если выключено, название видно только у приложения в фокусе. */
    var labels: Boolean
        get() = sp.getBoolean(K_LABELS, preset.labels)
        set(v) = change { it.putBoolean(K_LABELS, v) }

    var clock: Boolean
        get() = sp.getBoolean(K_CLOCK, true)
        set(v) = change { it.putBoolean(K_CLOCK, v) }

    /** Строка «Продолжить просмотр» в «Кино». */
    var watchNext: Boolean
        get() = sp.getBoolean(K_WATCH, true)
        set(v) = change { it.putBoolean(K_WATCH, v) }

    /** Пакеты в ряду избранного, по порядку. Пусто — ряд собирается автоматически. */
    var favorites: List<String>
        get() = split(sp.getString(K_FAVORITES, ""))
        set(v) = change { it.putString(K_FAVORITES, v.distinct().joinToString(SEP)) }

    /** Пакеты, скрытые с главного экрана (сами приложения не отключаются). */
    var hidden: Set<String>
        get() = split(sp.getString(K_HIDDEN, "")).toSet()
        set(v) = change { it.putString(K_HIDDEN, v.joinToString(SEP)) }

    // Настройки Glide Home не затрагивают оформление классических раскладок.
    private fun option(key: String, default: Int) = object : kotlin.properties.ReadWriteProperty<HomeConfig, Int> {
        override fun getValue(thisRef: HomeConfig, property: kotlin.reflect.KProperty<*>) = sp.getInt(key, default)
        override fun setValue(thisRef: HomeConfig, property: kotlin.reflect.KProperty<*>, value: Int) =
            change { it.putInt(key, value) }
    }

    var scene by option("scene", 0) // 0 — встроенный пейзаж, 1..N — HD, -1 — градиент
    var rotationMinutes by option("rotation", 15)
    var dim by option("dim", 10)
    var tint by option("tint", 0)
    var glass by option("opacity", 45)
    var clockSize by option("clock_size", 100)
    var iconSize by option("icon_size", 62)
    var idleMinutes by option("idle", 5)

    private fun toggle(key: String, default: Boolean) = object : kotlin.properties.ReadWriteProperty<HomeConfig, Boolean> {
        override fun getValue(thisRef: HomeConfig, property: kotlin.reflect.KProperty<*>) = sp.getBoolean(key, default)
        override fun setValue(thisRef: HomeConfig, property: kotlin.reflect.KProperty<*>, value: Boolean) =
            change { it.putBoolean(key, value) }
    }

    var motion by toggle("motion", true)
    var leftClock by toggle("left_clock", true)
    var greeting by toggle("greeting", true)
    var weather by toggle("weather", true)
    var storage by toggle("storage", false)
    var ram by toggle("ram", true)
    var recent by toggle("recent", true)
    fun recentApp(slot: RecentSlot): String? = sp.getString("recent_${slot.name}", null)
    fun setRecentApp(slot: RecentSlot, pkg: String?) = change { it.putString("recent_${slot.name}", pkg) }
    var saverClock by toggle("saver_clock", true)
    val video get() = sp.getBoolean("video", false)
    var videoWallpaper by toggle("video_wallpaper", false)
    var pixabay by toggle("pixabay_videos", false)
    // v0.4.0 сохраняла числовой pageid Commons; отсутствие выбора обозначалось нулём.
    private fun mediaId(key: String): String? = try {
        sp.getString(key, null)
    } catch (_: ClassCastException) { sp.getInt(key, 0).takeIf { it > 0 }?.toString() }
    val saverScene get() = mediaId("saver_scene")
    val wallpaperScene get() = mediaId("wallpaper_scene")
    val videoUri get() = sp.getString("video_uri", "").orEmpty()
    val customGif get() = sp.getBoolean("custom_gif", false)

    // Без отдельного id обоев на фоне воспроизводится выбранная заставка.
    // Сохраняем сведения об авторе вместе с выбором, даже если эта страница исчезнет из выдачи.
    internal fun savedScenes() = listOfNotNull(
        Scene.decode(sp.getString("saver_info", null), saverScene),
        Scene.decode(sp.getString("wallpaper_info", null), wallpaperScene),
    ).distinctBy { it.id }

    internal fun useWallpaper(scene: Scene?) = change {
        it.putString("wallpaper_scene", scene?.id).putString("wallpaper_info", scene?.encode()).putBoolean("video_wallpaper", true)
    }
    internal fun useSaver(scene: Scene) = change {
        it.putString("saver_scene", scene.id).putString("saver_info", scene.encode()).putBoolean("video", true)
    }
    fun useSlides() = change { it.remove("saver_scene").remove("saver_info").putBoolean("video", false) }
    fun useFile(uri: String, gif: Boolean = false) = change {
        it.putString("video_uri", uri).putBoolean("custom_gif", gif).remove("saver_scene").remove("saver_info").putBoolean("video", true)
    }

    var city: Place?
        get() = Place.decode(sp.getString("city", null))
        set(value) = change { it.putString("city", value?.encode()).putBoolean("weather", true) }

    /** Автоматическая смена кадра не должна пересобирать док и сбрасывать фокус. */
    fun rememberScene(index: Int, now: Long) {
        sp.edit().putInt("scene", index).putLong("scene_time", now).apply()
    }
    val sceneTime: Long get() = sp.getLong("scene_time", 0)

    /** Компонент «пакет/класс», который отвечал на кнопку Home до Glide TV. Пусто — ещё не меняли. */
    override var previousHome: String
        get() = sp.getString(K_PREVIOUS, "") ?: ""
        set(v) = sp.edit().putString(K_PREVIOUS, v).apply()

    /**
     * Пакеты, которые Glide TV отключил сам ради Home, через запятую: лаунчер, за ним мастер настройки Google TV.
     * Только их «Вернуть как было» включает обратно.
     */
    override var disabledStock: String
        get() = sp.getString(K_DISABLED, "") ?: ""
        set(v) = sp.edit().putString(K_DISABLED, v).apply()

    private fun split(value: String?): List<String> =
        value.orEmpty().split(SEP).filter { it.isNotBlank() }

    companion object {
        const val MIN_COLUMNS = 4
        const val MAX_COLUMNS = 7
        private const val SEP = ","
        private const val K_STAMP = "stamp"
        private const val K_PRESET = "preset"
        private const val K_COLUMNS = "columns"
        private const val K_BACKGROUND = "background"
        private const val K_LABELS = "labels"
        private const val K_CLOCK = "clock"
        private const val K_WATCH = "watch_next"
        private const val K_FAVORITES = "favorites"
        private const val K_HIDDEN = "hidden"
        private const val K_PREVIOUS = "previous_home"
        private const val K_DISABLED = "disabled_stock"
    }
}
