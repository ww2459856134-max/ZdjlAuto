package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.widget.Toast;

import com.zdjl.auto.R;
import com.zdjl.auto.service.FloatingService;
import com.zdjl.auto.service.ScreenCapture;

/**
 * 录屏授权中转页：透明无界面。
 *
 * <p>悬浮窗里点「截取模板」时从这里发起 MediaProjection 系统授权对话框
 * （授权发起必须由 Activity 完成，Service 无法弹出该对话框）。用户选择后：
 * <ul>
 *   <li>允许——先经 {@link ScreenCapture#requestStart} 拉起 mediaProjection
 *       前台服务建立投影，再通知 {@link FloatingService} 进入模板框选；</li>
 *   <li>拒绝——提示后直接退出。</li>
 * </ul>
 * 全程不绘制任何内容，用户只看到系统授权弹窗。
 *
 * <p>任务栈设计：本页在 Manifest 里配了独立 taskAffinity（com.zdjl.auto.proxy），
 * 从悬浮窗 NEW_TASK 启动时会落在自己的空任务里——透明页面透出的是启动前
 * 的界面（桌面/应用内），授权结束 finish 后该任务销毁，屏幕回到用户原来
 * 所在的界面，而不是被带到应用主页。所有退出路径都抑制过渡动画，
 * 避免任务切换时闪一下应用界面。
 */
public class PickImageProxyActivity extends Activity {

    private static final int REQUEST_MEDIA_PROJECTION = 4201;
    /** v2.24.51 相册选图请求码。 */
    private static final int REQUEST_ALBUM = 4202;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 入场动画也禁掉：透明页面的任务切换动画会露出下层任务变化
        overridePendingTransition(0, 0);
        // v2.24.51 相册模式：直接打开系统选图，不需要录屏授权
        if (getIntent() != null && getIntent().getBooleanExtra("album", false)) {
            try {
                android.content.Intent it = new android.content.Intent(
                        android.content.Intent.ACTION_OPEN_DOCUMENT);
                it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                it.setType("image/*");
                startActivityForResult(it, REQUEST_ALBUM);
            } catch (Exception e) {
                Toast.makeText(this, "无法打开相册", Toast.LENGTH_SHORT).show();
                notifyCancelled();
                finishQuietly();
            }
            return;
        }
        authOnly = getIntent().getBooleanExtra("authOnly", false);
        MediaProjectionManager mgr = (MediaProjectionManager)
                getSystemService(MEDIA_PROJECTION_SERVICE);
        if (mgr == null) {
            Toast.makeText(this, "此设备不支持屏幕采集", Toast.LENGTH_SHORT).show();
            if (!authOnly) {
                notifyCancelled();
            }
            finishQuietly();
            return;
        }
        startActivityForResult(mgr.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION);
    }

    /** v2.35.59 纯授权模式：只建立录屏投影，不触发拾取流程。 */
    private boolean authOnly;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ALBUM) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                notifyCancelled();
                finishQuietly();
                return;
            }
            // 解码（大图降采样到 2048 内，足够当框选底图）
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.content.ContentResolver cr = getContentResolver();
                java.io.InputStream is = cr.openInputStream(data.getData());
                android.graphics.BitmapFactory.decodeStream(is, null, o);
                if (is != null) {
                    is.close();
                }
                o.inJustDecodeBounds = false;
                o.inSampleSize = 1;
                while ((o.outWidth / o.inSampleSize) > 2048
                        || (o.outHeight / o.inSampleSize) > 2048) {
                    o.inSampleSize *= 2;
                }
                is = cr.openInputStream(data.getData());
                android.graphics.Bitmap bmp =
                        android.graphics.BitmapFactory.decodeStream(is, null, o);
                if (is != null) {
                    is.close();
                }
                if (bmp == null) {
                    Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show();
                    notifyCancelled();
                    finishQuietly();
                    return;
                }
                FloatingService.sAlbumPickBmp = bmp;
                Intent it = new Intent(this, FloatingService.class);
                it.setAction(FloatingService.ACTION_ALBUM_PICK_RESULT);
                startService(it);
            } catch (Exception e) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show();
                notifyCancelled();
            }
            finishQuietly();
            return;
        }
        if (requestCode != REQUEST_MEDIA_PROJECTION) {
            finishQuietly();
            return;
        }
        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, authOnly
                    ? "未授权屏幕采集，脚本将无法截屏识别"
                    : "未授权屏幕采集，无法截取模板", Toast.LENGTH_SHORT).show();
            if (!authOnly) {
                notifyCancelled();
            }
            finishQuietly();
            return;
        }
        // 1. 建立投影（内部会先拉起 mediaProjection 前台服务，Android 14 硬要求）
        ScreenCapture.requestStart(getApplicationContext(), resultCode, data);
        if (authOnly) {
            // v2.35.59 纯授权模式：建立投影后直接返回，不进入拾取流程
            finishQuietly();
            return;
        }
        // 2. 通知悬浮窗服务进入「框选取模板」模式
        Intent it = new Intent(this, FloatingService.class);
        it.setAction(FloatingService.ACTION_START_IMAGE_PICK);
        startService(it);
        // 3. 本任务随即销毁，屏幕回到用户点「截取模板」前所在的界面
        finishQuietly();
    }

    /** 通知悬浮窗服务：授权未完成，恢复此前预关的图片识别配置对话框。 */
    private void notifyCancelled() {
        try {
            Intent it = new Intent(this, FloatingService.class);
            it.setAction(FloatingService.ACTION_IMAGE_PICK_CANCELLED);
            startService(it);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "PickImageProxyActivity Exception: " + ignored);
        }
    }

    /** 退出并抑制出场过渡动画（透明中转页的动画会让下层任务切换闪屏）。 */
    private void finishQuietly() {
        finish();
        overridePendingTransition(0, 0);
    }
}
