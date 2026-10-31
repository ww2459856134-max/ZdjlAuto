package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * v2.35.14 文件选择中转页（透明）。
 * 悬浮窗 Service 无法直接收 startActivityForResult 结果，
 * 由本页代为打开系统文件选择器，选中的文件拷贝到应用专属目录
 * （免存储权限），再以 FILE_PICK_RESULT action 回传 FloatingService。
 */
public class FilePickActivity extends Activity {

    private static final int REQ_PICK = 9001;
    private boolean launched = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // v2.37.21 应用界面风格（玻璃 / 经典），须在 setContentView 之前
        Skin.apply(this);
        if (savedInstanceState != null) {
            launched = savedInstanceState.getBoolean("launched");
        }
        if (!launched) {
            launched = true;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/vnd.openxmlformats-officedocument"
                            + ".spreadsheetml.sheet",
                    "application/vnd.ms-excel", "text/csv", "text/plain",
                    "application/octet-stream"});
            try {
                startActivityForResult(i, REQ_PICK);
            } catch (Exception e) {
                Toast.makeText(this, "无法打开文件选择器", Toast.LENGTH_SHORT)
                        .show();
                finish();
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("launched", launched);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null
                || data.getData() == null) {
            finish();
            return;
        }
        Uri uri = data.getData();
        String name = "picked.xlsx";
        try (android.database.Cursor c = getContentResolver().query(
                uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    name = c.getString(idx);
                }
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FilePickActivity Exception: " + ignored);
        }
        if (name == null || name.trim().isEmpty()) {
            name = "picked.xlsx";
        }
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            File dir = getExternalFilesDir(null);
            if (dir == null) {
                dir = getFilesDir();
            }
            File out = new File(dir, name);
            FileOutputStream fos = new FileOutputStream(out);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
            fos.close();
            in.close();
            Intent back = new Intent(this,
                    com.zdjl.auto.service.FloatingService.class);
            back.setAction("com.zdjl.auto.action.FILE_PICK_RESULT");
            back.putExtra("path", out.getAbsolutePath());
            startService(back);
            Toast.makeText(this, "已选择：" + name, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "复制文件失败：" + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
