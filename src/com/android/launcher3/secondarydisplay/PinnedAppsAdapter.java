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

import static android.content.Context.MODE_PRIVATE;

import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.SharedPreferences.OnSharedPreferenceChangeListener;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Process;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.R;
import com.android.launcher3.allapps.AllAppsStore;
import com.android.launcher3.allapps.AppInfoComparator;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.pm.UserCache;
import com.android.launcher3.popup.SystemShortcut;
import com.android.launcher3.util.ComponentKey;
import com.android.launcher3.util.Executors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import app.murinelauncher.dockermode.DesktopDisplayMetrics;
import app.murinelauncher.dockermode.DesktopFileEntry;
import app.murinelauncher.dockermode.DesktopFolderEntry;
import app.murinelauncher.dockermode.DesktopItemStore;

/**
 * Adapter managing Desktop Mode canvas items: pinned app shortcuts, desktop folders,
 * and SAF-pinned file shortcuts with display-aware scaling and right-click context menus.
 */
public class PinnedAppsAdapter extends BaseAdapter implements OnSharedPreferenceChangeListener {

    private static final String PINNED_APPS_KEY = "pinned_apps";

    private static final int VIEW_TYPE_APP = 0;
    private static final int VIEW_TYPE_FOLDER = 1;
    private static final int VIEW_TYPE_FILE = 2;

    private final SecondaryDisplayLauncher mLauncher;
    private final OnClickListener mOnClickListener;
    private final OnLongClickListener mOnLongClickListener;
    private final SharedPreferences mPrefs;
    private final AllAppsStore<SecondaryDisplayLauncher> mAllAppsList;
    private final AppInfoComparator mAppNameComparator;

    private final Set<ComponentKey> mPinnedApps = new HashSet<>();
    private final ArrayList<AppInfo> mAppItems = new ArrayList<>();
    private final ArrayList<DesktopFolderEntry> mFolderItems = new ArrayList<>();
    private final ArrayList<DesktopFileEntry> mFileItems = new ArrayList<>();
    private final ArrayList<Object> mDisplayItems = new ArrayList<>();

    private final Runnable mDesktopStoreListener = this::createFilteredAppsList;

    public PinnedAppsAdapter(
            SecondaryDisplayLauncher launcher,
            AllAppsStore<SecondaryDisplayLauncher> allAppsStore,
            OnLongClickListener onLongClickListener) {
        mLauncher = launcher;
        mOnClickListener = launcher.getItemOnClickListener();
        mOnLongClickListener = onLongClickListener;
        mAllAppsList = allAppsStore;
        mPrefs = launcher.getSharedPreferences(PINNED_APPS_KEY, MODE_PRIVATE);
        mAppNameComparator = new AppInfoComparator(launcher);

        mAllAppsList.addUpdateListener(this::createFilteredAppsList);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (PINNED_APPS_KEY.equals(key)) {
            Executors.MODEL_EXECUTOR.submit(() -> {
                Set<ComponentKey> apps = prefs.getStringSet(key, Collections.emptySet())
                        .stream()
                        .map(this::parseComponentKey)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
                Executors.MAIN_EXECUTOR.submit(() -> {
                    mPinnedApps.clear();
                    mPinnedApps.addAll(apps);
                    createFilteredAppsList();
                });
            });
        }
    }

    @Override
    public int getViewTypeCount() {
        return 3;
    }

    @Override
    public int getItemViewType(int position) {
        Object item = mDisplayItems.get(position);
        if (item instanceof DesktopFolderEntry) return VIEW_TYPE_FOLDER;
        if (item instanceof DesktopFileEntry) return VIEW_TYPE_FILE;
        return VIEW_TYPE_APP;
    }

    @Override
    public int getCount() {
        return mDisplayItems.size();
    }

    @Override
    public Object getItem(int position) {
        return mDisplayItems.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View view, ViewGroup parent) {
        Object item = mDisplayItems.get(position);
        DesktopDisplayMetrics.Spec spec = DesktopDisplayMetrics.compute(mLauncher);

        if (item instanceof DesktopFolderEntry folder) {
            return bindFolderView(folder, parent, spec);
        }
        if (item instanceof DesktopFileEntry file) {
            return bindFileView(file, parent, spec);
        }

        AppInfo app = (AppInfo) item;
        BubbleTextView icon;
        if (view instanceof BubbleTextView) {
            icon = (BubbleTextView) view;
        } else {
            icon = (BubbleTextView) LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.app_icon, parent, false);
            icon.setLongPressTimeoutFactor(1f);
            icon.setFocusable(true);
            icon.setBackgroundResource(R.drawable.docker_focus_ring_bg);
        }
        int pad = spec.getCellVerticalPaddingPx();
        icon.setPadding(pad, pad, pad, pad);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, spec.getLabelTextSizeSp());
        icon.applyFromApplicationInfo(app);
        icon.setOnClickListener(mOnClickListener);
        icon.setOnLongClickListener(v -> {
            mLauncher.onShowDesktopAppContextMenu(v, app, "");
            return true;
        });
        icon.setOnGenericMotionListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS
                    && ev.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                mLauncher.onShowDesktopAppContextMenu(v, app, "");
                return true;
            }
            return false;
        });
        icon.setOnContextClickListener(v -> {
            mLauncher.onShowDesktopAppContextMenu(v, app, "");
            return true;
        });
        return icon;
    }

    private View bindFolderView(
            DesktopFolderEntry folder,
            ViewGroup parent,
            DesktopDisplayMetrics.Spec spec) {
        float density = parent.getResources().getDisplayMetrics().density;
        int iconBoxPx = spec.getIconSizePx();
        int pad = spec.getCellVerticalPaddingPx();

        LinearLayout cell = new LinearLayout(parent.getContext());
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(pad, pad, pad, pad);
        cell.setFocusable(true);
        cell.setClickable(true);
        cell.setBackgroundResource(R.drawable.docker_focus_ring_bg);
        cell.setTag(folder);

        FrameLayout badge = new FrameLayout(parent.getContext());
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(14f * density);
        bg.setColor(Color.parseColor("#CC1E2530"));
        bg.setStroke(Math.max(1, Math.round(density)), Color.parseColor("#44FFFFFF"));
        badge.setBackground(bg);
        badge.setPadding(
                Math.round(6 * density),
                Math.round(6 * density),
                Math.round(6 * density),
                Math.round(6 * density));
        cell.addView(badge, new LinearLayout.LayoutParams(iconBoxPx, iconBoxPx));

        // Up to 4 mini app icons inside folder preview
        List<AppInfo> previewApps = resolveFolderPreviewApps(folder);
        if (previewApps.isEmpty()) {
            TextView glyph = new TextView(parent.getContext());
            glyph.setText("F");
            glyph.setTextColor(Color.parseColor("#FF8AB4F8"));
            glyph.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            glyph.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            glyph.setGravity(Gravity.CENTER);
            badge.addView(glyph, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            GridLayout miniGrid = new GridLayout(parent.getContext());
            miniGrid.setColumnCount(2);
            miniGrid.setRowCount(2);
            int miniSize = Math.max(12, (iconBoxPx - Math.round(16 * density)) / 2);
            for (int i = 0; i < Math.min(4, previewApps.size()); i++) {
                ImageView iv = new ImageView(parent.getContext());
                iv.setImageDrawable(previewApps.get(i).newIcon(mLauncher));
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                glp.width = miniSize;
                glp.height = miniSize;
                int m = Math.round(1 * density);
                glp.setMargins(m, m, m, m);
                miniGrid.addView(iv, glp);
            }
            badge.addView(miniGrid, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        TextView label = new TextView(parent.getContext());
        label.setText(folder.getTitle());
        label.setTextColor(Color.WHITE);
        label.setShadowLayer(2f, 0f, 1f, Color.parseColor("#AA000000"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, spec.getLabelTextSizeSp());
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Math.round(5 * density);
        cell.addView(label, llp);

        cell.setOnClickListener(v -> mLauncher.onOpenDesktopFolder(folder.getId()));
        cell.setOnLongClickListener(v -> {
            mLauncher.onShowDesktopFolderContextMenu(v, folder);
            return true;
        });
        cell.setOnGenericMotionListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS
                    && ev.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                mLauncher.onShowDesktopFolderContextMenu(v, folder);
                return true;
            }
            return false;
        });
        cell.setOnContextClickListener(v -> {
            mLauncher.onShowDesktopFolderContextMenu(v, folder);
            return true;
        });
        return cell;
    }

    private View bindFileView(
            DesktopFileEntry file,
            ViewGroup parent,
            DesktopDisplayMetrics.Spec spec) {
        float density = parent.getResources().getDisplayMetrics().density;
        int iconBoxPx = spec.getIconSizePx();
        int pad = spec.getCellVerticalPaddingPx();

        LinearLayout cell = new LinearLayout(parent.getContext());
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(pad, pad, pad, pad);
        cell.setFocusable(true);
        cell.setClickable(true);
        cell.setBackgroundResource(R.drawable.docker_focus_ring_bg);
        cell.setTag(file);

        String ext = extractExtension(file.getDisplayName());
        TextView docBadge = new TextView(parent.getContext());
        docBadge.setText(ext);
        docBadge.setTextColor(Color.WHITE);
        docBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        docBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        docBadge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(14f * density);
        bg.setColor(badgeColorForExtension(ext));
        bg.setStroke(Math.max(1, Math.round(density)), Color.parseColor("#44FFFFFF"));
        docBadge.setBackground(bg);
        cell.addView(docBadge, new LinearLayout.LayoutParams(iconBoxPx, iconBoxPx));

        TextView label = new TextView(parent.getContext());
        label.setText(file.getDisplayName());
        label.setTextColor(Color.WHITE);
        label.setShadowLayer(2f, 0f, 1f, Color.parseColor("#AA000000"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, spec.getLabelTextSizeSp());
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Math.round(5 * density);
        cell.addView(label, llp);

        cell.setOnClickListener(v -> mLauncher.onOpenDesktopPinnedFile(file));
        cell.setOnLongClickListener(v -> {
            mLauncher.onShowDesktopFileContextMenu(v, file);
            return true;
        });
        cell.setOnGenericMotionListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS
                    && ev.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                mLauncher.onShowDesktopFileContextMenu(v, file);
                return true;
            }
            return false;
        });
        cell.setOnContextClickListener(v -> {
            mLauncher.onShowDesktopFileContextMenu(v, file);
            return true;
        });
        return cell;
    }

    private List<AppInfo> resolveFolderPreviewApps(DesktopFolderEntry folder) {
        AppInfo[] all = mAllAppsList.getApps();
        if (all == null || all.length == 0 || folder.getAppKeys().isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, AppInfo> map = new HashMap<>();
        for (AppInfo app : all) {
            if (app == null || isPrivateProfileUser(app.user)) continue;
            String key = DesktopItemStore.buildAppKey(mLauncher, app);
            if (key != null) map.put(key, app);
        }
        List<AppInfo> out = new ArrayList<>();
        for (String key : folder.getAppKeys()) {
            AppInfo match = map.get(key);
            if (match != null) {
                out.add(match);
                if (out.size() >= 4) break;
            }
        }
        return out;
    }

    private static String extractExtension(String name) {
        if (name == null) return "FILE";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            String ext = name.substring(dot + 1).trim().toUpperCase(Locale.ROOT);
            if (ext.length() <= 4) return ext;
        }
        return "FILE";
    }

    private static int badgeColorForExtension(String ext) {
        return switch (ext) {
            case "PDF" -> Color.parseColor("#CC8B2635");
            case "PNG", "JPG", "JPEG", "WEBP", "HEIC" -> Color.parseColor("#CC215A6D");
            case "TXT", "MD", "DOC", "DOCX" -> Color.parseColor("#CC2C497F");
            case "MP3", "FLAC", "WAV", "MP4", "MKV" -> Color.parseColor("#CC5A3378");
            default -> Color.parseColor("#CC2B3442");
        };
    }

    private void createFilteredAppsList() {
        mAppItems.clear();
        mPinnedApps.stream().map(mAllAppsList::getApp)
                .filter(Objects::nonNull).forEach(mAppItems::add);
        mAppItems.sort(mAppNameComparator);

        mFolderItems.clear();
        mFolderItems.addAll(DesktopItemStore.loadFolders(mLauncher));

        mFileItems.clear();
        mFileItems.addAll(DesktopItemStore.loadFiles(mLauncher));

        mDisplayItems.clear();
        mDisplayItems.addAll(mFolderItems);
        mDisplayItems.addAll(mFileItems);
        mDisplayItems.addAll(mAppItems);

        notifyDataSetChanged();
    }

    public void init() {
        mPrefs.registerOnSharedPreferenceChangeListener(this);
        DesktopItemStore.addListener(mDesktopStoreListener);
        onSharedPreferenceChanged(mPrefs, PINNED_APPS_KEY);
    }

    public void destroy() {
        mPrefs.unregisterOnSharedPreferenceChangeListener(this);
        DesktopItemStore.removeListener(mDesktopStoreListener);
    }

    private boolean isPrivateProfileUser(UserHandle user) {
        return user != null && UserCache.INSTANCE.get(mLauncher).getUserInfo(user).isPrivate();
    }

    public void update(ItemInfo info, Function<ComponentKey, Boolean> op) {
        if (info == null || isPrivateProfileUser(info.user)) {
            return;
        }
        ComponentKey key = new ComponentKey(info.getTargetComponent(), info.user);
        if (op.apply(key)) {
            createFilteredAppsList();
            Set<ComponentKey> copy = new HashSet<>(mPinnedApps);
            Executors.MODEL_EXECUTOR.submit(() ->
                    mPrefs.edit().putStringSet(PINNED_APPS_KEY,
                                    copy.stream().map(this::encode).collect(Collectors.toSet()))
                            .apply());
        }
    }

    private ComponentKey parseComponentKey(String string) {
        try {
            String[] parts = string.split("#");
            UserHandle user;
            if (parts.length > 2) {
                user = UserCache.INSTANCE.get(mLauncher)
                        .getUserForSerialNumber(Long.parseLong(parts[2]));
            } else {
                user = Process.myUserHandle();
            }
            if (user == null || isPrivateProfileUser(user)) {
                return null;
            }
            ComponentName cn = ComponentName.unflattenFromString(parts[0]);
            return new ComponentKey(cn, user);
        } catch (Exception e) {
            return null;
        }
    }

    private String encode(ComponentKey key) {
        return key.componentName.flattenToShortString() + "#"
                + UserCache.INSTANCE.get(mLauncher).getSerialNumberForUser(key.user);
    }

    public SystemShortcut getSystemShortcut(ItemInfo info, View originalView) {
        if (info == null || isPrivateProfileUser(info.user)) {
            return null;
        }
        return new PinUnPinShortcut(mLauncher, info, originalView,
                mPinnedApps.contains(new ComponentKey(info.getTargetComponent(), info.user)));
    }

    public void addPinnedApp(ItemInfo info) {
        update(info, mPinnedApps::add);
    }

    public boolean isPinned(ItemInfo info) {
        if (info == null || info.getTargetComponent() == null || isPrivateProfileUser(info.user)) {
            return false;
        }
        return mPinnedApps.contains(new ComponentKey(info.getTargetComponent(), info.user));
    }

    public void togglePinnedApp(ItemInfo info) {
        if (isPinned(info)) {
            update(info, mPinnedApps::remove);
        } else {
            update(info, mPinnedApps::add);
        }
    }

    private class PinUnPinShortcut extends SystemShortcut<SecondaryDisplayLauncher> {

        private final boolean mIsPinned;

        PinUnPinShortcut(SecondaryDisplayLauncher target, ItemInfo info, View originalView,
                boolean isPinned) {
            super(isPinned ? R.drawable.ic_remove_no_shadow : R.drawable.ic_pin,
                    isPinned ? R.string.remove_drop_target_label : R.string.action_add_to_workspace,
                    target, info, originalView);
            mIsPinned = isPinned;
        }

        @Override
        public void onClick(View view) {
            if (mIsPinned) {
                update(mItemInfo, mPinnedApps::remove);
            } else {
                update(mItemInfo, mPinnedApps::add);
            }
            AbstractFloatingView.closeAllOpenViews(mLauncher);
        }
    }
}
