package com.fongmi.android.tv.api.config;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.Task;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.bean.Header;
import com.github.catvod.bean.Proxy;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

abstract class BaseConfig {

    public static final int VOD = 0;
    public static final int LIVE = 1;
    public static final int WALL = 2;

    private final AtomicInteger taskId = new AtomicInteger(0);

    protected boolean sync;
    protected volatile Config config;
    private volatile Future<?> future;

    protected abstract String getTag();

    protected abstract Config defaultConfig();

    protected abstract void load(Config config) throws Throwable;

    protected abstract boolean isLoaded();

    public synchronized void ensureLoaded() {
        try {
            if (isLoaded()) return;
            if (config == null) config = defaultConfig();
            Server.get().start();
            load(config);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    protected void postEvent() {
        ConfigEvent.common();
    }

    public boolean needSync(String url) {
        return sync || config == null || TextUtils.isEmpty(config.getUrl()) || url.equals(config.getUrl());
    }

    public Config getConfig() {
        return config == null ? defaultConfig() : config;
    }

    protected void setHeaders(List<Header> headers) {
        OkHttp.responseInterceptor().addAll(headers);
    }

    protected void setProxy(List<Proxy> proxy) {
        OkHttp.selector().addAll(proxy);
    }

    protected void setHosts(List<String> hosts) {
        OkHttp.dns().addAll(hosts);
    }

    public void load(Callback callback) {
        int id = taskId.incrementAndGet();
        if (future != null && !future.isDone()) future.cancel(true);
        future = Task.submit(() -> loadConfig(id, config, callback));
        callback.start();
    }

    protected void loadConfig(int id, Config config, Callback callback) {
        try {
            Server.get().start();
            OkHttp.cancel(getTag());
            load(config);
            if (taskId.get() != id) return;
            if (config.equals(this.config)) config.update();
            App.post(() -> Notify.showThird(config.getNotice()));
            App.post(callback::success);
        } catch (Throwable e) {
            e.printStackTrace();
            if (isCanceled(e)) return;
            if (taskId.get() != id) return;
            if (TextUtils.isEmpty(config.getUrl())) App.post(() -> callback.error(""));
            else App.post(() -> callback.error(Notify.getError(R.string.error_config_get, e)));
        } finally {
            if (taskId.get() == id) postEvent();
        }
    }

    /**
     * 这次异常是不是「我们自己把它取消了」（换源、页面销毁、下一轮 load 顶掉上一轮）。
     *
     * <p>取消不回调 —— 调用方已经不再关心这一轮的结果。</p>
     *
     * <p>⛔⛔ R172：<b>超时必须判成失败，不能判成取消</b>。OkHttp 的连接/读取超时抛
     * {@link SocketTimeoutException}，而它是 {@link InterruptedIOException} 的子类 ——
     * 旧判据把它当取消 ⇒ {@link #loadConfig} 直接 return，<b>callback 一次都不回来</b>。
     * 现象就是「断网时点『刷新首页』没反应」：按钮停在「刷新中…」，自动重试链又已在点击时被撤掉，
     * 首页永久空到重启。同理，换源 / 换配置 / 直播 / 壁纸配置在超时场景下也全是静默的。</p>
     */
    protected boolean isCanceled(Throwable e) {
        if (hasTimeout(e)) return false;
        if ("Canceled".equals(e.getMessage())) return true;
        if (e instanceof InterruptedException) return true;
        if (e instanceof InterruptedIOException) return true;
        return e.getCause() instanceof InterruptedIOException;
    }

    /** 异常链上是否有超时（OkHttp 的超时可能被中途的包装层套一层，所以要顺着 cause 找）。 */
    private static boolean hasTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) return true;
            if (t.getCause() == t) return false;
        }
        return false;
    }

    protected JsonArray fetchArray(JsonObject object, String key) {
        return fetchArray(object, key, true);
    }

    /**
     * 解析 {@code headers / proxy / rules / doh} 这类「可以写成内联数组、也可以写成一个 URL」的字段。
     *
     * @param allowNetwork <b>false = 离线重建</b>（{@code VodConfig#loadFromCache}）：
     *                     只取内联数组，URL 形式的项直接跳过 —— 否则 {@link #fetch} 会在
     *                     <b>调用线程上同步下载</b>，而 loadFromCache 的调用链顶端是 Activity 主线程，
     *                     四项串行最坏 4×30s，表现就是「开机后画面一直不动」。
     *                     跳过不会丢规则：后台 {@code load()} 完成时会用 allowNetwork=true 重建一次，
     *                     URL 形式的规则那时补齐。
     */
    protected JsonArray fetchArray(JsonObject object, String key, boolean allowNetwork) {
        if (!object.has(key)) return new JsonArray();
        JsonElement element = object.get(key);
        if (element.isJsonObject()) return new JsonArray();
        if (element.isJsonPrimitive()) {
            // 整个字段就是一个 URL —— 离线态直接放弃
            if (!allowNetwork) return new JsonArray();
            element = fetch(element.getAsString());
        }
        JsonArray result = new JsonArray();
        for (JsonElement item : element.getAsJsonArray()) {
            if (item.isJsonPrimitive()) {
                // 数组里的每一项也是 URL
                if (!allowNetwork) continue;
                result.addAll(fetch(item.getAsString()));
            } else if (item.isJsonObject()) {
                result.add(item);
            }
        }
        return result;
    }

    private JsonArray fetch(String url) {
        try {
            JsonElement parsed = Json.parse(OkHttp.string(UrlUtil.convert(url)));
            return parsed.isJsonArray() ? parsed.getAsJsonArray() : new JsonArray();
        } catch (Exception e) {
            return new JsonArray();
        }
    }
}
