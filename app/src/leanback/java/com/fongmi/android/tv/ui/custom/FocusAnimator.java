package com.fongmi.android.tv.ui.custom;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.ResUtil;

public class FocusAnimator {

    private static final DecelerateInterpolator INTERPOLATOR = new DecelerateInterpolator(1.5f);
    private static final long DURATION_IN = 180L;
    private static final long DURATION_OUT = 140L;
    private static final float CARD_SCALE = 1.08f;
    private static final float BUTTON_SCALE = 1.06f;

    public static void bindCard(@NonNull View card, @Nullable TextView titleView, @Nullable Runnable onFocused) {
        bind(card, titleView, CARD_SCALE, ResUtil.dp2px(12), onFocused);
    }

    public static void bindButton(@NonNull View button) {
        bind(button, null, BUTTON_SCALE, ResUtil.dp2px(6), null);
    }

    public static void bindButton(@NonNull View button, @Nullable Runnable onFocused) {
        bind(button, null, BUTTON_SCALE, ResUtil.dp2px(6), onFocused);
    }

    public static void bind(@NonNull View target, @Nullable TextView titleView, float focusedScale, float focusedZ, @Nullable Runnable onFocused) {
        syncState(target, titleView, target.hasFocus(), focusedScale, focusedZ);
        target.setOnFocusChangeListener((v, hasFocus) -> {
            cancelAnimator(v);
            float scale = hasFocus ? focusedScale : 1.0f;
            long duration = hasFocus ? DURATION_IN : DURATION_OUT;
            ViewCompat.setTranslationZ(v, hasFocus ? focusedZ : 0f);
            ObjectAnimator anim = ObjectAnimator.ofPropertyValuesHolder(
                    v,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, scale),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, scale)
            );
            anim.setDuration(duration);
            anim.setInterpolator(INTERPOLATOR);
            v.setTag(R.id.tag_focus_animator, anim);
            anim.start();
            if (titleView != null) {
                titleView.setTextColor(ResUtil.getColor(hasFocus ? R.color.cupo_text_primary : R.color.cupo_text_secondary));
                titleView.setSelected(hasFocus);
            }
            if (hasFocus && onFocused != null) onFocused.run();
        });
    }

    public static void reset(@NonNull View target, @Nullable TextView titleView) {
        cancelAnimator(target);
        target.setOnFocusChangeListener(null);
        target.setScaleX(1.0f);
        target.setScaleY(1.0f);
        ViewCompat.setTranslationZ(target, 0f);
        if (titleView != null) {
            titleView.setTextColor(ResUtil.getColor(R.color.cupo_text_secondary));
            titleView.setSelected(false);
        }
    }

    private static void syncState(@NonNull View target, @Nullable TextView titleView, boolean hasFocus, float focusedScale, float focusedZ) {
        cancelAnimator(target);
        float scale = hasFocus ? focusedScale : 1.0f;
        target.setScaleX(scale);
        target.setScaleY(scale);
        ViewCompat.setTranslationZ(target, hasFocus ? focusedZ : 0f);
        if (titleView != null) {
            titleView.setTextColor(ResUtil.getColor(hasFocus ? R.color.cupo_text_primary : R.color.cupo_text_secondary));
            titleView.setSelected(hasFocus);
        }
    }

    private static void cancelAnimator(@NonNull View target) {
        Object tag = target.getTag(R.id.tag_focus_animator);
        if (tag instanceof ObjectAnimator anim) {
            anim.cancel();
            target.setTag(R.id.tag_focus_animator, null);
        }
    }
}
