package app.glidetv.ui.home

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.glidetv.R
import app.glidetv.home.HomeConfig
import app.glidetv.home.Posters
import app.glidetv.home.RecentSlot
import app.glidetv.home.WatchItem
import app.glidetv.home.WatchNext
import app.glidetv.ui.widgets.MATCH
import app.glidetv.ui.widgets.WRAP
import app.glidetv.ui.widgets.dp
import app.glidetv.ui.widgets.horizontal
import app.glidetv.ui.widgets.iconView
import app.glidetv.ui.widgets.lp
import app.glidetv.ui.widgets.rounded
import app.glidetv.ui.widgets.text
import app.glidetv.ui.widgets.vertical
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val HomeConfig.focusColor: Int get() = when (tint) {
    1 -> 0xff83edff.toInt()
    2 -> 0xffffd697.toInt()
    3 -> 0xffd9c2ff.toInt()
    else -> Color.WHITE
}

/** Один и тот же значок в доке и в библиотеке. Подложка появляется только при фокусе. */
internal fun Context.appIcon(app: HomeApp?, size: Int, accent: Int) = FrameLayout(this).apply {
    val radius = size * .26f
    val gap = dp(4)
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), rounded(0x36ffffff, radius + gap, accent, dp(2)))
        addState(intArrayOf(), rounded(if (app == null) 0x26ffffff else Color.TRANSPARENT, radius + gap))
    }
    addView(ImageView(context).apply {
        if (app == null) {
            setImageResource(R.drawable.ic_apps)
            val pad = size / 7
            setPadding(pad, pad, pad, pad)
        } else {
            val image = app.icon ?: app.art
            setImageDrawable(image?.constantState?.newDrawable()?.mutate() ?: image)
            background = rounded(0x01ffffff, radius)
            clipToOutline = true
        }
    }, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(gap, gap, gap, gap) })
}

internal fun View.glideFocus(focused: Boolean) {
    val scale = if (focused) 1.12f else 1f
    animate().scaleX(scale).scaleY(scale).translationY(if (focused) -dp(2).toFloat() else 0f).setDuration(150).start()
}

/** Только данные, предоставленные самими приложениями через Android TV. */
internal class GlideCards(
    private val host: HomeActivity, config: HomeConfig, apps: List<HomeApp>, items: List<WatchItem>,
) : LinearLayout(host) {
    private val covers = mutableListOf<Pair<ImageView, String>>()
    private val accent = config.focusColor

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        val visible = apps.filter { it.pkg != host.packageName }.associate { it.pkg to it.label }
        val slots = RecentSlot.values().map { slot ->
            val pkg = slot.choose(visible, config.recentApp(slot), items)
            slot to apps.firstOrNull { it.pkg == pkg }
        }
        if (slots.any { it.second != null }) {
            addView(context.text(context.getString(R.string.gh_recent), 16f, Color.WHITE, true).apply {
                setShadowLayer(dp(5).toFloat(), 0f, 1f, Color.BLACK)
            }, lp().apply { leftMargin = dp(3); bottomMargin = dp(9) })
            addView(context.horizontal {
                slots.forEachIndexed { index, (slot, app) ->
                    val item = items.firstOrNull { it.pkg == app?.pkg }
                    addView(card(slot, app, item), lp(0, dp(92), 1f).apply { if (index > 0) leftMargin = dp(14) })
                }
            }, lp())
        } else visibility = GONE
    }

    private fun card(slot: RecentSlot, app: HomeApp?, item: WatchItem?) = FrameLayout(context).apply {
        val radius = dp(19).toFloat()
        val color = app?.color ?: 0xff314560.toInt()
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf((color and 0x00ffffff) or 0xbd000000.toInt(), 0xb20e1c31.toInt())).apply { cornerRadius = radius }
        clipToOutline = true
        isFocusable = true
        tag = "recent:${slot.name}"
        val title = if (app == null || slot.matches(app.pkg, app.label)) slot.title else app.label
        val needsAccess = WatchNext.supported && !WatchNext.hasPermission(host)
        val action = when {
            app == null -> R.string.gh_recent_pick
            needsAccess -> R.string.gh_allow_history
            RecentSlot.SMARTTUBE.matches(app.pkg, app.label) -> R.string.gh_history
            else -> R.string.gh_open
        }
        val description = when {
            item == null -> context.getString(action)
            item.pkg == "cc.animeon.tv" -> listOf(item.subtitle, item.title).filter { it.isNotEmpty() }.joinToString(" · ")
            else -> listOf(item.title, item.subtitle).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        val source = if (item?.fromList == true) "$title · ${context.getString(R.string.gh_list)}" else title
        contentDescription = "$source. $description"
        item?.poster?.takeIf { it.isNotBlank() }?.let { uri ->
            val art = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            covers += art to uri
            addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(View(context).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x85061422.toInt(), 0x63071424, 0xef071326.toInt()))
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val detail = context.text(description, if (item == null) 13f else 15f, Color.WHITE, item != null).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            marqueeRepeatLimit = -1
            alpha = if (item == null) .78f else 1f
            setShadowLayer(5f, 0f, 1f, Color.BLACK)
        }
        val name = context.text(source, if (item == null) 16f else 13f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(5f, 0f, 1f, Color.BLACK)
        }
        val logo = context.appIcon(app, dp(46), accent)
        if (item == null) {
            addView(context.horizontal {
                setPadding(dp(11), 0, dp(11), 0)
                addView(logo, lp(dp(48), dp(48)))
                addView(context.vertical {
                    addView(name, lp())
                    addView(detail, lp().apply { topMargin = dp(2) })
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
                addView(context.iconView(R.drawable.ic_chevron, 0xbfffffff.toInt(), 18))
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        } else {
            addView(context.horizontal {
                addView(logo, lp(dp(32), dp(32)))
                addView(name, lp(0, WRAP, 1f).apply { leftMargin = dp(4) })
                addView(context.iconView(R.drawable.ic_play_small, Color.WHITE, 19))
            }, FrameLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(10), dp(8), dp(14), 0) })
            addView(detail, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(14), 0, dp(14), dp(18)) })
            if (item.progress > 0) addView(context.horizontal {
                background = rounded(0x55ffffff, dp(2).toFloat())
                weightSum = 1f
                addView(View(context).apply { background = rounded(0xff79e7ff.toInt(), dp(2).toFloat()) },
                    lp(0, MATCH, item.progress))
            }, FrameLayout.LayoutParams(MATCH, dp(3), Gravity.BOTTOM).apply { setMargins(dp(14), 0, dp(14), dp(10)) })
        }
        addView(View(context).apply {
            isDuplicateParentStateEnabled = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), rounded(0x14ffffff, radius, accent, dp(2)))
                addState(intArrayOf(), rounded(0x0affffff, radius, 0x55ffffff, 1))
            }
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        setOnFocusChangeListener { v, focused ->
            if (focused) host.remember(tag.toString())
            detail.ellipsize = if (focused) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
            detail.isSelected = focused
            val scale = if (focused) 1.045f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(150).start()
        }
        setOnClickListener {
            when {
                app == null -> host.panels.chooseRecent(slot)
                WatchNext.supported && !WatchNext.hasPermission(host) -> host.panels.recentAccess(app)
                else -> host.openRecent(app, item)
            }
        }
        setOnLongClickListener { host.panels.chooseRecent(slot); true }
        setOnKeyListener { _, key, event ->
            if (key != KeyEvent.KEYCODE_MENU) false else {
                if (event.action == KeyEvent.ACTION_DOWN) host.panels.chooseRecent(slot)
                true
            }
        }
    }

    fun loadCovers(scope: CoroutineScope) {
        covers.forEach { (art, uri) ->
            if (art.drawable == null) scope.launch {
                val image = Posters.cached(uri) ?: withContext(Dispatchers.IO) { Posters.load(context, uri, dp(230)) }
                if (image != null) art.setImageBitmap(image)
            }
        }
    }
}
