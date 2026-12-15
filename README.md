# # MurineRedux

## About

**MurineRedux** is a hardened, minimal FOSS Android launcher forked from AOSP's `Launcher3` (via [yuchuangu85/Launcher3](https://github.com/yuchuangu85/Launcher3) and [alesimula/Murine-launcher](https://github.com/alesimula/Murine-launcher)), tailored for GrapheneOS.

Rather than bolting flashy "launcher-only" security features onto the home screen, MurineRedux keeps the launcher lightweight, offline, and close to AOSP while letting GrapheneOS enforce OS-level protections (Storage Scopes, Contact Scopes, Secure Paste, per-app network/sensor toggles, exploit mitigations, and duress PIN / auto-reboot).

## Defaults & Design Principles

- **Clean home screen by default:** First-screen widgets, Smartspace, persistent search bars (QSB), Lens shortcuts, and search history are disabled out of the box (`WIDGET_ON_FIRST_SCREEN = false`, `SMARTSPACE_MODE = SmartspaceMode.DISABLED`, `QSB_SHOW_SEARCH_BAR = false`, `QSB_SHOW_LENS = false`, `QSB_HISTORY_SIZE = 0`).
- **Minimal attack surface:** No background telemetry, no embedded `WebView`, no native libraries, and no automatic backup or cloud extraction.
- **Stock profile & Private Space support:** Preserves standard Android user profiles, work profiles, and Private Space (with bottom-of-drawer lock/unlock controls) without cluttering the home screen.

## Security Hardening Changes

### 1. IPC Surface Lockdown, Backup Disabling & Permission Trimming
- **Manifest export lockdown:** Set `android:exported="false"` across non-home `<activity>`, `<receiver>`, `<service>`, and `<provider>` declarations across all manifest sets—including overriding transitive `androidx.profileinstaller.ProfileInstallReceiver` with `tools:replace="android:exported"`. Only `com.android.launcher3.Launcher` (`CATEGORY_HOME`) and `com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher` (`CATEGORY_SECONDARY_HOME`) remain exported.
- **Custom permissions & fragment allowlist:**
  - Tightened `${applicationId}.permission.READ_SETTINGS` and `WRITE_SETTINGS` from `signatureOrSystem` to `signature`.
  - Removed the `BROWSABLE` deep-link intent filter from `CustomIconShape$ImportActivity`.
  - Enforced an explicit `ALLOWED_FRAGMENTS` allowlist in `SettingsActivity.java` before instantiating `EXTRA_FRAGMENT`.
- **Disabled backup & Seedvault extraction:**
  - Set `android:allowBackup="false"` and removed `LauncherBackupAgent`, `fullBackupOnly`, `backupInForeground`, and `restoreAnyVersion`.
  - Configured `backupscheme.xml` and `data_extraction_rules.xml` to exclude `root`, `file`, `database`, `sharedpref`, and `external` domains from both cloud backup and device transfer.
- **Removed legacy permissions & listeners:**
  - Stripped `INTERNET` and `REQUEST_DELETE_PACKAGES` via `tools:node="remove"` and removed the `NotificationListener` service (`BIND_NOTIFICATION_LISTENER_SERVICE`).
  - Set `NOTIFICATION_DOTS_ENABLED = false` in `build.gradle` and guarded notification-listener hooks in `ModelInitializer.kt`, `Launcher.java`, `SettingsIconsFragment.kt`, `SettingsGlanceFragment.kt`, and `NowPlayingProvider.kt`.
  - Guarded `getUninstallTarget` in `SecondaryDropTarget.java` on `REQUEST_DELETE_PACKAGES` so uninstall targets and shortcuts stay hidden when the permission is absent.

### 2. Profile, Private Space & Secondary Display Isolation
- **No cross-profile SQLite caching:** Added `shouldPersistToDb`, `removeIconsForUser`, and `purgeNonPersistedUsersFromDb` in `BaseIconCache.kt` and updated `IconCacheUpdateHandler.kt` to skip non-persisted profiles. `IconCache.java` persists only `Process.myUserHandle()`—keeping Work Profile and Private Space icons and labels in memory via `LauncherApps`, skipping bulk SQLite lookups for non-primary users, and scrubbing legacy non-primary rows from `app_icons.db` at startup.
- **Immediate eviction on lock / quiet mode:** Evicts cached icons and labels for locked or quiet profiles in `UserLockStateChangedTask.java` and `PackageUpdatedTask.java` while preserving `PrivateProfileManager` drawer controls. `DefaultAppSearchAlgorithm.java` filters out Private Space apps whenever quiet mode is enabled or `!userManager.isUserUnlocked(user)`.
- **Secondary display isolation:** `PinnedAppsAdapter.java` prevents Private Space apps from being pinned to, restored into, or offered pin shortcuts for `pinned_apps`. Phone-mode `launcher.db` and app search remain separate from secondary-display pinned state.

### 3. Memory, Rendering, `FLAG_SECURE` & Supply-Chain Hardening
- **Trimmed third-party dependencies:** Removed `com.github.alesimula.Recovery:recovery:1.0.7` and `com.github.alesimula:murine-aircompressor:2.0.16` along with their crash-recovery and archive-backup hooks (`LauncherApplication.java`, `SettingsMiscFragment.kt`, `murine_prefs_misc.xml`, `BackupHelper.kt`, `RestartPreference.kt`).
- **Gradle SHA-256 verification:** Pinned SHA-256 checksums for resolved dependencies—including JitPack `android-framework-stubs` JARs and `murine-sdp`—in `verification-metadata.xml`.
- **JVM/ART-only runtime:** Verified no `WebView` usages, no `System.loadLibrary` calls, and no bundled native `.so` libraries in build outputs.
- **Selective `FLAG_SECURE`:** Applied `WindowManager.LayoutParams.FLAG_SECURE` in `SecondaryDisplayLauncher.java` (`onCreate`) and `SettingsHiddenAppsFragment.kt` (set in `onStart`, cleared in `onDestroy` so Recents thumbnails captured during `onPause` remain blanked).

## Verification

- **Build & dependency integrity:** `assembleAospWithoutQuickstepDebug` builds with `verification-metadata.xml` enforced, outputting `Murine-Redux-aosp-withoutQuickstep-debug.apk`.
- **Merged manifest (`AndroidManifest.xml`):**
  - `android:label="@string/derived_app_name"` resolves to `MurineRedux`.
  - `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, `android:fullBackupContent="@xml/backupscheme"`, and no `backupAgent`.
  - `INTERNET`, `REQUEST_DELETE_PACKAGES`, and `BIND_NOTIFICATION_LISTENER_SERVICE` / `NotificationListener` are absent.
  - Only `com.android.launcher3.Launcher` and `com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher` have `android:exported="true"`.
- **Native libraries:** `merged_jni_libs/.../out/` contains no `.so` files.

## Compatibility

MurineRedux currently supports Android 8 and above.

Blur effects are supported on Android 12 and above. Some ROMs hide or disable window-level blurs; if needed, look for an **Allow window-level blurs** toggle in Display Options or Developer Options.
## Screenshots



## Building

Last tested on:

 - Android Studio: Rabbit 3 (2026.12.14)


## Credits

- alesimula - Murine Launcher - https://github.com/alesimula/Murine-launcher
- [Preview art by Miikrowelle](https://miikrowelle.straw.page)
- [Contains some icons from Lets Icons by sadik sajid](https://www.figma.com/community/plugin/1551156216287797438)
