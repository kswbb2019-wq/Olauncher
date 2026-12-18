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
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import app.olauncher.data.SecretSchedule
import app.olauncher.helper.Backdrop
import app.olauncher.helper.SecretPictures
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Shows the secret page's picture in its fit and zoom, and changes pictures with the chosen transition. */
class SecretWallpaperView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private var current: SecretPictures.Frame? = null
    private var previous: SecretPictures.Frame? = null
    private var transition = SecretSchedule.TRANSITION_NONE
    private var progress = 1f
    private var animator: ValueAnimator? = null

    fun show(frame: SecretPictures.Frame?, transition: Int) {
        animator?.cancel()
        previous = if (transition != SecretSchedule.TRANSITION_NONE && frame != null) current else null
        current = frame
        this.transition = transition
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
                    previous = null
                    progress = 1f
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val frame = current ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val before = previous
        if (before == null) return drawFrame(canvas, width, height, frame)
        when (transition) {
            SecretSchedule.TRANSITION_SLIDE -> {
                val dx = w * progress
                canvas.save()
                canvas.translate(-dx, 0f)
                drawFrame(canvas, width, height, before)
                canvas.restore()
                canvas.save()
                canvas.translate(w - dx, 0f)
                drawFrame(canvas, width, height, frame)
                canvas.restore()
            }

            SecretSchedule.TRANSITION_ZOOM -> {
                drawFrame(canvas, width, height, before)
                val scale = 1.12f - 0.12f * progress
                canvas.save()
                canvas.scale(scale, scale, w / 2, h / 2)
                val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (progress * 255).roundToInt())
                drawFrame(canvas, width, height, frame)
                canvas.restoreToCount(layer)
                canvas.restore()
            }

            else -> {
                drawFrame(canvas, width, height, before)
                val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (progress * 255).roundToInt())
                drawFrame(canvas, width, height, frame)
                canvas.restoreToCount(layer)
            }
        }
    }

    companion object {
        private const val BACKDROP_WIDTH = 128

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

        // Draws one picture on a w x h area: the soft fill where it leaves room, then the picture,
        // its edges faded a little into the fill. Also used for the thumbnails and the editor in the settings
        fun drawFrame(canvas: Canvas, w: Int, h: Int, frame: SecretPictures.Frame) {
            if (w <= 0 || h <= 0) return
            val r = frame.place(w.toFloat(), h.toFloat())
            val place = RectF(r[0], r[1], r[2], r[3])
            val gapLeft = r[0]
            val gapTop = r[1]
            val gapRight = w - r[2]
            val gapBottom = h - r[3]
            if (gapLeft < 0.5f && gapTop < 0.5f && gapRight < 0.5f && gapBottom < 0.5f) {
                canvas.drawBitmap(frame.photo, null, place, paint)
                return
            }
            canvas.drawBitmap(backdrop(frame, w, h), null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
            val shown = RectF(max(0f, place.left), max(0f, place.top), min(w.toFloat(), place.right), min(h.toFloat(), place.bottom))
            if (shown.isEmpty) return
            val layer = canvas.saveLayer(shown, null)
            canvas.drawBitmap(frame.photo, null, place, paint)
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
