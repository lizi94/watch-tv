package com.fongmi.android.tv.receiver;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.SystemClock;
import android.os.UserManager;
import android.util.Log;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.utils.BootLauncher;
import com.fongmi.android.tv.utils.BootSession;
import com.fongmi.android.tv.utils.GuardSelfHeal;

/**
 * 开机拉起界面（2026-10-29 新增，2026-10-30 / R103 收敛为「四入口之一」）。
 *
 * <p>本 Receiver 现在只负责「把某条系统事件翻译成一次拉起请求」，真正的拉起动作统一交给
 * {@link BootLauncher}。四条件入口的分工：</p>
 *
 * <ul>
 *   <li>{@code LOCKED_BOOT_COMPLETED} —— 解锁前最早的一次机会，进程先起来；已解锁则直接拉起。</li>
 *   <li>{@code USER_UNLOCKED} —— 解锁完成，此时才能安全读偏好、正常显示界面。</li>
 *   <li>{@code BOOT_COMPLETED} / {@code QUICKBOOT_POWERON} —— 传统兜底，部分固件会拖到很久之后。</li>
 *   <li>{@link App#ACTION_PREHEAT} —— 本应用自己的媒体库服务被系统绑定时发出的预热信号，
 *       用于「广播被厂商拦掉」的机型（详见 {@code PlaybackService#onCreate}）。</li>
 * </ul>
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootRetry";
    /** 内部重试 action：显式 Intent 自派发，不需要在 Manifest 里声明。 */
    private static final String ACTION_RETRY = "com.fongmi.android.tv.action.BOOT_RETRY";
    private static final String EXTRA_STEP = "step";
    /** 用户解锁完成（相当于「已经能显示界面了」），见 Manifest 里给本 Receiver 加的 filter。 */
    private static final String ACTION_USER_UNLOCKED = "android.intent.action.USER_UNLOCKED";
    /**
     * 解锁后拉起只在这个时间窗内生效（毫秒）。
     *
     * <p>USER_UNLOCKED 不只在开机时发：切换用户、重装、某些固件刷新用户状态都会再发一次。
     * 若不加窗口限制，用户半夜正在看别的应用时会突然被拉进本软件。</p>
     *
     * <p><b>R171 已删除本常量</b>：判据改用 {@link BootSession#inBootPhase()}（进程启动 ≤15 分钟）——
     * 它问的是同一个问题「这个进程是不是开机后不久起的」，但不受进程启动延迟影响；
     * 切用户/重装发生在开机很久之后，{@code inBootPhase()} 天然为 false。</p>
     */
    /**
     * 首次尝试之后的补偿重试时间表（毫秒，累进延迟）。
     *
     * <p><b>为什么需要重试</b>：部分固件（TCL / 雷鸟等）在开机阶段有自己的流程（开机广告、
     * 预装应用自检），这期间会「扣住」第三方 App 的启动请求 —— 用户的实测现象就是
     * 「桌面已经出来，但本软件要再等约 2 分钟才自己弹出来」。只发一次 startActivity
     * 撞不上固件放行的那个窗口，多次尝试才有机会命中。</p>
     *
     * <p>思路参考 aerial-tv（https://github.com/pengchujin/aerial-tv）的桌面守护：
     * 它用常驻无障碍服务持续抢占；这里刻意<b>不引入常驻服务</b>（本机内存只有 982MB），
     * 只用有限次数的定时补偿，代价小得多。</p>
     *
     * <p><b>R150 拉长到约 7 分半（累进 3+8+15+30+60+120+240 ≈ 476 秒）</b>：原表只到 30 秒，
     * 而 TCL 实测「开机 08:37:42 → 本进程 08:43:01 才被创建」= <b>5 分 19 秒</b> ——
     * 30 秒的重试窗口全程落在进程还没起来的那段时间里，等于一次都没重试（补偿形同虚设）。
     * 拉长后仍由 {@code setting.isBootAutostart()} 与 {@code BootLauncher} 的 1 秒硬闸门约束，
     * 不会在开机后很久突然抢屏：{@code forBoot} 内部的「界面已在前台就跳过」是最后一道闸。</p>
     */
    private static final long[] RETRY_DELAYS = {3_000L, 8_000L, 15_000L, 30_000L, 60_000L, 120_000L, 240_000L};
    /** PendingIntent 的 requestCode 基址，用 step 偏移区分，避免几次重试互相覆盖。 */
    private static final int REQ_BASE = 0x0B07;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        boolean retry = ACTION_RETRY.equals(action);
        boolean lockedBoot = Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action);
        boolean userUnlocked = ACTION_USER_UNLOCKED.equals(action);
        boolean preheat = App.ACTION_PREHEAT.equals(action);
        if (!retry && !lockedBoot && !userUnlocked && !preheat && !isBootAction(action)) return;
        // R150：「系统确实认为这是开机」的独立证据 —— 四个开机类 action 先打标，
        //   首页 classifyLaunch 把它作为开机会话的**第四判据**（读取即消费、10 分钟内有效，见 BootSession）。
        //   兜的是「广播确实送达、但原有三条判据（5 分钟窗 / 熄屏快照 / 快速开机）在个别机型上全部落空」
        //   的缺口：TCL 实测开机到进程起来要 5 分 19 秒，单超那 5 分钟窗 19 秒就让直达整条链失效。
        //   USER_UNLOCKED 只在开机时间窗内才算（窗外是切用户 / 重装，不是开机）。
        //   ⚠ 必须放在各分支早退之前 —— lockedBoot / userUnlocked 分支都会提前 return。
        if (lockedBoot || isBootAction(action)
                || (userUnlocked && BootSession.inBootPhase())) {
            BootSession.markBootIntent();
            // R150：开机是「守护最可能静默失效」的时刻 —— 无障碍绑定依赖进程存在，开机早期
            //   进程还没起来时绑失败，系统之后不再重试（TCL 实测：设置值全对、app=null）。
            //   这里试一次自愈：仅当「设置里有本服务、但 GuardState 说没绑上」时才强制重绑；
            //   未授权 WRITE_SECURE_SETTINGS / 已绑上 / 用户没开过 —— 三种情况都是零动作。
            GuardSelfHeal.ensure(context, "开机广播 " + action);
        }
        // ★2026-10-30（R100）实测：TCL 把 BOOT_COMPLETED 拖到开机约 79~81 秒才处理完，
        //   「桌面 11.5 秒就绪、本进程 28.6 秒才被无障碍绑定创建、界面 41 秒才显示」。
        //   所以补一条更早的路径：LOCKED_BOOT_COMPLETED（directBootAware，开机十几秒就发）
        //   → 若用户已解锁就立刻拉起；未解锁则等 USER_UNLOCKED 再拉。
        //   注意：解锁前读不到凭据加密存储（SharedPreferences 会抛 IllegalStateException），
        //   这条路径上的所有开关读取都已在 BootLauncher 内部 try/catch 兜住。
        if (lockedBoot) {
            Log.i(TAG, "LOCKED_BOOT_COMPLETED，提前预热进程");
            if (isUserUnlocked(context)) BootLauncher.forBoot(context, "LOCKED_BOOT");
            return;
        }
        if (userUnlocked) {
            // 只在开机阶段内响应，避免运行期切用户时把用户从别的应用里拽走
            if (!BootSession.inBootPhase()) return;
            BootLauncher.forBoot(context, "USER_UNLOCKED");
            return;
        }
        if (preheat) {
            // 进程已被系统绑定媒体库服务拉起，趁这次机会把界面顶上。
            // R156：判据从「elapsedRealtime ≤ 120 秒」换成「有开机证据」（见 BootLauncher#hasBootEvidence）。
            //   同 RevivalListener：TCL 进程 5 分 19 秒才起，任何 120 秒窗口都必然落空。
            if (!BootLauncher.hasBootEvidence()) return;
            BootLauncher.forBoot(context, "媒体库绑定");
            return;
        }
        // R137（F3）：「快速开机」固件的 QUICKBOOT_POWERON 若在开机 5 分钟窗之外送达，
        // 说明这次「开机」实为待机唤醒（elapsedRealtime 未重置）—— 此时 inBootPhase() 为 false，
        // 部分固件待机又不发 SCREEN_OFF 广播，熄屏/亮屏快照判据也拿不到 ⇒ 唤醒直达三判据全落空。
        // 打上快速开机唤醒标记，首页把它也算进开机会话（90 秒内有效、用掉即清，见 BootSession）。
        if (!retry && "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            if (SystemClock.elapsedRealtime() > BootSession.BOOT_PHASE_MS) BootSession.markQuickBootWake();
        }
        // 直播配置预加载只做一次；重试不再重复注册网络回调，否则每次都会多挂一个 Callback
        if (!retry) registerCallback();
        // 「开机自启动」开关（长辈设置）：关闭后不再拉起，也就不必再排补偿重试。
        // 与「退出自动续播」（Setting.isAutoResume）分工不同：那项只管拉起后是否直进上次观看。
        if (!BootLauncher.isBootAutostartEnabled()) return;
        int step = retry ? intent.getIntExtra(EXTRA_STEP, 0) : 0;
        BootLauncher.forBoot(context, (retry ? "补偿重试 step=" : "BOOT_COMPLETED step=") + step);
        scheduleNext(context, step);
    }

    /** 用户是否已解锁（解锁后才能安全读偏好、也才能正常显示界面）。 */
    private boolean isUserUnlocked(Context context) {
        try {
            UserManager um = (UserManager) context.getSystemService(Context.USER_SERVICE);
            return um == null || um.isUserUnlocked();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 挂下一次补偿重试 —— 但<b>界面已经起来就不再排</b>（R171）。
     *
     * <p><b>旧问题</b>：本方法无条件按表排下一次，即使上一次已经成功把界面拉起，
     * 后面 6 次仍然会依次唤醒设备、唤醒进程、空跑一遍（{@code forBoot} 内部的「界面已在前台就跳过」
     * 只是在最后一步拦住 startActivity，耗电与唤醒已经发生）。TCL 这类机型上一次开机要排到
     * 7 分半，等于多唤醒 6 次。</p>
     *
     * <p><b>事实判据</b>：{@link App#activity()} 非空 = 界面已经在（不管前台后台），
     * 补偿重试的目的（「让界面起来」）已经达成，整条链结束。</p>
     *
     * <p>用 {@link AlarmManager#setAndAllowWhileIdle} 而不是 {@code setExactAndAllowWhileIdle}：
     * 后者在 Android 12+ 需要 {@code SCHEDULE_EXACT_ALARM} 运行时权限，普通侧载应用拿不到会直接抛
     * SecurityException；前者无需权限，开机阶段设备并不处于 doze，实际误差只有一两秒，足够。</p>
     */
    private void scheduleNext(Context context, int step) {
        if (step >= RETRY_DELAYS.length) {
            Log.i(TAG, "补偿重试结束，共尝试 " + (step + 1) + " 次");
            return;
        }
        if (hasVisibleUi()) {
            // R171：界面已起 ⇒ 目的达成，不再排后续（最坏只是少一次「用户自己关掉后再拉起」的机会，
            //   那本来就不该由开机补偿重试负责）。
            Log.i(TAG, "界面已起，结束补偿重试（step=" + step + "）");
            return;
        }
        try {
            Intent i = new Intent(context, BootReceiver.class);
            i.setAction(ACTION_RETRY);
            i.putExtra(EXTRA_STEP, step + 1);
            PendingIntent pi = PendingIntent.getBroadcast(context, REQ_BASE + step, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + RETRY_DELAYS[step], pi);
        } catch (Throwable t) {
            Log.w(TAG, "挂重试失败 step=" + step, t);
        }
    }

    /** 本软件是否已有可见界面（App 在 Activity 生命周期回调里维护当前 Activity）。 */
    private boolean hasVisibleUi() {
        try {
            return App.activity() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isBootAction(String action) {
        return Intent.ACTION_BOOT_COMPLETED.equals(action) || "android.intent.action.QUICKBOOT_POWERON".equals(action);
    }

    private void registerCallback() {
        ((ConnectivityManager) App.get().getSystemService(Context.CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(new Callback());
    }

    static class Callback extends ConnectivityManager.NetworkCallback {

        @Override
        public void onAvailable(@NonNull Network network) {
            doJob();
        }

        @Override
        public void onLost(@NonNull Network network) {
        }

        private void doJob() {
            LiveConfig.get().init().load();
            ((ConnectivityManager) App.get().getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(this);
        }
    }
}
