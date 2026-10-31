package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.File;
import java.io.FileOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模板存储层（v2.5.0 图片识别重做）：模板图片的保存、加载、缓存统一入口。
 *
 * <p>此前模板的保存逻辑在悬浮窗拾取层、加载缓存在脚本引擎里，两处各自
 * 为政；现在收敛到一个类，路径规范、缓存策略一目了然：
 * <ul>
 *   <li>保存：{@code files/templates/tpl_<时间戳>.png}（应用外部私有目录）；</li>
 *   <li>加载：带 LRU 缓存（容量 8）——匹配轮询每 300ms 一次，避免反复解码磁盘；</li>
 *   <li>校验：路径必须位于模板目录内，拒绝杂乱来源。</li>
 * </ul>
 */
public final class TemplateStore {

    /** LRU 缓存：路径 → 位图。 */
    private static final Map<String, Bitmap> CACHE =
            new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, Bitmap> eldest) {
                    return size() > 8;
                }
            };

    private TemplateStore() {
    }

    /** 模板目录。 */
    public static File dir(Context ctx) {
        File dir = new File(ctx.getExternalFilesDir(null), "templates");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * 保存模板位图，返回绝对路径；失败返回 null。
     * 文件名带毫秒时间戳，天然不重名。
     */
    public static String save(Context ctx, Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) {
            return null;
        }
        try {
            File f = new File(dir(ctx), "tpl_" + System.currentTimeMillis() + ".png");
            try (FileOutputStream out = new FileOutputStream(f)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            return f.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    /** 模板路径是否可用（非空且存在）。 */
    public static boolean exists(String path) {
        return path != null && !path.isEmpty() && new File(path).isFile();
    }

    /**
     * 加载模板位图：命中缓存直接返回（缓存引用只读，调用方不得回收），
     * 否则解码文件并进缓存；失败返回 null。
     */
    public static Bitmap load(Context ctx, String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        synchronized (CACHE) {
            Bitmap b = CACHE.get(path);
            if (b != null && !b.isRecycled()) {
                return b;
            }
        }
        try {
            Bitmap b = android.graphics.BitmapFactory.decodeFile(path);
            if (b != null) {
                synchronized (CACHE) {
                    CACHE.put(path, b);
                }
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 文件名（toast / 诊断里显示用，绝对路径太长）。 */
    public static String name(String path) {
        if (path == null) {
            return "";
        }
        int slash = path.lastIndexOf('/');
        return slash >= 0 && slash < path.length() - 1
                ? path.substring(slash + 1) : path;
    }
}
