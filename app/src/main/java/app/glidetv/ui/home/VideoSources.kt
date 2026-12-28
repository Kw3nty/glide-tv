package app.glidetv.ui.home

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import app.glidetv.R
import app.glidetv.home.Commons
import app.glidetv.home.HomeConfig
import app.glidetv.home.Pixabay
import app.glidetv.home.PixabayKey
import app.glidetv.home.PixabayTransfer
import app.glidetv.ui.widgets.*
import kotlinx.coroutines.*
import java.io.File

internal class VideoSources(private val tv: Activity, private val scope: CoroutineScope,
                           private val config: HomeConfig, private val group: () -> String,
                           private val changed: () -> Unit) {
    private var entry: AlertDialog? = null
    private var checking: Job? = null
    private fun dialog() = AlertDialog.Builder(tv, android.R.style.Theme_Material_Dialog_Alert)
    private fun toast(id: Int) = Toast.makeText(tv, id, Toast.LENGTH_LONG).show()
    fun close() { checking?.cancel(); entry?.dismiss(); entry = null }

    fun show() {
        val configured = PixabayKey.configured(tv)
        val options = buildList {
            add((if (!config.pixabay) "✓  " else "") + tv.getString(R.string.source_wiki))
            add((if (config.pixabay) "✓  " else "") + tv.getString(if (configured) R.string.source_pixa else R.string.source_setup))
            if (configured) {
                add(tv.getString(R.string.pixa_replace))
                add(tv.getString(R.string.pixa_remove))
            }
        }
        dialog().setTitle(R.string.source_title).setItems(options.toTypedArray()) { _, index ->
            when (index) {
                0 -> select(false)
                1 -> if (configured) select(true) else phone()
                2 -> phone()
                3 -> dialog().setTitle(R.string.pixa_remove).setMessage(R.string.pixa_remove_hint)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> update(null) }.show()
            }
        }.show()
    }

    private fun select(pixabay: Boolean) {
        config.pixabay = pixabay
        changed()
    }

    private fun update(value: String?) {
        val topic = group()
        val progress = dialog().setMessage(R.string.pixa_checking)
            .setNegativeButton(android.R.string.cancel) { _, _ -> checking?.cancel() }
            .setOnCancelListener { checking?.cancel() }.create()
        if (value != null) { entry = progress; progress.show() }
        checking = scope.launch {
            try {
                // Validate against the requested page. The gallery will reuse its cached result.
                if (value != null) {
                    try {
                        withContext(Dispatchers.IO) { Pixabay.search(File(tv.cacheDir, "pixabay-api"), topic, 1, value) }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Pixabay.KeyRejected) { retry(R.string.pixa_bad_key); return@launch }
                    catch (_: Commons.Busy) { retry(R.string.theme_search_busy); return@launch }
                    catch (_: Exception) { retry(R.string.pixa_unavailable); return@launch }
                }
                progress.dismiss()
                withContext(Dispatchers.IO) {
                    if (value == null) PixabayKey.remove(tv) else PixabayKey.save(tv, value)
                }
                select(value != null)
                toast(if (value == null) R.string.pixa_removed else R.string.pixa_saved)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { toast(R.string.pixa_storage_error) }
            finally { progress.dismiss() }
        }
    }

    private fun retry(message: Int) {
        entry = dialog().setTitle("Pixabay").setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pixa_again) { _, _ -> phone() }.show()
    }

    private fun remote() {
        val input = EditText(tv).apply {
            hint = "Pixabay API key"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            isSaveEnabled = false
            if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val box = dialog().setTitle(R.string.pixa_remote).setMessage(R.string.pixa_remote_hint)
            .setView(tv.vertical(18) { addView(input, lp(MATCH, WRAP)) })
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.pixa_save, null).create()
        entry = box
        box.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        box.setOnDismissListener { input.text.clear() }
        box.show()
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = input.text.toString().trim()
            if (!Pixabay.keyPattern.matches(value)) input.error = tv.getString(R.string.pixa_invalid)
            else { box.dismiss(); update(value) }
        }
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) box.getButton(AlertDialog.BUTTON_POSITIVE).performClick() else false
        }
        input.requestFocus()
    }

    @Suppress("DEPRECATION")
    private fun phone() {
        val image = ImageView(tv).apply { setPadding(dp(9), dp(9), dp(9), dp(9)) }
        val info = tv.text(tv.getString(R.string.theme_loading), 16f, Color.WHITE)
        val layout = tv.horizontal {
            setPadding(dp(22), dp(14), dp(22), dp(8))
            gravity = Gravity.CENTER_VERTICAL
            addSpaced(image, 20, lp(dp(198), dp(198)))
            addView(info, lp(0, WRAP, 1f))
        }
        val box = dialog().setTitle(R.string.pixa_phone).setView(layout)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.pixa_remote) { _, _ -> remote() }.create()
        var server: PixabayTransfer? = null
        val session = scope.launch {
            try {
                val html = withContext(Dispatchers.IO) {
                    fun asset(name: String) = tv.assets.open("pixabay/$name").bufferedReader().use { it.readText() }
                    val ru = tv.resources.configuration.locale.language == "ru"
                    asset("phone.html").replace("lang=\"en\"", if (ru) "lang=\"ru\"" else "lang=\"en\"")
                        .replace("/*SJCL*/", asset("sjcl.js"))
                }
                val url = withContext(Dispatchers.IO) {
                    val transfer = PixabayTransfer(html) { key ->
                        scope.launch {
                            if (entry === box && box.isShowing) {
                                box.dismiss()
                                entry = dialog().setTitle(R.string.pixa_received).setMessage(R.string.pixa_confirm)
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .setPositiveButton(R.string.pixa_save) { _, _ -> update(key) }.show()
                            }
                        }
                    }
                    server = transfer
                    try { ensureActive(); transfer.start() } catch (e: Exception) { transfer.close(); throw e }
                }
                image.setImageBitmap(QrCode.bitmap(url, tv.dp(180)))
                image.setBackgroundColor(Color.WHITE)
                info.setText(R.string.pixa_phone_hint)
                delay(300_000L)
                box.dismiss()
                toast(R.string.pixa_expired)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                image.visibility = android.view.View.GONE
                info.setText(R.string.pixa_no_lan)
            } finally { server?.close() }
        }
        entry = box
        box.setOnDismissListener { session.cancel(); server?.close() }
        box.show()
        box.window?.setLayout(tv.dp(610), WRAP)
    }
}
