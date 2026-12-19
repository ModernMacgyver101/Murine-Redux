# # MurineRedux

**MurineRedux** is a hardened, minimal FOSS Android launcher forked from AOSP's `Launcher3` (via [yuchuangu85/Launcher3](https://github.com/yuchuangu85/Launcher3) and [alesimula/Murine-launcher](https://github.com/alesimula/Murine-launcher)), tailored for GrapheneOS.

Rather than bolting flashy "launcher-only" security features onto the home screen, MurineRedux keeps the launcher lightweight, offline, and close to AOSP while letting GrapheneOS enforce OS-level protections (Storage Scopes, Contact Scopes, Secure Paste, per-app network/sensor toggles, exploit mitigations, and duress PIN / auto-reboot).

## Defaults & Design Principles

- **Clean home screen by default:** First-screen widgets, Smartspace, persistent search bars (QSB), Lens shortcuts, and search history are disabled out of the box (`WIDGET_ON_FIRST_SCREEN = false`, `SMARTSPACE_MODE = SmartspaceMode.DISABLED`, `QSB_SHOW_SEARCH_BAR = false`, `QSB_SHOW_LENS = false`, `QSB_HISTORY_SIZE = 0`).
- **Minimal attack surface:** No background telemetry, no embedded `WebView`, no native libraries, and no automatic backup or cloud extraction.
- **Stock profile & Private Space support:** Preserves standard Android user profiles, work profiles, and Private Space (with bottom-of-drawer lock/unlock controls) without cluttering the home screen.

## Features & Hardening

### 1. IPC Surface Lockdown, Backup Disabling & Permission Trimming
- **Manifest export lockdown:** Set `android:exported="false"` across non-home `<activity>`, `<receiver>`, `<service>`, and `<provider>` declarations across all manifest sets—including overriding transitive `androidx.profileinstaller.ProfileInstallReceiver` with `tools:replace="android:exported"`. Only `com.android.launcher3.Launcher` (`CATEGORY_HOME`) remains exported.
- **Custom permissions & fragment allowlist:**
  - Tightened `${applicationId}.permission.READ_SETTINGS` and `WRITE_SETTINGS` from `signatureOrSystem` to `signature`.
  - Removed the `BROWSABLE` deep-link intent filter from `CustomIconShape$ImportActivity`.
  - Enforced an explicit `ALLOWED_FRAGMENTS` allowlist in `SettingsActivity.java` before instantiating `EXTRA_FRAGMENT`.
- **Disabled backup & Seedvault extraction:**
  - Set `android:allowBackup="false"` and removed `LauncherBackupAgent`, `fullBackupOnly`, `backupInForeground`, and `restoreAnyVersion`.
  - Configured `backupscheme.xml` and `data_extraction_rules.xml` to exclude `root`, `file`, `database`, `sharedpref`, and `external` domains from both cloud backup and device transfer.
- **Removed legacy permissions, listeners & `AccessibilityService`:**
  - Stripped `INTERNET` and `REQUEST_DELETE_PACKAGES` via `tools:node="remove"`, removed the `NotificationListener` service (`BIND_NOTIFICATION_LISTENER_SERVICE`), and removed `MurineAccessibilityService` (`BIND_ACCESSIBILITY_SERVICE`) from `AndroidManifest-common.xml` and `MurineAccessibilityService.kt` (along with accessibility hooks in `SettingsHomeFragment.kt`, `WorkspaceTouchListener.java`, and `LauncherPrefs.kt`).
  - Set `NOTIFICATION_DOTS_ENABLED = false` in `build.gradle`, guarded notification-listener hooks in `ModelInitializer.kt`, `Launcher.java`, `SettingsIconsFragment.kt`, `SettingsGlanceFragment.kt`, and `NowPlayingProvider.kt`, and guarded `getUninstallTarget` in `SecondaryDropTarget.java` on `REQUEST_DELETE_PACKAGES`.

### 2. Profile, Private Space & Drawer Organization
- **No cross-profile SQLite caching:** `BaseIconCache.kt`, `IconCacheUpdateHandler.kt`, and `IconCache.java` persist only `Process.myUserHandle()` to `app_icons.db` (scrubbing legacy non-primary rows at startup), keeping Work Profile and Private Space icons/labels in memory via `LauncherApps`.
- **Immediate eviction & search isolation:** `UserLockStateChangedTask.java` and `PackageUpdatedTask.java` immediately evict cached icons/labels for locked or quiet profiles while keeping `PrivateProfileManager` drawer controls intact. `DefaultAppSearchAlgorithm.java` filters out Private Space apps when quiet mode is active or `!userManager.isUserUnlocked(user)`.
- **Profile-isolated drawer folders & Free arrangement:** `DrawerFolderStore.kt`, `DrawerFolderModels.kt`, `DrawerFolderStyle.kt`, `DrawerFolderIconDrawable.kt`, `DrawerFolderDialog.kt`, and `DrawerFolderDragTarget.kt` store per-profile folders and Free arrangement orders under `files/drawer_folders/profile_<serial>` (`profile_<serial>.json` for Personal/Work; `AndroidKeyStore` AES-256-GCM `profile_<serial>.enc` with `murine_private_drawer_folders_aes_v2`, `setUnlockedDeviceRequired(true)` on API 28+, GCM AAD `profile_<serial>`, and `AtomicFile` for Private Space), evict Private Space folder metadata on lock/quiet mode, prune removed packages/components on uninstall/update (`PackageUpdatedTask.java`), set `FLAG_SECURE` and IME/autofill privacy flags on folder dialogs/inputs, support dragging folders to the Home screen (`Workspace.java`, excluding Private Space), and dynamically toggle `FLAG_SECURE` on `Launcher` when `ALL_APPS` is active and Private Space is unlocked (`Launcher.java`, `PrivateProfileManager.java`, `ActivityAllAppsContainerView.java`).

### 3. Memory, Rendering & Supply-Chain Hardening
- **Trimmed third-party dependencies:** Removed `com.github.alesimula.Recovery:recovery:1.0.7` and `com.github.alesimula:murine-aircompressor:2.0.16` along with their crash-recovery and archive-backup hooks (`LauncherApplication.java`, `SettingsMiscFragment.kt`, `murine_prefs_misc.xml`, `BackupHelper.kt`, `RestartPreference.kt`).
- **Gradle SHA-256 verification:** Pinned SHA-256 checksums for resolved dependencies—including JitPack `android-framework-stubs` JARs and `murine-sdp`—in `verification-metadata.xml`.
- **JVM/ART-only runtime:** Verified zero `WebView` usages, zero `System.loadLibrary` calls, and zero native `.so` binaries in build outputs.

## Verification

- **Debug & R8 Release builds:** Both `assembleAospWithoutQuickstepDebug` and `assembleAospWithoutQuickstepRelease` (with R8 minification, resource shrinking, `proguard.pro` rules, and `seeds.txt` verification) succeed cleanly.
- **Merged manifest (`AndroidManifest.xml`):**
  - `android:label="@string/derived_app_name"` resolves to `MurineRedux`.
  - `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, `android:fullBackupContent="@xml/backupscheme"`, and no `backupAgent`.
  - No external storage permissions, `INTERNET`, `REQUEST_DELETE_PACKAGES`, `BIND_NOTIFICATION_LISTENER_SERVICE`, or `BIND_ACCESSIBILITY_SERVICE`.
  - Only `com.android.launcher3.Launcher` (`CATEGORY_HOME`) has `android:exported="true"`.
- **Native libraries:** `merged_jni_libs/.../out/` contains no `.so` files.

  
## Screenshots



## Building

Last tested on:

 - Android Studio: Rabbit 3 (2026.12.14)


## Credits

- alesimula - Murine Launcher - https://github.com/alesimula/Murine-launcher
- [Preview art by Miikrowelle](https://miikrowelle.straw.page)
- [Contains some icons from Lets Icons by sadik sajid](https://www.figma.com/community/plugin/1551156216287797438)
