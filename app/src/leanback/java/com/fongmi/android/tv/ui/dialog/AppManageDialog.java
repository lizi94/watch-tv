package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.View;

import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.AppInfo;
import com.fongmi.android.tv.databinding.DialogAppManageBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.AppQuery;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * 应用列表 › 长按动作弹窗（电视版，仅自启版 home / guard；R184 A-A）。
 *
 * <p><b>为什么改成弹窗</b>：原内联管理行 @id/manageRow 高约 138dp，在 65 吋 + 极大字号档
 * （画布约 646×364dp）下占屏约 38%，网格只剩很少空间。改成「长按一格 → 弹出动作列表」后，
 * 页面不再为管理态预留任何高度（网格上方 0 占用）。</p>
 *
 * <p><b>动作与确认链不变</b>：本弹窗只负责把用户选的动作与包名经 FragmentResult 回传
 * （{@link #RESULT_KEY}），隐藏确认、卸载确认、置顶上限提示、应用信息跳转、焦点回位等
 * 全部仍由 {@code AppListActivity} 执行 —— 不持有 Activity 引用，弹窗重建 / 销毁后不会悬空。</p>
 */
public class AppManageDialog extends BaseAlertDialog {

    public static final String RESULT_KEY = "app_manage";
    public static final String ARG_ACTION = "action";
    public static final String ARG_PKG = "pkg";

    public static final String ACTION_PIN = "pin";
    public static final String ACTION_HIDE = "hide";
    public static final String ACTION_INFO = "info";
    public static final String ACTION_UNINSTALL = "uninstall";

    private static final String KEY_PKG = "pkg";
    private static final String KEY_LABEL = "label";
    private static final String KEY_SYSTEM = "system";

    private DialogAppManageBinding binding;
    private String pkg = "";
    private String label = "";
    private boolean system;

    public static AppManageDialog create() {
        return new AppManageDialog();
    }

    /** 必须在 show() 之前调用：pkg / 名称 / 是否系统应用写入 arguments，重建后可还原。 */
    public AppManageDialog item(AppInfo item) {
        pkg = item.getPkg();
        label = item.getLabel() == null ? "" : item.getLabel();
        system = item.isSystem();
        persist(KEY_PKG, pkg);
        persist(KEY_LABEL, label);
        persist(KEY_SYSTEM, system);
        return this;
    }

    @Override
    protected void restoreArguments() {
        pkg = persistedString(KEY_PKG, pkg);
        label = persistedString(KEY_LABEL, label);
        system = persistedBoolean(KEY_SYSTEM, system);
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogAppManageBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder()
                .setTitle(getString(R.string.app_manage_target, label))
                .setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        boolean pinned = AppQuery.isPinned(Setting.getPinnedApps(), pkg);
        boolean hidden = AppQuery.split(Setting.getHiddenApps()).contains(pkg);
        binding.pin.setText(pinned ? R.string.app_menu_unpin : R.string.app_menu_pin);
        binding.hide.setText(hidden ? R.string.app_menu_unhide : R.string.app_menu_hide);
        // 与旧内联管理区同一规则：固定第一格「系统设置」不允许隐藏，系统应用不提供卸载
        binding.hide.setVisibility(AppQuery.PKG_SETTINGS.equals(pkg) ? View.GONE : View.VISIBLE);
        binding.uninstall.setVisibility(system ? View.GONE : View.VISIBLE);
        binding.pin.requestFocus();
    }

    @Override
    protected void initEvent() {
        binding.pin.setOnClickListener(v -> finish(ACTION_PIN));
        binding.hide.setOnClickListener(v -> finish(ACTION_HIDE));
        binding.info.setOnClickListener(v -> finish(ACTION_INFO));
        binding.uninstall.setOnClickListener(v -> finish(ACTION_UNINSTALL));
    }

    private void finish(String action) {
        Bundle result = new Bundle();
        result.putString(ARG_ACTION, action);
        result.putString(ARG_PKG, pkg);
        getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
        dismiss();
    }
}
