package com.zdjl.auto.service;

import android.content.Context;
import android.os.SystemClock;
import android.widget.Toast;

import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.model.Trigger;
import com.zdjl.auto.util.TriggerStore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v2.24.77 触发管理器：所有触发源（无障碍事件 / 服务 / 通知监听）统一从这里
 * 启动脚本。带同触发器 5 秒冷却，防止事件风暴重复拉起。
 */
public final class TriggerManager {

    private static final long COOLDOWN_MS = 5000;
    private static final Map<Long, Long> lastFire = new HashMap<>();

    private TriggerManager() {
    }

    /** 触发一个脚本（入口统一走这里）。 */
    public static void fire(Context ctx, Trigger t) {
        if (ctx == null || t == null || !t.enabled || t.scriptId <= 0) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        synchronized (lastFire) {
            Long last = lastFire.get(t.id);
            if (last != null && now - last < COOLDOWN_MS) {
                return;
            }
            lastFire.put(t.id, now);
        }
        Script s = ScriptRepository.get(ctx).getScript(t.scriptId);
        if (s == null) {
            return;
        }
        if (!com.zdjl.auto.util.PermissionUtils.canDrawOverlays(ctx)) {
            Toast.makeText(ctx, "触发器已命中「" + t.scriptName
                    + "」，但缺少悬浮窗权限，无法执行", Toast.LENGTH_LONG).show();
            return;
        }
        // 健壮性加固：无障碍服务被系统杀掉（锁屏/省电清理后台）时，
        // 定时/剪贴板/Wi-Fi/HTTP 等触发器仍会命中并启动脚本，
        // 脚本第一步就因服务掉线失败——反复白跑+失败通知轰炸。
        // 现在直接跳过本次触发并留痕，服务恢复后触发器自然恢复工作。
        if (ZdjlAccessibilityService.get() == null) {
            com.zdjl.auto.util.TriggerLog.log(ctx, "触发器", "(跳过)",
                    "无障碍服务未运行，暂不启动「" + t.scriptName + "」");
            return;
        }
        Toast.makeText(ctx, "触发器：自动启动「" + t.scriptName + "」",
                Toast.LENGTH_SHORT).show();
        com.zdjl.auto.util.TriggerLog.log(ctx, "触发器", t.scriptName,
                t.summary());
        ScriptEngine.get(ctx).enqueue(s);
    }

    /**
     * 无障碍窗口事件钩子（由 {@link ZdjlAccessibilityService} 调用）：
     * type1=前台应用匹配；type0=控件文本出现（root 下找含关键字的节点）。
     */
    public static void onWindowEvent(Context ctx, String foregroundPkg,
            android.view.accessibility.AccessibilityNodeInfo root) {
        if (ctx == null || foregroundPkg == null) {
            return;
        }
        List<Trigger> list = TriggerStore.all(ctx);
        for (Trigger t : list) {
            if (!t.enabled || t.type > 1) {
                continue;
            }
            if (t.type == 1) {
                // 前台应用：param1 逗号分隔多个包名关键字
                if (matchesList(foregroundPkg, t.param1)) {
                    fire(ctx, t);
                }
            } else if (root != null && t.param1 != null
                    && !t.param1.trim().isEmpty()) {
                // 控件出现：root 树里找文本/描述含关键字的节点
                try {
                    if (!foregroundPkg.equals(ctx.getPackageName())
                            && !root.findAccessibilityNodeInfosByText(
                            t.param1.trim()).isEmpty()) {
                        fire(ctx, t);
                    }
                } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerManager Throwable: " + ignored);  // 节点已失效等，忽略
        }
            }
        }
    }

    /** param1 逗号分隔多个关键字，任意一个被 pkg 包含即命中；空=不命中。 */
    private static boolean matchesList(String pkg, String param1) {
        if (param1 == null || param1.trim().isEmpty()) {
            return false;
        }
        for (String k : param1.split("[,，]")) {
            String key = k.trim().toLowerCase();
            if (!key.isEmpty() && pkg.toLowerCase().contains(key)) {
                return true;
            }
        }
        return false;
    }
}
