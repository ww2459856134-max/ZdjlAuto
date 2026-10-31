package com.zdjl.auto.service;

import android.widget.LinearLayout;
import android.widget.TextView;

import com.zdjl.auto.util.Prefs;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第四批：文件浏览器与输入历史簇。
 * showFileBrowser（悬浮窗内置存储浏览器）、saveRecentInput / showInputHistory
 * （输入历史持久化与回填）、splitLinesStr 工具。
 */
final class FloatingBrowser {

    private final FloatingService s;

    FloatingBrowser(FloatingService s) {
        this.s = s;
    }

    static java.util.List<String> splitLinesStr(String s) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (s == null) {
            return out;
        }
        for (String l : s.split("\n")) {
            l = l.trim();
            if (!l.isEmpty()) {
                out.add(l);
            }
        }
        return out;
    }

    /** v2.28.0 弹出输入历史列表，点选回填到输入文字框。 */
    void showInputHistory() {
        try {
            android.content.SharedPreferences sp =
                    Prefs.of(s, Prefs.FLOATING);
            org.json.JSONArray arr = new org.json.JSONArray(
                    sp.getString("input_history", "[]"));
            if (arr.length() == 0) {
                s.toast("暂无输入历史");
                return;
            }
            java.util.List<String> items = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                items.add(arr.optString(i));
            }
            String[] arr2 = items.toArray(new String[0]);
            android.app.AlertDialog d = new android.app.AlertDialog.Builder(s)
                    .setTitle("输入历史（点选回填）")
                    .setItems(arr2, (dd, w) -> {
                        if (s.cfgText != null) {
                            s.cfgText.setText(arr2[w]);
                        }
                    })
                    .setNegativeButton("取消", null)
                    .create();
            s.showOverlayDialog(d);
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Throwable: " + ignored);
        }
    }

    /**
     * v2.28.8 悬浮窗文件浏览器：从内置存储根目录浏览，
     * 点目录进入、点文件回填路径。用于「文件来源」选路径。
     */
    void showFileBrowser() {
        // v2.30.2 记住上次目录 + 最近文件置顶
        android.content.SharedPreferences sp =
                Prefs.of(s, Prefs.FLOATING);
        String lastDir = sp.getString("file_browser_last_dir", null);
        java.io.File startDir = new java.io.File(
                lastDir != null && new java.io.File(lastDir).isDirectory()
                        ? lastDir : "/storage/emulated/0");
        final java.io.File[] cur = {startDir};
        final android.widget.ListView lv = new android.widget.ListView(s);
        final TextView pathTv = new TextView(s);
        pathTv.setTextSize(11);
        pathTv.setTextColor(0xFF666666);
        pathTv.setPadding(s.dp(10), s.dp(8), s.dp(10), s.dp(4));
        pathTv.setSingleLine(true);
        pathTv.setEllipsize(android.text.TextUtils.TruncateAt.START);
        LinearLayout box = new LinearLayout(s);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(pathTv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(lv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, s.dp(340)));
        final android.app.AlertDialog[] dlgH = new android.app.AlertDialog[1];
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            java.io.File dir = cur[0];
            pathTv.setText(dir.getAbsolutePath());
            // v2.30.2 最近文件收藏（最多 6 条，置顶显示）
            final java.util.List<String> recent =
                    new java.util.ArrayList<>();
            try {
                String ra = sp.getString("recent_files", null);
                if (ra != null) {
                    org.json.JSONArray arr = new org.json.JSONArray(ra);
                    for (int i = 0; i < arr.length() && recent.size() < 6;
                            i++) {
                        String p = arr.optString(i);
                        if (new java.io.File(p).isFile()) {
                            recent.add(p);
                        }
                    }
                }
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            final java.util.List<Object> entries =
                    new java.util.ArrayList<>();
            java.util.List<String> names = new java.util.ArrayList<>();
            for (String rp : recent) {
                entries.add(rp);
                names.add("★ 最近 "
                        + rp.substring(rp.lastIndexOf('/') + 1));
            }
            java.io.File[] fs = dir.listFiles();
            if (fs != null) {
                java.util.Arrays.sort(fs, (a, b) -> {
                    boolean da = a.isDirectory();
                    boolean db = b.isDirectory();
                    if (da != db) {
                        return da ? -1 : 1;
                    }
                    return a.getName().compareToIgnoreCase(b.getName());
                });
                for (java.io.File f : fs) {
                    entries.add(f);
                    names.add(f.isDirectory()
                            ? "[目录] " + f.getName()
                            : f.getName());
                }
            }
            if (names.isEmpty()) {
                names.add("(空目录)");
            }
            lv.setAdapter(new android.widget.ArrayAdapter<>(s,
                    android.R.layout.simple_list_item_1, names));
            lv.setOnItemClickListener((p2, v2, pos, id) -> {
                if (pos >= entries.size()) {
                    return;
                }
                Object e = entries.get(pos);
                if (e instanceof String) {
                    // 最近文件：直接回填
                    if (s.cfgText != null) {
                        s.cfgText.setText((String) e);
                    }
                    if (dlgH[0] != null) {
                        dlgH[0].dismiss();
                    }
                    return;
                }
                java.io.File f = (java.io.File) e;
                if (f.isDirectory()) {
                    cur[0] = f;
                    refresh[0].run();
                } else {
                    if (s.cfgText != null) {
                        s.cfgText.setText(f.getAbsolutePath());
                    }
                    // v2.30.2 记住目录与收藏该文件
                    sp.edit().putString("file_browser_last_dir",
                            f.getParent()).apply();
                    try {
                        String ra = sp.getString("recent_files", null);
                        org.json.JSONArray arr = ra != null
                                ? new org.json.JSONArray(ra)
                                : new org.json.JSONArray();
                        org.json.JSONArray na = new org.json.JSONArray();
                        na.put(f.getAbsolutePath());
                        for (int i = 0; i < arr.length() && na.length() < 8;
                                i++) {
                            String p = arr.optString(i);
                            if (!p.equals(f.getAbsolutePath())) {
                                na.put(p);
                            }
                        }
                        sp.edit().putString("recent_files",
                                na.toString()).apply();
                    } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
                    if (dlgH[0] != null) {
                        dlgH[0].dismiss();
                    }
                }
            });
        };
        refresh[0].run();
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(s)
                .setTitle("选择文件")
                .setView(box)
                .setPositiveButton("上级目录", (d2, w) -> {
                    java.io.File parent = cur[0].getParentFile();
                    if (parent != null) {
                        cur[0] = parent;
                        refresh[0].run();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        dlgH[0] = d;
        s.showOverlayDialog(d);
    }

    /** v2.28.0 保存输入历史（最近 20 条，去重置顶）。 */
    void saveRecentInput(String t) {
        try {
            android.content.SharedPreferences sp =
                    Prefs.of(s, Prefs.FLOATING);
            org.json.JSONArray arr = new org.json.JSONArray(
                    sp.getString("input_history", "[]"));
            org.json.JSONArray n = new org.json.JSONArray();
            n.put(t);
            for (int i = 0; i < arr.length() && n.length() < 20; i++) {
                String s = arr.optString(i);
                if (!s.equals(t)) {
                    n.put(s);
                }
            }
            sp.edit().putString("input_history", n.toString()).apply();
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Throwable: " + ignored);
        }
    }
}
