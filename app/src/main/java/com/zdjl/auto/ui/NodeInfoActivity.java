package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.service.ZdjlAccessibilityService;

import java.util.ArrayList;
import java.util.List;

/**
 * v2.37.32 控件信息页（TouchTool 工具页入口）。
 *
 * <p>通过无障碍服务读取当前屏幕的控件树，展示
 * 文本 / contentDescription / 类名 / 坐标 / 可点击性，
 * 支持一键复制——给「控件识别」节点选特征时当参考。
 */
public class NodeInfoActivity extends Activity {

    private static final int MAX_NODES = 300;

    private final List<String> rows = new ArrayList<>();
    private BaseAdapter adapter;
    private TextView status;
    private StringBuilder dump;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("控件信息");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setTextSize(13);
        status.setLineSpacing(0, 1.1f);
        status.setText("点「读取当前屏幕」抓取前台界面的控件树。\n"
                + "需要已开启无障碍服务，且目标页面在前台。");
        root.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button refresh = new Button(this);
        refresh.setText("读取当前屏幕");
        refresh.setOnClickListener(v -> readScreen());
        btnRow.addView(refresh, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button copy = new Button(this);
        copy.setText("复制全部");
        copy.setOnClickListener(v -> {
            if (rows.isEmpty()) {
                Toast.makeText(this, "还没有数据，先读取一次",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("nodes",
                    dump == null ? "" : dump.toString()));
            Toast.makeText(this, "已复制 " + rows.size() + " 条到剪贴板",
                    Toast.LENGTH_SHORT).show();
        });
        btnRow.addView(copy, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(btnRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ListView list = new ListView(this);
        list.setDivider(null);
        adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return rows.size();
            }

            @Override
            public Object getItem(int position) {
                return rows.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public android.view.View getView(int position,
                    android.view.View convertView, ViewGroup parent) {
                TextView tv = (TextView) convertView;
                if (tv == null) {
                    tv = new TextView(NodeInfoActivity.this);
                    tv.setTextSize(11);
                    int p = (int) (6 * getResources()
                            .getDisplayMetrics().density);
                    tv.setPadding(p, p, p, p);
                }
                tv.setText(rows.get(position));
                return tv;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("node",
                    rows.get(position)));
            Toast.makeText(this, "已复制该条", Toast.LENGTH_SHORT).show();
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private void readScreen() {
        ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
        if (svc == null) {
            Toast.makeText(this, "无障碍服务未开启", Toast.LENGTH_LONG).show();
            return;
        }
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null) {
            status.setText("读取失败：前台窗口无控件树（可能在桌面或服务未就绪）");
            return;
        }
        rows.clear();
        dump = new StringBuilder();
        collect(root, 0);
        status.setText("读取完成：共 " + rows.size() + " 条"
                + (rows.size() >= MAX_NODES ? "（已截断）" : "")
                + "。点单条可复制。");
        adapter.notifyDataSetChanged();
    }

    /** 先序遍历控件树，收集含文本/描述/可点击的节点。 */
    private void collect(AccessibilityNodeInfo node, int depth) {
        if (node == null || rows.size() >= MAX_NODES) {
            return;
        }
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        CharSequence cls = node.getClassName();
        boolean clickable = node.isClickable();
        if ((text != null && text.length() > 0)
                || (desc != null && desc.length() > 0) || clickable) {
            Rect b = new Rect();
            node.getBoundsInScreen(b);
            String viewId = node.getViewIdResourceName();
            StringBuilder sb = new StringBuilder();
            sb.append('[').append(cls == null ? "?" : shortName(cls))
                    .append(']');
            if (text != null && text.length() > 0) {
                sb.append(" \"").append(text).append('"');
            }
            if (desc != null && desc.length() > 0) {
                sb.append(" desc:").append(desc);
            }
            if (viewId != null && !viewId.isEmpty()) {
                sb.append(" id:").append(viewId);
            }
            sb.append(" (").append(b.left).append(',').append(b.top)
                    .append('-').append(b.width()).append('×')
                    .append(b.height()).append(')');
            if (clickable) {
                sb.append(" ⚡可点击");
            }
            rows.add(sb.toString());
            dump.append(sb).append('\n');
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collect(node.getChild(i), depth + 1);
        }
    }

    private static String shortName(CharSequence cls) {
        String s = String.valueOf(cls);
        int dot = s.lastIndexOf('.');
        return dot >= 0 ? s.substring(dot + 1) : s;
    }
}
