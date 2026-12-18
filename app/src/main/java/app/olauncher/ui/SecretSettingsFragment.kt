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
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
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
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pictures of the secret page: add, order, fit, zoom, move and time each, how they change, and the
 * password. Zoom and position are set on a full-screen editor that shows the picture as the page does.
 */
class SecretSettingsFragment : BaseFragment() {

    private val viewModel: MainViewModel by activityViewModels()
    private lateinit var prefs: Prefs
    private var pictures = mutableListOf<SecretPicture>()
    private val thumbnails = HashMap<String, Bitmap>()
    private var editing = -1
    private var editLoad = 0
    private val editorBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeEditor()
    }

    private var _binding: FragmentSecretSettingsBinding? = null
    private val binding get() = _binding!!

    // Pictures, GIFs and videos; big videos take a moment to copy
    private val pickImages = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        viewModel.isSecretPickerOpen = false
        val context = context ?: return@registerForActivityResult
        if (uris.isEmpty() || !viewModel.isSecretUnlocked) return@registerForActivityResult
        showAdding(true)
        SecretPictures.add(context, uris) { added ->
            showAdding(false)
            if (added.size < uris.size) context.showToast(context.getString(R.string.secret_save_failed), Toast.LENGTH_LONG)
            if (added.isEmpty() || _binding == null) return@add
            pictures.addAll(added)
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
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, editorBack)
        binding.secretEditView.onChange = { showZoom() }
        binding.secretEditReset.setOnClickListener { binding.secretEditView.reset() }
        binding.secretEditCancel.setOnClickListener { closeEditor() }
        binding.secretEditDone.setOnClickListener { saveEditor() }
        populate()
    }

    // Opens the editor on one picture, decoded with room to zoom in sharply
    private fun edit(index: Int) {
        val picture = pictures.getOrNull(index) ?: return
        editing = index
        editorBack.isEnabled = true
        binding.secretEditor.isVisible = true
        binding.secretEditView.frame = null
        val generation = ++editLoad
        val metrics = resources.displayMetrics
        val w = binding.root.width.takeIf { it > 0 } ?: metrics.widthPixels
        val h = binding.root.height.takeIf { it > 0 } ?: metrics.heightPixels
        val file = SecretPictures.file(requireContext(), picture.id)
        SecretPictures.worker.execute {
            val frame = try {
                SecretPictures.decode(file, picture.copy(zoom = max(picture.zoom, 2f)), w, h)
            } catch (e: Throwable) {
                e.printStackTrace()
                null
            }
            activity?.runOnUiThread {
                if (_binding == null || generation != editLoad) return@runOnUiThread
                if (frame == null) return@runOnUiThread closeEditor()
                frame.zoom = picture.zoom
                binding.secretEditView.frame = frame
            }
        }
    }

    private fun saveEditor() {
        val frame = binding.secretEditView.frame
        val index = editing
        if (frame != null && index in pictures.indices) {
            pictures[index] = pictures[index].copy(zoom = frame.zoom, x = frame.x, y = frame.y)
            saveAndShow()
        }
        closeEditor()
    }

    private fun closeEditor() {
        editing = -1
        editLoad++
        editorBack.isEnabled = false
        val binding = _binding ?: return
        binding.secretEditor.isVisible = false
        binding.secretEditView.frame = null
    }

    private fun showZoom() {
        val zoom = binding.secretEditView.frame?.zoom
        binding.secretEditZoom.text = if (zoom == null) "" else String.format(Locale.ROOT, "%d %%", (zoom * 100).roundToInt())
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // MainActivity leaves this screen open while the picker is in front (see backToHomeScreen)
    private fun addPictures() {
        viewModel.isSecretPickerOpen = true
        try {
            pickImages.launch(
                PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageAndVideo).build()
            )
        } catch (e: Exception) {
            viewModel.isSecretPickerOpen = false
            e.printStackTrace()
        }
    }

    private fun showAdding(adding: Boolean) {
        val add = _binding?.secretAdd ?: return
        add.isEnabled = !adding
        add.setText(if (adding) R.string.secret_adding else R.string.secret_add)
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
            contentDescription = getString(R.string.secret_edit)
            setOnClickListener { edit(index) }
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
                // Own zoom and position were set for the old fit
                pictures[index] = picture.copy(fit = choice, zoom = 1f, x = 0f, y = 0f)
                saveAndShow()
            }
        }
        texts.addView(fit)
        texts.addView(button(getString(R.string.secret_edit)) { edit(index) })
        if (picture.kind != SecretSchedule.KIND_STILL) {
            texts.addView(TextView(context).apply {
                setTextAppearance(R.style.TextSmall)
                val kind = getString(if (picture.kind == SecretSchedule.KIND_VIDEO) R.string.secret_kind_video else R.string.secret_kind_gif)
                text = if (picture.lengthMs > 0) "$kind · ${length(picture.lengthMs)}" else kind
                setPadding(12.dpToPx(), 4.dpToPx(), 12.dpToPx(), 4.dpToPx())
            })
            // By the clock each stays until the next start time instead
            if (start == null) texts.addView(button(getString(R.string.secret_hold, holdName(picture))) { anchor ->
                menu(anchor, resources.getStringArray(R.array.secret_holds)) { choice ->
                    val hold = when (choice) {
                        0 -> SecretSchedule.HOLD_CHANGE
                        1 -> SecretSchedule.HOLD_LENGTH
                        else -> choice - 2
                    }
                    pictures[index] = picture.copy(hold = hold)
                    saveAndShow()
                }
            })
        }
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

    private fun holdName(picture: SecretPicture): String {
        val names = resources.getStringArray(R.array.secret_holds)
        return when (picture.hold) {
            SecretSchedule.HOLD_LENGTH -> names[1]
            in SecretSchedule.INTERVALS_SEC.indices -> names[picture.hold + 2]
            else -> names[0]
        }
    }

    private fun length(ms: Long): String {
        val seconds = (ms + 500) / 1000
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }

    private fun time(minute: Int) = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

    // Decodes small on the worker, then draws it like the secret page does, fill included
    private fun loadThumbnail(view: ImageView, picture: SecretPicture, w: Int, h: Int) {
        val key = "${picture.id}/${picture.fit}/${picture.zoom}/${picture.x}/${picture.y}"
        thumbnails[key]?.let { return view.setImageBitmap(it) }
        val file = SecretPictures.file(requireContext(), picture.id)
        SecretPictures.worker.execute {
            val frame = try {
                SecretPictures.decode(file, picture, w, h)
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
