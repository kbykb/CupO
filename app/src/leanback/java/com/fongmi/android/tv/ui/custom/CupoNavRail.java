package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewCupoNavRailBinding;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;

public class CupoNavRail extends FrameLayout {

    public static final int TAB_HOME = 0;
    public static final int TAB_BROWSE = 1;
    public static final int TAB_SEARCH = 2;
    public static final int TAB_LIBRARY = 3;
    public static final int TAB_SETTING = 4;

    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.5f);
    private static final long TAB_FOCUS_DEBOUNCE_MS = 120L;

    private final ViewCupoNavRailBinding binding;
    private final View[] labels;
    private final Handler focusHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingFocusTab;
    private View[] navItems;
    private Listener listener;
    private int activeTab = TAB_HOME;
    private boolean expanded;

    public interface Listener {
        void onSelectTab(int tab);

        void onFocusTab(int tab);

        void onOpenLive();

        void onOpenSiteDialog();

        void onRefreshSite();
    }

    public CupoNavRail(@NonNull Context context) {
        this(context, null);
    }

    public CupoNavRail(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CupoNavRail(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setClipChildren(false);
        setClipToPadding(false);
        binding = ViewCupoNavRailBinding.inflate(LayoutInflater.from(context), this);
        labels = new View[]{
                binding.railBrand,
                binding.labelHome,
                binding.labelBrowse,
                binding.labelSearch,
                binding.labelKeep,
                binding.labelLive,
                binding.labelSetting,
                binding.siteTextBox
        };
        initItems();
        setActiveTab(TAB_HOME);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
    }

    private void initItems() {
        navItems = new View[]{
                binding.navHome, binding.navBrowse, binding.navSearch,
                binding.navKeep, binding.navLive, binding.navSetting, binding.navSite
        };
        for (View item : navItems) {
            item.setBackground(null);
            item.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    setExpanded(true);
                    scheduleFocusTab(v);
                } else {
                    cancelPendingFocusTab();
                    post(this::checkCollapse);
                }
            });
        }
        binding.navHome.setOnClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onSelectTab(TAB_HOME);
        });
        binding.navBrowse.setOnClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onSelectTab(TAB_BROWSE);
        });
        binding.navSearch.setOnClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onSelectTab(TAB_SEARCH);
        });
        binding.navKeep.setOnClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onSelectTab(TAB_LIBRARY);
        });
        binding.navLive.setOnClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onOpenLive();
        });
        binding.navSetting.setOnClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onSelectTab(TAB_SETTING);
        });
        binding.navSite.setOnClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onOpenSiteDialog();
        });
        binding.navSite.setOnLongClickListener(v -> {
            cancelPendingFocusTab();
            if (listener != null) listener.onRefreshSite();
            return true;
        });
    }

    private int tabForView(@Nullable View view) {
        if (view == binding.navHome) return TAB_HOME;
        if (view == binding.navBrowse) return TAB_BROWSE;
        if (view == binding.navSearch) return TAB_SEARCH;
        if (view == binding.navKeep) return TAB_LIBRARY;
        if (view == binding.navSetting) return TAB_SETTING;
        return -1;
    }

    public int getFocusedTab() {
        return tabForView(findFocus());
    }

    private void scheduleFocusTab(View view) {
        cancelPendingFocusTab();
        int tab = tabForView(view);
        if (tab < 0) return;
        pendingFocusTab = () -> {
            pendingFocusTab = null;
            if (!expanded || !view.hasFocus()) return;
            if (listener != null) listener.onFocusTab(tab);
        };
        focusHandler.postDelayed(pendingFocusTab, TAB_FOCUS_DEBOUNCE_MS);
    }

    public void cancelPendingFocusTab() {
        if (pendingFocusTab != null) {
            focusHandler.removeCallbacks(pendingFocusTab);
            pendingFocusTab = null;
        }
    }

    private void checkCollapse() {
        if (!hasFocus()) setExpanded(false);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setLiveVisible(boolean visible) {
        binding.navLive.setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.navKeep.setNextFocusDownId(visible ? R.id.navLive : R.id.navSetting);
        binding.navSetting.setNextFocusUpId(visible ? R.id.navLive : R.id.navKeep);
    }

    public void setSiteName(String rawSiteName) {
        String clean = TitleCleaner.cleanSiteName(rawSiteName);
        binding.labelSite.setText(TextUtils.isEmpty(clean) ? getContext().getString(R.string.app_name) : clean);
    }

    public int getActiveTab() {
        return activeTab;
    }

    public void setActiveTab(int tab) {
        this.activeTab = tab;
        binding.navHome.setActivated(tab == TAB_HOME);
        binding.navBrowse.setActivated(tab == TAB_BROWSE);
        binding.navSearch.setActivated(tab == TAB_SEARCH);
        binding.navKeep.setActivated(tab == TAB_LIBRARY);
        binding.navSetting.setActivated(tab == TAB_SETTING);

        binding.indHome.setVisibility(tab == TAB_HOME ? View.VISIBLE : View.INVISIBLE);
        binding.indBrowse.setVisibility(tab == TAB_BROWSE ? View.VISIBLE : View.INVISIBLE);
        binding.indSearch.setVisibility(tab == TAB_SEARCH ? View.VISIBLE : View.INVISIBLE);
        binding.indKeep.setVisibility(tab == TAB_LIBRARY ? View.VISIBLE : View.INVISIBLE);
        binding.indSetting.setVisibility(tab == TAB_SETTING ? View.VISIBLE : View.INVISIBLE);
    }

    public boolean focusActiveItem() {
        setExpanded(true);
        View target;
        switch (activeTab) {
            case TAB_BROWSE:
                target = binding.navBrowse;
                break;
            case TAB_SEARCH:
                target = binding.navSearch;
                break;
            case TAB_LIBRARY:
                target = binding.navKeep;
                break;
            case TAB_SETTING:
                target = binding.navSetting;
                break;
            default:
                target = binding.navHome;
                break;
        }
        return target.requestFocus();
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean expand) {
        if (!expand) cancelPendingFocusTab();
        setDescendantFocusability(expand ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        if (this.expanded == expand) return;
        this.expanded = expand;
        if (navItems != null) {
            for (View item : navItems) {
                item.setBackgroundResource(expand ? R.drawable.bg_nav_item : 0);
            }
        }
        float targetAlpha = expand ? 1f : 0f;
        float shift = expand ? 0f : -ResUtil.dp2px(10);
        long dur = expand ? 160L : 130L;
        binding.railExpandedBg.animate().cancel();
        binding.railExpandedBg.animate().alpha(targetAlpha).setDuration(dur).setInterpolator(DECEL).start();
        for (View label : labels) {
            label.animate().cancel();
            label.animate().alpha(targetAlpha).translationX(shift).setDuration(dur).setInterpolator(DECEL).start();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!expanded && ev != null && ev.getX() > ResUtil.dp2px(60)) {
            return false;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelPendingFocusTab();
        super.onDetachedFromWindow();
    }
}
