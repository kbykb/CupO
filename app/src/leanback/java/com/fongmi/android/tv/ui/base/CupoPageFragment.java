package com.fongmi.android.tv.ui.base;

public interface CupoPageFragment {

    boolean requestContentFocus();

    boolean canEnterNavRail();

    boolean onBackPressed();

    void onSiteChanged();

    default boolean handleVerticalKey(boolean isDown) {
        return false;
    }

    default boolean handleHorizontalKey(boolean isRight) {
        return false;
    }
}
