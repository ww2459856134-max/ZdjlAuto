package com.zdjl.auto.shizuku;

import android.app.Activity;
import android.content.Context;

import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.util.TaskRunner;

/**
 * v2.37.148 从点击助手权限设置移植的「超级用户」模式。
 *
 * <p>0=不启用，1=Shizuku 模式，2=Root 模式。选择后立即校验对应通道：
 * Shizuku 会请求授权并绑定现有用户服务，Root 会执行一次 {@code su -c echo root}
 * 探活；校验失败自动退回不启用并提示。只有选中的通道会被脚本的提权操作使用。
 */
public final class SuperUserMode {

    public static final int MODE_DISABLED = 0;
    public static final int MODE_SHIZUKU = 1;
    public static final int MODE_ROOT = 2;
    public static final String KEY = "PERMISSION_SUPER_USER";
    private static final int REQUEST_CODE = 2001;

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    private static boolean permissionListenerAdded = false;
    private static Callback pendingPermissionCallback;

    private SuperUserMode() {
    }

    public static int getMode(Context context) {
        if (context == null) return MODE_DISABLED;
        int mode = Prefs.of(context, Prefs.SETTINGS).getInt(KEY, MODE_DISABLED);
        return mode < 0 || mode > 2 ? MODE_DISABLED : mode;
    }

    /** 应用启动时恢复：只有选中的 Shizuku 模式才允许 ShizukuClick 建立/使用连接。 */
    public static void sync(Context context) {
        ShizukuClick.setAllowed(getMode(context) == MODE_SHIZUKU);
    }

    public static void setMode(Context context, int mode) {
        if (mode < 0 || mode > 2) mode = MODE_DISABLED;
        Prefs.of(context.getApplicationContext(), Prefs.SETTINGS).edit()
                .putInt(KEY, mode).apply();
        ShizukuClick.setAllowed(mode == MODE_SHIZUKU);
    }

    /**
     * 用户在分段按钮里选择模式后调用。回调总在主线���。
     */
    public static void select(Activity activity, int mode, Callback callback) {
        if (activity == null || callback == null) return;
        final Context app = activity.getApplicationContext();
        if (mode == MODE_DISABLED) {
            setMode(app, MODE_DISABLED);
            callback.onResult(true, "超级用户未启用");
            return;
        }
        if (mode == MODE_SHIZUKU) {
            if (!ShizukuClick.shizukuAlive()) {
                callback.onResult(false, "未开启/授权Shizuku");
                return;
            }
            try {
                if (rikka.shizuku.Shizuku.checkSelfPermission() != 0) {
                    requestShizukuPermission((ok, message) -> {
                        if (ok) continueShizuku(app, callback);
                        else callback.onResult(false, "未开启/授权Shizuku");
                    });
                } else {
                    continueShizuku(app, callback);
                }
            } catch (Throwable t) {
                callback.onResult(false, "未开启/授权Shizuku");
            }
            return;
        }
        if (mode == MODE_ROOT) {
            verifyRoot(app, callback);
            return;
        }
        callback.onResult(false, "不支持的超级用户模式");
    }

    private static void requestShizukuPermission(Callback callback) {
        synchronized (SuperUserMode.class) {
            pendingPermissionCallback = callback;
            if (!permissionListenerAdded) {
                permissionListenerAdded = true;
                rikka.shizuku.Shizuku.addRequestPermissionResultListener(
                        (requestCode, grantResult) -> {
                            if (requestCode != REQUEST_CODE) return;
                            Callback cb;
                            synchronized (SuperUserMode.class) {
                                cb = pendingPermissionCallback;
                                pendingPermissionCallback = null;
                            }
                            if (cb == null) return;
                            if (grantResult == 0) {
                                TaskRunner.main(() -> cb.onResult(true, "已授权 Shizuku"));
                            } else {
                                TaskRunner.main(() -> cb.onResult(false, "未授权 Shizuku"));
                            }
                        });
            }
        }
        try {
            rikka.shizuku.Shizuku.requestPermission(REQUEST_CODE);
        } catch (Throwable t) {
            synchronized (SuperUserMode.class) {
                pendingPermissionCallback = null;
            }
            callback.onResult(false, "未开启/授权Shizuku");
        }
    }

    private static void continueShizuku(Context app, Callback callback) {
        setMode(app, MODE_SHIZUKU);
        try {
            ShizukuClick.ensure(app);
        } catch (Throwable t) {
            setMode(app, MODE_DISABLED);
            callback.onResult(false, "未开启/授权Shizuku");
            return;
        }
        TaskRunner.io(() -> {
            long deadline = System.currentTimeMillis() + 3000L;
            while (!ShizukuClick.ready() && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(150L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            final boolean ready = ShizukuClick.ready();
            TaskRunner.main(() -> {
                if (ready) {
                    callback.onResult(true, "超级用户已就绪");
                } else {
                    setMode(app, MODE_DISABLED);
                    callback.onResult(false, "未开启/授权Shizuku");
                }
            });
        });
    }

    private static void verifyRoot(Context app, Callback callback) {
        TaskRunner.io(() -> {
            boolean ok = false;
            Process process = null;
            try {
                process = Runtime.getRuntime().exec(new String[]{"su", "-c", "echo root"});
                ok = process.waitFor(2500L, java.util.concurrent.TimeUnit.MILLISECONDS)
                        && process.exitValue() == 0;
            } catch (Throwable ignored) {
            } finally {
                if (process != null) {
                    try {
                        process.destroy();
                    } catch (Throwable ignored) {
                    }
                }
            }
            final boolean success = ok;
            TaskRunner.main(() -> {
                if (success) {
                    setMode(app, MODE_ROOT);
                    callback.onResult(true, "超级用户已就绪");
                } else {
                    callback.onResult(false, "没有Root权限");
                }
            });
        });
    }
}
