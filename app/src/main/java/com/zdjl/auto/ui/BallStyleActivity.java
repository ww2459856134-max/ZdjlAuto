package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.R;
import com.zdjl.auto.service.FloatBallStyleView;
import com.zdjl.auto.service.FloatingService;
import com.zdjl.auto.util.Prefs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * v2.37.105 悬浮球样式选择页，照搬 XGesture「悬浮球样式」：
 * 返回箭头 + 大标题 + 胶囊提示 + 圆角卡片单选列表。
 * 七个样式与 XGesture FloatBallStyleType 一一对应（storageKey 相同）：
 * 默认样式 / 纸飞机 / 呼吸光圈 / 星轨 / 自定义图片 / 幻灯片 / GIF。
 * 自定义图片/幻灯片/GIF 选中后立即拉系统文件选择器，并把内容
 * 拷贝进应用私有目录（ball_custom.png / ball_slide/ / ball_gif.gif），
 * 避免依赖一次性 content URI 授权。
 */
public class BallStyleActivity extends Activity {

    private static final String[][] STYLES = {
            {"默认样式", FloatBallStyleView.STYLE_DEFAULT},
            {"纸飞机", FloatBallStyleView.STYLE_PLANE},
            {"呼吸光圈", FloatBallStyleView.STYLE_PULSE},
            {"星轨", FloatBallStyleView.STYLE_ORBIT},
            {"自定义图片", FloatBallStyleView.STYLE_CUSTOM_IMAGE},
            {"幻灯片", FloatBallStyleView.STYLE_SLIDESHOW},
            {"GIF", FloatBallStyleView.STYLE_GIF},
    };

    private static final int REQ_IMAGE = 1;
    private static final int REQ_SLIDESHOW = 2;
    private static final int REQ_GIF = 3;

    private android.content.SharedPreferences sp;
    private LinearLayout listBox;
    private String pendingKey;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = Prefs.of(this, Prefs.FLOATING);

        float den = getResources().getDisplayMetrics().density;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFFF6F7F9);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * den);
        page.setPadding(pad, 0, pad, pad);
        scroll.addView(page);

        // 顶栏：返回箭头
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_act_arrow_back);
        back.setBackground(new android.graphics.drawable.ColorDrawable(0));
        int padV = (int) (12 * den);
        back.setPadding(0, padV, 0, padV);
        back.setOnClickListener(v -> finish());
        page.addView(back, new LinearLayout.LayoutParams(
                (int) (24 * den), (int) (48 * den)));

        // 大标题
        TextView title = new TextView(this);
        title.setText("悬浮球样式");
        title.setTextSize(28);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(0xFF111318);
        title.setPadding(0, (int) (8 * den), 0, (int) (16 * den));
        page.addView(title, new LinearLayout.LayoutParams(-2, -2));

        // 胶囊提示
        TextView hint = new TextView(this);
        hint.setText("选择悬浮球外观样式");
        hint.setTextSize(12);
        hint.setTextColor(0xFF9AA1AC);
        hint.setBackground(getDrawable(R.drawable.bg_hint_pill));
        hint.setPadding((int) (14 * den), (int) (10 * den),
                (int) (14 * den), (int) (10 * den));
        page.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        // 样式卡片列表
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setBackground(getDrawable(R.drawable.bg_setting_card));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (12 * den);
        page.addView(listBox, lp);

        rebuild();
    }

    @Override
    protected void onResume() {
        super.onResume();
        rebuild();
    }

    private String currentStyle() {
        return sp.getString(FloatingService.PREF_BALL_STYLE, "default");
    }

    /** 重建列表（选中态/返回刷新）。 */
    private void rebuild() {
        float den = getResources().getDisplayMetrics().density;
        listBox.removeAllViews();
        String cur = currentStyle();
        for (int i = 0; i < STYLES.length; i++) {
            final String key = STYLES[i][1];

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            row.setPadding((int) (16 * den), 0, (int) (16 * den), 0);

            TextView tv = new TextView(this);
            tv.setText(STYLES[i][0]);
            tv.setTextSize(16);
            tv.setTextColor(0xFF1B1F27);
            row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));

            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check_circle);
            check.setVisibility(key.equals(cur) ? View.VISIBLE : View.GONE);
            row.addView(check, new LinearLayout.LayoutParams(
                    (int) (22 * den), (int) (22 * den)));

            row.setOnClickListener(v -> onStylePicked(key));
            listBox.addView(row, new LinearLayout.LayoutParams(
                    -1, (int) (56 * den)));
            if (i < STYLES.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(0x11000000);
                listBox.addView(divider, new LinearLayout.LayoutParams(
                        -1, Math.max(1, (int) (0.5 * den))));
            }
        }
    }

    /** 选中样式：保存 → 非媒体样式直接生效；媒体样式接着拉选择器。 */
    private void onStylePicked(String key) {
        sp.edit().putString(FloatingService.PREF_BALL_STYLE, key).apply();
        FloatingService.refreshBallAppearance(this);
        rebuild();

        if (FloatBallStyleView.STYLE_CUSTOM_IMAGE.equals(key)) {
            pendingKey = key;
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("image/*");
            startActivityForResult(it, REQ_IMAGE);
        } else if (FloatBallStyleView.STYLE_SLIDESHOW.equals(key)) {
            pendingKey = key;
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("image/*");
            it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(it, REQ_SLIDESHOW);
        } else if (FloatBallStyleView.STYLE_GIF.equals(key)) {
            pendingKey = key;
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("image/gif");
            startActivityForResult(it, REQ_GIF);
        } else {
            Toast.makeText(this, "悬浮球样式：" + labelOf(key),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private String labelOf(String key) {
        for (String[] s : STYLES) {
            if (s[1].equals(key)) {
                return s[0];
            }
        }
        return key;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        final int req = requestCode;
        new Thread(() -> {
            try {
                if (req == REQ_IMAGE) {
                    Uri uri = data.getData();
                    if (uri != null) {
                        copyToPrivate(uri, new File(getFilesDir(),
                                "ball_custom.png"));
                    }
                } else if (req == REQ_SLIDESHOW) {
                    File dir = new File(getFilesDir(), "ball_slide");
                    File[] old = dir.listFiles();
                    if (old != null) {
                        for (File f : old) {
                            f.delete();
                        }
                    }
                    dir.mkdirs();
                    List<Uri> uris = collectUris(data);
                    int n = 0;
                    for (Uri u : uris) {
                        copyToPrivate(u, new File(dir, "img_" + (n++) + ".png"));
                    }
                } else if (req == REQ_GIF) {
                    Uri uri = data.getData();
                    if (uri != null) {
                        copyToPrivate(uri, new File(getFilesDir(),
                                "ball_gif.gif"));
                    }
                }
            } catch (Throwable ignored) {
            }
            runOnUiThread(() -> {
                FloatingService.refreshBallAppearance(BallStyleActivity.this);
                Toast.makeText(BallStyleActivity.this,
                        "悬浮球样式：" + labelOf(currentStyle()),
                        Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    /** 多选结果收集（含 MIUI 单选回退）。 */
    private static List<Uri> collectUris(Intent data) {
        List<Uri> out = new ArrayList<>();
        Uri single = data.getData();
        if (single != null) {
            out.add(single);
            return out;
        }
        android.content.ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) {
                    out.add(u);
                }
            }
        }
        return out;
    }

    private void copyToPrivate(Uri uri, File dst) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(dst)) {
            if (in == null) {
                throw new IllegalStateException("无法读取所选内容");
            }
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }
}
