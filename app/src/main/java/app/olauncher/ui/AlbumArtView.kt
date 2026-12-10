package app.olauncher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import app.olauncher.helper.Lrc
import app.olauncher.helper.LyricsFetcher
import app.olauncher.helper.NowPlaying
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The playing song drawn behind home in one of six styles (A-F), with the cover, title and
 * lyrics in the empty left half of a landscape screen. Portrait shows the background only.
 */
class AlbumArtView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var style = BLUR
        set(value) {
            field = value.coerceIn(0, STYLES - 1)
            invalidate()
        }

    // Colour of the home text, so backgrounds and our own text stay readable with it
    var ink = Color.WHITE
        set(value) {
            if (field == value) return
            field = value
            look = null
            lyricsShown = null
            invalidate()
        }

    var showLyrics = true
        set(value) {
            field = value
            if (!value) {
                lyrics = emptyList()
                lyricsKey = null
            } else track?.let { if (it.key != lyricsKey) loadLyrics(it) }
            invalidate()
        }

    var track: NowPlaying.Track? = null
        set(value) {
            field = value
            if (value == null) {
                removeCallbacks(tick)
                return
            }
            // Players may send a small cover first and the full one after, so its size counts too
            val coverKey = "${value.key}\n${value.cover.width}x${value.cover.height}"
            if (coverKey != lookKey) {
                look = null
                lookKey = coverKey
            }
            if (showLyrics && value.key != lyricsKey) loadLyrics(value)
            invalidate()
        }

    private var look: Look? = null
    private var lookKey: String? = null
    private var lyrics: List<Lrc.Line> = emptyList()
    private var lyricsKey: String? = null
    private var lyricsShown: LyricsLayouts? = null
    private val tick = Runnable { invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private val inkIsLight get() = Color.luminance(ink) > 0.5f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        look = null
        lyricsShown = null
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private fun loadLyrics(track: NowPlaying.Track) {
        val key = track.key
        lyricsKey = key
        lyrics = emptyList()
        lyricsShown = null
        LyricsFetcher.load(context, track) { lines ->
            if (lyricsKey != key) return@load
            if (lines == null) lyricsKey = null // not fetched: try again on the next update
            lyrics = lines.orEmpty()
            lyricsShown = null
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val track = track ?: return
        if (width == 0 || height == 0) return
        val look = look ?: Look(track.cover).also { look = it }
        drawBackground(canvas, track, look)
        if (width <= height) return
        drawForeground(canvas, track, look)
        if (style == VINYL && isShown) postInvalidateOnAnimation() // the record turns while it plays
    }

    // ---------------------------------------------------------------- backgrounds

    private fun drawBackground(canvas: Canvas, track: NowPlaying.Track, look: Look) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = w / 100f
        paint.reset()
        paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
        when (style) {
            BLUR -> {
                paint.colorFilter = look.blurFilter
                drawCrop(canvas, look.blurred, 1.2f)
                paint.colorFilter = null
                if (inkIsLight) {
                    paint.shader = LinearGradient(
                        0f, 0f, 0f, h, intArrayOf(0x0A000000, 0x10000000, 0x4D000000),
                        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, 0f, w, h, paint)
                    paint.shader = null
                }
            }

            DUOTONE -> {
                paint.colorFilter = look.duotone
                drawCrop(canvas, track.cover, 1f)
                paint.colorFilter = null
                drawGrain(canvas, 0.9f)
            }

            GRADIENT -> {
                canvas.drawColor(look.deep)
                drawGlow(canvas, 0.12f * w, 0.15f * h, 0.62f * w, look.gradient[0])
                drawGlow(canvas, 0.90f * w, 0.20f * h, 0.52f * w, look.gradient[1])
                drawGlow(canvas, 0.55f * w, 1.05f * h, 0.66f * w, look.gradient[2])
                drawGrain(canvas, 0.45f)
            }

            POLAROID -> {
                canvas.drawColor(look.paper)
                drawGrain(canvas, 0.5f)
            }

            VINYL -> {
                paint.shader = RadialGradient(
                    25 * u, h / 2, max(w, h) * 0.8f, look.vinylGround, DARK, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }

            FRAME -> Unit // the wallpaper stays
        }
        if (!inkIsLight && style != POLAROID && style != FRAME) canvas.drawColor(0x66FFFFFF)
    }

    private fun drawCrop(canvas: Canvas, bitmap: Bitmap, zoom: Float) {
        val scale = max(width / bitmap.width.toFloat(), height / bitmap.height.toFloat()) * zoom
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        rect.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        canvas.drawBitmap(bitmap, null, rect, paint)
    }

    private fun drawGlow(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        paint.shader = RadialGradient(
            x, y, radius, intArrayOf(color, color and 0xFFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius, paint)
        paint.shader = null
    }

    private fun drawGrain(canvas: Canvas, strength: Float) {
        paint.shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        paint.alpha = (255 * strength).toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        paint.alpha = 255
    }

    // ---------------------------------------------------------------- left half

    private fun drawForeground(canvas: Canvas, track: NowPlaying.Track, look: Look) {
        val u = width / 100f
        val cx = width / 4f
        val column = min(32 * u, width / 2f - 8 * u)
        val lyricsHeight = if (showLyrics && lyrics.isNotEmpty()) lyricsHeight(u) + 2.4f * u else 0f
        when (style) {
            BLUR, FRAME -> {
                val size = min((if (style == BLUR) 19 else 18) * u, height * 0.34f)
                var y = (height - (size + 1.8f * u + 4.6f * u + lyricsHeight)) / 2
                rect.set(cx - size / 2, y, cx + size / 2, y + size)
                if (style == BLUR) drawCover(canvas, track.cover, rect, 0.063f * size, shadow = 2 * u)
                else {
                    val glow = 2.6f * size
                    canvas.drawBitmap(look.glow, null, RectF(cx - glow / 2, rect.centerY() - glow / 2, cx + glow / 2, rect.centerY() + glow / 2), null)
                    drawCover(canvas, track.cover, rect, 0.09f * size, shadow = 0f)
                }
                y += size + 1.8f * u
                y = drawTitles(canvas, track, cx, y, column, u)
                drawLyrics(canvas, track, cx, y + 2.4f * u, column, u)
            }

            DUOTONE -> {
                if (lyricsHeight > 0) drawLyrics(canvas, track, cx, height * 0.42f - lyricsHeight(u) / 2, column, u)
                drawPosterTitle(canvas, track, u)
            }

            GRADIENT -> {
                val chip = 6.6f * u
                val y = (height - chip - lyricsHeight) / 2
                drawChip(canvas, track, cx, y, chip, width / 2f - 6 * u, u)
                drawLyrics(canvas, track, cx, y + chip + 2.4f * u, column, u)
            }

            POLAROID -> {
                val art = min(17 * u, height * 0.3f)
                val pad = 1.1f * u
                val paperH = art + pad + 4.8f * u
                var y = (height - (paperH + 1.5f * u + 2.6f * u + lyricsHeight)) / 2
                drawPolaroid(canvas, track, cx, y, art, pad, paperH, u)
                y += paperH + 1.5f * u
                text.set(textStyle(1.5f * u, Typeface.DEFAULT, 0xCC))
                y = drawLine(canvas, track.artist, cx, y, column)
                drawLyrics(canvas, track, cx, y + 2.4f * u, column, u)
            }

            VINYL -> {
                val sleeve = min(18 * u, height * 0.32f)
                val block = sleeve * 28 / 18
                var y = (height - (sleeve + 1.8f * u + 4.6f * u + lyricsHeight)) / 2
                drawVinyl(canvas, track, look, cx - block / 2, y, sleeve, u)
                y += sleeve + 1.8f * u
                y = drawTitles(canvas, track, cx, y, column, u)
                drawLyrics(canvas, track, cx, y + 2.4f * u, column, u)
            }
        }
    }

    private fun drawCover(canvas: Canvas, cover: Bitmap, into: RectF, radius: Float, shadow: Float) {
        if (shadow > 0) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color = Color.BLACK
            paint.setShadowLayer(shadow * 2, 0f, shadow, 0x59000000)
            canvas.drawRoundRect(into, radius, radius, paint)
            paint.clearShadowLayer()
        }
        drawBitmapShape(canvas, cover, into) { canvas.drawRoundRect(into, radius, radius, it) }
    }

    // Fills a shape with the cover, centre-cropped to the shape's bounds
    private inline fun drawBitmapShape(canvas: Canvas, bitmap: Bitmap, bounds: RectF, draw: (Paint) -> Unit) {
        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = max(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
        shader.setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                bounds.centerX() - bitmap.width * scale / 2,
                bounds.centerY() - bitmap.height * scale / 2
            )
        })
        paint.reset()
        paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
        paint.shader = shader
        draw(paint)
        paint.shader = null
    }

    private fun textStyle(size: Float, face: Typeface, alpha: Int, color: Int = ink): TextPaint {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = size
        p.typeface = face
        p.color = color
        p.alpha = alpha
        p.textAlign = Paint.Align.CENTER
        if (color == ink && inkIsLight) p.setShadowLayer(size * 0.35f, 0f, size * 0.05f, 0x59000000)
        return p
    }

    // One centred line, cut with … when too wide; returns the y below it
    private fun drawLine(canvas: Canvas, line: String, cx: Float, top: Float, maxWidth: Float): Float {
        if (line.isEmpty()) return top
        val fitted = TextUtils.ellipsize(line, text, maxWidth, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, cx, top - text.ascent(), text)
        return top + (text.descent() - text.ascent()) * 1.15f
    }

    private fun drawTitles(canvas: Canvas, track: NowPlaying.Track, cx: Float, top: Float, maxWidth: Float, u: Float): Float {
        text.set(textStyle(1.9f * u, Typeface.DEFAULT_BOLD, 0xFF))
        val y = drawLine(canvas, track.title, cx, top, maxWidth)
        text.set(textStyle(1.4f * u, Typeface.DEFAULT, 0xCC))
        return drawLine(canvas, track.artist, cx, y, maxWidth)
    }

    private fun drawPosterTitle(canvas: Canvas, track: NowPlaying.Track, u: Float) {
        val left = 4 * u
        val maxWidth = 42 * u
        val artist = textStyle(1.5f * u, Typeface.DEFAULT_BOLD, 0xFF)
        artist.textAlign = Paint.Align.LEFT
        val artistBase = height - 5 * u
        canvas.drawText(TextUtils.ellipsize(track.artist, artist, maxWidth, TextUtils.TruncateAt.END).toString(), left, artistBase, artist)
        val title = textStyle(7.5f * u, CONDENSED, 0xFF)
        title.textAlign = Paint.Align.LEFT
        val word = track.title.uppercase(Locale.getDefault())
        while (title.measureText(word) > maxWidth && title.textSize > 4 * u) title.textSize *= 0.92f
        val fitted = TextUtils.ellipsize(word, title, maxWidth, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, left, artistBase - 1.5f * u * 1.2f - u - title.descent(), title)
    }

    private fun drawChip(canvas: Canvas, track: NowPlaying.Track, cx: Float, top: Float, height: Float, maxWidth: Float, u: Float) {
        val dot = 5 * u
        val inner = 0.8f * u
        val gap = 1.2f * u
        val titlePaint = textStyle(1.6f * u, Typeface.DEFAULT_BOLD, 0xFF).apply { textAlign = Paint.Align.LEFT }
        val artistPaint = textStyle(1.2f * u, Typeface.DEFAULT, 0xCC).apply { textAlign = Paint.Align.LEFT }
        val room = maxWidth - inner - dot - gap - 2.2f * u
        val textWidth = min(room, max(titlePaint.measureText(track.title), artistPaint.measureText(track.artist)))
        val chipWidth = inner + dot + gap + textWidth + 2.2f * u
        rect.set(cx - chipWidth / 2, top, cx + chipWidth / 2, top + height)
        paint.reset()
        paint.isAntiAlias = true
        paint.color = (ink and 0xFFFFFF) or 0x29000000
        canvas.drawRoundRect(rect, height / 2, height / 2, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.1f * u
        paint.color = (ink and 0xFFFFFF) or 0x4D000000
        canvas.drawRoundRect(rect, height / 2, height / 2, paint)
        val dotRect = RectF(rect.left + inner, rect.centerY() - dot / 2, rect.left + inner + dot, rect.centerY() + dot / 2)
        drawBitmapShape(canvas, track.cover, dotRect) { canvas.drawOval(dotRect, it) }
        val x = dotRect.right + gap
        val titleHeight = titlePaint.descent() - titlePaint.ascent()
        val artistHeight = artistPaint.descent() - artistPaint.ascent()
        val y = rect.centerY() - (titleHeight + artistHeight) / 2
        canvas.drawText(TextUtils.ellipsize(track.title, titlePaint, textWidth, TextUtils.TruncateAt.END).toString(), x, y - titlePaint.ascent(), titlePaint)
        canvas.drawText(TextUtils.ellipsize(track.artist, artistPaint, textWidth, TextUtils.TruncateAt.END).toString(), x, y + titleHeight - artistPaint.ascent(), artistPaint)
    }

    private fun drawPolaroid(canvas: Canvas, track: NowPlaying.Track, cx: Float, top: Float, art: Float, pad: Float, paperH: Float, u: Float) {
        val paperW = art + 2 * pad
        val paper = RectF(cx - paperW / 2, top, cx + paperW / 2, top + paperH)
        canvas.save()
        canvas.rotate(-5f, paper.centerX(), paper.centerY())
        paint.reset()
        paint.isAntiAlias = true
        paint.color = 0xFFFBFAF6.toInt()
        paint.setShadowLayer(2.4f * u, 0f, 1.2f * u, 0x47000000)
        canvas.drawRect(paper, paint)
        paint.clearShadowLayer()
        val photo = RectF(paper.left + pad, paper.top + pad, paper.right - pad, paper.top + pad + art)
        drawBitmapShape(canvas, track.cover, photo) { canvas.drawRect(photo, it) }
        val caption = textStyle(2.8f * u, HAND, 0xFF, 0xFF2A2A2A.toInt())
        val fitted = TextUtils.ellipsize(track.title, caption, art, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, paper.centerX(), paper.bottom - 1.6f * u, caption)
        canvas.rotate(8f, paper.centerX(), paper.top)
        paint.reset()
        paint.color = 0x8CFFFFFF.toInt()
        canvas.drawRect(paper.centerX() - 3.5f * u, paper.top - 1.3f * u, paper.centerX() + 3.5f * u, paper.top + 1.1f * u, paint)
        canvas.restore()
    }

    private fun drawVinyl(canvas: Canvas, track: NowPlaying.Track, look: Look, left: Float, top: Float, sleeve: Float, u: Float) {
        val disc = sleeve * 17 / 18
        val discLeft = left + sleeve * 10 / 18
        val discTop = top + sleeve * 0.5f / 18
        val angle = (SystemClock.uptimeMillis() % SPIN_MS) * 360f / SPIN_MS
        canvas.save()
        canvas.rotate(angle, discLeft + disc / 2, discTop + disc / 2)
        canvas.drawBitmap(look.disc(disc.toInt()), null, RectF(discLeft, discTop, discLeft + disc, discTop + disc), paint.apply { reset(); flags = Paint.FILTER_BITMAP_FLAG })
        canvas.restore()
        paint.reset()
        paint.isAntiAlias = true
        paint.shader = SweepGradient(
            discLeft + disc / 2, discTop + disc / 2,
            intArrayOf(0, 0, 0x1FFFFFFF, 0, 0, 0x17FFFFFF, 0, 0),
            floatArrayOf(0f, 0.18f, 0.22f, 0.28f, 0.68f, 0.72f, 0.78f, 1f)
        )
        canvas.drawCircle(discLeft + disc / 2, discTop + disc / 2, disc / 2, paint)
        paint.shader = null
        rect.set(left, top, left + sleeve, top + sleeve)
        drawCover(canvas, track.cover, rect, 0f, shadow = 0.8f * u)
    }

    // ---------------------------------------------------------------- lyrics

    private class LyricsLayouts(val index: Int, val width: Int, val previous: StaticLayout?, val current: StaticLayout?, val next: StaticLayout?)

    private fun lyricsHeight(u: Float) = 1.6f * u * 1.35f * 2 + 2.1f * u * 1.3f * 2 + 1.6f * u

    private fun drawLyrics(canvas: Canvas, track: NowPlaying.Track, cx: Float, top: Float, width: Float, u: Float) {
        if (!showLyrics || lyrics.isEmpty()) return
        val position = track.positionNow()
        if (position < 0) return
        val index = Lrc.indexAt(lyrics, position + 150)
        val shown = lyricsShown?.takeIf { it.index == index && it.width == width.toInt() }
            ?: LyricsLayouts(
                index, width.toInt(),
                layout(lyrics.getOrNull(index - 1)?.text, textStyle(1.6f * u, Typeface.DEFAULT, 0x73), width, 1),
                layout(lyrics.getOrNull(index)?.text, textStyle(2.1f * u, Typeface.DEFAULT_BOLD, 0xFF), width, 2),
                layout(lyrics.getOrNull(index + 1)?.text, textStyle(1.6f * u, Typeface.DEFAULT, 0x73), width, 1),
            ).also { lyricsShown = it }
        val small = 1.6f * u * 1.35f
        val big = 2.1f * u * 1.3f * 2
        var y = top
        shown.previous?.let { drawLayout(canvas, it, cx, y + (small - it.height) / 2) }
        y += small + 0.8f * u
        shown.current?.let { drawLayout(canvas, it, cx, y + (big - it.height) / 2) }
        y += big + 0.8f * u
        shown.next?.let { drawLayout(canvas, it, cx, y + (small - it.height) / 2) }

        // Redraw when the next line starts
        removeCallbacks(tick)
        lyrics.getOrNull(index + 1)?.let { postDelayed(tick, (it.timeMs - 150 - position).coerceIn(50, 10_000)) }
    }

    private fun layout(line: String?, paint: TextPaint, width: Float, maxLines: Int): StaticLayout? {
        if (line == null) return null
        val words = line.ifBlank { "♪" }
        paint.textAlign = Paint.Align.LEFT
        return StaticLayout.Builder.obtain(words, 0, words.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, cx: Float, top: Float) {
        canvas.save()
        canvas.translate(cx - layout.width / 2f, top)
        layout.draw(canvas)
        canvas.restore()
    }

    // ---------------------------------------------------------------- colours and images from the cover

    private inner class Look(cover: Bitmap) {
        private val source = readable(cover)
        private val dominant: Int
        private val vibrant: Int
        private val accent: Int
        val deep: Int

        init {
            val colors = palette(source)
            dominant = colors[0]
            vibrant = colors[1]
            accent = colors[2]
            deep = blend(dominant, Color.BLACK, 0.78f)
        }

        val blurFilter = ColorMatrixColorFilter(ColorMatrix().apply {
            setSaturation(1.7f)
            postConcat(ColorMatrix().apply { setScale(1.08f, 1.08f, 1.08f, 1f) })
        })

        val blurred: Bitmap by lazy {
            val small = scaled(source, 48)
            val sharp = pixels(small)
            boxBlur(sharp, small.width, small.height, 4, 3)
            val mid = scaled(Bitmap.createBitmap(sharp, small.width, small.height, Bitmap.Config.ARGB_8888), 192)
            val soft = pixels(mid)
            boxBlur(soft, mid.width, mid.height, 6, 2)
            Bitmap.createBitmap(soft, mid.width, mid.height, Bitmap.Config.ARGB_8888)
        }

        val duotone: ColorMatrixColorFilter by lazy {
            val light = readableOn(saturate(vibrant, 0.55f), 2.4)
            ColorMatrixColorFilter(duotoneMatrix(deep, light))
        }

        val gradient: IntArray by lazy {
            intArrayOf(readableOn(dominant, 2.0), readableOn(accent, 2.0), readableOn(vibrant, 2.0))
        }

        val paper: Int by lazy { readableOn(dominant, 3.0) }

        val vinylGround: Int by lazy { blend(dominant, DARK, 0.55f) }

        val glow: Bitmap by lazy {
            val size = 64
            val rgb = saturate(vibrant, 0.5f) and 0xFFFFFF
            val px = IntArray(size * size) { i ->
                val x = i % size
                val y = i / size
                if (x in 19..44 && y in 19..44) (0xD9 shl 24) or rgb else rgb
            }
            boxBlur(px, size, size, 6, 3)
            Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
        }

        private var discBitmap: Bitmap? = null

        fun disc(size: Int): Bitmap {
            discBitmap?.takeIf { it.width == size }?.let { return it }
            val bitmap = Bitmap.createBitmap(max(size, 1), max(size, 1), Bitmap.Config.ARGB_8888)
            val c = Canvas(bitmap)
            val r = size / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = 0xFF141414.toInt()
            c.drawCircle(r, r, r, p)
            p.style = Paint.Style.STROKE
            p.color = 0xFF202020.toInt()
            val step = r * 0.016f
            p.strokeWidth = step * 0.55f
            var ring = r * 0.36f
            while (ring < r * 0.97f) {
                c.drawCircle(r, r, ring, p)
                ring += step
            }
            p.color = 0xFF2A2A2A.toInt()
            p.strokeWidth = r * 0.012f
            c.drawCircle(r, r, r * 0.99f, p)
            p.style = Paint.Style.FILL
            val label = RectF(r - r * 0.34f, r - r * 0.34f, r + r * 0.34f, r + r * 0.34f)
            val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = label.width() / min(source.width, source.height)
            shader.setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(label.centerX() - source.width * scale / 2, label.centerY() - source.height * scale / 2)
            })
            p.shader = shader
            p.isFilterBitmap = true
            c.drawOval(label, p)
            p.shader = null
            p.color = DARK
            c.drawCircle(r, r, r * 0.03f, p)
            discBitmap = bitmap
            return bitmap
        }

        // Moves a colour toward black (light ink) or white (dark ink) until it reaches the contrast
        private fun readableOn(color: Int, ratio: Double): Int {
            val toward = if (inkIsLight) Color.BLACK else Color.WHITE
            var c = color
            repeat(12) {
                if (contrast(c, ink) >= ratio) return c
                c = blend(c, toward, 0.15f)
            }
            return c
        }
    }

    companion object {
        const val BLUR = 0
        const val DUOTONE = 1
        const val GRADIENT = 2
        const val POLAROID = 3
        const val VINYL = 4
        const val FRAME = 5
        const val STYLES = 6

        private const val SPIN_MS = 7000L
        private const val DARK = 0xFF0B0B0D.toInt()

        private val CONDENSED: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        private val HAND: Typeface = Typeface.create("cursive", Typeface.NORMAL)

        // Fine film grain: dark and light specks at low alpha, tiled
        private val grain: Bitmap by lazy {
            val size = 128
            val random = Random(7)
            val px = IntArray(size * size) {
                val alpha = random.nextInt(0, 34)
                if (random.nextBoolean()) alpha shl 24 else (alpha shl 24) or 0xFFFFFF
            }
            Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
        }

        // Hardware bitmaps can't be read pixel by pixel, so copy those
        private fun readable(bitmap: Bitmap): Bitmap =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE)
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            else bitmap

        private fun scaled(bitmap: Bitmap, longSide: Int): Bitmap {
            val scale = longSide / max(bitmap.width, bitmap.height).toFloat()
            return Bitmap.createScaledBitmap(
                bitmap, max(1, (bitmap.width * scale).toInt()), max(1, (bitmap.height * scale).toInt()), true
            )
        }

        private fun pixels(bitmap: Bitmap): IntArray =
            IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }

        // Main, most colourful and most different colour of the cover
        private fun palette(cover: Bitmap): IntArray {
            val px = pixels(scaled(cover, 24))
            val count = IntArray(512)
            val sum = Array(512) { LongArray(3) }
            for (c in px) {
                if (Color.alpha(c) < 128) continue
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val i = (r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)
                count[i]++
                sum[i][0] += r.toLong()
                sum[i][1] += g.toLong()
                sum[i][2] += b.toLong()
            }
            val buckets = (0 until 512).filter { count[it] > 0 }
                .sortedByDescending { count[it] }
                .map { i -> Color.rgb((sum[i][0] / count[i]).toInt(), (sum[i][1] / count[i]).toInt(), (sum[i][2] / count[i]).toInt()) to count[i] }
            if (buckets.isEmpty()) return intArrayOf(Color.DKGRAY, Color.GRAY, Color.LTGRAY)
            val dominant = buckets[0].first
            val vibrant = buckets.maxByOrNull { (c, n) ->
                val hsv = hsv(c)
                hsv[1] * (if (hsv[2] in 0.3f..1f) 1f else 0.3f) * sqrt(n.toFloat())
            }!!.first
            val accent = buckets.take(12).maxByOrNull { (c, n) ->
                hueDistance(c, dominant) * (hsv(c)[1] + 0.1f) * sqrt(n.toFloat())
            }!!.first
            return intArrayOf(dominant, vibrant, accent)
        }

        private fun hsv(color: Int) = FloatArray(3).also { Color.colorToHSV(color, it) }

        private fun hueDistance(a: Int, b: Int): Float {
            val d = abs(hsv(a)[0] - hsv(b)[0])
            return min(d, 360 - d) / 180f
        }

        private fun saturate(color: Int, minimum: Float): Int {
            val hsv = hsv(color)
            if (hsv[1] < 0.08f) return color // grey covers stay grey
            hsv[1] = max(hsv[1], minimum)
            hsv[2] = max(hsv[2], 0.6f)
            return Color.HSVToColor(hsv)
        }

        private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
        )

        private fun contrast(a: Int, b: Int): Double {
            val la = Color.luminance(a) + 0.05
            val lb = Color.luminance(b) + 0.05
            return max(la, lb) / min(la, lb)
        }

        // Grey level of each pixel (with a little extra contrast) mapped from dark to light
        private fun duotoneMatrix(dark: Int, light: Int): ColorMatrix {
            val k = 1.35f
            val offset = -0.35f * 128f
            fun row(d: Int, l: Int): FloatArray {
                val a = (l - d) / 255f
                return floatArrayOf(a * k * 0.299f, a * k * 0.587f, a * k * 0.114f, 0f, d + a * offset)
            }
            return ColorMatrix(
                row(Color.red(dark), Color.red(light)) +
                    row(Color.green(dark), Color.green(light)) +
                    row(Color.blue(dark), Color.blue(light)) +
                    floatArrayOf(0f, 0f, 0f, 1f, 0f)
            )
        }

        // Box blur in place, each pass horizontal then vertical; three passes look Gaussian
        private fun boxBlur(px: IntArray, w: Int, h: Int, radius: Int, passes: Int) {
            val tmp = IntArray(px.size)
            repeat(passes) {
                blurPass(px, tmp, w, h, radius, horizontal = true)
                blurPass(tmp, px, w, h, radius, horizontal = false)
            }
        }

        private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
            val length = if (horizontal) w else h
            val lines = if (horizontal) h else w
            val div = 2 * radius + 1
            for (line in 0 until lines) {
                val base = if (horizontal) line * w else line
                val step = if (horizontal) 1 else w
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                for (i in -radius..radius) {
                    val c = src[base + i.coerceIn(0, length - 1) * step]
                    a += c ushr 24; r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255
                }
                for (i in 0 until length) {
                    dst[base + i * step] = ((a / div) shl 24) or ((r / div) shl 16) or ((g / div) shl 8) or (b / div)
                    val add = src[base + (i + radius + 1).coerceAtMost(length - 1) * step]
                    val remove = src[base + (i - radius).coerceAtLeast(0) * step]
                    a += (add ushr 24) - (remove ushr 24)
                    r += ((add shr 16) and 255) - ((remove shr 16) and 255)
                    g += ((add shr 8) and 255) - ((remove shr 8) and 255)
                    b += (add and 255) - (remove and 255)
                }
            }
        }
    }
}
