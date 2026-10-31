package com.zdjl.auto.util;

import com.zdjl.auto.util.Prefs;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * v2.35.84 HTTP 触发接口的鉴权与监听范围配置（安全加固）。
 *
 * <p><b>为什么默认强制鉴权</b>：HTTP 接口能拉起任意脚本，而脚本引擎内含
 * {@code SHELL_CMD}（Shizuku / su）节点，一次调用等价于一次远程命令执行。
 * 旧实现是"配置了 token 才校验"，即 token 为空 = 完全放行，且首个版本默认就是空，
 * 因此任何能访问该端口的人（同 Wi-Fi 设备、同机恶意 App）都能直接跑脚本。
 * 这里改成 fail-closed：token 缺失时<b>自动生成一个随机值</b>，而不是放行。
 *
 * <p><b>监听范围</b>：默认只绑 127.0.0.1。局域网属于不可信网络，需要用户在
 * 「我的 → 触发器」里显式开启 {@link #KEY_ALLOW_LAN} 才会绑 0.0.0.0。
 */
public final class TriggerAuth {

    public static final String KEY_TOKEN = "token";
    /** 是否监听 0.0.0.0（局域网可访问）。默认 false。 */
    public static final String KEY_ALLOW_LAN = "allow_lan";
    /**
     * 兼容旧用法：本机回环来源免鉴权。默认 false。
     * （回环仍可被同一设备上的任意 App 调用，故不默认开启。）
     */
    public static final String KEY_LOOPBACK_NOAUTH = "loopback_noauth";

    private TriggerAuth() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return Prefs.of(ctx, Prefs.TRIGGER);
    }

    /**
     * 取当前 token；从未设置过则自动生成并落盘。
     * 保证返回值非空——鉴权方不必再处理"空 token"这条分支。
     */
    public static synchronized String ensureToken(Context ctx) {
        String t = prefs(ctx).getString(KEY_TOKEN, "");
        if (t == null || t.isEmpty()) {
            t = randomToken();
            prefs(ctx).edit().putString(KEY_TOKEN, t).apply();
        }
        return t;
    }

    /** 读取现有 token（可能为空，仅用于 UI 展示）。 */
    public static String peekToken(Context ctx) {
        String t = prefs(ctx).getString(KEY_TOKEN, "");
        return t == null ? "" : t;
    }

    /** 重新生成一个随机 token（用户在 UI 里主动轮转时使用）。 */
    public static synchronized String rotateToken(Context ctx) {
        String t = randomToken();
        prefs(ctx).edit().putString(KEY_TOKEN, t).apply();
        return t;
    }

    /**
     * 设置一个自定义 token。留空时回落到随机生成——
     * 本接口不提供"关闭鉴权"这条路。
     */
    public static synchronized void setToken(Context ctx, String token) {
        String t = token == null ? "" : token.trim();
        if (t.isEmpty()) {
            t = randomToken();
        }
        prefs(ctx).edit().putString(KEY_TOKEN, t).apply();
    }

    public static boolean allowLan(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ALLOW_LAN, false);
    }

    public static void setAllowLan(Context ctx, boolean allow) {
        prefs(ctx).edit().putBoolean(KEY_ALLOW_LAN, allow).apply();
    }

    public static boolean loopbackNoAuth(Context ctx) {
        return prefs(ctx).getBoolean(KEY_LOOPBACK_NOAUTH, false);
    }

    public static void setLoopbackNoAuth(Context ctx, boolean allow) {
        prefs(ctx).edit().putBoolean(KEY_LOOPBACK_NOAUTH, allow).apply();
    }

    /**
     * 判断一次 HTTP 请求是否放行。
     *
     * @param supplied 调用方提供的 token（可为 null）
     * @param fromLoopback 请求来源是否为回环地址
     */
    public static boolean authorized(Context ctx, String supplied,
            boolean fromLoopback) {
        // 仅当用户显式在 UI 里开启"本机免鉴权"时，回环来源才跳过校验
        if (fromLoopback && loopbackNoAuth(ctx)) {
            return true;
        }
        if (supplied == null || supplied.isEmpty()) {
            return false;
        }
        return constantTimeEquals(ensureToken(ctx), supplied);
    }

    /**
     * 常量时间比较：避免 String.equals 逐字符提前返回构成的时序侧信道
     * （攻击者可据此逐位爆破 token）。
     */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        byte[] x = a.getBytes(StandardCharsets.UTF_8);
        byte[] y = b.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(x, y);
    }

    private static String randomToken() {
        byte[] b = new byte[18];
        new SecureRandom().nextBytes(b);
        return Base64.encodeToString(b,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
