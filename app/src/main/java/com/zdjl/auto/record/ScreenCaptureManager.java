package com.zdjl.auto.record;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

/**
 * 录屏投射管理。
 *
 * <p>单纯的点击/滑动录制并不需要截屏，但有两个场景必须要有：
 * 一是后续"找图 / 找色"能力的基础；二是悬浮窗在部分机型上不可见时，
 * 可以用截图回传的方式辅助定位。
 *
 * <p>这里把它封装成独立类，保证 MediaProjection 的生命周期与录制会话一致。
 */
public class ScreenCaptureManager {

    private static ScreenCaptureManager instance;

    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private int width;
    private int height;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private ScreenCaptureManager() {
    }

    public static ScreenCaptureManager get() {
        if (instance == null) {
            instance = new ScreenCaptureManager();
        }
        return instance;
    }

    /** 从 Activity 发起录屏授权请求，结果通过 onActivityResult 回到调用方。 */
    public static Intent createCaptureIntent(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return null;
        }
        MediaProjectionManager mpm = (MediaProjectionManager)
                context.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm == null) {
            return null;
        }
        return mpm.createScreenCaptureIntent();
    }

    /** 用授权结果启动投射。 */
    public boolean start(Context context, int resultCode, Intent data) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP || data == null) {
            return false;
        }
        MediaProjectionManager mpm = (MediaProjectionManager)
                context.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm == null) {
            return false;
        }
        stop();

        projection = mpm.getMediaProjection(resultCode, data);
        if (projection == null) {
            return false;
        }

        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        width = metrics.widthPixels;
        height = metrics.heightPixels;
        int density = metrics.densityDpi;

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        virtualDisplay = projection.createVirtualDisplay(
                "zdjl_capture",
                width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(), null, handler);

        return true;
    }

    public void stop() {
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }
        if (projection != null) {
            projection.stop();
            projection = null;
        }
    }

    public boolean isReady() {
        return imageReader != null;
    }

    /** 抓取当前屏幕。需要调用方自行处理 bitmap 回收。 */
    public Bitmap capture() {
        if (imageReader == null) {
            return null;
        }
        Image image = null;
        try {
            image = imageReader.acquireLatestImage();
            if (image == null) {
                return null;
            }
            Image.Plane[] planes = image.getPlanes();
            if (planes.length == 0) {
                return null;
            }
            java.nio.ByteBuffer buffer = planes[0].getBuffer();
            int pixelStride = planes[0].getPixelStride();
            int rowStride = planes[0].getRowStride();
            int rowPadding = rowStride - pixelStride * width;

            Bitmap bitmap = Bitmap.createBitmap(
                    width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888);
            bitmap.copyPixelsFromBuffer(buffer);
            // 裁掉右侧因 rowStride 对齐产生的多余像素
            Bitmap cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height);
            if (cropped != bitmap) {
                bitmap.recycle();
            }
            return cropped;
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        } finally {
            if (image != null) {
                image.close();
            }
        }
    }

    /** 屏幕尺寸变化时重建投射。 */
    public void onConfigurationChanged(Context context) {
        if (virtualDisplay == null) {
            return;
        }
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        if (metrics.widthPixels == width && metrics.heightPixels == height) {
            return;
        }
        stop();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            // 需要重新走一次授权，这里只做清理，由调用方重新请求
        }
    }

    /** 便于在 Activity 中获取屏幕尺寸。 */
    public static int[] getScreenSize(Activity activity) {
        WindowManager wm = activity.getWindowManager();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.graphics.Rect bounds = wm.getCurrentWindowMetrics().getBounds();
            return new int[]{bounds.width(), bounds.height()};
        }
        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);
        return new int[]{metrics.widthPixels, metrics.heightPixels};
    }
}
