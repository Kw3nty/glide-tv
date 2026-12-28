@file:Suppress("DEPRECATION")

package app.glidetv.ui.home

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import app.glidetv.home.Commons
import app.glidetv.home.MediaKind
import app.glidetv.home.readBounded
import app.glidetv.ui.widgets.dp
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.sin
import kotlin.random.Random

/** Декодирование — на IO. View и запуск анимации — на главном потоке. */
internal fun gifFactory(context: Context, file: File?, uri: Uri?): () -> View {
    val input = if (file != null) file.inputStream() else {
        require(uri?.scheme == "content")
        checkNotNull(context.contentResolver.openInputStream(checkNotNull(uri)))
    }
    val bytes = input.use { readBounded(it, MediaKind.GIF.maxBytes) }
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    Commons.checkImage(opts, MediaKind.GIF)
    if (Build.VERSION.SDK_INT >= 28) {
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        val gif = ImageDecoder.decodeDrawable(source) as AnimatedImageDrawable
        return {
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(gif)
                gif.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                gif.start()
            }
        }
    }
    val movie = checkNotNull(Movie.decodeByteArray(bytes, 0, bytes.size))
    check(movie.duration() > 0 && movie.width() > 0 && movie.height() > 0)
    return { LegacyGif(context, movie) }
}

private class LegacyGif(context: Context, private val movie: Movie) : View(context) {
    private val start = SystemClock.uptimeMillis()
    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }
    override fun onDraw(canvas: Canvas) {
        val scale = maxOf(width.toFloat() / movie.width(), height.toFloat() / movie.height())
        movie.setTime(((SystemClock.uptimeMillis() - start) % movie.duration()).toInt())
        canvas.save()
        canvas.scale(scale, scale)
        movie.draw(canvas, (width / scale - movie.width()) / 2, (height / scale - movie.height()) / 2)
        canvas.restore()
        postInvalidateDelayed(40)
    }
}

/** Снег поверх вечернего фото. Положение зависит от времени, без выделения памяти на кадр. */
internal class Snow(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val flakes = FloatArray(420) { Random.nextFloat() }
    private val start = SystemClock.uptimeMillis()
    override fun onDraw(canvas: Canvas) {
        val seconds = (SystemClock.uptimeMillis() - start) * .001f
        for (i in flakes.indices step 3) {
            val depth = flakes[i + 2]
            val x = width * (flakes[i] + .014f * sin(i + seconds * .65f))
            val y = height * ((flakes[i + 1] + seconds * (.026f + .055f * depth)) % 1f)
            paint.alpha = 72 + (145 * depth).toInt()
            canvas.drawCircle(x, y, dp(1) * (.55f + 1.7f * depth), paint)
        }
        postInvalidateDelayed(40)
    }
}
