package com.fongmi.android.tv.ui.custom;

import android.annotation.SuppressLint;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.RowPresenter;

import com.fongmi.android.tv.utils.ResUtil;

public class CustomRowPresenter extends ListRowPresenter {

    private final int spacing;
    private final int strategy;

    public CustomRowPresenter(int spacing) {
        this(spacing, FocusHighlight.ZOOM_FACTOR_NONE);
    }

    @SuppressLint("RestrictedApi")
    public CustomRowPresenter(int spacing, int focusZoomFactor) {
        this(spacing, focusZoomFactor, HorizontalGridView.FOCUS_SCROLL_ITEM);
    }

    public CustomRowPresenter(int spacing, int focusZoomFactor, int strategy) {
        super(focusZoomFactor);
        this.spacing = spacing;
        this.strategy = strategy;
        setShadowEnabled(false);
        setSelectEffectEnabled(false);
        setKeepChildForeground(false);
    }

    @Override
    @SuppressLint("RestrictedApi")
    protected void initializeRowViewHolder(RowPresenter.ViewHolder holder) {
        super.initializeRowViewHolder(holder);
        ViewHolder vh = (ViewHolder) holder;
        HorizontalGridView grid = vh.getGridView();
        disableClipping(grid);
        if (vh.view instanceof ViewGroup vg) disableClipping(vg);
        if (holder.view instanceof ViewGroup vg) disableClipping(vg);
        ViewParent parent = vh.view.getParent();
        if (parent instanceof ViewGroup vg) disableClipping(vg);
        grid.setItemViewCacheSize(3);
        grid.setFocusScrollStrategy(strategy);
        grid.setHorizontalSpacing(ResUtil.dp2px(spacing));
    }

    private void disableClipping(ViewGroup group) {
        group.setClipChildren(false);
        group.setClipToPadding(false);
    }
}
