package com.RobinNotBad.BiliClient.util;

import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * 轻量动效工具：统一时长/缓动，并尊重系统「移除动画 / 减弱动态效果」设置。
 *
 * <p>规则来自 ui-ux-pro-max：状态变化用 token 动效（120–240ms）、入场错峰 30–50ms；
 * 系统动画缩放为 0 时不做动画，直接落到终态，避免眩晕与额外耗电。
 */
public final class MotionUtil {

    private MotionUtil() {
    }

    /** 系统是否关闭了动画（开发者选项/无障碍里的「移除动画」） */
    public static boolean isReducedMotion(Context context) {
        if (context == null) return false;
        try {
            float scale = Settings.Global.getFloat(context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale <= 0.01f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /**
     * 子项错峰入场：淡入 + 轻微上移，最多错峰 maxItems 项，避免长列表尾部等待。
     */
    public static void staggerIn(ViewGroup container, int staggerMs, int durationMs, int maxItems) {
        if (container == null) return;
        List<View> children = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE) children.add(child);
        }
        staggerIn(container.getContext(), children, staggerMs, durationMs, maxItems);
    }

    public static void staggerIn(Context context, List<View> views, int staggerMs, int durationMs, int maxItems) {
        if (views == null || views.isEmpty()) return;
        boolean reduce = isReducedMotion(context);
        float offset = dp(context, 12f);
        DecelerateInterpolator interpolator = new DecelerateInterpolator(1.6f);
        int cap = maxItems <= 0 ? views.size() : maxItems;
        for (int i = 0; i < views.size(); i++) {
            View view = views.get(i);
            if (view == null) continue;
            view.animate().cancel();
            if (reduce) {
                view.setAlpha(1f);
                view.setTranslationY(0f);
                continue;
            }
            view.setAlpha(0f);
            view.setTranslationY(offset);
            view.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay((long) Math.min(i, cap - 1) * staggerMs)
                    .setDuration(durationMs)
                    .setInterpolator(interpolator)
                    .start();
        }
    }
}