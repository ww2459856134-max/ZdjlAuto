package com.zdjl.auto.service;

import android.content.Context;
import android.content.SharedPreferences;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;

/**
 * 分辨率自适应（v2.14.0）：脚本坐标统一存「基准分辨率」（默认 720×1600），
 * 执行时按 当前屏幕/基准 比例放大，录制/框选拾取时按比例缩小回基准。
 * 换机不用重录脚本。
 *
 * <p>换算集中在三处：
 * <ul>
 *   <li>执行：{@link ScriptEngine#execute} 入口对整节点坐标做 adapt；</li>
 *   <li>录制：RecordOverlay 手势产出前转基准；</li>
 *   <li>拾取：区域框选确认结果转基准。</li>
 * </ul>
 */
public final class CoordScale {
    private static final String KEY_ENABLED = "coord_scale_enabled";
    private static final String KEY_BASE_W = "coord_base_w";
    private static final String KEY_BASE_H = "coord_base_h";

    /** 缓存（写设置时刷新），避免引擎每节点读 SharedPreferences。 */
    private static volatile Boolean cacheEnabled;
    private static volatile int cacheBaseW;
    private static volatile int cacheBaseH;
    private static volatile float cacheKx = 1f;
    private static volatile float cacheKy = 1f;

    private CoordScale() {
    }

    private static SharedPreferences prefs(Context c) {
        return Prefs.of(c, Prefs.SETTINGS);
    }

    public static boolean enabled(Context c) {
        if (cacheEnabled == null) {
            refreshCache(c);
        }
        return cacheEnabled;
    }

    public static void setEnabled(Context c, boolean v) {
        prefs(c).edit().putBoolean(KEY_ENABLED, v).apply();
        cacheEnabled = v;
    }

    public static int baseW(Context c) {
        if (cacheBaseW == 0) {
            refreshCache(c);
        }
        return cacheBaseW;
    }

    public static int baseH(Context c) {
        if (cacheBaseH == 0) {
            refreshCache(c);
        }
        return cacheBaseH;
    }

    public static void setBase(Context c, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        prefs(c).edit().putInt(KEY_BASE_W, w).putInt(KEY_BASE_H, h).apply();
        refreshCache(c);
    }

    /** 从存储刷新缓存并按当前设备屏幕算好比例。 */
    public static void refreshCache(Context c) {
        Context ac = c.getApplicationContext();
        SharedPreferences p = prefs(c);
        cacheEnabled = p.getBoolean(KEY_ENABLED, false);
        cacheBaseW = p.getInt(KEY_BASE_W, 720);
        cacheBaseH = p.getInt(KEY_BASE_H, 1600);
        // v2.33.1 用物理屏真实宽高算比例（原用内容区尺寸——不含状态栏/
        // 导航栏且随「显示大小」设置变化，录制/拾取的 raw 坐标是物理屏
        // 像素，两者不一致会导致换算基准错位）
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        try {
            android.view.WindowManager wm = (android.view.WindowManager)
                    ac.getSystemService(android.app.Service.WINDOW_SERVICE);
            if (wm != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "CoordScale Throwable: " + ignored);
        }
        if (dm.widthPixels <= 0 || dm.heightPixels <= 0) {
            dm = ac.getResources().getDisplayMetrics();
        }
        cacheKx = dm.widthPixels / (float) cacheBaseW;
        cacheKy = dm.heightPixels / (float) cacheBaseH;
    }

    /** 当前缓存比例是否等于 1（启用但同分辨率时无需换算）。 */
    public static boolean isIdentity() {
        return cacheKx == 1f && cacheKy == 1f;
    }

    /** 存储坐标（基准）→ 真实屏幕坐标。 */
    public static int sx(Context c, int x) {
        return Math.round(x * cacheKx);
    }

    public static int sy(Context c, int y) {
        return Math.round(y * cacheKy);
    }

    /** 真实屏幕坐标 → 存储坐标（基准）。录制/框选拾取用。 */
    public static int ux(Context c, int x) {
        return Math.round(x / cacheKx);
    }

    public static int uy(Context c, int y) {
        return Math.round(y / cacheKy);
    }

    /** 区域数组（基准）→ 真实屏幕区域；null 安全。 */
    public static int[] regionToReal(Context c, int[] r) {
        if (r == null || !enabled(c) || isIdentity()) {
            return r;
        }
        return new int[]{sx(c, r[0]), sy(c, r[1]), sx(c, r[2]), sy(c, r[3])};
    }

    /** "x1,y1,x2,y2"（基准）→ 真实屏幕区域字符串；null 安全。 */
    public static String condRegionToReal(Context c, String s) {
        if (s == null || s.trim().isEmpty() || !enabled(c) || isIdentity()) {
            return s;
        }
        try {
            String[] p = s.trim().split("[,，]");
            if (p.length != 4) {
                return s;
            }
            return sx(c, Integer.parseInt(p[0].trim())) + ","
                    + sy(c, Integer.parseInt(p[1].trim())) + ","
                    + sx(c, Integer.parseInt(p[2].trim())) + ","
                    + sy(c, Integer.parseInt(p[3].trim()));
        } catch (NumberFormatException e) {
            return s;
        }
    }

    /**
     * 执行入口坐标适配：未启用或比例=1 时原样返回；否则返回坐标已换算的
     * 副本（点击/滑动/区域识别/条件区域/多点手势全覆盖；其余字段原样拷贝，
     * 不污染脚本存档）。
     */
    public static Action adapt(Context c, Action a) {
        if (!enabled(c) || isIdentity()) {
            return a;
        }
        Action r = a.copy();
        // WAIT 的 x1 存随机延迟最小值（v2.15.2）、RANDOM_WAIT 的 x1 存下限——
        // 都是毫秒不是坐标，不参与缩放
        boolean delayMs = r.getType() == Action.ActionType.WAIT
                || r.getType() == Action.ActionType.RANDOM_WAIT;
        boolean hasRegion = !delayMs
                && (r.getX1() != 0 || r.getY1() != 0
                || r.getX2() != 0 || r.getY2() != 0);
        if (hasRegion) {
            r.setX1(sx(c, r.getX1()));
            r.setY1(sy(c, r.getY1()));
            r.setX2(sx(c, r.getX2()));
            r.setY2(sy(c, r.getY2()));
        }
        if (r.getCondRegion() != null) {
            r.setCondRegion(condRegionToReal(c, r.getCondRegion()));
        }
        if (r.getType() == Action.ActionType.GESTURE_PATH
                && r.getText() != null) {
            // 点列 "x1,y1;x2,y2;…" 逐点换算
            StringBuilder sb = new StringBuilder();
            for (String pt : r.getText().split("[;；]")) {
                if (pt.trim().isEmpty()) {
                    continue;
                }
                String[] xy = pt.trim().split("[,，]");
                if (xy.length != 2) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(';');
                }
                try {
                    sb.append(sx(c, Integer.parseInt(xy[0].trim())))
                            .append(',')
                            .append(sy(c, Integer.parseInt(xy[1].trim())));
                } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "CoordScale NumberFormatException: " + ignored);
        }
            }
            r.setText(sb.toString());
        }
        // v2.33.3 CLICK 多点坐标（text 存 "x,y;x,y;…"）同样需换算——
        // 多点拾取与录制一致按基准落库，漏换算会导致拾取与点击位置不一致
        if ((r.getType() == Action.ActionType.CLICK
                || r.getType() == Action.ActionType.MULTI_CLICK)
                && r.getText() != null && r.getText().contains(",")) {
            StringBuilder sb = new StringBuilder();
            for (String pt : r.getText().split(";")) {
                if (pt.trim().isEmpty()) {
                    continue;
                }
                String[] xy = pt.trim().split(",");
                if (xy.length != 2) {
                    continue;
                }
                try {
                    if (sb.length() > 0) {
                        sb.append(';');
                    }
                    sb.append(sx(c, Integer.parseInt(xy[0].trim())))
                            .append(',')
                            .append(sy(c, Integer.parseInt(xy[1].trim())));
                } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "CoordScale NumberFormatException: " + ignored);
        }
            }
            r.setText(sb.toString());
        }
        if (r.getType() == Action.ActionType.MULTI_TOUCH
                && r.getText() != null) {
            // 间距/距离为纯数字像素值，按 X 轴比例换算（非数字保持原样）
            try {
                int d = Integer.parseInt(r.getText().trim());
                r.setText(String.valueOf(sx(c, d)));
            } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "CoordScale NumberFormatException: " + ignored);
        }
        }
        return r;
    }
}
