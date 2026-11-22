package com.zdjl.auto.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * v2.37.32 屏幕录制页（TouchTool 工具页入口）。
 *
 * <p>流程：点击「开始录制」→ 系统录屏授权弹窗 → 授权结果交给
 * {@link ScreenRecordService}（Android 14 要求投影必须在已前台的
 * mediaProjection 类型服务中创建）→ 再点「停止录制」收尾。
 */
public class ScreenRecordActivity extends Activity {

    private static final int REQ_CAPTURE = 1001;

    private TextView status;

    @SuppressLint("SetTextI18n")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("屏幕录制");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setText(ScreenRecordService.recording
                ? "正在录制中…" : "点击下方按钮开始录制屏幕。\n"
                + "视频保存在 Movies/ZdjlAuto（或应用私有 Movies 目录）。",
                TextView.BufferType.NORMAL);
        status.setTextSize(14);
        status.setLineSpacing(0, 1.2f);
        root.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        Button start = new Button(this);
        start.setText("开始录制");
        start.setOnClickListener(v -> requestCapture());
        root.addView(start, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        Button stop = new Button(this);
        stop.setText("停止录制");
        stop.setOnClickListener(v -> {
            Intent i = new Intent(this, ScreenRecordService.class);
            i.setAction(ScreenRecordService.ACTION_STOP);
            startService(i);
            Toast.makeText(this, "正在收尾…", Toast.LENGTH_SHORT).show();
        });
        root.addView(stop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setText("提示：录制通知常驻属于系统要求，录制完成后会自动消失。"
                + "横竖屏切换中的录制可能中断。");
        hint.setTextSize(12);
        hint.setPadding(0, pad, 0, 0);
        root.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void requestCapture() {
        if (ScreenRecordService.recording) {
            Toast.makeText(this, "已经在录制中了", Toast.LENGTH_SHORT).show();
            return;
        }
        MediaProjectionManager mpm = (MediaProjectionManager)
                getSystemService(MEDIA_PROJECTION_SERVICE);
        if (mpm == null) {
            Toast.makeText(this, "设备不支持录屏", Toast.LENGTH_SHORT).show();
            return;
        }
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CAPTURE) {
            return;
        }
        if (resultCode != RESULT_OK || data == null) {
            status.setText("已取消录屏授权。");
            return;
        }
        Intent svc = new Intent(this, ScreenRecordService.class);
        svc.putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode);
        svc.putExtra(ScreenRecordService.EXTRA_DATA, data);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(svc);
        } else {
            startService(svc);
        }
        status.postDelayed(() -> status.setText(ScreenRecordService.recording
                ? "正在录制中…点击「停止录制」结束。" : "启动录制失败，请重试。"), 600);
    }
}
