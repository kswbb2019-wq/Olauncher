package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import app.olauncher.data.SecretSchedule
import app.olauncher.helper.SecretPictures

/**
 * One secret page picture at the size the page shows it, for setting its zoom and position by hand:
 * pinch to zoom around the fingers, drag with one or two fingers to move. Changes go straight into
 * the frame; [onChange] follows each one.
 */
class SecretEditView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var frame: SecretPictures.Frame? = null
        set(value) {
            field = value
            changed()
        }

    var onChange: () -> Unit = {}

    private var lastX = 0f
    private var lastY = 0f

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomBy(detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    fun reset() {
        val f = frame ?: return
        f.zoom = 1f
        f.x = 0f
        f.y = 0f
        changed()
    }

    override fun onDraw(canvas: Canvas) {
        frame?.let { SecretWallpaperView.drawFrame(canvas, width, height, it) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        // Middle of the fingers staying down
        val leaving = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == leaving) continue
            sumX += event.getX(i)
            sumY += event.getY(i)
            count++
        }
        if (count == 0) return true
        val x = sumX / count
        val y = sumY / count
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_MOVE -> moveBy(x - lastX, y - lastY)
        }
        lastX = x
        lastY = y
        return true
    }

    private fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        val f = frame ?: return
        val r = f.place(width.toFloat(), height.toFloat())
        val before = f.zoom.coerceIn(SecretSchedule.ZOOM_MIN, SecretSchedule.ZOOM_MAX)
        val after = (before * factor).coerceIn(SecretSchedule.ZOOM_MIN, SecretSchedule.ZOOM_MAX)
        val k = after / before
        f.zoom = after
        // The spot under the fingers stays under them
        moveCentreTo(f, focusX + ((r[0] + r[2]) / 2 - focusX) * k, focusY + ((r[1] + r[3]) / 2 - focusY) * k)
    }

    private fun moveBy(dx: Float, dy: Float) {
        val f = frame ?: return
        val r = f.place(width.toFloat(), height.toFloat())
        moveCentreTo(f, (r[0] + r[2]) / 2 + dx, (r[1] + r[3]) / 2 + dy)
    }

    // Stores the shift as place() keeps it, so it never runs past what is drawn
    private fun moveCentreTo(f: SecretPictures.Frame, cx: Float, cy: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        f.x = (cx - w / 2) / w
        f.y = (cy - h / 2) / h
        val r = f.place(w, h)
        f.x = ((r[0] + r[2]) / 2 - w / 2) / w
        f.y = ((r[1] + r[3]) / 2 - h / 2) / h
        changed()
    }

    private fun changed() {
        invalidate()
        onChange()
    }
}
