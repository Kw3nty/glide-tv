package app.glidetv.ui

import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.glidetv.R
import app.glidetv.clean.OptimizeReport
import app.glidetv.clean.OptimizeStep
import app.glidetv.clean.StepStatus
import app.glidetv.engine.EngineKind
import app.glidetv.ui.home.ThemesActivity
import app.glidetv.ui.widgets.Palette
import app.glidetv.ui.widgets.Poster
import app.glidetv.ui.widgets.RingGauge
import app.glidetv.ui.widgets.StatusView
import app.glidetv.ui.widgets.Tone
import app.glidetv.ui.widgets.TvScrollView
import app.glidetv.ui.widgets.Type
import app.glidetv.ui.widgets.WRAP
import app.glidetv.ui.widgets.actionButton
import app.glidetv.ui.widgets.addSpaced
import app.glidetv.ui.widgets.card
import app.glidetv.ui.widgets.dp
import app.glidetv.ui.widgets.horizontal
import app.glidetv.ui.widgets.icon
import app.glidetv.ui.widgets.iconView
import app.glidetv.ui.widgets.lp
import app.glidetv.ui.widgets.text
import app.glidetv.ui.widgets.vertical
import app.glidetv.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Главная: состояние памяти, статус «Турбо» и одна главная кнопка «Оптимизировать».
 * Результат показывается прямо на экране (а не во всплывающем окне), чтобы его было видно после закрытия.
 */
class DashboardScreen(activity: MainActivity) : Screen(activity) {
    private lateinit var ramGauge: RingGauge
    private lateinit var ramText: TextView
    private lateinit var storageGauge: RingGauge
    private lateinit var storageText: TextView
    private lateinit var turboCard: LinearLayout
    private lateinit var turboChip: TextView
    private lateinit var turboText: TextView
    private lateinit var turboAction: TextView
    private lateinit var optimizeButton: TextView
    private lateinit var killToggle: TextView
    private lateinit var status: StatusView
    private lateinit var resultCard: LinearLayout
    private lateinit var resultLines: LinearLayout
    private var running = false

    override fun createView(): View = TvScrollView(ctx).apply {
        isFillViewport = true
        addView(ctx.vertical {
            addSpaced(ctx.horizontal {
                addView(ctx.text(string(R.string.dashboard_title), Type.TITLE, bold = true), lp(0, WRAP, 1f))
                addView(ctx.text(graph.platform.displayName, Type.CAPTION, Palette.TEXT_DIM).apply {
                    maxWidth = dp(315)
                    maxLines = 2
                    gravity = android.view.Gravity.END
                })
            }, 16)

            // Карточки одной высоты (MATCH): подпись в одной может занять две строки, в другой — одну
            val row = ctx.horizontal { gravity = android.view.Gravity.TOP }
            ramGauge = RingGauge(ctx, 86, Palette.ACCENT)
            storageGauge = RingGauge(ctx, 86, Palette.ACCENT_2)
            ramText = ctx.text("", 15f, Palette.TEXT_DIM)
            storageText = ctx.text("", 15f, Palette.TEXT_DIM)
            row.addSpaced(metricCard(R.drawable.ic_memory, R.string.ram, ramGauge, ramText),
                16, lp(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row.addSpaced(metricCard(R.drawable.ic_storage, R.string.storage, storageGauge, storageText),
                0, lp(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addSpaced(row, 16)

            // Баннер виден только без «Турбо»: когда оно включено, статус уже показан в меню слева
            turboCard = ctx.card(focusable = true, paddingDp = 13) {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                addSpaced(ctx.iconView(R.drawable.ic_bolt, Palette.WARN, 32), 16)
                addView(ctx.vertical {
                    turboChip = ctx.text("", Type.BODY, Palette.WARN, bold = true).also { addView(it) }
                    turboText = ctx.text("", Type.CAPTION, Palette.TEXT_DIM).apply { maxLines = 2 }.also { addView(it) }
                }, lp(0, WRAP, 1f))
                turboAction = ctx.text("", Type.SECONDARY, Palette.ACCENT, bold = true).apply {
                    setCompoundDrawables(null, null,
                        ctx.icon(R.drawable.ic_chevron, ColorStateList.valueOf(Palette.ACCENT)).apply { setBounds(0, 0, dp(20), dp(20)) },
                        null)
                    compoundDrawablePadding = dp(4)
                }
                addView(turboAction, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(16) })
                setOnClickListener { activity.show("turbo") }
            }

            optimizeButton = ctx.actionButton(string(R.string.optimize), primary = true, iconRes = R.drawable.ic_clean) { optimize() }
            killToggle = ctx.actionButton("", iconRes = R.drawable.ic_memory) {
                graph.prefs.optimizeKillBackground = !graph.prefs.optimizeKillBackground
                renderToggle()
            }
            addSpaced(ctx.horizontal {
                addSpaced(optimizeButton, 16, lp(0, WRAP, 1f))
                addView(killToggle, lp(0, WRAP, 1f))
            }, 16)
            status = StatusView(ctx).also { addSpaced(it, 16) }

            resultCard = ctx.card {
                visibility = View.GONE
                addView(ctx.horizontal {
                    addSpaced(ctx.iconView(R.drawable.ic_check, Palette.OK, 28), 12)
                    addView(ctx.text(string(R.string.report_title), Type.SECTION, bold = true))
                }, lp().apply { bottomMargin = dp(12) })
                resultLines = ctx.vertical().also { addView(it) }
            }
            addSpaced(resultCard, 24)

            addSpaced(ctx.horizontal {
                addSpaced(Poster(ctx, string(R.string.home_title), R.drawable.layout_glide, large = true).apply {
                    setOnClickListener { activity.show("home") }
                }, 16, lp(0, dp(88), 1f))
                addView(Poster(ctx, string(R.string.nav_themes), R.drawable.theme_cover, large = true).apply {
                    setOnClickListener { ThemesActivity.open(activity) }
                }, lp(0, dp(88), 1f))
            }, 16)
            addSpaced(turboCard, 14)
            addSpaced(ctx.text(string(R.string.optimize_honest_note), Type.CAPTION, Palette.TEXT_DIM), 0)
        })
    }

    private fun metricCard(iconRes: Int, title: Int, gauge: RingGauge, summary: TextView) = ctx.card(paddingDp = 14) {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        val tint = if (gauge === ramGauge) 0xff204249.toInt() else 0xff323859.toInt()
        background = GradientDrawable(GradientDrawable.Orientation.TR_BL, intArrayOf(tint, Palette.CARD)).apply {
            cornerRadius = dp(20).toFloat()
            setStroke(1, 0x30ffffff)
        }
        addView(gauge.apply { caption = string(R.string.used) }, lp(WRAP, WRAP).apply { rightMargin = dp(14) })
        addView(ctx.vertical {
            addView(ctx.horizontal {
                addSpaced(ctx.iconView(iconRes, gauge.color, 20), 7)
                addView(ctx.text(string(title), Type.SECONDARY, bold = true), lp(0, WRAP, 1f))
            }, lp().apply { bottomMargin = dp(8) })
            addView(summary)
        }, lp(0, WRAP, 1f))
    }

    override fun defaultFocus(): View = optimizeButton

    override fun onShow() {
        renderToggle()
        scope.launch {
            while (isActive) {
                refresh()
                delay(3_000)
            }
        }
        scope.launch {
            graph.engines.state.collect { renderTurbo(it.kind) }
        }
    }

    private suspend fun refresh() {
        val (ram, st) = withContext(Dispatchers.IO) { graph.memory.snapshot() to graph.storage.internal() }
        ramGauge.percent = Format.percent(ram.usedBytes, ram.totalBytes)
        ramText.text = string(R.string.free_of, Format.bytes(ctx, ram.availBytes), Format.bytes(ctx, ram.totalBytes))
        storageGauge.percent = Format.percent(st.usedBytes, st.totalBytes)
        storageText.text = string(R.string.free_of, Format.bytes(ctx, st.freeBytes), Format.bytes(ctx, st.totalBytes))
    }

    private fun renderTurbo(kind: EngineKind) {
        // Карточка в фокусе скрывается (Турбо подключилось в фоне) — иначе фокус улетел бы в меню
        if (kind != EngineKind.NONE && turboCard.isFocused) optimizeButton.requestFocus()
        turboCard.visibility = if (kind == EngineKind.NONE) View.VISIBLE else View.GONE
        turboChip.text = string(R.string.turbo_card_off_title)
        turboText.text = string(R.string.turbo_card_off_text)
        turboAction.text = string(R.string.open_turbo)
    }

    private fun renderToggle() {
        killToggle.text = string(
            if (graph.prefs.optimizeKillBackground) R.string.toggle_free_ram_on else R.string.toggle_free_ram_off,
        )
    }

    private fun optimize() {
        if (running) return
        running = true
        optimizeButton.isEnabled = false
        optimizeButton.text = string(R.string.optimizing)
        resultCard.visibility = View.GONE
        status.progress(string(R.string.step_caches))
        scope.launch {
            try {
                val report = graph.optimizer.run(graph.prefs.optimizeKillBackground) { step ->
                    status.post {
                        status.progress(string(if (step == OptimizeStep.CACHES) R.string.step_caches else R.string.step_ram))
                    }
                }
                status.clear()
                refresh()
                showReport(report)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                status.error(string(R.string.operation_failed))
            } finally {
                running = false
                optimizeButton.isEnabled = true
                optimizeButton.text = string(R.string.optimize)
            }
        }
    }

    private fun showReport(report: OptimizeReport) {
        resultLines.removeAllViews()
        fun line(text: String, tone: Tone? = null) {
            resultLines.addView(ctx.horizontal {
                if (tone != null) addSpaced(ctx.iconView(tone.icon, tone.color, 20), 10)
                addView(ctx.text(text, Type.BODY, if (tone == null) Palette.TEXT else tone.color))
            }, lp().apply { bottomMargin = ctx.dp(6) })
        }
        line(string(R.string.report_storage, Format.bytes(ctx, report.storageFreedBytes)))
        line(string(R.string.report_ram, Format.bytes(ctx, report.ramFreedBytes)))
        report.steps.filter { it.status == StepStatus.FAILED }.forEach {
            line(string(R.string.report_step_failed, stepName(it.step)), Tone.ERROR)
        }
        if (report.needsTurbo) line(string(R.string.report_needs_turbo), Tone.WARN)
        resultCard.visibility = View.VISIBLE
        // Карточка без фокуса: пультом до неё не прокрутить, поэтому показываем её сами
        resultCard.post { resultCard.requestRectangleOnScreen(Rect(0, 0, resultCard.width, resultCard.height)) }
    }

    private fun stepName(step: OptimizeStep) =
        string(if (step == OptimizeStep.CACHES) R.string.step_caches_name else R.string.step_ram_name)
}
