package com.fongmi.android.tv.utils;

import android.widget.TextView;

import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.Setting;

/**
 * 封面元数据字号曲线（电视版专用，R181 单轴 + R182 定稿 8/7/6/5/4 列）。
 *
 * <p><b>改造背景</b>：封面上的标题 / 角标（站名、年份、评分 remark）原先是「封面宽度 × 固定比例」的
 * <b>绝对像素</b>字号，绕过 scaledDensity，因此完全不跟随「字号档位」；更糟的是
 * {@link com.fongmi.android.tv.Product#getSpec} 的行距占位项
 * （{@code dp2px(48) + dp2px(16 × (column - 1))}）随 density 一起放大，
 * 档位越高封面反而越窄。</p>
 *
 * <p><b>单轴（R181 起）</b>：电视端「海报尺寸」开关已移除，字号 5 档是唯一显示档位，同一档位同时决定
 * 全局倍率与海报列数：标准 8 列 / 大 7 列 / 特大 6 列 / 超大 5 列 / 极大 4 列（R182 定稿）。
 * 封面字号只按这一根轴推进：</p>
 * <pre>
 *   q = 字号档位 / 4              // 标准=0 … 极大=1
 *   p = PROGRESS[字号档位]        // {0, 1/3, 2/3, 1, 1.2}
 *   标题 = 封面宽度 × 0.090 × (1 − 0.125q) × (1 + p × (2.10 − 0.18q − 1))
 *   角标 = 封面宽度 × 0.068 × (1 − 0.130q) × (1 + p × (1.75 − 0.15q − 1))
 * </pre>
 *
 * <p><b>曲线 C（R182）</b>：列数收为 8/7/6/5/4 后，封面宽度为 208 / 236 / 275 / 331 / 417px；
 * 基准比例取 0.090 / 0.068，标准档标题仍为 19px（与 R181 默认观感一致），标题占封面宽
 * 9.1% → 16.5% 逐档平滑收敛。极大档进度取 1.2（不用旧版 5/3），避免最后一档跳升。</p>
 *
 * <p>实测（55 吋 1080p / 3:4 竖版封面；封面宽 = Product.getSpec 结果）：</p>
 * <pre>
 *   档位  列数  封面宽   标题   角标
 *   标准   8    208px   19px   14px
 *   大     7    236px   28px   19px
 *   特大   6    275px   39px   25px
 *   超大   5    331px   53px   33px
 *   极大   4    417px   69px   42px
 * </pre>
 *
 * <p>超长标题仍走既有 marquee，角标仍由 {@link #clamp} 框在封面宽度内，不改任何布局 XML。</p>
 */
public final class CoverText {

    /** 标题字号 ÷ 封面宽度（标准 8 列基准）。 */
    private static final float TITLE_RATIO = 0.090f;
    /** 角标（站名 / 年份 / 评分 remark）字号 ÷ 封面宽度（标准 8 列基准）。 */
    private static final float SUB_RATIO = 0.068f;

    /** 字号档位从标准到极大时标题比例的阻尼：0.090 → 0.079。 */
    private static final float TITLE_RATIO_DAMP = 0.125f;
    /** 字号档位从标准到极大时角标比例的阻尼：0.068 → 0.059。 */
    private static final float SUB_RATIO_DAMP = 0.13f;

    /** 标题在极大档的增益（标准基准），随档位阻尼收敛到 1.92。 */
    private static final float TITLE_GROW = 2.10f;
    /** 标题增益随档位的阻尼。 */
    private static final float TITLE_GROW_DAMP = 0.18f;
    /** 角标在极大档的增益（标准基准），随档位阻尼收敛到 1.60。 */
    private static final float SUB_GROW = 1.75f;
    /** 角标增益随档位的阻尼。 */
    private static final float SUB_GROW_DAMP = 0.15f;

    /**
     * 各字号档位的曲线进度（下标 = {@link Setting#getFontSize()}，0..4）。
     *
     * <p>前四项沿用 {@code (fontScale − 1.2) / 0.6}（0 / 1/3 / 2/3 / 1）；
     * 极大档取 1.2（不再用旧版 5/3），与 4 列封面宽度一起收敛，避免最后一档跳升。</p>
     */
    private static final float[] PROGRESS = {0f, 0.2f / 0.6f, 0.4f / 0.6f, 1f, 1.2f};

    /** 评分角标自身左右内边距之和（shape_vod_remark 各 4dp）。 */
    private static final int REMARK_CLAMP_DP = 8;
    /** 站名角标右对齐，需扣掉外边距（ag_space_2 = 8dp，镜像两侧 16dp）+ 自身内边距（4dp × 2）。 */
    private static final int SITE_CLAMP_DP = 24;

    private CoverText() {
    }

    /** 封面标题字号（px）。 */
    public static int title(int coverWidth) {
        float q = poster();
        return px(coverWidth, TITLE_RATIO * (1f - TITLE_RATIO_DAMP * q), TITLE_GROW - TITLE_GROW_DAMP * q);
    }

    /** 封面角标字号（px）：站名 / 年份 / 评分（remark）。 */
    public static int sub(int coverWidth) {
        float q = poster();
        return px(coverWidth, SUB_RATIO * (1f - SUB_RATIO_DAMP * q), SUB_GROW - SUB_GROW_DAMP * q);
    }

    /**
     * 把封面角标横向框在封面宽度内，超出即裁切，避免溢到相邻列。
     *
     * <p>只在内容确实超长时生效（站名超过约 12 个中文字、评分角标超过约 17 个中文字）。
     * 常规的「泥巴 / 9.2 / 1080p / 更新至24集」永远够用，不会触发。</p>
     *
     * <p>用 {@code setMaxWidth} 而非改 XML：不动任何布局文件，纯 Java 内部约束，
     * 避免影响已经稳定的版式。</p>
     *
     * @param remark     评分角标（{@code layout_above} 标题、wrap_content、无水平约束），可为 null
     * @param site       站名角标（{@code alignParentEnd|Top}），可为 null
     * @param coverWidth 封面宽度（px）
     */
    public static void clamp(TextView remark, TextView site, int coverWidth) {
        if (coverWidth <= 0) return;
        if (remark != null) remark.setMaxWidth(Math.max(0, coverWidth - dp(remark, REMARK_CLAMP_DP)));
        if (site != null) site.setMaxWidth(Math.max(0, coverWidth - dp(site, SITE_CLAMP_DP)));
    }

    /**
     * dp → px，按 <b>View 自己的 Resources</b> 换算。
     *
     * <p>{@code coverWidth} 来自 {@code Product#getSpec}，是 <b>Activity 侧</b>像素；
     * 这里若用 {@code ResUtil.dp2px}（Application 侧），扣掉的边距比实际内边距小，
     * 档位越高框得越松 —— 长角标仍可能溢到相邻列。改用 View 的 Resources 后两端同源。</p>
     */
    private static int dp(TextView view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    private static int px(int coverWidth, float ratio, float growMax) {
        if (coverWidth <= 0) return 0;
        return Math.round(coverWidth * ratio * (1f + progress() * (growMax - 1f)));
    }

    /** 单轴档位进度：电视端海报档位由字号档位派生（0..4 → 0..1）。 */
    private static float poster() {
        return Math.clamp(PlayerSetting.getSize(), 0, 4) / 4f;
    }

    /** 字号档位进度：按下标查表，越界夹取（以后继续加档位也不会越界）。 */
    private static float progress() {
        return PROGRESS[Math.clamp(Setting.getFontSize(), 0, PROGRESS.length - 1)];
    }
}
