package app.olauncher.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import app.olauncher.databinding.FragmentSecretBinding
import app.olauncher.helper.SecretPictures
import java.util.Calendar

/**
 * Secret page, one swipe further left than the widget screen. Shows your own pictures, changing
 * every so often or by the time of day. Long-press for its settings, swipe left to go back.
 * Asks for the password each time it is opened from the widget screen.
 */
class SecretFragment : BaseFragment() {

    private val viewModel: MainViewModel by activityViewModels()
    private lateinit var prefs: Prefs
    private var pictures: List<SecretPicture> = emptyList()
    private var shown: SecretPicture? = null
    private var loading = 0
    private val tick = Runnable { update(animate = true) }

    private var _binding: FragmentSecretBinding? = null
    private val binding get() = _binding!!

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // New visit from the widget screen; coming back from the settings keeps this fragment
        if (savedInstanceState == null) viewModel.isSecretUnlocked = false
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSecretBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        binding.secretRoot.onSwipeLeft = { findNavController().popBackStack() }
        binding.secretWallpaper.setOnLongClickListener {
            if (findNavController().currentDestination?.id == R.id.secretFragment)
                findNavController().navigate(R.id.action_secretFragment_to_secretSettingsFragment)
            true
        }
        binding.secretPin.title = getString(R.string.secret_pin_enter)
        binding.secretPin.autoLength = SecretPin.length(prefs.secretPin)
        binding.secretPin.onEnter = { pin ->
            if (SecretPin.matches(prefs.secretPin, pin)) unlock()
            else binding.secretPin.reject(getString(R.string.secret_pin_wrong))
        }
        showLock()
    }

    private fun showLock() {
        val locked = !viewModel.isSecretUnlocked
        binding.secretLock.isVisible = locked
        binding.secretWallpaper.isInvisible = locked
        if (locked) binding.secretHint.isVisible = false
    }

    private fun unlock() {
        viewModel.isSecretUnlocked = true
        binding.secretPin.clear()
        showLock()
        update(animate = false)
    }

    override fun onResume() {
        super.onResume()
        pictures = SecretPictures.list(requireContext(), prefs)
        shown = null
        update(animate = false)
    }

    override fun onPause() {
        _binding?.secretWallpaper?.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // Shows the picture due now and plans the next look at the clock
    private fun update(animate: Boolean) {
        val view = _binding?.secretWallpaper ?: return
        view.removeCallbacks(tick)
        if (!viewModel.isSecretUnlocked) return
        val change = prefs.secretChange
        val now = System.currentTimeMillis()
        val clock = Calendar.getInstance()
        val index = SecretSchedule.indexAt(
            pictures, change, now, clock.get(Calendar.HOUR_OF_DAY) * 60 + clock.get(Calendar.MINUTE)
        )
        binding.secretHint.isVisible = index < 0
        if (index < 0) {
            shown = null
            view.show(null, SecretSchedule.TRANSITION_NONE)
            return
        }
        if (pictures.size > 1) view.postDelayed(tick, SecretSchedule.delayToNext(change, now) + 50)
        val picture = pictures[index]
        if (picture == shown) return
        shown = picture
        val generation = ++loading
        val metrics = resources.displayMetrics
        val w = view.width.takeIf { it > 0 } ?: metrics.widthPixels
        val h = view.height.takeIf { it > 0 } ?: metrics.heightPixels
        val file = SecretPictures.file(requireContext(), picture.id)
        SecretPictures.worker.execute {
            val frame = try {
                SecretPictures.decode(file, picture.fit, w, h)
            } catch (e: Throwable) {
                e.printStackTrace()
                null
            }
            activity?.runOnUiThread {
                val target = _binding?.secretWallpaper ?: return@runOnUiThread
                if (generation != loading) return@runOnUiThread
                target.show(frame, if (animate) prefs.secretTransition else SecretSchedule.TRANSITION_NONE)
            }
        }
    }
}
