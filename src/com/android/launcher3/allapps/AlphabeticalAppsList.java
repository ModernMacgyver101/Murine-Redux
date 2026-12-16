/*
 * Copyright (C) 2015 The Android Open Source Project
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
package com.android.launcher3.allapps;

import static android.multiuser.Flags.enableMovingContentIntoPrivateSpace;

import static com.android.launcher3.allapps.BaseAllAppsAdapter.VIEW_TYPE_BOTTOM_VIEW_TO_SCROLL_TO;
import static com.android.launcher3.allapps.BaseAllAppsAdapter.VIEW_TYPE_MASK_PRIVATE_SPACE_HEADER;
import static com.android.launcher3.allapps.SectionDecorationInfo.ROUND_BOTTOM_LEFT;
import static com.android.launcher3.allapps.SectionDecorationInfo.ROUND_BOTTOM_RIGHT;
import static com.android.launcher3.allapps.SectionDecorationInfo.ROUND_NOTHING;
import static com.android.launcher3.icons.BitmapInfo.FLAG_NO_BADGE;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_PRIVATE_SPACE_PREINSTALLED_APPS_COUNT;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_PRIVATE_SPACE_USER_INSTALLED_APPS_COUNT;

import android.content.Context;
import android.os.UserHandle;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.util.Log;

import app.murinelauncher.drawerfolders.DrawerFolder;
import app.murinelauncher.drawerfolders.DrawerFolderInfo;
import app.murinelauncher.drawerfolders.DrawerFolderStore;
import app.murinelauncher.settings.hiddenapps.HiddenAppsRepository;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.recyclerview.widget.DiffUtil;

import com.android.launcher3.Flags;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem;
import com.android.launcher3.compat.AlphabeticIndexCompat;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.PrivateSpaceInstallAppButtonInfo;
import com.android.launcher3.util.LabelComparator;
import com.android.launcher3.views.ActivityContext;

import java.io.PrintWriter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The alphabetically sorted list of applications.
 *
 * @param <T> Type of context inflating this view.
 */
public class AlphabeticalAppsList<T extends Context & ActivityContext> implements
        AllAppsStore.OnUpdateListener {

    public static final String TAG = "AlphabeticalAppsList";
    public static final String PRIVATE_SPACE_PACKAGE = "com.android.privatespace";

    private final WorkProfileManager mWorkProviderManager;

    private final PrivateProfileManager mPrivateProviderManager;

    /**
     * Info about a fast scroller section, depending if sections are merged, the fast scroller
     * sections will not be the same set as the section headers.
     */
    public static class FastScrollSectionInfo {
        // The section name
        public final CharSequence sectionName;
        // The item position
        public final int position;
        // The view id associated with this section
        public int id = -1;

        public FastScrollSectionInfo(CharSequence sectionName, int position) {
            this.sectionName = sectionName;
            this.position = position;
        }

        public void setId(int id) {
            this.id = id;
        }
    }


    private final T mActivityContext;

    // The set of apps from the system
    private final List<AppInfo> mApps = new ArrayList<>();
    private final List<AppInfo> mPrivateApps = new ArrayList<>();
    @Nullable
    private final AllAppsStore<T> mAllAppsStore;

    // The number of results in current adapter
    private int mAccessibilityResultsCount = 0;
    // The current set of adapter items
    private final ArrayList<AdapterItem> mAdapterItems = new ArrayList<>();
    // The set of sections that we allow fast-scrolling to (includes non-merged sections)
    private final List<FastScrollSectionInfo> mFastScrollerSections = new ArrayList<>();

    // The of ordered component names as a result of a search query
    private final ArrayList<AdapterItem> mSearchResults = new ArrayList<>();
    private final SpannableString mPrivateProfileAppScrollerBadge;
    private final SpannableString mPrivateProfileDividerBadge;
    private BaseAllAppsAdapter<T> mAdapter;
    private AppInfoComparator mAppNameComparator;
    private final LabelComparator mLabelComparator = new LabelComparator();
    @Nullable
    private AlphabeticIndexCompat mAlphabeticIndex;
    private int mNumAppsPerRowAllApps;
    private int mNumAppRowsInAdapter;
    private Predicate<ItemInfo> mItemFilter;

    public AlphabeticalAppsList(Context context, @Nullable AllAppsStore<T> appsStore,
            WorkProfileManager workProfileManager, PrivateProfileManager privateProfileManager) {
        mAllAppsStore = appsStore;
        mActivityContext = ActivityContext.lookupContext(context);
        mAppNameComparator = new AppInfoComparator(context);
        mWorkProviderManager = workProfileManager;
        mPrivateProviderManager = privateProfileManager;
        mNumAppsPerRowAllApps = mActivityContext.getDeviceProfile().numShownAllAppsColumns;
        if (mAllAppsStore != null) {
            mAllAppsStore.addUpdateListener(this);
        }
        mPrivateProfileAppScrollerBadge = new SpannableString(" ");
        mPrivateProfileAppScrollerBadge.setSpan(new ImageSpan(context, true/*Flags.letterFastScroller()*/
                        ? R.drawable.ic_private_profile_letter_list_fast_scroller_badge :
                        R.drawable.ic_private_profile_app_scroller_badge, ImageSpan.ALIGN_CENTER),
                0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        mPrivateProfileDividerBadge = new SpannableString(" ");
        mPrivateProfileDividerBadge.setSpan(new ImageSpan(context,
                        R.drawable.ic_private_profile_divider_badge, ImageSpan.ALIGN_CENTER),
                0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** Set the number of apps per row when device profile changes. */
    public void setNumAppsPerRowAllApps(int numAppsPerRow) {
        mNumAppsPerRowAllApps = numAppsPerRow;
    }

    public void updateItemFilter(Predicate<ItemInfo> itemFilter) {
        this.mItemFilter = itemFilter;
        onAppsUpdated();
    }

    /**
     * Sets the adapter to notify when this dataset changes.
     */
    public void setAdapter(BaseAllAppsAdapter<T> adapter) {
        mAdapter = adapter;
    }

    /**
     * Returns fast scroller sections of all the current filtered applications.
     */
    public List<FastScrollSectionInfo> getFastScrollerSections() {
        return mFastScrollerSections;
    }

    /**
     * Returns the current filtered list of applications broken down into their sections.
     */
    public ArrayList<AdapterItem> getAdapterItems() {
        return mAdapterItems;
    }

    /**
     * Returns the child adapter item with IME launch focus.
     */
    public AdapterItem getFocusedChild() {
        if (mAdapterItems.size() == 0 || getFocusedChildIndex() == -1) {
            return null;
        }
        return mAdapterItems.get(getFocusedChildIndex());
    }

    /**
     * Returns the index of the child with IME launch focus.
     */
    public int getFocusedChildIndex() {
        for (AdapterItem item : mAdapterItems) {
            if (item.isCountedForAccessibility()) {
                return mAdapterItems.indexOf(item);
            }
        }
        return -1;
    }

    /**
     * Returns the number of rows of applications
     */
    public int getNumAppRows() {
        return mNumAppRowsInAdapter;
    }

    /**
     * Returns the number of applications in this list.
     */
    public int getNumFilteredApps() {
        return mAccessibilityResultsCount;
    }

    /**
     * Returns whether there are search results which will hide the A-Z list.
     */
    public boolean hasSearchResults() {
        return !mSearchResults.isEmpty();
    }

    /**
     * Sets results list for search
     */
    public boolean setSearchResults(ArrayList<AdapterItem> results) {
        if (Objects.equals(results, mSearchResults)) {
            return false;
        }
        mSearchResults.clear();
        if (results != null) {
            mSearchResults.addAll(results);
        }
        updateAdapterItems();
        return true;
    }

    /**
     * Updates internals when the set of apps are updated.
     */
    @Override
    public void onAppsUpdated() {
        // Don't update apps when the private profile animations are running, otherwise the motion
        // is canceled.
        if (mAllAppsStore == null || (mPrivateProviderManager != null &&
                mPrivateProviderManager.getAnimationRunning())) {
            return;
        }
        // Sort the list of apps
        mApps.clear();
        mPrivateApps.clear();

        Stream<AppInfo> appSteam = Stream.of(mAllAppsStore.getApps());
        Stream<AppInfo> privateAppStream = Stream.of(mAllAppsStore.getApps());

        // Keep hidden apps off the grid whilst still kept in the model (makes them searchable if option enabled)
        Set<String> hiddenComponents = HiddenAppsRepository.getHiddenComponents(mActivityContext);
        if (!hiddenComponents.isEmpty()) {
            Predicate<AppInfo> notHidden = info -> !hiddenComponents.contains(info.componentName.flattenToString());
            appSteam = appSteam.filter(notHidden);
            // Hidden apps should probably not cover private space apps (I suppose)
            //privateAppStream = privateAppStream.filter(notHidden);
        }

        if (!hasSearchResults() && mItemFilter != null) {
            appSteam = appSteam.filter(mItemFilter);
            if (mPrivateProviderManager != null) {
                privateAppStream = privateAppStream
                        .filter(mPrivateProviderManager.getItemInfoMatcher());
            }
        }
        appSteam = appSteam.sorted(mAppNameComparator);
        privateAppStream = privateAppStream.sorted(mAppNameComparator);

        // As a special case for some languages (currently only Simplified Chinese), we may need to
        // coalesce sections
        Locale curLocale = mActivityContext.getResources().getConfiguration().locale;
        boolean localeRequiresSectionSorting = curLocale.equals(Locale.SIMPLIFIED_CHINESE);
        if (localeRequiresSectionSorting) {
            // Compute the section headers. We use a TreeMap with the section name comparator to
            // ensure that the sections are ordered when we iterate over it later
            appSteam = appSteam.collect(Collectors.groupingBy(
                    info -> info.sectionName,
                    () -> new TreeMap<>(new LabelComparator()),
                    Collectors.toCollection(ArrayList::new)))
                    .values()
                    .stream()
                    .flatMap(ArrayList::stream);
        }

        appSteam.forEachOrdered(mApps::add);
        privateAppStream.forEachOrdered(mPrivateApps::add);
        // Recompose the set of adapter items from the current set of apps
        if (mSearchResults.isEmpty()) {
            updateAdapterItems();
        }
    }

    /**
     * Updates the set of filtered apps with the current filter. At this point, we expect
     * mCachedSectionNames to have been calculated for the set of all apps in mApps.
     */
    public void updateAdapterItems() {
        List<AdapterItem> oldItems = new ArrayList<>(mAdapterItems);
        // Prepare to update the list of sections, filtered apps, etc.
        mFastScrollerSections.clear();
        Log.d(TAG, "Clearing FastScrollerSections.");
        mAdapterItems.clear();
        mAccessibilityResultsCount = 0;

        // Recreate the filtered and sectioned apps (for convenience for the grid layout) from the
        // ordered set of sections
        if (hasSearchResults()) {
            mAdapterItems.addAll(mSearchResults);
        } else {
            int position = 0;
            boolean addApps = true;
            if (mWorkProviderManager != null) {
                position += mWorkProviderManager.addWorkItems(mAdapterItems);
                addApps = mWorkProviderManager.shouldShowWorkApps();
            }
            if (addApps) {
                if (/* education card was added */ position == 1) {
                    // Add work educard section with "info icon" at 0th position.
                    mFastScrollerSections.add(new FastScrollSectionInfo(
                            mActivityContext.getResources().getString(
                                    R.string.work_profile_edu_section), 0));
                    Log.d(TAG, "Adding FastScrollSection for work edu card.");
                }
                position = addAppsWithSections(mApps, position);
            }
            if (Flags.enablePrivateSpace()) {
                position = addPrivateSpaceItems(position);
            }
            if (!mFastScrollerSections.isEmpty()) {
                // After all the adapterItems are added, add a view to the bottom so that user can
                // scroll all the way down.
                mAdapterItems.add(new AdapterItem(VIEW_TYPE_BOTTOM_VIEW_TO_SCROLL_TO));
                mFastScrollerSections.add(new FastScrollSectionInfo(
                        mFastScrollerSections.get(mFastScrollerSections.size() - 1).sectionName,
                        position++));
                Log.d(TAG, "Adding FastScrollSection duplicate to scroll to the bottom.");
            }
        }
        mAccessibilityResultsCount = (int) mAdapterItems.stream()
                .filter(AdapterItem::isCountedForAccessibility).count();

        if (mNumAppsPerRowAllApps != 0) {
            // Update the number of rows in the adapter after we do all the merging (otherwise, we
            // would have to shift the values again)
            int numAppsInSection = 0;
            int numAppsInRow = 0;
            int rowIndex = -1;
            for (AdapterItem item : mAdapterItems) {
                item.rowIndex = 0;
                if (BaseAllAppsAdapter.isDividerViewType(item.viewType)
                        || BaseAllAppsAdapter.isPrivateSpaceHeaderView(item.viewType)
                        || BaseAllAppsAdapter.isPrivateSpaceSysAppsDividerView(item.viewType)) {
                    numAppsInSection = 0;
                } else if (BaseAllAppsAdapter.isIconViewType(item.viewType)) {
                    if (numAppsInSection % mNumAppsPerRowAllApps == 0) {
                        numAppsInRow = 0;
                        rowIndex++;
                    }
                    item.rowIndex = rowIndex;
                    item.rowAppIndex = numAppsInRow;
                    numAppsInSection++;
                    numAppsInRow++;
                }
            }
            mNumAppRowsInAdapter = rowIndex + 1;
        }

        if (mAdapter != null) {
            DiffUtil.calculateDiff(new MyDiffCallback(oldItems, mAdapterItems), false)
                    .dispatchUpdatesTo(mAdapter);
        }
    }

    int addPrivateSpaceItems(int position) {
        if (mPrivateProviderManager != null
                && !mPrivateProviderManager.isPrivateSpaceHidden()
                && !mPrivateApps.isEmpty()) {
            // Always add PS Header if Space is present and visible.
            position = mPrivateProviderManager.addPrivateSpaceHeader(mAdapterItems);
            Log.d(TAG, "Adding FastScrollSection for Private Space header. ");
            mFastScrollerSections.add(new FastScrollSectionInfo(
                    mPrivateProfileAppScrollerBadge, position));
            int privateSpaceState = mPrivateProviderManager.getCurrentState();
            switch (privateSpaceState) {
                case PrivateProfileManager.STATE_DISABLED:
                case PrivateProfileManager.STATE_TRANSITION:
                    break;
                case PrivateProfileManager.STATE_ENABLED:
                    // Add PS Apps only in Enabled State.
                    position = addPrivateSpaceApps(position);
                    break;
            }
        }
        return position;
    }

    private int addPrivateSpaceApps(int position) {
        /* LC-Note: Fix for missing flags and account for NCDFE */
        boolean enableMovingContentIntoPrivateSpace = false;
        if (Utilities.ATLEAST_BAKLAVA) {
            try {
                /* LC-Note: Some devices (Android 16 QPR) doesn't have or expose this flag to user.
                 * Let's assume no, because (the flags) enableMovingContentIntoPrivateSpace seems
                 * to be False for R8 by default.
                 * */
                enableMovingContentIntoPrivateSpace = enableMovingContentIntoPrivateSpace();
            } catch (NoClassDefFoundError e) {
                /* LC-Ignored: we already set it false by default. */
            }
        }

        // Add Install Apps Button first.
        if (!Utilities.ATLEAST_BAKLAVA) {
            // LC: Baklava added a new behavior for the PS app button. (enableMovingContentIntoPrivateSpace)
            if (!enableMovingContentIntoPrivateSpace) {
                mPrivateProviderManager.addPrivateSpaceInstallAppButton(mAdapterItems);
                position++;
            }
        } else {
            if (Flags.enablePrivateSpace()) {
                mPrivateProviderManager.addPrivateSpaceInstallAppButton(mAdapterItems);
                position++;
            }
        }

        // Resolve Private Space drawer folders across all Private Space apps before splitting
        // so users can freely group user-installed and system Private Space apps together.
        Set<String> privateFolderedKeys = new HashSet<>();
        List<DrawerFolderInfo> privateFolders =
                resolveFoldersForApps(mPrivateApps, privateFolderedKeys);

        // Split of private space apps into user-installed and system apps.
        Map<Boolean, List<AppInfo>> split = mPrivateApps.stream()
                .collect(Collectors.partitioningBy(mPrivateProviderManager
                                .splitIntoUserInstalledAndSystemApps(mActivityContext)));

        // TODO(b/329688630): switch to the pulled LayoutStaticSnapshot atom
        mActivityContext
                .getStatsLogManager()
                .logger()
                .withCardinality(split.get(true).size())
                .log(LAUNCHER_PRIVATE_SPACE_USER_INSTALLED_APPS_COUNT);

        mActivityContext
                .getStatsLogManager()
                .logger()
                .withCardinality(split.get(false).size())
                .log(LAUNCHER_PRIVATE_SPACE_PREINSTALLED_APPS_COUNT);

        List<AppInfo> userInstalled = filterOutFolderedApps(split.get(true), privateFolderedKeys);
        List<AppInfo> systemApps = filterOutFolderedApps(split.get(false), privateFolderedKeys);

        // Add user installed apps and Private Space folders
        position = addAppsAndFoldersWithSections(
                userInstalled, privateFolders, position, true /* hasPrivateApps */);
        // Add system apps separator.
        if (Flags.privateSpaceSysAppsSeparation()) {
            position = mPrivateProviderManager.addSystemAppsDivider(mAdapterItems);
            if (Flags.letterFastScroller()) {
                FastScrollSectionInfo sectionInfo =
                        new FastScrollSectionInfo(mPrivateProfileDividerBadge, position);
                mFastScrollerSections.add(sectionInfo);
            }
        }
        // Add system apps.
        position = addAppsAndFoldersWithSections(
                systemApps, Collections.emptyList(), position, true /* hasPrivateApps */);

        if (enableMovingContentIntoPrivateSpace) {
            // Look for the private space app via package and move it after header.
            int headerIndex = -1;
            int privateSpaceAppIndex = -1;
            for (int i = 0; i < mAdapterItems.size(); i++) {
                BaseAllAppsAdapter.AdapterItem currentItem = mAdapterItems.get(i);
                if (currentItem.viewType == VIEW_TYPE_MASK_PRIVATE_SPACE_HEADER) {
                    headerIndex = i;
                }
                if (currentItem.itemInfo != null && Objects.equals(
                        currentItem.itemInfo.getTargetPackage(), PRIVATE_SPACE_PACKAGE)) {
                    currentItem.itemInfo.bitmap = mPrivateProviderManager.preparePSBitmapInfo();
                    currentItem.itemInfo.bitmap.creationFlags |= FLAG_NO_BADGE;
                    currentItem.itemInfo.contentDescription =
                            mPrivateProviderManager.getPsAppContentDesc();
                    privateSpaceAppIndex = i;
                }
            }
            if (headerIndex != -1 && privateSpaceAppIndex != -1) {
                BaseAllAppsAdapter.AdapterItem movedItem =
                        mAdapterItems.remove(privateSpaceAppIndex);
                // Move the icon after the header.
                mAdapterItems.add(headerIndex + 1, movedItem);
            }
        }
        return position;
    }

    private int addAppsWithSections(List<AppInfo> appList, int startPosition) {
        boolean hasPrivateApps = false;
        if (mPrivateProviderManager != null && !appList.isEmpty()) {
            hasPrivateApps = appList.stream()
                    .allMatch(mPrivateProviderManager.getItemInfoMatcher());
        }
        Set<String> folderedKeys = new HashSet<>();
        List<DrawerFolderInfo> folders = resolveFoldersForApps(appList, folderedKeys);
        List<AppInfo> remainingApps = filterOutFolderedApps(appList, folderedKeys);
        return addAppsAndFoldersWithSections(remainingApps, folders, startPosition, hasPrivateApps);
    }

    private int addAppsAndFoldersWithSections(
            List<AppInfo> appList,
            List<DrawerFolderInfo> folders,
            int startPosition,
            boolean hasPrivateApps) {
        String lastSectionName = null;
        int position = startPosition;
        Log.d(TAG, "Adding apps with sections. HasPrivateApps: " + hasPrivateApps);

        List<Object> combined = new ArrayList<>(appList.size() + folders.size());
        combined.addAll(appList);
        combined.addAll(folders);
        boolean freeArrangement = DrawerFolderStore.isFreeArrangementEnabled(mActivityContext);
        if (!folders.isEmpty() || freeArrangement) {
            combined.sort((a, b) -> {
                String titleA = entryTitle(a);
                String titleB = entryTitle(b);
                int cmp = mLabelComparator.compare(titleA, titleB);
                if (cmp != 0) return cmp;
                boolean aIsFolder = a instanceof DrawerFolderInfo;
                boolean bIsFolder = b instanceof DrawerFolderInfo;
                return Boolean.compare(bIsFolder, aIsFolder);
            });
        }

        if (freeArrangement && !combined.isEmpty()) {
            Map<String, Integer> customOrderIndex = buildCustomOrderIndex(combined);
            if (!customOrderIndex.isEmpty()) {
                combined.sort((a, b) -> {
                    Integer idxA = customOrderIndex.get(entryOrderKey(a));
                    Integer idxB = customOrderIndex.get(entryOrderKey(b));
                    if (idxA != null && idxB != null) {
                        return Integer.compare(idxA, idxB);
                    }
                    if (idxA != null) return -1;
                    if (idxB != null) return 1;
                    return 0; // Stable sort preserves alphabetical baseline for new apps.
                });
            }
        }

        int totalSize = combined.size();
        for (int i = 0; i < totalSize; i++) {
            Object entry = combined.get(i);
            String sectionName;
            CharSequence title;
            if (entry instanceof DrawerFolderInfo folderInfo) {
                if (hasPrivateApps) {
                    mAdapterItems.add(AdapterItem.asDrawerFolderWithDecorationInfo(folderInfo,
                            new SectionDecorationInfo(mActivityContext,
                                    getRoundRegions(i, totalSize), true /* decorateTogether */)));
                } else {
                    mAdapterItems.add(AdapterItem.asDrawerFolder(folderInfo));
                }
                sectionName = folderInfo.getSectionName();
                title = folderInfo.title;
            } else {
                AppInfo info = (AppInfo) entry;
                if (hasPrivateApps) {
                    mAdapterItems.add(AdapterItem.asAppWithDecorationInfo(info,
                            new SectionDecorationInfo(mActivityContext,
                                    getRoundRegions(i, totalSize), true /* decorateTogether */)));
                } else {
                    mAdapterItems.add(AdapterItem.asApp(info));
                }
                sectionName = info.sectionName;
                title = info.title;
            }

            if (freeArrangement) {
                if (i == 0) {
                    CharSequence badge = hasPrivateApps ? mPrivateProfileAppScrollerBadge : "\u2022";
                    mFastScrollerSections.add(new FastScrollSectionInfo(badge, position));
                }
            } else if (sectionName != null && !sectionName.equals(lastSectionName)) {
                Log.d(TAG, "addAppsWithSections: adding sectionName: " + sectionName
                        + " with title: " + title);
                lastSectionName = sectionName;
                boolean usePrivateAppScrollerBadge = !true/*Flags.letterFastScroller()*/ && hasPrivateApps;
                FastScrollSectionInfo sectionInfo = new FastScrollSectionInfo(
                        usePrivateAppScrollerBadge
                                ? mPrivateProfileAppScrollerBadge : sectionName, position);
                mFastScrollerSections.add(sectionInfo);
            }
            position++;
        }
        return position;
    }

    private Map<String, Integer> buildCustomOrderIndex(List<Object> entries) {
        Map<String, Integer> indexMap = new HashMap<>();
        Set<UserHandle> seenUsers = new HashSet<>();
        for (Object entry : entries) {
            UserHandle user = entryUser(entry);
            if (user == null || !seenUsers.add(user)) continue;
            List<String> order = DrawerFolderStore.getCustomOrderForUser(mActivityContext, user);
            for (int i = 0; i < order.size(); i++) {
                indexMap.putIfAbsent(order.get(i), indexMap.size());
            }
        }
        return indexMap;
    }

    @Nullable
    private static UserHandle entryUser(Object entry) {
        if (entry instanceof DrawerFolderInfo folderInfo) {
            return folderInfo.user;
        }
        if (entry instanceof AppInfo appInfo) {
            return appInfo.user;
        }
        return null;
    }

    @Nullable
    private static String entryOrderKey(Object entry) {
        if (entry instanceof ItemInfo itemInfo) {
            return DrawerFolderStore.itemKeyForInfo(itemInfo);
        }
        return null;
    }

    private List<DrawerFolderInfo> resolveFoldersForApps(
            List<AppInfo> sourceApps, Set<String> outFolderedKeys) {
        if (sourceApps.isEmpty()) {
            return Collections.emptyList();
        }
        Map<UserHandle, Map<String, AppInfo>> appsByUser = new LinkedHashMap<>();
        for (AppInfo app : sourceApps) {
            if (app.user == null || app.componentName == null) continue;
            appsByUser.computeIfAbsent(app.user, u -> new HashMap<>())
                    .put(app.componentName.flattenToString(), app);
        }
        List<DrawerFolderInfo> resolved = new ArrayList<>();
        for (Map.Entry<UserHandle, Map<String, AppInfo>> entry : appsByUser.entrySet()) {
            UserHandle user = entry.getKey();
            Map<String, AppInfo> userApps = entry.getValue();
            List<DrawerFolder> storedFolders =
                    DrawerFolderStore.getFoldersForUser(mActivityContext, user);
            for (DrawerFolder folder : storedFolders) {
                List<AppInfo> folderApps = new ArrayList<>();
                for (String cn : folder.getComponents()) {
                    AppInfo match = userApps.get(cn);
                    if (match != null) {
                        folderApps.add(match);
                    }
                }
                if (!folderApps.isEmpty()) {
                    for (AppInfo app : folderApps) {
                        outFolderedKeys.add(folderAppKey(user, app.componentName.flattenToString()));
                    }
                    String sectionName = computeFolderSectionName(folder.getTitle());
                    resolved.add(new DrawerFolderInfo(
                            folder.getId(), folder, user, folderApps, sectionName));
                }
            }
        }
        return resolved;
    }

    private List<AppInfo> filterOutFolderedApps(List<AppInfo> apps, Set<String> folderedKeys) {
        if (folderedKeys.isEmpty() || apps.isEmpty()) {
            return apps;
        }
        List<AppInfo> filtered = new ArrayList<>(apps.size());
        for (AppInfo app : apps) {
            if (app.user != null && app.componentName != null
                    && folderedKeys.contains(
                            folderAppKey(app.user, app.componentName.flattenToString()))) {
                continue;
            }
            filtered.add(app);
        }
        return filtered;
    }

    private String computeFolderSectionName(String title) {
        if (title == null || title.isEmpty()) {
            return "#";
        }
        if (mAlphabeticIndex == null) {
            mAlphabeticIndex = new AlphabeticIndexCompat(mActivityContext);
        }
        return mAlphabeticIndex.computeSectionName(title);
    }

    private static String folderAppKey(UserHandle user, String componentName) {
        return user.hashCode() + "|" + componentName;
    }

    private static String entryTitle(Object entry) {
        if (entry instanceof DrawerFolderInfo folderInfo) {
            return folderInfo.title == null ? "" : folderInfo.title.toString();
        }
        if (entry instanceof AppInfo appInfo) {
            return appInfo.title == null ? "" : appInfo.title.toString();
        }
        return "";
    }

    @Nullable
    public DrawerFolderInfo findDrawerFolderInfo(String folderId, UserHandle user) {
        for (AdapterItem item : mAdapterItems) {
            if (item.drawerFolderInfo != null
                    && item.drawerFolderInfo.getFolderId().equals(folderId)
                    && Objects.equals(item.drawerFolderInfo.user, user)) {
                return item.drawerFolderInfo;
            }
        }
        return null;
    }

    /**
     * Returns the ordered item keys (apps and drawer folders) currently displayed for [user]
     * in the same section as [referenceKey] (or all items for [user] if [referenceKey] is null).
     */
    public List<String> getDisplayedOrderKeysForUser(
            UserHandle user, @Nullable String referenceKey) {
        int refIdx = -1;
        if (referenceKey != null) {
            for (int i = 0; i < mAdapterItems.size(); i++) {
                String k = adapterItemOrderKeyForUser(mAdapterItems.get(i), user);
                if (referenceKey.equals(k)) {
                    refIdx = i;
                    break;
                }
            }
        }

        int start = 0;
        int end = mAdapterItems.size() - 1;
        if (refIdx != -1) {
            // Walk backward/forward until a structural section boundary (header/divider).
            start = refIdx;
            while (start > 0 && !isSectionBoundary(mAdapterItems.get(start - 1))) {
                start--;
            }
            end = refIdx;
            while (end < mAdapterItems.size() - 1 && !isSectionBoundary(mAdapterItems.get(end + 1))) {
                end++;
            }
        }

        List<String> keys = new ArrayList<>();
        for (int i = start; i <= end; i++) {
            String key = adapterItemOrderKeyForUser(mAdapterItems.get(i), user);
            if (key != null) {
                keys.add(key);
            }
        }
        return keys;
    }

    private static boolean isSectionBoundary(AdapterItem item) {
        return BaseAllAppsAdapter.isDividerViewType(item.viewType)
                || BaseAllAppsAdapter.isPrivateSpaceHeaderView(item.viewType)
                || BaseAllAppsAdapter.isPrivateSpaceSysAppsDividerView(item.viewType);
    }

    @Nullable
    private static String adapterItemOrderKeyForUser(AdapterItem item, UserHandle user) {
        if (item.drawerFolderInfo != null && Objects.equals(item.drawerFolderInfo.user, user)) {
            return DrawerFolderStore.itemKeyForInfo(item.drawerFolderInfo);
        }
        if (item.itemInfo != null
                && !(item.itemInfo instanceof PrivateSpaceInstallAppButtonInfo)
                && Objects.equals(item.itemInfo.user, user)
                && (item.itemInfo.intent == null
                        || !PrivateProfileManager.ACTION_PRIVATE_SPACE_UNLOCK.equals(
                                item.itemInfo.intent.getAction()))) {
            return DrawerFolderStore.itemKeyForInfo(item.itemInfo);
        }
        return null;
    }

    /**
     * Determines the corner regions that should be rounded for a specific app icon based on its
     * position in a grid. Apps that should only be cared about rounding are the apps in the last
     * row. In the last row on the first column, the app should only be rounded on the bottom left.
     * Apps in the middle would not be rounded and the last app on the last row will ALWAYS have a
     * {@link SectionDecorationInfo#ROUND_BOTTOM_RIGHT}.
     *
     * @param appIndex The index of the app icon within the app list.
     * @param appListSize The total number of apps within the app list.
     * @return  An integer representing the corner regions to be rounded, using bitwise flags:
     *          - {@link SectionDecorationInfo#ROUND_NOTHING}: No corners should be rounded.
     *          - {@link SectionDecorationInfo#ROUND_TOP_LEFT}: Round the top-left corner.
     *          - {@link SectionDecorationInfo#ROUND_TOP_RIGHT}: Round the top-right corner.
     *          - {@link SectionDecorationInfo#ROUND_BOTTOM_LEFT}: Round the bottom-left corner.
     *          - {@link SectionDecorationInfo#ROUND_BOTTOM_RIGHT}: Round the bottom-right corner.
     */
    @VisibleForTesting
    int getRoundRegions(int appIndex, int appListSize) {
        int numberOfAppRows = (int) Math.ceil((double) appListSize / mNumAppsPerRowAllApps);
        int roundRegion = ROUND_NOTHING;
        // App is in the last row.
        if ((appIndex / mNumAppsPerRowAllApps) == numberOfAppRows - 1) {
            if ((appIndex % mNumAppsPerRowAllApps) == 0) {
                // App is the first column.
                roundRegion = ROUND_BOTTOM_LEFT;
            } else if ((appIndex % mNumAppsPerRowAllApps) == mNumAppsPerRowAllApps-1) {
                // App is in the last column.
                roundRegion = ROUND_BOTTOM_RIGHT;
            }
            // Ensure the last private app is rounded on the bottom right.
            if (appIndex == appListSize - 1) {
                roundRegion |= ROUND_BOTTOM_RIGHT;
            }
        }
        return roundRegion;
    }

    public PrivateProfileManager getPrivateProfileManager() {
        return mPrivateProviderManager;
    }

    public void dump(String prefix, PrintWriter writer) {
        writer.println(prefix + "SectionInfo[] size: " + mFastScrollerSections.size());
        for (int i = 0; i < mFastScrollerSections.size(); i++) {
            writer.println("\tFastScrollSection: " + mFastScrollerSections.get(i).sectionName);
        }
    }

    private static class MyDiffCallback extends DiffUtil.Callback {

        private final List<AdapterItem> mOldList;
        private final List<AdapterItem> mNewList;

        MyDiffCallback(List<AdapterItem> oldList, List<AdapterItem> newList) {
            mOldList = oldList;
            mNewList = newList;
        }

        @Override
        public int getOldListSize() {
            return mOldList.size();
        }

        @Override
        public int getNewListSize() {
            return mNewList.size();
        }

        @Override
        public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
            return mOldList.get(oldItemPosition).isSameAs(mNewList.get(newItemPosition));
        }

        @Override
        public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
            return mOldList.get(oldItemPosition).isContentSame(mNewList.get(newItemPosition));
        }
    }

}
