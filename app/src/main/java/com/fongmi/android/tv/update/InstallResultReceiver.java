package com.fongmi.android.tv.update;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.text.TextUtils;

import androidx.core.content.IntentCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

/**
 * {@link PackageInstaller} 会话安装的结果回调（R174）。
 *
 * <p>会话安装不会像 {@code ACTION_VIEW} 那样直接把界面甩给系统：系统需要用户确认时，
 * 会把确认界面塞进 {@code EXTRA_INTENT} 抛回来，由这里拉起 —— 缺了这一步，会话会一直停在
 * 「等待用户操作」，表现就是"点了安装什么都没发生"。</p>
 *
 * <p>清单里 {@code exported=false}，只接自家 action，外部应用无法触发。</p>
 */
public class InstallResultReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent action = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent.class);
            if (action == null) return;
            action.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(action);
            } catch (Throwable e) {
                Notify.show(R.string.update_install_failed);
            }
            return;
        }
        // 安装成功由系统自己提示并替换应用，这里不再打扰；只有失败才需要说清原因。
        if (status == PackageInstaller.STATUS_SUCCESS) return;
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        Notify.show(ResUtil.getString(R.string.update_install_failed) + (TextUtils.isEmpty(msg) ? "" : "\n" + msg));
    }
}
