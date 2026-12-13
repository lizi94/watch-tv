package com.fongmi.android.tv.update;

import android.text.TextUtils;

import java.util.regex.Pattern;

/**
 * 把 GitHub Release 的 Markdown 正文转成**给人看的纯文本**（R174）。
 *
 * <p><b>为什么需要</b>：更新日志弹窗是一个普通 TextView，直接塞 {@code release.body}
 * 就会把 {@code ## 一、…}、{@code - **手机端**：…}、{@code | 片源 | … |} 原样显示出来，
 * 老人看到的是满屏井号和竖线。</p>
 *
 * <p><b>为什么不上 Markdown 渲染库</b>：只为了一个更新日志弹窗引入完整渲染器
 * （标题层级、表格样式、图片），既增体积又要给电视端重新适配焦点与字号；
 * 这里只做「去掉标记、保留文字」—— 老人需要的正是这个。</p>
 *
 * <p>只处理 GitHub Release 里实际会出现的语法，不追求完整 CommonMark：
 * 标题 / 粗体 / 斜体 / 行内代码 / 链接 / 图片 / 引用 / 列表 / 表格 / 分隔线 / HTML 标签。</p>
 */
public final class Markdown {

    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)]\\([^)]*\\)");
    private static final Pattern BREAK = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern TAG = Pattern.compile("(?i)</?[a-z][^>]*>");
    private static final Pattern BOLD = Pattern.compile("\\*\\*([^*]+)\\*\\*|__([^_]+)__");
    private static final Pattern ITALIC = Pattern.compile("(?<![\\w*])\\*([^*\\n]+)\\*(?![\\w*])");
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s*");
    private static final Pattern QUOTE = Pattern.compile("^>\\s?");
    private static final Pattern BULLET = Pattern.compile("^[-*+]\\s+");
    private static final Pattern RULE = Pattern.compile("^[-*_]{3,}$");
    private static final Pattern TABLE_LINE = Pattern.compile("^\\|?[\\s:|-]{3,}\\|?$");

    private Markdown() {
    }

    public static String plain(String source) {
        if (TextUtils.isEmpty(source)) return "";
        String text = source.replace("\r\n", "\n").replace("\r", "\n");
        text = BREAK.matcher(text).replaceAll("\n");
        text = TAG.matcher(text).replaceAll("");
        text = IMAGE.matcher(text).replaceAll("");
        text = LINK.matcher(text).replaceAll("$1");
        text = text.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">");

        StringBuilder out = new StringBuilder(text.length());
        boolean fence = false;
        for (String raw : text.split("\n", -1)) {
            String line = raw.trim();
            if (line.startsWith("```")) {
                fence = !fence;
                continue;
            }
            if (!fence) {
                if (RULE.matcher(line).matches()) {
                    out.append('\n');
                    continue;
                }
                if (TABLE_LINE.matcher(line).matches()) continue;
                if (line.startsWith("|")) line = table(line);
                // 标题前留一个空行：段落之间不做分隔的话，标题会粘在上一段末尾。
                if (line.matches("^#{1,6}\\s+.*") && out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                line = HEADING.matcher(line).replaceFirst("");
                line = QUOTE.matcher(line).replaceFirst("");
                line = BULLET.matcher(line).replaceFirst("· ");
                line = inline(line);
            }
            out.append(line).append('\n');
        }
        return collapse(out.toString());
    }

    /** 表格行：`| a | b | c |` → `a ／ b ／ c`。 */
    private static String table(String line) {
        String body = line;
        if (body.startsWith("|")) body = body.substring(1);
        if (body.endsWith("|")) body = body.substring(0, body.length() - 1);
        String[] cells = body.split("\\|");
        StringBuilder joined = new StringBuilder();
        for (String cell : cells) {
            String value = cell.trim();
            if (value.isEmpty()) continue;
            if (joined.length() > 0) joined.append(" ／ ");
            joined.append(value);
        }
        return joined.toString();
    }

    /** 行内标记：粗体、斜体、行内代码。 */
    private static String inline(String line) {
        // `$1$2`：两种粗体写法只有一个分组能命中，另一个为空，正好拼回原文。
        String text = BOLD.matcher(line).replaceAll("$1$2");
        text = ITALIC.matcher(text).replaceAll("$1");
        return text.replace("`", "");
    }

    /** 连续空行压成一个，首尾 trim。 */
    private static String collapse(String text) {
        String compact = text.replaceAll("\n{3,}", "\n\n");
        return compact.trim();
    }
}
