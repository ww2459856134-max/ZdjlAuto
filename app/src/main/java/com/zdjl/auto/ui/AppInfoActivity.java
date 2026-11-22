package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * v2.37.32 应用信息页（TouchTool 工具页入口）。
 *
 * <p>列出已安装应用（名称 / 包名 / 版本），支持关键字过滤；
 * 点击任意一项跳转系统应用详情页——自动化脚本里填包名时
 * 用这页查抄目标应用最方便。
 */
public class AppInfoActivity extends Activity {

    /** 单个应用条目。 */
    static class AppRow {
        final String label;
        final String pkg;
        final String version;
        final Drawable icon;

        AppRow(String label, String pkg, String version, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.version = version;
            this.icon = icon;
        }
    }

    private final List<AppRow> all = new ArrayList<>();
    private final List<AppRow> shown = new ArrayList<>();
    private android.widget.BaseAdapter adapter;
    private TextView countView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("应用信息");

        float den = getResources().getDisplayMetrics().density;
        int pad = (int) (12 * den);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        EditText search = new EditText(this);
        search.setHint("搜索应用名 / 包名");
        search.setSingleLine(true);
        root.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        countView = new TextView(this);
        countView.setTextSize(12);
        countView.setPadding(pad, pad / 2, pad, 0);
        root.addView(countView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ListView list = new ListView(this);
        list.setDivider(null);
        adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return shown.size();
            }

            @Override
            public Object getItem(int position) {
                return shown.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public android.view.View getView(int position,
                    android.view.View convertView, ViewGroup parent) {
                LinearLayout row = (LinearLayout) convertView;
                Holder h;
                if (row == null) {
                    row = new LinearLayout(AppInfoActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    int p = (int) (12 * den);
                    row.setPadding(p, p, p, p);
                    h = new Holder();
                    h.icon = new ImageView(AppInfoActivity.this);
                    row.addView(h.icon, new LinearLayout.LayoutParams(
                            (int) (38 * den), (int) (38 * den)));
                    LinearLayout col = new LinearLayout(AppInfoActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);
                    h.name = new TextView(AppInfoActivity.this);
                    h.name.setTextSize(15);
                    h.pkg = new TextView(AppInfoActivity.this);
                    h.pkg.setTextSize(11);
                    h.ver = new TextView(AppInfoActivity.this);
                    h.ver.setTextSize(11);
                    col.addView(h.name, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    col.addView(h.pkg, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    col.addView(h.ver, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    row.addView(col, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.setTag(h);
                } else {
                    h = (Holder) row.getTag();
                }
                AppRow r = shown.get(position);
                h.icon.setImageDrawable(r.icon);
                h.name.setText(r.label);
                h.pkg.setText(r.pkg);
                h.ver.setText("v" + r.version);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            AppRow r = shown.get(position);
            try {
                startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", r.pkg, null)));
            } catch (Exception e) {
                Toast.makeText(this, "无法打开应用详情", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                filter(s.toString());
            }
        });

        loadApps();
    }

    private void loadApps() {
        Toast.makeText(this, "正在加载应用列表…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<AppRow> rows = new ArrayList<>();
            List<PackageInfo> pkgs = pm.getInstalledPackages(
                    PackageManager.GET_META_DATA);
            for (PackageInfo pi : pkgs) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null) {
                    continue;
                }
                String label;
                try {
                    label = String.valueOf(pm.getApplicationLabel(ai));
                } catch (Exception e) {
                    continue;
                }
                rows.add(new AppRow(label, pi.packageName,
                        pi.versionName == null ? "?" : pi.versionName,
                        ai.loadIcon(pm)));
            }
            Collections.sort(rows, (a, b) ->
                    a.label.compareToIgnoreCase(b.label));
            runOnUiThread(() -> {
                all.clear();
                all.addAll(rows);
                filter("");
                Toast.makeText(this, "共 " + rows.size() + " 个应用",
                        Toast.LENGTH_SHORT).show();
            });
        }, "appinfo-load").start();
    }

    private void filter(String kw) {
        kw = kw == null ? "" : kw.trim().toLowerCase();
        shown.clear();
        for (AppRow r : all) {
            if (kw.isEmpty()
                    || r.label.toLowerCase().contains(kw)
                    || r.pkg.toLowerCase().contains(kw)) {
                shown.add(r);
            }
        }
        countView.setText("已安装 " + all.size() + " 个，当前显示 "
                + shown.size() + " 个。点击查看应用详情。");
        adapter.notifyDataSetChanged();
    }

    static class Holder {
        ImageView icon;
        TextView name;
        TextView pkg;
        TextView ver;
    }
}
