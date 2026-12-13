package com.fongmi.android.tv.update;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import androidx.core.content.FileProvider;

import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;

/**
 * 拉起系统安装器的**唯一出口**（R174）。
 *
 * <p>拆出来之前，{@code UpdateService#install} 只有一条路：{@code ACTION_VIEW + FileProvider}。
 * 这条路的失败率在不同电视固件上差别很大 —— 部分 TCL / 创维 / 海信 / 盒子根本没有能接
 * {@code ACTION_VIEW} 的安装界面，{@code startActivity} 直接抛 {@code ActivityNotFoundException}，
 * 而旧代码把它连同其它异常一起收成一句「安装失败」，真机上完全看不出是"没有安装器"还是"没授权"。</p>
 *
 * <p><b>三级兜底</b>（按成功率从高到低，前一级抛异常才走下一级）：</p>
 * <ol>
 *   <li>{@link #view}：标准做法，系统安装器界面最熟；</li>
 *   <li>{@link #session}：{@link PackageInstaller} 会话安装 —— 只要能装 APK 的 Android 都有这套 API，
 *       不依赖"有没有导出 ACTION_VIEW 的安装界面"；</li>
 *   <li>都没有 → 明确告诉用户"这台设备没有可用的安装器"，不再用一句「安装失败」糊过去。</li>
 * </ol>
 *
 * <p>⛔ 未知来源授权仍然先判：Android 8+ 没授权时直接装会静默失败，
 * 且部分 TV 固件的「未知来源」设置页本身缺失 —— 那种情况继续尝试安装（有些固件
 * {@code canRequestPackageInstalls()} 恒 false 但实际允许安装），而不是把用户卡在跳不过去的设置页。</p>
 */
public final class ApkInstaller {

    private static final String TAG = "ApkInstaller";

    /** 下载完成通知点「安装」→ 先打开应用，应用收到这个标记后立即进安装流程。 */
    public static final String EXTRA_INSTALL = "install_update";

    /** 会话安装的结果回调 action（与 {@code InstallResultReceiver} 的 intent-filter 必须一致）。 */
    static final String ACTION_RESULT = "com.fongmi.android.tv.action.INSTALL_RESULT";

    private ApkInstaller() {
    }

    public static void install(Context context, File apk) {
        if (apk == null || !apk.isFile() || apk.length() <= 0) {
            Notify.show(R.string.update_file_missing);
            return;
        }
        // ① 未知来源：能跳到设置页就先跳（回来再按一次即可）；跳不过去就继续尝试安装。
        if (needsSourcePermission(context) && openSourceSettings(context)) {
            Notify.show(R.string.update_need_install_permission);
            return;
        }
        StringBuilder reason = new StringBuilder();
        if (view(context, apk, reason)) return;
        if (session(context, apk, reason)) return;
        // 三类失败分开说，别让老人对着「安装失败」四个字猜：
        //   ① 固件禁止安装第三方应用；② 根本没有能接 APK 的安装器；③ 其它（把真实原因带出来）。
        String why = reason.toString();
        if (why.contains("SecurityException")) Notify.show(R.string.update_system_block);
        else if (why.isEmpty() || why.contains("ActivityNotFoundException")) Notify.show(R.string.update_install_no_installer);
        else Notify.show(ResUtil.getString(R.string.update_install_failed) + "\n" + why);
    }

    private static boolean needsSourcePermission(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        try {
            return !context.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable e) {
            return false;
        }
    }

    /** 打开「安装未知应用」授权页；固件没有这个页面时退到应用详情页。都打不开返回 false。 */
    private static boolean openSourceSettings(Context context) {
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (start(context, intent)) return true;
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.getPackageName()));
        details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return start(context, details);
    }

    private static boolean start(Context context, Intent intent) {
        try {
            context.startActivity(intent);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "settings intent unavailable: " + intent.getAction());
            return false;
        }
    }

    /** 一级：{@code ACTION_VIEW} + FileProvider。 */
    private static boolean view(Context context, File apk, StringBuilder reason) {
        try {
            Uri uri = FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".provider", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(intent);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "ACTION_VIEW install failed: " + e);
            reason.append(e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 二级：{@link PackageInstaller} 会话安装。
     *
     * <p>不依赖任何"导出的安装界面"：把 APK 写进会话再 commit，系统自己弹确认框
     * （{@link PackageInstaller#STATUS_PENDING_USER_ACTION} 由 {@link InstallResultReceiver} 拉起）。</p>
     */
    private static boolean session(Context context, File apk, StringBuilder reason) {
        try {
            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            int id = installer.createSession(params);
            try (PackageInstaller.Session session = installer.openSession(id)) {
                try (OutputStream out = session.openWrite("base.apk", 0, apk.length()); FileInputStream in = new FileInputStream(apk)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                    session.fsync(out);
                }
                session.commit(resultIntent(context).getIntentSender());
            }
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "session install failed: " + e);
            if (reason.length() > 0) reason.append(" / ");
            reason.append(e.getClass().getSimpleName());
            return false;
        }
    }

    private static android.app.PendingIntent resultIntent(Context context) {
        Intent intent = new Intent(ACTION_RESULT).setPackage(context.getPackageName());
        int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
        // Android 12+ 起可变性必须显式声明；系统要往回调 Intent 里塞 EXTRA_INTENT/EXTRA_STATUS，
        // 必须是 MUTABLE。低版本没有这个常量语义，传 0 即可。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= android.app.PendingIntent.FLAG_MUTABLE;
        return android.app.PendingIntent.getBroadcast(context, 0x1D74, intent, flags);
    }

    /** 供调用方组装"打开应用并安装"的入口 Intent。 */
    public static Intent openAppIntent(Context context) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (intent == null) intent = new Intent();
        intent.putExtra(EXTRA_INSTALL, true);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }
}
