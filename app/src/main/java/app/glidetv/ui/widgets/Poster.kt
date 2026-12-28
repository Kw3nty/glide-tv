package app.glidetv.ui.widgets

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import app.glidetv.R

/** Пульт: белая рамка следует за фокусом, мятная галочка остаётся на выбранном варианте. */
internal class Poster(context: Context, title: String, image: Int = 0, large: Boolean = false, badge: String? = null) : FrameLayout(context) {
    val cover = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val check = context.iconView(R.drawable.ic_check, Palette.ON_ACCENT).apply {
        background = rounded(Palette.ACCENT, dp(14).toFloat())
        setPadding(dp(3), dp(3), dp(3), dp(3))
        visibility = GONE
    }
    private val label: TextView

    init {
        val r = dp(15).toFloat()
        background = rounded(Palette.CARD, r)
        clipToOutline = true
        isFocusable = true
        contentDescription = title
        if (image != 0) cover.setImageResource(image)
        addView(cover, LayoutParams(MATCH, MATCH).apply { if (!large && badge == null) bottomMargin = dp(29) })
        if (badge != null) {
            addView(View(context).apply {
                background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(0xed070d18.toInt(), Color.TRANSPARENT))
            }, LayoutParams(MATCH, dp(64), Gravity.BOTTOM))
            addView(context.text(badge, 12f, Color.WHITE, true).apply {
                background = rounded(0xc009101a.toInt(), dp(8).toFloat())
                setPadding(dp(8), dp(3), dp(8), dp(3))
            }, LayoutParams(WRAP, WRAP).apply { leftMargin = dp(10); topMargin = dp(9) })
        }
        if (large) addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xee081421.toInt(), 0x9c091321.toInt(), 0x09081019))
        }, LayoutParams(MATCH, MATCH))
        label = context.text(title, if (large) 20f else if (badge != null) 18f else 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(if (large) 18 else 11), 0, dp(8), 0)
            if (large) setCompoundDrawablesWithIntrinsicBounds(null, null,
                context.icon(R.drawable.ic_chevron, android.content.res.ColorStateList.valueOf(Color.WHITE)), null)
        }
        addView(label, LayoutParams(MATCH, if (large) MATCH else dp(if (badge == null) 31 else 43), Gravity.BOTTOM))
        addView(check, LayoutParams(dp(23), dp(23), Gravity.END or Gravity.TOP).apply {
            topMargin = dp(7); rightMargin = dp(7)
        })
        val ring = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(Color.TRANSPARENT, r, Color.WHITE, dp(3)))
            addState(intArrayOf(android.R.attr.state_selected), rounded(Color.TRANSPARENT, r, Palette.ACCENT, dp(2)))
            addState(intArrayOf(), rounded(Color.TRANSPARENT, r, 0x30ffffff, 1))
        }
        // Отдельный верхний слой совместим с Android TV 5.x (View.foreground требует API 23).
        addView(View(context).apply {
            isDuplicateParentStateEnabled = true
            background = ring
        }, LayoutParams(MATCH, MATCH))
        scaleOnFocus(1.035f)
    }

    fun mark(active: Boolean) {
        isSelected = active
        check.visibility = if (active) VISIBLE else GONE
        label.setTextColor(if (active) Palette.ACCENT else Color.WHITE)
    }
}
