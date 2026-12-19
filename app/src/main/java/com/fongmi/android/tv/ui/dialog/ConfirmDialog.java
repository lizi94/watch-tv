package com.fongmi.android.tv.ui.dialog;

import androidx.annotation.StringRes;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogConfirmBinding;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * 适老化二次确认弹窗：大字号提示 + 两个大按钮。
 * 用于删除、清空、恢复默认、停用全部站源等不可逆操作，避免误触。
 * 弹窗跑在独立 Window 中，焦点天然不会穿透到背后的界面。
 *
 * <p><b>为什么上移到 main</b>：站源管理页（main）里的「停用全部站源」也是同一类不可逆操作，
 * 以前它只能用裸 {@code MaterialAlertDialogBuilder}（因为本类只在 leanback 有），
 * 电视端观感与其它确认框不一致 —— 等于凭空多出一种弹窗样式。
 * 上移后双端共用同一个确认框：电视端用 {@code ag_*} 大按钮版，手机版用仿系统对话框观感版，
 * 各自与本机「历史记录 / 收藏」里的确认框保持同一种样式。
 * 包名不变，10 处既有调用者的 import 一行都不用改。</p>
 */
public class ConfirmDialog extends BaseAlertDialog {

    private static final String KEY_MESSAGE = "message";
    private static final String KEY_MESSAGE_TEXT = "messageText";
    private static final String KEY_POSITIVE_FOCUS = "positiveFocus";

    private DialogConfirmBinding binding;
    private Runnable callback;
    private int message;
    private CharSequence messageText;
    /** 电视端默认焦点是否改落「确定」（仅单条删除这类已明确指向对象后的确认使用）。 */
    private boolean positiveFocus;

    public static ConfirmDialog create() {
        return new ConfirmDialog();
    }

    public ConfirmDialog message(@StringRes int message) {
        this.message = message;
        persist(KEY_MESSAGE, message);
        return this;
    }

    /** 动态文案（如带数量的批量删除确认）。 */
    public ConfirmDialog message(CharSequence text) {
        this.messageText = text;
        persist(KEY_MESSAGE_TEXT, text);
        return this;
    }

    /**
     * 确认后的动作。
     *
     * <p>Runnable 无法进 arguments（不可序列化），因此这个弹窗若遇上配置变更 / 进程被回收后
     * 重建，动作会丢失 —— 此时「确定」只关闭弹窗、不执行任何操作。<b>这是刻意选择的兜底</b>：
     * 确认框对应的都是删除 / 清空 / 恢复默认这类不可逆操作，宁可让用户重新点一次，
     * 也绝不能因为回调丢失而去执行一个语义不明的动作。</p>
     */
    public ConfirmDialog callback(Runnable callback) {
        this.callback = callback;
        return this;
    }

    /**
     * 电视端默认焦点改落「确定」（R179）。
     *
     * <p>长按卡片出现删除图标后，再按 OK 会弹出本确认框；原先电视端一律把默认焦点放在「取消」，
     * 老人顺着连按 OK 只会关掉弹窗，表现为「点了删不掉」。单条删除时用户已明确指向该条，
     * 这里把默认焦点改到「确定」，按 OK 即确认。清空全部等批量/全局危险操作<b>不调用</b>本方法，
     * 仍保持默认焦点「取消」。</p>
     */
    public ConfirmDialog positiveFocus() {
        this.positiveFocus = true;
        persist(KEY_POSITIVE_FOCUS, true);
        return this;
    }

    @Override
    protected void restoreArguments() {
        message = persistedInt(KEY_MESSAGE, message);
        messageText = persistedText(KEY_MESSAGE_TEXT, messageText);
        positiveFocus = persistedBoolean(KEY_POSITIVE_FOCUS, false);
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogConfirmBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        // message 兜底判 0：Resource ID 0 会让 setText() 抛 Resources.NotFoundException。
        if (messageText != null) binding.message.setText(messageText);
        else if (message != 0) binding.message.setText(message);
    }

    @Override
    protected void initEvent() {
        binding.cancel.setOnClickListener(v -> dismiss());
        binding.positive.setOnClickListener(v -> onPositive());
    }

    private void onPositive() {
        dismiss();
        if (callback != null) callback.run();
    }

    @Override
    public void onStart() {
        super.onStart();
        // 电视版才需要「收窄窗口 + 默认焦点落取消」：手机是触屏，0.45 屏宽的窄条反而难看，
        // 也没有遥控器连按的问题。
        // ⛔ R153：原先这里有一个私有 isLeanback() 直接比对 "leanback".equals(BuildConfig.FLAVOR)，
        //   拆 flavor 后会恒为 false ⇒ 电视端退化成手机样式。已删除该包装方法，统一走
        //   Util.isLeanback() 的前缀匹配（全树唯一判定入口）。
        if (!Util.isLeanback()) return;
        setWidth(0.45f);
        // 适老化：
        //   · 默认焦点落在「取消」：清空全部 / 批量删除 / 恢复默认等不可逆操作，连按 OK 不应直接命中危险项；
        //   · 单条删除（positiveFocus()）默认焦点落「确定」：用户已长按选中具体一条，按 OK 即确认删除。
        (positiveFocus ? binding.positive : binding.cancel).requestFocus();
    }
}
