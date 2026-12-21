package com.fongmi.android.tv.utils;

import android.widget.TextView;

import com.fongmi.android.tv.setting.Setting;

/**
 * 封面元数据字号（电视版专用；R183 统一走 sp 令牌，R184 上调为 20sp / 16sp）。
 *
 * <p><b>历史</b>：R181/R182 用「封面宽度 × 比例 × 档位增益」的像素公式（曲线 C），
 * 与页面正文（dp/sp 令牌）脱节，导致档位越高封面标题相对正文越夸张（比 0.50→1.10 漂移）。</p>
 *
 * <p><b>R183 起</b>：不再按封面宽度算像素，直接取正文令牌口径（R184 标题 20sp、角标 16sp，
 * 站名 / 年份 / 评分 remark），按 <b>View 自己的 Resources</b>（Activity 侧，已含字号档位 × 大屏补偿）
 * 换算，与页面文字同一根曲线（{@link Setting#getFontScale()} 1.4~2.2 + 大屏补偿封顶 1.35）。
 * 封面列数仍由字号档位派生（8/7/6/5/4 列，R182 定稿），尺寸变小、字号变大同步收敛。</p>
 *
 * <p>{@link #clamp} 保留：超长站名 / 评分仍框在封面宽度内，不溢到相邻列。</p>
 */
public final class CoverText {

    /** 封面标题字号（sp，令牌值）。 */
    public static final float TITLE_SP = 20f;
    /** 封面角标字号（sp，令牌值）：站名 / 年份 / 评分（remark）。 */
    public static final float SUB_SP = 16f;

    /** 评分角标自身左右内边距之和（shape_vod_remark 各 4dp）。 */
    private static final int REMARK_CLAMP_DP = 8;
    /** 站名角标右对齐，需扣掉外边距（ag_space_2 = 8dp，镜像两侧 16dp）+ 自身内边距（4dp × 2）。 */
    private static final int SITE_CLAMP_DP = 24;

    private CoverText() {
    }

    /** 封面标题字号（px）：20sp 按标题 View 的 scaledDensity 换算。 */
    public static int title(TextView view) {
        return sp(view, TITLE_SP);
    }

    /** 封面角标字号（px）：16sp 按角标 View 的 scaledDensity 换算。 */
    public static int sub(TextView view) {
        return sp(view, SUB_SP);
    }

    /**
     * 把封面角标横向框在封面宽度内，超出即裁切，避免溢到相邻列。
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

    private static int sp(TextView view, float sp) {
        return Math.round(sp * view.getResources().getDisplayMetrics().scaledDensity);
    }
}
