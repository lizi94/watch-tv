package com.fongmi.android.tv.ui.dialog;

import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogFeedbackBinding;
import com.fongmi.android.tv.utils.QRCode;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * 版本更新弹窗（电视版，R185；原「提交建议」R177）。
 *
 * <p>设置页「版本更新」优先调用系统浏览器；电视上普遍没有浏览器，打不开时改弹本窗：
 * 二维码（与设置页同一个链接，手机一扫即在手机浏览器里打开）+ 一句说明 + 「关闭」。
 * 这样老人在电视上不会遇到「按了没反应」或看不懂的失败提示。</p>
 *
 * <p>布局：DialogPanel 根容器 + 滚动区（二维码 + 说明）+ 底部「关闭」按钮。</p>
 */
public class FeedbackDialog extends BaseAlertDialog {

    private DialogFeedbackBinding binding;

    public static void show(FragmentActivity activity) {
        new FeedbackDialog().show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogFeedbackBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        binding.code.setImageBitmap(QRCode.getBitmap(requireContext(), Util.URL_FEEDBACK, 200, 0));
        binding.close.requestFocus();
    }

    @Override
    protected void initEvent() {
        binding.close.setOnClickListener(v -> dismiss());
    }

    @Override
    public void onStart() {
        super.onStart();
        setWidth(0.5f);
    }
}
