package app.olauncher.helper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.olauncher.data.Prefs
import app.olauncher.data.SecretPicture
import app.olauncher.data.SecretSchedule
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The secret page's pictures: copies in the launcher's private storage, their list in prefs, and
 * decoding them at the size the screen needs.
 */
object SecretPictures {

    private const val DIR = "secret"
    private const val FIRST_VERSION_FILE = "secret_wallpaper"
    private const val SMALL_SIDE = 96

    val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** A decoded picture, with a small copy for the colours of the empty parts. */
    class Frame(val photo: Bitmap, val small: Bitmap, val fit: Int) {
        var backdrop: Bitmap? = null
        var backdropFor = ""
    }

    fun file(context: Context, id: String) = File(File(context.filesDir, DIR), id)

    // The pictures in order. The single picture of the first version joins the list once
    fun list(context: Context, prefs: Prefs): List<SecretPicture> {
        var pictures = SecretSchedule.decode(prefs.secretPictures)
        val first = File(context.filesDir, FIRST_VERSION_FILE)
        if (first.exists()) {
            val id = UUID.randomUUID().toString()
            File(context.filesDir, DIR).mkdirs()
            if (first.renameTo(file(context, id))) {
                pictures = listOf(SecretPicture(id)) + pictures
                save(prefs, pictures)
            }
        }
        return pictures.filter { file(context, it.id).exists() }
    }

    fun save(prefs: Prefs, pictures: List<SecretPicture>) {
        prefs.secretPictures = SecretSchedule.encode(pictures)
    }

    fun remove(context: Context, id: String) {
        file(context, id).delete()
    }

    // Copies picked pictures in on the worker; done gets the ids that worked, on the main thread
    fun add(context: Context, uris: List<Uri>, done: (List<String>) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val ids = uris.mapNotNull { uri ->
                try {
                    val id = UUID.randomUUID().toString()
                    val target = file(app, id)
                    target.parentFile?.mkdirs()
                    val partial = File(target.path + ".part")
                    val input = app.contentResolver.openInputStream(uri) ?: throw IOException("No stream")
                    input.use { source -> partial.outputStream().use { source.copyTo(it) } }
                    if (!partial.renameTo(target)) throw IOException("Rename failed")
                    id
                } catch (e: Exception) {
                    e.printStackTrace()
                    null
                }
            }
            main.post { done(ids) }
        }
    }

    // Decodes a picture no bigger than a w x h screen needs for its fit (call on the worker)
    fun decode(file: File, fit: Int, w: Int, h: Int): Frame? {
        if (!file.exists() || w <= 0 || h <= 0) return null
        val photo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder also turns camera photos the right way up
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height, fit, w, h))
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, fit, w, h)
            }
            BitmapFactory.decodeFile(file.path, options) ?: return null
        }
        val sized = shrink(photo, fit, w, h)
        val s = SMALL_SIDE.toFloat() / max(sized.width, sized.height)
        val small = Bitmap.createScaledBitmap(
            sized, max(1, (sized.width * s).roundToInt()), max(1, (sized.height * s).roundToInt()), true
        )
        return Frame(sized, small, fit)
    }

    // How much the picture is scaled for its fit; the larger of both ways round, as the
    // header size may be before the photo is turned upright
    private fun fitScale(pw: Int, ph: Int, fit: Int, w: Int, h: Int): Float {
        fun scale(a: Int, b: Int): Float {
            val r = SecretSchedule.fitRect(a, b, w.toFloat(), h.toFloat(), fit)
            return (r[2] - r[0]) / a
        }
        return max(scale(pw, ph), scale(ph, pw))
    }

    private fun sampleSize(pw: Int, ph: Int, fit: Int, w: Int, h: Int): Int {
        if (pw <= 0 || ph <= 0) return 1
        val scale = fitScale(pw, ph, fit, w, h)
        var sample = 1
        while (scale * sample * 2 <= 1f) sample *= 2
        return sample
    }

    // Scales a decoded picture down to the size it is shown at, when it is clearly larger
    private fun shrink(photo: Bitmap, fit: Int, w: Int, h: Int): Bitmap {
        val r = SecretSchedule.fitRect(photo.width, photo.height, w.toFloat(), h.toFloat(), fit)
        val scale = min(1f, (r[2] - r[0]) / photo.width)
        if (scale > 0.85f) return photo
        return Bitmap.createScaledBitmap(
            photo, max(1, (photo.width * scale).roundToInt()), max(1, (photo.height * scale).roundToInt()), true
        )
    }
}
