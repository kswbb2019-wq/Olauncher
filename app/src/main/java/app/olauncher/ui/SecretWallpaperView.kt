package app.olauncher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.util.AttributeSet
import android.view.Surface
import android.view.TextureView
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import app.olauncher.data.SecretSchedule
import app.olauncher.helper.Backdrop
import app.olauncher.helper.SecretPictures
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shows the secret page's picture in its fit and zoom, and changes pictures with the chosen transition.
 * A GIF moves; a video plays muted on a TextureView child, drawn in the picture's place over its
 * poster with the same fill and edges. One video plays at a time: one going out stands still.
 */
class SecretWallpaperView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs), TextureView.SurfaceTextureListener {

    private var current: SecretPictures.Frame? = null
    private var previous: SecretPictures.Frame? = null
    private var transition = SecretSchedule.TRANSITION_NONE
    private var progress = 1f
    private var animator: ValueAnimator? = null

    private val texture = TextureView(context)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var playing: SecretPictures.Frame? = null
    private var videoShowing = false

    // Draws the playing video into the picture's place, once it has a frame of its own. Until the
    // texture has a surface it is drawn anyway, empty, as drawing it is what makes the surface
    private val drawVideo: (Canvas, RectF) -> Unit = { canvas, place ->
        if (videoShowing || !texture.isAvailable) {
            canvas.save()
            canvas.translate(place.left, place.top)
            canvas.scale(place.width() / max(1, width), place.height() / max(1, height))
            drawChild(canvas, texture, drawingTime)
            canvas.restore()
        }
    }

    init {
        texture.isOpaque = false
        texture.surfaceTextureListener = this
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun show(frame: SecretPictures.Frame?, transition: Int) {
        animator?.cancel()
        val old = current
        // A video going out stands still on the frame it was showing
        val outgoing = if (old != null && old === playing) old.still(snapshot(old) ?: old.photo) else old
        if (old != null && old === playing) releasePlayer()
        previous = if (transition != SecretSchedule.TRANSITION_NONE && frame != null) outgoing else null
        if (previous == null && old !== frame) stopAnimation(old)
        current = frame
        this.transition = transition
        startAnimation(frame)
        if (frame?.video != null) startVideo(frame)
        if (previous == null) {
            progress = 1f
            invalidate()
            return
        }
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (transition == SecretSchedule.TRANSITION_SLIDE) 650 else 900
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (previous !== current) stopAnimation(previous)
                    previous = null
                    progress = 1f
                    invalidate()
                }
            })
            start()
        }
    }

    /** Stops everything moving and lets the pictures go, as when the page is left. */
    fun clear() {
        animator?.cancel()
        releasePlayer()
        stopAnimation(current)
        stopAnimation(previous)
        current = null
        previous = null
        invalidate()
    }

    override fun onDetachedFromWindow() {
        clear()
        super.onDetachedFromWindow()
    }

    override fun verifyDrawable(who: Drawable): Boolean =
        who === current?.animation || who === previous?.animation || super.verifyDrawable(who)

    private fun startAnimation(frame: SecretPictures.Frame?) {
        val animation = frame?.animation ?: return
        animation.callback = this
        (animation as? Animatable)?.start()
    }

    private fun stopAnimation(frame: SecretPictures.Frame?) {
        val animation = frame?.animation ?: return
        (animation as? Animatable)?.stop()
        animation.callback = null
    }

    private fun startVideo(frame: SecretPictures.Frame) {
        releasePlayer()
        playing = frame
        val st = texture.surfaceTexture
        if (texture.isAvailable && st != null) play(frame, st)
        invalidate()
    }

    // Muted, from where its turn has got to; the poster stays if it cannot play
    private fun play(frame: SecretPictures.Frame, st: SurfaceTexture) {
        val file = frame.video ?: return
        val target = Surface(st)
        surface = target
        val mp = MediaPlayer()
        player = mp
        mp.setSurface(target)
        mp.setVolume(0f, 0f)
        mp.isLooping = frame.videoLoops
        mp.setOnPreparedListener {
            if (player !== mp) return@setOnPreparedListener
            val length = mp.duration
            val into = (System.currentTimeMillis() - frame.turnStart).coerceAtLeast(0)
            if (length > 0 && into > 300) {
                val at = if (frame.videoLoops) into % length else min(into, length - 1L)
                mp.seekTo(at.toInt())
            }
            mp.start()
        }
        mp.setOnInfoListener { _, what, _ ->
            if (player === mp && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                videoShowing = true
                invalidate()
            }
            false
        }
        mp.setOnErrorListener { _, _, _ ->
            post { if (player === mp) releasePlayer() }
            true
        }
        try {
            mp.setDataSource(file.path)
            mp.prepareAsync()
        } catch (e: Exception) {
            e.printStackTrace()
            releasePlayer()
        }
    }

    private fun releasePlayer() {
        val mp = player
        player = null
        playing = null
        videoShowing = false
        try {
            mp?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        surface?.release()
        surface = null
        invalidate()
    }

    // What the video shows now, in its own shape
    private fun snapshot(frame: SecretPictures.Frame): Bitmap? {
        if (!videoShowing || !texture.isAvailable) return null
        return try {
            texture.getBitmap(frame.photo.width, frame.photo.height)
        } catch (e: Exception) {
            null
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        val frame = playing ?: return
        if (player == null && frame === current) play(frame, st)
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        releasePlayer()
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit

    private fun drawFrame(canvas: Canvas, frame: SecretPictures.Frame) =
        drawFrame(canvas, width, height, frame, if (frame === playing) drawVideo else null)

    override fun dispatchDraw(canvas: Canvas) {
        val frame = current ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val before = previous
        if (before == null) return drawFrame(canvas, frame)
        when (transition) {
            SecretSchedule.TRANSITION_SLIDE -> {
                val dx = w * progress
                canvas.save()
                canvas.translate(-dx, 0f)
                drawFrame(canvas, before)
                canvas.restore()
                canvas.save()
                canvas.translate(w - dx, 0f)
                drawFrame(canvas, frame)
                canvas.restore()
            }

            SecretSchedule.TRANSITION_ZOOM -> {
                drawFrame(canvas, before)
                val scale = 1.12f - 0.12f * progress
                canvas.save()
                canvas.scale(scale, scale, w / 2, h / 2)
                val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (progress * 255).roundToInt())
                drawFrame(canvas, frame)
                canvas.restoreToCount(layer)
                canvas.restore()
            }

            else -> {
                drawFrame(canvas, before)
                val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (progress * 255).roundToInt())
                drawFrame(canvas, frame)
                canvas.restoreToCount(layer)
            }
        }
    }

    companion object {
        private const val BACKDROP_WIDTH = 128

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

        // Draws one picture on a w x h area: the soft fill where it leaves room, then the picture (and
        // video over it), its edges faded a little into the fill. Also used for the thumbnails and the
        // editor in the settings
        fun drawFrame(
            canvas: Canvas,
            w: Int,
            h: Int,
            frame: SecretPictures.Frame,
            video: ((Canvas, RectF) -> Unit)? = null,
        ) {
            if (w <= 0 || h <= 0) return
            val r = frame.place(w.toFloat(), h.toFloat())
            val place = RectF(r[0], r[1], r[2], r[3])
            val gapLeft = r[0]
            val gapTop = r[1]
            val gapRight = w - r[2]
            val gapBottom = h - r[3]
            if (gapLeft < 0.5f && gapTop < 0.5f && gapRight < 0.5f && gapBottom < 0.5f) {
                drawContent(canvas, frame, place, video)
                return
            }
            canvas.drawBitmap(backdrop(frame, w, h), null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
            val shown = RectF(max(0f, place.left), max(0f, place.top), min(w.toFloat(), place.right), min(h.toFloat(), place.bottom))
            if (shown.isEmpty) return
            val layer = canvas.saveLayer(shown, null)
            drawContent(canvas, frame, place, video)
            val fx = place.width() * 0.03f
            val fy = place.height() * 0.03f
            if (gapLeft >= 0.5f) {
                val f = min(gapLeft, fx)
                fadeEdge(canvas, place.left, place.top, place.left + f, place.bottom, place.left, place.left + f, horizontal = true)
            }
            if (gapRight >= 0.5f) {
                val f = min(gapRight, fx)
                fadeEdge(canvas, place.right - f, place.top, place.right, place.bottom, place.right, place.right - f, horizontal = true)
            }
            if (gapTop >= 0.5f) {
                val f = min(gapTop, fy)
                fadeEdge(canvas, place.left, place.top, place.right, place.top + f, place.top, place.top + f, horizontal = false)
            }
            if (gapBottom >= 0.5f) {
                val f = min(gapBottom, fy)
                fadeEdge(canvas, place.left, place.bottom - f, place.right, place.bottom, place.bottom, place.bottom - f, horizontal = false)
            }
            canvas.restoreToCount(layer)
        }

        private fun drawContent(canvas: Canvas, frame: SecretPictures.Frame, place: RectF, video: ((Canvas, RectF) -> Unit)?) {
            val animation = frame.animation
            if (animation != null) {
                animation.setBounds(place.left.roundToInt(), place.top.roundToInt(), place.right.roundToInt(), place.bottom.roundToInt())
                animation.draw(canvas)
            } else {
                canvas.drawBitmap(frame.photo, null, place, paint)
            }
            video?.invoke(canvas, place)
        }

        // Clears the picture at an edge, fully at `from` and not at all at `to`
        private fun fadeEdge(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, from: Float, to: Float, horizontal: Boolean) {
            fade.shader = if (horizontal) LinearGradient(from, 0f, to, 0f, 0xB0000000.toInt(), 0, Shader.TileMode.CLAMP)
            else LinearGradient(0f, from, 0f, to, 0xB0000000.toInt(), 0, Shader.TileMode.CLAMP)
            canvas.drawRect(l, t, r, b, fade)
            fade.shader = null
        }

        // The fill around the picture, made small for this screen shape and kept with the frame
        // until the picture moves by a pixel of it
        private fun backdrop(frame: SecretPictures.Frame, w: Int, h: Int): Bitmap {
            val ow = BACKDROP_WIDTH
            val oh = max(1, (BACKDROP_WIDTH.toFloat() * h / w).roundToInt())
            val place = frame.place(ow.toFloat(), oh.toFloat())
            val key = "$ow x $oh " + place.joinToString(",") { it.roundToInt().toString() }
            frame.backdrop?.takeIf { frame.backdropFor == key }?.let { return it }
            val small = frame.small
            val px = IntArray(small.width * small.height)
            small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
            val out = Backdrop.compose(px, small.width, small.height, ow, oh, place)
            val bitmap = Bitmap.createBitmap(out, ow, oh, Bitmap.Config.ARGB_8888)
            frame.backdrop = bitmap
            frame.backdropFor = key
            return bitmap
        }
    }
}
