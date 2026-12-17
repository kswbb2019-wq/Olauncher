package app.olauncher.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.databinding.FragmentSecretBinding
import app.olauncher.helper.showToast
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/**
 * Secret page, one swipe further left than the widget screen. Shows a picture of your own,
 * kept in the launcher's private storage. Long-press to choose or remove it, swipe left to go back.
 */
class SecretFragment : BaseFragment() {

    private val viewModel: MainViewModel by activityViewModels()

    private var _binding: FragmentSecretBinding? = null
    private val binding get() = _binding!!

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        viewModel.isSecretPickerOpen = false
        if (uri != null) save(uri)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSecretBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.secretRoot.onSwipeLeft = { findNavController().popBackStack() }
        binding.secretImage.setOnLongClickListener {
            showMenu()
            true
        }
        load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun picture() = File(requireContext().filesDir, FILE_NAME)

    private fun showMenu() {
        if (!picture().exists()) return pick()
        PopupMenu(requireContext(), binding.secretAnchor).apply {
            menu.add(0, CHOOSE, 0, R.string.secret_choose)
            menu.add(0, REMOVE, 1, R.string.secret_remove)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    CHOOSE -> pick()
                    REMOVE -> {
                        picture().delete()
                        load()
                    }
                }
                true
            }
        }.show()
    }

    // MainActivity leaves this page open while the picker is in front (see backToHomeScreen)
    private fun pick() {
        viewModel.isSecretPickerOpen = true
        try {
            pickImage.launch("image/*")
        } catch (e: Exception) {
            viewModel.isSecretPickerOpen = false
            e.printStackTrace()
        }
    }

    // Copies the picture into private storage, so it stays even if the original is moved
    private fun save(uri: Uri) {
        val context = requireContext().applicationContext
        val target = picture()
        Thread {
            val saved = try {
                val partial = File(target.path + ".part")
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No stream")
                input.use { source -> partial.outputStream().use { source.copyTo(it) } }
                if (!partial.renameTo(target)) throw IOException("Rename failed")
                true
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
            activity?.runOnUiThread {
                if (_binding == null) return@runOnUiThread
                if (saved) load()
                else requireContext().showToast(getString(R.string.secret_save_failed), Toast.LENGTH_LONG)
            }
        }.start()
    }

    private fun load() {
        val file = picture()
        val metrics = resources.displayMetrics
        val screen = max(metrics.widthPixels, metrics.heightPixels)
        if (!file.exists()) {
            binding.secretImage.setImageDrawable(null)
            binding.secretHint.isVisible = true
            return
        }
        Thread {
            val bitmap = try {
                decode(file, screen)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
            activity?.runOnUiThread {
                val b = _binding ?: return@runOnUiThread
                b.secretImage.setImageBitmap(bitmap)
                b.secretHint.isVisible = bitmap == null
            }
        }.start()
    }

    companion object {
        private const val FILE_NAME = "secret_wallpaper"
        private const val CHOOSE = 1
        private const val REMOVE = 2

        // Halves the picture while it still covers the screen when cropped, to save memory
        private fun sampleSize(width: Int, height: Int, screen: Int): Int {
            var sample = 1
            while (min(width, height) / (sample * 2) >= screen) sample *= 2
            return sample
        }

        private fun decode(file: File, screen: Int): Bitmap? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // ImageDecoder also turns camera photos the right way up
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height, screen))
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, screen) }
            return BitmapFactory.decodeFile(file.path, options)
        }
    }
}
