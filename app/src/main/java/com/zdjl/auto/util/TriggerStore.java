package com.zdjl.auto.util;

import android.content.Context;

import com.zdjl.auto.model.Trigger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * v2.24.77 触发器存储：JSON 文件（files/triggers.json），全内存操作后落盘。
 */
public final class TriggerStore {

    private static final List<Trigger> CACHE = new ArrayList<>();
    private static long nextId = 1;
    private static boolean loaded;

    private TriggerStore() {
    }

    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), "triggers.json");
    }

    private static synchronized void load(Context ctx) {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            // S-A2：触发器配置同样加密（兼容旧明文，下次保存自动迁移密文）
            String json = com.zdjl.auto.util.VarCipher.read(file(ctx));
            if (json == null) {
                return; // 首次无文件
            }
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                CACHE.add(Trigger.fromJson(arr.getJSONObject(i)));
            }
            for (Trigger t : CACHE) {
                nextId = Math.max(nextId, t.id + 1);
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerStore Exception: " + ignored);
        }
    }

    /**
     * v2.35.84 写盘：tmp + rename 原子替换，异常向上抛。
     *
     * <p>原先 {@code new FileWriter(file, false)} 会先把目标文件截断，
     * 写一半进程被杀就留下一个空/半截的 JSON；而 catch 把异常全吞了，
     * 用户在 UI 里看到的是「触发器凭空消失」而不是「保存失败」。
     *
     * @return true 保存成功；false 保存失败（调用方应提示用户重试）
     */
    private static synchronized boolean save(Context ctx) {
        File target = file(ctx);
        boolean ok = false;
        try {
            JSONArray arr = new JSONArray();
            for (Trigger t : CACHE) {
                arr.put(t.toJson());
            }
            // S-A2：Keystore 加密 + tmp/rename/fsync 原子写封装在 VarCipher.write
            ok = com.zdjl.auto.util.VarCipher.write(target, arr.toString());
            if (!ok) {
                lastSaveError = "保存触发器失败：加密写盘异常";
            }
        } catch (Exception e) {
            String msg = "保存触发器失败：" + e.getMessage();
            lastSaveError = msg;
            android.util.Log.e("ZdjlTriggerStore", msg, e);
        }
        return ok;
    }

    /**
     * v2.35.84 最近一次写盘错误（取走即清空）。
     * UI 在刷新触发器界面时查一次，好让用户知道「没保存成功」而不是
     * 下次打开时看到配置凭空消失。
     */
    private static volatile String lastSaveError;

    public static String takeLastSaveError() {
        String e = lastSaveError;
        lastSaveError = null;
        return e;
    }

    public static synchronized List<Trigger> all(Context ctx) {
        load(ctx);
        return new ArrayList<>(CACHE);
    }

    public static synchronized void add(Context ctx, Trigger t) {
        load(ctx);
        t.id = nextId++;
        CACHE.add(t);
        save(ctx);
    }

    public static synchronized void update(Context ctx, Trigger t) {
        load(ctx);
        for (int i = 0; i < CACHE.size(); i++) {
            if (CACHE.get(i).id == t.id) {
                CACHE.set(i, t);
                break;
            }
        }
        save(ctx);
    }

    public static synchronized void remove(Context ctx, long id) {
        load(ctx);
        for (int i = 0; i < CACHE.size(); i++) {
            if (CACHE.get(i).id == id) {
                CACHE.remove(i);
                break;
            }
        }
        save(ctx);
    }

    /**
     * 通知各处（服务）配置已变：简单时间戳，服务每次 tick 重读。
     * G17: 原实现读 CACHE 前未 load()，冷启动后先调本方法会拿到空列表，
     * 且 unmodifiable 外层 + 可变元素的浅保护没有实际意义；现直接委托
     * all(ctx)（ctx 必传，load 里 file(ctx) 会解引用）。
     */
    public static synchronized List<Trigger> snapshot(Context ctx) {
        return all(ctx);
    }
}
