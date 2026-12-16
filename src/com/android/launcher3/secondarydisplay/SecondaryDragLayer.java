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

import static android.view.View.MeasureSpec.AT_MOST;
import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.makeMeasureSpec;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.R;
import com.android.launcher3.util.TouchController;
import com.android.launcher3.views.BaseDragLayer;

import app.murinelauncher.dockermode.ChromeOsLauncherCard;
import app.murinelauncher.dockermode.DesktopCommandPalette;
import app.murinelauncher.dockermode.DesktopDisplayMetrics;
import app.murinelauncher.dockermode.DesktopFreeCanvasView;
import app.murinelauncher.dockermode.DesktopSnapBarView;
import app.murinelauncher.dockermode.DockerStatusCenterPopup;
import app.murinelauncher.dockermode.DockerWidgetCanvasView;

/**
 * Inset-aware Android 17 Desktop Mode DragLayer for [SecondaryDisplayLauncher].
 *
 * Manages:
 * - Edge-to-edge custom wallpaper layers behind Android's standard OS taskbar
 * - Free-arrangement desktop canvas (`DesktopFreeCanvasView`)
 * - Draggable & snappable desktop widgets (`DockerWidgetCanvasView`)
 * - Windows 11-style top-center Snap Layouts bar (`DesktopSnapBarView`) + translucent blue preview
 * - Top-center pointer hover detection, empty-canvas right-click & long-press, and overlay dismissal.
 */
public class SecondaryDragLayer extends BaseDragLayer<SecondaryDisplayLauncher> {

    private View mWallpaperImage;
    private View mWallpaperScrim;
    private DesktopFreeCanvasView mFreeCanvas;
    private DockerWidgetCanvasView mWidgetCanvas;
    private View mSnapPreview;
    private ChromeOsLauncherCard mLauncherCard;
    private DesktopCommandPalette mCommandPalette;
    private DockerStatusCenterPopup mStatusCenterPopup;
    private DesktopSnapBarView mSnapBar;
    private View mDragGhost;
    private View mContextMenuAnchor;

    private int mSystemLeftInset = 0;
    private int mSystemTopInset = 0;
    private int mSystemRightInset = 0;
    private int mSystemBottomInset = 0;

    private long mLastRightClickDownTime = -1L;

    public SecondaryDragLayer(Context context, AttributeSet attrs) {
        super(context, attrs, 1 /* alphaChannelCount */);
        recreateControllers();
    }

    @Override
    public void recreateControllers() {
        mControllers = new TouchController[]{
                new DesktopPointerTouchController(),
                mContainer.getDragController()
        };
    }

    @Override
    public void setInsets(Rect insets) {
        // Desktop Mode manages system bar insets explicitly via setSystemBarInsets() so
        // InsettableFrameLayout never double-pads children.
        mInsets.setEmpty();
    }

    public void setSystemBarInsets(int left, int top, int right, int bottom) {
        if (getPaddingLeft() != 0 || getPaddingTop() != 0
                || getPaddingRight() != 0 || getPaddingBottom() != 0) {
            setPadding(0, 0, 0, 0);
        }
        mSystemLeftInset = left;
        mSystemTopInset = top;
        mSystemRightInset = right;
        mSystemBottomInset = bottom;
        applyChildInsetMargins();
        requestLayout();
    }

    public int getSystemLeftInset() {
        return mSystemLeftInset;
    }

    public int getSystemTopInset() {
        return mSystemTopInset;
    }

    public int getSystemRightInset() {
        return mSystemRightInset;
    }

    public int getSystemBottomInset() {
        return mSystemBottomInset;
    }

    public int[] getSystemInsetsArray() {
        return new int[]{mSystemLeftInset, mSystemTopInset, mSystemRightInset, mSystemBottomInset};
    }

    public DesktopFreeCanvasView getFreeCanvas() {
        return mFreeCanvas;
    }

    public void showSnapPreview(@Nullable Rect screenBounds) {
        if (mSnapPreview == null) return;
        if (screenBounds == null || screenBounds.isEmpty()) {
            mSnapPreview.setVisibility(GONE);
            return;
        }
        int[] myLoc = new int[2];
        getLocationOnScreen(myLoc);
        int left = Math.max(0, screenBounds.left - myLoc[0]);
        int top = Math.max(0, screenBounds.top - myLoc[1]);
        int w = Math.max(1, Math.min(screenBounds.width(), getWidth() - left));
        int h = Math.max(1, Math.min(screenBounds.height(), getHeight() - top));

        if (mSnapPreview.getLayoutParams() instanceof MarginLayoutParams lp) {
            lp.leftMargin = left;
            lp.topMargin = top;
            lp.width = w;
            lp.height = h;
            mSnapPreview.setLayoutParams(lp);
        }
        mSnapPreview.setVisibility(VISIBLE);
        mSnapPreview.requestLayout();
    }

    public void applyChildInsetMargins() {
        DesktopDisplayMetrics.Spec spec = DesktopDisplayMetrics.compute(mContainer);
        float density = getResources().getDisplayMetrics().density;
        int edgePadPx = spec.getDesktopEdgePaddingPx();
        int overlayGapPx = Math.round(14 * density);
        int paletteTopGapPx = Math.round(44 * density);

        if (mStatusCenterPopup != null
                && mStatusCenterPopup.getLayoutParams() instanceof MarginLayoutParams lp) {
            lp.topMargin = mSystemTopInset + overlayGapPx;
            lp.rightMargin = mSystemRightInset + overlayGapPx;
            lp.bottomMargin = mSystemBottomInset + overlayGapPx;
            mStatusCenterPopup.setLayoutParams(lp);
        }

        if (mCommandPalette != null
                && mCommandPalette.getLayoutParams() instanceof MarginLayoutParams lp) {
            lp.topMargin = mSystemTopInset + paletteTopGapPx;
            lp.leftMargin = mSystemLeftInset + overlayGapPx;
            lp.rightMargin = mSystemRightInset + overlayGapPx;
            lp.bottomMargin = mSystemBottomInset + overlayGapPx;
            mCommandPalette.setLayoutParams(lp);
        }

        if (mSnapBar != null
                && mSnapBar.getLayoutParams() instanceof MarginLayoutParams lp) {
            lp.topMargin = mSystemTopInset + Math.round(8 * density);
            mSnapBar.setLayoutParams(lp);
        }

        if (mLauncherCard != null
                && mLauncherCard.getLayoutParams() instanceof MarginLayoutParams lp) {
            lp.leftMargin = mSystemLeftInset + overlayGapPx;
            lp.topMargin = mSystemTopInset + overlayGapPx;
            lp.bottomMargin = mSystemBottomInset + overlayGapPx;
            mLauncherCard.setLayoutParams(lp);
        }

        if (mWidgetCanvas != null
                && mWidgetCanvas.getLayoutParams() instanceof MarginLayoutParams lp) {
            lp.leftMargin = mSystemLeftInset;
            lp.topMargin = mSystemTopInset;
            lp.rightMargin = mSystemRightInset;
            lp.bottomMargin = mSystemBottomInset;
            mWidgetCanvas.setLayoutParams(lp);
        }

        if (mFreeCanvas != null
                && mFreeCanvas.getLayoutParams() instanceof MarginLayoutParams lp) {
            lp.leftMargin = mSystemLeftInset + edgePadPx;
            lp.topMargin = mSystemTopInset + edgePadPx;
            lp.rightMargin = mSystemRightInset + edgePadPx;
            lp.bottomMargin = mSystemBottomInset + edgePadPx;
            mFreeCanvas.setLayoutParams(lp);
        }
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        setPadding(0, 0, 0, 0);
        mWallpaperImage = findViewById(R.id.docker_wallpaper_image);
        mWallpaperScrim = findViewById(R.id.docker_wallpaper_scrim);
        mFreeCanvas = findViewById(R.id.desktop_free_canvas);
        mWidgetCanvas = findViewById(R.id.docker_widget_canvas);
        mSnapPreview = findViewById(R.id.desktop_snap_preview);
        mLauncherCard = findViewById(R.id.chromeos_launcher_card);
        mCommandPalette = findViewById(R.id.desktop_command_palette);
        mStatusCenterPopup = findViewById(R.id.docker_status_center);
        mSnapBar = findViewById(R.id.desktop_snap_bar);
        mDragGhost = findViewById(R.id.desktop_drag_ghost);
        mContextMenuAnchor = findViewById(R.id.docker_context_menu_anchor);

        if (mSnapPreview != null) {
            float density = getResources().getDisplayMetrics().density;
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(16f * density);
            bg.setColor(Color.parseColor("#384A8AF4"));
            bg.setStroke(Math.max(2, Math.round(2 * density)), Color.parseColor("#CC8AB4F8"));
            mSnapPreview.setBackground(bg);
        }

        applyChildInsetMargins();

        // Reliable touchscreen long-press on blank desktop areas
        final GestureDetector emptyCanvasLongPress = new GestureDetector(getContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public void onLongPress(@NonNull MotionEvent e) {
                        if (!mContainer.isAnyDesktopOverlayShown()) {
                            float x = e.getX() + (mFreeCanvas != null ? mFreeCanvas.getLeft() : 0);
                            float y = e.getY() + (mFreeCanvas != null ? mFreeCanvas.getTop() : 0);
                            mContainer.showDesktopContextMenu(x, y);
                        }
                    }
                });
        if (mFreeCanvas != null) {
            mFreeCanvas.setOnTouchListener((v, ev) -> {
                if (!isSecondaryMouseEvent(ev)) {
                    emptyCanvasLongPress.onTouchEvent(ev);
                }
                return true;
            });
            mFreeCanvas.setOnGenericMotionListener((v, ev) -> {
                if (ev.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS
                        && ev.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                    if (consumeRightClick(ev.getDownTime())) {
                        mContainer.showDesktopContextMenu(
                                ev.getX() + mFreeCanvas.getLeft(),
                                ev.getY() + mFreeCanvas.getTop());
                        return true;
                    }
                }
                return false;
            });
        }

        setOnLongClickListener(v -> {
            if (!mContainer.isAnyDesktopOverlayShown()) {
                mContainer.showDesktopContextMenu(getWidth() / 2f, getHeight() / 3f);
                return true;
            }
            return false;
        });
        setOnContextClickListener(v -> {
            if (!mContainer.isAnyDesktopOverlayShown()) {
                mContainer.showDesktopContextMenu(getWidth() / 2f, getHeight() / 3f);
                return true;
            }
            return false;
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (mFreeCanvas != null) {
            mFreeCanvas.destroy();
        }
    }

    @Override
    public boolean dispatchHoverEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE
                && (ev.isFromSource(InputDevice.SOURCE_MOUSE)
                || ev.isFromSource(InputDevice.SOURCE_TOUCHPAD))) {
            float density = getResources().getDisplayMetrics().density;
            float x = ev.getX();
            float y = ev.getY();
            float centerLeft = getWidth() * 0.30f;
            float centerRight = getWidth() * 0.70f;
            boolean inTopCenterTrigger =
                    x >= centerLeft && x <= centerRight && y <= (mSystemTopInset + 14 * density);

            if (inTopCenterTrigger
                    && !mContainer.isAppDrawerShown()
                    && !mContainer.isCommandPaletteShown()
                    && !mContainer.isStatusCenterShown()) {
                mContainer.onTopCenterPointerHover(true);
            } else if (mContainer.isSnapBarHoverTriggered() && mSnapBar != null) {
                int barBottom = mSnapBar.getBottom() + Math.round(28 * density);
                if (y > barBottom && !isEventOverView(mSnapBar, ev)) {
                    mContainer.onTopCenterPointerHover(false);
                }
            }
        }
        return super.dispatchHoverEvent(ev);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS
                && ev.getActionButton() == MotionEvent.BUTTON_SECONDARY
                && !isPointOverInteractiveChild(ev)) {
            if (consumeRightClick(ev.getDownTime())) {
                mContainer.showDesktopContextMenu(ev.getX(), ev.getY());
                return true;
            }
        }
        return super.onGenericMotionEvent(ev);
    }

    private boolean consumeRightClick(long downTime) {
        if (downTime > 0 && downTime == mLastRightClickDownTime) {
            return false;
        }
        mLastRightClickDownTime = downTime;
        return true;
    }

    private boolean isSecondaryMouseEvent(MotionEvent ev) {
        return (ev.isFromSource(InputDevice.SOURCE_MOUSE)
                || ev.isFromSource(InputDevice.SOURCE_TOUCHPAD)
                || ev.isFromSource(InputDevice.SOURCE_STYLUS))
                && (ev.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0;
    }

    private boolean isPointOverInteractiveChild(MotionEvent ev) {
        if (mContainer.isSnapBarShown()
                && mSnapBar != null && isEventOverView(mSnapBar, ev)) {
            return true;
        }
        if (mContainer.isCommandPaletteShown()
                && mCommandPalette != null && isEventOverView(mCommandPalette, ev)) {
            return true;
        }
        if (mContainer.isAppDrawerShown()
                && mLauncherCard != null && isEventOverView(mLauncherCard, ev)) {
            return true;
        }
        if (mContainer.isStatusCenterShown()
                && mStatusCenterPopup != null && isEventOverView(mStatusCenterPopup, ev)) {
            return true;
        }
        if (mWidgetCanvas != null) {
            for (int i = 0; i < mWidgetCanvas.getChildCount(); i++) {
                View widgetCard = mWidgetCanvas.getChildAt(i);
                if (widgetCard.getVisibility() == VISIBLE && isEventOverView(widgetCard, ev)) {
                    return true;
                }
            }
        }
        if (mFreeCanvas != null) {
            for (int i = 0; i < mFreeCanvas.getChildCount(); i++) {
                View tile = mFreeCanvas.getChildAt(i);
                if (tile.getVisibility() == VISIBLE && isEventOverView(tile, ev)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);

        DesktopDisplayMetrics.Spec spec = DesktopDisplayMetrics.compute(mContainer);
        float density = getResources().getDisplayMetrics().density;
        int innerWidth = Math.max(0, width - mSystemLeftInset - mSystemRightInset);
        int innerHeight = Math.max(0, height - mSystemTopInset - mSystemBottomInset);
        int edgePad = spec.getDesktopEdgePaddingPx();
        int canvasWidth = Math.max(0, innerWidth - edgePad * 2);
        int canvasHeight = Math.max(0, innerHeight - edgePad * 2);

        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            if (child == mWallpaperImage || child == mWallpaperScrim) {
                child.measure(
                        makeMeasureSpec(width, EXACTLY),
                        makeMeasureSpec(height, EXACTLY));
            } else if (child == mFreeCanvas) {
                mFreeCanvas.measure(
                        makeMeasureSpec(canvasWidth, EXACTLY),
                        makeMeasureSpec(canvasHeight, EXACTLY));
            } else if (child == mSnapPreview) {
                MarginLayoutParams lp = (MarginLayoutParams) mSnapPreview.getLayoutParams();
                mSnapPreview.measure(
                        makeMeasureSpec(Math.max(0, lp.width), EXACTLY),
                        makeMeasureSpec(Math.max(0, lp.height), EXACTLY));
            } else if (child == mSnapBar) {
                int maxW = Math.max(0, innerWidth - Math.round(24 * density));
                mSnapBar.measure(
                        makeMeasureSpec(maxW, AT_MOST),
                        makeMeasureSpec(Math.round(140 * density), AT_MOST));
            } else if (child == mDragGhost) {
                mDragGhost.measure(
                        makeMeasureSpec(Math.round(140 * density), AT_MOST),
                        makeMeasureSpec(Math.round(140 * density), AT_MOST));
            } else if (child == mCommandPalette) {
                int maxW = Math.max(0, innerWidth - Math.round(28 * density));
                int paletteW = Math.min(maxW, spec.getCommandPaletteWidthPx());
                int maxH = Math.max(0, innerHeight - Math.round(88 * density));
                mCommandPalette.measure(
                        makeMeasureSpec(paletteW, EXACTLY),
                        makeMeasureSpec(maxH, AT_MOST));
            } else if (child == mLauncherCard) {
                int maxCardWidth = Math.max(0, innerWidth - Math.round(28 * density));
                int cardWidth = Math.min(maxCardWidth, spec.getStartMenuWidthPx());
                int maxCardHeight = Math.max(0, innerHeight - Math.round(36 * density));
                int cardHeight = Math.min(maxCardHeight, spec.getStartMenuHeightPx());
                mLauncherCard.updateColumnCountForWidth(cardWidth);
                mLauncherCard.measure(
                        makeMeasureSpec(cardWidth, EXACTLY),
                        makeMeasureSpec(cardHeight, EXACTLY));
            } else if (child == mStatusCenterPopup) {
                int maxW = Math.max(0, innerWidth - Math.round(28 * density));
                int popupWidth = Math.min(maxW, spec.getStatusPopupWidthPx());
                int maxPopupHeight = Math.max(0, innerHeight - Math.round(28 * density));
                mStatusCenterPopup.measure(
                        makeMeasureSpec(popupWidth, EXACTLY),
                        makeMeasureSpec(maxPopupHeight, AT_MOST));
            } else if (child == mWidgetCanvas) {
                mWidgetCanvas.measure(
                        makeMeasureSpec(innerWidth, EXACTLY),
                        makeMeasureSpec(innerHeight, EXACTLY));
            } else if (child == mContextMenuAnchor) {
                child.measure(makeMeasureSpec(1, EXACTLY), makeMeasureSpec(1, EXACTLY));
            } else {
                measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0);
            }
        }
    }

    /**
     * Handles desktop right-click context menu invocation and dismisses open desktop overlays
     * on outside clicks.
     */
    private class DesktopPointerTouchController implements TouchController {

        @Override
        public boolean onControllerTouchEvent(MotionEvent ev) {
            return false;
        }

        @Override
        public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();

            if (action == MotionEvent.ACTION_DOWN
                    && isSecondaryMouseEvent(ev)
                    && !isPointOverInteractiveChild(ev)) {
                if (consumeRightClick(ev.getDownTime())) {
                    mContainer.showDesktopContextMenu(ev.getX(), ev.getY());
                }
                return true;
            }

            if (action != MotionEvent.ACTION_DOWN) {
                return false;
            }
            if (AbstractFloatingView.getTopOpenView(mContainer) != null) {
                return false;
            }

            if (mContainer.isSnapBarShown()
                    && (mSnapBar == null || !isEventOverView(mSnapBar, ev))) {
                mContainer.hideSnapBar();
                return true;
            }

            if (mContainer.isCommandPaletteShown()
                    && (mCommandPalette == null || !isEventOverView(mCommandPalette, ev))) {
                mContainer.showCommandPalette(false, false);
                return true;
            }

            if (mContainer.isStatusCenterShown()
                    && (mStatusCenterPopup == null || !isEventOverView(mStatusCenterPopup, ev))) {
                mContainer.showStatusCenter(false);
                return true;
            }

            if (mContainer.isAppDrawerShown()
                    && (mLauncherCard == null || !isEventOverView(mLauncherCard, ev))) {
                mContainer.showAppDrawer(false);
                return true;
            }
            return false;
        }
    }
}
