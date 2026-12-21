package com.fongmi.android.tv.utils;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.DisplayMetrics;

import com.fongmi.android.tv.setting.Setting;

/**
 * 弹窗专用密度封顶 + 宽度补偿（R183 方案 A+ 第三层，仅电视端生效）。
 *
 * <p><b>为什么需要它</b>：页面的 density = 屏宽/1920 × 字号倍率 × 大屏补偿。字号档位调高后，
 * 弹窗内部的全部 dp/sp（标题、按钮 72dp、列表上限 352dp、内边距）跟着页面 density 等比放大，
 * 而屏幕物理高度不变 —— 55 寸极大档 A+ density≈2.88 时，1080px 只折合 375dp，
 * 单是「标题 + 列表 + 按钮」的自然高就超过可用高，按钮行被裁。</p>
 *
 * <p><b>封顶规则</b>：弹窗 density = min(页面 density, 屏高px ÷ 420dp)。
 * 即弹窗画布恒 ≥ 420dp（上下各留 8dp 后可用 ≥ 404dp），按钮行（72dp，≤100dp）永远放得下；
 * <b>只作用于弹窗</b>，页面曲线不受影响。未触发时返回原 Context（零变化）。</p>
 *
 * <p><b>宽度补偿</b>：{@code factor' = min(0.88, factor × 字号倍率 ÷ 1.2)}。
 * 弹窗变宽以抵消密度封顶后每行可容纳汉字数的变化，同时永不超过屏宽 88%。</p>
 *
 * <p>手机端（非 leanback）直接返回原 Context / 原 factor，不受影响。</p>
 */
public final class DialogDensity {

    /** 弹窗最小画布高度（dp）：屏高px ÷ 该值 = 弹窗密度上限。 */
    public static final float MIN_CANVAS_DP = 420f;
    /** 弹窗最大宽度占屏宽比例。 */
    public static final float MAX_WIDTH_FACTOR = 0.88f;

    private DialogDensity() {
    }

    /** 给弹窗视图填充用的 Context：density 超过「屏高 ÷ 420dp」时封顶，否则原样返回。 */
    public static Context wrap(Context context) {
        if (context == null || !Util.isLeanback()) return context;
        Resources base = context.getResources();
        DisplayMetrics dm = base.getDisplayMetrics();
        if (dm.heightPixels <= 0 || dm.density <= 0) return context;
        float cap = dm.heightPixels / MIN_CANVAS_DP;
        if (dm.density <= cap + 0.001f) return context;

        DisplayMetrics capped = new DisplayMetrics();
        capped.setTo(dm);
        float fontRatio = dm.scaledDensity / dm.density;
        capped.density = cap;
        capped.scaledDensity = cap * fontRatio;
        capped.densityDpi = Math.round(cap * 160f);

        Configuration config = new Configuration(base.getConfiguration());
        config.densityDpi = capped.densityDpi;
        @SuppressWarnings("deprecation") Resources resources = new Resources(base.getAssets(), capped, config);
        Resources.Theme theme = resources.newTheme();
        theme.setTo(context.getTheme());

        return new CappedContext(context, resources, theme);
    }

    /** 弹窗宽度补偿：f' = min(0.88, factor × 字号倍率 ÷ 1.2)；手机端原样返回。 */
    public static float widthFactor(float factor) {
        if (!Util.isLeanback()) return factor;
        return Math.min(MAX_WIDTH_FACTOR, factor * Setting.getFontScale() / 1.2f);
    }

    /** 把 Resources / Theme 导向封顶后的 Resources（Context 的 obtainStyledAttributes 是 final，内部走 getTheme()）。 */
    private static final class CappedContext extends ContextWrapper {

        private final Resources resources;
        private final Resources.Theme theme;

        CappedContext(Context base, Resources resources, Resources.Theme theme) {
            super(base);
            this.resources = resources;
            this.theme = theme;
        }

        @Override
        public Resources getResources() {
            return resources;
        }

        @Override
        public Resources.Theme getTheme() {
            return theme;
        }

        @Override
        public android.content.res.AssetManager getAssets() {
            return resources.getAssets();
        }
    }
}
