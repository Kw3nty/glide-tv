package app.glidetv.ui.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.media.MediaPlayer
import android.net.Uri
import android.service.dreams.DreamService
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import app.glidetv.GlideApp
import app.glidetv.R
import app.glidetv.home.Commons
import app.glidetv.home.MediaKind
import app.glidetv.home.Scene
import app.glidetv.home.HomeConfig
import app.glidetv.home.Landscapes
import app.glidetv.ui.widgets.MATCH
import app.glidetv.ui.widgets.WRAP
import app.glidetv.ui.widgets.dp
import app.glidetv.ui.widgets.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date
import java.io.File
import java.io.FileInputStream

/** Два кадра нужны только на время плавной смены. В фоне нет таймеров и анимации. */
internal class PhotoWall(context: Context, private val config: HomeConfig, private val saver: Boolean = false) :
    FrameLayout(context) {
    var onPhoto: (Bitmap) -> Unit = {}
    private var job: Job? = null
    private var motion: ValueAnimator? = null
    private var shown = -1
    private var current: ImageView? = null

    fun start(scope: CoroutineScope, advance: Boolean = false) {
        stop()
        if (!saver && config.scene < 0 && !advance) return
        if (current != null) move()
        job = scope.launch {
            val now = System.currentTimeMillis()
            var index = config.scene.coerceIn(0, Landscapes.count)
            val auto = Landscapes.due(now, config.sceneTime, config.rotationMinutes)
            if (advance || (!saver && auto)) index = Landscapes.next(index)
            if (current == null) {
                // При повторном входе сначала ищем сохранённое фото на диске. Интернет не задерживает первый кадр.
                val cached = withContext(Dispatchers.IO) { Landscapes.cached(context, index) }
                if (cached != null) display(cached, index)
                else display(withContext(Dispatchers.IO) { Landscapes.local(context) }, 0)
            }
            if (!saver && index == shown && (advance || auto || config.sceneTime == 0L)) {
                config.rememberScene(shown, now)
            }
            var manual = advance
            while (isActive) {
                if (index != shown) {
                    val image = withContext(Dispatchers.IO) {
                        if (index == 0) Landscapes.local(context) else Landscapes.load(context, index)
                    }
                    if (image != null) {
                        display(image, index)
                        if (!saver) config.rememberScene(index, System.currentTimeMillis())
                    } else if (manual) {
                        Toast.makeText(context, R.string.gh_photo_error, Toast.LENGTH_SHORT).show()
                    }
                }
                manual = false
                if (saver) delay(30_000L) else {
                    if (config.rotationMinutes <= 0) break
                    val remaining = config.sceneTime + config.rotationMinutes * 60_000L - System.currentTimeMillis()
                    delay(if (remaining <= 0) 60_000L else remaining.coerceAtMost(config.rotationMinutes * 60_000L))
                }
                index = Landscapes.next(index)
            }
        }
    }

    private fun display(bitmap: Bitmap, index: Int) {
        val old = current
        val next = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(bitmap)
        }
        addView(next, LayoutParams(MATCH, MATCH))
        if (old != null) {
            next.alpha = 0f
            next.animate().alpha(1f).setDuration(850).withEndAction { removeView(old) }.start()
        }
        current = next
        shown = index
        onPhoto(bitmap)
        move()
    }

    private fun move() {
        motion?.cancel()
        if (!config.motion && !saver) return
        val view = current ?: return
        motion = ValueAnimator.ofFloat(1f, 1.09f).apply {
            duration = if (saver) 32_000 else 48_000
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { view.scaleX = it.animatedValue as Float; view.scaleY = view.scaleX }
            start()
        }
    }

    fun stop() {
        motion?.cancel()
        job?.cancel()
    }
}

/** Один и тот же экран в режиме ожидания лаунчера и как системная заставка Android TV. */
internal class GlideSaver(context: Context, private val wallpaper: Boolean = false, private val preview: Scene? = null) :
    FrameLayout(context), TextureView.SurfaceTextureListener {
    private val config = GlideApp.graph(context).homeConfig
    private var scope: CoroutineScope? = null
    private var player: MediaPlayer? = null
    private var wall: PhotoWall? = null
    private var video: TextureView? = null
    private var media: File? = null
    private var image: View? = null
    private var zoom: ValueAnimator? = null
    var onProgress: (Int) -> Unit = {}
    var onReady: () -> Unit = {}
    var onError: (Int) -> Unit = {}

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        setBackgroundColor(Color.BLACK)
        val jobs = MainScope().also { scope = it }
        val id = preview?.id ?: if (wallpaper && config.wallpaperScene > 0) config.wallpaperScene else config.saverScene
        when {
            id > 0 -> load(jobs, id)
            config.video && config.customGif -> load(jobs, 0)
            wallpaper || config.video -> startVideo()
            else -> photos()
        }
        if (preview == null && !wallpaper && config.saverClock) {
            val clock = context.text("", 42f, Color.WHITE).apply {
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setShadowLayer(10f, 0f, 2f, Color.BLACK)
                alpha = .84f
            }
            addView(clock, LayoutParams(WRAP, WRAP).apply { setMargins(dp(54), dp(36), dp(54), dp(36)) })
            val corners = intArrayOf(Gravity.BOTTOM or Gravity.START, Gravity.TOP or Gravity.END,
                Gravity.TOP or Gravity.START, Gravity.BOTTOM or Gravity.END)
            jobs.launch {
                var i = 0
                while (isActive) {
                    clock.text = android.text.format.DateFormat.getTimeFormat(context).format(Date())
                    clock.layoutParams = (clock.layoutParams as LayoutParams).apply { gravity = corners[i++ % 4] }
                    delay(60_000L - System.currentTimeMillis() % 60_000L)
                }
            }
        }
    }

    private fun load(jobs: CoroutineScope, id: Int) {
        jobs.launch {
            try {
                val scene = if (id == 0) null else preview ?: withContext(Dispatchers.IO) {
                    config.savedScenes().firstOrNull { it.id == id } ?: Scene.catalog(context).first { it.id == id }
                }
                val file = scene?.let {
                    withContext(Dispatchers.IO) {
                        Commons.file(context, it) { percent -> jobs.launch { onProgress(percent) } }
                    }
                }
                media = file
                when (scene?.kind ?: MediaKind.GIF) {
                    MediaKind.VIDEO -> startVideo()
                    MediaKind.GIF -> {
                        val create = withContext(Dispatchers.IO) {
                            gifFactory(context, file, if (file == null) Uri.parse(config.videoUri) else null)
                        }
                        image = create().also { addView(it, 0, LayoutParams(MATCH, MATCH)) }
                        onReady()
                    }
                    MediaKind.PHOTO -> {
                        val bitmap = withContext(Dispatchers.IO) { checkNotNull(BitmapFactory.decodeFile(file!!.path)) }
                        val photo = ImageView(context).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setImageBitmap(bitmap)
                        }
                        image = photo
                        addView(photo, 0, LayoutParams(MATCH, MATCH))
                        if (scene?.snow == true) addView(Snow(context), 1, LayoutParams(MATCH, MATCH))
                        if (config.motion || !wallpaper) zoom = ValueAnimator.ofFloat(1f, 1.075f).apply {
                            duration = 42_000L
                            repeatMode = ValueAnimator.REVERSE
                            repeatCount = ValueAnimator.INFINITE
                            addUpdateListener { photo.scaleX = it.animatedValue as Float; photo.scaleY = photo.scaleX }
                            start()
                        }
                        onReady()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Commons.Busy) {
                fallback(R.string.theme_busy)
            } catch (_: Exception) {
                fallback(if (id == 0) R.string.gh_gif_error else R.string.theme_failed)
            }
        }
    }

    private fun startVideo() {
        video = TextureView(context).also {
            it.surfaceTextureListener = this
            addView(it, 0, LayoutParams(MATCH, MATCH))
        }
    }

    private fun photos() {
        val jobs = scope ?: return
        if (wall != null) return
        wall = PhotoWall(context, config, saver = !wallpaper).also {
            if (wallpaper) background = HomeBackgrounds.create(context, config.background)
            addView(it, 0, LayoutParams(MATCH, MATCH))
            it.start(jobs)
        }
    }

    private fun release() {
        player?.release()
        player = null
    }

    private fun fallback(reason: Int = R.string.theme_decoder) {
        release()
        video?.visibility = GONE
        if (preview != null) { onError(reason); return }
        photos()
        Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
        if (wall != null || scope == null) return
        try {
            val mp = MediaPlayer().also { player = it }
            val surface = Surface(texture)
            try { mp.setSurface(surface) } finally { surface.release() }
            mp.setVolume(0f, 0f)
            mp.isLooping = true
            mp.setOnErrorListener { source, _, _ -> if (player === source) fallback(); true }
            mp.setOnPreparedListener { source ->
                if (player === source) {
                    fit(w, h)
                    runCatching { source.start() }.onSuccess { onReady() }.onFailure { fallback() }
                }
            }
            val file = media
            if (file != null) {
                FileInputStream(file).use { mp.setDataSource(it.fd) }
            } else if (config.videoUri.isEmpty() || (wallpaper && !config.video)) {
                resources.openRawResourceFd(R.raw.aurora).use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            } else {
                val uri = Uri.parse(config.videoUri)
                require(uri.scheme == "content")
                mp.setDataSource(context, uri)
            }
            mp.prepareAsync()
        } catch (_: Exception) { fallback() }
    }

    private fun fit(w: Int, h: Int) {
        val mp = player ?: return
        if (w <= 0 || h <= 0 || mp.videoHeight <= 0 || mp.videoWidth <= 0) return
        val ratio = mp.videoWidth.toFloat() / mp.videoHeight * h / w
        video?.setTransform(Matrix().apply {
            setScale(maxOf(1f, ratio), maxOf(1f, 1f / ratio), w / 2f, h / 2f)
        })
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = fit(width, height)
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { release(); return true }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        scope = null
        release()
        wall?.stop()
        zoom?.cancel()
        ((image as? ImageView)?.drawable as? Animatable)?.stop()
        super.onDetachedFromWindow()
    }
}

class GlideDreamService : DreamService() {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        setContentView(GlideSaver(this))
    }
}
