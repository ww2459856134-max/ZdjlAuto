package com.zdjl.auto.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.model.Script;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v2.35.84 外部调用入口（自定义 scheme / 广播 / 快捷方式）的统一风控。
 *
 * <p><b>问题</b>：三个 exported 组件此前对调用方零校验。任意 App 只要
 * {@code startActivity(Intent.ACTION_VIEW, Uri.parse("zdjl://do_action?name=xx"))}
 * 就能拉起任意脚本；而脚本里存在 {@code SHELL_CMD} 节点，等价于把自己的
 * 命令执行能力开放给整机所有 App。更隐蔽的是变量注入——URL / Intent extras 里
 * 除 name/id 之外的<b>任意键值对都会被写进引擎变量</b>，可以覆盖脚本中的
 * 「金额」「收款账号」「导出路径」这类关键变量，哪怕脚本本身从未打算从外部取值。
 *
 * <p><b>策略</b>（优先级从高到低）：
 * <ol>
 *   <li>广播用 signature 级自定义权限保护（见 AndroidManifest），系统层面拦截；</li>
 *   <li>scheme 调用必须携带 {@code secret}，取值为应用内生成的随机串</li>
 *       ——scheme 启动拿不到可信调用方身份，只能靠共享密钥；</li>
 *   <li>变量一律走白名单：只允许覆盖脚本里确实用到的 {@code {{变量名}}}；</li>
 *   <li>老用户可在 UI 里显式打开「允许任意 App 调用」降级（默认关闭）。</li>
 * </ol>
 */
public final class ExternalCallGuard {

    /** 保护广播的 signature 级权限名，需与 AndroidManifest 中声明一致。 */
    public static final String PERMISSION_RUN =
            "com.zdjl.auto.permission.RUN_SCRIPT";
    public static final String EXTRA_SECRET = "secret";
    public static final String QUERY_SECRET = "secret";

    private static final String KEY_SECRET = "call_secret";
    private static final String KEY_ALLOW_ANY = "allow_any_caller";

    private ExternalCallGuard() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return Prefs.of(ctx, Prefs.TRIGGER);
    }

    /** 外部调用密钥（首次使用时自动生成），复制调用链接时应带上它。 */
    public static synchronized String ensureSecret(Context ctx) {
        String s = prefs(ctx).getString(KEY_SECRET, "");
        if (s == null || s.isEmpty()) {
            byte[] b = new byte[18];
            new SecureRandom().nextBytes(b);
            s = Base64.encodeToString(b,
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            prefs(ctx).edit().putString(KEY_SECRET, s).apply();
        }
        return s;
    }

    /** 用户主动降级：允许任意 App 调用（不安全，仅老脚本兼容时用）。 */
    public static boolean allowAnyCaller(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ALLOW_ANY, false);
    }

    public static void setAllowAnyCaller(Context ctx, boolean allow) {
        prefs(ctx).edit().putBoolean(KEY_ALLOW_ANY, allow).apply();
    }

    /**
     * scheme / extras 型外部调用的放行判断。
     *
     * @param supplied 调用方提供的 secret（可为 null）
     */
    public static boolean secretOk(Context ctx, String supplied) {
        if (allowAnyCaller(ctx)) {
            return true;
        }
        if (supplied == null || supplied.isEmpty()) {
            return false;
        }
        byte[] a = ensureSecret(ctx).getBytes(StandardCharsets.UTF_8);
        byte[] b = supplied.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }

    // ---------------------------------------------------------- 变量白名单

    private static final Pattern VAR_REF =
            Pattern.compile("\\{\\{([^{}]{1,64})\\}\\}");
    private static final Pattern IDENT = Pattern.compile(
            "[A-Za-z_\\u4e00-\\u9fa5][A-Za-z0-9_\\u4e00-\\u9fa5]*");

    /**
     * 收集脚本里实际引用到的变量名：把每个动作序列化成 JSON 后统一扫描
     * {@code {{...}}}，表达式（如 {@code {{金额+1}}}）再拆出其中的标识符。
     */
    public static Set<String> declaredVarNames(Script s) {
        Set<String> names = new HashSet<>();
        if (s == null) {
            return names;
        }
        StringBuilder sb = new StringBuilder();
        if (s.getName() != null) {
            sb.append(s.getName());
        }
        List<Action> acts = s.getActions();
        if (acts != null) {
            for (Action a : acts) {
                try {
                    org.json.JSONObject j = a.toJson();
                    if (j != null) {
                        sb.append(j.toString());
                    }
                } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ExternalCallGuard Throwable: " + ignored);  // 单个动作序列化失败不影响其余
        }
            }
        }
        collect(sb.toString(), names);
        return names;
    }

    private static void collect(String text, Set<String> out) {
        Matcher m = VAR_REF.matcher(text);
        while (m.find()) {
            String expr = m.group(1);
            if (IDENT.matcher(expr).matches()) {
                out.add(expr);
                continue;
            }
            // 表达式形态：把它内部出现的标识符也登记为可写变量
            Matcher im = IDENT.matcher(expr);
            while (im.find()) {
                out.add(im.group());
            }
        }
    }

    /** 过滤结果：允许写入的变量 + 被拒绝的变量名（用于提示与日志）。 */
    public static final class Filtered {
        public final Map<String, String> accepted;
        public final List<String> rejected;

        Filtered(Map<String, String> a, List<String> r) {
            accepted = a;
            rejected = r;
        }
    }

    /**
     * 按脚本声明过滤外部传入的变量，返回放行部分与被拒清单。
     *
     * <p>只放行脚本里确实引用过的名字，其余一律丢弃——外部调用方无权凭空
     * 造出一个变量去影响脚本逻辑（尤其是金额、账号、路径这类键）。
     */
    public static Filtered filterVars(Script s, Map<String, String> incoming) {
        Map<String, String> ok = new HashMap<>();
        List<String> bad = new ArrayList<>();
        if (incoming == null || incoming.isEmpty()) {
            return new Filtered(ok, bad);
        }
        Set<String> declared = declaredVarNames(s);
        for (Map.Entry<String, String> e : incoming.entrySet()) {
            String k = e.getKey();
            if (k == null || k.isEmpty()) {
                continue;
            }
            if (declared.contains(k)) {
                ok.put(k, e.getValue());
            } else {
                bad.add(k);
            }
        }
        return new Filtered(ok, bad);
    }
}
