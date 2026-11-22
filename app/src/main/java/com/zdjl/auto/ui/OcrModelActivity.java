package com.zdjl.auto.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.service.BaiduOcrClient;
import com.zdjl.auto.service.OcrCore;
import com.zdjl.auto.service.ZdjlAccessibilityService;

/**
 * v2.37.32 模型管理（TouchTool 工具页入口）。
 *
 * <p>本项目文字识别走百度云 OCR（无本地模型文件），此页承担
 * 「模型管理」职责：配置 / 更换 AK / SK 密钥，并用当前屏幕截图
 * 做一次真实识别测试来验证连通性。
 */
public class OcrModelActivity extends Activity {

    private EditText akInput;
    private EditText skInput;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("模型管理");

        float den = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * den);
        int gap = (int) (8 * den);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setTextSize(14);
        status.setLineSpacing(0, 1.2f);
        refreshStatus();
        root.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setTextSize(12);
        hint.setPadding(0, gap, 0, 0);
        hint.setText("本项目使用百度云通用文字识别服务（在线），"
                + "填入在百度智能云控制台创建的应用 API Key / Secret Key。");
        root.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        akInput = new EditText(this);
        akInput.setHint("API Key (AK)");
        akInput.setSingleLine(true);
        akInput.setText(BaiduOcrClient.getAk(this));
        root.addView(akInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        skInput = new EditText(this);
        skInput.setHint("Secret Key (SK)");
        skInput.setSingleLine(true);
        skInput.setText(BaiduOcrClient.getSk(this));
        root.addView(skInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        Button save = new Button(this);
        save.setText("保存密钥");
        save.setOnClickListener(v -> {
            BaiduOcrClient.saveKeys(this,
                    akInput.getText().toString(), skInput.getText().toString());
            refreshStatus();
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        });
        root.addView(save, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        Button test = new Button(this);
        test.setText("截屏识别测试");
        test.setOnClickListener(v -> runTest());
        root.addView(test, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void refreshStatus() {
        boolean ok = BaiduOcrClient.isConfigured(this);
        status.setText(ok ? "OCR 服务：已配置 ✓" : "OCR 服务：未配置，请填入密钥");
    }

    private void runTest() {
        BaiduOcrClient.saveKeys(this,
                akInput.getText().toString(), skInput.getText().toString());
        refreshStatus();
        if (!BaiduOcrClient.isConfigured(this)) {
            Toast.makeText(this, "请先填入 AK / SK", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ZdjlAccessibilityService.isConnected()) {
            Toast.makeText(this, "请先开启无障碍服务（截屏需要）",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "正在截屏识别…", Toast.LENGTH_SHORT).show();
        boolean ok = ZdjlAccessibilityService.takeScreenshotCompat(
                new ZdjlAccessibilityService.ShotCallback() {
                    @Override
                    public void onShot(Bitmap bmp) {
                        if (bmp == null) {
                            showResult("截屏失败："
                                    + ZdjlAccessibilityService.lastShotError);
                            return;
                        }
                        try {
                            java.util.List<OcrCore.Line> lines =
                                    BaiduOcrClient.recognize(
                                            OcrModelActivity.this, bmp);
                            showResult(OcrCore.joinLines(lines));
                        } catch (Exception e) {
                            showResult("识别失败：" + e.getMessage());
                        }
                    }
                });
        if (!ok) {
            Toast.makeText(this, "截屏请求失败（无障碍服务未就绪）",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showResult(String text) {
        runOnUiThread(() -> new android.app.AlertDialog.Builder(this,
                com.zdjl.auto.R.style.Theme_Zdjl)
                .setTitle("识别结果")
                .setMessage(text.isEmpty() ? "（无文字）" : text)
                .setPositiveButton("好的", null)
                .show());
    }
}
