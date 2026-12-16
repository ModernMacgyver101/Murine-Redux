package app.murinelauncher.settings

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.content.res.AppCompatResources
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import app.murinelauncher.dockermode.DesktopPermissionsDialog
import app.murinelauncher.dockermode.DockerWallpaperStore
import app.murinelauncher.receiver.ScreenOffAdminReceiver
import app.murinelauncher.widget.radio.RadioGroupPreference
import app.murinelauncher.widget.smartspace.SmartspaceMode
import app.murinelauncher.settings.common.AbstractSettingsFragment
import com.android.launcher3.Flags
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.SessionCommitReceiver
import com.android.launcher3.Utilities
import com.android.launcher3.states.RotationHelper
import com.android.launcher3.util.DisplayController
import com.android.launcher3.util.Executors

public final class SettingsHomeFragment: AbstractSettingsFragment() {

    companion object {
        const val FIXED_LANDSCAPE_MODE: String = "pref_fixed_landscape_mode"
        const val GRID_SIZE_WIDTH: String = "pref_grid_size_width"
        const val GRID_SIZE_HEIGHT: String = "pref_grid_size_height"
        const val LOCK_HOME_SCREEN: String = "pref_lock_home_screen"
        const val DOUBLE_TAP_TO_SLEEP: String = "pref_double_tap_to_sleep"
        const val SWIPE_DOWN_NOTIFICATIONS: String = "pref_swipe_down_notifications"
        const val SMARTSPACE_MODE: String = "pref_smartspace_mode"
        const val DOCKER_MODE_ENABLED: String = "pref_docker_mode_enabled"
        const val DOCKER_AUTO_LAUNCH: String = "pref_docker_auto_launch"
        const val DOCKER_PERMISSIONS: String = "pref_docker_permissions"
        const val DOCKER_WALLPAPER_PICK: String = "pref_docker_wallpaper_pick"
        const val DOCKER_WALLPAPER_RESET: String = "pref_docker_wallpaper_reset"
        const val DOCKER_WALLPAPER_DIM: String = "pref_docker_wallpaper_dim"
        const val DOCKER_WALLPAPER_TINT: String = "pref_docker_wallpaper_tint"
        const val DOCKER_DESKTOP_COLUMNS: String = "pref_docker_desktop_columns"
        private const val REQUEST_DEVICE_ADMIN = 1001
    }

    private val pickDesktopWallpaperLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val uri = result.data?.data ?: return@registerForActivityResult
        val activity = activity ?: return@registerForActivityResult
        val appCtx = activity.applicationContext
        val stream = try {
            DockerWallpaperStore.openInputStreamFromCaller(activity, uri)
        } catch (_: Throwable) {
            null
        }
        if (stream == null) {
            Toast.makeText(activity, R.string.docker_wallpaper_failed_toast, Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        Executors.UI_HELPER_EXECUTOR.execute {
            val ok = try {
                DockerWallpaperStore.importFromStream(appCtx, stream)
                true
            } catch (_: Throwable) {
                false
            }
            Executors.MAIN_EXECUTOR.execute {
                if (!isAdded) return@execute
                refreshDockerWallpaperPrefs()
                Toast.makeText(
                    requireContext(),
                    if (ok) R.string.docker_wallpaper_saved_toast else R.string.docker_wallpaper_failed_toast,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    override fun getPreferenceScreenResId() = R.xml.murine_prefs_home

    override fun getPreferenceTitle(): Int? = R.string.pref_category_home_title

    private fun refreshDockerWallpaperPrefs(dockerModeEnabled: Boolean? = null) {
        val ctx = context ?: return
        val enabled = dockerModeEnabled
            ?: app.murinelauncher.dockermode.DockerDisplayController.isDockerModeEnabled(ctx)
        val hasCustom = DockerWallpaperStore.hasCustomWallpaper(ctx)
        findPreference<Preference>(DOCKER_WALLPAPER_PICK)?.summary = getString(
            if (hasCustom) {
                R.string.pref_docker_wallpaper_pick_summary_custom
            } else {
                R.string.pref_docker_wallpaper_pick_summary_default
            },
        )
        findPreference<Preference>(DOCKER_WALLPAPER_RESET)?.isEnabled = enabled && hasCustom
    }

    override fun initPreference(preference: Preference, info: DisplayController.Info): Boolean {
        var isTablet = InvariantDeviceProfile.INSTANCE.get(requireContext()).deviceType == InvariantDeviceProfile.TYPE_TABLET;
        when (preference.key) {
            RotationHelper.ALLOW_ROTATION_PREFERENCE_KEY -> {
                if (Flags.oneGridSpecs()) {
                    return false
                }
                if (info.isTablet(info.realBounds)) {
                    // Launcher supports rotation by default. No need to show this setting.
                    return false
                }
                // Initialize the UI once
                preference.setDefaultValue(RotationHelper.getAllowRotationDefaultValue(info))
                return true
            }
            FIXED_LANDSCAPE_MODE -> {
                if (!Flags.oneGridSpecs() // adding this condition until fixing b/378972567
                    || (InvariantDeviceProfile.INSTANCE.get(getContext()).deviceType
                            == InvariantDeviceProfile.TYPE_MULTI_DISPLAY) || (InvariantDeviceProfile.INSTANCE.get(
                        getContext()
                    ).deviceType
                            == InvariantDeviceProfile.TYPE_TABLET)
                ) {
                    return false
                }
                // When the setting changes rotate the screen accordingly to showcase the result
                // of the setting
                preference.setOnPreferenceChangeListener(
                    Preference.OnPreferenceChangeListener { pref: Preference?, newValue: Any? ->
                        requireActivity().setRequestedOrientation(
                            if (newValue as Boolean)
                                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                            else
                                ActivityInfo.SCREEN_ORIENTATION_USER
                        )
                        true
                    }
                )
                return !info.isTablet(info.realBounds)
            }
            GRID_SIZE_WIDTH -> {
                preference.setDefaultValue(LauncherPrefs.defaultGridWidth(isTablet))
                return true
            }
            GRID_SIZE_HEIGHT -> {
                preference.setDefaultValue(LauncherPrefs.defaultGridHeight(isTablet))
                return true
            }
            DOUBLE_TAP_TO_SLEEP -> {
                if (Utilities.ATLEAST_P) {
                    // AccessibilityService removed for minimal attack surface on GrapheneOS/Android 9+.
                    return false
                }
                preference.setOnPreferenceChangeListener { _, newValue ->
                    if (newValue as Boolean) {
                        val dpm = requireContext().getSystemService(DevicePolicyManager::class.java)
                        val admin = ComponentName(requireContext(), ScreenOffAdminReceiver::class.java)
                        if (dpm != null && !dpm.isAdminActive(admin)) {
                            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                            }
                            startActivityForResult(intent, REQUEST_DEVICE_ADMIN)
                            return@setOnPreferenceChangeListener false
                        }
                    }
                    true
                }
                return true
            }
            LOCK_HOME_SCREEN -> {
                val addIcon = findPreference<Preference>(SessionCommitReceiver.ADD_ICON_PREFERENCE_KEY)
                addIcon?.isEnabled = !(preference as SwitchPreferenceCompat).isChecked
                preference.setOnPreferenceChangeListener { _, newValue ->
                    addIcon?.isEnabled = !(newValue as Boolean)
                    true
                }
                return true
            }
            SWIPE_DOWN_NOTIFICATIONS -> return true
            DOCKER_MODE_ENABLED -> {
                preference.setOnPreferenceChangeListener { _, newValue ->
                    val enabled = newValue as Boolean
                    app.murinelauncher.dockermode.DockerDisplayController
                        .setDockerModeEnabled(requireContext(), enabled)
                    refreshDockerWallpaperPrefs(dockerModeEnabled = enabled)
                    true
                }
                return true
            }
            DOCKER_AUTO_LAUNCH -> {
                preference.setOnPreferenceChangeListener { _, newValue ->
                    val enabled = newValue as Boolean
                    if (enabled && app.murinelauncher.dockermode.DockerDisplayController
                            .isDockerModeEnabled(requireContext())
                    ) {
                        app.murinelauncher.dockermode.DockerDisplayController
                            .launchOnExistingExternalDisplaysIfEnabled(requireContext(), forceEnabled = true)
                    }
                    true
                }
                return true
            }
            DOCKER_PERMISSIONS -> {
                preference.setOnPreferenceClickListener {
                    activity?.let { act -> DesktopPermissionsDialog.show(act) }
                    true
                }
                return true
            }
            DOCKER_WALLPAPER_PICK -> {
                val hasCustom = DockerWallpaperStore.hasCustomWallpaper(requireContext())
                preference.summary = getString(
                    if (hasCustom) {
                        R.string.pref_docker_wallpaper_pick_summary_custom
                    } else {
                        R.string.pref_docker_wallpaper_pick_summary_default
                    },
                )
                preference.setOnPreferenceClickListener {
                    val primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                            type = "image/*"
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    } else {
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    try {
                        pickDesktopWallpaperLauncher.launch(primary)
                    } catch (_: Throwable) {
                        val fallback = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        try {
                            pickDesktopWallpaperLauncher.launch(fallback)
                        } catch (_: Throwable) {
                            Toast.makeText(
                                requireContext(),
                                R.string.docker_wallpaper_failed_toast,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                    true
                }
                return true
            }
            DOCKER_WALLPAPER_RESET -> {
                val ctx = requireContext()
                preference.isEnabled =
                    app.murinelauncher.dockermode.DockerDisplayController.isDockerModeEnabled(ctx)
                        && DockerWallpaperStore.hasCustomWallpaper(ctx)
                preference.setOnPreferenceClickListener {
                    DockerWallpaperStore.clearWallpaper(requireContext())
                    refreshDockerWallpaperPrefs()
                    Toast.makeText(
                        requireContext(),
                        R.string.docker_wallpaper_saved_toast,
                        Toast.LENGTH_SHORT,
                    ).show()
                    true
                }
                return true
            }
            DOCKER_WALLPAPER_DIM, DOCKER_DESKTOP_COLUMNS -> {
                preference.setOnPreferenceChangeListener { _, _ ->
                    DockerWallpaperStore.notifyChanged()
                    true
                }
                return true
            }
            SMARTSPACE_MODE -> {
                preference as RadioGroupPreference
                preference.asEnum(SmartspaceMode::class.java).apply {
                    setDefaultValue(LauncherPrefs.SMARTSPACE_MODE.defaultValue)
                    setTextProvider { c, mode -> mode.getDisplayName(c) }
                    setIconProvider { c, mode -> AppCompatResources.getDrawable(c, mode.iconRes) }
                    setSummaryProvider { c, mode -> mode.getSummary(c) }
                    setVisibleProvider { _, mode -> mode != SmartspaceMode.GOOGLE_SMARTSPACE } // Discontinued
                    setOnPreferenceChangeListener { value ->
                        val ctx = requireContext()
                        val oldMode = LauncherPrefs.SMARTSPACE_MODE.get(ctx)
                        if (value == SmartspaceMode.DISABLED && oldMode != SmartspaceMode.DISABLED)
                            LauncherPrefs.get(ctx).put(LauncherPrefs.PENDING_SMARTSPACE_REMOVAL, true)
                        true
                    }
                }
                return true
            }
            else -> return true
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_DEVICE_ADMIN) {
            val dpm = requireContext().getSystemService(DevicePolicyManager::class.java)
            val admin = ComponentName(requireContext(), ScreenOffAdminReceiver::class.java)
            val granted = dpm?.isAdminActive(admin) == true
            findPreference<SwitchPreferenceCompat>(DOUBLE_TAP_TO_SLEEP)?.isChecked = granted
        }
    }
}