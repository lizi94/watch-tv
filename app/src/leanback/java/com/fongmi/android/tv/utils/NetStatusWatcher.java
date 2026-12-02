package com.fongmi.android.tv.utils;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.App;

/**
 * 首页标题栏的网络状态指示（R169，仅 ③ 桌面版使用）。
 *
 * <p><b>只说四态</b>：有线 / WiFi / 移动数据 / 无网络。不给「已连接但打不开」单独一档 ——
 * 判据必须与 {@link NetAwait#isOnline()} 同口径：有活动网络 + {@code INTERNET} 即算已连接，
 * <b>不看</b> {@code NET_CAPABILITY_VALIDATED}。R131 已实测：国内大量电视/盒子完不成系统级联网
 * 校验（校验服务器不可达），该位恒为 false ⇒ 用它判异常会让图标常年飘红，老人以为电视坏了。</p>
 *
 * <p><b>为什么以太网单独扫一遍</b>：电视插网线时，系统默认网络仍可能是 WiFi（或 WiFi 未断开），
 * 只看默认网络会把「网线」显示成「WiFi」，与实际插线状态不符。所以先扫全部网络，有以太网就用它。</p>
 *
 * <p><b>线程</b>：{@code NetworkCallback} 来自系统线程，这里统一 {@code App.post} 回主线程再回调，
 * 调用方（Activity）不必关心线程。</p>
 *
 * <p>⛔ 必须与 {@link #release()} 成对使用（Activity 的 onDestroy），否则回调会投递到已销毁的实例。</p>
 */
public final class NetStatusWatcher {

    public static final int NONE = 0;
    public static final int WIFI = 1;
    public static final int ETHERNET = 2;
    public static final int CELLULAR = 3;

    public interface Callback {
        void onChanged(int state);
    }

    private final ConnectivityManager manager;
    private final Callback callback;
    private ConnectivityManager.NetworkCallback registered;

    public NetStatusWatcher(Context context, Callback callback) {
        this.manager = manager(context == null ? null : context.getApplicationContext());
        this.callback = callback;
    }

    /** 读当前网络状态（同步、只读系统服务状态，不发起任何网络请求）。 */
    public static int read(Context context) {
        try {
            ConnectivityManager manager = manager(context == null ? null : context.getApplicationContext());
            if (manager == null) return NONE;
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
                if (capabilities == null) continue;
                if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return ETHERNET;
            }
            Network active = manager.getActiveNetwork();
            if (active == null) return NONE;
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(active);
            if (capabilities == null) return NONE;
            if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return NONE;
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return CELLULAR;
            // WiFi 与「VPN 等传输类型不可见」都按无线显示：电视上这是最常见形态，且不会误判成断网。
            return WIFI;
        } catch (Exception e) {
            return NONE;
        }
    }

    /** 注册监听并立刻同步一次当前状态。重复调用无副作用。 */
    public void start() {
        if (manager == null || registered != null) return;
        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                dispatch();
            }

            @Override
            public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities capabilities) {
                dispatch();
            }

            @Override
            public void onLost(@NonNull Network network) {
                dispatch();
            }
        };
        try {
            manager.registerDefaultNetworkCallback(callback);
            registered = callback;
        } catch (Exception ignored) {
            // 个别 ROM 的系统服务异常：退化为「只在 onResume 时同步一次」，不闪退、不影响刷新按钮。
        }
        dispatch();
    }

    /** 主动同步一次（回调不会重放，onResume 需要补一次）。 */
    public void refresh() {
        dispatch();
    }

    /** 注销回调。与 {@link #start()} 成对。 */
    public void release() {
        if (manager == null || registered == null) return;
        try {
            manager.unregisterNetworkCallback(registered);
        } catch (Exception ignored) {
        }
        registered = null;
    }

    private void dispatch() {
        App.post(() -> {
            if (callback != null) callback.onChanged(read(App.get()));
        });
    }

    private static ConnectivityManager manager(Context context) {
        if (context == null) return null;
        try {
            return (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }
}
