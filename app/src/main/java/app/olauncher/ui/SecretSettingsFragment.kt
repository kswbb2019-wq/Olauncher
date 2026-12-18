package app.olauncher.ui

import android.app.TimePickerDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.text.format.DateFormat
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.data.SecretPicture
import app.olauncher.data.SecretPin
import app.olauncher.data.SecretSchedule
import app.olauncher.databinding.FragmentSecretSettingsBinding
import app.olauncher.helper.SecretPictures
import app.olauncher.helper.createDialog
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import java.util.Locale
import kotlin.math.roundToInt

/** Pictures of the secret page: add, order, fit and time each, how they change, and the password. */
class SecretSettingsFragment : BaseFragment() {

    private val viewModel: MainViewModel by activityViewModels()
    private lateinit var prefs: Prefs
    private var pictures = mutableListOf<SecretPicture>()
    private val thumbnails = HashMap<String, Bitmap>()

    private var _binding: FragmentSecretSettingsBinding? = null
    private val binding get() = _binding!!

    private val pickImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        viewModel.isSecretPickerOpen = false
        val context = context ?: return@registerForActivityResult
        if (uris.isEmpty() || !viewModel.isSecretUnlocked) return@registerForActivityResult
        SecretPictures.add(context, uris) { ids ->
            if (ids.size < uris.size) context.showToast(context.getString(R.string.secret_save_failed), Toast.LENGTH_LONG)
            if (ids.isEmpty() || _binding == null) return@add
            pictures.addAll(ids.map { SecretPicture(it) })
            saveAndShow()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSecretSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Brought back after the app was closed while the picker was open: password first
        if (!viewModel.isSecretUnlocked) {
            view.isInvisible = true
            view.post { if (isAdded) findNavController().popBackStack() }
            return
        }
        prefs = Prefs(requireContext())
        pictures = SecretPictures.list(requireContext(), prefs).toMutableList()
        binding.secretChange.setOnClickListener { chooseChange() }
        binding.secretTransition.setOnClickListener { chooseTransition() }
        binding.secretPassword.setOnClickListener { changePassword() }
        binding.secretAdd.setOnClickListener { addPictures() }
        populate()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // MainActivity leaves this screen open while the picker is in front (see backToHomeScreen)
    private fun addPictures() {
        viewModel.isSecretPickerOpen = true
        try {
            pickImages.launch("image/*")
        } catch (e: Exception) {
            viewModel.isSecretPickerOpen = false
            e.printStackTrace()
        }
    }

    private fun chooseChange() {
        val names = resources.getStringArray(R.array.secret_changes)
        menu(binding.secretChange, names) { choice ->
            prefs.secretChange = choice
            populate()
        }
    }

    private fun chooseTransition() {
        val names = resources.getStringArray(R.array.secret_transitions)
        menu(binding.secretTransition, names) { choice ->
            prefs.secretTransition = choice
            populate()
        }
    }

    // New password twice on the number pad, then saved
    private fun changePassword() {
        lateinit var pad: PinPadView
        val dialog = requireContext().createDialog(R.string.secret_password, R.string.close, content = { parent ->
            PinPadView(parent.context).apply {
                setPadding(0, 16.dpToPx(), 0, 0)
                pad = this
            }
        })
        var first: String? = null
        pad.title = getString(R.string.secret_pin_new)
        pad.onEnter = { pin ->
            val context = pad.context
            when {
                !SecretPin.isValid(pin) -> pad.reject(context.getString(R.string.secret_pin_length))
                first == null -> {
                    first = pin
                    pad.clear()
                    pad.title = context.getString(R.string.secret_pin_repeat)
                }

                pin != first -> {
                    first = null
                    pad.reject(context.getString(R.string.secret_pin_mismatch))
                }

                else -> {
                    prefs.secretPin = SecretPin.encode(pin)
                    context.showToast(context.getString(R.string.secret_pin_changed))
                    dialog.dismiss()
                }
            }
        }
        dialog.showRespectingStatusBar()
    }

    private fun menu(anchor: View, names: Array<String>, chosen: (Int) -> Unit) {
        PopupMenu(requireContext(), anchor).apply {
            names.forEachIndexed { i, name -> menu.add(0, i, i, name) }
            setOnMenuItemClickListener {
                chosen(it.itemId)
                true
            }
        }.show()
    }

    private fun saveAndShow() {
        SecretPictures.save(prefs, pictures)
        populate()
    }

    private fun populate() {
        val changes = resources.getStringArray(R.array.secret_changes)
        val transitions = resources.getStringArray(R.array.secret_transitions)
        binding.secretChange.text = changes[prefs.secretChange.coerceIn(0, changes.size - 1)]
        binding.secretTransition.text = transitions[prefs.secretTransition.coerceIn(0, transitions.size - 1)]
        binding.secretEmpty.isVisible = pictures.isEmpty()
        val byTime = prefs.secretChange == SecretSchedule.BY_TIME
        val starts = SecretSchedule.startMinutes(pictures)
        binding.secretList.removeAllViews()
        pictures.forEachIndexed { i, picture -> binding.secretList.addView(row(i, picture, if (byTime) starts[i] else null)) }
    }

    // Thumbnail as it looks on the screen, then fit, start time, up, down and remove
    private fun row(index: Int, picture: SecretPicture, start: Int?): View {
        val context = requireContext()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8.dpToPx(), 8.dpToPx(), 0, 8.dpToPx())
        }
        // Same shape as the screen
        val metrics = resources.displayMetrics
        val thumbWidth = 128.dpToPx()
        val thumbHeight = (thumbWidth.toFloat() * metrics.heightPixels / metrics.widthPixels).roundToInt()
        val thumb = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(thumbWidth, thumbHeight)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(thumb)
        loadThumbnail(thumb, picture, thumbWidth, thumbHeight)

        val fits = resources.getStringArray(R.array.secret_fits)
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(8.dpToPx(), 0, 0, 0)
        }
        val fit = button(fits[picture.fit.coerceIn(0, fits.size - 1)]) { anchor ->
            menu(anchor, fits) { choice ->
                pictures[index] = picture.copy(fit = choice)
                saveAndShow()
            }
        }
        texts.addView(fit)
        if (start != null) {
            texts.addView(button(getString(R.string.secret_from, time(start))) {
                TimePickerDialog(context, { _, hour, minute ->
                    pictures[index] = picture.copy(startMinute = hour * 60 + minute)
                    saveAndShow()
                }, start / 60, start % 60, DateFormat.is24HourFormat(context)).show()
            })
        }
        row.addView(texts)

        row.addView(button("↑", getString(R.string.secret_move_up), enabled = index > 0) { move(index, index - 1) })
        row.addView(button("↓", getString(R.string.secret_move_down), enabled = index < pictures.size - 1) { move(index, index + 1) })
        row.addView(button("✕", getString(R.string.secret_remove)) {
            pictures.removeAt(index)
            SecretPictures.remove(context, picture.id)
            saveAndShow()
        })
        return row
    }

    private fun button(text: String, description: String? = null, enabled: Boolean = true, onClick: (View) -> Unit) =
        TextView(requireContext()).apply {
            setTextAppearance(R.style.TextSmallBold)
            this.text = text
            contentDescription = description
            setPadding(12.dpToPx(), 8.dpToPx(), 12.dpToPx(), 8.dpToPx())
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.3f
            setOnClickListener { onClick(it) }
        }

    private fun move(from: Int, to: Int) {
        if (to !in pictures.indices) return
        pictures.add(to, pictures.removeAt(from))
        saveAndShow()
    }

    private fun time(minute: Int) = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

    // Decodes small on the worker, then draws it like the secret page does, fill included
    private fun loadThumbnail(view: ImageView, picture: SecretPicture, w: Int, h: Int) {
        val key = "${picture.id}/${picture.fit}"
        thumbnails[key]?.let { return view.setImageBitmap(it) }
        val file = SecretPictures.file(requireContext(), picture.id)
        SecretPictures.worker.execute {
            val frame = try {
                SecretPictures.decode(file, picture.fit, w, h)
            } catch (e: Throwable) {
                e.printStackTrace()
                null
            }
            activity?.runOnUiThread {
                if (_binding == null || frame == null) return@runOnUiThread
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                SecretWallpaperView.drawFrame(Canvas(bitmap), w, h, frame)
                thumbnails[key] = bitmap
                view.setImageBitmap(bitmap)
            }
        }
    }
}
