package com.zdjl.auto.ui;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.zdjl.auto.R;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * v2.37.32 屏幕录制前台服务（TouchTool 工具页）。
 *
 * <p>Android 14 要求：MediaProjection 必须在已进入前台
 * （foregroundServiceType=mediaProjection）的服务里获取，
 * 因此授权结果由 ScreenRecordActivity 传入本服务再创建投影。
 */
public class ScreenRecordService extends Service {

    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_DATA = "data";
    public static final String ACTION_STOP = "com.zdjl.auto.record.STOP";

    private static final String CHANNEL_ID = "screen_record";
    private static final int NOTI_ID = 2021;

    private MediaProjection projection;
    private VirtualDisplay display;
    private MediaRecorder recorder;
    private File outFile;

    /** 供 Activity 查询录制状态。 */
    public static volatile boolean recording;

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopRecording();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (recorder != null) {
            return START_NOT_STICKY;
        }
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        startForeground(NOTI_ID, buildNotification("正在录制屏幕…"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        try {
            startRecording(resultCode, data);
        } catch (Exception e) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startRecording(int resultCode, Intent data) throws Exception {
        MediaProjectionManager mpm = (MediaProjectionManager)
                getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(resultCode, data);
        if (projection == null) {
            throw new IllegalStateException("拒绝录屏授权");
        }
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        // 编码器友好：宽固定 720，高按比例取偶数
        int w = 720;
        int h = Math.round(dm.heightPixels * (720f / dm.widthPixels) / 2f) * 2;

        File dir = new File(Environment
                .getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "ZdjlAuto");
        if (!dir.exists() && !dir.mkdirs()) {
            // 公共目录不可写时退回应用私有目录（无需权限）
            dir = new File(getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                    "ZdjlAuto");
            dir.mkdirs();
        }
        String name = "record_" + new SimpleDateFormat(
                "yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".mp4";
        outFile = new File(dir, name);

        recorder = new MediaRecorder();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+ 新旧源共用一个方法族，默认即可；旧机型用旧构造
        }
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoEncodingBitRate(8_000_000);
        recorder.setVideoFrameRate(30);
        recorder.setVideoSize(w, h);
        recorder.setOutputFile(outFile.getAbsolutePath());
        recorder.prepare();

        display = projection.createVirtualDisplay("zdjl-record",
                w, h, dm.densityDpi,
                android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.getSurface(), null, null);
        recorder.start();
        recording = true;
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopRecording();
                stopSelf();
            }
        }, null);
    }

    private void stopRecording() {
        recording = false;
        try {
            if (recorder != null) {
                recorder.stop();
            }
        } catch (Exception ignore) {
            // 无有效帧时 stop 会抛异常，文件作废
        }
        try {
            if (display != null) {
                display.release();
            }
            if (projection != null) {
                projection.stop();
            }
        } catch (Exception ignore) {
            // 释放失败不影响收尾
        }
        display = null;
        projection = null;
        if (recorder != null) {
            recorder.release();
            recorder = null;
        }
        String tip = outFile != null && outFile.exists()
                ? "已保存：" + outFile.getAbsolutePath() : "录制已停止";
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        nm.notify(NOTI_ID + 1, buildNotification(tip));
        stopForeground(STOP_FOREGROUND_REMOVE);
    }

    private Notification buildNotification(String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "屏幕录制", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .createNotificationChannel(ch);
        }
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tool_record)
                .setContentTitle("屏幕录制")
                .setContentText(text)
                .setOngoing(recording)
                .build();
    }

    @Override
    public void onDestroy() {
        stopRecording();
        super.onDestroy();
    }
}
