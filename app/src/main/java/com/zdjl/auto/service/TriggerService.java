package com.zdjl.auto.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import com.zdjl.auto.R;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.model.Trigger;
import com.zdjl.auto.util.TriggerStore;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.List;

/**
 * v2.24.77 触发器常驻前台服务：承载 定时 / Wi-Fi / 剪贴板 / HTTP接口
 * 四类触发源（控件出现与前台应用挂在无障碍服务事件上，
 * 通知触发挂在 NotificationListenerService 上）。
 */
public class TriggerService extends Service {

    private static final String CH_ID = "trigger_service";
    private static final int NOTIF_ID = 3001;
    public static final int HTTP_PORT = 8765;

    private volatile boolean running;
    private Thread tickThread;
    private Thread httpThread;
    private ServerSocket serverSocket;
    private final Handler main = new Handler(Looper.getMainLooper());

    /** Wi-Fi 触发用：记录上次 SSID，变化且匹配才触发。 */
    private String lastSsid = "";
    /** 剪贴板触发用：记录上次内容。 */
    private String lastClip = null;

    public static void start(Context ctx) {
        Intent it = new Intent(ctx, TriggerService.class);
        ctx.startForegroundService(it);
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, TriggerService.class));
    }

    public static boolean isRunning() {
        return instance != null && instance.running;
    }

    private static volatile TriggerService instance;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH_ID,
                "脚本触发器", NotificationManager.IMPORTANCE_LOW));
        Notification n = buildNotification("定时 / Wi-Fi / HTTP / 通知触发已就绪");
        startForeground(NOTIF_ID, n);
        running = true;
        startTick();
        startHttp();
    }

    private Notification buildNotification(String text) {
        Intent it = getPackageManager()
                .getLaunchIntentForPackage(getPackageName());
        PendingIntent pi = it == null ? null : PendingIntent.getActivity(
                this, 2002, it, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        // v2.24.81 通知栏「停止脚本」按钮
        Intent stop = new Intent(this, TriggerService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent pStop = PendingIntent.getService(this, 2003, stop,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CH_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("脚本触发器运行中")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true);
        b.addAction(new Notification.Action.Builder(null, "停止脚本", pStop)
                .build());
        return b.build();
    }

    public static final String ACTION_STOP = "com.zdjl.auto.TRIGGER_STOP";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            ScriptEngine.get(this).stopAll();
            Toast.makeText(this, "已停止当前脚本并清空队列", Toast.LENGTH_SHORT)
                    .show();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        instance = null;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService Exception: " + ignored);
        }
        super.onDestroy();
    }

    // ------------------------------------------------------ 定时 / Wi-Fi / 剪贴板

    private void startTick() {
        tickThread = new Thread(() -> {
            while (running) {
                try {
                    Thread.sleep(15000);
                } catch (InterruptedException e) {
                    return;
                }
                if (!running) {
                    return;
                }
                try {
                    tick();
                } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService Throwable: " + ignored);
        }
            }
        }, "trigger-tick");
        tickThread.start();
    }

    /** 每 15s 一次：定时触发、Wi-Fi 匹配、剪贴板轮询。 */
    private void tick() {
        List<Trigger> list = TriggerStore.all(this);
        long now = System.currentTimeMillis();
        int nowMin = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) * 60
                + Calendar.getInstance().get(Calendar.MINUTE);
        String today = Calendar.getInstance().get(Calendar.YEAR) + "-"
                + Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        for (Trigger t : list) {
            if (!t.enabled || t.type != 2) {
                continue;
            }
            if (t.num > 0) {
                // 间隔模式：lastFire 即冷却记录，天然防重复；
                // 这里用独立间隔检查：距上次触发满 N 分钟
                if (checkInterval(t, t.num * 60000L)) {
                    fireMain(t);
                }
            } else {
                // v2.24.84 每日多时间点模式：param1 支持逗号分隔多个 HH:mm
                // （如 08:00,12:30,22:00），每个点位独立防重复；
                // nowMin >= target 保证 tick 被休眠打断后补触发当次
                for (String tp : t.param1.split("[,，]")) {
                    int target = parseHhmm(tp);
                    if (target < 0) {
                        continue;
                    }
                    String key = t.id + "@" + target;
                    if (nowMin >= target
                            && !today.equals(lastDailyDay.get(key))) {
                        lastDailyDay.put(key, true);
                        fireMain(t);
                    }
                }
            }
        }
        checkWifi(list);
        checkClipboard(list);
        checkVarTriggers(list);
    }

    /** v2.24.92 变量触发：key=triggerId，value=上次看到的变量值。 */
    private final java.util.Map<Long, String> lastVarSeen = new java.util.HashMap<>();

    /**
     * v2.24.92 变量值触发（type=8）：param1=变量名，param2=期望值（空=任意变化）。
     * 每 15s 轮询引擎变量表，值与上次不同且（含期望值或期望为空）时触发；
     * 首次见到不触发，需先发生变化。轮询间隔内的瞬时中间值会错过。
     */
    private void checkVarTriggers(List<Trigger> list) {
        boolean any = false;
        for (Trigger t : list) {
            if (t.enabled && t.type == 8) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        try {
            java.util.Map<String, String> vars =
                    ScriptEngine.get(this).getVarsSnapshot();
            for (Trigger t : list) {
                if (!t.enabled || t.type != 8) {
                    continue;
                }
                String name = t.param1 == null ? "" : t.param1.trim();
                if (name.isEmpty()) {
                    continue;
                }
                String cur = vars.get(name) == null ? "" : vars.get(name);
                String want = t.param2 == null ? "" : t.param2.trim();
                String seen = lastVarSeen.get(t.id);
                lastVarSeen.put(t.id, cur);
                if (seen == null || seen.equals(cur)) {
                    continue;
                }
                if (want.isEmpty() || cur.contains(want)) {
                    fireMain(t);
                }
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService Throwable: " + ignored);
        }
    }

    private final java.util.Map<Long, Long> lastInterval = new java.util.HashMap<>();
    /** v2.24.84：key = triggerId@分钟数，value = 已触发的日期标记。 */
    private final java.util.Map<String, Boolean> lastDailyDay = new java.util.HashMap<>();

    private synchronized boolean checkInterval(Trigger t, long ms) {
        Long last = lastInterval.get(t.id);
        long now = System.currentTimeMillis();
        if (last == null) {
            // 首次见到该触发器：以现在为起点，不立即触发
            lastInterval.put(t.id, now);
            return false;
        }
        if (now - last >= ms) {
            lastInterval.put(t.id, now);
            return true;
        }
        return false;
    }

    private static int parseHhmm(String s) {
        if (s == null) {
            return -1;
        }
        String[] p = s.trim().split("[:：]");
        if (p.length != 2) {
            return -1;
        }
        try {
            int h = Integer.parseInt(p[0].trim());
            int m = Integer.parseInt(p[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) {
                return -1;
            }
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void checkWifi(List<Trigger> list) {
        boolean any = false;
        for (Trigger t : list) {
            if (t.enabled && t.type == 3) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        try {
            @SuppressWarnings("deprecation")
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(WIFI_SERVICE);
            if (wm == null) {
                return;
            }
            @SuppressWarnings("deprecation")
            String ssid = wm.getConnectionInfo().getSSID();
            if (ssid == null) {
                return;
            }
            ssid = ssid.replace("\"", "").trim();
            if (ssid.equals(lastSsid) || ssid.contains("unknown")) {
                return;
            }
            lastSsid = ssid;
            for (Trigger t : list) {
                if (t.enabled && t.type == 3 && !t.param1.trim().isEmpty()
                        && ssid.contains(t.param1.trim())) {
                    fireMain(t);
                }
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService Throwable: " + ignored);
        }
    }

    private void checkClipboard(List<Trigger> list) {
        boolean any = false;
        for (Trigger t : list) {
            if (t.enabled && t.type == 6) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) {
                return;
            }
            CharSequence cs = cm.getPrimaryClipDescription() == null
                    ? null : cm.getPrimaryClipDescription().getLabel();
            String clip = cs == null ? "" : cs.toString();
            if (clip.equals(lastClip)) {
                return;
            }
            String prev = lastClip;
            lastClip = clip;
            if (lastClip == null || lastClip.isEmpty() || clip.isEmpty()) {
                return;
            }
            for (Trigger t : list) {
                if (!t.enabled || t.type != 6) {
                    continue;
                }
                String key = t.param1 == null ? "" : t.param1.trim();
                if (key.isEmpty() ? clip.equals(prev) : clip.contains(key)) {
                    fireMain(t);
                    if (t.param2 != null && !t.param2.trim().isEmpty()) {
                        final String vn = t.param2.trim();
                        final String cv = clip;
                        main.post(() -> ScriptEngine.setVar(vn, cv));
                    }
                }
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService Throwable: " + ignored);  // Android 10+ 后台读剪贴板受限：拿不到就跳过
        }
    }

    private void fireMain(Trigger t) {
        main.post(() -> TriggerManager.fire(this, t));
    }

    // ------------------------------------------------------ HTTP 触发接口

    private void startHttp() {
        httpThread = new Thread(() -> {
            try {
                // v2.35.84 安全默认：只监听回环 127.0.0.1。
                // 只有用户在「我的 → 触发器」里显式开启「允许局域网访问」
                // 才绑 0.0.0.0——局域网里的任意设备此前都能免鉴权拉起脚本，
                // 而脚本内含 SHELL_CMD 节点，等价于对外暴露命令执行入口。
                java.net.InetAddress bind =
                        com.zdjl.auto.util.TriggerAuth.allowLan(this)
                                ? null
                                : java.net.InetAddress.getByName("127.0.0.1");
                serverSocket = bind == null
                        ? new ServerSocket(HTTP_PORT)
                        : new ServerSocket(HTTP_PORT, 50, bind);
                while (running) {
                    Socket s = serverSocket.accept();
                    // P1 性能：每连接一线程——原实现串行处理，soTimeout 3s，
                    // 一个慢/挂起请求会卡住后续所有触发
                    new Thread(() -> handleHttp(s),
                            "trigger-http-conn").start();
                }
            } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService Throwable: " + ignored);  // 端口被占等服务停止
        }
        }, "trigger-http");
        httpThread.start();
    }

    private void handleHttp(Socket s) {
        try (Socket sock = s) {
            // v2.35.84 记录来源：回环来源可在 UI 里单独配置是否免鉴权
            final boolean loopback = sock.getInetAddress() != null
                    && sock.getInetAddress().isLoopbackAddress();
            sock.setSoTimeout(3000);
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    sock.getInputStream(), StandardCharsets.UTF_8));
            String line = r.readLine();
            // 读掉剩余请求头
            String h;
            while ((h = r.readLine()) != null && !h.isEmpty()) {
            }
            String body;
            if (line == null || !line.startsWith("GET ")) {
                body = "{\"ok\":false,\"error\":\"use GET /run?name=脚本名\"}";
            } else {
                String url = line.split(" ")[1];
                body = handleHttpGet(url, loopback);
            }
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            sock.getOutputStream().write(("HTTP/1.1 200 OK\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + out.length + "\r\n"
                    + "Connection: close\r\n\r\n").getBytes());
            sock.getOutputStream().write(out);
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService Throwable: " + ignored);
        }
    }

    /**
     * S-A3：滑动窗口限流——60 秒窗口内最多 30 次。
     * 单 HTTP 线程串行访问（连接处理已并发，此方法只在 handleHttpGet 里调，
     * 可能多线程），用同步块保护。
     */
    private static final int RATE_LIMIT = 30;
    private static final long RATE_WINDOW_MS = 60_000L;
    private final long[] rateHits = new long[RATE_LIMIT];
    private int rateIdx = 0;

    private synchronized boolean hitRateLimit() {
        long now = System.currentTimeMillis();
        long oldest = rateHits[rateIdx];
        rateHits[rateIdx] = now;
        rateIdx = (rateIdx + 1) % RATE_LIMIT;
        // 环形缓冲里最旧的一次若仍在窗口内 → 满 30 次，拒绝
        return oldest == 0 || now - oldest >= RATE_WINDOW_MS;
    }

    private String handleHttpGet(String url, boolean loopback) {
        String path = url;
        int q0 = url.indexOf('?');
        if (q0 >= 0) {
            path = url.substring(0, q0);
        }
        // v2.35.84 强制鉴权：token 为空时不再放行，而是由 TriggerAuth 自动
        // 生成一个随机值。旧实现"token 为空 = 不鉴权"等于把脚本执行能力
        // 直接暴露给所有能访问该端口的人。
        // 注意：校验必须在任何 /stop 、 /status 、 /run 分支之前完成。
        if (!com.zdjl.auto.util.TriggerAuth.authorized(this,
                urlParam(url, "token"), loopback)) {
            // S-A3：被拒请求留痕（来源、路径、是否回环），被探测时可追溯
            com.zdjl.auto.util.TriggerLog.log(this, "HTTP", "(拒绝)",
                    "token 鉴权失败 path=" + path
                            + " loopback=" + loopback);
            return "{\"ok\":false,\"error\":\"token required\"}";
        }
        // S-A3：滑动窗口限流（含合法请求）——token 枚举与脚本轰炸都会
        // 被压到 30 次/分钟。放在鉴权后：避免限流表被无 token 垃圾塞满，
        // 鉴权失败的上面已经留痕。
        if (!hitRateLimit()) {
            com.zdjl.auto.util.TriggerLog.log(this, "HTTP", "(限流)",
                    "请求过频已拒绝 path=" + path);
            return "{\"ok\":false,\"error\":\"rate limited\"}";
        }
        if ("/stop".equals(path)) {
            ScriptEngine.get(this).stopAll();
            com.zdjl.auto.util.TriggerLog.log(this, "HTTP", "(stop)",
                    "远程停止");
            return "{\"ok\":true,\"stopped\":true}";
        }
        if ("/status".equals(path)) {
            return "{\"ok\":true,\"busy\":" + ScriptEngine.isBusy()
                    + ",\"current\":\"" + ScriptEngine.currentScriptName()
                    + "\",\"queue\":" + ScriptEngine.queueCount() + "}";
        }
        if (!"/run".equals(path)) {
            return "{\"ok\":false,\"error\":\"unknown path, use /run /stop /status\"}";
        }
        String name = urlParam(url, "name");
        String idStr = urlParam(url, "id");
        String queueStr = urlParam(url, "queue");
        // v2.24.81 批量：queue=name1,name2 依次排队执行
        if (queueStr != null && !queueStr.trim().isEmpty()) {
            String decoded = URLDecoder.decode(queueStr,
                    StandardCharsets.UTF_8);
            StringBuilder started = new StringBuilder();
            // v2.35.84 统一走 ScriptResolver：原先 contains 会误命中，且每个
            // want 都触发一次全表查询
            List<Script> all0 = ScriptRepository.get(this).getAllScripts();
            StringBuilder skipped = new StringBuilder();
            for (String n : decoded.split("[,，]")) {
                String want = n.trim();
                if (want.isEmpty()) {
                    continue;
                }
                com.zdjl.auto.data.ScriptResolver.Result rr =
                        com.zdjl.auto.data.ScriptResolver
                                .resolve(all0, -1, want);
                if (rr.script == null) {
                    if (skipped.length() > 0) {
                        skipped.append("；");
                    }
                    skipped.append(rr.reason);
                    continue;
                }
                final Script sc = rr.script;
                main.post(() -> ScriptEngine.get(this).enqueue(sc));
                if (started.length() > 0) {
                    started.append(",");
                }
                started.append(sc.getName());
            }
            if (skipped.length() > 0) {
                com.zdjl.auto.util.TriggerLog.log(this, "HTTP", "(skip)",
                        skipped.toString());
            }
            com.zdjl.auto.util.TriggerLog.log(this, "HTTP",
                    started.toString(), "批量排队");
            return "{\"ok\":true,\"queued\":\"" + json(started.toString())
                    + "\",\"skipped\":" + (skipped.length() > 0
                    ? "\"" + json(skipped.toString()) + "\"" : "null") + "}";
        }
        // v2.35.84 统一脚本解析：id 精确 → 名称全等 → 前缀 → 唯一包含，
        // 歧义直接拒绝（旧 contains 会拿 "1" 命中「每日签到1号」）
        List<Script> all = ScriptRepository.get(this).getAllScripts();
        long reqId = -1;
        if (idStr != null) {
            try {
                reqId = Long.parseLong(idStr);
            } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerService NumberFormatException: " + ignored);
        }
        }
        String wantName = name == null ? ""
                : URLDecoder.decode(name, StandardCharsets.UTF_8);
        com.zdjl.auto.data.ScriptResolver.Result rr =
                com.zdjl.auto.data.ScriptResolver
                        .resolve(all, reqId, wantName);
        Script target = rr.script;
        if (target == null) {
            return "{\"ok\":false,\"error\":\"" + json(rr.reason) + "\"}";
        }
        // v2.24.78/81 参数传递：URL 里除保留字外的参数自动转为脚本变量
        int q = url.indexOf('?');
        final java.util.Map<String, String> pass = new java.util.HashMap<>();
        if (q >= 0) {
            for (String pair : url.substring(q + 1).split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String k = URLDecoder.decode(pair.substring(0, eq),
                        StandardCharsets.UTF_8).trim();
                if (k.isEmpty() || k.equals("name") || k.equals("id")
                        || k.equals("queue") || k.equals("token")) {
                    continue;
                }
                String v = URLDecoder.decode(pair.substring(eq + 1),
                        StandardCharsets.UTF_8);
                pass.put(k, v);
            }
        }
        long sid = target.getId();
        String sname = target.getName();
        // v2.35.84 变量白名单：即便已通过 token 鉴权，HTTP 调用方也不应能
        // 凭空覆盖脚本中未引用的变量（例如从 URL 改写「金额」「收款账号」）
        final com.zdjl.auto.util.ExternalCallGuard.Filtered filtered =
                com.zdjl.auto.util.ExternalCallGuard.filterVars(target, pass);
        if (!filtered.rejected.isEmpty()) {
            com.zdjl.auto.util.TriggerLog.log(this, "HTTP", sname,
                    "拒绝注入未声明变量 " + filtered.rejected);
        }
        main.post(() -> {
            ScriptEngine.get(this); // 确保引擎实例存在，setVar 才生效
            for (java.util.Map.Entry<String, String> e
                    : filtered.accepted.entrySet()) {
                ScriptEngine.setVar(e.getKey(), e.getValue());
            }
            Script sc = ScriptRepository.get(this).getScript(sid);
            if (sc != null) {
                ScriptEngine.get(this).enqueue(sc);
            }
        });
        com.zdjl.auto.util.TriggerLog.log(this, "HTTP", sname,
                pass.isEmpty() ? "" : "参数 " + filtered.accepted.keySet());
        return "{\"ok\":true,\"started\":\"" + json(sname) + "\",\"vars\":"
                + filtered.accepted.size() + ",\"varsRejected\":"
                + filtered.rejected.size() + "}";
    }

    /**
     * v2.35.84 最小 JSON 字符串转义。脚本名是用户可控文本，之前直接拼进
     * JSON 字面量，名字里带引号就会让调用方解析失败。
     */
    private static String json(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private static String urlParam(String url, String key) {
        int q = url.indexOf('?');
        if (q < 0) {
            return null;
        }
        for (String pair : url.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                return pair.substring(eq + 1);
            }
        }
        return null;
    }
}
