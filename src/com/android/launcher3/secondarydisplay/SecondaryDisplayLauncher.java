/*
 * Copyright (C) 2020 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.secondarydisplay;

import static com.android.launcher3.util.WallpaperThemeManager.setWallpaperDependentTheme;

import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.LauncherApps;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.KeyEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BaseActivity;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.DragSource;
import com.android.launcher3.DropTarget;
import com.android.launcher3.InvariantDeviceProfile;
import com.android.launcher3.LauncherAppState;
import com.android.launcher3.LauncherModel;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.LauncherSettings;
import com.android.launcher3.R;
import com.android.launcher3.allapps.ActivityAllAppsContainerView;
import com.android.launcher3.allapps.AllAppsStore;
import com.android.launcher3.dragndrop.DragController;
import com.android.launcher3.dragndrop.DragOptions;
import com.android.launcher3.dragndrop.DraggableView;
import com.android.launcher3.graphics.DragPreviewProvider;
import com.android.launcher3.icons.FastBitmapDrawable;
import com.android.launcher3.model.BgDataModel;
import com.android.launcher3.model.StringCache;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.ItemInfoWithIcon;
import com.android.launcher3.pm.UserCache;
import com.android.launcher3.popup.PopupContainerWithArrow;
import com.android.launcher3.popup.PopupDataProvider;
import com.android.launcher3.settings.SettingsActivity;
import com.android.launcher3.touch.ItemClickHandler.ItemClickProxy;
import com.android.launcher3.util.ComponentKey;
import com.android.launcher3.util.Executors;
import com.android.launcher3.util.PackageUserKey;
import com.android.launcher3.util.Preconditions;
import com.android.launcher3.views.BaseDragLayer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.murinelauncher.dockermode.ChromeOsLauncherCard;
import app.murinelauncher.dockermode.DesktopCommandPalette;
import app.murinelauncher.dockermode.DesktopDirectoryDialog;
import app.murinelauncher.dockermode.DesktopDirectoryEntry;
import app.murinelauncher.dockermode.DesktopDisplayMetrics;
import app.murinelauncher.dockermode.DesktopFileEntry;
import app.murinelauncher.dockermode.DesktopFolderDialog;
import app.murinelauncher.dockermode.DesktopFolderEntry;
import app.murinelauncher.dockermode.DesktopFreeCanvasView;
import app.murinelauncher.dockermode.DesktopItemStore;
import app.murinelauncher.dockermode.DesktopOverlayService;
import app.murinelauncher.dockermode.DesktopPermissionsDialog;
import app.murinelauncher.dockermode.DesktopSnapBarView;
import app.murinelauncher.dockermode.DesktopWindowManager;
import app.murinelauncher.dockermode.DockerDisplayController;
import app.murinelauncher.dockermode.DockerNotificationRepository;
import app.murinelauncher.dockermode.DockerRichBridge;
import app.murinelauncher.dockermode.DockerShelfStore;
import app.murinelauncher.dockermode.DockerStatusCenterPopup;
import app.murinelauncher.dockermode.DockerWallpaperDialog;
import app.murinelauncher.dockermode.DockerWallpaperStore;
import app.murinelauncher.dockermode.DockerWidgetCanvasView;
import app.murinelauncher.dockermode.DockerWidgetPickerDialog;
import app.murinelauncher.dockermode.DockerWidgetStore;
import app.murinelauncher.drawerfolders.DrawerFolderDialog;
import app.murinelauncher.drawerfolders.DrawerFolderInfo;
import app.murinelauncher.drawerfolders.DrawerFolderStore;

/**
 * Android 17 Desktop Mode launcher for external displays.
 *
 * Features:
 * - Free-arrangement desktop canvas (`DesktopFreeCanvasView`): drag app shortcuts directly out of
 *   the Start Menu and place or move icons anywhere on the desktop screen
 * - Default Linux-style `Home` folder (`user/home/` in shared storage when granted) and directory
 *   shortcuts opening directly in the File Manager application
 * - Windows 11-style top-center Snap Layouts bar (`DesktopSnapBarView`) with Full, Halves, Thirds,
 *   and 4-corner Quarters, plus persistent on-top overlay bar (`DesktopOverlayService`) while apps run
 * - Spotlight Command Palette (`Alt+Space`), Categorized Start Menu (`Ctrl+F`), and Quick Controls (`Alt+S`)
 * - Per-display wallpaper (Photos, Files, System Wallpaper, and built-in presets) and Widgets.
 */
public class SecondaryDisplayLauncher extends BaseActivity
        implements BgDataModel.Callbacks,
        DragController.DragListener,
        DockerWallpaperDialog.HostCallbacks,
        DockerWidgetCanvasView.Callbacks,
        ChromeOsLauncherCard.HostCallbacks,
        DesktopCommandPalette.Callbacks,
        DesktopFolderDialog.Callbacks,
        DesktopFreeCanvasView.Callbacks,
        DesktopSnapBarView.Callbacks,
        DesktopDirectoryDialog.Callbacks,
        DockerStatusCenterPopup.Callbacks {

    private static final int REQUEST_DOCKER_WALLPAPER = 2003;
    private static final int REQUEST_WIDGET_BIND = 2004;
    private static final int REQUEST_WIDGET_CONFIGURE = 2005;
    private static final int REQUEST_PIN_DESKTOP_FILE = 2006;
    private static final int REQUEST_CREATE_DESKTOP_DIR = 2007;
    private static final int REQUEST_RELINK_DESKTOP_DIR = 2008;
    private static final int REQUEST_IMPORT_TO_LOCAL_HOME_DIR = 2009;

    private LauncherModel mModel;
    private SecondaryDragLayer mDragLayer;
    private SecondaryDragController mDragController;
    private ActivityAllAppsContainerView<SecondaryDisplayLauncher> mAppsView;
    private ImageView mWallpaperImage;
    private View mWallpaperScrim;
    private DesktopFreeCanvasView mFreeCanvas;
    private DockerWidgetCanvasView mWidgetCanvas;
    private ChromeOsLauncherCard mLauncherCard;
    private DesktopCommandPalette mCommandPalette;
    private DockerStatusCenterPopup mStatusCenterPopup;
    private DesktopSnapBarView mSnapBar;
    private View mDragGhost;
    private ImageView mDragGhostIcon;
    private TextView mDragGhostLabel;
    private View mContextMenuAnchor;

    private AppWidgetManager mAppWidgetManager;
    private AppWidgetHost mDockerWidgetHost;
    private int mPendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    @Nullable
    private AppWidgetProviderInfo mPendingWidgetInfo;

    private PopupDataProvider mPopupDataProvider;

    private boolean mAppDrawerShown = false;
    private boolean mCommandPaletteShown = false;
    private boolean mStatusCenterShown = false;
    private boolean mSnapBarShown = false;
    private boolean mSnapBarHoverTriggered = false;
    @Nullable
    private AppInfo mSnapBarTargetApp = null;

    // Live Start Menu drag-to-desktop state
    @Nullable
    private AppInfo mDrawerDragApp = null;

    // Context-click placement coordinates (normalized 0..1 on mFreeCanvas)
    private float mLastContextClickXFrac = -1f;
    private float mLastContextClickYFrac = -1f;

    @Nullable
    private String mPendingRelinkDirId = null;
    @Nullable
    private File mPendingLocalImportDir = null;

    private boolean mUserInitiatedExit = false;
    private boolean mPermissionsPromptedThisSession = false;
    private int mBatteryPercent = -1;
    @Nullable
    private Boolean mBluetoothOn = null;

    private StringCache mStringCache;
    private SecondaryDisplayPredictions mSecondaryDisplayPredictions;

    private final int[] mTempXY = new int[2];
    private final DecelerateInterpolator mOverlayInterpolator = new DecelerateInterpolator(1.6f);

    private final AllAppsStore.OnUpdateListener mAppsStoreListener = () -> {
        AppInfo[] apps = mAppsView.getAppsStore().getApps();
        if (mLauncherCard != null) {
            mLauncherCard.updateApps(apps);
        }
    };

    private final Runnable mFolderStoreListener = () -> {
        if (mLauncherCard != null) {
            mLauncherCard.refreshFolders();
        }
    };

    private final Runnable mWallpaperStoreListener = this::refreshDesktopAppearance;

    private final Runnable mNotificationListener = this::refreshStatusHud;

    private final BroadcastReceiver mScreenOffReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                DockerWallpaperDialog.dismissActive();
                DockerWidgetPickerDialog.dismissActive();
                DesktopFolderDialog.dismissActive();
                DesktopDirectoryDialog.dismissActive();
                DesktopPermissionsDialog.dismissActive();
                DrawerFolderDialog.dismissActive();
                DockerNotificationRepository.clearInMemory();
                DockerShelfStore.clearSessionRecents();
            }
        }
    };
    private boolean mScreenOffReceiverRegistered = false;

    private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBatteryFromIntent(intent);
        }
    };
    private boolean mBatteryReceiverRegistered = false;

    private final BroadcastReceiver mBluetoothReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_ON) {
                    mBluetoothOn = true;
                } else if (state == BluetoothAdapter.STATE_OFF) {
                    mBluetoothOn = false;
                }
                refreshStatusHud();
            }
        }
    };
    private boolean mBluetoothReceiverRegistered = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!DockerDisplayController.isDockerModeEnabled(this)) {
            finish();
            return;
        }
        DockerDisplayController.registerLauncherInstance(this);
        // Prevent Recents thumbnails and screen-capture APIs from snapshotting the
        // docked/secondary desktop container window.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setWallpaperDependentTheme(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        configureStandardDesktopSystemBars();

        mModel = LauncherAppState.getInstance(this).getModel();
        mDragController = new SecondaryDragController(this);
        mSecondaryDisplayPredictions = SecondaryDisplayPredictions.newInstance(this);

        mDeviceProfile = InvariantDeviceProfile.INSTANCE.get(this)
                .createDeviceProfileForSecondaryDisplay(this);
        mDeviceProfile.autoResizeAllAppsCells();

        setContentView(R.layout.secondary_launcher);
        mDragLayer = findViewById(R.id.drag_layer);
        mAppsView = findViewById(R.id.apps_view);
        mWallpaperImage = findViewById(R.id.docker_wallpaper_image);
        mWallpaperScrim = findViewById(R.id.docker_wallpaper_scrim);
        mFreeCanvas = findViewById(R.id.desktop_free_canvas);
        mWidgetCanvas = findViewById(R.id.docker_widget_canvas);
        mLauncherCard = findViewById(R.id.chromeos_launcher_card);
        mCommandPalette = findViewById(R.id.desktop_command_palette);
        mStatusCenterPopup = findViewById(R.id.docker_status_center);
        mSnapBar = findViewById(R.id.desktop_snap_bar);
        mDragGhost = findViewById(R.id.desktop_drag_ghost);
        mDragGhostIcon = findViewById(R.id.desktop_drag_ghost_icon);
        mDragGhostLabel = findViewById(R.id.desktop_drag_ghost_label);
        mContextMenuAnchor = findViewById(R.id.docker_context_menu_anchor);

        // Keep Android's standard bottom desktop taskbar visible and pinned; pad desktop content
        // inside live systemBars/cutout bounds while keeping the wallpaper edge-to-edge underneath.
        ViewCompat.setOnApplyWindowInsetsListener(mDragLayer, (v, windowInsets) -> {
            Insets sysBars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout());
            mDragLayer.setSystemBarInsets(
                    sysBars.left,
                    sysBars.top,
                    sysBars.right,
                    sysBars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(mDragLayer);

        // Bind free-arrangement desktop canvas (provisions default Linux user/home/ folder)
        mFreeCanvas.bind(this, mAppsView.getAppsStore(), this);
        mLauncherCard.bindHost(this, this);
        mCommandPalette.bind(this, this);
        mStatusCenterPopup.bind(this);
        mSnapBar.bind(this);

        // Isolated desktop AppWidgetHost (host ID 2048, separate from phone workspace ID 1024)
        mAppWidgetManager = AppWidgetManager.getInstance(this);
        mDockerWidgetHost = new AppWidgetHost(this, DockerWidgetStore.DOCKER_APPWIDGET_HOST_ID);
        mWidgetCanvas.bind(mDockerWidgetHost, mAppWidgetManager, this);

        mDragController.addDragListener(this);
        mPopupDataProvider = new PopupDataProvider(this);

        mAppsView.getAppsStore().addUpdateListener(mAppsStoreListener);
        DrawerFolderStore.addListener(mFolderStoreListener);
        DockerWallpaperStore.addListener(mWallpaperStoreListener);
        DockerNotificationRepository.addListener(mNotificationListener);
        mModel.addCallbacksAndLoad(this);

        registerActiveDisplayTracking();
        registerScreenOffReceiver();
        registerBatteryReceiver();
        registerBluetoothReceiver();

        applyDisplayAwareScaling();
        refreshDesktopAppearance();
        refreshStatusHud();

        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY) {
            DesktopOverlayService.ensureStarted(this, displayId, true);
            if (!mPermissionsPromptedThisSession
                    && !DesktopPermissionsDialog.hasAllCoreDesktopPermissions(this)) {
                mPermissionsPromptedThisSession = true;
                mDragLayer.post(() -> {
                    if (!isDestroyed() && !isFinishing()) {
                        DesktopPermissionsDialog.show(this);
                    }
                });
            }
        }
        handleIncomingOverlayExtras(getIntent());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyDisplayAwareScaling();
        refreshDesktopAppearance();
        refreshStatusHud();
    }

    private void configureStandardDesktopSystemBars() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.show(WindowInsetsCompat.Type.systemBars());
        controller.setAppearanceLightStatusBars(false);
    }

    private void applyDisplayAwareScaling() {
        if (mDragLayer != null) {
            mDragLayer.applyChildInsetMargins();
            mDragLayer.requestLayout();
        }
        if (mFreeCanvas != null) {
            mFreeCanvas.rebuildItems();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        try {
            mDockerWidgetHost.startListening();
        } catch (Throwable ignored) {
        }
        if (mWidgetCanvas != null) {
            mWidgetCanvas.reloadWidgets();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        try {
            mDockerWidgetHost.stopListening();
        } catch (Throwable ignored) {
        }
        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY && !mUserInitiatedExit && !isFinishing()) {
            DesktopOverlayService.setDesktopForeground(this, displayId, false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        DesktopItemStore.getDefaultHomeDirectory(this);
        DesktopPermissionsDialog.refreshIfShowing();
        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY) {
            DesktopOverlayService.ensureStarted(this, displayId, true);
            DesktopOverlayService.setDesktopForeground(this, displayId, true);
        }
        configureStandardDesktopSystemBars();
        applyDisplayAwareScaling();
        refreshDesktopAppearance();
        if (mWidgetCanvas != null) {
            mWidgetCanvas.reloadWidgets();
        }
        refreshStatusHud();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mDragController.cancelDrag();
        onCancelDragAppToDesktop();
        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY && !mUserInitiatedExit && !isFinishing()) {
            DesktopOverlayService.setDesktopForeground(this, displayId, false);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            configureStandardDesktopSystemBars();
            if (mDragLayer != null) {
                ViewCompat.requestApplyInsets(mDragLayer);
            }
        }
    }

    // ---- Per-display Wallpaper & Desktop Appearance ----

    private void refreshDesktopAppearance() {
        if (mWallpaperScrim != null) {
            int dim = LauncherPrefs.get(this).get(LauncherPrefs.DOCKER_WALLPAPER_DIM);
            String tint = LauncherPrefs.get(this).get(LauncherPrefs.DOCKER_WALLPAPER_TINT);
            mWallpaperScrim.setBackgroundColor(
                    DockerWallpaperStore.computeOverlayScrimColor(dim, tint));
        }

        if (mWallpaperImage == null) return;
        if (!DockerWallpaperStore.hasCustomWallpaper(this)) {
            mWallpaperImage.setImageDrawable(null);
            mWallpaperImage.setVisibility(View.GONE);
            return;
        }

        DisplayMetrics dm = getResources().getDisplayMetrics();
        final int targetW = dm.widthPixels;
        final int targetH = dm.heightPixels;
        Executors.UI_HELPER_EXECUTOR.execute(() -> {
            Bitmap bmp = DockerWallpaperStore.loadBitmap(this, targetW, targetH);
            Executors.MAIN_EXECUTOR.execute(() -> {
                if (isDestroyed()) return;
                if (bmp != null) {
                    mWallpaperImage.setImageBitmap(bmp);
                    mWallpaperImage.setVisibility(View.VISIBLE);
                } else {
                    mWallpaperImage.setImageDrawable(null);
                    mWallpaperImage.setVisibility(View.GONE);
                }
            });
        });
    }

    // ---- Desktop Right-Click & Long-Press Context Menus ----

    public void showDesktopContextMenu(float x, float y) {
        if (mContextMenuAnchor == null || mDragLayer == null) return;
        dismissAllOverlays();

        // Remember exact right-click position on the free canvas so "Create folder..."
        // places the new folder shortcut right where the user clicked.
        if (mFreeCanvas != null) {
            float localX = x - mFreeCanvas.getLeft();
            float localY = y - mFreeCanvas.getTop();
            float[] frac = mFreeCanvas.pixelToFraction(localX, localY);
            mLastContextClickXFrac = frac[0];
            mLastContextClickYFrac = frac[1];
        } else {
            mLastContextClickXFrac = -1f;
            mLastContextClickYFrac = -1f;
        }

        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) mContextMenuAnchor.getLayoutParams();
        lp.leftMargin = Math.max(0, Math.min((int) x, Math.max(0, mDragLayer.getWidth() - 1)));
        lp.topMargin = Math.max(0, Math.min((int) y, Math.max(0, mDragLayer.getHeight() - 1)));
        mContextMenuAnchor.setLayoutParams(lp);
        mContextMenuAnchor.layout(
                lp.leftMargin, lp.topMargin, lp.leftMargin + 1, lp.topMargin + 1);

        boolean hasDefaultHome = false;
        for (DesktopDirectoryEntry d : DesktopItemStore.loadDirectories(this)) {
            if (DesktopItemStore.DEFAULT_HOME_ID.equals(d.getId())) {
                hasDefaultHome = true;
                break;
            }
        }

        PopupMenu menu = new PopupMenu(this, mContextMenuAnchor);
        menu.getMenu().add(0, 1, 0, R.string.desktop_menu_create_folder_dir);
        menu.getMenu().add(0, 2, 1, R.string.desktop_menu_new_app_group);
        menu.getMenu().add(0, 3, 2, R.string.desktop_menu_pin_file);
        menu.getMenu().add(0, 4, 3, R.string.desktop_menu_snap_layouts);
        menu.getMenu().add(0, 5, 4, R.string.desktop_menu_command_palette);
        menu.getMenu().add(0, 6, 5, R.string.desktop_menu_start_menu);
        menu.getMenu().add(0, 7, 6, R.string.desktop_menu_quick_controls);
        menu.getMenu().add(0, 8, 7, R.string.docker_menu_wallpaper);
        menu.getMenu().add(0, 9, 8, R.string.docker_menu_add_widget);
        if (!hasDefaultHome) {
            menu.getMenu().add(0, 13, 9, R.string.desktop_menu_restore_home);
        }
        menu.getMenu().add(0, 10, 10, R.string.desktop_action_file_manager);
        menu.getMenu().add(0, 14, 11, R.string.desktop_menu_permissions);
        menu.getMenu().add(0, 11, 12, R.string.docker_menu_home_settings);
        menu.getMenu().add(0, 12, 13, R.string.docker_menu_lock_exit);

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1 -> {
                    requestCreateDirectoryShortcut();
                    return true;
                }
                case 2 -> {
                    promptNewDesktopFolder(null);
                    return true;
                }
                case 3 -> {
                    requestPinFileToDesktop();
                    return true;
                }
                case 4 -> {
                    showSnapBar(null, false);
                    return true;
                }
                case 5 -> {
                    showCommandPalette(true, false);
                    return true;
                }
                case 6 -> {
                    openAppDrawerForSearch();
                    return true;
                }
                case 7 -> {
                    showStatusCenter(true);
                    return true;
                }
                case 8 -> {
                    onOpenWallpaperSettings();
                    return true;
                }
                case 9 -> {
                    onOpenAddWidget();
                    return true;
                }
                case 10 -> {
                    onOpenFileManager();
                    return true;
                }
                case 14 -> {
                    onOpenDesktopPermissions();
                    return true;
                }
                case 11 -> {
                    onOpenHomeSettings();
                    return true;
                }
                case 12 -> {
                    lockAndExitDockerMode();
                    return true;
                }
                case 13 -> {
                    DesktopItemStore.restoreDefaultHomeOnDesktop(this);
                    return true;
                }
                default -> {
                    return false;
                }
            }
        });
        menu.show();
    }

    private void requestCreateDirectoryShortcut() {
        dismissAllOverlays();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(
                    intent, REQUEST_CREATE_DESKTOP_DIR, buildExternalDisplayOptionsBundle());
        } catch (Throwable ignored) {
            Toast.makeText(this, R.string.desktop_file_import_failed, Toast.LENGTH_SHORT).show();
        }
    }

    // ---- DesktopFreeCanvasView.Callbacks ----

    @Override
    public void onLaunchDesktopApp(@NonNull AppInfo app, @NonNull View anchor) {
        launchAppWithPreset(app, DesktopWindowManager.WindowPreset.CASCADE, anchor);
    }

    @Override
    public void onShowDesktopAppContextMenu(
            @NonNull View anchor,
            @NonNull AppInfo app,
            @NonNull String shortcutId) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.desktop_window_open);
        menu.getMenu().add(0, 8, 1, R.string.desktop_snap_layout_menu);
        menu.getMenu().add(0, 2, 2, R.string.desktop_window_left_half);
        menu.getMenu().add(0, 3, 3, R.string.desktop_window_right_half);
        menu.getMenu().add(0, 4, 4, R.string.desktop_window_fullscreen);
        menu.getMenu().add(0, 5, 5, R.string.desktop_add_to_folder);
        menu.getMenu().add(0, 6, 6, R.string.drawer_folder_app_info);
        menu.getMenu().add(0, 7, 7, R.string.docker_desktop_unpin);

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1 -> {
                    launchAppWithPreset(app, DesktopWindowManager.WindowPreset.CASCADE, anchor);
                    return true;
                }
                case 8 -> {
                    showSnapBar(app, false);
                    return true;
                }
                case 2 -> {
                    launchAppWithPreset(app, DesktopWindowManager.WindowPreset.LEFT_HALF, anchor);
                    return true;
                }
                case 3 -> {
                    launchAppWithPreset(app, DesktopWindowManager.WindowPreset.RIGHT_HALF, anchor);
                    return true;
                }
                case 4 -> {
                    launchAppWithPreset(app, DesktopWindowManager.WindowPreset.FULLSCREEN, anchor);
                    return true;
                }
                case 5 -> {
                    showAddAppToFolderDialog(app);
                    return true;
                }
                case 6 -> {
                    openAppDetails(app);
                    return true;
                }
                case 7 -> {
                    DesktopItemStore.removeAppShortcut(this, shortcutId);
                    return true;
                }
                default -> {
                    return false;
                }
            }
        });
        menu.show();
    }

    @Override
    public void onOpenDesktopDirectory(@NonNull DesktopDirectoryEntry entry) {
        dismissAllOverlays();
        int[] insets = getSystemInsets();
        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY) {
            DesktopOverlayService.ensureStarted(this, displayId, false);
        }
        boolean opened = DesktopItemStore.openDirectoryInFileManager(
                this, entry, insets[0], insets[1], insets[2], insets[3]);
        if (!opened) {
            DesktopDirectoryDialog.show(this, entry, this);
        }
    }

    @Override
    public void onShowDesktopDirectoryContextMenu(
            @NonNull View anchor,
            @NonNull DesktopDirectoryEntry entry) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.desktop_dir_open_system_files);
        menu.getMenu().add(0, 6, 1, R.string.desktop_dir_browse_inline);
        menu.getMenu().add(0, 2, 2, R.string.desktop_folder_rename);
        menu.getMenu().add(0, 3, 3, R.string.desktop_dir_link_folder);
        if (entry.isDefaultHome() && entry.getTreeUriString() != null) {
            menu.getMenu().add(0, 4, 4, R.string.desktop_dir_reset_home);
        }
        menu.getMenu().add(0, 5, 5, R.string.docker_desktop_unpin);

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1 -> {
                    onOpenDesktopDirectory(entry);
                    return true;
                }
                case 6 -> {
                    dismissAllOverlays();
                    DesktopDirectoryDialog.show(this, entry, this);
                    return true;
                }
                case 2 -> {
                    DesktopFolderDialog.promptCreateOrRenameFolder(
                            this,
                            entry.getTitle(),
                            true,
                            newTitle -> {
                                DesktopItemStore.renameDirectoryShortcut(this, entry.getId(), newTitle);
                                return kotlin.Unit.INSTANCE;
                            });
                    return true;
                }
                case 3 -> {
                    onRequestRelinkDirectory(entry);
                    return true;
                }
                case 4 -> {
                    DesktopItemStore.relinkDirectoryTreeUri(this, entry.getId(), null);
                    return true;
                }
                case 5 -> {
                    DesktopItemStore.removeDirectoryShortcut(this, entry.getId());
                    return true;
                }
                default -> {
                    return false;
                }
            }
        });
        menu.show();
    }

    @Override
    public void onOpenDesktopFolder(@NonNull String folderId) {
        dismissAllOverlays();
        DesktopFolderDialog.show(this, folderId, this);
    }

    @Override
    public void onShowDesktopFolderContextMenu(
            @NonNull View anchor,
            @NonNull DesktopFolderEntry folder) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.desktop_action_open);
        menu.getMenu().add(0, 2, 1, R.string.desktop_folder_rename);
        menu.getMenu().add(0, 3, 2, R.string.drawer_folder_ungroup);

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1 -> {
                    onOpenDesktopFolder(folder.getId());
                    return true;
                }
                case 2 -> {
                    DesktopFolderDialog.promptCreateOrRenameFolder(
                            this,
                            folder.getTitle(),
                            true,
                            newTitle -> {
                                DesktopItemStore.renameFolder(this, folder.getId(), newTitle);
                                return kotlin.Unit.INSTANCE;
                            });
                    return true;
                }
                case 3 -> {
                    DesktopItemStore.deleteFolder(this, folder.getId());
                    return true;
                }
                default -> {
                    return false;
                }
            }
        });
        menu.show();
    }

    @Override
    public void onOpenDesktopPinnedFile(@NonNull DesktopFileEntry entry) {
        dismissAllOverlays();
        int[] insets = getSystemInsets();
        boolean opened = DesktopItemStore.openPinnedFile(
                this, entry, insets[0], insets[1], insets[2], insets[3]);
        if (!opened) {
            Toast.makeText(
                    this,
                    getString(R.string.desktop_file_open_failed, entry.getDisplayName()),
                    Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onShowDesktopFileContextMenu(
            @NonNull View anchor,
            @NonNull DesktopFileEntry entry) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.desktop_file_open);
        menu.getMenu().add(0, 2, 1, R.string.docker_desktop_unpin);

        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                onOpenDesktopPinnedFile(entry);
                return true;
            } else if (item.getItemId() == 2) {
                DesktopItemStore.removeFile(this, entry.getId());
                return true;
            }
            return false;
        });
        menu.show();
    }

    @Override
    public void onAppIconDragMove(@NonNull AppInfo app, float rawX, float rawY) {
        String label = app.title != null ? app.title.toString() : null;
        handleDragNearTopCenterSnapBar(label, rawX, rawY);
    }

    @Override
    public boolean onAppIconDragDrop(@NonNull AppInfo app, float rawX, float rawY) {
        DesktopWindowManager.WindowPreset preset =
                mSnapBarShown && mSnapBar != null ? mSnapBar.hitTestPresetAtRaw(rawX, rawY) : null;
        hideSnapBar();
        if (preset != null) {
            launchAppWithPreset(app, preset, null);
            return true;
        }
        return false;
    }

    @Override
    public void onAppIconDragCancel() {
        hideSnapBar();
    }

    // ---- DesktopDirectoryDialog.Callbacks ----

    @Override
    public void onRequestImportFileIntoLocalDir(@NonNull File targetDir) {
        mPendingLocalImportDir = targetDir;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(
                    intent, REQUEST_IMPORT_TO_LOCAL_HOME_DIR, buildExternalDisplayOptionsBundle());
        } catch (Throwable ignored) {
            mPendingLocalImportDir = null;
        }
    }

    @Override
    public void onRequestRelinkDirectory(@NonNull DesktopDirectoryEntry directoryEntry) {
        mPendingRelinkDirId = directoryEntry.getId();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(
                    intent, REQUEST_RELINK_DESKTOP_DIR, buildExternalDisplayOptionsBundle());
        } catch (Throwable ignored) {
            mPendingRelinkDirId = null;
        }
    }

    @NonNull
    @Override
    public int[] getSystemInsets() {
        return mDragLayer != null ? mDragLayer.getSystemInsetsArray() : new int[]{0, 0, 0, 0};
    }

    // ---- Windows 11-Style Top-Center Snap Layouts Bar ----

    private void handleDragNearTopCenterSnapBar(@Nullable String targetLabel, float rawX, float rawY) {
        if (mDragLayer == null || mSnapBar == null) return;
        int[] dlLoc = new int[2];
        mDragLayer.getLocationOnScreen(dlLoc);
        float relX = rawX - dlLoc[0];
        float relY = rawY - dlLoc[1];
        float density = getResources().getDisplayMetrics().density;

        int topInset = mDragLayer.getSystemTopInset();
        float triggerBandBottom = topInset + (mSnapBarShown ? 148 * density : 92 * density);
        float centerLeft = mDragLayer.getWidth() * 0.14f;
        float centerRight = mDragLayer.getWidth() * 0.86f;

        if (relY <= triggerBandBottom && relX >= centerLeft && relX <= centerRight) {
            if (!mSnapBarShown) {
                showSnapBarWithLabel(targetLabel, false);
            } else {
                mSnapBar.setTargetAppLabel(targetLabel);
            }
            mSnapBar.hitTestPresetAtRaw(rawX, rawY);
        } else if (mSnapBarShown) {
            hideSnapBar();
        }
    }

    public void onTopCenterPointerHover(boolean entered) {
        if (entered) {
            if (!mSnapBarShown) {
                showSnapBar(null, true);
            }
        } else if (mSnapBarShown && mSnapBarHoverTriggered) {
            hideSnapBar();
        }
    }

    public boolean isSnapBarShown() {
        return mSnapBarShown;
    }

    public boolean isSnapBarHoverTriggered() {
        return mSnapBarHoverTriggered;
    }

    public void showSnapBar(@Nullable AppInfo targetApp, boolean hoverTriggered) {
        mSnapBarTargetApp = targetApp;
        String label = targetApp != null && targetApp.title != null
                ? targetApp.title.toString()
                : null;
        showSnapBarWithLabel(label, hoverTriggered);
    }

    private void showSnapBarWithLabel(@Nullable String label, boolean hoverTriggered) {
        if (mSnapBar == null) return;
        if (mCommandPaletteShown) showCommandPalette(false, false);
        if (mStatusCenterShown) showStatusCenter(false);
        if (mAppDrawerShown && mDrawerDragApp == null) showAppDrawer(false);

        mSnapBarShown = true;
        mSnapBarHoverTriggered = hoverTriggered;
        mSnapBar.setTargetAppLabel(label);
        mSnapBar.clearHover();
        mSnapBar.bringToFront();

        mSnapBar.animate().cancel();
        float slideOffset = -18f * getResources().getDisplayMetrics().density;
        mSnapBar.setVisibility(View.VISIBLE);
        mSnapBar.setAlpha(0f);
        mSnapBar.setTranslationY(slideOffset);
        mSnapBar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(140)
                .setInterpolator(mOverlayInterpolator)
                .start();
    }

    public void hideSnapBar() {
        if (mDragLayer != null) {
            mDragLayer.showSnapPreview(null);
        }
        if (mSnapBar == null) return;
        mSnapBar.clearHover();
        mSnapBarTargetApp = null;
        mSnapBarHoverTriggered = false;
        if (!mSnapBarShown) return;

        mSnapBarShown = false;
        mSnapBar.animate().cancel();
        float slideOffset = -14f * getResources().getDisplayMetrics().density;
        mSnapBar.animate()
                .alpha(0f)
                .translationY(slideOffset)
                .setDuration(110)
                .setInterpolator(mOverlayInterpolator)
                .withEndAction(() -> {
                    if (!mSnapBarShown) {
                        mSnapBar.setVisibility(View.INVISIBLE);
                        mSnapBar.setTranslationY(0f);
                    }
                })
                .start();
    }

    @Override
    public void onSnapPresetHoverChanged(@Nullable DesktopWindowManager.WindowPreset preset) {
        if (mDragLayer == null) return;
        if (preset == null) {
            mDragLayer.showSnapPreview(null);
            return;
        }
        int[] insets = getSystemInsets();
        Rect bounds = DesktopWindowManager.computePresetBounds(
                this, preset, insets[0], insets[1], insets[2], insets[3]);
        mDragLayer.showSnapPreview(bounds);
    }

    @Override
    public void onSnapPresetClicked(@NonNull DesktopWindowManager.WindowPreset preset) {
        AppInfo target = mSnapBarTargetApp;
        hideSnapBar();
        if (target != null) {
            launchAppWithPreset(target, preset, null);
        } else {
            showQuickAppPickerForSnapPreset(preset);
        }
    }

    private void showQuickAppPickerForSnapPreset(@NonNull DesktopWindowManager.WindowPreset preset) {
        AppInfo[] all = mAppsView.getAppsStore().getApps();
        if (all == null || all.length == 0) return;

        UserCache userCache = UserCache.INSTANCE.get(this);
        Map<String, AppInfo> byShelfKey = new HashMap<>();
        List<AppInfo> eligible = new ArrayList<>();
        for (AppInfo app : all) {
            if (app == null) continue;
            if (app.user != null && userCache.getUserInfo(app.user).isPrivate()) continue;
            eligible.add(app);
            String k = DockerShelfStore.buildKey(this, app);
            if (k != null) byShelfKey.put(k, app);
        }
        eligible.sort((a, b) -> {
            String ta = a.title != null ? a.title.toString() : "";
            String tb = b.title != null ? b.title.toString() : "";
            return ta.compareToIgnoreCase(tb);
        });

        // Prioritize recent session tasks at the top for fast window snapping
        List<AppInfo> ordered = new ArrayList<>();
        Set<AppInfo> seen = new HashSet<>();
        for (String recentKey : DockerShelfStore.getRecentKeys(this)) {
            AppInfo match = byShelfKey.get(recentKey);
            if (match != null && seen.add(match)) {
                ordered.add(match);
            }
        }
        for (AppInfo app : eligible) {
            if (seen.add(app)) ordered.add(app);
        }
        if (ordered.isEmpty()) return;

        String[] labels = new String[ordered.size()];
        for (int i = 0; i < ordered.size(); i++) {
            CharSequence t = ordered.get(i).title;
            labels[i] = t != null ? t.toString() : "";
        }

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.desktop_snap_pick_app, preset.getLabel()))
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < ordered.size()) {
                        launchAppWithPreset(ordered.get(which), preset, null);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- Helper Dialogs & App Info ----

    private void showAddAppToFolderDialog(@NonNull AppInfo app) {
        String appKey = DesktopItemStore.buildAppKey(this, app);
        if (appKey == null) return;
        List<DesktopFolderEntry> folders = DesktopItemStore.loadFolders(this);
        String[] labels = new String[folders.size() + 1];
        for (int i = 0; i < folders.size(); i++) {
            labels[i] = folders.get(i).getTitle();
        }
        labels[folders.size()] = getString(R.string.desktop_menu_new_app_group);

        new AlertDialog.Builder(this)
                .setTitle(R.string.desktop_add_to_folder)
                .setItems(labels, (dialog, which) -> {
                    if (which == folders.size()) {
                        promptNewDesktopFolder(appKey);
                    } else {
                        DesktopItemStore.addAppToFolder(this, folders.get(which).getId(), appKey);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void promptNewDesktopFolder(@Nullable String initialAppKey) {
        final float placeX = mLastContextClickXFrac;
        final float placeY = mLastContextClickYFrac;
        DesktopFolderDialog.promptCreateOrRenameFolder(
                this,
                "",
                false,
                title -> {
                    List<String> keys = initialAppKey != null
                            ? Collections.singletonList(initialAppKey)
                            : Collections.emptyList();
                    DesktopFolderEntry created =
                            DesktopItemStore.createFolder(this, title, keys, placeX, placeY);
                    if (initialAppKey == null) {
                        onOpenDesktopFolder(created.getId());
                    }
                    return kotlin.Unit.INSTANCE;
                });
    }

    private void openAppDetails(@NonNull AppInfo app) {
        LauncherApps launcherApps = getSystemService(LauncherApps.class);
        if (launcherApps != null && app.componentName != null) {
            try {
                launcherApps.startAppDetailsActivity(
                        app.componentName, app.user, null, buildExternalDisplayOptionsBundle());
            } catch (Throwable ignored) {
            }
        }
    }

    // ---- Status HUD & Rich Notifications ----

    private void refreshStatusHud() {
        String netLabel = DockerRichBridge.queryNetworkStatus(this);
        if (mStatusCenterPopup != null) {
            mStatusCenterPopup.updateState(
                    mBatteryPercent,
                    buildDisplaySummary(),
                    mBluetoothOn,
                    netLabel);
        }
    }

    // ---- Isolated Desktop Widget Binding & Drag-to-Snap ----

    private void beginBindDesktopWidget(@NonNull AppWidgetProviderInfo info) {
        if (!DockerWidgetStore.isProfileAllowedForDesktopWidgets(this, info.getProfile())) {
            Toast.makeText(this, R.string.docker_widget_bind_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        int appWidgetId = mDockerWidgetHost.allocateAppWidgetId();
        boolean bound = mAppWidgetManager.bindAppWidgetIdIfAllowed(
                appWidgetId, info.getProfile(), info.provider, null);
        if (bound) {
            completeOrConfigureWidget(appWidgetId, info);
        } else {
            mPendingWidgetId = appWidgetId;
            mPendingWidgetInfo = info;
            Intent bindIntent = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
            bindIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
            bindIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
            bindIntent.putExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile());
            try {
                startActivityForResult(
                        bindIntent, REQUEST_WIDGET_BIND, buildExternalDisplayOptionsBundle());
            } catch (Throwable t) {
                mDockerWidgetHost.deleteAppWidgetId(appWidgetId);
                mPendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
                mPendingWidgetInfo = null;
                Toast.makeText(this, R.string.docker_widget_bind_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void completeOrConfigureWidget(int appWidgetId, @NonNull AppWidgetProviderInfo info) {
        if (info.configure != null) {
            mPendingWidgetId = appWidgetId;
            mPendingWidgetInfo = info;
            try {
                mDockerWidgetHost.startAppWidgetConfigureActivityForResult(
                        this, appWidgetId, 0, REQUEST_WIDGET_CONFIGURE,
                        buildExternalDisplayOptionsBundle());
                return;
            } catch (Throwable ignored) {
            }
        }
        commitDesktopWidget(appWidgetId, info);
    }

    private void commitDesktopWidget(int appWidgetId, @NonNull AppWidgetProviderInfo info) {
        float density = getResources().getDisplayMetrics().density;
        int defaultW = Math.max(240, Math.min(440, Math.round(info.minWidth / density) + 40));
        int defaultH = Math.max(180, Math.min(340, Math.round(info.minHeight / density) + 48));

        List<DockerWidgetStore.WidgetEntry> existing = DockerWidgetStore.loadAll(this);
        int cascade = existing.size() % 5;
        int startX = 28 + cascade * 36;
        int startY = 20 + cascade * 32;

        long userSerial = UserCache.INSTANCE.get(this).getSerialNumberForUser(info.getProfile());
        DockerWidgetStore.WidgetEntry entry = new DockerWidgetStore.WidgetEntry(
                appWidgetId,
                info.provider,
                userSerial,
                startX,
                startY,
                defaultW,
                defaultH);
        DockerWidgetStore.addOrUpdate(this, entry);
        if (mWidgetCanvas != null) {
            mWidgetCanvas.reloadWidgets();
        }
    }

    @Override
    public void onRemoveWidget(int appWidgetId) {
        DockerWidgetStore.remove(this, appWidgetId);
        try {
            mDockerWidgetHost.deleteAppWidgetId(appWidgetId);
        } catch (Throwable ignored) {
        }
        if (mWidgetCanvas != null) {
            mWidgetCanvas.reloadWidgets();
        }
    }

    @Override
    public void onWidgetDragMove(@NonNull String label, float rawX, float rawY) {
        handleDragNearTopCenterSnapBar(label, rawX, rawY);
    }

    @Nullable
    @Override
    public Rect onWidgetDragDrop(float rawX, float rawY) {
        DesktopWindowManager.WindowPreset preset =
                mSnapBarShown && mSnapBar != null ? mSnapBar.hitTestPresetAtRaw(rawX, rawY) : null;
        hideSnapBar();
        if (preset == null) return null;
        int[] insets = getSystemInsets();
        return DesktopWindowManager.computePresetBounds(
                this, preset, insets[0], insets[1], insets[2], insets[3]);
    }

    @Override
    public void onWidgetDragCancel() {
        hideSnapBar();
    }

    // ---- Freeform Window Preset Launching ----

    public void launchAppWithPreset(
            @NonNull AppInfo app,
            @NonNull DesktopWindowManager.WindowPreset preset,
            @Nullable View anchor) {
        Intent intent = app.getIntent();
        if (intent == null) return;

        DockerShelfStore.recordAppLaunched(this, app);
        dismissAllOverlays();

        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY) {
            // Keep Murine's on-top overlay bar ready on the external display before the app takes focus
            DesktopOverlayService.ensureStarted(this, displayId, false);
        }

        int[] insets = getSystemInsets();
        ActivityOptions options = DesktopWindowManager.buildLaunchOptions(
                this, preset, insets[0], insets[1], insets[2], insets[3]);

        LauncherApps launcherApps = getSystemService(LauncherApps.class);
        if (launcherApps != null && app.componentName != null) {
            try {
                Rect sourceBounds = null;
                if (anchor != null) {
                    int[] loc = new int[2];
                    anchor.getLocationOnScreen(loc);
                    sourceBounds = new Rect(
                            loc[0], loc[1],
                            loc[0] + anchor.getWidth(), loc[1] + anchor.getHeight());
                }
                launcherApps.startMainActivity(
                        app.componentName, app.user, sourceBounds, options.toBundle());
                return;
            } catch (Throwable ignored) {
            }
        }
        Intent launchIntent = new Intent(intent);
        launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(launchIntent, options.toBundle());
        } catch (Throwable ignored) {
            startActivitySafely(anchor, launchIntent, app);
        }
    }

    private Bundle buildExternalDisplayOptionsBundle() {
        ActivityOptions options = ActivityOptions.makeBasic();
        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY) {
            options.setLaunchDisplayId(displayId);
        }
        return options.toBundle();
    }

    // ---- Display & System Receivers ----

    private void registerActiveDisplayTracking() {
        int displayId = DesktopWindowManager.getDisplayId(this);
        DockerDisplayController.registerActiveDisplay(displayId);
    }

    private void registerScreenOffReceiver() {
        if (mScreenOffReceiverRegistered) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mScreenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mScreenOffReceiver, filter);
        }
        mScreenOffReceiverRegistered = true;
    }

    private void registerBatteryReceiver() {
        if (mBatteryReceiverRegistered) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent sticky;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sticky = registerReceiver(mBatteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            sticky = registerReceiver(mBatteryReceiver, filter);
        }
        mBatteryReceiverRegistered = true;
        if (sticky != null) {
            updateBatteryFromIntent(sticky);
        }
    }

    private void registerBluetoothReceiver() {
        if (mBluetoothReceiverRegistered) return;
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mBluetoothReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mBluetoothReceiver, filter);
        }
        mBluetoothReceiverRegistered = true;
    }

    private void updateBatteryFromIntent(@Nullable Intent intent) {
        if (intent == null) return;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level >= 0 && scale > 0) {
            mBatteryPercent = Math.round(level * 100f / scale);
            refreshStatusHud();
        }
    }

    private String buildDisplaySummary() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        DesktopDisplayMetrics.Spec spec = DesktopDisplayMetrics.compute(this);
        String base = dm.widthPixels + "×" + dm.heightPixels;
        if (spec.isUltrawide()) {
            return base + " • Ultrawide";
        } else if (spec.isLargeMonitor()) {
            return base + " • Desktop";
        }
        return base;
    }

    @Override
    public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && Intent.ACTION_MAIN.equals(intent.getAction())) {
            hideSoftKeyboard();
        }
        dismissAllOverlays();
        handleIncomingOverlayExtras(intent);
    }

    private void handleIncomingOverlayExtras(@Nullable Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra(DesktopOverlayService.EXTRA_OPEN_DRAWER, false)) {
            intent.removeExtra(DesktopOverlayService.EXTRA_OPEN_DRAWER);
            if (mDragLayer != null) {
                mDragLayer.post(this::openAppDrawerForSearch);
            }
            return;
        }
        String snapPresetName = intent.getStringExtra(DesktopOverlayService.EXTRA_SNAP_PRESET);
        if (snapPresetName != null) {
            intent.removeExtra(DesktopOverlayService.EXTRA_SNAP_PRESET);
            try {
                DesktopWindowManager.WindowPreset preset =
                        DesktopWindowManager.WindowPreset.valueOf(snapPresetName);
                if (mDragLayer != null) {
                    mDragLayer.post(() -> showQuickAppPickerForSnapPreset(preset));
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void hideSoftKeyboard() {
        final View v = getWindow().peekDecorView();
        if (v != null && v.getWindowToken() != null) {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) {
                imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            }
        }
    }

    public DragController getDragController() {
        return mDragController;
    }

    // ---- Keyboard Shortcuts ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();

            // Alt+Space, Meta+Space, or Ctrl+K toggles Spotlight Command Palette
            if ((keyCode == KeyEvent.KEYCODE_SPACE
                    && (event.isAltPressed() || event.isMetaPressed()))
                    || (keyCode == KeyEvent.KEYCODE_K && event.isCtrlPressed())) {
                showCommandPalette(!mCommandPaletteShown, false);
                return true;
            }

            // Alt+Z or Meta+Z toggles Windows 11-style Snap Layouts bar
            if (keyCode == KeyEvent.KEYCODE_Z
                    && (event.isAltPressed() || event.isMetaPressed())) {
                if (mSnapBarShown) {
                    hideSnapBar();
                } else {
                    showSnapBar(null, false);
                }
                return true;
            }

            // Alt+Tab opens Recent Tasks switcher
            if (keyCode == KeyEvent.KEYCODE_TAB && event.isAltPressed()) {
                showCommandPalette(true, true);
                return true;
            }

            // Ctrl+F or Search opens Start Menu
            if ((keyCode == KeyEvent.KEYCODE_F && event.isCtrlPressed())
                    || keyCode == KeyEvent.KEYCODE_SEARCH) {
                openAppDrawerForSearch();
                return true;
            }

            // Alt+S or Ctrl+Shift+S toggles Quick Controls
            if (keyCode == KeyEvent.KEYCODE_S
                    && (event.isAltPressed()
                    || (event.isCtrlPressed() && event.isShiftPressed()))) {
                showStatusCenter(!mStatusCenterShown);
                return true;
            }

            // Alt+W opens Wallpaper & Appearance
            if (keyCode == KeyEvent.KEYCODE_W && event.isAltPressed()) {
                onOpenWallpaperSettings();
                return true;
            }

            // Alt+E opens File Manager
            if (keyCode == KeyEvent.KEYCODE_E && event.isAltPressed()) {
                onOpenFileManager();
                return true;
            }

            // Ctrl+, opens Home settings
            if (keyCode == KeyEvent.KEYCODE_COMMA && event.isCtrlPressed()) {
                onOpenHomeSettings();
                return true;
            }

            if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (handleEscapeKey()) {
                    return true;
                }
            }

            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    && mAppDrawerShown
                    && mLauncherCard != null
                    && mLauncherCard.isSearchFocused()) {
                mLauncherCard.focusFirstGridItem();
                return true;
            }

            if (isDirectionalKey(keyCode) && getCurrentFocus() == null) {
                focusDefaultTarget();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean isDirectionalKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private boolean handleEscapeKey() {
        if (mDragController.isDragging()) {
            mDragController.cancelDrag();
            return true;
        }
        AbstractFloatingView topView = AbstractFloatingView.getTopOpenView(this);
        if (topView != null && topView.canHandleBack()) {
            topView.onBackInvoked();
            return true;
        }
        if (mSnapBarShown) {
            hideSnapBar();
            return true;
        }
        if (mCommandPaletteShown) {
            showCommandPalette(false, false);
            focusDefaultTarget();
            return true;
        }
        if (mStatusCenterShown) {
            showStatusCenter(false);
            focusDefaultTarget();
            return true;
        }
        if (mAppDrawerShown) {
            if (mLauncherCard != null && mLauncherCard.hasActiveSearchQuery()) {
                mLauncherCard.clearSearch();
                mLauncherCard.focusFirstGridItem();
            } else {
                showAppDrawer(false);
                focusDefaultTarget();
            }
            return true;
        }
        return false;
    }

    private void focusDefaultTarget() {
        if (mStatusCenterShown && mStatusCenterPopup != null) {
            mStatusCenterPopup.focusDefaultControl();
        } else if (mAppDrawerShown && mLauncherCard != null) {
            mLauncherCard.focusFirstGridItem();
        } else if (mFreeCanvas != null && mFreeCanvas.getChildCount() > 0) {
            mFreeCanvas.getChildAt(0).requestFocus();
        }
    }

    private void dismissAllOverlays() {
        if (mSnapBarShown) hideSnapBar();
        if (mCommandPaletteShown) showCommandPalette(false, false);
        if (mAppDrawerShown) showAppDrawer(false);
        if (mStatusCenterShown) showStatusCenter(false);
    }

    public boolean isAnyDesktopOverlayShown() {
        return mSnapBarShown || mCommandPaletteShown || mAppDrawerShown || mStatusCenterShown;
    }

    public void openAppDrawerForSearch() {
        showAppDrawer(true);
        if (mLauncherCard != null) {
            mLauncherCard.post(() -> mLauncherCard.focusSearchInput(true));
        }
    }

    public void lockAndExitDockerMode() {
        mUserInitiatedExit = true;
        DesktopOverlayService.stopOverlay(this);
        DockerWallpaperDialog.dismissActive();
        DockerWidgetPickerDialog.dismissActive();
        DesktopFolderDialog.dismissActive();
        DesktopDirectoryDialog.dismissActive();
        DesktopPermissionsDialog.dismissActive();
        DrawerFolderDialog.dismissActive();
        DockerNotificationRepository.clearInMemory();
        DockerShelfStore.clearSessionRecents();
        Toast.makeText(this, R.string.desktop_exit_toast, Toast.LENGTH_SHORT).show();
        finish();
    }

    private void handleCommandAction(@NonNull DesktopCommandPalette.CommandAction action) {
        dismissAllOverlays();
        switch (action) {
            case OPEN_START_MENU -> openAppDrawerForSearch();
            case OPEN_QUICK_CONTROLS -> showStatusCenter(true);
            case OPEN_WALLPAPER -> onOpenWallpaperSettings();
            case OPEN_ADD_WIDGET -> onOpenAddWidget();
            case NEW_DESKTOP_FOLDER -> requestCreateDirectoryShortcut();
            case PIN_FILE_TO_DESKTOP -> requestPinFileToDesktop();
            case OPEN_DOWNLOADS -> onOpenDownloads();
            case OPEN_SCREENSHOTS -> onOpenScreenshots();
            case OPEN_FILE_MANAGER -> onOpenFileManager();
            case OPEN_DESKTOP_PERMISSIONS -> onOpenDesktopPermissions();
            case OPEN_HOME_SETTINGS -> onOpenHomeSettings();
            case OPEN_DISPLAY_SETTINGS -> onOpenDisplaySettings();
            case OPEN_WIFI_SETTINGS -> openSystemSettingsAction(
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                            : Settings.ACTION_WIFI_SETTINGS,
                    Settings.ACTION_WIFI_SETTINGS);
            case OPEN_BLUETOOTH_SETTINGS -> openSystemSettingsAction(
                    Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_SETTINGS);
            case OPEN_SOUND_SETTINGS -> onOpenSoundSettings();
            case LOCK_AND_EXIT -> lockAndExitDockerMode();
        }
    }

    private void openSystemSettingsAction(
            @NonNull String primaryAction,
            @NonNull String fallbackAction) {
        try {
            Intent intent = new Intent(primaryAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent, buildExternalDisplayOptionsBundle());
        } catch (Throwable ignored) {
            try {
                Intent fallback = new Intent(fallbackAction)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback, buildExternalDisplayOptionsBundle());
            } catch (Throwable ignored2) {
            }
        }
    }

    private void requestPinFileToDesktop() {
        dismissAllOverlays();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(
                    intent, REQUEST_PIN_DESKTOP_FILE, buildExternalDisplayOptionsBundle());
        } catch (Throwable ignored) {
        }
    }

    // ---- ChromeOsLauncherCard.HostCallbacks (including Drag-Out to Free Desktop Canvas) ----

    @Override
    public void onLaunchApp(@NonNull AppInfo app, @NonNull View anchor) {
        launchAppWithPreset(app, DesktopWindowManager.WindowPreset.CASCADE, anchor);
    }

    @Override
    public void onLaunchAppWithPreset(
            @NonNull AppInfo app,
            @NonNull DesktopWindowManager.WindowPreset preset) {
        launchAppWithPreset(app, preset, null);
    }

    @Override
    public void onOpenSnapLayoutForApp(@NonNull AppInfo app) {
        showSnapBar(app, false);
    }

    @Override
    public void onBeginDragAppToDesktop(@NonNull AppInfo app, float rawX, float rawY) {
        mDrawerDragApp = app;
        if (mDragGhost != null && mDragGhostIcon != null && mDragGhostLabel != null) {
            mDragGhostIcon.setImageDrawable(app.newIcon(this));
            mDragGhostLabel.setText(app.title != null ? app.title : "");
            mDragGhost.setVisibility(View.VISIBLE);
            mDragGhost.bringToFront();
            positionDragGhost(rawX, rawY);
        }
        // Fade Start Menu visually while keeping it attached so pointer events continue uninterrupted
        if (mLauncherCard != null) {
            mLauncherCard.animate().alpha(0.08f).setDuration(90).start();
        }
    }

    @Override
    public void onUpdateDragAppToDesktop(float rawX, float rawY) {
        if (mDrawerDragApp == null) return;
        positionDragGhost(rawX, rawY);
        String label = mDrawerDragApp.title != null ? mDrawerDragApp.title.toString() : null;
        handleDragNearTopCenterSnapBar(label, rawX, rawY);
    }

    @Override
    public void onFinishDragAppToDesktop(float rawX, float rawY) {
        AppInfo app = mDrawerDragApp;
        mDrawerDragApp = null;
        if (mDragGhost != null) {
            mDragGhost.setVisibility(View.GONE);
        }
        DesktopWindowManager.WindowPreset snappedPreset =
                mSnapBarShown && mSnapBar != null ? mSnapBar.hitTestPresetAtRaw(rawX, rawY) : null;
        hideSnapBar();

        if (mLauncherCard != null) {
            mLauncherCard.animate().cancel();
            mLauncherCard.setAlpha(1f);
        }
        showAppDrawer(false);

        if (app == null) return;

        if (snappedPreset != null) {
            launchAppWithPreset(app, snappedPreset, null);
            return;
        }

        if (mFreeCanvas != null) {
            int[] canvasLoc = new int[2];
            mFreeCanvas.getLocationOnScreen(canvasLoc);
            float localX = rawX - canvasLoc[0];
            float localY = rawY - canvasLoc[1];
            float[] frac = mFreeCanvas.pixelToFraction(localX, localY);
            DesktopItemStore.pinAppAt(this, app, frac[0], frac[1]);
            CharSequence title = app.title != null ? app.title : "";
            Toast.makeText(
                    this,
                    getString(R.string.desktop_app_pinned_toast, title),
                    Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onCancelDragAppToDesktop() {
        mDrawerDragApp = null;
        if (mDragGhost != null) {
            mDragGhost.setVisibility(View.GONE);
        }
        hideSnapBar();
        if (mLauncherCard != null && mAppDrawerShown) {
            mLauncherCard.animate().alpha(1f).setDuration(100).start();
        }
    }

    private void positionDragGhost(float rawX, float rawY) {
        if (mDragGhost == null || mDragLayer == null) return;
        int[] dlLoc = new int[2];
        mDragLayer.getLocationOnScreen(dlLoc);
        int ghostW = mDragGhost.getWidth() > 0
                ? mDragGhost.getWidth()
                : Math.round(76 * getResources().getDisplayMetrics().density);
        int ghostH = mDragGhost.getHeight() > 0
                ? mDragGhost.getHeight()
                : Math.round(86 * getResources().getDisplayMetrics().density);

        float x = rawX - dlLoc[0] - ghostW / 2f;
        float y = rawY - dlLoc[1] - ghostH / 2f;
        mDragGhost.setTranslationX(x);
        mDragGhost.setTranslationY(y);
    }

    @Override
    public void onToggleDesktopPin(@NonNull AppInfo app) {
        DesktopItemStore.toggleAppPin(this, app);
    }

    @Override
    public boolean isDesktopPinned(@NonNull AppInfo app) {
        return DesktopItemStore.isAppPinned(this, app);
    }

    @Override
    public void onStartMenuFooterAction(@NonNull DesktopCommandPalette.CommandAction action) {
        handleCommandAction(action);
    }

    @Override
    public void onRequestCloseLauncher() {
        showAppDrawer(false);
    }

    // ---- DesktopCommandPalette.Callbacks ----

    @Override
    public void onPaletteLaunchApp(
            @NonNull AppInfo app,
            @NonNull DesktopWindowManager.WindowPreset preset) {
        launchAppWithPreset(app, preset, null);
    }

    @Override
    public void onPaletteOpenDesktopFolder(@NonNull String folderId) {
        onOpenDesktopFolder(folderId);
    }

    @Override
    public void onPaletteOpenDrawerFolder(@NonNull DrawerFolderInfo folderInfo) {
        dismissAllOverlays();
        DrawerFolderDialog.show(this, folderInfo);
    }

    @Override
    public void onPaletteOpenPinnedFile(@NonNull DesktopFileEntry entry) {
        onOpenDesktopPinnedFile(entry);
    }

    @Override
    public void onPaletteAction(@NonNull DesktopCommandPalette.CommandAction action) {
        handleCommandAction(action);
    }

    @Override
    public void onPaletteDismiss() {
        showCommandPalette(false, false);
    }

    // ---- DesktopFolderDialog.Callbacks ----

    @Override
    public void onLaunchAppFromDesktopFolder(
            @NonNull AppInfo app,
            @NonNull DesktopWindowManager.WindowPreset preset) {
        launchAppWithPreset(app, preset, null);
    }

    // ---- DockerStatusCenterPopup.Callbacks ----

    @Override
    public void onOpenAddWidget() {
        dismissAllOverlays();
        DockerWidgetPickerDialog.show(this, info -> {
            beginBindDesktopWidget(info);
            return kotlin.Unit.INSTANCE;
        });
    }

    @Override
    public void onOpenWallpaperSettings() {
        dismissAllOverlays();
        DockerWallpaperDialog.show(this, this);
    }

    @Override
    public void onOpenFileManager() {
        dismissAllOverlays();
        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY) {
            DesktopOverlayService.ensureStarted(this, displayId, false);
        }
        int[] insets = getSystemInsets();
        DesktopItemStore.openFileManager(this, insets[0], insets[1], insets[2], insets[3]);
    }

    @Override
    public void onOpenDesktopPermissions() {
        dismissAllOverlays();
        DesktopPermissionsDialog.show(this);
    }

    @Override
    public void onOpenHomeSettings() {
        dismissAllOverlays();
        Intent intent = new Intent(this, SettingsActivity.class);
        intent.putExtra(SettingsActivity.EXTRA_FRAGMENT,
                "app.murinelauncher.settings.SettingsHomeFragment");
        try {
            startActivity(intent, buildExternalDisplayOptionsBundle());
        } catch (Throwable ignored) {
            try {
                startActivity(intent);
            } catch (Throwable ignored2) {
            }
        }
    }

    @Override
    public void onOpenDownloads() {
        dismissAllOverlays();
        int[] insets = getSystemInsets();
        DesktopItemStore.openSystemDownloads(this, insets[0], insets[1], insets[2], insets[3]);
    }

    @Override
    public void onOpenScreenshots() {
        dismissAllOverlays();
        int[] insets = getSystemInsets();
        DesktopItemStore.openSystemScreenshots(this, insets[0], insets[1], insets[2], insets[3]);
    }

    @Override
    public void onPinFileToDesktop() {
        mLastContextClickXFrac = -1f;
        mLastContextClickYFrac = -1f;
        requestPinFileToDesktop();
    }

    @Override
    public void onOpenSoundSettings() {
        dismissAllOverlays();
        openSystemSettingsAction(Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_SETTINGS);
    }

    @Override
    public void onOpenDisplaySettings() {
        dismissAllOverlays();
        openSystemSettingsAction(Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SETTINGS);
    }

    @Override
    public void onDesktopDimChanged() {
        refreshDesktopAppearance();
    }

    @Override
    public void onLockAndExit() {
        lockAndExitDockerMode();
    }

    @Override
    public void onDismissStatusCenter() {
        showStatusCenter(false);
    }

    // ---- DockerWallpaperDialog.HostCallbacks ----

    @Override
    public void onRequestPickDesktopWallpaperPhoto() {
        Intent intent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
            intent.setType("image/*");
        } else {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(
                    intent, REQUEST_DOCKER_WALLPAPER, buildExternalDisplayOptionsBundle());
        } catch (Throwable t) {
            onRequestPickDesktopWallpaperFile();
        }
    }

    @Override
    public void onRequestPickDesktopWallpaperFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(
                    intent, REQUEST_DOCKER_WALLPAPER, buildExternalDisplayOptionsBundle());
        } catch (Throwable t) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.addCategory(Intent.CATEGORY_OPENABLE);
            fallback.setType("image/*");
            fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivityForResult(
                        fallback, REQUEST_DOCKER_WALLPAPER, buildExternalDisplayOptionsBundle());
            } catch (Throwable t2) {
                Toast.makeText(
                        this, R.string.docker_wallpaper_failed_toast, Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    public void onRequestSystemWallpaper() {
        Intent setWallpaper = new Intent(Intent.ACTION_SET_WALLPAPER);
        try {
            startActivity(
                    Intent.createChooser(setWallpaper, getString(R.string.docker_wallpaper_system_btn)),
                    buildExternalDisplayOptionsBundle());
        } catch (Throwable t) {
            Toast.makeText(this, R.string.docker_wallpaper_failed_toast, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDesktopAppearanceChanged() {
        refreshDesktopAppearance();
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        DesktopItemStore.getDefaultHomeDirectory(this);
        DesktopPermissionsDialog.refreshIfShowing();
        int displayId = DesktopWindowManager.getDisplayId(this);
        if (displayId != Display.DEFAULT_DISPLAY) {
            DesktopOverlayService.ensureStarted(this, displayId, true);
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == DesktopPermissionsDialog.REQUEST_ROLE_HOME) {
            DesktopPermissionsDialog.refreshIfShowing();
            return;
        }

        if (requestCode == REQUEST_WIDGET_BIND || requestCode == REQUEST_WIDGET_CONFIGURE) {
            int widgetId = mPendingWidgetId;
            AppWidgetProviderInfo info = mPendingWidgetInfo;
            mPendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
            mPendingWidgetInfo = null;
            if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID || info == null) return;

            if (resultCode == RESULT_OK) {
                if (requestCode == REQUEST_WIDGET_BIND) {
                    completeOrConfigureWidget(widgetId, info);
                } else {
                    commitDesktopWidget(widgetId, info);
                }
            } else {
                try {
                    mDockerWidgetHost.deleteAppWidgetId(widgetId);
                } catch (Throwable ignored) {
                }
            }
            return;
        }

        if (resultCode != RESULT_OK || data == null) {
            if (requestCode == REQUEST_RELINK_DESKTOP_DIR) mPendingRelinkDirId = null;
            if (requestCode == REQUEST_IMPORT_TO_LOCAL_HOME_DIR) mPendingLocalImportDir = null;
            return;
        }

        if (requestCode == REQUEST_CREATE_DESKTOP_DIR) {
            Uri treeUri = data.getData();
            if (treeUri == null) return;
            DesktopDirectoryEntry created = DesktopItemStore.addDirectoryFromTreeUri(
                    this, treeUri, mLastContextClickXFrac, mLastContextClickYFrac);
            mLastContextClickXFrac = -1f;
            mLastContextClickYFrac = -1f;
            Toast.makeText(
                    this,
                    getString(R.string.desktop_dir_created_toast, created.getTitle()),
                    Toast.LENGTH_SHORT).show();
            return;
        }

        if (requestCode == REQUEST_RELINK_DESKTOP_DIR) {
            String dirId = mPendingRelinkDirId;
            mPendingRelinkDirId = null;
            Uri treeUri = data.getData();
            if (dirId != null && treeUri != null) {
                DesktopItemStore.relinkDirectoryTreeUri(this, dirId, treeUri);
            }
            return;
        }

        if (requestCode == REQUEST_IMPORT_TO_LOCAL_HOME_DIR) {
            File targetDir = mPendingLocalImportDir;
            mPendingLocalImportDir = null;
            Uri sourceUri = data.getData();
            if (targetDir == null || sourceUri == null) return;

            final String displayName = queryDisplayName(sourceUri);
            final InputStream opened;
            try {
                opened = getContentResolver().openInputStream(sourceUri);
            } catch (Throwable t) {
                return;
            }
            if (opened == null) return;

            Executors.UI_HELPER_EXECUTOR.execute(() -> {
                File dest = new File(targetDir, displayName);
                try (InputStream in = opened; FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[16 * 1024];
                    int read;
                    while ((read = in.read(buf)) > 0) {
                        out.write(buf, 0, read);
                    }
                    out.flush();
                } catch (Throwable ignored) {
                }
                Executors.MAIN_EXECUTOR.execute(DesktopDirectoryDialog::refreshIfShowing);
            });
            return;
        }

        if (requestCode == REQUEST_DOCKER_WALLPAPER) {
            Uri uri = data.getData();
            if (uri == null && data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                uri = data.getClipData().getItemAt(0).getUri();
            }
            if (uri == null) return;

            final InputStream openedStream;
            try {
                openedStream = DockerWallpaperStore.openInputStreamFromCaller(this, uri);
            } catch (Throwable t) {
                Toast.makeText(
                        this, R.string.docker_wallpaper_failed_toast, Toast.LENGTH_SHORT).show();
                return;
            }

            Executors.UI_HELPER_EXECUTOR.execute(() -> {
                boolean ok;
                try {
                    DockerWallpaperStore.importFromStream(SecondaryDisplayLauncher.this, openedStream);
                    ok = true;
                } catch (Throwable t) {
                    ok = false;
                }
                final boolean succeeded = ok;
                Executors.MAIN_EXECUTOR.execute(() -> {
                    if (isDestroyed()) return;
                    Toast.makeText(
                            SecondaryDisplayLauncher.this,
                            succeeded
                                    ? R.string.docker_wallpaper_saved_toast
                                    : R.string.docker_wallpaper_failed_toast,
                            Toast.LENGTH_SHORT).show();
                });
            });
            return;
        }

        if (requestCode == REQUEST_PIN_DESKTOP_FILE) {
            Uri uri = data.getData();
            if (uri == null) return;
            DesktopFileEntry pinned = DesktopItemStore.pinFileFromUri(
                    this, uri, mLastContextClickXFrac, mLastContextClickYFrac);
            mLastContextClickXFrac = -1f;
            mLastContextClickYFrac = -1f;
            Toast.makeText(
                    this,
                    getString(R.string.desktop_file_pinned_toast, pinned.getDisplayName()),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private String queryDisplayName(@NonNull Uri uri) {
        String name = "file_" + System.currentTimeMillis();
        try (Cursor c = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String queried = c.getString(idx);
                    if (queried != null && !queried.trim().isEmpty()) {
                        name = queried.replace("/", "_").replace("\\", "_");
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return name;
    }

    @Override
    public void onBackPressed() {
        if (finishAutoCancelActionMode()) {
            return;
        }
        if (handleEscapeKey()) {
            return;
        }
        dismissAllOverlays();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        DockerDisplayController.unregisterLauncherInstance(this);
        if (mScreenOffReceiverRegistered) {
            unregisterReceiver(mScreenOffReceiver);
            mScreenOffReceiverRegistered = false;
        }
        if (mBatteryReceiverRegistered) {
            unregisterReceiver(mBatteryReceiver);
            mBatteryReceiverRegistered = false;
        }
        if (mBluetoothReceiverRegistered) {
            unregisterReceiver(mBluetoothReceiver);
            mBluetoothReceiverRegistered = false;
        }
        if (mAppsView != null) {
            mAppsView.getAppsStore().removeUpdateListener(mAppsStoreListener);
        }
        if (mFreeCanvas != null) {
            mFreeCanvas.destroy();
        }
        DrawerFolderStore.removeListener(mFolderStoreListener);
        DockerWallpaperStore.removeListener(mWallpaperStoreListener);
        DockerNotificationRepository.removeListener(mNotificationListener);
        DockerWallpaperDialog.dismissActive();
        DockerWidgetPickerDialog.dismissActive();
        DesktopFolderDialog.dismissActive();
        DesktopDirectoryDialog.dismissActive();
        DesktopPermissionsDialog.dismissActive();
        DrawerFolderDialog.dismissActive();
        int displayId = DesktopWindowManager.getDisplayId(this);
        DockerDisplayController.unregisterActiveDisplay(this, displayId, mUserInitiatedExit);
        if (mModel != null) {
            mModel.removeCallbacks(this);
        }
    }

    public boolean isAppDrawerShown() {
        return mAppDrawerShown;
    }

    public boolean isCommandPaletteShown() {
        return mCommandPaletteShown;
    }

    public boolean isStatusCenterShown() {
        return mStatusCenterShown;
    }

    @Override
    public ActivityAllAppsContainerView<SecondaryDisplayLauncher> getAppsView() {
        return mAppsView;
    }

    @Override
    public BaseDragLayer getDragLayer() {
        return mDragLayer;
    }

    @Override
    public void bindIncrementalDownloadProgressUpdated(AppInfo app) {
        mAppsView.getAppsStore().updateProgressBar(app);
    }

    /**
     * Retained for XML/R8 compatibility.
     */
    public void onAppsButtonClicked(View v) {
        showAppDrawer(!mAppDrawerShown);
    }

    public void showCommandPalette(boolean show, boolean recentTasksMode) {
        if (mCommandPalette == null) return;
        if (!show && !mCommandPaletteShown) return;

        if (show) {
            if (mSnapBarShown) hideSnapBar();
            if (mAppDrawerShown) showAppDrawer(false);
            if (mStatusCenterShown) showStatusCenter(false);
            mCommandPaletteShown = true;
            mCommandPalette.animate().cancel();
            float slideOffset = -14f * getResources().getDisplayMetrics().density;
            mCommandPalette.setVisibility(View.VISIBLE);
            mCommandPalette.setAlpha(0f);
            mCommandPalette.setTranslationY(slideOffset);
            mCommandPalette.open(recentTasksMode);
            mCommandPalette.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(140)
                    .setInterpolator(mOverlayInterpolator)
                    .start();
        } else {
            mCommandPaletteShown = false;
            mCommandPalette.hideKeyboard();
            mCommandPalette.animate().cancel();
            float slideOffset = -12f * getResources().getDisplayMetrics().density;
            mCommandPalette.animate()
                    .alpha(0f)
                    .translationY(slideOffset)
                    .setDuration(110)
                    .setInterpolator(mOverlayInterpolator)
                    .withEndAction(() -> {
                        if (!mCommandPaletteShown) {
                            mCommandPalette.setVisibility(View.INVISIBLE);
                            mCommandPalette.setTranslationY(0f);
                        }
                    })
                    .start();
        }
    }

    public void showAppDrawer(boolean show) {
        if (show == mAppDrawerShown || mLauncherCard == null) {
            return;
        }
        if (show) {
            if (mSnapBarShown) hideSnapBar();
            if (mCommandPaletteShown) showCommandPalette(false, false);
            if (mStatusCenterShown) showStatusCenter(false);
        }

        mAppDrawerShown = show;
        mLauncherCard.animate().cancel();
        float slideOffset = 22f * getResources().getDisplayMetrics().density;

        if (show) {
            mLauncherCard.updateApps(mAppsView.getAppsStore().getApps());
            mLauncherCard.setVisibility(View.VISIBLE);
            mLauncherCard.setAlpha(0f);
            mLauncherCard.setTranslationY(slideOffset);
            mLauncherCard.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(180)
                    .setInterpolator(mOverlayInterpolator)
                    .withEndAction(() -> {
                        if (mAppDrawerShown && !mLauncherCard.isSearchFocused()) {
                            mLauncherCard.focusSearchInput(false);
                        }
                    })
                    .start();
        } else {
            hideSoftKeyboard();
            mLauncherCard.animate()
                    .alpha(0f)
                    .translationY(slideOffset)
                    .setDuration(140)
                    .setInterpolator(mOverlayInterpolator)
                    .withEndAction(() -> {
                        if (!mAppDrawerShown) {
                            mLauncherCard.setVisibility(View.INVISIBLE);
                            mLauncherCard.setTranslationY(0f);
                            mLauncherCard.clearSearch();
                        }
                    })
                    .start();
        }
    }

    public void showStatusCenter(boolean show) {
        if (show == mStatusCenterShown || mStatusCenterPopup == null) {
            return;
        }
        if (show) {
            if (mSnapBarShown) hideSnapBar();
            if (mCommandPaletteShown) showCommandPalette(false, false);
            if (mAppDrawerShown) showAppDrawer(false);
        }

        mStatusCenterShown = show;
        mStatusCenterPopup.animate().cancel();
        float slideOffset = -16f * getResources().getDisplayMetrics().density;

        if (show) {
            refreshStatusHud();
            mStatusCenterPopup.setVisibility(View.VISIBLE);
            mStatusCenterPopup.setAlpha(0f);
            mStatusCenterPopup.setTranslationY(slideOffset);
            mStatusCenterPopup.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(160)
                    .setInterpolator(mOverlayInterpolator)
                    .withEndAction(() -> {
                        if (mStatusCenterShown) {
                            mStatusCenterPopup.focusDefaultControl();
                        }
                    })
                    .start();
        } else {
            mStatusCenterPopup.animate()
                    .alpha(0f)
                    .translationY(slideOffset)
                    .setDuration(130)
                    .setInterpolator(mOverlayInterpolator)
                    .withEndAction(() -> {
                        if (!mStatusCenterShown) {
                            mStatusCenterPopup.setVisibility(View.INVISIBLE);
                            mStatusCenterPopup.setTranslationY(0f);
                        }
                    })
                    .start();
        }
    }

    @Override
    public void startBinding() {
        mDragController.cancelDrag();
    }

    @Override
    public void bindDeepShortcutMap(HashMap<ComponentKey, Integer> deepShortcutMap) {
        mPopupDataProvider.setDeepShortcutMap(deepShortcutMap);
    }

    @UiThread
    @Override
    public void bindAllApplications(AppInfo[] apps, int flags,
            Map<PackageUserKey, Integer> packageUserKeytoUidMap) {
        Preconditions.assertUIThread();
        AllAppsStore<SecondaryDisplayLauncher> appsStore = mAppsView.getAppsStore();
        appsStore.setApps(apps, flags, packageUserKeytoUidMap);
        if (mLauncherCard != null) {
            mLauncherCard.updateApps(apps);
        }
        if (mFreeCanvas != null) {
            mFreeCanvas.rebuildItems();
        }
        PopupContainerWithArrow.dismissInvalidPopup(this);
    }

    @Override
    public void bindExtraContainerItems(BgDataModel.FixedContainerItems item) {
        if (item.containerId == LauncherSettings.Favorites.CONTAINER_PREDICTION) {
            mSecondaryDisplayPredictions.setPredictedApps(item);
        }
    }

    @Override
    public StringCache getStringCache() {
        return mStringCache;
    }

    @Override
    public void bindStringCache(StringCache cache) {
        mStringCache = cache;
    }

    @Override
    @NonNull
    public PopupDataProvider getPopupDataProvider() {
        return mPopupDataProvider;
    }

    @Override
    public OnClickListener getItemOnClickListener() {
        return this::onIconClicked;
    }

    @Override
    public View.OnLongClickListener getAllAppsItemLongClickListener() {
        return v -> false;
    }

    private void onIconClicked(View v) {
        if (v == null || v.getWindowToken() == null) return;

        Object tag = v.getTag();
        if (tag instanceof ItemClickProxy) {
            ((ItemClickProxy) tag).onItemClicked(v);
        } else if (tag instanceof AppInfo) {
            launchAppWithPreset((AppInfo) tag, DesktopWindowManager.WindowPreset.CASCADE, v);
        } else if (tag instanceof ItemInfo) {
            ItemInfo item = (ItemInfo) tag;
            Intent intent;
            if (item instanceof ItemInfoWithIcon
                    && (((ItemInfoWithIcon) item).runtimeStatusFlags
                    & ItemInfoWithIcon.FLAG_INSTALL_SESSION_ACTIVE) != 0) {
                ItemInfoWithIcon appInfo = (ItemInfoWithIcon) item;
                intent = appInfo.getMarketIntent(this);
            } else {
                intent = item.getIntent();
            }
            if (intent == null) {
                throw new IllegalArgumentException("Input must have a valid intent");
            }
            startActivitySafely(v, intent, item);
        }
    }

    public void beginDragShared(View child, DragSource source, DragOptions options) {
        Object dragObject = child.getTag();
        if (!(dragObject instanceof ItemInfo)) {
            return;
        }
        beginDragShared(child, source, (ItemInfo) dragObject,
                new DragPreviewProvider(child), options);
    }

    private void beginDragShared(View child, DragSource source,
            ItemInfo dragObject, DragPreviewProvider previewProvider, DragOptions options) {
        float iconScale = 1f;
        if (child instanceof BubbleTextView) {
            FastBitmapDrawable icon = ((BubbleTextView) child).getIcon();
            if (icon != null) {
                iconScale = icon.getAnimatedScale();
            }
        }
        child.clearFocus();
        child.setPressed(false);
        if (child instanceof BubbleTextView) {
            ((BubbleTextView) child).clearPressedBackground();
        }
        DraggableView draggableView = child instanceof DraggableView ? (DraggableView) child : null;
        final View contentView = previewProvider.getContentView();
        final float scale;
        final Drawable drawable;
        if (contentView == null) {
            drawable = previewProvider.createDrawable();
            scale = previewProvider.getScaleAndPosition(drawable, mTempXY);
        } else {
            drawable = null;
            scale = previewProvider.getScaleAndPosition(contentView, mTempXY);
        }
        int dragLayerX = mTempXY[0];
        int dragLayerY = mTempXY[1];
        Rect dragRect = new Rect();
        if (draggableView != null) {
            draggableView.getSourceVisualDragBounds(dragRect);
            dragLayerY += dragRect.top;
        }
        if (contentView != null) {
            mDragController.startDrag(
                    contentView, draggableView, dragLayerX, dragLayerY, source, dragObject,
                    dragRect, scale * iconScale, scale, options);
        } else {
            mDragController.startDrag(
                    drawable, draggableView, dragLayerX, dragLayerY, source, dragObject,
                    dragRect, scale * iconScale, scale, options);
        }
    }

    @Override
    public void onDragStart(DropTarget.DragObject dragObject, DragOptions options) { }

    @Override
    public void onDragEnd() { }
}
