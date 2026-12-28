package app.glidetv.home

import android.content.Context
import android.net.Uri
import java.util.Locale

/** Порядок мест постоянный, даже если последнее видео появилось в другом приложении. */
enum class RecentSlot(val title: String, private vararg val packages: String) {
    SMARTTUBE("SmartTube", "org.smarttube.beta", "org.smarttube.stable", "app.smarttube.fdroid",
        "app.smarttube", "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv", "com.teamsmart.videomanager.tv"),
    ANIMEON("AnimeOn TV", "cc.animeon.tv"),
    TORRSERVE("TorrServe", "ru.yourok.torrserve", "ru.yourok.torrserve.matrix");

    fun matches(pkg: String, label: String): Boolean {
        if (pkg in packages) return true
        // У других клиентов AnimeOn может совпадать название; только cc.animeon.tv публикует continue2.
        if (this == ANIMEON) return false
        return label.replace(" ", "").startsWith(title, ignoreCase = true) || pkg.split('.').any { it.equals(title, true) }
    }

    fun choose(visible: Map<String, String>, selected: String?, items: List<WatchItem>): String? {
        if (selected != null) return selected.takeIf { it in visible }
        val candidates = visible.filter { (pkg, name) -> matches(pkg, name) }
        return items.firstOrNull { it.pkg in candidates }?.pkg ?: packages.firstOrNull { it in candidates }
            ?: candidates.keys.firstOrNull()
    }
}

object RecentViewing {
    /** Подписки и рекомендации нельзя выдавать за историю. SmartTube помечает канал истории ID 2. */
    internal fun historyChannel(slot: RecentSlot?, name: String, key: String?, link: String?): Boolean {
        if (slot == RecentSlot.ANIMEON) return key == "continue2"
        if (slot == RecentSlot.SMARTTUBE && (key == "2" || link?.contains("c=FEmy_youtube") == true)) return true
        val title = name.lowercase(Locale.ROOT)
        return listOf("история", "продолжить просмотр", "последние просмотры", "недосмотренное",
            "history", "continue watching", "recently watched", "watch next").any { it in title }
    }

    fun read(ctx: Context, visible: Map<String, String>, config: HomeConfig): List<WatchItem> {
        if (!config.recent || !WatchNext.hasPermission(ctx)) return emptyList()
        val selections = RecentSlot.values().associateWith(config::recentApp)
        val sources = visible.filter { (pkg, label) ->
            selections.any { (slot, selected) -> if (selected != null) selected == pkg else slot.matches(pkg, label) }
        } - ctx.packageName
        if (sources.isEmpty()) return emptyList()
        // Отбираем последнее видео каждого приложения до ограничения общего числа строк «Кино».
        val recent = WatchNext.pick(WatchNext.read(ctx), System.currentTimeMillis(), sources.keys,
            ctx.packageName, onePerApp = true)
        val missing = sources - recent.map { it.pkg }.toSet()
        if (missing.isEmpty()) return recent
        return recent + runCatching { channels(ctx, missing) }.getOrDefault(emptyList())
    }

    private fun channels(ctx: Context, apps: Map<String, String>): List<WatchItem> {
        val histories = mutableMapOf<Long, String>()
        val lists = mutableMapOf<Long, String>()
        val resolver = ctx.contentResolver
        val columns = arrayOf("_id", "package_name", "display_name", "internal_provider_id", "app_link_intent_uri")
        resolver.query(Uri.parse("content://android.media.tv/channel"), columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val pkg = c.getString(1) ?: continue
                val label = apps[pkg] ?: continue
                val slot = RecentSlot.values().firstOrNull { it.matches(pkg, label) }
                if (historyChannel(slot, c.getString(2).orEmpty(), c.getString(3), c.getString(4))) {
                    histories[c.getLong(0)] = pkg
                } else if (slot == RecentSlot.TORRSERVE) lists[c.getLong(0)] = pkg
            }
        }
        if (histories.isEmpty() && lists.isEmpty()) return emptyList()
        val fields = arrayOf("_id", "channel_id", "package_name", "weight", "title", "poster_art_uri", "intent_uri",
            "last_playback_position_millis", "duration_millis", "internal_provider_id", "episode_title")
        val best = mutableMapOf<String, Pair<Int, WatchItem>>()
        resolver.query(Uri.parse("content://android.media.tv/preview_program"), fields, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val channel = c.getLong(1)
                val pkg = histories[channel] ?: lists[channel] ?: continue
                val list = channel in lists
                // У пустого списка TorrServe есть служебная плитка без внутреннего ID.
                if (c.getString(2) != pkg || (list && c.getString(9).isNullOrBlank())) continue
                val title = c.getString(4)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val weight = c.getInt(3)
                val previous = best[pkg]
                if (previous != null && (previous.second.fromList == list && previous.first >= weight ||
                        !previous.second.fromList && list)) continue
                val item = WatchItem(c.getLong(0), pkg, title, c.getString(10).orEmpty(), c.getString(5), c.getString(6),
                    WatchNext.TYPE_CONTINUE, 0L, if (c.isNull(7)) -1 else c.getLong(7), c.getLong(8), list)
                best[pkg] = weight to item
            }
        }
        return best.values.map { it.second }.sortedBy { it.fromList }
    }
}
