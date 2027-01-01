package com.zdjl.auto.service;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.zdjl.auto.R;
import com.zdjl.auto.data.ExecutionLog;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.ui.editor.ScriptEditActivity;
import com.zdjl.auto.util.AppEvents;
import com.zdjl.auto.util.EngineState;
import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.util.EventBus;
import com.zdjl.auto.util.PermissionUtils;
import com.zdjl.auto.util.TaskRunner;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 悬浮窗任务管理器（前台服务），照自动精灵官方形态实现。
 *
 * <ul>
 *   <li><b>悬浮球</b>：绿色圆球，可拖拽贴边；空闲 ▶，运行中显示进度，角标排队数；
 *       单击展开/收起面板。</li>
 *   <li><b>面板三页</b>：任务列表（搜索 + 彩色图标行 + ▶ 运行）、任务详情
 *       （节点启停 👁、删除 ✕、立即执行 + 添加节点）、执行日志（队列 + 历史）。</li>
 *   <li><b>添加节点流程</b>：弹窗「选择菜单」（添加单个节点 / 从剪切板插入 /
 *       继续录制）→ 弹窗「选择功能」（深色分组网格单选 + 确定）→ 参数配置对话框
 *       （坐标类支持屏幕拾取；启动应用支持弹窗内搜索选择应用）。</li>
 * </ul>
 *
 * <p><b>线程约定（G14）</b>：本类的 UI/状态字段（悬浮球 View、面板、队列快照等）
 * 均不做加锁保护，依赖"所有公开方法只在主线程被调"这一前提。
 * 破坏该前提（后台线程直接调用）会产生数据竞争——调用方必须
 * {@code runOnUiThread}/{@code handler.post} 切回主线程。
 */
@androidx.annotation.MainThread
public class FloatingService extends Service {

    private static final String CHANNEL_ID = "floating_ball";
    private static final int NOTIFICATION_ID = 2001;

    /** 通知栏"恢复悬浮球"动作。 */
    public static final String ACTION_RESTORE = "com.zdjl.auto.action.RESTORE";

    /** 录屏授权完成后由 PickImageProxyActivity 发起：进入图片模板框选模式。 */
    public static final String ACTION_START_IMAGE_PICK = "com.zdjl.auto.action.START_IMAGE_PICK";
    /** v2.24.51 相册选图结果回调。 */
    public static final String ACTION_ALBUM_PICK_RESULT = "com.zdjl.auto.action.ALBUM_PICK_RESULT";

    /** 用户在系统授权弹窗取消/拒绝录屏：重建图片识别配置对话框（此前已被预关）。 */
    public static final String ACTION_IMAGE_PICK_CANCELLED = "com.zdjl.auto.action.IMAGE_PICK_CANCELLED";

    /** 取色页确认：extra "hex" 为 #RRGGBB，回填颜色识别配置。 */
    public static final String ACTION_COLOR_PICK_RESULT = "com.zdjl.auto.action.COLOR_PICK_RESULT";

    /** 开关悬浮球的偏好键（MineFragment 共用）。 */
    public static final String PREF_FLOATING_ENABLED = "floating_ball_enabled";

    /** v2.37.98 悬浮球外观偏好：把手高度 dp（宽度 = 高度 × 0.8）。 */
    public static final String PREF_BALL_SIZE_DP = "ball_size_dp";
    /** v2.37.98 悬浮球外观偏好：不透明度百分比（30~100）。 */
    public static final String PREF_BALL_ALPHA = "ball_alpha";
    /** v2.37.98 悬浮球手势动作偏好：click/up/down，值为 "panel"/"none"。 */
    public static final String PREF_BALL_ACT_CLICK = "ball_act_click";
    public static final String PREF_BALL_ACT_UP = "ball_act_up";
    public static final String PREF_BALL_ACT_DOWN = "ball_act_down";

    /** v2.37.102 闲置隐身：超时未触摸后球按闲置不透明度绘制，触摸立即恢复。 */
    public static final String PREF_BALL_IDLE_HIDE = "ball_idle_hide";
    /** v2.37.102 闲置判定时长（毫秒，500~10000，默认 3500）。 */
    public static final String PREF_BALL_IDLE_DELAY_MS = "ball_idle_delay_ms";
    /** v2.37.104 球拖动后的纵向位置（服务重启后恢复，x 由侧别/边距推导）。 */
    public static final String PREF_BALL_POS_Y = "ball_pos_y";
    /** v2.37.105 悬浮球外观样式（storageKey 与 XGesture FloatBallStyleType 一致）。 */
    public static final String PREF_BALL_STYLE = "ball_style";
    /** v2.37.102 闲置时不透明度（5~75，默认 25）。 */
    public static final String PREF_BALL_IDLE_ALPHA = "ball_idle_alpha";
    /** v2.37.102 位置：贴边侧 "left"/"right"。 */
    public static final String PREF_BALL_SIDE = "ball_position_side";
    /** v2.37.102 距边缘距离 dp（-20~32，默认 8，负值=球体露出屏外）。 */
    public static final String PREF_BALL_MARGIN_DP = "ball_edge_margin_dp";

    /** v2.37.98 设置页改外观/手势后调用；服务未运行时静默跳过。 */
    public static void refreshBallAppearance(Context context) {
        FloatingService svc = sInstance;
        if (svc != null && svc.ball != null) {
            svc.mainHandler.post(() -> {
                svc.ball.applyAppearance();
                svc.ball.applyStyle();
                svc.ball.applyPosition();
                svc.ball.scheduleBallIdle();
            });
        }
    }

    /** v2.37.98 按偏好键执行悬浮球手势动作。 */
    void runBallGesture(String prefKey) {
        try {
            String act = Prefs.of(this, Prefs.FLOATING).getString(prefKey, "panel");
            if ("panel".equals(act)) {
                togglePanel();
            }
        } catch (Throwable t) {
            // v2.37.104 手势触发面板异常不允许带崩整个服务进程
            android.util.Log.w("ZdjlIgnored", "ballGesture: " + t);
            toast("操作失败：" + t.getClass().getSimpleName());
        }
    }

    // 面板页面模式
    static final int MODE_LIST = 0;
    static final int MODE_DETAIL = 1;
    static final int MODE_LOG = 2;
    static final int MODE_VARS = 3;

    /** 任务行左侧彩色图标的色板（自动精灵风的明快色）。 */
    private static final int[] ICON_COLORS = {
            0xFF5B8DEF, 0xFF34B96F, 0xFFF2994A, 0xFF9B51E0,
            0xFFEB5757, 0xFF2D9CDB, 0xFF27AE60, 0xFFBB6BD9};

    WindowManager windowManager;
    /** v2.35.94 架构#1：帮助对话框协作者。 */
    final FloatingHelp help = new FloatingHelp(this);
    final FloatingBall ball = new FloatingBall(this);
    final FloatingBrowser browser = new FloatingBrowser(this);
    final FloatingInputTpl inputTpl = new FloatingInputTpl(this);
    final FloatingPtRows ptEditor = new FloatingPtRows(this);
    final FloatingPanel panel = new FloatingPanel(this);
    final FloatingConfigFill configFill = new FloatingConfigFill(this);
    final FloatingNodeCfg nodeCfg = new FloatingNodeCfg(this);
    final FloatingPick pick = new FloatingPick(this);
    final FloatingMenus menus = new FloatingMenus(this);
    final FloatingEditorDiag ediag = new FloatingEditorDiag(this);
    final FloatingTestDiag testDiag = new FloatingTestDiag(this);
    void startTestMatch(String p, int thVal, TextView testBtn,
            boolean fgCheck) {
        panel.startTestMatch(p, thVal, testBtn, fgCheck);
    }

    final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm", Locale.getDefault());

    // 悬浮球

    // 架构解耦 #4：事件订阅者（存字段便于退订；引擎侧诊断 UI 调用已全部改走事件总线）
    private final java.util.function.Consumer<com.zdjl.auto.util.AppEvents.ClickDot> clickDotC =
            e -> flashClickDot(e.x, e.y);
    private final java.util.function.Consumer<com.zdjl.auto.util.AppEvents.ImageDiag> imageDiagC =
            e -> showImageDiag(e.text);
    private final java.util.function.Consumer<com.zdjl.auto.util.AppEvents.HideImageDiag> hideImageDiagC =
            e -> hideImageDiag();
    private final java.util.function.Consumer<com.zdjl.auto.util.AppEvents.HitMark> hitMarkC =
            e -> showHitMark(e.x, e.y);
    private final java.util.function.Consumer<com.zdjl.auto.util.AppEvents.ShowFrameInspect> showFrameInspectC =
            e -> showFrameInspect(e.frame, e.hitX, e.hitY, e.hitW, e.hitH, e.tpl, e.info);
    private final java.util.function.Consumer<com.zdjl.auto.util.AppEvents.HideFrameInspect> hideFrameInspectC =
            e -> hideFrameInspect();
    private java.util.function.Consumer<com.zdjl.auto.util.AppEvents.EngineStateChanged> engineEventC;
    private java.util.function.Consumer<com.zdjl.auto.util.AppEvents.ScriptFinished> finishedEventC;
    private java.util.function.Consumer<com.zdjl.auto.util.AppEvents.QueueChanged> queueEventC;
    private boolean stealth;

    // 面板
    View panelRoot;
    WindowManager.LayoutParams panelParams;
    boolean panelShown;
    int panelMode = MODE_LIST;
    /** 用户拖过右下角缩放把手后，窗口尺寸改为手动控制，不再自适应内容。 */
    boolean userSized;
    /** v2.37.33 TT 顶栏 ⤢⤡：面板是否处于近全屏宽模式 */
    boolean panelWide;
    /** 面板暂时收起（屏幕拾取坐标期间）：view 树保留在内存，拾取后原样恢复。 */
    boolean panelStashed;

    // 屏幕坐标拾取
    View pickRoot;
    TextView pickTipText;
    FrameLayout pickMarkLayer;
    Action.ActionType pickType;
    private int pickX1;
    private int pickY1;
    boolean pickHaveFirst;
    /** 拾取服务于节点配置对话框（而非添加表单）。 */
    boolean pickForDialog;
    /** 对话框拾取的坐标槽位：1=起点 2=终点。 */
    int pickSlot;
    // v2.33.2 多点拾取：依次点选多个坐标，完成后写入多点坐标文本框
    boolean pickMultiMode;
    final java.util.ArrayList<int[]> pickMultiList =
            new java.util.ArrayList<>();
    /** 多点拾取结果暂存（"x,y;x,y"），重建节点配置对话框时预填。 */
    String dlgMultiPts;
    // v2.30.7 官方风格拾取：实时坐标气泡 + 松手后确认/重选
    View pickLiveDot;
    View pickLiveLine;
    TextView pickLiveBubble;
    LinearLayout pickConfirmBar;
    int pickPendX;
    int pickPendY;
    // v2.31.3 相对调整模式
    boolean pickPlaced;
    boolean pickMoved;
    float pickLastX;
    float pickLastY;
    int pickCurX;
    int pickCurY;

    // 节点参数配置对话框（显示在独立弹窗窗口 addDialogRoot 中）
    Action configAction;
    int configIndex;
    LinearLayout cfgParamBox;
    EditText cfgX1;
    EditText cfgY1;
    EditText cfgX2;
    EditText cfgY2;
    EditText cfgDuration;
    EditText cfgText;
    EditText cfgText2;
    /** 第三文本输入（HTTP 请求体等）。 */
    EditText cfgText3;
    /** v2.37.30 控件识别多命中：命中总数→变量 / 全部坐标→变量。 */
    EditText cfgNodeCountVar;
    EditText cfgNodeAllVar;
    /** IF 节点：运算符与跳转目标的 Spinner 引用（确认时读取选择）。 */
    Spinner cfgOpSpinner;
    Spinner cfgFailSpinner;
    Spinner cfgTargetSpinner;
    /** 坐标区是否显示为输入框模式（否则显示"坐标: x,y"按钮）。 */
    boolean coordsInputMode;
    /** 拾取暂存值，确定时才写回节点，取消即弃。 */
    Integer dlgX1;
    Integer dlgY1;
    Integer dlgX2;
    Integer dlgY2;
    /** 运行条件类型暂存（null=未改动，用节点当前值）。 */
    Integer dlgCondType;
    /** 运行条件参数输入框。 */
    EditText cfgCondText;
    EditText cfgCondNum;
    /** 重复检查参数（出现类条件）。 */
    EditText cfgRetryLimit;
    EditText cfgRetryInterval;
    /** 条件限制区域暂存（cond 2/3/8），null=全屏。 */
    int[] dlgCondRegion;
    boolean condRegionPickPending;
    /** 图片识别「匹配区域」框选授权中转标志。 */
    private boolean regionPickPending;
    /** 运行条件「出现图片」的模板路径暂存（拾取后回填）。 */
    String dlgCondText;
    /** 正在为运行条件拾取模板（截取完成回填 dlgCondText 而非 dlgTplPath）。 */
    boolean condPickPending;
    /** 正在为运行条件拾取颜色（取色完成回填 dlgCondText 而非 dlgColor）。 */
    boolean condColorPickPending;
    /** 运行条件「出现控件」的特征类型下拉。 */
    Spinner cfgCondSpinner;
    /** 控件识别暂存：拾取/菜单选择值，确定时才写回节点，取消即弃。 */
    Integer dlgMatchType;
    String dlgMatchValue;
    /** 「节点位置」多字段暂存（v2.16.9）：控件ID / 类名 / 描述 / 包名 / 深度。 */
    String dlgNodeId;
    String dlgNodeClass;
    String dlgNodeDesc;
    String dlgNodePkg;
    Integer dlgNodeDepth;
    Integer dlgNodeAction;
    /** 控件识别「仅可点击」开关暂存（v2.15.0），1=开。 */
    Integer dlgClickOnly;
    int[] dlgRegion;
    /** v2.22.0：自定义框选区域（独立于拾取得到的控件区域，互不覆盖）。 */
    int[] dlgFrameRegion;
    /** 区域来源：0=控件区域，1=自定义框选。 */
    Integer dlgRegionSrc;
    /** v2.22.2：配置窗口当前是否显示子弹出菜单（真/假，用于底部取消返回主配置）。 */
    boolean cfgMenuMode;
    /** v2.22.4：执行条件/监听动作入口行（子菜单显示时隐藏）。 */
    LinearLayout cfgCondRowView;
    LinearLayout cfgListenRowView;
    /** v2.24.38：控件识别配置分组折叠状态（选择器/匹配/执行）。 */
    private boolean[] nodeGrpOpen = new boolean[]{false, false, true};
    /** v2.24.60 图片识别面板分组状态：0=触发与执行 1=匹配参数。 */
    boolean[] imgGrpOpen = new boolean[]{true, false};
    /** v2.24.62 滤镜子页标记：隐藏「监听动作」入口行。 */
    boolean dlgSubPageFilter = false;
    /** v2.24.62 滤镜子页分组状态：0=滤镜参数 1=屏蔽区域。 */
    boolean[] filterGrpOpen = new boolean[]{true, true};
    /** v2.23.0：选择第几个元素暂存（1=第1个，-1=最后一个，-2=随机一个）。 */
    Integer dlgNodeIndex;
    /** v2.24.42：控件信息给变量——保存内容暂存（0=ID 1=描述 2=类名 3=全部）。 */
    Integer dlgNodeProp;
    /** v2.24.44：锚点偏移方向暂存（0=无 1=左 2=右 3=上 4=下）。 */
    Integer dlgAnchorDir;
    /** v2.24.45：匹配缓存开关暂存（1=开）。 */
    Integer dlgCacheMatch;
    /** v2.24.44：锚点偏移距离输入框。 */
    EditText cfgAnchorDist;
    /** v2.23.0：识别区域预览层根视图。 */
    private FrameLayout regionPreviewRoot;
    /** v2.24.0：测试命中预览层根视图。 */
    private FrameLayout matchPreviewRoot;
    boolean dlgRegionFull = true;
    /** 控件识别第几个元素输入框。 */
    EditText cfgNodeIndex;
    EditText cfgPollMs;
    /** 等待节点随机延迟的最小值输入框（v2.15.2，x1 存最小值、duration 存最大值）。 */
    EditText cfgWaitMin;
    // v2.32.2 坐标点击增强：连击/多点/偏移/长按变量时长
    EditText cfgTapN;
    /** v2.33.8 连击次数上限（区间随机，0=固定）。 */
    EditText cfgTapN2;
    EditText cfgTapGap;
    EditText cfgTapGap2;
    // v2.34.4 多点坐标结构化行编辑（多点坐标结构化行编辑）
    /** 点行容器；每行 {X输入, Y输入}。 */
    LinearLayout cfgPtsBox;
    final java.util.ArrayList<EditText[]> ptRows =
            new java.util.ArrayList<>();
    /** 行编辑的序列化缓存（"x,y;x,y"），随编辑实时更新。 */
    String ptsTextCache;
    /** 行内「定位拾取」目标行下标；-1=非行内拾取。 */
    int pickRowIndex = -1;
    // v2.33.4 点击配置面板整理：点击模式（0=单点 1=多点）
    /** 点击模式暂存：0=单点 1=多点（null=未操作过，按节点数据推断）。 */
    Integer dlgClickMulti;
    /** 单点模式内容容器（多点模式下隐藏）。 */
    LinearLayout cfgSingleBox;
    /** 多点模式内容容器（单点模式下隐藏）。 */
    LinearLayout cfgMultiBox;
    // v2.34.2 点击链：每点独立 次数/间隔 区间
    /** 链编辑容器（多点框内）。 */
    LinearLayout cfgChainBox;
    /** 链点坐标（与 cfgChainEdits 一一对应）。 */
    final java.util.ArrayList<int[]> chainPts = new java.util.ArrayList<>();
    /** 链每行的两个输入框：{次数区间, 间隔区间}。 */
    final java.util.ArrayList<EditText[]> chainEdits =
            new java.util.ArrayList<>();
    /** 全局连击行容器（启用点击链时隐藏）。 */
    LinearLayout cfgTapBox;
    EditText cfgDx;
    EditText cfgDy;
    EditText cfgLcDur;
    EditText cfgGsX;
    EditText cfgGsY;
    /** 点击力度暂存：0=标准 1=轻点 2=重按。 */
    Integer dlgPressure;
    /** 多点执行方式暂存：0=顺序 1=随机取一点。 */
    Integer dlgMultiRand;
    /** 等待节点「使用随机延迟时间」开关暂存，1=开（照官方「设置延迟时间」交互）。 */
    Integer dlgWaitRandom;
    int dlgShellMode;
    int dlgShellAppend;
    int dlgLaunchMode;
    int dlgLaunchAction;
    int dlgInputAppend;
    int dlgInputEnter;
    int dlgInputMethod;
    int dlgTargetPick;
    EditText cfgTargetN;
    int dlgInputSrc;
    int dlgFileRead;
    LinearLayout fReadRowRef;
    EditText frNumRef;
    LinearLayout fnRowRef;
    EditText frFilterRef;
    LinearLayout ffRowRef;
    TextView[] tplMtB;
    TextView[] tplSrcB;
    TextView[] tplFrB;
    TextView[] tplImB;
    TextView[] tplEnB;
    LinearLayout inRowRef;
    LinearLayout srcRowRef;
    LinearLayout spRowRef;
    TextView browseRef;
    LinearLayout listRowRef;
    LinearLayout addRowRef;
    java.util.List<String> dlgInputList;
    LinearLayout dlgListContainer;
    LinearLayout dlgListRow;
    LinearLayout dlgAddRow;
    EditText dlgListAdd;
    /** 图片识别暂存：匹配相似度输入框与截取到的模板路径（确定时才写回）。 */
    EditText cfgSimilarity;
    /** v2.24.27：节点点击方式配置（按压时长/随机偏移）。 */
    EditText cfgPressMs;
    EditText cfgJitter;
    /** v2.24.30：操作前延迟输入。 */
    EditText cfgActDelay;
    /** v2.24.32：双击间隔输入。 */
    EditText cfgDblGap;
    /** v2.24.34：Shizuku 压力/触点输入。 */
    EditText cfgPressure;
    EditText cfgTouchSize;
    /** v2.24.34：连击次数输入。 */
    EditText cfgTapCount;
    /** v2.24.43：节点运行次数输入框（1=单次，-1=无限）。 */
    EditText cfgRunCount;

    /** 操作前延迟显示文本：固定值或 min~max。 */
    static String delayText(Action a) {
        if (a.getNodeActDelayMax() > a.getNodeActDelay()
                && a.getNodeActDelayMax() > 0) {
            return a.getNodeActDelay() + "~" + a.getNodeActDelayMax();
        }
        return String.valueOf(a.getNodeActDelay());
    }
    String dlgTplPath;
    /** 颜色识别暂存：#RRGGBB 色值（确定时写回 text）。 */
    String dlgColor;
    /** 颜色取色器授权回流标记。 */
    boolean colorPickPending;
    /** v2.35.15 Excel 历史文件：读取（新→旧，最多 20 条）。 */
    java.util.List<String> excelFileHistory() {
        java.util.List<String> out = new ArrayList<>();
        try {
            String s = Prefs.of(this, Prefs.SETTINGS)
                    .getString("excel_file_history", "[]");
            org.json.JSONArray arr = new org.json.JSONArray(s);
            for (int i = 0; i < arr.length() && out.size() < 20; i++) {
                String p = arr.optString(i);
                if (p != null && !p.isEmpty()) {
                    out.add(p);
                }
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        return out;
    }

    /** v2.35.15 记录一条 Excel 文件历史（去重置顶，最多 20 条）。 */
    void recordExcelFile(String path) {
        if (path == null || path.trim().isEmpty()) {
            return;
        }
        try {
            java.util.List<String> hist = excelFileHistory();
            hist.remove(path.trim());
            hist.add(0, path.trim());
            while (hist.size() > 20) {
                hist.remove(hist.size() - 1);
            }
            org.json.JSONArray arr = new org.json.JSONArray();
            for (String p : hist) {
                arr.put(p);
            }
            Prefs.of(this, Prefs.SETTINGS).edit()
                    .putString("excel_file_history", arr.toString()).apply();
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
    }

    /** v2.35.14 选择文件结果回填目标输入框（Excel 等节点）。 */
    android.widget.EditText filePickTarget;
    /** v2.35.14 选择文件期间被暂时隐藏的浮层/悬浮球标记。 */
    boolean pickerHidOverlay;
    boolean pickerHidBall;
    /** v2.35.15 Excel 行/列分离输入框（读取单元格、写入单元格）。 */
    android.widget.EditText cfgExcelRow, cfgExcelCol;

    /** v2.35.25 「选择触发条件」独立弹窗。 */

    /** v2.35.28 分流「条件外执行」覆盖值（MIN_VALUE=未启用，走下拉保存）。 */
    int dftTargetOverride = Integer.MIN_VALUE;
    /** v2.35.15 Excel 按钮（跨块传递）。 */
    android.widget.Button excelPickBtn, excelHistBtn;
    /** 多目标处理策略暂存：0=点第一个 1=点最后一个 2=点第 N 个 3=全部点击。 */
    Integer dlgMultiMode;
    /** 策略 2 的目标序号 N（1-based）。 */
    Integer dlgMultiNth;
    EditText cfgMultiNth;
    /** 策略 4（自选多个）的序号表暂存，如 "1,3,5"。 */
    String dlgMultiPick;
    EditText cfgMultiPick;
    /** 「多目标处理」选项文案，下标即策略值。 */
    static final String[] MULTI_MODES =
            {"第一个（默认）", "最后一个", "第 N 个", "全部命中", "自选多个"};
    /** 预处理滤镜暂存（v2.8.0）。 */
    Integer dlgFilterDenoise;
    Integer dlgFilterContrast;
    Boolean dlgFilterInvert;
    Integer dlgFilterThreshold;
    boolean dlgFilterMultiScale;
    Integer dlgFilterChannel;
    Integer dlgFilterBandLo;
    Integer dlgFilterBandHi;
    boolean dlgFilterEdge;
    String dlgFilterMask;
    /** v2.24.51 多模板组暂存：追加模板路径，逗号分隔。 */
    String dlgTplExtra;
    /** v2.24.51 本次截取是「追加」模式（否则=替换主模板）。 */
    boolean dlgTplAppendMode;
    /** v2.24.51 等待消失 / 命中随机偏移 暂存。 */
    boolean dlgWaitGone;
    boolean dlgRandOffset;
    /** v2.37.56 诊断显示暂存（true=显示，写回时取反存 imgQuiet）。 */
    boolean dlgShowDiag = true;
    /** v2.24.56 匹配算法（0=NCC 1=分块投票）与场景门控暂存。 */
    int dlgMatchMode;
    String dlgGatePkg;
    /** v2.24.64 多分辨率模板集暂存。 */
    boolean dlgTplScales;
    /** v2.24.66 OCR 暂存：多目标/只留字符/等待消失 + 置信度/按行输入框。 */
    int dlgOcrMulti;
    int dlgOcrKeep;
    boolean dlgOcrWaitGone;
    /** v2.24.74：等待变化 0=关 1=开；点击方式 0=点击 1=长按 2=双击；结果动作位掩码。 */
    int dlgOcrChange;
    int dlgOcrAct;
    int dlgOcrShare;
    /** v2.24.68 OCR 引擎暂存：0=本地 1=百度云。 */
    int dlgOcrEngine;
    EditText cfgOcrConf;
    EditText cfgOcrLineN;
    EditText cfgGatePkg;
    /** v2.24.51 相册选模板：代理 Activity 解码后静态传递的底图。 */
    public static Bitmap sAlbumPickBmp;
    EditText cfgFilterContrast;
    EditText cfgFilterThreshold;
    EditText cfgFilterBandLo;
    EditText cfgFilterBandHi;
    EditText cfgFilterMask;
    /** v2.24.74：区域变量名输入（OCR 区域变量化）。 */
    EditText cfgRegionVar;
    /** 滤镜快捷预设：滑块/输入对应的档位文案。 */
    static final String[] FILTER_DENOISE_MODES = {"关", "轻(3×3)", "强(5×5)"};

    /** 按暂存组装滤镜配置（供测试匹配与保存共用）。 */
    ImageFilter.Config dlgFilterConfig() {
        return new ImageFilter.Config(
                dlgFilterDenoise != null ? dlgFilterDenoise : 0,
                dlgFilterContrast != null ? dlgFilterContrast : 0,
                dlgFilterInvert != null && dlgFilterInvert,
                dlgFilterThreshold != null ? dlgFilterThreshold : -1,
                dlgFilterChannel != null ? dlgFilterChannel : 0,
                dlgFilterBandLo != null ? dlgFilterBandLo : -1,
                dlgFilterBandHi != null ? dlgFilterBandHi : -1,
                dlgFilterEdge,
                dlgFilterMask);
    }

    TextView panelTitle;
    View panelBack;
    View btnPanelSearch;
    EditText inputSearch;
    LinearLayout scriptListView;
    View pageList;
    View pageDetail;
    View pageLog;

    View runningSection;
    TextView runningTitle;
    TextView runningProgress;
    TextView btnRunningPause;

    LinearLayout editNodesList;

    LinearLayout queueListView;
    View queueSection;
    LinearLayout historyListView;
    /** 底部固定的「立即执行 + 添加节点」行，仅详情页显示。 */
    View detailBtnRow;

    // 变量查看页
    View pageVars;
    TextView varsStatus;
    LinearLayout varsListView;
    LinearLayout builtinVarsListView;
    /** 变量页自动刷新（运行中变量实时变化），离开页面/隐藏面板自动停。 */
    final Runnable varsRefresh = new Runnable() {
        @Override
        public void run() {
            if (panelRoot == null || panelMode != MODE_VARS) {
                return;
            }
            renderVarsPage();
            mainHandler.postDelayed(this, 1200);
        }
    };

    // 节点编辑状态
    Script editScript;

    // 添加节点弹窗：选择功能面板的选中项
    Action.ActionType pickedType;

    // 「选择菜单」「选择功能」「节点配置」「选择应用」共用独立弹窗窗口
    // （全屏半透明层，尺寸与主窗口解耦）
    FrameLayout addDialogRoot;
    private WindowManager.LayoutParams addDialogParams;
    // 应用选择弹窗的视图引用（复用独立弹窗窗口）
    LinearLayout appPickGrid;
    EditText appPickSearch;
    /** v2.24.57 选择目的：0=打开应用节点（写 text），1=图片识别场景门控（写 dlgGatePkg）。 */
    private int appPickTarget;

    // 任务列表数据缓存（搜索过滤用）
    private List<Script> loadedScripts = new ArrayList<>();

    // 应用选择器数据
    private final List<AppEntry> allApps = new ArrayList<>();
    private boolean appsLoaded;
    private boolean appsLoading;

    /** 应用选择器条目。 */
    private static class AppEntry {
        final String label;
        final String pkg;
        final android.graphics.drawable.Drawable icon;

        AppEntry(String label, String pkg, android.graphics.drawable.Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification("悬浮球已就绪，点此可恢复"));
        showBall();
        // 架构解耦 #4：不再实现 EngineState.Listener，改订事件总线
        // （Consumer 存字段，onDestroy 可精确退订）
        engineEventC = e -> onStateChanged(e.status, e.scriptId,
                e.actionIndex, e.totalActions);
        finishedEventC = e -> onScriptFinished(e.scriptId, e.completed);
        queueEventC = e -> onQueueChanged(e.queue);
        EventBus.subscribe(AppEvents.EngineStateChanged.class, engineEventC);
        EventBus.subscribe(AppEvents.ScriptFinished.class, finishedEventC);
        EventBus.subscribe(AppEvents.QueueChanged.class, queueEventC);
        EventBus.subscribe(AppEvents.ClickDot.class, clickDotC);
        EventBus.subscribe(AppEvents.ShowFrameInspect.class, showFrameInspectC);
        EventBus.subscribe(AppEvents.ImageDiag.class, imageDiagC);
        EventBus.subscribe(AppEvents.HideImageDiag.class, hideImageDiagC);
        EventBus.subscribe(AppEvents.HitMark.class, hitMarkC);
        EventBus.subscribe(AppEvents.HideFrameInspect.class, hideFrameInspectC);
        refreshPanelData();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification("悬浮球已就绪，点此可恢复"));
        if (intent != null && ACTION_RESTORE.equals(intent.getAction())) {
            exitStealth();
        }
        // v2.35.14 文件选择结果：路径写入节点并重建配置面板
        if (intent != null
                && "com.zdjl.auto.action.FILE_PICK_RESULT".equals(
                intent.getAction())) {
            String p = intent.getStringExtra("path");
            // 先恢复主面板（窗口后加的在上层，必须先面板后弹窗）
            if (pickerHidBall) {
                showBall();
                pickerHidBall = false;
            }
            unstashPanel();
            if (pickerHidOverlay) {
                if (configAction != null) {
                    if (p != null) {
                        configAction.setText(p);
                        recordExcelFile(p);
                    }
                    buildNodeConfigDialog();
                }
                pickerHidOverlay = false;
            }
            if (p != null) {
                toast("已选择：" + new java.io.File(p).getName());
            }
        }
        // v2.35.13 点击通知执行脚本：action=RUN_SCRIPT，extra script_name=脚本名
        if (intent != null
                && "com.zdjl.auto.action.RUN_SCRIPT".equals(
                intent.getAction())) {            String name = intent.getStringExtra("script_name");
            // v2.35.94 统一走 ScriptResolver（全等→前缀→唯一包含，歧义拒绝），
            // 替换旧 findScriptByName 的"第一个 contains 命中"——通知触发同样
            // 属外部调用，跑错脚本不可接受；模糊命中多个时明确告知而非猜一个。
            com.zdjl.auto.data.ScriptResolver.Result r =
                    com.zdjl.auto.data.ScriptResolver.resolve(this, 0, name);
            if (r.matched()) {
                ScriptEngine.get(this).enqueue(r.script);
                toast("已从通知启动脚本：" + name);
            } else {
                toastLong(r.reason != null ? r.reason
                        : ("未找到脚本：" + name));
            }
        }
        if (intent != null && ACTION_START_IMAGE_PICK.equals(intent.getAction())) {
            if (colorPickPending) {
                // 颜色取色触发授权，授权成功：直接回来进取色器
                colorPickPending = false;
                startColorPick();
            } else if (testAfterAuth) {
                // 测试匹配触发授权，授权成功：直接回来跑测试，不进框选模式
                testAfterAuth = false;
                startTestMatch(pendingTestPath, pendingTestTh, null, false);
            } else if (condRegionPickPending || regionPickPending) {
                // 区域框选触发授权，授权成功：回到区域框选模式
                condRegionPickPending = false;
                regionPickPending = false;
                startImagePick(MODE_PICK_REGION);
            } else {
                // 录屏授权已完成：进入图片模板框选（截屏需要一两帧时间，内部自会等待）
                startImagePick();
            }
        }
        if (intent != null && ACTION_ALBUM_PICK_RESULT.equals(intent.getAction())) {
            // v2.24.51 相册选图作底图：直接用所选图片进入框选层（模板模式）
            Bitmap album = sAlbumPickBmp;
            sAlbumPickBmp = null;
            if (album != null && configAction != null) {
                startAlbumPickLayer(album);
            } else {
                // 用户取消或无上下文：恢复面板与配置对话框
                unstashPanel();
                if (panelRoot != null && configAction != null) {
                    buildNodeConfigDialog();
                }
            }
        }
        if (intent != null && ACTION_COLOR_PICK_RESULT.equals(intent.getAction())) {
            // 取色页确认：回填色值并还原面板与配置对话框
            String hex = intent.getStringExtra("hex");
            if (hex != null && ColorFindEngine.parseColor(hex) >= 0) {
                if (condColorPickPending) {
                    // 本次取色是给「运行条件-出现颜色」用的
                    dlgCondText = hex;
                    condColorPickPending = false;
                    if (cdReopen) {
                        cdReopen = false;
                        cdText = hex;
                        openCondWindow();
                    }
                } else {
                    dlgColor = hex;
                }
            }
            unstashPanel();
            if (panelRoot != null && configAction != null) {
                buildNodeConfigDialog();
            }
        }
        if (intent != null && ACTION_IMAGE_PICK_CANCELLED.equals(intent.getAction())) {
            // 用户取消/拒绝录屏授权：把预收起的面板和预关掉的配置对话框还原回来
            testAfterAuth = false;
            colorPickPending = false;
            condRegionPickPending = false;
            regionPickPending = false;
            unstashPanel();
            if (panelRoot != null && configAction != null && imgPickRoot == null) {
                buildNodeConfigDialog();
            }
        }
        if (!ball.ballShown && !stealth) {
            showBall();
        }
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        EventBus.unsubscribe(AppEvents.EngineStateChanged.class, engineEventC);
        EventBus.unsubscribe(AppEvents.ScriptFinished.class, finishedEventC);
        EventBus.unsubscribe(AppEvents.QueueChanged.class, queueEventC);
        EventBus.unsubscribe(AppEvents.ClickDot.class, clickDotC);
        EventBus.unsubscribe(AppEvents.ShowFrameInspect.class, showFrameInspectC);
        EventBus.unsubscribe(AppEvents.ImageDiag.class, imageDiagC);
        EventBus.unsubscribe(AppEvents.HideImageDiag.class, hideImageDiagC);
        EventBus.unsubscribe(AppEvents.HitMark.class, hitMarkC);
        EventBus.unsubscribe(AppEvents.HideFrameInspect.class, hideFrameInspectC);
        if (mainHandler != null) {
            mainHandler.removeCallbacks(ball.ballRefreshTask);
        }
        hidePanel();
        hideBall();
        hideImageDiag();
        removeColorTestOverlay();
        sInstance = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------ 对外入口

    /** 确保服务已启动（Activity 里调用）。 */
    public static void ensureStarted(Context context) {
        Intent intent = new Intent(context, FloatingService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    /** 按用户偏好决定是否启动（App 启动时调用）。 */
    public static void ensureStartedIfEnabled(Context context) {
        if (Prefs.of(context, Prefs.FLOATING)
                .getBoolean(PREF_FLOATING_ENABLED, false)) {
            ensureStarted(context);
        }
    }

    // ------------------------------------------------------------ 通知

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "悬浮球任务管理器", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("常驻通知，用于承载悬浮球与免打扰恢复");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text) {
        Intent restore = new Intent(this, FloatingService.class);
        restore.setAction(ACTION_RESTORE);
        PendingIntent restorePi = PendingIntent.getService(this, 0, restore,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(this, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_menu_manage)
                        .setContentTitle("自动精灵 · 悬浮球")
                        .setContentText(text)
                        .setOngoing(true)
                        .setContentIntent(restorePi)
                        .addAction(0, "恢复悬浮球", restorePi);
        return builder.build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(text));
        }
    }


    // v2.35.94 架构#1：输入模板迁至 FloatingInputTpl
    void showInputTemplates() { inputTpl.showInputTemplates(); }
    void applyTemplate(int method, int src, int fm,
            int append, int enter, String dur, String text) {
        inputTpl.applyTemplate(method, src, fm, append, enter, dur, text);
    }




    // v2.35.94 架构#1：帮助对话框簇迁至 FloatingHelp，以下为一行委托
    TextView makeHelpBtnRow() { return help.makeHelpBtnRow(); }
    TextView makeHelpIconBtn() { return help.makeHelpIconBtn(); } // v2.37.50 顶栏「?」图标按钮
    void openHelpForCurrent() { help.openHelpForCurrent(); } // v2.37.50 帮助路由
    void showHelpDialog(String title, String text) { help.showHelpDialog(title, text); }
    void showShellClickHelp() { help.showShellClickHelp(); }
    void showMultiClickHelp() { help.showMultiClickHelp(); }
    void showVarHelp() { help.showVarHelp(); }
    void showClickHelp() { help.showClickHelp(); }
    void showInputHelp() { help.showInputHelp(); }
    String joinHelpText() { return help.joinHelpText(); }
    void showNodeHelp(Action.ActionType t) { help.showNodeHelp(t); }

    // v2.35.94 架构#1：悬浮球簇迁至 FloatingBall（含其视图状态字段）
    void showBall() { ball.show(); }
    void hideBall() { ball.hide(); }
    void updateBall() { ball.updateBall(); }
    void refreshBallNow() { ball.refreshNow(); }
    // v2.35.94 架构#1：拖拽/贴边迁至 FloatingDrag
    void setupDrag(View root, WindowManager.LayoutParams params,
            Runnable onClick, boolean snap) {
        FloatingDrag.setup(this, root, params, onClick, snap);
    }
    int statusBarPad() { return FloatingDrag.statusBarPad(); }
    void snapToEdge(View root, WindowManager.LayoutParams params) {
        FloatingDrag.snapToEdge(this, root, params);
    }


    /**
     * v2.28.4 输入配置显隐联动：剪贴板模式隐藏内容相关配置
     * （输入文字/内容来源/逐字符间隔——内容来自剪贴板，粘贴一次性完成）。
     */
    void refreshInputVis() {
        // v2.28.5：各行创建时机不同，逐一判空逐行处理（不再整体跳出）
        boolean clip = dlgInputMethod == 2;
        boolean fileCh = dlgInputMethod == 3;
        boolean listMode = dlgInputSrc == 1 || dlgInputSrc == 2;
        if (inRowRef != null) {
            inRowRef.setVisibility(clip ? View.GONE : View.VISIBLE);
            // v2.29.8 文件模式：标题改「文件路径」，提示语同步切换
            if (inRowRef.getChildCount() > 0
                    && inRowRef.getChildAt(0) instanceof TextView) {
                ((TextView) inRowRef.getChildAt(0)).setText(
                        fileCh ? "文件路径" : "输入文字");
            }
            if (cfgText != null) {
                cfgText.setHint(fileCh
                        ? "文件的完整路径；支持 {{变量}}；点「浏览」选择"
                        : "要输入的文字内容；支持 {{变量}} 与多行");
            }
        }
        if (srcRowRef != null) {
            srcRowRef.setVisibility(clip || fileCh
                    ? View.GONE : View.VISIBLE);
        }
        if (spRowRef != null) {
            spRowRef.setVisibility(clip || fileCh
                    ? View.GONE : View.VISIBLE);
        }
        if (browseRef != null) {
            browseRef.setVisibility(fileCh
                    ? View.VISIBLE : View.GONE);
        }
        if (fReadRowRef != null) {
            fReadRowRef.setVisibility(fileCh
                    ? View.VISIBLE : View.GONE);
        }
        if (fnRowRef != null) {
            // v2.29.7 行号整行仅在「文件 + 指定」时显示
            fnRowRef.setVisibility(fileCh && dlgFileRead == 4
                    ? View.VISIBLE : View.GONE);
        }
        if (ffRowRef != null) {
            // v2.30.2 行过滤：文件与列表模式显示
            ffRowRef.setVisibility(!clip && (fileCh || listMode)
                    ? View.VISIBLE : View.GONE);
        }
        if (listRowRef != null) {
            listRowRef.setVisibility(!clip && !fileCh && listMode
                    ? View.VISIBLE : View.GONE);
        }
        if (addRowRef != null) {
            addRowRef.setVisibility(!clip && !fileCh && listMode
                    ? View.VISIBLE : View.GONE);
        }
    }

    /** v2.28.1 刷新列表编辑区条目（每条：文字 + 改 + 删）。 */
    void renderInputList() {
        if (dlgListContainer == null) {
            return;
        }
        dlgListContainer.removeAllViews();
        if (dlgInputList == null || dlgInputList.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无条目，在下方「添加文字」后点「添加」");
            empty.setTextSize(12);
            empty.setTextColor(0xFF9AA3AF);
            empty.setPadding(dp(4), dp(6), 0, dp(6));
            dlgListContainer.addView(empty);
            return;
        }
        for (int i = 0; i < dlgInputList.size(); i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = new TextView(this);
            t.setText((i + 1) + ". " + dlgInputList.get(i));
            t.setTextSize(12);
            t.setTextColor(0xFF333333);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(t, new LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f));
            TextView edit = new TextView(this);
            edit.setText("改");
            edit.setTextSize(12);
            edit.setTextColor(0xFF3D6BFB);
            edit.setPadding(dp(10), dp(6), dp(10), dp(6));
            edit.setOnClickListener(v -> editInputListItem(idx));
            row.addView(edit);
            TextView del = new TextView(this);
            del.setText("删");
            del.setTextSize(12);
            del.setTextColor(0xFFD32F2F);
            del.setPadding(dp(10), dp(6), dp(4), dp(6));
            del.setOnClickListener(v -> {
                dlgInputList.remove(idx);
                renderInputList();
            });
            row.addView(del);
            dlgListContainer.addView(row);
        }
        // v2.28.2 动态增删行后面板窗口高度需要重新计算
        updatePanelHeight();
    }

    /** v2.28.1 编辑列表条目（弹窗改文字）。 */
    private void editInputListItem(final int idx) {
        if (dlgInputList == null || idx < 0
                || idx >= dlgInputList.size()) {
            return;
        }
        final android.widget.EditText et = makeTextEdit(
                dlgInputList.get(idx));
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this)
                .setTitle("修改条目")
                .setView(et)
                .setPositiveButton("确定", (d2, w) -> {
                    String t = et.getText().toString().trim();
                    if (!t.isEmpty()) {
                        dlgInputList.set(idx, t);
                        renderInputList();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        showOverlayDialog(d);
    }

    /** v2.28.1 拆多行（列表编辑用）。迁至 FloatingBrowser。 */

    // v2.35.94 架构#1：文件浏览器/输入历史迁至 FloatingBrowser
    java.util.List<String> splitLinesStr(String s0) { return browser.splitLinesStr(s0); }
    void showFileBrowser() { browser.showFileBrowser(); }
    void saveRecentInput(String t) { browser.saveRecentInput(t); }
    void showInputHistory() { browser.showInputHistory(); }



    // ------------------------------------------------------------ 拖拽工具



    /** 通用拖拽处理：拖动超阈值移动窗口；松手按 snap 决定是否贴边；未拖动则执行 click。 */
    @SuppressLint("ClickableViewAccessibility")

    // ------------------------------------------------------------ 悬浮球


    // ------------------------------------------------------------ 面板：显示与页面切换

    /** 测试匹配续跑暂存：未授权时点测试先弹授权窗，授权成功后自动回来执行。 */
    boolean testAfterAuth;
    String pendingTestPath;
    int pendingTestTh;


    // v2.35.94 架构#1：面板簇迁至 FloatingPanel
    void togglePanel() { panel.togglePanel(); }
    void showPanel() { panel.showPanel(); }
    void hidePanel() { panel.hidePanel(); }
    void stashPanel() { panel.stashPanel(); }
    void unstashPanel() { panel.unstashPanel(); }
    void switchMode(int a0) { panel.switchMode(a0); }
    void applyMode() { panel.applyMode(); }
    void updatePanelHeight() { panel.updatePanelHeight(); }
    void setupResize(View a0) { panel.setupResize(a0); }
    void savePanelSize() { panel.savePanelSize(); }
    void setPanelFocusable(boolean a0) { panel.setPanelFocusable(a0); }
    void hideKeyboard() { panel.hideKeyboard(); }

    // ------------------------------------------------------------ 节点参数配置对话框

    /** 点击节点行：弹出「xx 配置」对话框（面板内覆盖层），可改参数后确定写回。 */
    void openNodeConfig(Action a, int index) {
        if (panelRoot == null || a == null) {
            return;
        }
        configAction = a;
        configIndex = index;
        dlgX1 = null;
        dlgY1 = null;
        dlgX2 = null;
        dlgY2 = null;
        coordsInputMode = false;
        resetNodeDlgState(a);
        // v2.24.38：每次打开重置为默认分组（仅「执行」展开）
        nodeGrpOpen = new boolean[]{false, false, true};
        // v2.24.60：图片识别面板默认分组（触发展开、参数收起）
        imgGrpOpen = new boolean[]{true, false};
        // v2.24.62：滤镜子页复位
        dlgSubPageFilter = false;
        filterGrpOpen = new boolean[]{true, true};
        buildNodeConfigDialog();
    }

    /** 重置控件识别类暂存：默认取节点当前值（编辑已有节点时预填）。 */

    /** 构建节点配置对话框（独立窗口，主参数视图或坐标输入视图，按 coordsInputMode）。 */

    /** v2.25.6 两按钮选中态（覆盖/追加等）。 */
    void applyTwoButtons(TextView[] btns, int selected) {
        for (int i = 0; i < btns.length; i++) {
            TextView b = btns[i];
            if (b == null) {
                continue;
            }
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            if (i == selected) {
                bg.setColor(0xFF3D6BFB);
                b.setTextColor(0xFFFFFFFF);
                b.setTypeface(null, android.graphics.Typeface.BOLD);
            } else {
                bg.setColor(0xFFEEF1F6);
                b.setTextColor(0xFF333333);
                b.setTypeface(null, android.graphics.Typeface.NORMAL);
            }
            b.setBackground(bg);
        }
    }

    /** v2.25.5 Shell 执行方式三按钮选中态。 */
    void applyShellModeButtons(TextView[] btns, int selected) {
        for (int i = 0; i < btns.length; i++) {
            TextView b = btns[i];
            if (b == null) {
                continue;
            }
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            if (i == selected) {
                bg.setColor(0xFF3D6BFB);
                b.setTextColor(0xFFFFFFFF);
                b.setTypeface(null, android.graphics.Typeface.BOLD);
            } else {
                bg.setColor(0xFFEEF1F6);
                b.setTextColor(0xFF333333);
                b.setTypeface(null, android.graphics.Typeface.NORMAL);
            }
            b.setBackground(bg);
        }
    }

    /** v2.25.2 Shizuku 连接状态文案（Shell 命令配置用）。 */
    String shizukuStatusText() {
        try {
            if (!rikka.shizuku.Shizuku.pingBinder()) {
                return "Shizuku 状态：未运行（需在 Shizuku App 启动服务）";
            }
            if (rikka.shizuku.Shizuku.checkSelfPermission()
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return "Shizuku 状态：已运行 · 未授权（到「我的」页点击授权）";
            }
            return "Shizuku 状态：已连接，可执行 adb 级命令";
        } catch (Throwable t) {
            return "Shizuku 状态：未安装（moe.shizuku.privileged.api）";
        }
    }

    /** 按节点类型填充参数编辑区。 */
    void fillConfigParams(Action a) {
        configFill.fillConfigParams(a);
    }
    void buildCondScript(LinearLayout card) {
        nodeCfg.buildCondScript(card);
    }
    void buildCondRegex(LinearLayout card) {
        nodeCfg.buildCondRegex(card);
    }
    void buildCondContains(LinearLayout card) {
        nodeCfg.buildCondContains(card);
    }
    void applyFindColorParams(Action a) {
        nodeCfg.applyFindColorParams(a);
    }
    void applyOcrFindParams(Action a) {
        nodeCfg.applyOcrFindParams(a);
    }
    void applyOcrParams(Action a) {
        nodeCfg.applyOcrParams(a);
    }
    void applyFindImageParams(Action a) {
        nodeCfg.applyFindImageParams(a);
    }
    void applyFindNodeParams(Action a) {
        nodeCfg.applyFindNodeParams(a);
    }
    void applyMultiClickParams(Action a) {
        nodeCfg.applyMultiClickParams(a);
    }
    void buildCondEditor(LinearLayout card) {
        nodeCfg.buildCondEditor(card);
    }
    void confirmNodeConfig() {
        nodeCfg.confirmNodeConfig();
    }
    void showImageFilterChooser() {
        nodeCfg.showImageFilterChooser();
    }
    void testNodeMatch() {
        nodeCfg.testNodeMatch();
    }
    void buildNodeConfigDialog() {
        nodeCfg.buildNodeConfigDialog();
    }
    void resetNodeDlgState(Action a) {
        nodeCfg.resetNodeDlgState(a);
    }
    void startCoordinatePick(Action.ActionType type) {
        pick.startCoordinatePick(type);
    }
    void showNodeLocDialog() {
        menus.showNodeLocDialog();
    }
    void showNodeMenu(Action a, int idx) {
        menus.showNodeMenu(a, idx);
    }
    void renderEditNodes() {
        menus.renderEditNodes();
    }
    void showTypePickerDialog() {
        menus.showTypePickerDialog();
    }
    void showAddMenuDialog() {
        menus.showAddMenuDialog();
    }
    void showComboManager() {
        menus.showComboManager();
    }
    void showVarDetail(String name, String value) {
        ediag.showVarDetail(name, value);
    }
    void showPreWaitEditor(Action a) {
        ediag.showPreWaitEditor(a);
    }
    void showVarInsertPicker() {
        ediag.showVarInsertPicker();
    }
    void showImageActionChooser() {
        ediag.showImageActionChooser();
    }
    void showPickAnalysis() {
        pick.showPickAnalysis();
    }
    void showPickHitMenu() {
        pick.showPickHitMenu();
    }
    void showPickStrategy() {
        pick.showPickStrategy();
    }
    void startNodePick() {
        pick.startNodePick();
    }



    // v2.35.94 架构#1：坐标/取点/多点/链行编辑迁至 FloatingPtRows
    java.util.ArrayList<FloatingPtRows.McFinger> mcFingers = new java.util.ArrayList<>();
    Integer dlgMcStagger;
    EditText cfgMcGroups;
    EditText cfgMcGroupGap;
    EditText cfgMcPress;
    EditText cfgMcPressMax;

    void showCondChooser() { ptEditor.showCondChooser(); }
    View makeCoordButtonRow(String a0, int a1, int a2, int a3) { return ptEditor.makeCoordButtonRow(a0, a1, a2, a3); }
    String syncPtsText() { return ptEditor.syncPtsText(); }
    void addMcRow(int a0, int a1, int a2, int a3, boolean a4) { ptEditor.addMcRow(a0, a1, a2, a3, a4); }
    void buildMcRows(String a0) { ptEditor.buildMcRows(a0); }
    void buildPtRows(String a0) { ptEditor.buildPtRows(a0); }
    void addPtRow(int a0, int a1) { ptEditor.addPtRow(a0, a1); }
    static int[] parseRangeTxt(String a0) { return FloatingPtRows.parseRangeTxt(a0); }
    void buildChainRows() { ptEditor.buildChainRows(); }
    void fillChainRows(String a0) { ptEditor.fillChainRows(a0); }
    void fillChainRowsFromPts(java.util.ArrayList<int[]> a0, java.util.ArrayList<String[]> a1) { ptEditor.fillChainRowsFromPts(a0, a1); }
    String chainToJson() { return ptEditor.chainToJson(); }
    void addToClickSingle(View a0) { ptEditor.addToClickSingle(a0); }
    void updateTapBoxVis() { ptEditor.updateTapBoxVis(); }
    void updateClickModeVis() { ptEditor.updateClickModeVis(); }
    View makePickBtnRow(String a0, int a1, String a2) { return ptEditor.makePickBtnRow(a0, a1, a2); }
    Spinner makeSpinner(String[] a0, int a1) { return ptEditor.makeSpinner(a0, a1); }
    Spinner makeTargetSpinner(int a0) { return ptEditor.makeTargetSpinner(a0); }
    void showCoordChooser(int a0) { ptEditor.showCoordChooser(a0); }

    /** 识别区域选择菜单（控件识别）：全屏匹配 / 使用拾取到的控件区域。 */
    /** v2.23.0：选择第几个元素的显示文案。 */
    static String idxLabel(int n) {
        switch (n) {
            case -1:
                return "最后一个";
            case -2:
                return "随机一个";
            default:
                return "第" + Math.max(1, n) + "个";
        }
    }

    /** v2.23.0：选择第几个元素菜单。 */
    void showIndexChooser() {
        cfgMenuMode = true;
        if (cfgCondRowView != null) {
            cfgCondRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgListenRowView != null) {
            cfgListenRowView.setVisibility(LinearLayout.GONE);
        }
        cfgParamBox.removeAllViews();
        cfgParamBox.addView(makeHintText("选择第几个元素（按查找顺序）"));
        int[][] opts = {{1}, {-1}, {-2}};
        for (int[] o : opts) {
            final int n = o[0];
            TextView row = makeMenuRow(idxLabel(n));
            row.setOnClickListener(v -> {
                dlgNodeIndex = n;
                buildNodeConfigDialog();
            });
            cfgParamBox.addView(row);
        }
        // 自定义输入第几个
        TextView custom = makeMenuRow("自定义第几个…");
        custom.setOnClickListener(v -> showNumberInputDialog(
                "第几个元素", "输入正整数，如 2", n2 -> {
                    dlgNodeIndex = n2;
                    closeAddDialog();
                    buildNodeConfigDialog();
                }));
        cfgParamBox.addView(custom);
    }

    /** v2.23.1：按当前配置立即测试一次控件查找（与运行侧同逻辑，含区域回退）。 */

    /** v2.24.0：测试命中的控件框 + 序号标注，显示 3 秒（绿=将选中的）。 */
    void showMatchPreview(java.util.List<android.graphics.Rect> boxes,
                                  int hiIdx) {
        removeRegionPreview();
        removeMatchPreview();
        float dens = getResources().getDisplayMetrics().density;
        FrameLayout root = new FrameLayout(this);
        android.view.View v = new android.view.View(this) {
            private final android.graphics.Paint stroke =
                    new android.graphics.Paint();
            private final android.graphics.Paint hiStroke =
                    new android.graphics.Paint();
            private final android.graphics.Paint txt =
                    new android.graphics.Paint();
            {
                stroke.setColor(0xFFFFB300);
                stroke.setStyle(android.graphics.Paint.Style.STROKE);
                stroke.setStrokeWidth(3 * dens);
                hiStroke.setColor(0xFF3DDC84);
                hiStroke.setStyle(android.graphics.Paint.Style.STROKE);
                hiStroke.setStrokeWidth(4 * dens);
                txt.setColor(0xFF3DDC84);
                txt.setTextSize(16 * dens);
                txt.setFakeBoldText(true);
                txt.setShadowLayer(4, 1, 1, 0xFF000000);
            }

            @Override
            protected void onDraw(android.graphics.Canvas c) {
                for (int i = 0; i < boxes.size(); i++) {
                    android.graphics.Rect r = boxes.get(i);
                    c.drawRect(r, i == hiIdx ? hiStroke : stroke);
                    c.drawText(String.valueOf(i + 1), r.left + 4 * dens,
                            r.top - 4 * dens < 20 * dens
                                    ? r.top + 18 * dens : r.top - 4 * dens,
                            txt);
                }
            }
        };
        root.addView(v, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int[] real = getRealScreenSize();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                real[0], real[1], type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            ? WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                            : WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        windowManager.addView(root, lp);
        matchPreviewRoot = root;
        mainHandler.postDelayed(this::removeMatchPreview, 5000);
    }

    /** 收起测试命中预览层。 */
    private void removeMatchPreview() {
        if (matchPreviewRoot != null) {
            try {
                windowManager.removeView(matchPreviewRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            matchPreviewRoot = null;
        }
    }

    /** v2.23.1：在屏幕上画出识别区域 3 秒（期间隐藏面板，结束自动恢复）。 */
    private void showRegionPreview(int[] r) {
        if (r == null || r.length != 4) {
            toast("当前为全屏检索，无需预览");
            return;
        }
        removeRegionPreview();
        // 预览期间隐藏配置窗口与主面板，避免遮挡目标区域
        removeNodeConfigOverlayOnly();
        stashPanel();
        mainHandler.postDelayed(() -> {
            unstashPanel();
            buildNodeConfigDialog();
        }, 3200);
        final android.graphics.Rect rect =
                new android.graphics.Rect(r[0], r[1], r[2], r[3]);
        float dens = getResources().getDisplayMetrics().density;
        FrameLayout root = new FrameLayout(this);
        android.view.View v = new android.view.View(this) {
            private final android.graphics.Paint stroke =
                    new android.graphics.Paint();
            {
                stroke.setColor(0xFFFFB300);
                stroke.setStyle(android.graphics.Paint.Style.STROKE);
                stroke.setStrokeWidth(4 * dens);
            }

            @Override
            protected void onDraw(android.graphics.Canvas c) {
                c.drawRect(rect, stroke);
            }
        };
        root.addView(v, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int[] real = getRealScreenSize();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                real[0], real[1], type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            ? WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                            : WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        windowManager.addView(root, lp);
        regionPreviewRoot = root;
        mainHandler.postDelayed(this::removeRegionPreview, 3000);
    }

    /** 收起识别区域预览层。 */
    private void removeRegionPreview() {
        if (regionPreviewRoot != null) {
            try {
                windowManager.removeView(regionPreviewRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            regionPreviewRoot = null;
        }
    }

    void showRegionChooser() {
        cfgMenuMode = true;
        if (cfgCondRowView != null) {
            cfgCondRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgListenRowView != null) {
            cfgListenRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgParamBox == null || configAction == null) {
            return;
        }
        cfgParamBox.removeAllViews();
        cfgParamBox.addView(makeHintText("选择识别区域"));
        TextView prev = makeMenuRow("预览当前区域（1.5秒）");
        prev.setOnClickListener(v -> showRegionPreview(activeRegion()));
        cfgParamBox.addView(prev);
        TextView full = makeMenuRow("全屏匹配");
        full.setOnClickListener(v -> {
            dlgRegionFull = true;
            buildNodeConfigDialog();
        });
        cfgParamBox.addView(full);
        // v2.22.0：控件区域与自定义框选区域分开存储，菜单里切换生效项
        TextView ctrl = makeMenuRow(dlgRegion != null
                ? "控件区域 (" + dlgRegion[0] + "," + dlgRegion[1] + "-"
                + dlgRegion[2] + "," + dlgRegion[3] + ")"
                : "控件区域（需先选取控件）");
        if (dlgRegion != null) {
            ctrl.setOnClickListener(v -> {
                dlgRegionSrc = 0;
                dlgRegionFull = false;
                buildNodeConfigDialog();
            });
        } else {
            ctrl.setAlpha(0.4f);
        }
        cfgParamBox.addView(ctrl);
        TextView frameSel = makeMenuRow(dlgFrameRegion != null
                ? "自定义框选区域 (" + dlgFrameRegion[0] + ","
                + dlgFrameRegion[1] + "-" + dlgFrameRegion[2] + ","
                + dlgFrameRegion[3] + ")"
                : "自定义框选区域（未框选）");
        if (dlgFrameRegion != null) {
            frameSel.setOnClickListener(v -> {
                dlgRegionSrc = 1;
                dlgRegionFull = false;
                buildNodeConfigDialog();
            });
        } else {
            frameSel.setAlpha(0.4f);
        }
        cfgParamBox.addView(frameSel);
        // 全屏拖拽画矩形（无需拾取控件）
        TextView frame = makeMenuRow(dlgFrameRegion != null
                ? "重新框选自定义区域"
                : "自定义框选区域");
        frame.setOnClickListener(v -> startRegionFramePick());
        cfgParamBox.addView(frame);
    }

    /** 自定义区域框选层根视图（v2.21.0）。 */
    private FrameLayout regionFrameRoot;

    /** 全屏拖拽框选识别区域：确认后写回 dlgRegion 并返回配置面板。 */
    private void startRegionFramePick() {
        if (regionFrameRoot != null) {
            return;
        }
        closeAddDialog();
        stashPanel();

        final float dens = getResources().getDisplayMetrics().density;
        final Rect sel = new Rect();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x33000000);

        final android.view.View frameView = new View(this) {
            private final android.graphics.Paint fill =
                    new android.graphics.Paint();
            private final android.graphics.Paint stroke =
                    new android.graphics.Paint();
            {
                fill.setColor(0x33FFB300);
                stroke.setColor(0xFFFFB300);
                stroke.setStyle(android.graphics.Paint.Style.STROKE);
                stroke.setStrokeWidth(3 * dens);
            }

            @Override
            protected void onDraw(android.graphics.Canvas c) {
                if (!sel.isEmpty()) {
                    c.drawRect(sel, fill);
                    c.drawRect(sel, stroke);
                }
            }
        };
        root.addView(frameView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), getStatusBarHeight() + dp(8), dp(8), dp(8));
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xE6222A2E);
        bar.setBackground(barBg);
        TextView tip = new TextView(this);
        tip.setText("单指拖动，框选识别区域");
        tip.setTextColor(0xFFFFFFFF);
        tip.setTextSize(13);
        bar.addView(tip, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextColor(0xFFE57373);
        cancel.setTextSize(13);
        cancel.setPadding(dp(14), dp(8), dp(8), dp(8));
        cancel.setOnClickListener(v -> {
            removeRegionFramePick();
            unstashPanel();
            buildNodeConfigDialog();
        });
        bar.addView(cancel);
        TextView ok = new TextView(this);
        ok.setText("确认");
        ok.setTextColor(0xFF3DDC84);
        ok.setTextSize(13);
        ok.setPadding(dp(14), dp(8), dp(8), dp(8));
        ok.setOnClickListener(v -> {
            if (sel.isEmpty() || sel.width() < 10 || sel.height() < 10) {
                toast("请先拖动框选一个区域");
                return;
            }
            dlgFrameRegion = new int[]{sel.left, sel.top,
                    sel.right, sel.bottom};
            dlgRegionSrc = 1;
            dlgRegionFull = false;
            removeRegionFramePick();
            unstashPanel();
            buildNodeConfigDialog();
        });
        bar.addView(ok);
        root.addView(bar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        final float[] anchor = new float[2];
        root.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    anchor[0] = ev.getRawX();
                    anchor[1] = ev.getRawY();
                    sel.set((int) anchor[0], (int) anchor[1],
                            (int) anchor[0], (int) anchor[1]);
                    frameView.invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    float x = ev.getRawX();
                    float y = ev.getRawY();
                    sel.set((int) Math.min(anchor[0], x),
                            (int) Math.min(anchor[1], y),
                            (int) Math.max(anchor[0], x),
                            (int) Math.max(anchor[1], y));
                    frameView.invalidate();
                    return true;
                default:
                    return true;
            }
        });

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int[] real = getRealScreenSize();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                real[0], real[1], type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            ? WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                            : WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        windowManager.addView(root, lp);
        regionFrameRoot = root;
    }

    /** 收起自定义区域框选层。 */
    private void removeRegionFramePick() {
        if (regionFrameRoot != null) {
            try {
                windowManager.removeView(regionFrameRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            regionFrameRoot = null;
        }
    }

    /** 「匹配成功后执行」选择菜单（控件识别）。 */
    void showNodeActionChooser() {
        cfgMenuMode = true;
        if (cfgCondRowView != null) {
            cfgCondRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgListenRowView != null) {
            cfgListenRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgParamBox == null || configAction == null) {
            return;
        }
        cfgParamBox.removeAllViews();
        cfgParamBox.addView(makeHintText(
                "选择匹配成功后执行，点击立即生效（长按用手势点击+按压时长实现）。"));
        int current = dlgNodeAction != null ? dlgNodeAction : 0;

        // v2.24.41：分组 + 副标题 + 直选生效；「跳转下一个节点」为默认行为挪到最后
        String[][][] groups = {
                {{"点击元素", "先 ACTION_CLICK 失败退手势，支持点击方式"},
                        {"点击后跳节点", "先点击，成功后跳到指定步骤"},
                        {"点击后跳任务", "先点击，成功后启动目标任务"}},
                {{"文本给变量", "控件文本存入指定变量"},
                        {"坐标给变量", "控件中心坐标（x,y）存入变量"},
                        {"区域坐标给变量", "识别区域四角（x1,y1,x2,y2）存入变量"},
                        {"复制到剪贴板", "复制控件的文本内容"},
                        {"控件信息给变量", "把控件 ID/描述/类名存入变量"}},
                {{"跳转节点", "匹配成功后直接跳到指定步骤"},
                        {"跳转任务", "停止当前脚本，启动目标任务"},
                        {"结束任务", "立即停止整个脚本"},
                        {"跳转下一个节点", "顺序继续（默认行为）"}}
        };
        for (String[][] g : groups) {
            cfgParamBox.addView(makeMenuSection(g[0][0].startsWith("点击")
                    ? "点击类" : g[0][0].startsWith("文本") ? "取值类" : "流程类"));
            for (String[] opt : g) {
                // 找回动作下标（NODE_ACTIONS 内标题匹配）
                int idx = -1;
                for (int i = 0; i < Action.NODE_ACTIONS.length; i++) {
                    if (Action.NODE_ACTIONS[i].equals(opt[0])) {
                        idx = i;
                        break;
                    }
                }
                if (idx < 0) {
                    continue;
                }
                final int fi = idx;
                LinearLayout row = makeMenuSubRow(opt[0], opt[1]);
                if (idx == current) {
                    markMenuSelected(row);
                }
                row.setOnClickListener(v -> {
                    dlgNodeAction = fi;
                    cfgMenuMode = false;
                    if (cfgCondRowView != null) {
                        cfgCondRowView.setVisibility(LinearLayout.VISIBLE);
                    }
                    if (cfgListenRowView != null) {
                        cfgListenRowView.setVisibility(LinearLayout.VISIBLE);
                    }
                    buildNodeConfigDialog();
                });
                cfgParamBox.addView(row);
            }
        }
    }

    /** 「匹配成功后执行」选择菜单（图片识别）。 */

    /** 「预处理滤镜」选择菜单（图片识别）：各滤镜开关与参数。 */



    /** v2.24.55：把涂抹矩形换算回模板坐标写入 dlgFilterMask。 */
    void applyMaskResult(java.util.List<android.graphics.RectF> rects,
                                 float kk) {
        StringBuilder sb = new StringBuilder();
        for (android.graphics.RectF rf : rects) {
            int x = Math.max(0, Math.round(rf.left / kk));
            int y = Math.max(0, Math.round(rf.top / kk));
            int w = Math.max(0, Math.round(rf.width() / kk));
            int h = Math.max(0, Math.round(rf.height() / kk));
            if (w > 0 && h > 0) {
                if (sb.length() > 0) {
                    sb.append(';');
                }
                sb.append(x).append(',').append(y).append(',')
                        .append(w).append(',').append(h);
            }
        }
        dlgFilterMask = sb.length() > 0 ? sb.toString() : null;
    }

    /** v2.24.54 模板放大预览：大图 + 路径信息，点外部关闭。 */
    void showTemplateZoom(Bitmap bmp, String path) {
        if (bmp == null || bmp.isRecycled()) {
            return;
        }
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = dp(14);
        box.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(0xFFFFFFFF);
        box.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("模板预览  " + (path.contains("tpl_")
                ? path.substring(path.lastIndexOf("tpl_")) : path));
        title.setTextColor(0xFF333333);
        title.setTextSize(12);
        title.setMaxLines(2);
        box.addView(title);

        // 大图：等比放大至屏宽 80%（不超过原图 3 倍，避免糊成马赛克还占屏）
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = Math.min((int) (dm.widthPixels * 0.8), bmp.getWidth() * 3);
        int h = Math.round(w * bmp.getHeight() / (float) bmp.getWidth());
        if (h > dm.heightPixels * 0.6) {
            h = (int) (dm.heightPixels * 0.6);
            w = Math.round(h * bmp.getWidth() / (float) bmp.getHeight());
        }
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setBackgroundColor(0xFFEEEEEE);
        box.addView(iv, new android.widget.LinearLayout.LayoutParams(w, h));

        TextView hint = new TextView(this);
        hint.setText(bmp.getWidth() + "×" + bmp.getHeight()
                + "  点「关闭」返回");
        hint.setTextColor(0xFF888888);
        hint.setTextSize(11);
        hint.setPadding(0, dp(6), 0, 0);
        box.addView(hint);

        // v2.24.55 修复：Service 上下文不能 showAtLocation(无 token view)，
        // 统一走 OVERLAY 窗口类型的系统对话框
        showOverlayDialog(new android.app.AlertDialog.Builder(this)
                .setView(box)
                .setPositiveButton("关闭", null)
                .create());
    }

    /** v2.24.51：Service 上下文弹系统对话框必须显式设 OVERLAY 窗口类型。 */
    void showOverlayDialog(android.app.AlertDialog dlg) {
        try {
            android.view.Window w = dlg.getWindow();
            if (w != null) {
                w.setType(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE);
            }
            dlg.show();
        } catch (Exception e) {
            toast("弹窗显示失败：" + e.getMessage());
        }
    }

    /** 涂抹遮挡弹窗（关闭用）。 */
    android.app.AlertDialog dlgFilterMaskDialog;

    /** 开关按钮（蓝底=开，灰底=关）。 */
    TextView makeToggleBtn(boolean on, String onText, String offText) {
        TextView btn = new TextView(this);
        btn.setText(on ? onText : offText);
        btn.setTextColor(on ? 0xFFFFFFFF : 0xDE000000);
        btn.setTextSize(12);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(20), dp(7), dp(20), dp(7));
        btn.setBackground(on ? roundBg(0xFF3D6BFB) : boxBg());
        return btn;
    }

    /**
     * 滤镜效果预览：加载当前模板，按暂存滤镜配置处理后显示灰度图。
     * 切换任一滤镜立即重建子页，预览随之刷新。模板缺失/读失败返回 null。
     */
    View makeFilterPreview() {
        String p = dlgTplPath != null && !dlgTplPath.trim().isEmpty()
                ? dlgTplPath.trim()
                : (configAction != null && configAction.getText() != null
                        ? configAction.getText().trim() : "");
        if (p.isEmpty()) {
            return null;
        }
        android.graphics.Bitmap tpl = TemplateStore.load(this, p);
        if (tpl == null) {
            return null;
        }
        // 应用滤镜生成灰度像素
        int w = tpl.getWidth();
        int h = tpl.getHeight();
        int[] gray = ImageFilter.grayOf(tpl, 0, 0, w, h, dlgFilterConfig());
        int[] colors = new int[gray.length];
        for (int i = 0; i < gray.length; i++) {
            int g = gray[i];
            colors[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
        }
        android.graphics.Bitmap out =
                android.graphics.Bitmap.createBitmap(colors, w, h,
                        android.graphics.Bitmap.Config.ARGB_8888);
        tpl.recycle();
        // 预览限宽：超宽按屏宽缩放（保持比例）
        int maxW = getResources().getDisplayMetrics().widthPixels - dp(32);
        if (w > maxW && maxW > 0) {
            android.graphics.Bitmap scaled = android.graphics.Bitmap
                    .createScaledBitmap(out, maxW,
                            Math.max(1, h * maxW / w), true);
            if (scaled != out) {
                out.recycle();
            }
            out = scaled;
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(boxBg());
        box.setPadding(dp(10), dp(10), dp(10), dp(10));

        ImageView iv = new ImageView(this);
        iv.setImageBitmap(out);
        box.addView(iv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView cap = new TextView(this);
        cap.setText("模板滤镜后效果（"
                + (dlgFilterConfig().active()
                        ? dlgFilterConfig().toString() : "无滤镜") + "）");
        cap.setTextColor(0x8A000000);
        cap.setTextSize(11);
        cap.setGravity(Gravity.CENTER);
        cap.setPadding(0, dp(6), 0, 0);
        box.addView(cap);
        return box;
    }

    /** 「条件限制区域」选择菜单：全屏 / 屏幕框选（出现图片/颜色/控件）。 */
    private void showCondRegionChooser() {
        cfgMenuMode = true;
        if (cfgCondRowView != null) {
            cfgCondRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgListenRowView != null) {
            cfgListenRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgParamBox == null || configAction == null) {
            return;
        }
        cfgParamBox.removeAllViews();
        cfgParamBox.addView(makeHintText("限制条件查找的区域。不设置则为全屏查找"));
        TextView full = makeMenuRow("全屏查找");
        full.setOnClickListener(v -> {
            dlgCondRegion = null;
            buildNodeConfigDialog();
        });
        cfgParamBox.addView(full);
        TextView custom = makeMenuRow(dlgCondRegion != null
                ? "自定义区域 (" + dlgCondRegion[0] + "," + dlgCondRegion[1]
                + "-" + dlgCondRegion[2] + "," + dlgCondRegion[3]
                + ")，重新框选"
                : "自定义区域（屏幕框选）");
        custom.setOnClickListener(v -> {
            condRegionPickPending = true;
            runCaptureFlow(
                    () -> startImagePick(MODE_PICK_REGION),
                    () -> {
                        try {
                            android.content.Intent it =
                                    new android.content.Intent(
                                            FloatingService.this,
                                            com.zdjl.auto.ui
                                                    .PickImageProxyActivity.class);
                            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                            startActivity(it);
                        } catch (Exception ex) {
                            condRegionPickPending = false;
                            toast("无法打开录屏授权页面");
                        }
                    });
        });
        cfgParamBox.addView(custom);
    }

    /** 解析 "x1,y1,x2,y2" 区域字符串，非法返回 null。 */
    static int[] parseRegionStr(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        try {
            String[] p = s.trim().split("[,，]");
            if (p.length != 4) {
                return null;
            }
            int[] r = new int[4];
            for (int i = 0; i < 4; i++) {
                r[i] = Integer.parseInt(p[i].trim());
            }
            return (r[2] > r[0] && r[3] > r[1]) ? r : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 「多目标处理」选择菜单（图片识别：识别到多个相同图片时怎么处理）。 */
    void showMultiTargetChooser() {
        cfgMenuMode = true;
        if (cfgCondRowView != null) {
            cfgCondRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgListenRowView != null) {
            cfgListenRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgParamBox == null || configAction == null) {
            return;
        }
        cfgParamBox.removeAllViews();
        cfgParamBox.addView(makeHintText("选择多目标处理（识别到多个相同图片时）"));
        int current = dlgMultiMode != null ? dlgMultiMode : 0;
        for (int i = 0; i < MULTI_MODES.length; i++) {
            final int idx = i;
            TextView row = makeMenuRow(MULTI_MODES[i]);
            if (idx == current) {
                row.setTextColor(0xFF3D6BFB);
            }
            row.setOnClickListener(v -> {
                dlgMultiMode = idx;
                buildNodeConfigDialog();
            });
            cfgParamBox.addView(row);
        }
    }

    /** 「匹配区域」选择菜单（图片识别）：全屏匹配 / 屏幕框选区域。 */
    void showImageRegionChooser() {
        cfgMenuMode = true;
        if (cfgCondRowView != null) {
            cfgCondRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgListenRowView != null) {
            cfgListenRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgParamBox == null || configAction == null) {
            return;
        }
        cfgParamBox.removeAllViews();
        cfgParamBox.addView(makeHintText("选择匹配区域"));
        TextView full = makeMenuRow("全屏匹配");
        full.setOnClickListener(v -> {
            dlgRegionFull = true;
            dlgRegion = null;
            buildNodeConfigDialog();
        });
        cfgParamBox.addView(full);
        TextView custom = makeMenuRow(dlgRegion != null
                ? "自定义区域 (" + dlgRegion[0] + "," + dlgRegion[1] + "-"
                + dlgRegion[2] + "," + dlgRegion[3] + ")，重新框选"
                : "自定义区域（屏幕框选）");
        custom.setOnClickListener(v -> {
            regionPickPending = true;
            runCaptureFlow(
                    () -> startImagePick(MODE_PICK_REGION),
                    () -> {
                        try {
                            android.content.Intent it = new android.content.Intent(
                                    FloatingService.this,
                                    com.zdjl.auto.ui.PickImageProxyActivity.class);
                            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                            startActivity(it);
                        } catch (Exception ex) {
                            regionPickPending = false;
                            toast("无法打开录屏授权页面");
                        }
                    });
        });
        cfgParamBox.addView(custom);
    }

    // ------------------------------------------------------------ 控件拾取（FIND_NODE）

    /** 控件拾取层根视图与自绘红框层。 */
    View nodePickRoot;
    NodeRectOverlay nodePickOverlay;
    TextView nodePickDiag;
    android.graphics.Rect nodePickHitRect;
    /** 拾取确认菜单当前选中的候选控件（v2.17.0 照官方确认菜单）。 */
    android.view.accessibility.AccessibilityNodeInfo pickSelNode;
    /** v2.24.9：确认菜单打开期间冻结拾取层框线（菜单窗口抢焦点后
     * MIUI 会藏非焦点窗口子树，实时刷新会把红/橙/淡框清空）。 */
    boolean pickFramesFrozen;
    /** v2.24.13：被忽略的控件框（拾取层不再绘制这些框）。 */
    final java.util.List<android.graphics.Rect> pickIgnoreRects =
            new ArrayList<>();
    /** 布局分析高亮区域（null=普通红框模式）。 */
    private java.util.List<android.graphics.Rect> pickAnalysisRects;
    /** 当前布局分析模式（0=关闭）。 */
    int pickAnalysisMode = 0;
    /** 布局分析实时计数 [全部, 可点击, 叶子, 可输入]（拾取层刷新循环更新）。 */
    int[] pickAnalysisCounts = new int[11];
    /** 布局分析快照（v2.18.5）：打开分析面板那一刻冻结的页面控件，分析期间不重读。 */
    java.util.List<ZdjlAccessibilityService.NodeSnap> pickSnapshot;
    /** 布局分析高亮颜色（照官方按模式区分）。 */
    private int pickAnalysisColor = 0xFF26C6DA;

    /** 全屏自绘拾取层：红框标出有特征的控件，点选命中后画绿框。 */
    class NodeRectOverlay extends View {
        private final List<android.util.Pair<android.graphics.Rect, String>> labelled =
                new ArrayList<>();
        /** v2.24.7：可点击但无文字控件的补充框（橙色细线，画在红框下面）。 */
        private final List<android.graphics.Rect> actionable = new ArrayList<>();
        /** v2.24.8：全量淡框（树里所有非空节点，展示无障碍可见边界）。 */
        private final List<android.graphics.Rect> faint = new ArrayList<>();
        /** v2.24.8：全量淡框画笔（白色半透明细线）。 */
        private final android.graphics.Paint faintPaint = new android.graphics.Paint();
        private final android.graphics.Paint paint = new android.graphics.Paint();
        private final android.graphics.Paint rootPaint = new android.graphics.Paint();
        private final android.graphics.Paint hitPaint = new android.graphics.Paint();
        private final android.graphics.Paint analysisPaint = new android.graphics.Paint();
        /** v2.24.7：无文字可点击控件补框画笔（橙色细线）。 */
        private final android.graphics.Paint hintPaint = new android.graphics.Paint();
        private android.graphics.Rect rootBounds;
        private int emptyTurns = 0;
        private boolean emptyNotified = false;

        /** 周期刷新：重拉带标签的控件框 + 更新诊断行。 */
        private final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                ZdjlAccessibilityService s = ZdjlAccessibilityService.get();
                if (nodePickDiag != null) {
                    String base = s == null
                            ? "诊断:无障碍服务未连接"
                            : "诊断 " + s.pickDiag();
                    // 拾取层窗口的实际显示区域：若不是 (0,0) 起整屏尺寸，
                    // 说明窗口被系统栏挤压，红框会整体偏移
                    int[] loc = new int[2];
                    getLocationOnScreen(loc);
                    base += " 层:(" + loc[0] + "," + loc[1] + ")"
                            + getWidth() + "x" + getHeight();
                    nodePickDiag.setText(base);
                }
                // v2.24.9：确认菜单/子面板打开期间冻结框线——菜单窗口抢焦点
                // 后 MIUI 藏非焦点窗口子树，此时重读树会把框全部清空
                if (!pickFramesFrozen) {
                    List<android.util.Pair<android.graphics.Rect, String>> fresh =
                            s == null ? null : s.labelledNodeRects();
                    labelled.clear();
                    if (fresh != null) {
                        labelled.addAll(fresh);
                    }
                // v2.24.7：补充「可点击但无文字」控件的框（面积≤45%屏，
                // 且不包含任何带标签框，避免父子重复）
                actionable.clear();
                if (fresh != null) {
                    int[] real = getRealScreenSize();
                    int maxArea = (int) ((long) real[0] * real[1] * 45 / 100);
                    List<android.graphics.Rect> lrs = new ArrayList<>();
                    for (android.util.Pair<android.graphics.Rect, String> p
                            : labelled) {
                        lrs.add(p.first);
                    }
                    try {
                        actionable.addAll(s.actionableNodeRects(lrs, maxArea));
                    } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
                }
                // v2.24.8：全量淡框（树里一切非空节点，去掉与红/橙框重复的）
                faint.clear();
                try {
                    List<android.graphics.Rect> all = s.allNodeRectsMulti();
                    for (android.graphics.Rect ar : all) {
                        boolean dup = false;
                        for (android.util.Pair<android.graphics.Rect, String> p
                                : labelled) {
                            if (p.first.equals(ar)) {
                                dup = true;
                                break;
                            }
                        }
                        if (!dup) {
                            for (android.graphics.Rect ac : actionable) {
                                if (ac.equals(ar)) {
                                    dup = true;
                                    break;
                                }
                            }
                        }
                        if (!dup) {
                            faint.add(ar);
                        }
                    }
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
                } // end !pickFramesFrozen
                if (labelled.isEmpty()) {
                    if (++emptyTurns == 5 && !emptyNotified) {
                        emptyNotified = true;
                        toast("未读取到屏幕控件，请把顶部诊断行内容反馈给我们");
                    }
                } else {
                    emptyTurns = 0;
                }
                rootBounds = s == null ? null : s.pickRootBounds();
                // v2.18.5：分析期间用快照生成高亮，冻结不再读树
                if (pickAnalysisMode > 0 && pickSnapshot != null && s != null) {
                    android.util.Pair<java.util.List<android.graphics.Rect>, int[]> scan =
                            s.analysisScanFrom(pickSnapshot, pickAnalysisMode);
                    pickAnalysisRects = scan.first;
                    if (scan.second != null && scan.second.length == 11) {
                        pickAnalysisCounts = scan.second;
                    }
                } else if (pickAnalysisMode > 0 && s != null) {
                    // 无快照兜底：实时扫描
                    android.util.Pair<java.util.List<android.graphics.Rect>, int[]> scan =
                            s.analysisScan(pickAnalysisMode);
                    pickAnalysisRects = scan.first;
                    if (scan.second != null && scan.second.length == 11) {
                        pickAnalysisCounts = scan.second;
                    }
                }
                invalidate();
                postDelayed(this, 400);
            }
        };

        NodeRectOverlay() {
            super(FloatingService.this);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setAntiAlias(true);
            paint.setColor(0xFFE53935);
            rootPaint.setStyle(android.graphics.Paint.Style.STROKE);
            rootPaint.setStrokeWidth(dp(2));
            rootPaint.setAntiAlias(true);
            rootPaint.setColor(0xFF26C6DA);
        hitPaint.setStyle(android.graphics.Paint.Style.STROKE);
        hitPaint.setStrokeWidth(dp(3));
        hitPaint.setAntiAlias(true);
        hitPaint.setColor(0xFF3DDC84);
        analysisPaint.setStyle(android.graphics.Paint.Style.STROKE);
        analysisPaint.setStrokeWidth(dp(2));
        analysisPaint.setAntiAlias(true);
        analysisPaint.setColor(0xFFFFB300);
        hintPaint.setStyle(android.graphics.Paint.Style.STROKE);
        hintPaint.setStrokeWidth(dp(1));
        hintPaint.setAntiAlias(true);
        hintPaint.setColor(0x99FFB300);
        faintPaint.setStyle(android.graphics.Paint.Style.STROKE);
        faintPaint.setStrokeWidth(dp(1));
        faintPaint.setAntiAlias(true);
        faintPaint.setColor(0x55FFFFFF);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            refresh.run();
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(refresh);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            // 青色框 = 当前选中窗口根节点的范围，用来核对画框坐标系是否正确
            if (rootBounds != null && !pickIgnoreRects.contains(rootBounds)) {
                canvas.drawRect(rootBounds, rootPaint);
            }
            // 黄色/彩色框 = 布局分析高亮（按模式配色），此时隐藏红框
            if (pickAnalysisRects != null) {
                analysisPaint.setColor(pickAnalysisColor);
                for (android.graphics.Rect ar : pickAnalysisRects) {
                    canvas.drawRect(ar, analysisPaint);
                }
            } else {
                // 白色淡框 = 无障碍树里所有节点（无特征过滤，最底层参考线）
                for (android.graphics.Rect fr : faint) {
                    if (!pickIgnoreRects.contains(fr)) {
                        canvas.drawRect(fr, faintPaint);
                    }
                }
                // 橙色细框 = 可点击但无文字的控件（补充，画在红框下层）
                for (android.graphics.Rect ar : actionable) {
                    if (!pickIgnoreRects.contains(ar)) {
                        canvas.drawRect(ar, hintPaint);
                    }
                }
                // 红框 = 有特征的控件
                for (android.util.Pair<android.graphics.Rect, String> p : labelled) {
                    if (!pickIgnoreRects.contains(p.first)) {
                        canvas.drawRect(p.first, paint);
                    }
                }
            }
            // 绿色框 = 点选命中的控件（已含校准偏移），供用户确认
            if (nodePickHitRect != null) {
                canvas.drawRect(nodePickHitRect, hitPaint);
            }
        }
    }

    /** 控件拾取：点选式——直接点击目标控件，按命中节点回填识别特征与区域。 */
    @SuppressLint("ClickableViewAccessibility")

    /** 控件拾取的一次点击（点选式）：点击点反查最具体控件 → 提取特征与区域 → 回填配置对话框。 */
    void onNodePickTouched(int x, int y) {
        // v2.18.1：拾取链路任何异常只提示不崩溃（菜单/树读取受 ROM 差异影响大）
        try {
            if (nodePickOverlay == null) {
                return;
            }
            ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
            if (service == null) {
                toast("无障碍服务未连接");
                return;
            }
            // 拾取层已强制全屏（v2.0.9），View 画布坐标 = 屏幕坐标 = 树坐标，直接命中
            android.view.accessibility.AccessibilityNodeInfo node = service.nodeAtPoint(x, y);
            if (node == null) {
                toast("该位置没有可识别的控件");
                return;
            }
            android.graphics.Rect r = new android.graphics.Rect();
            node.getBoundsInScreen(r);
            CharSequence t = node.getText();
            CharSequence d = node.getContentDescription();
            // 特征搜索三步：
            // ① 向上爬祖先——点在图标本体（ImageView 无文本）上时，取带应用名的父级；
            // ② 向下搜子树——点在容器上时，抓容器内带文字的图标/控件；
            // ③ 类名兜底。
            android.view.accessibility.AccessibilityNodeInfo featureNode = node;
            while (featureNode != null && isEmptyCs(t) && isEmptyCs(d)) {
                featureNode = featureNode.getParent();
                if (featureNode != null) {
                    t = featureNode.getText();
                    d = featureNode.getContentDescription();
                }
            }
            if (isEmptyCs(t) && isEmptyCs(d)) {
                android.view.accessibility.AccessibilityNodeInfo sub =
                        service.findLabelledDescendant(node);
                if (sub != null) {
                    featureNode = sub;
                    t = sub.getText();
                    d = sub.getContentDescription();
                }
            }
            if (!isEmptyCs(t) || !isEmptyCs(d)) {
                if (featureNode != null) {
                    featureNode.getBoundsInScreen(r);
                }
            }
            // v2.24.14：命中的控件已被忽略时，向上找最近一个未忽略的祖先
            int guardIg = 0;
            while (pickIgnoreRects.contains(r) && guardIg++ < 10) {
                node = node == null ? null : node.getParent();
                if (node == null) {
                    break;
                }
                android.graphics.Rect pr = new android.graphics.Rect();
                node.getBoundsInScreen(pr);
                if (pr.isEmpty()) {
                    break;
                }
                r = pr;
            }
            if (node == null || pickIgnoreRects.contains(r)) {
                toast("该控件已被忽略，请点选其他控件");
                return;
            }
            // 绿框显示命中的控件（全屏后画布坐标 = 屏幕坐标）
            nodePickHitRect = new android.graphics.Rect(r);
            nodePickOverlay.invalidate();
            // v2.17.0 照官方：点选后弹确认菜单（节点摘要/节点候选/布局分析/确认/取消）
            pickSelNode = node;
            capturePickFeatures(node);
            showPickHitMenu();
        } catch (Exception e) {
            toast("拾取异常：" + e);
        }
    }

    // v2.18.10：命中瞬间冻结的节点特征（MIUI 上节点对象稍后重读常返回 null，
    // 策略卡/确认回填一律用这份冻结值，不再依赖 pickSelNode 的时效性）
    String pickFeatText;
    String pickFeatDesc;
    String pickFeatId;
    String pickFeatClass;
    String pickFeatPkg;
    int pickFeatDepth;
    /** v2.24.17：命中瞬间冻结的控件路径（根到目标的类名简单名链）。 */
    String pickFeatPath;
    /** v2.24.20：子文本锚（自身无文字时冻结的子孙文字）；冻结宽/高。 */
    private String pickFeatSubText;
    private int pickFeatW;
    private int pickFeatH;
    /** v2.24.17：对话框暂存——控件路径（确定时写回节点）。 */
    String dlgNodePath;
    /** v2.24.20：对话框暂存——子文本锚/尺寸/仅应用窗口。 */
    String dlgNodeSubText;
    Integer dlgSW;
    Integer dlgSH;
    Integer dlgAppWin;
    /** v2.24.27：节点点击方式（0自动 1直接 2手势 3双击），null=用 action 现值。 */
    Integer dlgClickMode;
    final android.graphics.Rect pickFeatRect = new android.graphics.Rect();

    /** 命中瞬间冻结节点全部特征：文字（含祖先/子树标签）、描述、ID、类名、包名、深度、区域。 */
    private void capturePickFeatures(android.view.accessibility.AccessibilityNodeInfo node) {
        pickFeatText = null;
        pickFeatDesc = null;
        pickFeatId = null;
        pickFeatClass = null;
        pickFeatPkg = null;
        pickFeatDepth = 0;
        pickFeatRect.setEmpty();
        if (node == null) {
            return;
        }
        try {
            node.getBoundsInScreen(pickFeatRect);
            CharSequence cn = node.getClassName();
            if (cn != null && cn.length() > 0) {
                pickFeatClass = cn.toString();
            }
            CharSequence vid = node.getViewIdResourceName();
            if (vid != null && vid.length() > 0) {
                pickFeatId = vid.toString();
            }
            CharSequence pk = node.getPackageName();
            if (pk != null && pk.length() > 0) {
                pickFeatPkg = pk.toString();
            }
            CharSequence t = node.getText();
            CharSequence d = node.getContentDescription();
            pickFeatW = pickFeatRect.width();
            pickFeatH = pickFeatRect.height();
            boolean ownText = !isEmptyCs(t) || !isEmptyCs(d);
            // 特征搜索两步：向上爬祖先取带文字的父级；向下搜带文字子控件
            android.view.accessibility.AccessibilityNodeInfo featureNode = node;
            while (featureNode != null && isEmptyCs(t) && isEmptyCs(d)) {
                featureNode = featureNode.getParent();
                if (featureNode != null) {
                    t = featureNode.getText();
                    d = featureNode.getContentDescription();
                }
            }
            if (isEmptyCs(t) && isEmptyCs(d)) {
                ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
                android.view.accessibility.AccessibilityNodeInfo sub =
                        svc == null ? null : svc.findLabelledDescendant(node);
                if (sub != null) {
                    t = sub.getText();
                    d = sub.getContentDescription();
                }
            }
            if (!isEmptyCs(t)) {
                pickFeatText = t.toString();
            }
            if (!isEmptyCs(d)) {
                pickFeatDesc = d.toString();
            }
            // v2.24.20：自身无文字、文字来自子孙时，冻结为子文本锚
            pickFeatSubText = !ownText && pickFeatText != null
                    ? pickFeatText : null;
            pickFeatDepth = nodeDepthOf(node);
            pickFeatPath = nodePathOf(node);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
    }

    /** v2.24.17：计算根到目标的类名简单名链（"A/B/C"，爬链失败返回 null）。 */
    private static String nodePathOf(android.view.accessibility
                                             .AccessibilityNodeInfo n) {
        if (n == null) {
            return null;
        }
        try {
            java.util.ArrayDeque<String> chain = new java.util.ArrayDeque<>();
            android.view.accessibility.AccessibilityNodeInfo cur = n;
            int g = 0;
            while (cur != null && g++ < 60) {
                CharSequence c = cur.getClassName();
                String cs = c == null ? "?" : c.toString();
                int dot = cs.lastIndexOf('.');
                chain.push(dot >= 0 && dot < cs.length() - 1
                        ? cs.substring(dot + 1) : cs);
                cur = cur.getParent();
            }
            StringBuilder sb = new StringBuilder();
            for (String s : chain) {
                if (sb.length() > 0) {
                    sb.append('/');
                }
                sb.append(s);
            }
            return sb.length() > 0 ? sb.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** v2.24.17：把当前文本转成宽松正则——数字变 \\d+，特殊字符转义。 */
    static String textToLooseRegex(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        boolean lastDigit = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '0' && ch <= '9') {
                if (!lastDigit) {
                    sb.append("\\d+");
                    lastDigit = true;
                }
                continue;
            }
            lastDigit = false;
            if ("\\.[]{}()*+-?^$|".indexOf(ch) >= 0) {
                sb.append('\\');
            }
            sb.append(ch);
        }
        return sb.toString();
    }

    /** 确认拾取：按当前选中候选控件提取全部特征并回填配置对话框。 */
    void applyPickSelection() {
        // v2.18.10：一律使用命中瞬间冻结的特征（重读失效节点会得到空特征）
        if (pickSelNode == null && pickFeatRect.isEmpty()) {
            finishNodePick();
            return;
        }
        dlgMatchType = 0;
        dlgMatchValue = pickFeatText == null ? "" : pickFeatText;
        dlgNodeDesc = pickFeatDesc;
        dlgNodeId = pickFeatId;
        dlgNodeClass = pickFeatClass;
        dlgNodePkg = pickFeatPkg;
        dlgNodeDepth = pickFeatDepth;
        dlgNodePath = pickFeatPath;
        dlgNodeSubText = pickFeatSubText;
        dlgSW = pickFeatW;
        dlgSH = pickFeatH;
        // 区域记录命中时的屏幕坐标（与执行侧 findNodes 同一坐标系，自洽）
        dlgRegion = new int[]{pickFeatRect.left, pickFeatRect.top,
                pickFeatRect.right, pickFeatRect.bottom};
        dlgRegionFull = false;
        finishNodePick();
    }

    /** v2.24.21：从配置窗口进入策略窗口时为真，套用后回配置窗口而非结束拾取。 */
    boolean strategyFromConfig = false;

    /** 策略套用完成后的统一出口：配置流程回配置窗口，拾取流程结束拾取。 */
    private void strategyApplyDone() {
        closeAddDialog();
        if (strategyFromConfig) {
            strategyFromConfig = false;
            buildNodeConfigDialog();
        } else {
            finishNodePick();
        }
    }

    /** 选择器策略（v2.18.9）：按拾取节点特征生成可选定位策略，点选即写回配置。 */

    /** v2.24.18：应用一张策略卡（回填 dlg 暂存并结束拾取）。 */
    void applyStrategySt(String[] st) {
        try {
            dlgMatchType = Integer.parseInt(st[2]);
            dlgMatchValue = st[3];
            dlgNodeId = st[4];
            dlgNodeClass = st[5];
            dlgNodeDesc = st[6];
            dlgNodeDepth = Integer.parseInt(st[7]);
            dlgNodePkg = st.length > 8 && st[8] != null
                    && !st[8].isEmpty() ? st[8] : null;
            dlgNodePath = st.length > 9 && st[9] != null
                    && !st[9].isEmpty() ? st[9] : null;
            if (!pickFeatRect.isEmpty()) {
                dlgRegion = new int[]{pickFeatRect.left, pickFeatRect.top,
                        pickFeatRect.right, pickFeatRect.bottom};
                dlgRegionFull = false;
            }
            strategyApplyDone();
        } catch (Exception ex) {
            toast("策略应用失败：" + ex.getMessage());
        }
    }

    /** v2.24.18：读取已保存的自定义策略组合（[name, mask] 对）。 */
    java.util.List<Object[]> loadCustomStrategies() {
        java.util.List<Object[]> out = new ArrayList<>();
        try {
            android.content.SharedPreferences sp = Prefs.of(this, Prefs.PICK);
            String raw = sp.getString("custom_strategies", "");
            if (raw != null && !raw.isEmpty()) {
                org.json.JSONArray arr = new org.json.JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject o = arr.getJSONObject(i);
                    out.add(new Object[]{o.getString("name"), o.getInt("mask")});
                }
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        return out;
    }

    /** v2.24.18：持久化自定义策略组合列表。 */
    void saveCustomStrategies(java.util.List<Object[]> combos) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (Object[] c : combos) {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("name", (String) c[0]);
                o.put("mask", (Integer) c[1]);
                arr.put(o);
            }
            Prefs.of(this, Prefs.PICK)
                    .edit()
                    .putString("custom_strategies", arr.toString())
                    .apply();
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
    }

    /** v2.24.20：特征位定义（兼容 v2.24.18 的 0-6 位）。 */
    private static final int CMB_TEXT = 1, CMB_ID = 2, CMB_CLS = 4,
            CMB_DESC = 8, CMB_PKG = 16, CMB_DEP = 32, CMB_PATH = 64,
            CMB_SUB = 128, CMB_CLICK = 256, CMB_SIZE = 512,
            CMB_IDX = 1024, CMB_APPWIN = 2048, CMB_REGEX = 4096;

    /** v2.24.20：组合预览（显示会套用的特征，缺的标注跳过）。 */
    String comboPreview(int mask) {
        String text = pickFeatText == null ? "" : pickFeatText;
        StringBuilder pv = new StringBuilder();
        java.util.List<String> missing = new ArrayList<>();
        if ((mask & CMB_TEXT) != 0) {
            if (!text.isEmpty()) {
                pv.append("文字=").append(cut10(text)).append(" · ");
            } else {
                missing.add("文本");
            }
        }
        if ((mask & CMB_REGEX) != 0) {
            if (textToLooseRegex(text) != null) {
                pv.append("正则 · ");
            } else {
                missing.add("正则");
            }
        }
        if ((mask & CMB_ID) != 0) {
            if (pickFeatId != null) {
                pv.append("ID · ");
            } else {
                missing.add("ID");
            }
        }
        if ((mask & CMB_CLS) != 0) {
            if (pickFeatClass != null) {
                pv.append("类名 · ");
            } else {
                missing.add("类名");
            }
        }
        if ((mask & CMB_DESC) != 0) {
            if (pickFeatDesc != null) {
                pv.append("描述 · ");
            } else {
                missing.add("描述");
            }
        }
        if ((mask & CMB_PKG) != 0) {
            if (pickFeatPkg != null) {
                pv.append("包名 · ");
            } else {
                missing.add("包名");
            }
        }
        if ((mask & CMB_DEP) != 0) {
            pv.append("深度 · ");
        }
        if ((mask & CMB_PATH) != 0) {
            if (pickFeatPath != null) {
                pv.append("路径 · ");
            } else {
                missing.add("路径");
            }
        }
        if ((mask & CMB_SUB) != 0) {
            if (pickFeatSubText != null) {
                pv.append("子文本=").append(cut10(pickFeatSubText))
                        .append(" · ");
            } else {
                missing.add("子文本");
            }
        }
        if ((mask & CMB_CLICK) != 0) {
            pv.append("可点击 · ");
        }
        if ((mask & CMB_SIZE) != 0) {
            if (pickFeatW > 0) {
                pv.append("尺寸 · ");
            } else {
                missing.add("尺寸");
            }
        }
        if ((mask & CMB_IDX) != 0) {
            pv.append("第1个 · ");
        }
        if ((mask & CMB_APPWIN) != 0) {
            pv.append("应用窗口 · ");
        }
        if (!missing.isEmpty()) {
            pv.append("缺").append(missing).append("已跳过");
        }
        String out = pv.length() > 3
                ? pv.substring(0, pv.length() - 3) : "（空组合）";
        return out;
    }

    /** v2.24.20：应用自定义组合到当前冻结特征并结束拾取。 */
    void applyComboStrategy(String name, int mask) {
        String text = pickFeatText == null ? "" : pickFeatText;
        boolean bT = (mask & CMB_TEXT) != 0 && !text.isEmpty();
        boolean bR = (mask & CMB_REGEX) != 0
                && textToLooseRegex(text) != null;
        boolean bI = (mask & CMB_ID) != 0 && pickFeatId != null;
        boolean bC = (mask & CMB_CLS) != 0 && pickFeatClass != null;
        boolean bD = (mask & CMB_DESC) != 0 && pickFeatDesc != null;
        boolean bP = (mask & CMB_PKG) != 0 && pickFeatPkg != null;
        boolean bDep = (mask & CMB_DEP) != 0;
        boolean bPath = (mask & CMB_PATH) != 0 && pickFeatPath != null;
        boolean bSub = (mask & CMB_SUB) != 0 && pickFeatSubText != null;
        boolean bClick = (mask & CMB_CLICK) != 0;
        boolean bSize = (mask & CMB_SIZE) != 0 && pickFeatW > 0;
        boolean bIdx = (mask & CMB_IDX) != 0;
        boolean bWin = (mask & CMB_APPWIN) != 0;
        if (!bT && !bR && !bI && !bC && !bD && !bP && !bDep && !bPath
                && !bSub && !bClick && !bSize && !bIdx && !bWin) {
            toast("该组合的特征当前控件都不具备");
            return;
        }
        if (bR) {
            // 正则优先于精确文本（同一组合都勾时用正则）
            dlgMatchType = 5;
            dlgMatchValue = textToLooseRegex(text);
        } else if (bT) {
            dlgMatchType = 0;
            dlgMatchValue = text;
        } else if (bD) {
            dlgMatchType = 2;
            dlgMatchValue = pickFeatDesc;
        } else if (bI) {
            dlgMatchType = 3;
            dlgMatchValue = pickFeatId;
        } else {
            dlgMatchType = 0;
            dlgMatchValue = "";
        }
        dlgNodeId = bI ? pickFeatId : null;
        dlgNodeClass = bC ? pickFeatClass : null;
        dlgNodeDesc = bD ? pickFeatDesc : null;
        dlgNodePkg = bP ? pickFeatPkg : null;
        dlgNodeDepth = bDep ? pickFeatDepth : null;
        dlgNodePath = bPath ? pickFeatPath : null;
        dlgNodeSubText = bSub ? pickFeatSubText : null;
        dlgClickOnly = bClick ? 1 : null;
        dlgSW = bSize ? pickFeatW : null;
        dlgSH = bSize ? pickFeatH : null;
        dlgAppWin = bWin ? 1 : null;
        dlgNodeIndex = bIdx ? 1 : null;
        if (!pickFeatRect.isEmpty()) {
            dlgRegion = new int[]{pickFeatRect.left, pickFeatRect.top,
                    pickFeatRect.right, pickFeatRect.bottom};
            dlgRegionFull = false;
        }
        strategyApplyDone();
    }

    /** v2.24.20：管理已保存组合（重命名/删除）。 */


    /** v2.24.18：深色提示文字。 */
    TextView makeHintTextDark(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFF78909C);
        tv.setTextSize(10.5f);
        tv.setPadding(dp(4), dp(6), dp(4), dp(4));
        return tv;
    }

    /** 摘要值截断 10 字符。 */
    static String cut10(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 10 ? s : s.substring(0, 10) + "…";
    }

    /** 深色行背景。 */
    GradientDrawable darkRowBg() {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(8));
        g.setColor(0xFF2A2F36);
        return g;
    }

    /** 拾取节点摘要文本：类名/ID/文字/描述/深度/可点击/包名。 */
    private String pickNodeSummary(android.view.accessibility.AccessibilityNodeInfo n) {
        if (n == null) {
            return "未选中控件";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("类名: ").append(n.getClassName());
        CharSequence vid = n.getViewIdResourceName();
        if (vid != null && vid.length() > 0) {
            sb.append("\nID: ").append(vid);
        }
        CharSequence t = n.getText();
        if (t != null && t.length() > 0) {
            sb.append("\n文字: ").append(t);
        }
        CharSequence d = n.getContentDescription();
        if (d != null && d.length() > 0) {
            sb.append("\n描述: ").append(d);
        }
        sb.append("\n深度: ").append(nodeDepthOf(n))
                .append("  可点击: ").append(n.isClickable())
                .append("  包名: ").append(n.getPackageName());
        return sb.toString();
    }

    /** 拾取确认菜单（v2.18.0 照官方）：右下角深色小菜单 + 彩点行。 */

    /** 节点摘要小卡（确认菜单「节点摘要」点开）。 */
    void showPickNodeInfo() {
        FrameLayout root = ensureAddDialogWindow();
        if (root == null) {
            return;
        }
        root.removeAllViews();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0xF21F2428);
        card.setBackground(bg);
        card.setClickable(true);

        LinearLayout ttlRow = new LinearLayout(this);
        ttlRow.setOrientation(LinearLayout.HORIZONTAL);
        ttlRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView ttl = new TextView(this);
        ttl.setText("节点摘要");
        ttl.setTextColor(0xFFECEFF1);
        ttl.setTextSize(14);
        ttl.setTypeface(null, android.graphics.Typeface.BOLD);
        ttlRow.addView(ttl, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView back = new TextView(this);
        back.setText("返回");
        back.setTextColor(0xFF4FC3F7);
        back.setTextSize(12);
        back.setPadding(dp(10), dp(4), 0, dp(4));
        back.setOnClickListener(v -> showPickHitMenu());
        ttlRow.addView(back);
        card.addView(ttlRow);

        TextView info = new TextView(this);
        info.setText(pickNodeSummary(pickSelNode));
        info.setTextColor(0xFFB0BEC5);
        info.setTextSize(11.5f);
        info.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable infoBg = new GradientDrawable();
        infoBg.setCornerRadius(dp(10));
        infoBg.setColor(0xFF262B31);
        info.setBackground(infoBg);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = dp(10);
        card.addView(info, infoLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        root.addView(card, cardLp);
    }

    /** 节点候选列表：从命中最具体控件沿父链逐级列出，点击切换选中。 */
    void showPickCandidates() {
        FrameLayout root = ensureAddDialogWindow();
        if (root == null) {
            return;
        }
        root.removeAllViews();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0xF21F2428);
        card.setBackground(bg);
        card.setClickable(true);

        LinearLayout ttlRow = new LinearLayout(this);
        ttlRow.setOrientation(LinearLayout.HORIZONTAL);
        ttlRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView ttl = new TextView(this);
        ttl.setText("节点候选");
        ttl.setTextColor(0xFFECEFF1);
        ttl.setTextSize(14);
        ttl.setTypeface(null, android.graphics.Typeface.BOLD);
        ttlRow.addView(ttl, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(this);
        close.setText("返回");
        close.setTextColor(0xFF4FC3F7);
        close.setTextSize(12);
        close.setPadding(dp(10), dp(4), 0, dp(4));
        close.setOnClickListener(v -> showPickHitMenu());
        ttlRow.addView(close);
        card.addView(ttlRow);

        ScrollView sc = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int idx = 0;
        for (android.view.accessibility.AccessibilityNodeInfo n = pickSelNode;
             n != null && idx < 14; n = n.getParent()) {
            final android.view.accessibility.AccessibilityNodeInfo cand = n;
            TextView row = new TextView(this);
            CharSequence vid = n.getViewIdResourceName();
            String idPart = vid != null && vid.length() > 0
                    ? vid.toString().replaceFirst("^.*id/", " · ") : "";
            CharSequence t = n.getText();
            String line2 = "depth=" + nodeDepthOf(n)
                    + "  clickable=" + n.isClickable()
                    + (t != null && t.length() > 0 ? "  文字=" + t : "");
            row.setText(n.getClassName() + idPart + "\n" + line2);
            row.setTextColor(cand == pickSelNode ? 0xFFFFFFFF : 0xFFB0BEC5);
            row.setTextSize(11);
            row.setPadding(dp(12), dp(8), dp(12), dp(8));
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(dp(10));
            rowBg.setColor(0xFF262B31);
            if (cand == pickSelNode) {
                rowBg.setStroke(dp(2), 0xFF4FC3F7);
            }
            row.setBackground(rowBg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            row.setLayoutParams(lp);
            row.setOnClickListener(v -> {
                pickSelNode = cand;
                capturePickFeatures(cand);
                if (nodePickOverlay != null) {
                    android.graphics.Rect r2 = new android.graphics.Rect();
                    cand.getBoundsInScreen(r2);
                    nodePickHitRect = r2;
                    nodePickOverlay.invalidate();
                }
                showPickHitMenu();
            });
            body.addView(row);
            idx++;
        }
        sc.addView(body);
        card.addView(sc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(340)));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        root.addView(card, cardLp);
    }

    /** 布局分析面板（v2.18.0 照官方）：底部深色面板 + 每项计数 + 选中蓝框。 */

    /** 应用布局分析掩码（v2.24.16 位掩码多选，0=关闭）。 */
    void applyPickAnalysis(int mask) {
        pickAnalysisMode = mask;
        if (mask == 0) {
            pickAnalysisRects = null;
        } else if (pickSnapshot != null) {
            ZdjlAccessibilityService s = ZdjlAccessibilityService.get();
            pickAnalysisRects = s == null ? null
                    : s.analysisScanFrom(pickSnapshot, mask).first;
        } else {
            ZdjlAccessibilityService s = ZdjlAccessibilityService.get();
            pickAnalysisRects = s == null ? null : s.collectAnalysisRects(mask);
            // 照官方：单选时按模式配色，多选组合用紫色
            pickAnalysisColor = mask == 1 ? 0xFF26C6DA
                    : mask == 2 ? 0xFFFFB300
                    : mask == 4 ? 0xFF3DDC84
                    : mask == 8 ? 0xFFE57373 : 0xFFBA68C8;
        }
        if (nodePickOverlay != null) {
            nodePickOverlay.invalidate();
        }
    }

    /** 节点在控件树中的深度（根=0，向上爬父级计数）。 */
    private static int nodeDepthOf(android.view.accessibility.AccessibilityNodeInfo node) {
        int d = 0;
        android.view.accessibility.AccessibilityNodeInfo n = node;
        while (n != null) {
            n = n.getParent();
            if (n != null) {
                d++;
            }
        }
        return d;
    }

    /** 控件拾取完成：移除拾取层并重建配置对话框（暂存值自动回填）。 */
    private void finishNodePick() {
        removeNodePickLayer();
        unstashPanel();
        if (panelRoot == null) {
            return;
        }
        if (configAction != null) {
            buildNodeConfigDialog();
            String pickName = dlgMatchValue != null && !dlgMatchValue.isEmpty()
                    ? dlgMatchValue
                    : (dlgNodeId != null ? dlgNodeId
                    : (dlgNodeClass != null ? dlgNodeClass : "目标控件"));
            toast("已拾取控件「" + pickName + "」，点确定生效");
        }
    }

    /** 取消控件拾取：移除拾取层并回到配置对话框。 */
    void cancelNodePick() {
        removeNodePickLayer();
        unstashPanel();
        if (panelRoot != null && configAction != null) {
            buildNodeConfigDialog();
        }
    }

    void removeNodePickLayer() {
        pickFramesFrozen = false;
        pickIgnoreRects.clear();
        if (nodePickRoot != null) {
            try {
                windowManager.removeView(nodePickRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            nodePickRoot = null;
            nodePickOverlay = null;
            nodePickDiag = null;
            nodePickHitRect = null;
            pickSelNode = null;
            pickAnalysisRects = null;
            pickSnapshot = null;
            pickAnalysisMode = 0;
        }
    }

    // ------------------------------------------------------------ 图片拾取（FIND_IMAGE）

    /** 图片拾取模式：框选模板图 / 框选匹配区域。 */
    static final int MODE_PICK_TEMPLATE = 0;
    static final int MODE_PICK_REGION = 1;

    /** 图片拾取层状态。 */
    private View imgPickRoot;
    private ImagePickView imgPickOverlay;
    private android.graphics.Bitmap imgPickShot;
    android.graphics.Rect imgPickRect;
    /** 快照显示矩阵（快照坐标→画布坐标）；裁剪时取逆变换精确映射，防窗口拉伸错位。 */
    private android.graphics.Matrix imgPickShotMatrix;
    private int imgPickMode = MODE_PICK_TEMPLATE;
    /** 投影刚建立时首帧可能未到，截屏重试计数。 */
    private int imgPickWaitTurns;
    /** 截屏等待任务的专用引用（取消时只移除它，不清主线程全部任务）。 */
    private final Runnable imgPickCaptureTask = new Runnable() {
        @Override
        public void run() {
            captureForPick();
        }
    };

    /**
     * 图片拾取：全屏显示当前屏幕截图，拖拽画矩形。
     * mode=模板 时确定后裁剪存盘回填模板路径；mode=区域 时回填匹配区域坐标。
     * 调用前须保证 ScreenCapture 已就绪（授权完成）。
     */
    // ------------------------------------------------------------ 颜色取色器（FIND_COLOR）

    /**
     * 进入取色：先拿一帧新鲜截屏，再交由全屏透明 Activity（ColorPickActivity）
     * 承载取色层。此前用 TYPE_APPLICATION_OVERLAY 悬浮窗，部分 ROM 会把窗口
     * 裁到状态栏之下，截图顶部无法显示与拾取；Activity 窗口无此限制。
     * 截屏前先延迟 300ms 等摘窗（面板/配置对话框）合成完成，避免残影入镜。
     */
    void startColorPick() {
        mainHandler.postDelayed(colorPickCaptureTask, 300);
    }

    // ------------------------------------------------------------ 取图模式选择

    /**
     * 找图/找色/取色统一入口：已就绪直接执行；首次使用弹「选择取图模式」；
     * 截图模式要求无障碍已连接；录屏模式未授权时走授权回调。
     */
    void runCaptureFlow(Runnable flow, Runnable projectionAuth) {
        // v2.35.61 按当前取图模式的实际可用性判断（录屏模式必须投影
        // 真正就绪，不能被无障碍可用性掩盖而跳过授权）
        boolean ready = ScreenCapture.getCaptureMode(this)
                == ScreenCapture.MODE_ACCESSIBILITY
                ? ZdjlAccessibilityService.isConnected()
                : ScreenCapture.projectionReady();
        if (ready) {
            flow.run();
            return;
        }
        if (!ScreenCapture.isModeAsked(this)) {
            showCaptureModeDialog(() -> runCaptureFlow(flow, projectionAuth));
            return;
        }
        if (ScreenCapture.getCaptureMode(this) == ScreenCapture.MODE_ACCESSIBILITY) {
            if (!ZdjlAccessibilityService.isConnected()) {
                toast("截图模式需要先开启无障碍服务");
            }
            return;
        }
        if (projectionAuth != null) {
            projectionAuth.run();
        } else {
            toast("屏幕采集未就绪，请先授权录屏");
        }
    }

    /** 「选择取图模式」对话框（实现在 ScreenCapture.showModePicker，设置页同款）。 */
    private void showCaptureModeDialog(Runnable onChosen) {
        ScreenCapture.showModePicker(this, onChosen);
    }

    /** 面板「取图模式」切换入口：重新弹出选择对话框（可随时更换）。 */
    private void switchCaptureMode() {
        showCaptureModeDialog(() -> {
            int mode = ScreenCapture.getCaptureMode(this);
            if (mode == ScreenCapture.MODE_ACCESSIBILITY) {
                toast("已切换为截图模式（无障碍截图）");
            } else if (ScreenCapture.isReady()) {
                toast("已切换为录屏模式");
            } else {
                toast("已切换为录屏模式，请授权录屏后使用");
            }
        });
    }

    /** 取色截屏轮次（与图片拾取一致：只认新鲜帧，不用陈旧缓存）。 */
    private int colorPickWaitTurns;

    private final Runnable colorPickCaptureTask = new Runnable() {
        @Override
        public void run() {
            TaskRunner.io(() -> {
                Bitmap shot = null;
                try {
                    // 屏幕完全静止时 freshCapture 会重建 VirtualDisplay 再试
                    shot = ScreenCapture.freshCapture(FloatingService.this);
                } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Throwable: " + ignored);
        }
                final Bitmap fr = shot;
                mainHandler.post(() -> {
                    if (fr == null) {
                        if (++colorPickWaitTurns <= 10) {
                            mainHandler.postDelayed(colorPickCaptureTask, 250);
                        } else {
                            colorPickWaitTurns = 0;
                            String err = ScreenCapture.lastCaptureError;
                            android.widget.Toast.makeText(FloatingService.this,
                                    "截屏失败：" + (err != null ? err
                                            : "屏幕采集未就绪，请重试"),
                                    android.widget.Toast.LENGTH_LONG).show();
                        }
                        return;
                    }
                    colorPickWaitTurns = 0;
                    // freshCapture 返回内部缓存位图，必须拷贝自持
                    com.zdjl.auto.ui.ColorPickActivity.pendingShot =
                            android.graphics.Bitmap.createBitmap(fr);
                    try {
                        android.content.Intent it = new android.content.Intent(
                                FloatingService.this,
                                com.zdjl.auto.ui.ColorPickActivity.class);
                        it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(it);
                    } catch (Throwable t) {
                        toast("无法打开取色页：" + t.getMessage());
                    }
                });
            });
        }
    };

    /** v2.24.51：用相册所选图片作底图进入模板框选层。 */
    private void startAlbumPickLayer(Bitmap album) {
        if (imgPickRoot != null) {
            return;
        }
        imgPickMode = MODE_PICK_TEMPLATE;
        imgPickRect = null;
        imgPickWaitTurns = 0;
        showImagePickLayer(album);
        toast("拖拽框选目标；拖角改大小，框内拖动微调，⤢ 放大");
    }

    void startImagePick(int mode) {
        if (imgPickRoot != null) {
            return;
        }
        boolean ready = ScreenCapture.getCaptureMode(this)
                == ScreenCapture.MODE_ACCESSIBILITY
                ? ZdjlAccessibilityService.isConnected()
                : ScreenCapture.projectionReady();
        if (!ready) {
            toast("屏幕采集未就绪：请授权录屏或切换取图模式");
            return;
        }
        imgPickMode = mode;
        imgPickShot = null;
        imgPickRect = null;
        imgPickWaitTurns = 0;
        // 关闭配置对话框窗口（保留 configAction/dlg* 暂存），面板收纳后截屏
        removeNodeConfigOverlayOnly();
        stashPanel();
        // 等面板/对话框完全消失再截屏，避免把自己的 UI 截进模板
        mainHandler.postDelayed(imgPickCaptureTask, 300);
    }

    /** 授权回调直入：模式固定为模板拾取。 */
    void startImagePick() {
        startImagePick(MODE_PICK_TEMPLATE);
    }

    /** 截屏（等待首帧）后显示框选层。 */
    private void captureForPick() {
        if (imgPickRoot != null || imgPickShot != null) {
            return;
        }
        // freshCapture 会等待新帧（最长 1.2s），必须在 IO 线程跑；
        // 同时清掉积压旧帧（配置对话框/面板时代的画面），保证截到当前真实屏幕
        TaskRunner.io(() -> {
            android.graphics.Bitmap shot = null;
            try {
                shot = ScreenCapture.freshCapture(FloatingService.this);
            } catch (Throwable t) {
                shot = null;
            }
            final android.graphics.Bitmap fr = shot;
            mainHandler.post(() -> {
                if (imgPickRoot != null || imgPickShot != null) {
                    return; // 拾取已退出
                }
                if (fr == null) {
                    if (++imgPickWaitTurns <= 4) {
                        mainHandler.postDelayed(imgPickCaptureTask, 250);
                    } else {
                        String err = ScreenCapture.lastCaptureError;
                        toast("截屏失败：" + (err != null ? err
                                : "屏幕采集未就绪，请重试"));
                        cancelImagePick();
                    }
                    return;
                }
                imgPickWaitTurns = 0;
                // capture 返回的是内部缓存位图（下次截屏会被回收），必须拷贝自持
                showImagePickLayer(android.graphics.Bitmap.createBitmap(fr));
            });
        });
    }

    /** 全屏显示截图 + 拖拽画框 + 底部操作条。 */
    @SuppressLint("ClickableViewAccessibility")
    private void showImagePickLayer(android.graphics.Bitmap shot) {
        imgPickShot = shot;
        FrameLayout root = new FrameLayout(this);

        // v2.37.51 照搬 TouchTool ImagePicker：底图 1:1 自绘 + 拖块选框 +
        // 上下半屏慢速微调 + 放大镜 + 按钮组跟随框（← ✓ ⛶）
        imgPickOverlay = new ImagePickView(this, shot);
        root.addView(imgPickOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        int type2 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        // 与控件拾取同款：显式按物理屏全尺寸布局，画布坐标 = 屏幕坐标
        int[] real = getRealScreenSize();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                real[0],
                real[1],
                type2,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        windowManager.addView(root, lp);
        imgPickRoot = root;
    }

    /** 圆形操作按钮（框选底栏，仿自动精灵样式）。 */
    private TextView pickCircleBtn(String glyph, int color) {
        TextView b = new TextView(this);
        b.setText(glyph);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(19f);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        b.setBackground(bg);
        return b;
    }

    private LinearLayout.LayoutParams circleBtnLp() {
        return new LinearLayout.LayoutParams(dp(52), dp(52));
    }

    private View pickCircleGap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(18), 1));
        return v;
    }

    private TextView pickBarBtn(String text, int color) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(color);
        b.setTextSize(13.5f);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setHeight(dp(38));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(19));
        bg.setColor(0x33FFFFFF);
        b.setBackground(bg);
        return b;
    }

    private LinearLayout.LayoutParams barBtnLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, dp(38), 1f);
        lp.leftMargin = dp(8);
        return lp;
    }

    /**
     * 记录快照的显示矩阵（铺满拉伸：横向/纵向各自缩放），
     * 供裁剪时逆变换回快照坐标。view 尺寸要等布局完成，未就绪时稍后重试。
     */
    private void syncPickShotMatrix(ImageView v, android.graphics.Bitmap shot) {
        if (v.getWidth() <= 0 || v.getHeight() <= 0) {
            v.postDelayed(() -> syncPickShotMatrix(v, shot), 16);
            return;
        }
        android.graphics.Matrix m = new android.graphics.Matrix();
        // v2.24.46：以物理屏尺寸为缩放基准——画布坐标=屏幕坐标，
        // 逆变换即得快照坐标；视图实测尺寸与物理屏有出入（刘海/导航
        // 裁剪）时以物理屏为准，保证裁剪不错位
        int[] real = getRealScreenSize();
        m.postScale(real[0] / (float) shot.getWidth(),
                real[1] / (float) shot.getHeight());
        v.setImageMatrix(m);
        imgPickShotMatrix = m;
    }

    /**
     * 框选矩形（overlay 画布坐标）→ 快照位图坐标。
     * 用显示矩阵的逆变换精确映射：无论窗口被系统缩放/调整成什么样，
     * 裁出来的都是用户框选时看到的内容。矩阵未就绪时退回比例换算。
     */
    private android.graphics.Rect rectToShotCoords(android.graphics.Rect r) {
        android.graphics.Bitmap shot = imgPickShot;
        if (shot == null) {
            return r;
        }
        float[] pts = {r.left, r.top, r.right, r.bottom};
        if (imgPickShotMatrix != null) {
            android.graphics.Matrix inv = new android.graphics.Matrix();
            imgPickShotMatrix.invert(inv);
            inv.mapPoints(pts);
        } else {
            int[] real = getRealScreenSize();
            if (real[0] > 0 && real[1] > 0) {
                pts[0] = r.left * shot.getWidth() / (float) real[0];
                pts[1] = r.top * shot.getHeight() / (float) real[1];
                pts[2] = r.right * shot.getWidth() / (float) real[0];
                pts[3] = r.bottom * shot.getHeight() / (float) real[1];
            }
        }
        int l = Math.max(0, Math.min(shot.getWidth() - 1,
                Math.round(Math.min(pts[0], pts[2]))));
        int t = Math.max(0, Math.min(shot.getHeight() - 1,
                Math.round(Math.min(pts[1], pts[3]))));
        int rt = Math.max(l + 1, Math.min(shot.getWidth(),
                Math.round(Math.max(pts[0], pts[2]))));
        int b = Math.max(t + 1, Math.min(shot.getHeight(),
                Math.round(Math.max(pts[1], pts[3]))));
        return new android.graphics.Rect(l, t, rt, b);
    }

    /** 确定：模板模式裁剪存盘回填；区域模式回填 dlgRegion。 */
    void confirmImagePick() {
        android.graphics.Rect r = imgPickRect;
        if (r == null || r.width() < 16 || r.height() < 16) {
            toast("请先拖拽框选一块区域");
            return;
        }
        // 框选画布坐标 → 快照坐标（窗口 frame 与快照尺寸不一致时这里决定对错）
        android.graphics.Rect shotRect = rectToShotCoords(r);
        // 快照（帧）坐标 → 屏幕坐标 → 基准分辨率坐标（v2.14.0 分辨率自适应）
        // v2.24.46 修复：原实现把缩放后的屏幕坐标矩形又拿去裁快照，
        // 快照尺寸与显示指标不一致时模板内容会整体偏移（框 A 存 B）
        android.graphics.Rect screenRect = shotRect;
        if (imgPickShot != null && imgPickShot.getWidth() > 0
                && imgPickShot.getHeight() > 0) {
            android.util.DisplayMetrics dm = getResources()
                    .getDisplayMetrics();
            float fx = dm.widthPixels / (float) imgPickShot.getWidth();
            float fy = dm.heightPixels / (float) imgPickShot.getHeight();
            screenRect = new android.graphics.Rect(
                    Math.round(shotRect.left * fx), Math.round(shotRect.top * fy),
                    Math.round(shotRect.right * fx), Math.round(shotRect.bottom * fy));
        }
        int storeL = CoordScale.ux(this, screenRect.left);
        int storeT = CoordScale.uy(this, screenRect.top);
        int storeR = CoordScale.ux(this, screenRect.right);
        int storeB = CoordScale.uy(this, screenRect.bottom);
        if (imgPickMode == MODE_PICK_REGION) {
            if (condRegionPickPending) {
                // 本次框选是给「运行条件-限制区域」用的
                condRegionPickPending = false;
                dlgCondRegion = new int[]{storeL, storeT, storeR, storeB};
                cdRegion = dlgCondRegion;
                finishImagePick();
                toast("已框选条件区域，点确定生效");
                return;
            }
            dlgRegion = new int[]{storeL, storeT, storeR, storeB};
            dlgRegionFull = false;
            finishImagePick();
            toast("已框选匹配区域，点确定生效");
            return;
        }
        // 模板模式：用「快照坐标」裁剪 + 存 PNG（不能用屏幕坐标矩形）
        android.graphics.Bitmap shot = imgPickShot;
        if (shot == null) {
            toast("截图已失效，请重选");
            return;
        }
        try {
            android.graphics.Bitmap tpl = android.graphics.Bitmap.createBitmap(
                    shot, shotRect.left, shotRect.top,
                    shotRect.width(), shotRect.height());
            String saved = TemplateStore.save(this, tpl);
            if (saved == null) {
                toast("模板保存失败，请重试");
                return;
            }
            // v2.24.51 追加模式：把新模板加入多模板组；替换模式：清空追加列表
            if (dlgTplAppendMode && dlgTplPath != null
                    && !dlgTplPath.trim().isEmpty()) {
                String extra = dlgTplExtra == null ? "" : dlgTplExtra.trim();
                dlgTplExtra = extra.isEmpty() ? saved : extra + "," + saved;
            } else {
                dlgTplExtra = null;
            }
            dlgTplPath = saved;
            if (condPickPending) {
                // 本次拾取是给「运行条件-出现图片」用的，回填条件暂存
                dlgCondText = saved;
                cdText = saved;
                condPickPending = false;
                dlgTplPath = null;
            }
        } catch (Exception e) {
            // 只兜「保存本身」的失败；不要把 finishImagePick 放进 try——
            // 对话框重建等 UI 异常会被误报成"模板保存失败"误导排查
            toast("模板保存失败：" + e.getMessage());
            return;
        }
        finishImagePick();
        toast("已截取模板，点确定生效");
    }

    /** v2.24.51：追加模板张数。 */
    int tplExtraCount() {
        if (dlgTplExtra == null || dlgTplExtra.trim().isEmpty()) {
            return 0;
        }
        int n = 0;
        for (String p : dlgTplExtra.split("[,，]+")) {
            if (!p.trim().isEmpty()) {
                n++;
            }
        }
        return n;
    }

    /** 完成：移除拾取层、恢复面板、重建配置对话框（暂存值自动回填）。 */
    private void finishImagePick() {
        removeImagePickLayer();
        unstashPanel();
        if (cdReopen) {
            // 拾取/框选来自「运行条件」弹窗：重开它（openCondWindow 保留暂存）
            cdReopen = false;
            openCondWindow();
            return;
        }
        if (panelRoot != null && configAction != null) {
            buildNodeConfigDialog();
        }
    }

    /** 取消：移除拾取层并回到配置对话框。 */
    void cancelImagePick() {
        removeImagePickLayer();
        unstashPanel();
        if (panelRoot != null && configAction != null) {
            buildNodeConfigDialog();
        }
    }

    private void removeImagePickLayer() {
        mainHandler.removeCallbacks(imgPickCaptureTask);
        if (imgPickRoot != null) {
            try {
                windowManager.removeView(imgPickRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            imgPickRoot = null;
            imgPickOverlay = null;
        }
        if (imgPickShot != null) {
            imgPickShot.recycle();
            imgPickShot = null;
        }
        imgPickRect = null;
        imgPickShotMatrix = null;
        imgPickWaitTurns = 0;
    }

    /** 全屏矩形框选层：拖拽画矩形，实时显示尺寸。 */
    /**
     * 框选覆盖层（v2.6.3 仿自动精灵交互重做）：
     * <ul>
     *   <li>蓝色四角括号选框 + 四角方块手柄（细线不遮挡目标）；</li>
     *   <li>框定后：拖四角手柄=改大小（对角锚定），框内拖动=整体平移，
     *       触摸不再误开新框（v2.6.2 语义保留）；</li>
     *   <li>⤢ 放大镜模式：选区 3 倍居中显示，拖动=1px 级微调位置，
     *       手柄照常改大小，✓ 退出放大；</li>
     *   <li>底部圆形按钮：← 取消 / ↻ 重截屏 / ✓ 确定 / ⤢ 放大微调。</li>
     * </ul>
     */
    private class RectPickOverlay extends View {
        private final android.graphics.Paint dimPaint = new android.graphics.Paint();
        private final android.graphics.Paint fillPaint = new android.graphics.Paint();
        private final android.graphics.Paint cornerLine = new android.graphics.Paint();
        private final android.graphics.Paint cornerOutline = new android.graphics.Paint();
        private final android.graphics.Paint handle = new android.graphics.Paint();
        private final android.graphics.Paint handleOutline = new android.graphics.Paint();
        private final android.graphics.Paint edgeLine = new android.graphics.Paint();
        private final android.graphics.Paint edgeOutline = new android.graphics.Paint();
        private final android.graphics.Paint textPaint = new android.graphics.Paint();
        private static final int BLUE = 0xFF6C8CE8;
        private float downX;
        private float downY;
        private boolean dragging;
        private boolean zoomMode;
        private float viewZoom = 1f;
        private float focusX;
        private float focusY;
        private int dragCorner = -1;   // 0=TL 1=TR 2=BL 3=BR
        private float anchorX;
        private float anchorY;
        private boolean moving;
        private float moveDX;
        private float moveDY;

        RectPickOverlay(android.content.Context c) {
            super(c);
            dimPaint.setColor(0x42000000);
            fillPaint.setColor(0x26FFFFFF);
            cornerLine.setStyle(android.graphics.Paint.Style.STROKE);
            cornerLine.setStrokeWidth(Math.max(2, dp(1)));
            cornerLine.setAntiAlias(true);
            cornerLine.setColor(BLUE);
            // 深色描边层：白背景上蓝色细线对比不足，先画深底再画蓝芯
            cornerOutline.setStyle(android.graphics.Paint.Style.STROKE);
            cornerOutline.setStrokeWidth(Math.max(3, dp(2)));
            cornerOutline.setAntiAlias(true);
            cornerOutline.setColor(0xE6222A2E);
            handle.setStyle(android.graphics.Paint.Style.FILL);
            handle.setAntiAlias(true);
            handle.setColor(BLUE);
            handleOutline.setStyle(android.graphics.Paint.Style.FILL);
            handleOutline.setAntiAlias(true);
            handleOutline.setColor(0xE6222A2E);
            // 整边线：深描边 + 蓝芯，白背景也处处可见
            edgeLine.setStyle(android.graphics.Paint.Style.STROKE);
            edgeLine.setStrokeWidth(Math.max(2, dp(1)));
            edgeLine.setAntiAlias(true);
            edgeLine.setColor(BLUE);
            edgeOutline.setStyle(android.graphics.Paint.Style.STROKE);
            edgeOutline.setStrokeWidth(Math.max(3, dp(2)));
            edgeOutline.setAntiAlias(true);
            edgeOutline.setColor(0xE6222A2E);
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setTextSize(dp(13));
            textPaint.setAntiAlias(true);
            textPaint.setShadowLayer(dp(2), 0, 0, 0xFF000000);
        }

        /** 屏幕触摸坐标 → 画布坐标（放大模式下反变换）。 */
        private float toCX(float sx) {
            return zoomMode ? (sx - getWidth() / 2f) / viewZoom + focusX : sx;
        }

        private float toCY(float sy) {
            return zoomMode ? (sy - getHeight() / 2f) / viewZoom + focusY : sy;
        }

        private int hitCorner(float x, float y) {
            if (imgPickRect == null) {
                return -1;
            }
            float r = dp(16) / viewZoom;
            float[][] cs = {
                    {imgPickRect.left, imgPickRect.top},
                    {imgPickRect.right, imgPickRect.top},
                    {imgPickRect.left, imgPickRect.bottom},
                    {imgPickRect.right, imgPickRect.bottom}};
            for (int i = 0; i < 4; i++) {
                if (Math.abs(x - cs[i][0]) <= r && Math.abs(y - cs[i][1]) <= r) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent event) {
            float x = toCX(event.getX());
            float y = toCY(event.getY());
            int act = event.getActionMasked();
            switch (act) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    if (imgPickRect == null) {
                        // 首次：拖拽画框
                        dragging = true;
                        imgPickRect = new android.graphics.Rect(
                                (int) x, (int) y, (int) x, (int) y);
                        invalidate();
                        return true;
                    }
                    // 框定后：角手柄改大小 / 框内拖动平移 / 其余忽略
                    dragCorner = hitCorner(x, y);
                    if (dragCorner >= 0) {
                        boolean left = dragCorner == 0 || dragCorner == 2;
                        boolean top = dragCorner == 0 || dragCorner == 1;
                        anchorX = left ? imgPickRect.right : imgPickRect.left;
                        anchorY = top ? imgPickRect.bottom : imgPickRect.top;
                    } else if (imgPickRect.contains((int) x, (int) y)) {
                        moving = true;
                        moveDX = x - imgPickRect.left;
                        moveDY = y - imgPickRect.top;
                    }
                    invalidate();
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                case android.view.MotionEvent.ACTION_UP:
                    if (dragging) {
                        if (act == android.view.MotionEvent.ACTION_UP) {
                            dragging = false;
                        }
                        float lx = Math.min(downX, event.getX());
                        float ly = Math.min(downY, event.getY());
                        float rx = Math.max(downX, event.getX());
                        float ry = Math.max(downY, event.getY());
                        // 触摸是屏幕坐标，首次画框 down 也在屏幕系；统一转画布系
                        imgPickRect = new android.graphics.Rect(
                                (int) toCX(lx), (int) toCY(ly),
                                (int) toCX(rx), (int) toCY(ry));
                    } else if (dragCorner >= 0) {
                        int l = (int) Math.min(anchorX, x);
                        int t = (int) Math.min(anchorY, y);
                        int rr = (int) Math.max(anchorX, x);
                        int bb = (int) Math.max(anchorY, y);
                        if (rr - l < 16 || bb - t < 16) {
                            invalidate();
                            return true; // 太小不提交，防手抖清空
                        }
                        imgPickRect = new android.graphics.Rect(l, t, rr, bb);
                    } else if (moving) {
                        imgPickRect.offsetTo((int) (x - moveDX), (int) (y - moveDY));
                        if (zoomMode) {
                            // 放大镜跟随选区中心：拖动即 1px 级微调
                            focusX = imgPickRect.exactCenterX();
                            focusY = imgPickRect.exactCenterY();
                        }
                    } else {
                        return true;
                    }
                    if (act == android.view.MotionEvent.ACTION_UP) {
                        dragCorner = -1;
                        moving = false;
                    }
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        /** 应用放大变换（选中区中心移到屏幕中心）。 */
        private void applyZoom(android.graphics.Canvas canvas) {
            canvas.translate(getWidth() / 2f, getHeight() / 2f);
            canvas.scale(viewZoom, viewZoom);
            canvas.translate(-focusX, -focusY);
        }

        /** 画选区：蓝色四角括号 + 手柄 + 尺寸标签（视觉尺寸不随 zoom 变）。 */
        private void drawSelection(android.graphics.Canvas canvas) {
            if (imgPickRect == null) {
                return;
            }
            float z = zoomMode ? viewZoom : 1f;
            // 线宽/文字按缩放归一化：放大镜下保持视觉大小不变（v2.6.4 踩坑）
            edgeOutline.setStrokeWidth(Math.max(3, dp(2)) / z);
            edgeLine.setStrokeWidth(Math.max(2, dp(1)) / z);
            cornerOutline.setStrokeWidth(Math.max(3, dp(2)) / z);
            cornerLine.setStrokeWidth(Math.max(2, dp(1)) / z);
            textPaint.setTextSize(dp(13) / z);
            textPaint.setShadowLayer(dp(2) / z, 0, 0, 0xFF000000);
            canvas.drawRect(imgPickRect, fillPaint);
            float arm = dp(14) / z;
            android.graphics.Rect r = imgPickRect;
            // 整边线（深描边+蓝芯）：选区四周完整可见，不只靠角括号
            for (android.graphics.Paint p : new android.graphics.Paint[]{
                    edgeOutline, edgeLine}) {
                canvas.drawLine(r.left, r.top, r.right, r.top, p);
                canvas.drawLine(r.left, r.bottom, r.right, r.bottom, p);
                canvas.drawLine(r.left, r.top, r.left, r.bottom, p);
                canvas.drawLine(r.right, r.top, r.right, r.bottom, p);
            }
            // 四角 L 括号：深色描边 + 蓝芯，深浅背景都清晰
            for (android.graphics.Paint p : new android.graphics.Paint[]{
                    cornerOutline, cornerLine}) {
                canvas.drawLine(r.left, r.top, r.left + arm, r.top, p);
                canvas.drawLine(r.left, r.top, r.left, r.top + arm, p);
                canvas.drawLine(r.right, r.top, r.right - arm, r.top, p);
                canvas.drawLine(r.right, r.top, r.right, r.top + arm, p);
                canvas.drawLine(r.left, r.bottom, r.left + arm, r.bottom, p);
                canvas.drawLine(r.left, r.bottom, r.left, r.bottom - arm, p);
                canvas.drawLine(r.right, r.bottom, r.right - arm, r.bottom, p);
                canvas.drawLine(r.right, r.bottom, r.right, r.bottom - arm, p);
            }
            // 四角方块手柄（拖动改大小）
            float hs = dp(5) / z;
            float ho = hs + dp(2) / z + dp(1);
            for (int i = 0; i < 4; i++) {
                float cx = i % 2 == 0 ? r.left : r.right;
                float cy = i < 2 ? r.top : r.bottom;
                canvas.drawRect(cx - ho, cy - ho, cx + ho, cy + ho, handleOutline);
                canvas.drawRect(cx - hs, cy - hs, cx + hs, cy + hs, handle);
            }
            // 尺寸标签
            String label = r.width() + " × " + r.height();
            float ty = r.top - dp(10) / z;
            if (ty < dp(20) / z) {
                ty = r.bottom + dp(20) / z;
            }
            canvas.drawText(label, r.left, ty, textPaint);
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            // 放大模式用不透明底：变换后的快照与下层原始画面叠加会出双影
            canvas.drawColor(zoomMode ? 0xFF15181C : 0x42000000);
            if (zoomMode) {
                // 放大镜：选区居中放大显示
                if (imgPickShot != null && imgPickShotMatrix != null) {
                    canvas.save();
                    applyZoom(canvas);
                    canvas.concat(imgPickShotMatrix);
                    canvas.drawBitmap(imgPickShot, 0, 0, null);
                    canvas.restore();
                    // 选区外重新压暗（快照整幅渲染会带上状态栏等内容，
                    // 压暗后视觉焦点集中在选区）
                    canvas.save();
                    applyZoom(canvas);
                    if (imgPickRect != null) {
                        float big = 1_000_000f;
                        android.graphics.Rect r = imgPickRect;
                        canvas.drawRect(r.left - big, r.top - big,
                                r.right + big, r.top, dimPaint);
                        canvas.drawRect(r.left - big, r.bottom,
                                r.right + big, r.bottom + big, dimPaint);
                        canvas.drawRect(r.left - big, r.top,
                                r.left, r.bottom, dimPaint);
                        canvas.drawRect(r.right, r.top,
                                r.right + big, r.bottom, dimPaint);
                    }
                    canvas.restore();
                }
                canvas.save();
                applyZoom(canvas);
                drawSelection(canvas);
                canvas.restore();
            } else {
                drawSelection(canvas);
            }
        }

        boolean inZoom() {
            return zoomMode;
        }

        /** ⤢ 切换放大微调（选区中心为放大焦点）。 */
        void toggleZoom() {
            if (!zoomMode) {
                if (imgPickRect == null) {
                    toast("请先拖拽框选一块区域");
                    return;
                }
                // 放大倍数自适应：高/长选区放大后手柄会跑出屏幕看不见，
                // 按屏幕 70% 可视范围收敛倍数；选区已接近全屏宽/高时
                // 倍数不足 1.2，放大无意义还会整屏平移错位（双影），不进入
                float fitH = getHeight() * 0.7f / imgPickRect.height();
                float fitW = getWidth() * 0.7f / imgPickRect.width();
                float fit = Math.min(fitH, fitW);
                if (fit < 1.2f) {
                    toast("选区已较大，直接拖框或拖角手柄微调即可");
                    return;
                }
                zoomMode = true;
                viewZoom = Math.min(3f, fit);
                if (imgPickShotMatrix != null) {
                    float[] pts = {imgPickRect.exactCenterX(),
                            imgPickRect.exactCenterY()};
                    imgPickShotMatrix.mapPoints(pts);
                    focusX = pts[0];
                    focusY = pts[1];
                } else {
                    focusX = imgPickRect.exactCenterX();
                    focusY = imgPickRect.exactCenterY();
                }
            } else {
                zoomMode = false;
                viewZoom = 1f;
            }
            invalidate();
        }
    }

    // ------------------------------------------------------------ 图片识别诊断条（运行期实时状态）

    /** 服务单例引用（诊断条静态入口用）。 */
    private static FloatingService sInstance;
    /** 图片识别诊断条：顶部小条，运行期间持续显示匹配进度，不挡任何触摸。 */
    private View diagRoot;
    private TextView diagText;

    /** 自身悬浮窗（悬浮球+面板）在屏幕上的合成区域，检测帧屏蔽用。 */
    private static volatile android.graphics.Rect overlayMaskRect = null;
    private static final android.os.Handler maskHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /** 异步刷新自身悬浮窗的屏幕区域（任意线程可调，下一帧生效）。 */
    public static void refreshOverlayMask() {
        maskHandler.post(FloatingService::updateOverlayMaskNow);
    }

    /** 主线程调用：计算悬浮球与面板的屏幕合成区域。 */
    private static void updateOverlayMaskNow() {
        FloatingService s = sInstance;
        android.graphics.Rect r = null;
        if (s != null) {
            if (s.ball.ballRoot != null && s.ball.ballRoot.isShown()
                    && s.ball.ballRoot.getWidth() > 0) {
                int[] l = new int[2];
                s.ball.ballRoot.getLocationOnScreen(l);
                r = new android.graphics.Rect(l[0], l[1],
                        l[0] + s.ball.ballRoot.getWidth(),
                        l[1] + s.ball.ballRoot.getHeight());
            }
            if (s.panelRoot != null && s.panelShown
                    && s.panelRoot.getWidth() > 0) {
                int[] l = new int[2];
                s.panelRoot.getLocationOnScreen(l);
                android.graphics.Rect p = new android.graphics.Rect(
                        l[0], l[1], l[0] + s.panelRoot.getWidth(),
                        l[1] + s.panelRoot.getHeight());
                r = r == null ? p : new android.graphics.Rect(
                        Math.min(r.left, p.left), Math.min(r.top, p.top),
                        Math.max(r.right, p.right),
                        Math.max(r.bottom, p.bottom));
            }
        }
        overlayMaskRect = r;
    }

    /**
     * 检测帧屏蔽自身悬浮窗：把悬浮球/面板所在区域涂黑，避免取色/识别
     * 命中自己的悬浮球（如球的蓝色被当成目标色）。无遮罩时原样返回。
     */
    public static android.graphics.Bitmap maskOverlays(
            android.graphics.Bitmap src) {
        android.graphics.Rect r = overlayMaskRect;
        FloatingService s = sInstance;
        if (r == null || src == null || s == null) {
            return src;
        }
        try {
            // 屏幕坐标 → 帧坐标换算：录屏帧分辨率可能与屏幕不一致
            android.util.DisplayMetrics dm =
                    s.getResources().getDisplayMetrics();
            float kx = src.getWidth() / (float) Math.max(1, dm.widthPixels);
            float ky = src.getHeight() / (float) Math.max(1, dm.heightPixels);
            android.graphics.Rect fr = new android.graphics.Rect(
                    Math.round(r.left * kx), Math.round(r.top * ky),
                    Math.round(r.right * kx), Math.round(r.bottom * ky));
            android.graphics.Bitmap out = src.copy(src.getConfig(), true);
            android.graphics.Canvas c = new android.graphics.Canvas(out);
            android.graphics.Paint p = new android.graphics.Paint();
            p.setColor(0xFF000000);
            c.drawRect(fr, p);
            src.recycle();
            return out;
        } catch (Exception e) {
            return src;
        }
    }

    /** 在屏幕顶部显示/更新执行诊断条（任意线程可调）。 */
    /** v2.24.30：点击落点可视化——在命中点闪一个红点（任意线程可调，约 450ms 自动消失）。 */
    private View clickDotRoot;

    public static void flashClickDot(int x, int y) {
        FloatingService s = sInstance;
        if (s == null) {
            return;
        }
        // v2.37.141：旧的常亮红点由「手势轨迹」开关接管，改走 TouchTool 风格圆环轨迹
        if (!com.zdjl.auto.util.FeatureSettings.isGestureTraceEnabled(s)) return;
        RunFeedback.showGesturePoint(s, x, y);
    }

    private void renderClickDot(int x, int y) {
        if (clickDotRoot != null) {
            try {
                windowManager.removeView(clickDotRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            clickDotRoot = null;
        }
        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(0xCCFF3B30);
        dg.setStroke(dp(2), 0xFFFFFFFF);
        dot.setBackground(dg);
        int size = dp(26);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.x = x - size / 2;
        lp.y = y - size / 2;
        lp.gravity = Gravity.TOP | Gravity.START;
        try {
            windowManager.addView(dot, lp);
            clickDotRoot = dot;
            mainHandler.postDelayed(() -> {
                if (clickDotRoot == dot) {
                    try {
                        windowManager.removeView(dot);
                    } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
                    clickDotRoot = null;
                }
            }, 450);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
    }

    public static void showImageDiag(String text) {
        FloatingService s = sInstance;
        if (s == null) {
            return;
        }
        s.mainHandler.post(() -> s.renderImageDiag(text));
    }

    /** 隐藏诊断条（任意线程可调）。 */
    public static void hideImageDiag() {
        FloatingService s = sInstance;
        if (s == null) {
            return;
        }
        s.mainHandler.post(() -> {
            if (s.diagRoot != null) {
                try {
                    s.windowManager.removeView(s.diagRoot);
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
                s.diagRoot = null;
                s.diagText = null;
            }
        });
    }

    /** 命中标记视图（十字准星，标出实际点击点）。 */
    private View hitMark;
    /** v2.24.49 诊断：蓝色原始坐标准星（与红色点击准星并存）。 */
    private View hitMarkRaw;
    private static final android.os.Handler HIT_HANDLER =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable HIT_HIDER = () -> {
        FloatingService s = sInstance;
        if (s != null) {
            s.hideHitMark();
        }
    };

    /**
     * 在屏幕上标出图片识别的实际点击点（2 秒后自动消失）。
     * 用户反馈「识别 100 分但点击位置不对」时，这是最直观的定位工具：
     * 标记若落在目标图案上说明点击对了（问题在下层响应），
     * 标记偏移则说明坐标换算还有问题，偏移量一眼可见。
     */
    public static void showHitMark(int x, int y) {
        FloatingService s = sInstance;
        if (s == null) {
            return;
        }
        // v2.37.141：旧命中准星由「目标标记」开关接管
        if (!com.zdjl.auto.util.FeatureSettings.isTargetMarkEnabled(s)) return;
        s.mainHandler.post(() -> s.renderHitMark(x, y, 0xFFFF5252));
    }

    /** v2.24.49 诊断：蓝色准星，画「截屏识别原始坐标」（未经手势换算）。 */
    public static void showRawMark(int x, int y) {
        FloatingService s = sInstance;
        if (s == null) {
            return;
        }
        s.mainHandler.post(() -> s.renderMarkAt(x, y, 0xFF448AFF, true));
    }

    private void renderHitMark(int x, int y, int color) {
        hideHitMark();
        renderMarkAt(x, y, color, false);
    }

    private void renderMarkAt(int x, int y, int color, boolean raw) {
        int size = dp(56);
        HitMarkView v = new HitMarkView(this, color);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        // v2.24.49 修复：本窗口带 FLAG_LAYOUT_IN_SCREEN，坐标原点=屏幕顶部
        // （含状态栏），与截屏/手势坐标系一致，无需再做状态栏补偿——
        // 旧版多减了一个状态栏高度，导致准星整体偏高（准星与点击落点不一致）。
        lp.x = x - size / 2;
        lp.y = y - size / 2;
        try {
            windowManager.addView(v, lp);
        } catch (Exception e) {
            return;
        }
        if (raw) {
            hitMarkRaw = v;
        } else {
            hitMark = v;
        }
        HIT_HANDLER.removeCallbacks(HIT_HIDER);
        HIT_HANDLER.postDelayed(HIT_HIDER, 2000);
    }

    private void hideHitMark() {
        HIT_HANDLER.removeCallbacks(HIT_HIDER);
        if (hitMark != null) {
            try {
                windowManager.removeView(hitMark);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            hitMark = null;
        }
        if (hitMarkRaw != null) {
            try {
                windowManager.removeView(hitMarkRaw);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            hitMarkRaw = null;
        }
    }

    /** 匹配区域矩形标记窗（测试匹配命中后在屏幕上框出最像位置）。 */
    private View matchRectMark;
    /** 测试匹配完成后面板/对话框保持隐藏，等用户点悬浮球返回。 */
    boolean testRestorePending;
    private ImageMatcher.MatchResult[] matchRects = new ImageMatcher.MatchResult[0];
    private static final Runnable RECT_HIDER = () -> {
        FloatingService s = sInstance;
        if (s != null) {
            s.hideMatchRect();
        }
    };

    /**
     * 在屏幕上框出所有匹配到的图片区域并标注各自相似度（3 秒后自动消失）。
     * 测试匹配完成后调用：每个红框是一处相似目标，框角数字即相似度分数。
     * 全屏触摸穿透窗口，不影响操作；须在主线程调用。
     *
     * @param shotW/H 截屏分辨率——截屏是整屏物理像素（含状态栏/导航栏），
     *                而悬浮窗坐标原点在状态栏下方，须按真实屏尺寸换算
     */
    public static void showMatchRects(ImageMatcher.MatchResult[] results,
                                      int shotW, int shotH) {
        FloatingService s = sInstance;
        if (s == null || results == null || results.length == 0) {
            return;
        }
        s.matchRects = results;
        s.renderMatchRects(shotW, shotH);
    }

    private void renderMatchRects(int shotW, int shotH) {
        hideMatchRect();
        View v = new MatchRectView(this, shotW, shotH);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        try {
            windowManager.addView(v, lp);
        } catch (Exception e) {
            return;
        }
        matchRectMark = v;
        // 用户要求：框保持显示不自动消失，点悬浮球返回配置时随界面一起收掉
        HIT_HANDLER.removeCallbacks(RECT_HIDER);
    }

    void hideMatchRect() {
        HIT_HANDLER.removeCallbacks(RECT_HIDER);
        if (matchRectMark != null) {
            try {
                windowManager.removeView(matchRectMark);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            matchRectMark = null;
        }
        // 注意：这里不能清 matchRects——renderMatchRects 内部先 hide 再挂新窗口，
        // onDraw 稍后才会读取数组；清空会导致框永远画不出来（v2.5.5 实测踩坑）。
        // 数组只在 showMatchRects 时整体替换。
    }

    /** 红色圆角矩形框（标出匹配区域，四角加粗）+ 相似度分数标签。 */
    private class MatchRectView extends View {
        private final android.graphics.Paint box = new android.graphics.Paint();
        private final android.graphics.Paint outline = new android.graphics.Paint();
        private final android.graphics.Paint corner = new android.graphics.Paint();
        private final android.graphics.Paint cornerOutline = new android.graphics.Paint();
        private final android.graphics.Paint tagBg = new android.graphics.Paint();
        private final android.graphics.Paint tagBgOutline = new android.graphics.Paint();
        private final android.graphics.Paint tagText = new android.graphics.Paint();
        /** 截屏→显示坐标换算：等比缩放（截屏分辨率≠真实屏时）+ 状态栏偏移。 */
        private final float scaleX;
        private final float scaleY;
        private final int sbOffset;

        MatchRectView(android.content.Context c, int shotW, int shotH) {
            super(c);
            int[] real = getRealScreenSize();
            scaleX = shotW > 0 ? real[0] / (float) shotW : 1f;
            scaleY = shotH > 0 ? real[1] / (float) shotH : 1f;
            sbOffset = getStatusBarHeight();
            box.setStyle(android.graphics.Paint.Style.STROKE);
            box.setStrokeWidth(dp(1));
            box.setAntiAlias(true);
            box.setColor(0xFFFF5252);
            // 白色底描边层：比红芯粗一圈先画在下层，线条颜色与目标
            // 相近/相同时（如红底按钮）至少有一层始终可见
            outline.setStyle(android.graphics.Paint.Style.STROKE);
            outline.setStrokeWidth(dp(4));
            outline.setAntiAlias(true);
            outline.setColor(0xFFFFFFFF);
            corner.setStyle(android.graphics.Paint.Style.STROKE);
            corner.setStrokeWidth(dp(2));
            corner.setAntiAlias(true);
            corner.setColor(0xFFFF5252);
            cornerOutline.setStyle(android.graphics.Paint.Style.STROKE);
            cornerOutline.setStrokeWidth(dp(5));
            cornerOutline.setAntiAlias(true);
            cornerOutline.setColor(0xFFFFFFFF);
            tagBg.setStyle(android.graphics.Paint.Style.FILL);
            tagBg.setAntiAlias(true);
            tagBg.setColor(0xFFFF5252);
            tagBgOutline.setStyle(android.graphics.Paint.Style.FILL);
            tagBgOutline.setAntiAlias(true);
            tagBgOutline.setColor(0xFFFFFFFF);
            tagText.setAntiAlias(true);
            tagText.setColor(0xFFFFFFFF);
            tagText.setTextSize(dp(13));
            tagText.setTextAlign(android.graphics.Paint.Align.CENTER);
            tagText.setFakeBoldText(true);
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            for (ImageMatcher.MatchResult r : matchRects) {
                // 截屏坐标（整屏物理像素，含状态栏）→ 悬浮窗坐标（原点在状态栏下）
                float p = dp(3);
                float l = r.x * scaleX - p;
                float t = r.y * scaleY - sbOffset - p;
                float rt = (r.x + r.w) * scaleX + p;
                float b = (r.y + r.h) * scaleY - sbOffset + p;
                float rad = dp(6);
                // 先白描边层，再红芯——双色对比，与目标同色也看得清
                canvas.drawRoundRect(l, t, rt, b, rad, rad, outline);
                canvas.drawRoundRect(l, t, rt, b, rad, rad, box);
                // 四角加粗短线（远距离也看得清），同样双层
                float a = dp(12);
                canvas.drawLine(l, t, l + a, t, cornerOutline);
                canvas.drawLine(l, t, l, t + a, cornerOutline);
                canvas.drawLine(rt, t, rt - a, t, cornerOutline);
                canvas.drawLine(rt, t, rt, t + a, cornerOutline);
                canvas.drawLine(l, b, l + a, b, cornerOutline);
                canvas.drawLine(l, b, l, b - a, cornerOutline);
                canvas.drawLine(rt, b, rt - a, b, cornerOutline);
                canvas.drawLine(rt, b, rt, b - a, cornerOutline);
                canvas.drawLine(l, t, l + a, t, corner);
                canvas.drawLine(l, t, l, t + a, corner);
                canvas.drawLine(rt, t, rt - a, t, corner);
                canvas.drawLine(rt, t, rt, t + a, corner);
                canvas.drawLine(l, b, l + a, b, corner);
                canvas.drawLine(l, b, l, b - a, corner);
                canvas.drawLine(rt, b, rt - a, b, corner);
                canvas.drawLine(rt, b, rt, b - a, corner);
                // 相似度标签：框左上角的小红牌（贴近屏幕顶时放框内）
                String txt = r.score + "分";
                float tw = tagText.measureText(txt);
                float twPad = dp(6);
                float tagW = tw + twPad * 2;
                float tagH = dp(19);
                float tagL = Math.max(0, l);
                float tagT = t - tagH - dp(2) >= 0 ? t - tagH - dp(2) : t;
                canvas.drawRoundRect(tagL - dp(2), tagT - dp(2),
                        tagL + tagW + dp(2), tagT + tagH + dp(2),
                        dp(5), dp(5), tagBgOutline);
                canvas.drawRoundRect(tagL, tagT, tagL + tagW, tagT + tagH,
                        dp(4), dp(4), tagBg);
                canvas.drawText(txt, tagL + tagW / 2, tagT + tagH / 2 + dp(4),
                        tagText);
            }
        }
    }

    /** 命中帧检查窗（帧缩略图+红框+模板+候选信息），结果时刻短暂显示。 */
    private android.widget.FrameLayout inspectRoot;
    private static final Runnable INSPECT_HIDER = () -> {
        FloatingService s = sInstance;
        if (s != null) {
            s.hideFrameInspect();
        }
    };

    /**
     * v2.3.3 命中帧可视化：把「匹配发生那一刻截到的画面」缩略图直接弹到屏幕上，
     * 红框标出命中位置，并排显示模板与 top5 候选。
     * 用户截一张屏，就能看出匹配时帧里到底是什么内容——
     * 是目标界面、还是编辑器/对话框等自身画面，无需再猜。
     * 3.5 秒后自动收起；新一轮识别开始前也会收起（防镜像污染）。
     *
     * <p>须在主线程调用；frame 只在本方法内同步生成缩略图，之后调用方可回收。
     */
    public static void showFrameInspect(android.graphics.Bitmap frame,
            int hitX, int hitY, int hitW, int hitH,
            android.graphics.Bitmap tpl, String info) {
        FloatingService s = sInstance;
        if (s == null || frame == null || frame.isRecycled()) {
            return;
        }
        // v2.37.141：目标区域诊断框同样由「目标标记」开关控制
        if (!com.zdjl.auto.util.FeatureSettings.isTargetMarkEnabled(s)) return;
        s.renderFrameInspect(frame, hitX, hitY, hitW, hitH, tpl, info);
    }

    private void renderFrameInspect(android.graphics.Bitmap frame,
                                    int hitX, int hitY, int hitW, int hitH,
                                    android.graphics.Bitmap tpl, String info) {
        hideFrameInspect();
        // 帧缩略图（等比，宽 110dp）+ 红框标命中位置
        int thumbW = dp(110);
        int thumbH = Math.max(1, frame.getHeight() * thumbW / frame.getWidth());
        android.graphics.Bitmap thumb = android.graphics.Bitmap.createBitmap(
                thumbW, thumbH, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(thumb);
        canvas.drawBitmap(frame, null,
                new android.graphics.Rect(0, 0, thumbW, thumbH), null);
        try {
            android.graphics.Paint red = new android.graphics.Paint();
            red.setStyle(android.graphics.Paint.Style.STROKE);
            red.setStrokeWidth(Math.max(2, thumbW / 80));
            red.setColor(0xFFFF5252);
            float kx = thumbW / (float) frame.getWidth();
            float ky = thumbH / (float) frame.getHeight();
            canvas.drawRect(hitX * kx, hitY * ky,
                    (hitX + hitW) * kx, (hitY + hitH) * ky, red);
        } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignore);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(10);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(0xF0101418);
        box.setBackground(bg);

        TextView infoView = new TextView(this);
        infoView.setText(info);
        infoView.setTextColor(0xFF9ADBB2);
        infoView.setTextSize(11);
        box.addView(infoView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(
                thumbW, LinearLayout.LayoutParams.WRAP_CONTENT);
        imgLp.topMargin = dp(6);
        ImageView shotView = new ImageView(this);
        shotView.setImageBitmap(thumb);
        row.addView(shotView, imgLp);
        if (tpl != null && !tpl.isRecycled()) {
            ImageView tplView = new ImageView(this);
            tplView.setImageBitmap(tpl);
            tplView.setMaxWidth(dp(60));
            tplView.setMaxHeight(dp(60));
            tplView.setAdjustViewBounds(true);
            LinearLayout.LayoutParams tplLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            tplLp.leftMargin = dp(10);
            row.addView(tplView, tplLp);
        }
        box.addView(row);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = getStatusBarHeight() + dp(96);
        try {
            windowManager.addView(box, lp);
        } catch (Exception e) {
            thumb.recycle();
            return;
        }
        inspectRoot = new android.widget.FrameLayout(this);
        // 用一个容器占位持有引用（box 本身直接挂窗口）
        inspectRoot.setTag(box);
        INSPECT_HANDLER.removeCallbacks(INSPECT_HIDER);
        INSPECT_HANDLER.postDelayed(INSPECT_HIDER, 3500);
    }

    private static final android.os.Handler INSPECT_HANDLER =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /** 收起命中帧检查窗（新一轮识别开始前调用，防被镜像进截屏）。 */
    public static void hideFrameInspect() {
        FloatingService s = sInstance;
        if (s == null) {
            return;
        }
        s.hideFrameInspectInner();
    }

    private void hideFrameInspectInner() {
        INSPECT_HANDLER.removeCallbacks(INSPECT_HIDER);
        if (inspectRoot != null && inspectRoot.getTag() instanceof View) {
            try {
                windowManager.removeView((View) inspectRoot.getTag());
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        }
        inspectRoot = null;
    }

    /** 十字准星 + 圆圈，标出点击落点。 */
    private class HitMarkView extends View {
        private final android.graphics.Paint ring = new android.graphics.Paint();
        private final android.graphics.Paint cross = new android.graphics.Paint();

        HitMarkView(android.content.Context c, int color) {
            super(c);
            ring.setStyle(android.graphics.Paint.Style.STROKE);
            ring.setStrokeWidth(dp(3));
            ring.setAntiAlias(true);
            ring.setColor(color);
            cross.setStyle(android.graphics.Paint.Style.STROKE);
            cross.setStrokeWidth(dp(2));
            cross.setAntiAlias(true);
            cross.setColor(color);
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - dp(3);
            canvas.drawCircle(cx, cy, r, ring);
            float arm = r * 0.6f;
            canvas.drawLine(cx - r, cy, cx - r + arm, cy, cross);
            canvas.drawLine(cx + r, cy, cx + r - arm, cy, cross);
            canvas.drawLine(cx, cy - r, cx, cy - r + arm, cross);
            canvas.drawLine(cx, cy + r, cx, cy + r - arm, cross);
        }
    }

    private void renderImageDiag(String text) {
        if (diagRoot == null) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setPadding(dp(14), dp(7), dp(14), dp(7));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(0xE6222A2E);
            box.setBackground(bg);
            diagText = new TextView(this);
            diagText.setTextColor(0xFF9ADBB2);
            diagText.setTextSize(12);
            diagText.setMaxLines(2);
            box.addView(diagText);
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    // NOT_TOUCHABLE：完全不拦截，脚本继续对下层界面操作
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            // 统一放顶部中央：诊断条只在匹配结果时出现（轮询期间不显示），
            // 此时截屏已结束，不存在镜像污染问题
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = getStatusBarHeight() + dp(44);
            try {
                windowManager.addView(box, lp);
            } catch (Exception e) {
                return;
            }
            diagRoot = box;
        }
        diagText.setText(text);
    }

    /** 确定：把对话框里的值写回节点并落库。 */
    /** v2.35.14 选择文件前：把面板已填参数快照写回节点（重建面板可恢复）。 */
    void snapshotCfgToAction() {
        Action a = configAction;
        if (a == null) {
            return;
        }
        if (cfgText != null) {
            a.setText(textOr(cfgText, a.getText()));
        }
        if (cfgText2 != null) {
            a.setText2(textOr(cfgText2, a.getText2()));
        }
        if (cfgListKey != null) {
            a.setPickList(textOr(cfgListKey, a.getPickList()));
        }
        if (cfgText3 != null) {
            a.setText3(textOr(cfgText3, a.getText3()));
        }
        if (cfgNodeCountVar != null) {
            a.setNodeCountVar(textOr(cfgNodeCountVar, a.getNodeCountVar()));
        }
        if (cfgNodeAllVar != null) {
            a.setNodeAllVar(textOr(cfgNodeAllVar, a.getNodeAllVar()));
        }
        // v2.35.15 Excel 行/列双框合并回 pickList
        if (cfgExcelRow != null && cfgExcelCol != null) {
            String r = textOr(cfgExcelRow, "");
            String c = textOr(cfgExcelCol, "");
            a.setPickList(r.trim() + "," + c.trim());
        }
        if (cfgOpSpinner != null) {
            a.setOp(cfgOpSpinner.getSelectedItemPosition());
        }
        if (dftTargetOverride != Integer.MIN_VALUE) {
            a.setTargetIndex(dftTargetOverride);
        } else if (cfgTargetSpinner != null) {
            a.setTargetIndex(cfgTargetSpinner.getSelectedItemPosition());
        }
        if (cfgNodeIndex != null) {
            a.setNodeIndex(parseIntOr(cfgNodeIndex, a.getNodeIndex()));
        }
        if (cfgDuration != null) {
            a.setDuration(parseLongOr(cfgDuration, a.getDuration()));
        }
    }

                            /** 白底圆角弹窗背景。 */
    private android.graphics.drawable.GradientDrawable roundBoxBg() {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(dp(16));
        return g;
    }

    private static int parseIntSafeUi(String s) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }


    /** 关闭对话框并丢弃暂存。 */
    void closeNodeConfig() {
        if (!pendingHookStack.isEmpty()) {
            // 正在编辑监听子动作：取消即返回上层配置（不写回）
            Object[] fr = pendingHookStack.pop();
            Action parent = (Action) fr[0];
            int pIdx = (Integer) fr[1];
            removeNodeConfigOverlayOnly();
            configAction = parent;
            configIndex = pIdx;
            buildNodeConfigDialog();
            return;
        }
        removeNodeConfigOverlayOnly();
        configAction = null;
        configIndex = -1;
        dlgX1 = dlgY1 = dlgX2 = dlgY2 = null;
        dlgMultiPts = null;
        dlgClickMulti = null;
        pickMultiMode = false;
        pickMultiList.clear();
        coordsInputMode = false;
        cdType = null;
        cdMenu = 0;
        lsHooks = null;
        lsMenu = 0;
        closeListenWindow();
    }

    // ---------------------------------------------- 运行条件独立弹窗（照官方独立窗口形态）

    /** 运行条件弹窗独立窗口（不与节点配置窗口共用，避免互相冲掉内容）。 */
    private FrameLayout condWinRoot;
    private WindowManager.LayoutParams condWinParams;
    /** 条件类型暂存；null=首次打开需从 configAction 预填。 */
    Integer cdType;
    /** 暂存：文字/时间/模板路径/色值（按条件类型复用）。 */
    String cdText;
    /** 暂存：相似度/容差/次数/概率/秒数/特征类型。 */
    Integer cdNum;
    Integer cdRetryLimit;
    Integer cdRetryInterval;
    int[] cdRegion;
    /** 弹窗内容模式：false=编辑器，1=条件类型列表，2=限制区域菜单。 */
    int cdMenu;
    /** 进屏幕拾取/框选前关了条件窗，回来要重开。 */
    boolean cdReopen;

    /** 打开「运行条件」独立弹窗（首次从 configAction 预填，再开保留上次编辑）。 */
    void openCondWindow() {
        if (configAction == null) {
            return;
        }
        if (cdType == null) {
            Action a = configAction;
            cdType = Math.max(0, a.getCondType());
            cdText = a.getCondText();
            cdNum = a.getCondNum();
            cdRetryLimit = a.getRetryLimit();
            cdRetryInterval = a.getRetryInterval();
            cdRegion = parseRegionStr(a.getCondRegion());
            cdMenu = 0;
        }
        buildCondWindow();
    }

    void closeCondWindow() {
        if (condWinRoot != null) {
            try {
                windowManager.removeView(condWinRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            condWinRoot = null;
        }
    }

    private FrameLayout ensureCondWindow() {
        if (condWinRoot != null) {
            return condWinRoot;
        }
        condWinRoot = new FrameLayout(this);
        condWinRoot.setBackgroundColor(0x59000000);
        condWinRoot.setClickable(true);
        condWinRoot.setOnClickListener(v -> {
            closeCondWindow();
            buildNodeConfigDialog();
        });
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        condWinParams = new WindowManager.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        condWinParams.softInputMode =
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        try {
            windowManager.addView(condWinRoot, condWinParams);
        } catch (Exception e) {
            condWinRoot = null;
            return null;
        }
        return condWinRoot;
    }

    /** 构建「运行条件」弹窗内容：条件类型列表 / 参数编辑器 / 限制区域菜单。 */
    void buildCondWindow() {
        FrameLayout root = ensureCondWindow();
        if (root == null || configAction == null || cdType == null) {
            return;
        }
        root.removeAllViews();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(14));
        cardBg.setColor(0xFFFFFFFF);
        card.setBackground(cardBg);
        card.setClickable(true);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.requestFocus();

        TextView title = new TextView(this);
        title.setText("运行条件");
        title.setTextColor(0xDE000000);
        title.setTextSize(15);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(10));
        card.addView(title);

        if (cdMenu == 1) {
            buildCondTypeList(card);
        } else if (cdMenu == 2) {
            buildCondRegionMenu(card);
        } else {
            buildCondEditor(card);
        }

        addCardToOverlay(root, card, null, 0);
    }

    /** 条件类型选择列表。 */
    private void buildCondTypeList(LinearLayout card) {
        card.addView(makeHintText("选择条件类型"));
        for (int i = 0; i < Action.COND_TYPES.length; i++) {
            final int idx = i;
            TextView row = makeMenuRow(Action.COND_TYPES[i]);
            if (idx == cdType) {
                row.setTextColor(0xFF3D6BFB);
            }
            row.setOnClickListener(v -> {
                cdType = idx;
                cdMenu = 0;
                cdText = null;
                cdNum = null;
                buildCondWindow();
            });
            card.addView(row);
        }
        TextView back = makeMenuRow("返回");
        back.setOnClickListener(v -> {
            cdMenu = 0;
            buildCondWindow();
        });
        card.addView(back);
    }

    /** 限制区域选择菜单（出现图片/颜色/控件）。 */
    private void buildCondRegionMenu(LinearLayout card) {
        card.addView(makeHintText("限制条件查找的区域。不设置则为全屏查找"));
        TextView full = makeMenuRow("全屏查找");
        full.setOnClickListener(v -> {
            cdRegion = null;
            cdMenu = 0;
            buildCondWindow();
        });
        card.addView(full);
        TextView custom = makeMenuRow(cdRegion != null
                ? "自定义区域 (" + cdRegion[0] + "," + cdRegion[1]
                + "-" + cdRegion[2] + "," + cdRegion[3] + ")，重新框选"
                : "自定义区域（屏幕框选）");
        custom.setOnClickListener(v -> {
            condRegionPickPending = true;
            cdReopen = true;
            closeCondWindow();
            runCaptureFlow(
                    () -> startImagePick(MODE_PICK_REGION),
                    () -> {
                        try {
                            android.content.Intent it =
                                    new android.content.Intent(
                                            FloatingService.this,
                                            com.zdjl.auto.ui
                                                    .PickImageProxyActivity.class);
                            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                            startActivity(it);
                        } catch (Exception ex) {
                            condRegionPickPending = false;
                            cdReopen = false;
                            toast("无法打开录屏授权页面");
                            openCondWindow();
                        }
                    });
        });
        card.addView(custom);
        TextView back = makeMenuRow("返回");
        back.setOnClickListener(v -> {
            cdMenu = 0;
            buildCondWindow();
        });
        card.addView(back);
    }

    /** 各条件类型的参数编辑器 + 重复检查 + 限制区域 + 取消/确定。 */

    /** 弹窗底部：取消 / 确定。 */
    LinearLayout makeCondBtnRow() {
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        btnRow.setLayoutParams(lp);

        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextColor(0xDE000000);
        cancel.setTextSize(13);
        cancel.setGravity(Gravity.CENTER);
        cancel.setHeight(dp(38));
        cancel.setBackground(boxBg());
        cancel.setOnClickListener(v -> {
            // v2.22.5：子菜单（条件类型/区域等）显示中，取消先回运行条件主界面
            if (cdMenu != 0) {
                cdMenu = 0;
                buildCondWindow();
            } else {
                closeCondWindow();
                buildNodeConfigDialog();
            }
        });
        cancel.setLayoutParams(new LinearLayout.LayoutParams(0, dp(38), 1f));
        btnRow.addView(cancel);

        TextView ok = new TextView(this);
        ok.setText("确定");
        ok.setTextColor(0xFFFFFFFF);
        ok.setTextSize(13);
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        ok.setGravity(Gravity.CENTER);
        GradientDrawable okBg = new GradientDrawable();
        okBg.setCornerRadius(dp(19));
        okBg.setColor(0xFF3D6BFB);
        ok.setBackground(okBg);
        ok.setLayoutParams(new LinearLayout.LayoutParams(0, dp(38), 1f));
        ok.setPadding(0, 0, 0, 0);
        ((LinearLayout.LayoutParams) ok.getLayoutParams()).leftMargin = dp(10);
        ok.setOnClickListener(v -> confirmCondWindow());
        btnRow.addView(ok);
        return btnRow;
    }

    /** 确定：把弹窗暂存写回 configAction 并刷新节点配置弹窗。 */
    private void confirmCondWindow() {
        Action a = configAction;
        if (a == null || cdType == null) {
            closeCondWindow();
            buildNodeConfigDialog();
            return;
        }
        int ct = Math.max(0, Math.min(Action.COND_TYPES.length - 1, cdType));
        a.setCondType(ct);
        boolean useText = ct == 1 || ct == 2 || ct == 3 || ct == 6 || ct == 8;
        a.setCondText(useText ? (cdText == null || cdText.trim().isEmpty()
                ? null : cdText.trim()) : null);
        boolean useNum = ct == 2 || ct == 3 || ct == 4 || ct == 5
                || ct == 7 || ct == 8;
        a.setCondNum(useNum && cdNum != null && cdNum > 0 ? cdNum : 0);
        if (ct == 1 || ct == 2 || ct == 3 || ct == 8) {
            a.setRetryLimit(cdRetryLimit != null && cdRetryLimit > 0
                    ? cdRetryLimit : 0);
            a.setRetryInterval(cdRetryInterval != null
                    && cdRetryInterval > 0 ? cdRetryInterval : 1000);
        }
        if (ct == 2 || ct == 3 || ct == 8) {
            a.setCondRegion(cdRegion == null ? null
                    : cdRegion[0] + "," + cdRegion[1]
                    + "," + cdRegion[2] + "," + cdRegion[3]);
        }
        closeCondWindow();
        buildNodeConfigDialog();
    }

    /** 带监听的文本输入（变更即写暂存）。 */
    EditText cdEditText(String initial,
            java.util.function.Consumer<String> setter) {
        EditText et = makeTextEdit(initial);
        et.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                setter.accept(s.toString());
            }
        });
        return et;
    }

    /** 带监听的数字输入（非法输入忽略）。 */
    EditText cdNumEdit(int initial,
            java.util.function.Consumer<Integer> setter) {
        EditText et = cdEditText(String.valueOf(initial), s -> {
            try {
                setter.accept(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
        }
        });
        return et;
    }

    /** 全宽拾取按钮（模板拾取等）。 */
    TextView cdGrabButton(String text, Runnable action) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextColor(0xFF3D6BFB);
        btn.setTextSize(12.5f);
        btn.setTypeface(null, android.graphics.Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setHeight(dp(34));
        btn.setBackground(boxBg());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(34));
        lp.bottomMargin = dp(8);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(v -> action.run());
        return btn;
    }

    // ---------------------------------------------- 监听动作独立弹窗（照官方 7 时机钩子）

    /** 监听动作 7 个运行时机。 */
    // v2.37.30：时机名统一收敛到 Action.LISTEN_AT_NAMES（9 时机，新增重试前/后）
    private static final String[] LISTEN_ATS = Action.LISTEN_AT_NAMES;


    /** 「监听动作」弹窗独立窗口。 */
    private FrameLayout listenWinRoot;
    private WindowManager.LayoutParams listenWinParams;
    /** 7 个时机的监听子动作暂存。 */
    private Action[] lsHooks;
    /** 弹窗内容模式：0=时机列表，1=子动作类型选择，2=子动作参数。 */
    private int lsMenu;
    private int lsEditIdx = -1;
    /** 复制监听配置：来源时机（v2.24.6）。 */
    private int lsCopySrc = -1;
    /** v2.37.30 跨节点复制的勾选状态（下标对应 editScript.getActions()）。 */
    private boolean[] lsCopyTargets;
    /** v2.24.25：监听子动作编辑父链栈（支持无限嵌套）。元素 {parent, parentConfigIndex, slot}。 */
    final java.util.Deque<Object[]> pendingHookStack = new java.util.ArrayDeque<>();

    /** 打开「监听动作」弹窗（首次从 configAction 预填）。 */
    void openListenWindow() {
        if (configAction == null) {
            return;
        }
        // v2.24.25：无条件重读（嵌套编辑时 configAction 可能已切到上层钩子）
        // v2.37.30：用原始钩子（含停用态），UI 才能显示/切换停用开关
        lsHooks = listenHooksRaw();
        lsMenu = 0;
        buildListenWindow();
    }

    private void closeListenWindow() {
        if (listenWinRoot != null) {
            try {
                windowManager.removeView(listenWinRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            listenWinRoot = null;
        }
    }

    private FrameLayout ensureListenWindow() {
        if (listenWinRoot != null) {
            return listenWinRoot;
        }
        listenWinRoot = new FrameLayout(this);
        listenWinRoot.setBackgroundColor(0x59000000);
        listenWinRoot.setClickable(true);
        listenWinRoot.setOnClickListener(v -> {
            closeListenWindow();
            buildNodeConfigDialog();
        });
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        listenWinParams = new WindowManager.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        listenWinParams.softInputMode =
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        try {
            windowManager.addView(listenWinRoot, listenWinParams);
        } catch (Exception e) {
            listenWinRoot = null;
            return null;
        }
        return listenWinRoot;
    }

    /** 构建「监听动作」弹窗内容。 */
    private void buildListenWindow() {
        FrameLayout root = ensureListenWindow();
        if (root == null || configAction == null || lsHooks == null) {
            return;
        }
        root.removeAllViews();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(14));
        cardBg.setColor(0xFFFFFFFF);
        card.setBackground(cardBg);
        card.setClickable(true);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.requestFocus();

        TextView title = new TextView(this);
        title.setText("监听动作");
        title.setTextColor(0xDE000000);
        title.setTextSize(15);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(8));
        card.addView(title);

        if (lsMenu == 1) {
            buildListenKindList(card);
        } else if (lsMenu == 3) {
            buildListenCopySrcList(card);
        } else if (lsMenu == 4) {
            buildListenCopyDstList(card);
        } else if (lsMenu == 5) {
            buildListenCopyNodeList(card);
        } else {
            buildListenSlotList(card);
        }

        addCardToOverlay(root, card, null, 0);
    }

    /** 时机列表：7 个时机 + 各自的监听子动作摘要。 */
    private void buildListenSlotList(LinearLayout card) {
        card.addView(makeHintText(
                "设置运行时的监听动作。监听的动作会在当前动作运行中的指定时机插入运行。点击各行设置。"));
        // v2.22.6：执行条件入口（原配置窗口行已移除，并入这里）
        LinearLayout cRow = makeConfigRow("执行条件");
        TextView cVal = new TextView(this);
        cVal.setText(configAction.condSummary()
                + (configAction.retrySummary() != null
                        ? " · " + configAction.retrySummary() : ""));
        cVal.setTextColor(configAction.getCondType() > 0
                ? 0xFF3D6BFB : 0x8A000000);
        cVal.setTextSize(12);
        cVal.setGravity(Gravity.CENTER);
        cVal.setBackground(boxBg());
        cVal.setPadding(dp(14), dp(7), dp(14), dp(7));
        cVal.setOnClickListener(v -> {
            closeListenWindow();
            openCondWindow();
        });
        cRow.addView(cVal);
        card.addView(cRow);
        for (int i = 0; i < Action.LISTEN_SLOTS; i++) {
            final int idx = i;
            Action h = lsHooks[i];
            boolean off = configAction.isListenHookOff(idx);
            LinearLayout row = makeConfigRow(LISTEN_ATS[i]);
            TextView val = new TextView(this);
            if (h == null) {
                val.setText("未设置");
                val.setTextColor(0x8A000000);
            } else {
                String brief = h.getType().getLabel();
                if (h.getText() != null && !h.getText().isEmpty()) {
                    String t = h.getText();
                    brief += " " + (t.length() > 8
                            ? t.substring(0, 8) + "…" : t);
                }
                // v2.37.30：停用态灰显并标注
                if (off) {
                    brief += "（已停用）";
                    val.setTextColor(0x61000000);
                } else {
                    val.setTextColor(0xFF3D6BFB);
                }
                val.setText(brief);
            }
            val.setTextSize(12);
            val.setGravity(Gravity.CENTER);
            val.setBackground(boxBg());
            val.setPadding(dp(14), dp(7), dp(14), dp(7));
            val.setOnClickListener(v -> {
                lsEditIdx = idx;
                Action cur = lsHooks[idx];
                if (cur != null) {
                    // v2.24.26：已设置直接进完整编辑（照官方），长按仍是清除
                    editListenHookWith(cur);
                } else {
                    lsMenu = 1;
                    buildListenWindow();
                }
            });
            // v2.24.6：长按清除该时机的监听动作
            val.setOnLongClickListener(v -> {
                if (lsHooks[idx] != null) {
                    lsHooks[idx] = null;
                    configAction.setListenHook(idx, null);
                    toast("已清除「" + LISTEN_ATS[idx] + "」监听");
                    buildListenWindow();
                }
                return true;
            });
            row.addView(val);
            // v2.37.30：停用/启用开关（调试时临时关掉某个钩子不必删除重配）
            if (h != null) {
                TextView toggle = new TextView(this);
                toggle.setText(off ? "启用" : "停用");
                toggle.setTextSize(11);
                toggle.setTypeface(null, android.graphics.Typeface.BOLD);
                toggle.setGravity(Gravity.CENTER);
                toggle.setPadding(dp(10), dp(7), dp(10), dp(7));
                toggle.setTextColor(off ? 0xFF2E7D32 : 0x8A000000);
                toggle.setBackground(boxBg());
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT);
                tlp.leftMargin = dp(6);
                toggle.setLayoutParams(tlp);
                toggle.setOnClickListener(v -> {
                    boolean nowOff = !configAction.isListenHookOff(idx);
                    configAction.setListenHookOff(idx, nowOff);
                    lsHooks = listenHooksRaw();
                    persistEditScript(nowOff
                            ? "已停用「" + LISTEN_ATS[idx] + "」监听"
                            : "已启用「" + LISTEN_ATS[idx] + "」监听");
                    buildListenWindow();
                });
                row.addView(toggle);
            }
            card.addView(row);
        }
        card.addView(makeHintText(
                "「动作运行失败后」在动作执行出错时触发；「动作运行继续后」设置了则替代「运行失败后」。"
                        + "长按右侧值可清除该时机监听；重试前/后在「重复检查」每轮前后触发。"));
        // v2.24.6：复制监听配置到其他时机
        TextView copyRow = makeMenuRow("复制监听配置到…");
        copyRow.setOnClickListener(v -> {
            lsMenu = 3;
            buildListenWindow();
        });
        card.addView(copyRow);
        // v2.37.30：跨节点复制——把当前节点的全部钩子复制给脚本里其他节点
        TextView copyNodeRow = makeMenuRow("复制监听配置到其他节点…");
        copyNodeRow.setOnClickListener(v -> {
            lsMenu = 5;
            buildListenWindow();
        });
        card.addView(copyNodeRow);
        TextView done = new TextView(this);
        done.setText("完成");
        done.setTextColor(0xFFFFFFFF);
        done.setTextSize(13);
        done.setTypeface(null, android.graphics.Typeface.BOLD);
        done.setGravity(Gravity.CENTER);
        done.setHeight(dp(38));
        GradientDrawable doneBg = new GradientDrawable();
        doneBg.setCornerRadius(dp(19));
        doneBg.setColor(0xFF3D6BFB);
        done.setBackground(doneBg);
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(38));
        doneLp.topMargin = dp(12);
        done.setLayoutParams(doneLp);
        done.setOnClickListener(v -> {
            closeListenWindow();
            buildNodeConfigDialog();
        });
        card.addView(done);
    }

    /** 复制监听配置：选择来源时机（v2.24.6）。 */
    private void buildListenCopySrcList(LinearLayout card) {
        card.addView(makeHintText("复制监听配置：选择来源时机"));
        for (int i = 0; i < Action.LISTEN_SLOTS; i++) {
            final int idx = i;
            Action h = lsHooks[i];
            TextView row = makeMenuRow(LISTEN_ATS[i]
                    + (h == null ? "（未设置）"
                        : "（" + h.getType().getLabel() + "）"));
            row.setOnClickListener(v -> {
                lsCopySrc = idx;
                lsMenu = 4;
                buildListenWindow();
            });
            card.addView(row);
        }
        TextView back = makeMenuRow("取消");
        back.setOnClickListener(v -> {
            lsMenu = 0;
            buildListenWindow();
        });
        card.addView(back);
    }

    /** 复制监听配置：选择目标时机并写入（复制副本，避免共享对象）。 */
    private void buildListenCopyDstList(LinearLayout card) {
        card.addView(makeHintText(
                "把「" + LISTEN_ATS[lsCopySrc] + "」的监听复制到…"));
        Action src = lsHooks[lsCopySrc];
        for (int i = 0; i < Action.LISTEN_SLOTS; i++) {
            final int idx = i;
            if (idx == lsCopySrc) {
                continue;
            }
            TextView row = makeMenuRow(LISTEN_ATS[i]);
            row.setOnClickListener(v -> {
                if (src != null) {
                    Action cp = src.copy();
                    lsHooks[idx] = cp;
                    configAction.setListenHook(idx, cp);
                }
                toast("已复制到「" + LISTEN_ATS[idx] + "」");
                lsMenu = 0;
                buildListenWindow();
            });
            card.addView(row);
        }
        TextView back = makeMenuRow("取消");
        back.setOnClickListener(v -> {
            lsMenu = 0;
            buildListenWindow();
        });
        card.addView(back);
    }

    /** 读取原始钩子数组（含停用态，供 UI 显示与切换）。 */
    private Action[] listenHooksRaw() {
        Action[] arr = new Action[Action.LISTEN_SLOTS];
        for (int i = 0; i < Action.LISTEN_SLOTS; i++) {
            arr[i] = configAction.listenHookRawAt(i);
        }
        return arr;
    }

    /**
     * v2.37.30 跨节点复制：把当前节点已设置的全部监听钩子（副本）写到
     * 勾选的其他节点上。高频场景——"每个识别节点失败后都提示"，一次配置
     * 全员生效，不必逐节点重复配。
     */
    private void buildListenCopyNodeList(LinearLayout card) {
        if (editScript == null || editScript.getActions() == null) {
            lsMenu = 0;
            buildListenWindow();
            return;
        }
        int hasHooks = configAction.listenCount();
        card.addView(makeHintText(hasHooks > 0
                ? "把当前节点的 " + hasHooks + " 个监听钩子复制到勾选的节点（覆盖其已有钩子）"
                : "当前节点没有已设置的监听钩子"));
        if (lsCopyTargets == null
                || lsCopyTargets.length != editScript.getActions().size()) {
            lsCopyTargets = new boolean[editScript.getActions().size()];
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        java.util.List<Action> acts = editScript.getActions();
        for (int i = 0; i < acts.size(); i++) {
            if (acts.get(i) == configAction) {
                continue; // 跳过当前节点自身
            }
            final int idx = i;
            TextView row = makeMenuRow((lsCopyTargets[i] ? "☑ " : "☐ ")
                    + (i + 1) + ". " + acts.get(i).getType().getLabel()
                    + " " + briefText(acts.get(i).getSummary()));
            row.setOnClickListener(v -> {
                lsCopyTargets[idx] = !lsCopyTargets[idx];
                buildListenWindow();
            });
            box.addView(row);
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(300));
        slp.topMargin = dp(6);
        scroll.setLayoutParams(slp);
        scroll.addView(box);
        card.addView(scroll);
        TextView apply = makeMenuRow("复制到勾选节点");
        apply.setOnClickListener(v -> {
            int n = 0;
            for (int i = 0; i < acts.size(); i++) {
                if (!lsCopyTargets[i] || acts.get(i) == configAction) {
                    continue;
                }
                for (int s = 0; s < Action.LISTEN_SLOTS; s++) {
                    Action src = configAction.listenHookRawAt(s);
                    if (src != null) {
                        acts.get(i).setListenHook(s, src.copy());
                    } else {
                        acts.get(i).setListenHook(s, null);
                    }
                }
                n++;
            }
            if (n > 0) {
                persistEditScript("已把监听配置复制到 " + n + " 个节点");
            } else {
                toast("未勾选任何节点");
            }
            lsCopyTargets = null;
            lsMenu = 0;
            buildListenWindow();
        });
        card.addView(apply);
        TextView back = makeMenuRow("取消");
        back.setOnClickListener(v -> {
            lsCopyTargets = null;
            lsMenu = 0;
            buildListenWindow();
        });
        card.addView(back);
    }

    /** 摘要截断（跨节点复制列表用）。 */
    private static String briefText(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 14 ? s.substring(0, 14) + "…" : s;
    }

    /** 子动作类型选择（完整动作列表，照官方）。 */
    private void buildListenKindList(LinearLayout card) {
        card.addView(makeHintText("「" + LISTEN_ATS[lsEditIdx]
                + "」要运行的监听动作，选择动作类型"));
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        for (Action.ActionType t : Action.ActionType.values()) {
            if (t == Action.ActionType.COMMENT
                    || t == Action.ActionType.LOOP_START
                    || t == Action.ActionType.LOOP_END
                    || t == Action.ActionType.BREAK) {
                continue;
            }
            final Action.ActionType ft = t;
            TextView row = makeMenuRow(t.getLabel());
            row.setOnClickListener(v -> {
                lsMenu = 0;
                editListenHookWith(defaultHookAction(ft));
            });
            box.addView(row);
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(300));
        slp.topMargin = dp(6);
        scroll.setLayoutParams(slp);
        scroll.addView(box);
        card.addView(scroll);
        TextView back = makeMenuRow("返回");
        back.setOnClickListener(v -> {
            lsMenu = 0;
            buildListenWindow();
        });
        card.addView(back);
    }

    /** 监听子动作默认参数（常用类型给合理初值）。 */
    private static Action defaultHookAction(Action.ActionType type) {
        Action a = new Action(type);
        switch (type) {
            case CLICK:
            case SHELL_CLICK:
            case LONG_CLICK:
                a.setX1(540);
                a.setY1(1200);
                break;
            case SWIPE:
                a.setX1(540);
                a.setY1(1200);
                a.setX2(540);
                a.setY2(600);
                a.setDuration(300);
                break;
            case WAIT:
                a.setDuration(1000);
                break;
            case TOAST:
                a.setText("监听提示");
                break;
            case SET_VAR:
                a.setText("变量名");
                a.setText2("值");
                break;
            case FIND_NODE:
            case FIND_IMAGE:
            case FIND_COLOR:
            case WAIT_COND:
                a.setDuration(5000);
                break;
            case FOR_EACH:
                a.setText("列表变量名");
                a.setText2("item");
                break;
            case OCR_TEXT:
            case OCR_FIND:
                a.setDuration(5000);
                break;
            default:
                break;
        }
        return a;
    }

    /** v2.24.26：钩子动作类型选择弹窗（原地切换类型，保留描述与嵌套监听）。 */
    private FrameLayout typePickRoot;

    private void closeTypePicker() {
        if (typePickRoot != null) {
            try {
                windowManager.removeView(typePickRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            typePickRoot = null;
        }
    }

    void showHookTypePicker() {
        closeTypePicker();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xB3000000);
        root.setClickable(true);
        root.setOnClickListener(v -> closeTypePicker());
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(0xFFFFFFFF);
        card.setBackground(bg);
        card.setClickable(true);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                dp(300), FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        root.addView(card, clp);
        TextView title = new TextView(this);
        title.setText("选择动作类型");
        title.setTextColor(0xDE000000);
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(8));
        card.addView(title);
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.setVerticalScrollBarEnabled(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        for (Action.ActionType t : Action.ActionType.values()) {
            if (t == Action.ActionType.COMMENT
                    || t == Action.ActionType.LOOP_START
                    || t == Action.ActionType.LOOP_END
                    || t == Action.ActionType.BREAK) {
                continue;
            }
            final Action.ActionType ft = t;
            TextView row = makeMenuRow(t.getLabel());
            row.setOnClickListener(v -> {
                // 原地切换类型：新默认参数，保留描述与已配的嵌套监听
                Action nt = defaultHookAction(ft);
                nt.setListen(configAction.getListen());
                configAction = nt;
                closeTypePicker();
                buildNodeConfigDialog();
            });
            box.addView(row);
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(320));
        slp.topMargin = dp(4);
        sc.setLayoutParams(slp);
        sc.addView(box);
        card.addView(sc);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        try {
            windowManager.addView(root, lp);
            typePickRoot = root;
        } catch (Exception e) {
            toast("无法打开类型选择");
        }
    }

    /** 进入监听子动作编辑：复用节点配置对话框（编辑完写回钩子槽位）。v2.24.25：父链入栈支持嵌套。 */
    private void editListenHookWith(Action hook) {
        pendingHookStack.push(new Object[]{configAction, configIndex, lsEditIdx});
        configAction = hook;
        configIndex = -1;
        closeListenWindow();
        buildNodeConfigDialog();
    }


    /** 仅移除覆盖层（拾取流程需要保留 configAction 状态）。 */
    void removeNodeConfigOverlayOnly() {
        // 配置对话框在独立窗口：直接关窗（状态由调用方决定保留或清理）
        closeAddDialog();
        closeCondWindow();
        closeListenWindow();
        closeTypePicker();
        cfgParamBox = null;
        cfgX1 = cfgY1 = cfgX2 = cfgY2 = cfgDuration = cfgText = cfgText2 = null;
        cfgNodeIndex = null;
        cfgExcelRow = cfgExcelCol = null;
        dlgNodePath = null;
        dlgNodeSubText = null;
        dlgSW = dlgSH = dlgAppWin = null;
        cfgSimilarity = null;
        cfgPressMs = null;
        cfgJitter = null;
        cfgActDelay = null;
        cfgDblGap = null;
        cfgPressure = null;
        cfgTouchSize = null;
        cfgTapCount = null;
        cfgMultiNth = null;
        cfgMultiPick = null;
        cfgFilterContrast = null;
        cfgFilterThreshold = null;
        cfgFilterBandLo = null;
        cfgFilterBandHi = null;
        cfgFilterMask = null;
    }

    // ------------------------------------------------------------ 添加节点弹窗（照官方：选择菜单 → 选择功能 → 参数配置）

    /**
     * 独立弹窗窗口（全屏半透明层）：与主窗口尺寸完全解耦——主窗口再小，
     * 「选择菜单」「选择功能」弹窗也按自身固定尺寸居中完整显示。
     * focusable + NOT_TOUCH_MODAL：窗口外触摸穿透，点空白处关闭。
     */
    FrameLayout ensureAddDialogWindow() {
        if (addDialogRoot != null) {
            addDialogRoot.removeAllViews();
            return addDialogRoot;
        }
        addDialogRoot = new FrameLayout(this);
        // v2.37.94 取消遮罩：背景透明，弹窗卡片直接浮在当前画面上，
        // 背景不变暗；窗口仍全屏可点，点空白处关闭弹窗
        addDialogRoot.setBackgroundColor(0x00000000);
        addDialogRoot.setClickable(true);
        addDialogRoot.setOnClickListener(v -> closeAddDialog());
        addDialogRoot.setFocusable(true);
        addDialogRoot.setFocusableInTouchMode(true);
        // 返回键关闭弹窗
        addDialogRoot.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK
                    && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                closeAddDialog();
                return true;
            }
            return false;
        });
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        addDialogParams = new WindowManager.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        // 键盘弹出时压缩窗口（全屏），卡片保持居中可见
        addDialogParams.softInputMode =
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED;
        try {
            windowManager.addView(addDialogRoot, addDialogParams);
        } catch (Exception e) {
            addDialogRoot = null;
            return null;
        }
        return addDialogRoot;
    }

    /** 关闭独立弹窗窗口。 */
    void closeAddDialog() {
        // v2.24.19：拾取模式下弹窗被关（含背景误触）且没有待确认的选中时，
        // 解除框线冻结，避免拾取层卡在冻结状态不再刷新
        if (nodePickRoot != null && pickSelNode == null) {
            pickFramesFrozen = false;
        }
        if (addDialogRoot != null) {
            try {
                windowManager.removeView(addDialogRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            addDialogRoot = null;
        }
    }

    /** 弹窗卡片固定宽度：窄屏自适应，宽屏封顶 300dp。 */
    int addDialogCardWidth() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return Math.min(dm.widthPixels - dp(32), dp(300));
    }

    /**
     * 弹窗一「选择菜单」：添加单个节点 / 从剪切板插入 / 继续录制 + 取消。
     * 照官方视频 1000934850.mp4 的居中弹窗形态（独立窗口，固定宽度）。
     */

    /**
     * 卡片装进独立弹窗窗口：固定宽度（addDialogCardWidth）居中，内容自然高度
     * 超过屏高 60% 时收缩卡片内部滚动区（contentScroll）并固定卡片高度——
     * 标题与底部按钮恒定可见。contentScroll 传 null 则只做整卡外层滚动兜底。
     *
     * @param maxScroll 内容区高度上限（px），&lt;=0 表示不设上限
     */
    void addCardToOverlay(FrameLayout overlay, LinearLayout card,
            ScrollView contentScroll, int maxScroll) {
        // 外层滚动壳：内容区收缩到下限仍放不下（极小屏）时的最后兜底
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        FrameLayout holder = new FrameLayout(this);
        scroll.addView(holder, new ScrollView.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        int cardW = addDialogCardWidth();
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                cardW, FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;

        if (contentScroll != null) {
            contentScroll.setLayoutParams(new LinearLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT));
            card.measure(
                    View.MeasureSpec.makeMeasureSpec(cardW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int viewport = Math.max((int) (dm.heightPixels * 0.6f), dp(120));
            if (card.getMeasuredHeight() > viewport) {
                int deficit = card.getMeasuredHeight() - viewport;
                int scrollNow = contentScroll.getMeasuredHeight();
                int newScroll = Math.max(dp(80), scrollNow - deficit);
                if (maxScroll > 0) {
                    newScroll = Math.min(newScroll, maxScroll);
                }
                // 保留原 margin，仅收缩高度
                LinearLayout.LayoutParams scrollLp =
                        new LinearLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT, newScroll);
                Object oldLp = contentScroll.getLayoutParams();
                if (oldLp instanceof LinearLayout.LayoutParams) {
                    scrollLp.leftMargin = ((LinearLayout.LayoutParams) oldLp).leftMargin;
                    scrollLp.topMargin = ((LinearLayout.LayoutParams) oldLp).topMargin;
                    scrollLp.rightMargin = ((LinearLayout.LayoutParams) oldLp).rightMargin;
                    scrollLp.bottomMargin = ((LinearLayout.LayoutParams) oldLp).bottomMargin;
                }
                contentScroll.setLayoutParams(scrollLp);
                cardLp.height = viewport;
            }
        }

        holder.addView(card, cardLp);
        overlay.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    /** 白色圆角卡片背景。 */
    // ---------------- Material Design 3 design tokens（以应用主色 #2D7DFA 推导） ----------------
    private static final int MD3_PRIMARY = 0xFF2D7DFA;              // primary
    private static final int MD3_ON_PRIMARY = 0xFFFFFFFF;           // onPrimary
    private static final int MD3_SECONDARY_CONTAINER = 0xFFE1E7F2;  // secondaryContainer
    private static final int MD3_ON_SECONDARY = 0xFF1A1C22;         // onSecondaryContainer
    private static final int MD3_SURFACE = 0xFFF9FAFD;              // surface（弹窗卡片）
    static final int MD3_SURFACE_VARIANT = 0xFFE7EAF2;      // surfaceVariant（chip/宫格项）
    private static final int MD3_OUTLINE = 0xFFC3C7CF;              // outlineVariant（输入框描边）

    /** MD3 ripple：涟漪包圆角背景，触压有 MD3 状态层反馈。 */
    private android.graphics.drawable.Drawable md3Ripple(GradientDrawable bg) {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33000000), bg, null);
    }

    /** MD3 filled button：primary 底 + onPrimary 字 + full pill 圆角。 */
    private GradientDrawable md3FilledBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(MD3_PRIMARY);
        return bg;
    }

    /** MD3 tonal button：secondaryContainer 底 + onSecondaryContainer 字。 */
    private GradientDrawable md3TonalBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(MD3_SECONDARY_CONTAINER);
        return bg;
    }

    /** MD3 outlined 输入框：surface 底 + 1.5dp outline 描边 + 12dp 圆角。 */
    private GradientDrawable md3OutlinedBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(MD3_SURFACE);
        bg.setStroke(dp(1), MD3_OUTLINE);
        return bg;
    }

    GradientDrawable dialogCardBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));   // MD3 大圆角
        bg.setColor(MD3_SURFACE);
        return bg;
    }

    /** MD3 按钮：primary=filled（主操作），否则 tonal（次要操作），pill 圆角+涟漪。 */
    TextView makeDialogButton(String text, boolean primary) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextSize(13.5f);
        btn.setGravity(Gravity.CENTER);
        btn.setHeight(dp(44));
        if (primary) {
            btn.setBackground(md3Ripple(md3FilledBg()));
            btn.setTextColor(MD3_ON_PRIMARY);
            btn.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        } else {
            btn.setBackground(md3Ripple(md3TonalBg()));
            btn.setTextColor(MD3_ON_SECONDARY);
        }
        return btn;
    }

    /**
     * 弹窗二「选择功能」：深色面板，分组标题（蓝竖条）+ 三列图标项，单选后点
     * 「确定」创建节点并直接进入参数配置对话框。
     */
    /**
     * 弹窗二「选择功能」：深色面板，分组标题（蓝竖条）+ 三列图标项，单选后点
     * 「确定」创建节点并直接进入参数配置对话框。独立窗口 + 固定尺寸：
     * 宽 300dp 封顶，高屏高 55% 封顶，超出部分分组区内部滚动，标题与
     * 取消/确定恒定完整可见，不随主窗口大小变化。
     */

    /** 选择功能确定：按类型构造默认节点 → 落库 → 直接进入参数配置对话框。 */
    void createNodeAndConfigure(Action.ActionType type) {
        if (editScript == null) {
            return;
        }
        Action a = new Action(type);
        switch (type) {
            case CLICK:
                a.setX1(540);
                a.setY1(1200);
                break;
            case SHELL_CLICK:
                a.setX1(540);
                a.setY1(1200);
                break;
            case MULTI_CLICK:
                a.setX1(540);
                a.setY1(1200);
                break;
            case LONG_CLICK:
                a.setX1(540);
                a.setY1(1200);
                a.setDuration(1000);
                break;
            case SWIPE:
                a.setX1(540);
                a.setY1(1200);
                a.setX2(540);
                a.setY2(600);
                a.setDuration(300);
                break;
            case WAIT:
                a.setDuration(1000);
                break;
            case FIND_NODE:
                a.setDuration(5000);
                a.setNodeIndex(1);
                break;
            case FIND_COLOR:
                a.setDuration(5000);
                a.setSimilarity(30);
                a.setText("#FFFFFF");
                break;
            case LOOP_START:
                a.setDuration(10);
                break;
            case WAIT_COND:
                a.setDuration(5000);
                a.setSimilarity(80);
                break;
            case RANDOM_CLICK:
                a.setX1(0);
                a.setY1(0);
                a.setX2(720);
                a.setY2(1600);
                break;
            case RANDOM_WAIT:
                a.setX1(200);
                a.setDuration(1000);
                break;
            case HTTP:
                a.setText("https://");
                break;
            case OCR_TEXT:
            case OCR_FIND:
                a.setDuration(5000);
                break;
            default:
                break;
        }
        // 新增节点默认前置等待 500ms（照官方：新节点行下自动出现「⏱ 等待: 500ms」）
        a.setPreWaitMin(500);
        a.setPreWaitMax(500);
        editScript.getActions().add(a);
        int index = editScript.getActions().size() - 1;
        persistEditScript("已添加「" + type.getLabel() + "」节点");
        closeAddDialog();
        renderEditNodes();
        openNodeConfig(a, index);
    }

    /** 从剪切板插入：文本 → 输入节点，并进入配置对话框编辑。 */
    void addNodeFromClipboard() {
        if (editScript == null) {
            return;
        }
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        CharSequence text = null;
        if (cm != null && cm.hasPrimaryClip()
                && cm.getPrimaryClip() != null
                && cm.getPrimaryClip().getItemCount() > 0) {
            text = cm.getPrimaryClip().getItemAt(0).getText();
        }
        if (text == null || text.length() == 0) {
            toast("剪贴板为空");
            return;
        }
        Action a = new Action(Action.ActionType.INPUT);
        a.setText(text.toString());
        editScript.getActions().add(a);
        int index = editScript.getActions().size() - 1;
        persistEditScript("已从剪贴板插入节点");
        closeAddDialog();
        renderEditNodes();
        openNodeConfig(a, index);
    }

    // ------------------------------------------------------------ 应用选择弹窗

    void showAppPickerDialog() {
        showAppPickerDialog(0);
    }

    /** 应用选择弹窗（独立二级覆盖层，叠在参数配置对话框上方，不影响其状态）。
     *  @param target 0=打开应用节点；1=图片识别场景门控 */
    void showAppPickerDialog(int target) {
        if (configAction == null) {
            return;
        }
        appPickTarget = target;
        // 独立窗口：与配置对话框同一窗口，覆盖其内容，选完重建配置对话框
        FrameLayout root = ensureAddDialogWindow();
        if (root == null) {
            return;
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(dialogCardBg());
        card.setClickable(true);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);

        TextView title = new TextView(this);
        title.setText("选择应用");
        title.setTextColor(0xDE000000);
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(dp(2), 0, 0, dp(8));
        card.addView(title);

        appPickSearch = new EditText(this);
        appPickSearch.setHint("请输入需要搜索的应用名称");
        appPickSearch.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        appPickSearch.setMaxLines(1);
        appPickSearch.setTextSize(12);
        appPickSearch.setPadding(dp(12), 0, dp(12), 0);
        appPickSearch.setBackground(boxBg());
        card.addView(appPickSearch, new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(38)));

        // 网格区固定高度内滚动（屏高 50%、上限 280dp）：异步加载完列表后
        // 卡片高度不变，标题/搜索/取消恒可见
        ScrollView gridScroll = new ScrollView(this);
        gridScroll.setVerticalScrollBarEnabled(false);
        appPickGrid = new LinearLayout(this);
        appPickGrid.setOrientation(LinearLayout.VERTICAL);
        gridScroll.addView(appPickGrid, new ScrollView.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int gridH = Math.min(dp(280), Math.max(dp(100), (int) (dm.heightPixels * 0.5f)));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, gridH);
        scrollLp.topMargin = dp(8);
        card.addView(gridScroll, scrollLp);

        TextView cancel = makeDialogButton("取消", false);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(38));
        cancelLp.topMargin = dp(10);
        cancel.setLayoutParams(cancelLp);
        cancel.setOnClickListener(v -> buildNodeConfigDialog());
        card.addView(cancel);

        addCardToOverlay(root, card, gridScroll, dp(280));

        appPickSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                renderAppPickGrid();
            }
        });

        loadAppsIfNeeded();
        renderAppPickGrid();
    }

    /** 按搜索词渲染应用弹窗网格（三列，图标 + 名称），点击回填包名。 */
    private void renderAppPickGrid() {
        if (appPickGrid == null) {
            return;
        }
        appPickGrid.removeAllViews();
        String keyword = appPickSearch.getText() == null ? ""
                : appPickSearch.getText().toString().trim().toLowerCase(Locale.ROOT);

        List<AppEntry> filtered = new ArrayList<>();
        for (AppEntry e : allApps) {
            if (keyword.isEmpty()
                    || e.label.toLowerCase(Locale.ROOT).contains(keyword)
                    || e.pkg.toLowerCase(Locale.ROOT).contains(keyword)) {
                filtered.add(e);
            }
        }
        if (filtered.isEmpty()) {
            appPickGrid.addView(makeSecondaryText(appsLoaded ? "没有匹配的应用" : "正在加载应用…"));
            return;
        }

        int columns = 3;
        LinearLayout row = null;
        for (int i = 0; i < filtered.size(); i++) {
            final AppEntry entry = filtered.get(i);
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                appPickGrid.addView(row);
            }

            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(4), dp(8), dp(4), dp(8));
            cell.setBackground(touchRipple());
            cell.setOnClickListener(v -> {
                // 写回节点并重建配置对话框（app picker 与配置卡片同窗口）
                if (appPickTarget == 1) {
                    // v2.24.57 场景门控：只取包名，不写节点 text
                    dlgGatePkg = entry.pkg;
                    toast("已限定界面：" + entry.label);
                } else if (configAction != null) {
                    configAction.setText(entry.pkg);
                    toast("已选择：" + entry.label);
                }
                appPickGrid = null;
                appPickSearch = null;
                buildNodeConfigDialog();
            });

            android.widget.ImageView icon = new android.widget.ImageView(this);
            icon.setImageDrawable(entry.icon);
            LinearLayout.LayoutParams iconLp =
                    new LinearLayout.LayoutParams(dp(34), dp(34));
            icon.setLayoutParams(iconLp);
            cell.addView(icon);

            TextView label = new TextView(this);
            label.setText(entry.label);
            label.setTextColor(0xDE000000);
            label.setTextSize(9.5f);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            cell.addView(label);

            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i % columns > 0) {
                cellLp.leftMargin = dp(4);
            }
            cell.setLayoutParams(cellLp);
            row.addView(cell);
        }
    }

    // ------------------------------------------------------------ 对话框视图工具

    /** 配置对话框行：label 占左（weight=1），右侧控件由调用方追加。 */
    /** v2.29.8 配置面板分组小标题：灰色小字 + 细分隔线。 */
    LinearLayout makeSection(String label) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, dp(2));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFF8A93A0);
        tv.setTextSize(11);
        tv.setLetterSpacing(0.08f);
        box.addView(tv);
        View line = new View(this);
        line.setBackgroundColor(0x14000000);
        box.addView(line, new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return box;
    }

    LinearLayout makeConfigRow(String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xDE000000);
        tv.setTextSize(12.5f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tv.setLayoutParams(lp);
        row.addView(tv);
        return row;
    }

    /**
     * v2.24.38：配置分组折叠（控件识别等长面板）。
     * 生成「▸ 标题 …… 摘要」表头 + 内容容器；行直接 addView 进返回的容器。
     * 点击表头切换展开/收起（整窗重建）。
     *
     * @param gi 分组索引（对应 nodeGrpOpen 下标）
     */
    LinearLayout nodeGroup(String title, String summary, int gi) {
        return nodeGroup(title, summary, nodeGrpOpen, gi);
    }

    /**
     * v2.24.60：nodeGroup 指定状态数组版（点击回调切换传入的数组，
     * 图片识别面板用 imgGrpOpen 独立状态）。
     */
    LinearLayout nodeGroup(String title, String summary,
            boolean[] grpOpen, int gi) {
        boolean open = gi >= 0 && gi < grpOpen.length && grpOpen[gi];
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(boxBg());
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.setOnClickListener(v -> {
            grpOpen[gi] = !grpOpen[gi];
            buildNodeConfigDialog();
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(6);
        header.setLayoutParams(hlp);
        cfgParamBox.addView(header);

        TextView arrow = new TextView(this);
        arrow.setText(open ? "▾" : "▸");
        arrow.setTextColor(0xFF3D6BFB);
        arrow.setTextSize(12);
        arrow.setPadding(0, 0, dp(6), 0);
        header.addView(arrow);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(0xDE000000);
        t.setTextSize(13);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(t);

        TextView s = new TextView(this);
        s.setText(summary == null || summary.isEmpty() ? " " : summary);
        s.setTextColor(0x99000000);
        s.setTextSize(11);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        s.setGravity(Gravity.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                0, FrameLayout.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = dp(10);
        s.setLayoutParams(slp);
        header.addView(s);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), 0, dp(2), 0);
        box.setVisibility(open ? LinearLayout.VISIBLE : LinearLayout.GONE);
        cfgParamBox.addView(box);
        return box;
    }

    /** v2.24.60 「ⓘ」说明按钮：点击弹说明气泡，替代面板里的长段 hint。 */
    TextView makeHelpBtn(String text) {
        TextView b = new TextView(this);
        b.setText("ⓘ");
        b.setTextColor(0xFF3D6BFB);
        b.setTextSize(12);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(6), dp(2), dp(2), dp(2));
        b.setOnClickListener(v -> {
            android.app.AlertDialog d =
                    new android.app.AlertDialog.Builder(FloatingService.this)
                            .setTitle("说明")
                            .setMessage(text)
                            .setPositiveButton("知道了", null)
                            .create();
            showOverlayDialog(d);
        });
        return b;
    }

    /** v2.24.60 行内小标签（双列排布用，无 weight）。 */
    TextView makeInlineLabel(String text, int leftMarginDp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xDE000000);
        tv.setTextSize(12.5f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(leftMarginDp);
        tv.setLayoutParams(lp);
        return tv;
    }

    /**
     * v2.24.63 滑杆调节行：标签 + [开/关] + SeekBar + 数值。
     * hasOff 时 value=min-1（约定 -1）表示关：滑杆禁用置灰，
     * 开关切回开时填 defVal。拖动结束回调刷新（重建子页刷新预览）。
     */
    LinearLayout makeSliderRow(String label, int min, int max,
            int value, boolean hasOff, int defVal,
            java.util.function.IntConsumer set) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        row.addView(makeInlineLabel(label, 0));
        final boolean off = hasOff && value < min;
        TextView val = new TextView(this);
        val.setText(off ? "关" : String.valueOf(value));
        val.setTextColor(0xDE000000);
        val.setTextSize(12);
        val.setGravity(Gravity.END);
        if (hasOff) {
            TextView sw = makeToggleBtn(!off, "开", "关");
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            swLp.leftMargin = dp(6);
            sw.setLayoutParams(swLp);
            sw.setOnClickListener(v -> {
                set.accept(off ? defVal : min - 1);
                showImageFilterChooser(); // 重建（容差带上限行联动等）
            });
            row.addView(sw);
        }
        android.widget.SeekBar bar = new android.widget.SeekBar(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        barLp.leftMargin = dp(8);
        bar.setLayoutParams(barLp);
        bar.setMax(max - min);
        bar.setProgress(off ? 0 : Math.max(min, Math.min(max, value)) - min);
        bar.setEnabled(!off);
        bar.setAlpha(off ? 0.4f : 1f);
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(
                dp(44), LinearLayout.LayoutParams.WRAP_CONTENT);
        valLp.leftMargin = dp(4);
        val.setLayoutParams(valLp);
        bar.setOnSeekBarChangeListener(
                new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar s,
                    int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int v = min + progress;
                set.accept(v);
                val.setText(String.valueOf(v));
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar s) {
                if (s.getAlpha() < 1f) {
                    s.setEnabled(true);
                    s.setAlpha(1f);
                }
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar s) {
                // 松手才重建刷新滤镜预览，拖动过程不卡顿
                showImageFilterChooser();
            }
        });
        row.addView(bar);
        row.addView(val);
        return row;
    }

    /** 控件包一层 weight=1，占行内剩余宽度。 */
    View wrapWeight(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, dp(32), 1f);
        lp.leftMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    EditText makeNumEdit(long value) {
        EditText e = new EditText(this);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setText(String.valueOf(value));
        e.setTextColor(0xDE000000);
        e.setTextSize(12);
        e.setGravity(Gravity.CENTER);
        e.setPadding(dp(12), 0, dp(12), 0);
        e.setBackground(md3OutlinedBg());
        return e;
    }

    EditText makeTextEdit(String value) {
        EditText e = new EditText(this);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        e.setText(value == null ? "" : value);
        e.setTextColor(0xDE000000);
        e.setTextSize(12);
        e.setHintTextColor(0x61000000);
        e.setPadding(dp(12), 0, dp(12), 0);
        e.setBackground(md3OutlinedBg());
        // v2.24.94 记录最后聚焦的输入框，供「{{}}」插入变量按钮定位
        e.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                lastVarTarget = e;
            }
        });
        return e;
    }

    /** v2.24.94 最后聚焦的参数输入框（插入变量目标）。 */
    EditText lastVarTarget;

    /** v2.35.0 列表操作：字典键 / CSV 行,列 输入框。 */
    EditText cfgListKey;

    /** v2.24.94 变量候选弹窗：脚本节点定义 + 引擎运行变量 + 内置系统变量。 */

    GradientDrawable boxBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        bg.setColor(0x0F1F2429);
        return bg;
    }

    /** 纯色圆角背景（开关按钮高亮用）。 */
    private GradientDrawable roundBg(int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        bg.setColor(color);
        return bg;
    }

    TextView makeMenuRow(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xDE000000);
        tv.setTextSize(13);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(dp(8), 0, dp(8), 0);
        tv.setHeight(dp(40));
        tv.setBackground(touchRipple());
        return tv;
    }

    /**
     * v2.24.41：目标任务选择菜单——列出全部脚本名，点选回填输入框。
     */
    void showTaskPicker(EditText target) {
        cfgMenuMode = true;
        if (cfgCondRowView != null) {
            cfgCondRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgListenRowView != null) {
            cfgListenRowView.setVisibility(LinearLayout.GONE);
        }
        if (cfgParamBox == null) {
            return;
        }
        cfgParamBox.removeAllViews();
        cfgParamBox.addView(makeHintText("选择目标任务，点击自动回填名称。"));
        TaskRunner.run(() -> ScriptRepository.get(this).getAllScripts(),
                list -> {
                    if (cfgParamBox == null || !cfgMenuMode) {
                        return;
                    }
                    for (Script s : list) {
                        String name = s.getName();
                        TextView row = makeMenuRow("📄 " + name);
                        row.setOnClickListener(v -> {
                            target.setText(name);
                            cfgMenuMode = false;
                            if (cfgCondRowView != null) {
                                cfgCondRowView.setVisibility(
                                        LinearLayout.VISIBLE);
                            }
                            if (cfgListenRowView != null) {
                                cfgListenRowView.setVisibility(
                                        LinearLayout.VISIBLE);
                            }
                            buildNodeConfigDialog();
                        });
                        cfgParamBox.addView(row);
                    }
                    TextView back = makeMenuRow("返回");
                    back.setOnClickListener(v -> {
                        cfgMenuMode = false;
                        if (cfgCondRowView != null) {
                            cfgCondRowView.setVisibility(LinearLayout.VISIBLE);
                        }
                        if (cfgListenRowView != null) {
                            cfgListenRowView.setVisibility(LinearLayout.VISIBLE);
                        }
                        buildNodeConfigDialog();
                    });
                    cfgParamBox.addView(back);
                });
    }

    /** v2.24.41：菜单分组小标题。 */
    private TextView makeMenuSection(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0x99000000);
        tv.setTextSize(11);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setPadding(dp(8), dp(10), dp(8), dp(2));
        return tv;
    }

    /** v2.24.41：标题 + 灰字副标题的菜单行（整行可点）。 */
    private LinearLayout makeMenuSubRow(String title, String sub) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(touchRipple());
        box.setPadding(dp(8), dp(7), dp(8), dp(7));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(0xDE000000);
        t.setTextSize(13);
        box.addView(t);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(0x61000000);
        s.setTextSize(11);
        box.addView(s);
        return box;
    }

    /** v2.24.41：菜单行选中态——标题标蓝加粗。 */
    private void markMenuSelected(LinearLayout row) {
        if (row.getChildAt(0) instanceof TextView) {
            TextView t = (TextView) row.getChildAt(0);
            t.setTextColor(0xFF3D6BFB);
            t.setTypeface(null, android.graphics.Typeface.BOLD);
        }
    }

    TextView makeHintText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0x61000000);
        tv.setTextSize(11);
        tv.setPadding(0, dp(4), 0, dp(4));
        return tv;
    }

    // ------------------------------------------------------------ 屏幕坐标拾取

    /**
     * 收起面板，在全屏透明层上拾取坐标：点击/长按取 1 个点，滑动取 2 个点
     * （起点 → 终点）。拾取点会画蓝色圆点标记，完成后回填参数表单并恢复面板。
     */
    @SuppressLint("ClickableViewAccessibility")

    /** v2.31.4 拾取层专用 WindowManager：优先无障碍服务（支持覆盖状态栏）。 */
    android.view.WindowManager pickWm() {
        ZdjlAccessibilityService as = ZdjlAccessibilityService.get();
        if (as != null) {
            return (android.view.WindowManager) as.getSystemService(WINDOW_SERVICE);
        }
        return windowManager;
    }

    /** 拾取层上的一次点击：第一个点做标记，按类型决定是否继续取终点。 */
    void onPickTouched(int x, int y) {
        if (pickRoot == null) {
            return;
        }
        if (!pickHaveFirst) {
            pickX1 = x;
            pickY1 = y;
            pickHaveFirst = true;
            addPickMark(x, y);
            // 表单模式下滑动需要取第二个点；对话框模式每次只取一个点
            boolean needSecond = pickType == Action.ActionType.SWIPE && !pickForDialog;
            if (needSecond) {
                if (pickTipText != null) pickTipText.setText("再点击屏幕拾取滑动终点"); // v2.37.46 提示条已取消
                return;
            }
            finishPick(-1, -1);
        } else {
            addPickMark(x, y);
            finishPick(x, y);
        }
    }

    /** 在拾取位置画一个蓝色圆点标记。 */
    /** v2.30.7 更新实时坐标气泡位置与文本（并记录为待确认坐标）。 */
    void updateLivePick(int x, int y) {
        if (pickLiveDot == null) {
            return;
        }
        pickLiveDot.setVisibility(View.VISIBLE);
        if (pickLiveLine != null) {
            pickLiveLine.setVisibility(View.VISIBLE);
        }
        if (pickLiveBubble != null) {
            pickLiveBubble.setVisibility(View.VISIBLE);
        }
        int[] scr = screenSize();
        // 白点：中心精确对准坐标
        FrameLayout.LayoutParams dLp =
                (FrameLayout.LayoutParams) pickLiveDot.getLayoutParams();
        dLp.leftMargin = x - dLp.width / 2;
        dLp.topMargin = y - dLp.height / 2;
        pickLiveDot.setLayoutParams(dLp);
        // 竖线：从白点垂下
        if (pickLiveLine != null) {
            FrameLayout.LayoutParams lLp =
                    (FrameLayout.LayoutParams) pickLiveLine
                            .getLayoutParams();
            lLp.leftMargin = x - lLp.width / 2;
            lLp.topMargin = y + dLp.height / 2;
            pickLiveLine.setLayoutParams(lLp);
        }
        // 气泡：竖线末端，水平钳制在屏幕内
        if (pickLiveBubble != null) {
            pickLiveBubble.setText(x + ", " + y);
            FrameLayout.LayoutParams bLp =
                    (FrameLayout.LayoutParams) pickLiveBubble
                            .getLayoutParams();
            int bw = Math.max(pickLiveBubble.getWidth(), dp(100));
            int bx = Math.max(0, Math.min(x - bw / 2, scr[0] - bw));
            bLp.leftMargin = bx;
            // 垂直方向：默认挂竖线末端；超出屏幕底部时翻转到白点上方
            int bh = Math.max(pickLiveBubble.getHeight(), dp(60));
            int byBelow = y + dLp.height / 2 + (pickLiveLine != null
                    ? pickLiveLine.getHeight() : 0);
            if (byBelow + bh > scr[1]) {
                int byAbove = y - dLp.height / 2 - bh;
                bLp.topMargin = Math.max(0, byAbove);
            } else {
                bLp.topMargin = byBelow;
            }
            pickLiveBubble.setLayoutParams(bLp);
        }
        pickPendX = x;
        pickPendY = y;
    }

    /** v2.31.6 无障碍覆盖层原点可能在状态栏下方，raw 坐标需补偿窗口偏移。 */
    float pickAbsX(android.view.MotionEvent ev, View root) {
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        if (ev.getRawX() - ev.getX() == 0) {
            // raw 为窗口相对坐标：补回窗口在屏幕上的偏移
            return ev.getX() + loc[0];
        }
        return ev.getRawX();
    }

    float pickAbsY(android.view.MotionEvent ev, View root) {
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        if (ev.getRawY() - ev.getY() == 0) {
            return ev.getY() + loc[1];
        }
        return ev.getRawY();
    }

    void hideLivePick() {
        if (pickLiveDot != null) {
            pickLiveDot.setVisibility(View.GONE);
        }
        if (pickLiveLine != null) {
            pickLiveLine.setVisibility(View.GONE);
        }
        if (pickLiveBubble != null) {
            pickLiveBubble.setVisibility(View.GONE);
        }
    }

    /** v2.30.8 全屏尺寸（含状态栏与导航栏），用于气泡位置钳制。 */
    int[] screenSize() {
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (wm != null) {
            wm.getDefaultDisplay().getRealMetrics(dm);
        }
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    void addPickMark(int x, int y) {
        if (pickMarkLayer == null) {
            return;
        }
        View dot = new View(this);
        dot.setTag("mark");
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x663D6BFB);
        bg.setStroke(dp(2), 0xFF3D6BFB);
        dot.setBackground(bg);
        int size = dp(26);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        lp.leftMargin = x - size / 2;
        lp.topMargin = y - size / 2;
        pickMarkLayer.addView(dot, lp);
        // v2.33.2 多点模式：标记上叠加顺序序号
        if (pickMultiMode) {
            TextView num = new TextView(this);
            num.setTag("mark");
            num.setText(String.valueOf(pickMultiList.size()));
            num.setTextColor(0xFF1F2933);
            num.setTextSize(11);
            num.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                    dp(16), dp(16));
            nlp.leftMargin = x + size / 2 - dp(8);
            nlp.topMargin = y - size / 2 - dp(8);
            num.setBackground(new GradientDrawable() {{
                setShape(GradientDrawable.OVAL);
                setColor(0xFFE8EBF0);
            }});
            pickMarkLayer.addView(num, nlp);
        }
    }

    /**
     * v2.33.2 多点拾取完成：把已加入的点列（物理屏坐标）写回节点配置
     * 对话框的多点坐标框；开启分辨率自适应时与单点拾取一致转基准落库。
     */
    void finishMultiPick() {
        if (pickMultiList.isEmpty()) {
            toast("还未加入任何点，请先拖动取点后点「＋」");
            return;
        }
        boolean scale = CoordScale.enabled(this) && !CoordScale.isIdentity();
        StringBuilder sb = new StringBuilder();
        for (int[] p : pickMultiList) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(scale ? CoordScale.ux(this, p[0]) : p[0])
                    .append(',')
                    .append(scale ? CoordScale.uy(this, p[1]) : p[1]);
        }
        // v2.33.2 先取局部结果：removePickLayer/unstashPanel 会走节点配置
        // 复位逻辑（dlgMultiPts 置空），不能用字段本身做后续判断/提示
        final String result = sb.toString();
        int count = pickMultiList.size();
        pickMultiMode = false;
        pickMultiList.clear();
        removePickLayer();
        unstashPanel();
        if (panelRoot == null) {
            return;
        }
        pickForDialog = false;
        if (configAction != null) {
            dlgMultiPts = result;
            buildNodeConfigDialog();
            toast("已拾取 " + count + " 点，点确定生效");
        }
    }

    /** 单点类型（点击/长按）拾取完成。 */
    private void finishPick() {
        finishPick(-1, -1);
    }

    /** 拾取完成：移除拾取层，暂存拾取值并重建节点配置对话框。 */
    private void finishPick(int x2, int y2) {
        int x1 = pickX1;
        int y1 = pickY1;
        // v2.34.4 行内定位拾取：结果写回对应点行，不占用 dlg 槽位
        if (pickRowIndex >= 0 && cfgPtsBox != null
                && pickRowIndex < ptRows.size()) {
            boolean sc = CoordScale.enabled(this) && !CoordScale.isIdentity();
            int sx = sc ? CoordScale.ux(this, x1) : x1;
            int sy = sc ? CoordScale.uy(this, y1) : y1;
            // v2.34.9 行支持 "x,y" 与 "x,y>x2,y2"（滑动）两种格式，
            // 行内拾取仅替换起点，保留滑动终点
            java.util.ArrayList<String> rowToks = new java.util.ArrayList<>();
            if (ptsTextCache != null && ptsTextCache.contains(",")) {
                for (String pt : ptsTextCache.split(";")) {
                    if (pt.trim().isEmpty()) {
                        continue;
                    }
                    rowToks.add(pt.trim());
                }
            }
            while (rowToks.size() <= pickRowIndex) {
                rowToks.add("0,0");
            }
            rowToks.set(pickRowIndex, sx + "," + sy
                    + (rowToks.get(pickRowIndex).contains(">")
                            ? ">" + rowToks.get(pickRowIndex)
                                    .split(">")[1] : ""));
            StringBuilder sb = new StringBuilder();
            for (String tok : rowToks) {
                if (sb.length() > 0) {
                    sb.append(';');
                }
                sb.append(tok);
            }
            ptsTextCache = sb.toString();
            // v2.37.48 修复：fillConfigParams 重建对话框时会把 ptsTextCache 清空
            // 回退到 a.getText()（旧坐标），导致行内拾取结果丢失、面板不更新。
            // 与多点拾取一致改用 dlgMultiPts 暂存（fillConfigParams 优先消费它）
            dlgMultiPts = sb.toString();
            final int doneIdx = pickRowIndex;
            pickRowIndex = -1;
            removePickLayer();
            unstashPanel();
            if (panelRoot == null) {
                return;
            }
            pickForDialog = false;
            if (configAction != null) {
                buildNodeConfigDialog();
                toast("已拾取 (" + sx + "," + sy + ") 写回第 "
                        + (doneIdx + 1) + "行，点确定生效");
            }
            return;
        }
        removePickLayer();
        unstashPanel();
        if (panelRoot == null) {
            return;
        }

        // v2.33.1 坐标落库与录制路径对齐：开启「分辨率自适应」时，
        // 拾取到的物理屏坐标须转基准分辨率存储，否则引擎执行时
        // CoordScale.adapt 会再放大一次（双重放大 = 点击偏移）
        boolean scale = CoordScale.enabled(this) && !CoordScale.isIdentity();
        int sx1 = scale ? CoordScale.ux(this, x1) : x1;
        int sy1 = scale ? CoordScale.uy(this, y1) : y1;
        int sx2 = scale && x2 >= 0 ? CoordScale.ux(this, x2) : x2;
        int sy2 = scale && y2 >= 0 ? CoordScale.uy(this, y2) : y2;

        // 节点配置对话框：暂存拾取值，重建对话框显示新坐标
        // 注意：不能走 openNodeConfig——那会把刚暂存的 dlgX1/dlgY1 清空
        if (pickSlot == 2) {
            dlgX2 = sx2 >= 0 ? sx2 : sx1;
            dlgY2 = sy2 >= 0 ? sy2 : sy1;
        } else {
            dlgX1 = sx1;
            dlgY1 = sy1;
        }
        pickForDialog = false;
        if (configAction != null && panelRoot != null) {
            buildNodeConfigDialog();
            ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
            String diag = svc != null ? svc.gestureDiag() : "服务未连";
            toast("已拾取 (" + dlgX1 + "," + dlgY1 + (pickSlot == 2
                    ? " → " + dlgX2 + "," + dlgY2 : "") + ")，点确定生效\n"
                    + "点击诊断: " + diag);
        }
    }

    /**
     * v2.34.9 多指点击预览：不实际点击，按 分组/错峰/按压时长 时序
     * 在各手指位置播放按下(实点)/抬起(闪点消失)动画。
     */
    void previewMultiClick() {
        if (configAction == null) {
            return;
        }
        ptsTextCache = syncPtsText();
        String raw = ptsTextCache == null ? "" : ptsTextCache.trim();
        if (!raw.contains(",")) {
            toast("请先添加手指坐标");
            return;
        }
        int groups = cfgMcGroups != null ? Math.max(1, Math.min(9,
                parseIntOr(cfgMcGroups, 1))) : 1;
        int groupGap = cfgMcGroupGap != null ? parseIntOr(cfgMcGroupGap, 300)
                : 300;
        int pressMin = cfgMcPress != null ? parseIntOr(cfgMcPress, 60) : 60;
        int pressMax = cfgMcPressMax != null
                && parseIntOr(cfgMcPressMax, 0) > pressMin
                ? parseIntOr(cfgMcPressMax, 0) : pressMin;
        int press = pressMin + new java.util.Random()
                .nextInt(Math.max(1, pressMax - pressMin + 1));
        boolean stagger = dlgMcStagger != null && dlgMcStagger == 1;
        java.util.Random rnd = new java.util.Random();
        int n = 0;
        for (String pt : raw.split(";")) {
            if (!pt.trim().isEmpty()) {
                n++;
            }
        }
        int per = (int) Math.ceil((double) n / Math.max(1, groups));
        int idx = 0;
        android.os.Handler h = new android.os.Handler(getMainLooper());
        for (String pt : raw.split(";")) {
            if (pt.trim().isEmpty()) {
                continue;
            }
            String start = pt.contains(">") ? pt.split(">")[0] : pt;
            String[] xy = start.trim().split(",");
            if (xy.length < 2) {
                continue;
            }
            try {
                final int fx = Integer.parseInt(xy[0].trim());
                final int fy = Integer.parseInt(xy[1].trim());
                long delay = (long) (idx / per) * Math.max(0, groupGap)
                        + (stagger ? rnd.nextInt(50) : 0);
                h.postDelayed(() -> flashClickDot(fx, fy), delay);
                h.postDelayed(() -> flashClickDot(fx, fy),
                        delay + Math.max(60, press));
            } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
        }
            idx++;
        }
        toast("预览：绿点=按下位置，共 " + n + " 指 / " + groups + " 组");
    }

    /** 取消拾取：移除拾取层并恢复面板；从对话框进入的拾取，回到对话框。 */
    void cancelPick() {
        boolean wasDialogPick = pickForDialog;
        pickMultiMode = false;
        pickMultiList.clear();
        removePickLayer();
        unstashPanel();
        pickForDialog = false;
        if (wasDialogPick && configAction != null && panelRoot != null) {
            buildNodeConfigDialog();
        }
    }

    private void removePickLayer() {
        if (pickRoot != null) {
            try {
                pickWm().removeView(pickRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            pickRoot = null;
            pickMarkLayer = null;
            pickTipText = null;
        }
    }

    // ------------------------------------------------------------ 任务详情（节点编辑）

    /** 进入任务详情页。 */
    private void enterDetail(Script script) {
        editScript = script;
        switchMode(MODE_DETAIL);
    }

    // ---------------- 批量操作（v2.16.0，照官方「批量编辑」模式） ----------------
    boolean batchMode;
    final java.util.Set<Integer> batchSel = new java.util.HashSet<>();

    /** 重绘节点列表（👁 启停 + ✕ 删除；批量模式下显示勾选与批量操作条）。 */

    /**
     * 拖动排序（经典偏移法）：拖动期间不触发布局——被拖行用 offsetTopAndBottom
     * 直接跟手，跨过相邻行中点时对相邻行做 ±rowH 视觉让位并同步交换数据；
     * 松手重建列表落库。全程无 addView，避免布局重排吃掉跟手位移。
     */
    private final List<View> dragOrder = new ArrayList<>();
    private View dragRow;
    private float dragLastRawY;
    private int dragRowH;

    void attachNodeDrag(View handle, View row) {
        // v2.37.65 照点击助手（ItemTouchHelper）交互重写：
        // 触摸滑过 8dp 才正式起拖；拖起卡片微放大；相邻行按实际高度实时让位；
        // 拖到列表可视区上下边缘时父 ScrollView 自动滚动（速度随超出量变化）；
        // 松手卡片回弹原尺寸并落库重建
        final float[] downRawY = new float[1];
        final boolean[] dragging = new boolean[1];
        handle.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawY[0] = ev.getRawY();
                    dragLastRawY = ev.getRawY();
                    dragging[0] = false;
                    dragRow = null;
                    editNodesList.requestDisallowInterceptTouchEvent(true);
                    return true;

                case MotionEvent.ACTION_MOVE: {
                    if (!dragging[0]) {
                        // 起拖阈值：位移超过 8dp 才算拖动，普通点按不进入排序态
                        if (Math.abs(ev.getRawY() - downRawY[0]) < dp(8)) {
                            return true;
                        }
                        dragging[0] = true;
                        dragRow = row;
                        dragRowH = row.getHeight() > 0 ? row.getHeight() : dp(56);
                        dragOrder.clear();
                        for (int i = 0; i < editNodesList.getChildCount(); i++) {
                            View child = editNodesList.getChildAt(i);
                            // 批量操作条不是节点行，不参与排序（否则索引错位越界）
                            if ("batch_bar".equals(child.getTag())) {
                                continue;
                            }
                            dragOrder.add(child);
                        }
                        row.setElevation(dp(6));
                        row.animate().scaleX(1.02f).scaleY(1.02f)
                                .setDuration(100).start();
                    }
                    float dy = ev.getRawY() - dragLastRawY;
                    dragLastRawY = ev.getRawY();
                    // 钳制不拖出内容区上下边界（配合自动滚动可达任意位置）
                    if (row.getTop() + dy < 0) {
                        dy = -row.getTop();
                    }
                    if (row.getBottom() + dy > editNodesList.getHeight()) {
                        dy = editNodesList.getHeight() - row.getBottom();
                    }
                    row.offsetTopAndBottom(Math.round(dy));

                    // 相邻行实时让位：按被拖行实际高度+上下边距位移（行高不一致也对齐）
                    int shift = dragRowH + dp(10);
                    int pos = dragOrder.indexOf(row);
                    List<Action> acts = editScript.getActions();
                    if (pos > 0) {
                        View above = dragOrder.get(pos - 1);
                        if (row.getTop()
                                < above.getTop() + above.getHeight() * 0.5f) {
                            java.util.Collections.swap(dragOrder, pos, pos - 1);
                            java.util.Collections.swap(acts, pos, pos - 1);
                            above.offsetTopAndBottom(shift);
                        }
                    }
                    if (pos < dragOrder.size() - 1) {
                        View below = dragOrder.get(pos + 1);
                        if (row.getBottom()
                                > below.getTop() + below.getHeight() * 0.5f) {
                            java.util.Collections.swap(dragOrder, pos, pos + 1);
                            java.util.Collections.swap(acts, pos, pos + 1);
                            below.offsetTopAndBottom(-shift);
                        }
                    }

                    // 边缘自动滚动：拖到可视区边缘时滚动父 ScrollView
                    android.view.ViewParent p = editNodesList.getParent();
                    while (p != null
                            && !(p instanceof android.widget.ScrollView)) {
                        p = p.getParent();
                    }
                    if (p != null) {
                        android.widget.ScrollView sv =
                                (android.widget.ScrollView) p;
                        int[] loc = new int[2];
                        row.getLocationInWindow(loc);
                        int[] sloc = new int[2];
                        sv.getLocationInWindow(sloc);
                        int top = sloc[1] + dp(56);
                        int bottom = sloc[1] + sv.getHeight() - dp(56);
                        if (loc[1] < top) {
                            sv.scrollBy(0, -Math.min(dp(14),
                                    top - loc[1]));
                        } else if (loc[1] + row.getHeight() > bottom) {
                            sv.scrollBy(0, Math.min(dp(14),
                                    loc[1] + row.getHeight() - bottom));
                        }
                    }
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (dragging[0] && dragRow == row) {
                        dragRow = null;
                        row.setElevation(0);
                        row.setScaleX(1f);
                        row.setScaleY(1f);
                        persistEditScript("已调整顺序", false);
                        renderEditNodes();
                    }
                    dragging[0] = false;
                    return true;
                }
            }
            return false;
        });
    }

    /** 节点行：类型色序号 + 类型/摘要 + 右侧尾随视图。 */
    View makeNodeRow(Action a, int index, View trailing) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(12), dp(10), dp(12));
        // v2.37.62：节点行照点击助手卡片样式——12dp 圆角、surfaceVariant 浅底、
        // 点击涟漪保留（RippleDrawable 蒙层同形状）
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xFFF0EDF6);
        card.setCornerRadius(dp(12));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(12));
        row.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x2A000000),
                card, mask));
        // v2.37.61：节点行上下留白隔开（原为 0 边距挤在一起）
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(dp(4), dp(5), dp(4), dp(5));
        row.setLayoutParams(rowLp);

        TextView order = new TextView(this);
        order.setText(String.valueOf(index + 1));
        order.setTextColor(0xFFFFFFFF);
        order.setTextSize(11);
        order.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(a.getType().getColor());
        order.setBackground(bg);
        int ball = dp(26);
        LinearLayout.LayoutParams orderLp = new LinearLayout.LayoutParams(ball, ball);
        orderLp.rightMargin = dp(10);
        order.setLayoutParams(orderLp);
        row.addView(order);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        col.setLayoutParams(colLp);

        // 前置等待行（v2.15.3，照官方「⏱ 等待：Xms ✎」）：显示在节点上方，
        // 点一下弹出「设置延迟时间」编辑；内嵌在节点行里不影响拖动排序的子项映射
        LinearLayout pw = new LinearLayout(this);
        pw.setOrientation(LinearLayout.HORIZONTAL);
        pw.setGravity(Gravity.CENTER_VERTICAL);
        ImageView pwIc = new ImageView(this);
        pwIc.setImageResource(R.drawable.ic_act_sched);
        pwIc.setLayoutParams(new LinearLayout.LayoutParams(dp(11), dp(11)));
        pw.addView(pwIc);
        TextView pwT = new TextView(this);
        pwT.setText("等待：" + preWaitLabel(a));
        pwT.setTextColor(a.getPreWaitMin() > 0 ? 0xDE000000 : 0x60000000);
        pwT.setTextSize(10);
        pwT.setPadding(dp(3), 0, 0, 0);
        pw.addView(pwT);
        pw.setPadding(0, 0, 0, dp(3));
        pw.setOnClickListener(v -> showPreWaitEditor(a));
        // v2.37.63：竖向 LinearLayout 子视图默认宽度 MATCH_PARENT，
        // 「等待」行会铺满整行导致点旁边文字也弹出延迟编辑器——收紧为包裹内容
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        pw.setLayoutParams(pwLp);
        col.addView(pw);

        TextView type = new TextView(this);
        type.setText(a.getType().getLabel());
        type.setTextColor(0xDE000000);
        type.setTextSize(12.5f);
        type.setMaxLines(1);
        col.addView(type);

        TextView summary = new TextView(this);
        summary.setText(a.getSummary());
        summary.setTextColor(0x8A000000);
        summary.setTextSize(10.5f);
        summary.setMaxLines(1);
        col.addView(summary);

        row.addView(col);
        if (trailing != null) {
            row.addView(trailing);
        }
        return row;
    }

    // ---------------- 节点菜单（v2.16.1，照官方「节点菜单」弹窗） ----------------

    /** 点击节点弹出的节点菜单：编辑/复制/剪切板/插入/循环/执行/禁用/移动/删除。 */

    /** 节点菜单项分发。 */
    void applyNodeMenu(String key, Action a, int idx) {
        List<Action> acts = editScript.getActions();
        switch (key) {
            case "edit":
                openNodeConfig(a, idx);
                break;
            case "copyNext":
                acts.add(idx + 1, a.copy());
                persistEditScript("已复制并插入到下一条");
                renderEditNodes();
                break;
            case "copyLast":
                acts.add(a.copy());
                persistEditScript("已复制并插入到最后");
                renderEditNodes();
                break;
            case "copyClip":
                try {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(
                                    CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText(
                            "node", a.toJson().toString()));
                    toast("已复制到剪切板");
                } catch (Exception e) {
                    toast("复制失败");
                }
                break;
            case "pasteClip": {
                try {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(
                                    CLIPBOARD_SERVICE);
                    android.content.ClipData clip = cm.getPrimaryClip();
                    String txt = clip != null && clip.getItemCount() > 0
                            ? String.valueOf(clip.getItemAt(0).getText()) : "";
                    if (txt.isEmpty()) {
                        toast("剪切板为空");
                        break;
                    }
                    Action pasted = Action.fromJson(
                            new org.json.JSONObject(txt));
                    acts.add(idx + 1, pasted);
                    persistEditScript("已从剪切板插入");
                    renderEditNodes();
                } catch (Exception e) {
                    toast("剪切板内容不是有效节点");
                }
                break;
            }
            case "insertNew":
                showAddMenuDialog();
                break;
            case "loopN":
                showNumberInputDialog("循环执行次数",
                        "该节点重复执行的次数（1=不循环）",
                        n -> wrapNodeWithLoop(a, idx, n));
                break;
            case "runOne": {
                Script one = new Script("单节点");
                one.getActions().add(a.copy());
                hidePanel();
                ScriptEngine.get(this).start(one, null);
                toast("已执行节点");
                break;
            }
            case "toggle":
                a.setEnabled(!a.isEnabled());
                persistEditScript(a.isEnabled() ? "已启用节点" : "已禁用节点");
                renderEditNodes();
                break;
            case "moveN":
                showNumberInputDialog("移动到第 n 个节点",
                        "输入目标位置序号（1 开始）", n -> {
                            int to = Math.max(1, n) - 1;
                            to = Math.min(to, acts.size() - 1);
                            acts.remove(idx);
                            acts.add(to, a);
                            persistEditScript("已移动节点");
                            renderEditNodes();
                        });
                break;
            case "del":
                acts.remove(idx);
                persistEditScript("已删除节点");
                renderEditNodes();
                break;
            default:
                break;
        }
    }

    /** 「循环执行次数」：用 循环开始/结束 包裹该节点；n<=1 时解除已有包裹。 */
    private void wrapNodeWithLoop(Action a, int idx, int n) {
        List<Action> acts = editScript.getActions();
        int cur = acts.indexOf(a);
        if (cur < 0) {
            return;
        }
        // 已被「循环开始/结束」包裹则先解除
        if (cur > 0 && cur < acts.size() - 1
                && acts.get(cur - 1).getType() == Action.ActionType.LOOP_START
                && acts.get(cur + 1).getType() == Action.ActionType.LOOP_END) {
            acts.remove(cur + 1);
            acts.remove(cur - 1);
            cur = acts.indexOf(a);
        }
        if (n > 1) {
            Action start = new Action(Action.ActionType.LOOP_START);
            start.setDuration(n);
            acts.add(cur, start);
            acts.add(acts.indexOf(a) + 1, new Action(Action.ActionType.LOOP_END));
            persistEditScript("已循环执行 " + n + " 次");
        } else {
            persistEditScript("已解除循环");
        }
        renderEditNodes();
    }

    /** 通用数字输入弹窗（自绘悬浮卡片），确定回调非负整数。 */
    /** 「节点位置」摘要：第一个非空特征值 + 参与匹配的特征标签（照官方样式）。 */
    String nodeLocSummary() {
        String[][] feats = {
                {dlgMatchValue, "文字"}, {dlgNodeId, "ID"}, {dlgNodeClass, "类名"},
                {dlgNodeDesc, "描述"}, {dlgNodePkg, "包名"},
                {dlgNodeDepth != null ? String.valueOf(dlgNodeDepth) : null, "深度"}
        };
        java.util.List<String> labels = new java.util.ArrayList<>();
        String first = null;
        for (String[] f : feats) {
            if (f[0] != null && !f[0].trim().isEmpty()) {
                if (first == null) {
                    first = f[0].trim();
                }
                labels.add(f[1]);
            }
        }
        if (labels.isEmpty()) {
            return "未设置";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < labels.size(); i++) {
            if (i > 0) {
                sb.append("/");
            }
            sb.append(labels.get(i));
        }
        // 摘要值截短，避免撑爆一行（完整值在「节点位置」弹窗里看）
        if (first != null && first.length() > 10) {
            first = first.substring(0, 10) + "…";
        }
        return "节点: " + first + " (" + sb + ")";
    }

    /** v2.22.0：当前生效的识别区域（全屏返回 null）。 */
    private int[] activeRegion() {
        if (dlgRegionFull) {
            return null;
        }
        if (dlgRegionSrc != null && dlgRegionSrc == 1
                && dlgFrameRegion != null) {
            return dlgFrameRegion;
        }
        return dlgRegion;
    }

    /** v2.22.0：识别区域摘要文本。 */
    String activeRegionText() {
        int[] r = activeRegion();
        if (r == null) {
            return "全屏检索";
        }
        String pre = dlgRegionSrc != null && dlgRegionSrc == 1
                && r == dlgFrameRegion ? "自定义:" : "";
        return pre + r[0] + "," + r[1] + "-" + r[2] + "," + r[3];
    }

    /** 「节点位置」多字段弹窗（v2.16.9 照官方）：文字/ID/类名/描述/包名/深度。 */

    /** 数字输入框（内容可能为空，empty 时给空文本而不是默认值）。 */
    EditText makeNumEditSafe(String v) {
        long parsed = 0;
        if (v != null && !v.isEmpty()) {
            try {
                parsed = Long.parseLong(v.trim());
            } catch (NumberFormatException e) {
                parsed = 0;
            }
        }
        EditText et = makeNumEdit(parsed);
        if (v == null || v.isEmpty()) {
            et.setText("");
        }
        return et;
    }

    private void showNumberInputDialog(String title, String hint,
            java.util.function.IntConsumer onOk) {
        FrameLayout root = ensureAddDialogWindow();
        if (root == null) {
            return;
        }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(dialogCardBg());
        card.setClickable(true);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);

        TextView ttl = new TextView(this);
        ttl.setText(title);
        ttl.setTextColor(0xDE000000);
        ttl.setTextSize(14);
        ttl.setTypeface(null, android.graphics.Typeface.BOLD);
        ttl.setPadding(dp(4), 0, 0, dp(10));
        card.addView(ttl);

        TextView hnt = new TextView(this);
        hnt.setText(hint);
        hnt.setTextColor(0x8A000000);
        hnt.setTextSize(10.5f);
        hnt.setPadding(dp(4), 0, 0, dp(8));
        card.addView(hnt);

        EditText in = new EditText(this);
        in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        in.setTextSize(13);
        card.addView(in);

        TextView cancel = makeDialogButton("取消", false);
        TextView ok = makeDialogButton("确定", true);
        LinearLayout.LayoutParams bw = new LinearLayout.LayoutParams(
                0, dp(40), 1f);
        bw.rightMargin = dp(8);
        cancel.setLayoutParams(bw);
        ok.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(14);
        btnRow.setLayoutParams(btnRowLp);
        btnRow.addView(cancel);
        btnRow.addView(ok);
        card.addView(btnRow);

        cancel.setOnClickListener(v -> {
            // v2.23.1：从配置流程打开时，取消回配置窗口
            if (configAction != null) {
                closeAddDialog();
                buildNodeConfigDialog();
            } else {
                closeAddDialog();
            }
        });
        ok.setOnClickListener(v -> {
            try {
                int n = Integer.parseInt(in.getText().toString().trim());
                if (n <= 0) {
                    toast("请输入正整数");
                    return;
                }
                closeAddDialog();
                onOk.accept(n);
            } catch (NumberFormatException e) {
                toast("请输入有效数字");
            }
        });

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        root.addView(card, cardLp);
    }

    /** 批量操作条：全选 + 完成编辑 + 五个批量操作 chip（照官方）。 */
    View makeBatchBar(int total) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(2), dp(2), dp(2), dp(6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        top.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView selAll = new TextView(this);
        selAll.setText(batchSel.size() == total ? "全不选" : "全选");
        selAll.setTextColor(0xDE000000);
        selAll.setTextSize(11);
        selAll.setPadding(dp(8), dp(4), dp(8), dp(4));
        selAll.setOnClickListener(v -> {
            if (batchSel.size() == total) {
                batchSel.clear();
            } else {
                for (int i = 0; i < total; i++) {
                    batchSel.add(i);
                }
            }
            renderEditNodes();
        });
        top.addView(selAll);

        TextView done = new TextView(this);
        done.setText("完成编辑");
        done.setTextColor(0xFFFFFFFF);
        done.setTextSize(11);
        done.setGravity(Gravity.CENTER);
        GradientDrawable doneBg = new GradientDrawable();
        doneBg.setCornerRadius(dp(12));
        doneBg.setColor(0xFF3DDC84);
        done.setBackground(doneBg);
        done.setPadding(dp(12), dp(4), dp(12), dp(4));
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        doneLp.leftMargin = dp(10);
        done.setLayoutParams(doneLp);
        done.setOnClickListener(v -> {
            batchMode = false;
            batchSel.clear();
            renderEditNodes();
        });
        top.addView(done);
        bar.addView(top);

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = dp(6);
        chips.setLayoutParams(chipsLp);

        String[][] ops = {
                {"批量复制", "copy"},
                {"批量延迟", "delay"},
                {"批量耗时", "dur"},
                {"批量删除", "del"},
        };
        for (String[] op : ops) {
            TextView chip = new TextView(this);
            chip.setText(op[0]);
            chip.setTextColor(0xDE000000);
            chip.setTextSize(10);
            chip.setGravity(Gravity.CENTER);
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setCornerRadius(dp(10));
            chipBg.setColor(MD3_SURFACE_VARIANT);
            chip.setBackground(chipBg);
            chip.setPadding(dp(8), dp(5), dp(8), dp(5));
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            chipLp.rightMargin = dp(6);
            chip.setLayoutParams(chipLp);
            String key = op[1];
            chip.setOnClickListener(v -> applyBatchOp(key));
            chips.addView(chip);
        }
        bar.addView(chips);
        bar.setTag("batch_bar");
        return bar;
    }

    /** 批量操作分发（作用于勾选的节点）。 */
    private void applyBatchOp(String key) {
        if (batchSel.isEmpty()) {
            toast("请先勾选节点");
            return;
        }
        List<Action> acts = editScript.getActions();
        List<Integer> sel = new ArrayList<>(batchSel);
        // v2.37.64：过滤越界索引（拖动排序/并发编辑后 batchSel 可能指向已不存在的行）
        sel.removeIf(i -> i < 0 || i >= acts.size());
        if (sel.isEmpty()) {
            toast("勾选的节点已失效，请重新勾选");
            batchSel.clear();
            renderEditNodes();
            return;
        }
        java.util.Collections.sort(sel);
        switch (key) {
            case "copy": {
                // 按原顺序把勾选节点复制一份插到选中块之后
                List<Action> copies = new ArrayList<>();
                for (int idx : sel) {
                    copies.add(acts.get(idx).copy());
                }
                int at = sel.get(sel.size() - 1);
                acts.addAll(at + 1, copies);
                persistEditScript("已复制 " + copies.size() + " 个节点");
                batchMode = false;
                batchSel.clear();
                renderEditNodes();
                break;
            }
            case "del": {
                try {
                    for (int i = sel.size() - 1; i >= 0; i--) {
                        acts.remove((int) sel.get(i));
                    }
                } catch (Throwable t) {
                    // G18: 留痕 + 明确报错，不再静默无反应
                    android.util.Log.w("ZdjlIgnored",
                            "batch del failed: " + t);
                    toast("批量删除失败：" + t.getClass().getSimpleName());
                    return;
                }
                persistEditScript("已删除 " + sel.size() + " 个节点");
                batchMode = false;
                batchSel.clear();
                renderEditNodes();
                break;
            }
            case "delay": {
                showBatchNumberDialog("批量设置等待(ms)", sel);
                break;
            }
            case "dur": {
                showBatchNumberDialog("批量设置耗时(ms)", sel);
                break;
            }
            default:
                break;
        }
    }

    /** 批量数值弹窗：输入毫秒 → 写到勾选节点（等待=前置等待，耗时=duration）。 */
    private void showBatchNumberDialog(String title, List<Integer> sel) {
        boolean isDelay = title.contains("等待");
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(dialogCardBg());
        card.setClickable(true);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);

        TextView ttl = new TextView(this);
        ttl.setText(title);
        ttl.setTextColor(0xDE000000);
        ttl.setTextSize(14);
        ttl.setTypeface(null, android.graphics.Typeface.BOLD);
        ttl.setPadding(dp(4), 0, 0, dp(12));
        card.addView(ttl);

        TextView hint = new TextView(this);
        hint.setText("作用于已勾选的 " + sel.size() + " 个节点");
        hint.setTextColor(0x8A000000);
        hint.setTextSize(10.5f);
        hint.setPadding(dp(4), 0, 0, dp(8));
        card.addView(hint);

        EditText in = new EditText(this);
        in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        in.setTextSize(13);
        in.setHint("如 500");
        card.addView(in);

        TextView cancel = makeDialogButton("取消", false);
        TextView ok = makeDialogButton("确定", true);
        LinearLayout.LayoutParams bw = new LinearLayout.LayoutParams(
                0, dp(40), 1f);
        bw.rightMargin = dp(8);
        cancel.setLayoutParams(bw);
        ok.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(14);
        btnRow.setLayoutParams(btnRowLp);
        btnRow.addView(cancel);
        btnRow.addView(ok);
        card.addView(btnRow);

        cancel.setOnClickListener(v -> closeAddDialog());
        ok.setOnClickListener(v -> {
            try {
                int ms = Integer.parseInt(in.getText().toString().trim());
                if (ms < 0) {
                    ms = 0;
                }
                List<Action> acts = editScript.getActions();
                for (int idx : sel) {
                    Action a = acts.get(idx);
                    if (isDelay) {
                        a.setPreWaitMin(ms);
                        a.setPreWaitMax(ms);
                    } else {
                        a.setDuration(ms);
                    }
                }
                closeAddDialog();
                persistEditScript(isDelay ? "已批量设置等待" : "已批量设置耗时");
                batchMode = false;
                batchSel.clear();
                renderEditNodes();
            } catch (NumberFormatException e) {
                toast("请输入有效数字");
            }
        });

        FrameLayout root = ensureAddDialogWindow();
        if (root == null) {
            return;
        }
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        root.addView(card, cardLp);
    }

    /** 编辑结果即时落库（后台线程），失败仅打日志不打断 UI。 */
    void persistEditScript(String successMsg) {
        persistEditScript(successMsg, true);
    }

    // ------------------------------------------------ 前置等待（v2.15.3，照官方）

    /** 前置等待的展示文案：「50-500ms」（随机）或「5ms」（固定）。 */
    private static String preWaitLabel(Action a) {
        int min = a.getPreWaitMin();
        int max = a.getPreWaitMax();
        if (min <= 0) return "未设置";
        return max > min ? min + "-" + max + "ms" : min + "ms";
    }

    /**
     * 「设置延迟时间」弹窗（照官方）：单个毫秒输入 + 「使用随机延迟时间」开关，
     * 开启后变 最小-最大 两个输入框；确定写回节点并刷新，清除移除前置等待。
     */

    /** 保存编辑中的脚本；showToast=false 时不弹成功提示（如删除节点）。 */
    void persistEditScript(String successMsg, boolean showToast) {
        Script snapshot = editScript;
        if (snapshot == null) {
            return;
        }
        TaskRunner.run(() -> {
            ScriptRepository.get(this).save(snapshot);
            return true;
        }, ok -> {
            if (showToast && panelShown) {
                toast(successMsg);
            }
        });
    }

    int parseIntOr(EditText e, int def) {
        String s = e.getText().toString().trim();
        return s.isEmpty() ? def : Integer.parseInt(s);
    }

    long parseLongOr(EditText e, long def) {
        String s = e.getText().toString().trim();
        return s.isEmpty() ? def : Long.parseLong(s);
    }

    String textOr(EditText e, String def) {
        String s = e.getText().toString().trim();
        return s.isEmpty() ? def : s;
    }

    // ------------------------------------------------------------ 应用选择器

    /** 首次打开时后台查询启动器应用（图标 + 名称 + 包名）。 */
    private void loadAppsIfNeeded() {
        if (appsLoaded || appsLoading) {
            return;
        }
        appsLoading = true;
        TaskRunner.run(() -> {
            android.content.pm.PackageManager pm = getPackageManager();
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<android.content.pm.ResolveInfo> infos =
                    pm.queryIntentActivities(intent, 0);
            List<AppEntry> entries = new ArrayList<>();
            for (android.content.pm.ResolveInfo info : infos) {
                String label = String.valueOf(info.loadLabel(pm));
                entries.add(new AppEntry(label,
                        info.activityInfo.packageName, info.loadIcon(pm)));
            }
            Collections.sort(entries, (o1, o2) ->
                    o1.label.compareToIgnoreCase(o2.label));
            return entries;
        }, result -> {
            appsLoading = false;
            allApps.clear();
            if (result != null) {
                allApps.addAll((List<AppEntry>) result);
            }
            appsLoaded = true;
            if (appPickGrid != null) {
                renderAppPickGrid();
            }
        });
    }

    // ------------------------------------------------------------ 面板数据

    /** 异步加载脚本与历史并重建面板内容。 */
    void refreshPanelData() {
        if (!panelShown) {
            return;
        }
        TaskRunner.run(
                () -> {
                    List<Script> scripts =
                            ScriptRepository.get(this).getAllScripts();
                    List<ExecutionLog> history =
                            ExecutionLog.Repository.get(this).getRecent(5);
                    return new Object[]{scripts, history};
                },
                result -> {
                    if (!panelShown) {
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    List<Script> scripts = (List<Script>) result[0];
                    @SuppressWarnings("unchecked")
                    List<ExecutionLog> history = (List<ExecutionLog>) result[1];
                    loadedScripts = scripts;
                    renderScriptList();
                    renderHistory(history);
                    renderQueue();
                    renderRunning();
                    updatePanelHeight();
                });
    }

    /** 渲染任务列表（应用搜索词过滤）。 */
    void renderScriptList() {
        scriptListView.removeAllViews();
        if (loadedScripts.isEmpty()) {
            scriptListView.addView(makeSecondaryText("还没有脚本，去应用里创建一个吧"));
            updatePanelHeight();
            return;
        }
        String keyword = inputSearch == null || inputSearch.getText() == null
                ? "" : inputSearch.getText().toString().trim().toLowerCase(Locale.ROOT);

        int shown = 0;
        for (Script s : loadedScripts) {
            if (!keyword.isEmpty()
                    && !s.getName().toLowerCase(Locale.ROOT).contains(keyword)) {
                continue;
            }
            shown++;
            scriptListView.addView(makeScriptRow(s));
        }
        if (shown == 0) {
            scriptListView.addView(makeSecondaryText("没有匹配的任务"));
        }
        updatePanelHeight();
    }

    /** 任务行：彩色首字图标 + 名称/动作数 + ▶ 运行（照视频）。 */
    private View makeScriptRow(Script s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // v2.37.147 悬浮窗任务列表与主页任务卡同款：白底 + 深色外描边卡片。
        // 面板文字固定深色，因此此处强制浅色白底描边（不随系统夜间反转）。
        float cardRadius = dp(20);
        android.graphics.drawable.GradientDrawable outlineBg =
                com.zdjl.auto.ui.GlassCards.taskCardOutline(this, cardRadius, false);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(cardRadius);
        row.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x1F000000), outlineBg, mask));
        row.setPadding(dp(12), dp(12), dp(8), dp(12));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(8);
        rowLp.bottomMargin = dp(2);
        row.setLayoutParams(rowLp);

        // 彩色首字图标
        TextView icon = new TextView(this);
        String name = s.getName() == null || s.getName().isEmpty()
                ? "?" : s.getName();
        icon.setText(name.substring(0, 1));
        icon.setTextColor(0xFFFFFFFF);
        icon.setTextSize(14);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        // v2.37.33：TT 任务图标为圆角方形（照点击助手列表图标样式）
        bg.setCornerRadius(dp(10));
        bg.setColor(ICON_COLORS[
                Math.abs(s.getName() == null ? 0 : s.getName().hashCode())
                        % ICON_COLORS.length]);
        icon.setBackground(bg);
        int iconSize = dp(38);
        LinearLayout.LayoutParams iconLp =
                new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.rightMargin = dp(10);
        icon.setLayoutParams(iconLp);
        row.addView(icon);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        col.setLayoutParams(colLp);

        TextView title = new TextView(this);
        title.setText(s.getName());
        title.setTextColor(0xDE000000);
        title.setTextSize(13.5f);
        title.setMaxLines(1);
        col.addView(title);

        TextView sub = new TextView(this);
        sub.setText(s.getExecutableCount() + " 个动作");
        sub.setTextColor(0x8A000000);
        sub.setTextSize(11);
        sub.setMaxLines(1);
        col.addView(sub);
        row.addView(col);

        // ▶ 排队运行（TT 藏青，照点击助手配色）
        TextView run = new TextView(this);
        run.setText("▶");
        run.setTextColor(0xFF4C5B9E);
        run.setTextSize(14);
        run.setPadding(20, 10, 16, 10);
        run.setOnClickListener(v -> runFromPanel(s));
        row.addView(run);

        row.setOnClickListener(v -> enterDetail(s));
        // v2.37.97 长按拖动排序重写（照节点编辑器 attachNodeDrag 的经典偏移法）。
        // v2.37.95/96 用 removeView+addView 跟手，但 ViewGroup.removeViewInternal
        // 会经 cancelTouchTarget 给被拖行同步派发 ACTION_CANCEL，重入
        // handleRowDrag 把 dragRowView 置空，随后 addView(null) 抛异常：
        // 95 无 try-catch 直接 crash；96 的 try-catch 吞掉异常后行被移除
        // 永不回插——视频证实手指每跨过一行就少一行。改为全程不 removeView：
        // 被拖行 offsetTopAndBottom 跟手、相邻行让位、松手重建列表落库。
        // 搜索过滤时禁用，避免与过滤视图错位
        row.setOnLongClickListener(v -> {
            String kw = inputSearch == null || inputSearch.getText() == null
                    ? "" : inputSearch.getText().toString().trim();
            if (!kw.isEmpty()) {
                toast("搜索过滤时不能排序，清空搜索再试");
                return true;
            }
            if (loadedScripts.size() < 2) {
                return true;
            }
            startRowDrag(row);
            return true;
        });
        row.setOnTouchListener((v, ev) -> handleRowDrag(ev));
        return row;
    }

    // ---------------- 任务列表拖动排序（经典偏移法，全程无 addView） ----------------

    /** 拖动中的行视图；null = 未在拖动。 */
    private View dragRowView;
    /** 起拖时的子项顺序快照（与 loadedScripts 一一对应）。 */
    private final java.util.List<View> taskDragOrder = new java.util.ArrayList<>();
    /** 上一次事件的手指屏幕 Y。 */
    private float taskDragLastRawY;
    /** 被拖行高度（行高一致，相邻行让位位移用它）。 */
    private int taskDragRowH;
    /** 长按起拖后 true；起拖前 MOVE/UP 不进入拖动逻辑。 */
    private boolean dragActive;

    /** 起拖：记录顺序快照、禁父容器拦截触摸、放大行提示。 */
    private void startRowDrag(View row) {
        dragRowView = row;
        dragActive = true;
        taskDragOrder.clear();
        for (int i = 0; i < scriptListView.getChildCount(); i++) {
            taskDragOrder.add(scriptListView.getChildAt(i));
        }
        taskDragRowH = row.getHeight() > 0 ? row.getHeight() : dp(62);
        // 拖动期间禁止 ScrollView 抢触摸
        row.getParent().requestDisallowInterceptTouchEvent(true);
        row.setScaleX(1.05f);
        row.setScaleY(1.05f);
        row.setAlpha(0.9f);
        toast("拖动调整顺序，松手保存");
    }

    /**
     * 拖动触摸处理：DOWN 只记坐标（不消费，让按压/长按正常工作），
     * 起拖后被拖行 offsetTopAndBottom 跟手，跨过相邻行中点时让位并同步
     * loadedScripts 顺序，松手重建列表并批量落库。
     */
    private boolean handleRowDrag(android.view.MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                taskDragLastRawY = ev.getRawY();
                return false;
            case android.view.MotionEvent.ACTION_MOVE: {
                if (!dragActive || dragRowView == null) {
                    return false;
                }
                try {
                    moveRowDrag(ev);
                } catch (Exception e) {
                    // 拖动异常不 Crash 服务：恢复状态静默结束拖动
                    android.util.Log.w("ZdjlIgnored", "rowDrag: " + e);
                    endRowDrag();
                }
                return true;
            }
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL: {
                if (!dragActive) {
                    return false;
                }
                endRowDrag();
                return true;
            }
            default:
                return dragActive;
        }
    }

    /** 跟手移动 + 相邻行让位 + 同步数据顺序（全程无 removeView/addView）。 */
    private void moveRowDrag(android.view.MotionEvent ev) {
        View row = dragRowView;
        float dy = ev.getRawY() - taskDragLastRawY;
        taskDragLastRawY = ev.getRawY();
        // 钳制不拖出列表上下边界
        if (row.getTop() + dy < 0) {
            dy = -row.getTop();
        }
        if (row.getBottom() + dy > scriptListView.getHeight()) {
            dy = scriptListView.getHeight() - row.getBottom();
        }
        row.offsetTopAndBottom(Math.round(dy));

        // 跨过相邻行中点时让位：视图与数据顺序同步交换
        int pos = taskDragOrder.indexOf(row);
        if (pos > 0) {
            View above = taskDragOrder.get(pos - 1);
            if (row.getTop()
                    < above.getTop() + above.getHeight() * 0.5f) {
                java.util.Collections.swap(taskDragOrder, pos, pos - 1);
                java.util.Collections.swap(loadedScripts, pos, pos - 1);
                above.offsetTopAndBottom(row.getHeight());
            }
        }
        if (pos < taskDragOrder.size() - 1) {
            View below = taskDragOrder.get(pos + 1);
            if (row.getBottom()
                    > below.getTop() + below.getHeight() * 0.5f) {
                java.util.Collections.swap(taskDragOrder, pos, pos + 1);
                java.util.Collections.swap(loadedScripts, pos, pos + 1);
                below.offsetTopAndBottom(-row.getHeight());
            }
        }

        // 拖到列表可视区上下边缘时父 ScrollView 自动滚动（任务多时列表可滚）
        android.view.ViewParent p = scriptListView.getParent();
        while (p != null
                && !(p instanceof android.widget.ScrollView)) {
            p = p.getParent();
        }
        if (p != null) {
            android.widget.ScrollView sv =
                    (android.widget.ScrollView) p;
            int[] loc = new int[2];
            row.getLocationInWindow(loc);
            int[] sloc = new int[2];
            sv.getLocationInWindow(sloc);
            int top = sloc[1] + dp(48);
            int bottom = sloc[1] + sv.getHeight() - dp(48);
            if (loc[1] < top) {
                sv.scrollBy(0, -Math.min(dp(14), top - loc[1]));
            } else if (loc[1] + row.getHeight() > bottom) {
                sv.scrollBy(0, Math.min(dp(14),
                        loc[1] + row.getHeight() - bottom));
            }
        }
    }

    /** 结束拖动：恢复外观、重建列表归位并持久化当前顺序。 */
    private void endRowDrag() {
        if (dragRowView != null) {
            dragRowView.setScaleX(1f);
            dragRowView.setScaleY(1f);
            dragRowView.setAlpha(1f);
            dragRowView = null;
        }
        dragActive = false;
        taskDragOrder.clear();
        // 重建列表：让 offsetTopAndBottom 的视觉偏移归位到真实顺序
        renderScriptList();
        ScriptRepository.get(this).updateSortIndexes(loadedScripts);
    }

    private void renderHistory(List<ExecutionLog> history) {
        historyListView.removeAllViews();
        if (history.isEmpty()) {
            historyListView.addView(makeSecondaryText("暂无执行记录"));
            return;
        }
        for (ExecutionLog log : history) {
            String sub = timeFormat.format(new Date(log.startedAt))
                    + " · " + formatDurationShort(log.durationMs)
                    + (log.loopRounds > 1 ? " · " + log.loopRounds + " 轮" : "");
            historyListView.addView(makeRow(
                    log.statusMark() + " " + log.scriptName, sub, null));
        }
    }

    private static String formatDurationShort(long ms) {
        if (ms < 1000) {
            return ms + "ms";
        }
        return String.format(Locale.getDefault(), "%.1fs", ms / 1000.0);
    }

    private void renderQueue() {
        List<EngineState.QueueItem> queue = EngineState.getQueue();
        if (queue.isEmpty()) {
            queueSection.setVisibility(View.GONE);
            return;
        }
        queueSection.setVisibility(View.VISIBLE);
        queueListView.removeAllViews();
        for (int i = 0; i < queue.size(); i++) {
            EngineState.QueueItem item = queue.get(i);
            TextView remove = new TextView(this);
            remove.setText("移除");
            remove.setTextColor(0xFFD84343);
            remove.setTextSize(12);
            remove.setPadding(20, 8, 20, 8);
            remove.setOnClickListener(v -> {
                ScriptEngine.get(this).removeFromQueue(item.scriptId);
                toast("已从队列移除");
            });
            View row = makeRow((i + 1) + ". " + item.name, "排队中", remove);
            queueListView.addView(row);
        }
    }

    // ------------------------------------------------------------ 变量查看页

    /**
     * 渲染变量页：脚本域变量（按名排序）+ 内置系统变量实时取值。
     * 运行中由 varsRefresh 每 1.2s 自动刷新；点击行弹出完整值卡片。
     */
    void renderVarsPage() {
        if (varsListView == null) {
            return;
        }
        ScriptEngine engine = ScriptEngine.get(this);
        Map<String, String> vars = engine.getVarsSnapshot();
        boolean running = engine.hasActiveScript();
        String scriptName = engine.getActiveScriptName();

        if (running) {
            varsStatus.setText("▶ " + (scriptName == null ? "" : scriptName)
                    + " 运行中 · " + vars.size() + " 个变量 · 点击行查看/复制完整值");
        } else {
            varsStatus.setText("当前没有运行中的脚本；变量随脚本运行创建，运行结束丢弃");
        }

        // 性能优化：变量页每 1.2s 刷新一次，但变量内容大多数时候没变——
        // 与上次快照完全一致时整页跳过重建（只保留上面状态行的更新），
        // 消除空闲期间每 1.2s 的"拆掉重搭"式重绘与 GC 压力
        if (vars.equals(lastVarsUi) && builtinVarsUi.equals(
                engine.getBuiltinVarsSnapshot())) {
            return;
        }
        lastVarsUi = new java.util.HashMap<>(vars);
        builtinVarsUi = engine.getBuiltinVarsSnapshot();

        varsListView.removeAllViews();
        if (!vars.isEmpty()) {
            // v2.35.0 一键清空全部脚本变量
            TextView clearAll = makeSecondaryText("🗑 清空全部变量（点击确认）");
            clearAll.setOnClickListener(v -> {
                ScriptEngine.get(this).clearVarsManual();
                toast("已清空全部脚本变量");
                renderVarsPage();
            });
            varsListView.addView(clearAll);
        }
        // v2.35.3 变量变更日志：开关 + 查看记录
        ScriptEngine eng = ScriptEngine.get(this);
        TextView logBtn = makeSecondaryText(eng.isVarLogEnabled()
                ? "📝 变更日志：开（点击查看/关闭）" : "📝 变更日志：关（点击开启）");
        logBtn.setOnClickListener(v -> showVarLogDialog());
        varsListView.addView(logBtn);
        if (vars.isEmpty()) {
            varsListView.addView(makeSecondaryText(running ? "尚未产生变量" : "暂无变量"));
        } else {
            List<String> names = new ArrayList<>(vars.keySet());
            Collections.sort(names);
            for (String name : names) {
                String value = vars.get(name);
                View row = makeRow(name, previewValue(value), null);
                row.setOnClickListener(v -> showVarDetail(name, value));
                varsListView.addView(row);
            }
        }

        builtinVarsListView.removeAllViews();
        for (Map.Entry<String, String> e : builtinVarsUi.entrySet()) {
            String name = "{{" + e.getKey() + "}}";
            String value = e.getValue();
            View row = makeRow(name, previewValue(value), null);
            row.setOnClickListener(v -> showVarDetail(name, value));
            builtinVarsListView.addView(row);
        }
        updatePanelHeight();
    }

    /** 变量值单行预览：换行显示为 ⏎，超长截断。 */
    private static String previewValue(String value) {
        String v = value == null ? "" : value.replace("\n", "⏎");
        return v.length() > 40 ? v.substring(0, 40) + "…" : v;
    }

    /** 性能优化：变量页上次渲染快照（内容没变则跳过整页重建）。 */
    private Map<String, String> lastVarsUi = java.util.Collections.emptyMap();
    private Map<String, String> builtinVarsUi = java.util.Collections.emptyMap();

    /** v2.35.0 编辑变量值弹窗。 */
    private void editVarDialog(String name, String value) {
        FrameLayout root = ensureAddDialogWindow();
        if (root == null) {
            return;
        }
        root.removeAllViews();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(14));
        card.setBackground(dialogCardBg());
        card.setClickable(true);
        card.setFocusable(true);
        TextView title = new TextView(this);
        title.setText("编辑变量：" + name);
        title.setTextColor(0xDE000000);
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(dp(2), 0, 0, dp(8));
        card.addView(title);
        EditText input = makeTextEdit(value);
        input.setMinLines(2);
        card.addView(input, new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView save = makeDialogButton("保存", true);
        save.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));
        save.setOnClickListener(v -> {
            ScriptEngine.get(this).setVarManual(name,
                    input.getText().toString());
            toast("已保存「" + name + "」");
            closeAddDialog();
            renderVarsPage();
        });
        btns.addView(save);
        TextView cancel = makeDialogButton("取消", false);
        cancel.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));
        ((LinearLayout.LayoutParams) cancel.getLayoutParams()).leftMargin = dp(8);
        cancel.setOnClickListener(v -> closeAddDialog());
        btns.addView(cancel);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        card.addView(btns, blp);
        root.addView(card, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
    }

    /**
     * 变量详情卡片（独立弹窗窗口）：完整值可滚动查看，一键复制。
     * 复用添加节点弹窗通道，打开前不会有其他弹窗流程在进行。
     */

    /** v2.35.3 变量变更日志：开关切换 + 记录查看。 */
    void showVarLogDialog() {
        ScriptEngine eng = ScriptEngine.get(this);
        if (!eng.isVarLogEnabled()) {
            eng.setVarLogEnabled(true);
            toast("变量变更日志已开启（最多记录 200 条）");
            renderVarsPage();
            return;
        }
        java.util.List<String> logs = eng.getVarLog();
        StringBuilder sb = new StringBuilder();
        if (logs.isEmpty()) {
            sb.append("暂无记录；开启后每次变量修改都会记录（旧值 → 新值）。");
        } else {
            for (String l : logs) {
                sb.append(l).append('\n');
            }
        }
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setTextColor(0xDE000000);
        tv.setTextSize(11.5f);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        tv.setText(sb.toString());
        tv.setTextIsSelectable(true);
        sv.addView(tv);
        showOverlayDialog(new android.app.AlertDialog.Builder(this)
                .setTitle("变量变更日志（最新在前）")
                .setView(sv)
                .setPositiveButton("关闭", null)
                .setNeutralButton("关闭日志", (d, w) -> {
                    eng.setVarLogEnabled(false);
                    renderVarsPage();
                })
                .create());
    }


    private void renderRunning() {
        EngineState.Status st = EngineState.getStatus();
        if (st == EngineState.Status.IDLE) {
            runningSection.setVisibility(View.GONE);
            updatePanelHeight();
            return;
        }
        runningSection.setVisibility(View.VISIBLE);
        runningTitle.setText(EngineState.getCurrentScriptName());
        int total = EngineState.getTotalActions();
        int idx = EngineState.getCurrentIndex();
        String prefix = st == EngineState.Status.PAUSED ? "已暂停 " : "";
        btnRunningPause.setText(st == EngineState.Status.PAUSED ? "继续" : "暂停");
        if (total > 0 && idx >= 0) {
            int current = Math.min(idx + 1, total);
            runningProgress.setText(prefix + current + "/" + total);
        } else {
            runningProgress.setText(prefix);
        }
        updatePanelHeight();
    }

    // ------------------------------------------------------------ 面板动作

    /** 详情页「立即执行」：全停 + 立即运行当前脚本。 */
    void runNow() {
        if (editScript == null) {
            return;
        }
        if (editScript.getActions().isEmpty()) {
            toast("脚本是空的，先添加节点");
            return;
        }
        if (!PermissionUtils.isAccessibilityEnabled(this)) {
            toastLong("未检测到本应用的无障碍服务。已开启的话请截图本提示反馈，"
                    + "系统记录：" + PermissionUtils.lastServicesSnapshot);
            PermissionUtils.openAccessibilitySettings(this);
            hidePanel();
            return;
        }
        Script target = editScript;
        ScriptEngine.get(this).start(target, null);
        // v2.37.49：运行后由 onStateChanged(RUNNING) 自动隐藏面板
    }

    private void runFromPanel(Script script) {
        if (!PermissionUtils.isAccessibilityEnabled(this)) {
            toastLong("未检测到本应用的无障碍服务。已开启的话请截图本提示反馈，"
                    + "系统记录：" + PermissionUtils.lastServicesSnapshot);
            PermissionUtils.openAccessibilitySettings(this);
            hidePanel();
            return;
        }
        ScriptEngine.get(this).enqueue(script);
        // 只有需要排队时才提示；直接开跑不弹提示（v2.10.2）
        if (!EngineState.getQueue().isEmpty()) {
            toast("已排队（前面还有 " + EngineState.getQueue().size() + " 个任务）");
        }
        // v2.37.49：跑起来后由 onStateChanged(RUNNING) 自动隐藏面板
        // （原 v2.37.32「保留面板看进度」已按要求改回「执行即隐藏」）
        refreshPanelData();
    }

    void enterStealth() {
        if (ball.ballRoot == null || stealth) {
            return;
        }
        hidePanel();
        ball.ballParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        safeUpdate(ball.ballRoot, ball.ballParams);
        ball.ballRoot.setAlpha(0.22f);
        stealth = true;
        updateNotification("免打扰中：点「恢复悬浮球」唤回");
        toast("已进入免打扰，从通知栏恢复");
    }

    void exitStealth() {
        if (!stealth) {
            return;
        }
        if (ball.ballRoot != null) {
            ball.ballParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            safeUpdate(ball.ballRoot, ball.ballParams);
            ball.ballRoot.setAlpha(1f);
        }
        stealth = false;
        updateNotification("悬浮球已就绪，点此可恢复");
    }

    // ------------------------------------------------------------ 视图工具

    /** 生成一行：主标题 + 副文本（可选）+ 右侧尾随视图（可选）。 */
    private View makeRow(String title, String sub, View trailing) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(8, 22, 8, 22);
        row.setBackground(touchRipple());

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp =
                new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textCol.setLayoutParams(colLp);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(0xDE000000);
        titleView.setTextSize(13.5f);
        titleView.setMaxLines(1);
        textCol.addView(titleView);

        if (sub != null) {
            TextView subView = new TextView(this);
            subView.setText(sub);
            subView.setTextColor(0x8A000000);
            subView.setTextSize(11);
            subView.setMaxLines(1);
            textCol.addView(subView);
        }

        row.addView(textCol);
        if (trailing != null) {
            row.addView(trailing);
        }
        return row;
    }

    private android.graphics.drawable.Drawable touchRipple() {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        return androidx.core.content.ContextCompat.getDrawable(this, tv.resourceId);
    }

    private TextView makeSecondaryText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0x61000000);
        tv.setTextSize(11.5f);
        tv.setPadding(8, 18, 8, 18);
        return tv;
    }

    int dp(int value) {
        return Math.round(android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private static boolean isEmptyCs(CharSequence cs) {
        return cs == null || cs.length() == 0;
    }

    /** 系统状态栏高度（拾取层提示条避开状态栏用），取不到按 30dp 兜底。 */
    int getStatusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (id > 0) {
            int h = getResources().getDimensionPixelSize(id);
            if (h > 0) {
                return h;
            }
        }
        return dp(30);
    }

    /** 物理屏真实全尺寸（含状态栏与导航栏）。Service 的 displayMetrics 是可用区域，不能用。 */
    int[] getRealScreenSize() {
        android.graphics.Point p = new android.graphics.Point();
        android.view.Display disp;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.hardware.display.DisplayManager mgr =
                    (android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE);
            disp = mgr.getDisplay(android.view.Display.DEFAULT_DISPLAY);
        } else {
            android.view.WindowManager wm =
                    (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            disp = wm == null ? null : wm.getDefaultDisplay();
        }
        if (disp != null) {
            disp.getRealSize(p);
        }
        if (p.x <= 0 || p.y <= 0) {
            // 兜底：可用区域尺寸（至少宽度是对的）
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            p.set(dm.widthPixels, dm.heightPixels);
        }
        return new int[]{p.x, p.y};
    }

    // v2.35.94 findScriptByName 已删除：RUN_SCRIPT 通知触发改走
    // data.ScriptResolver（外部脚本定位统一入口），避免"第一个 contains
    // 命中"的模糊匹配跑错脚本。

    void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    void toastLong(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------ 颜色识别测试

    /** 测试标记覆盖层与结果/取消栏（静态字段便于统一清理）。 */
    static View colorTestOverlay;
    static View colorTestBar;

    /** 按当前配置对话框参数实际执行一次颜色识别测试。 */
    void testColorFindNow() {
        Integer col = dlgColor != null
                ? ColorFindEngine.parseColor(dlgColor.trim()) : null;
        if (col == null) {
            toast("请先拾取目标颜色");
            return;
        }
        int tol = 30;
        try {
            if (cfgSimilarity != null) {
                tol = Integer.parseInt(cfgSimilarity.getText().toString().trim());
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        Rect region = (!dlgRegionFull && dlgRegion != null)
                ? new Rect(dlgRegion[0], dlgRegion[1], dlgRegion[2], dlgRegion[3])
                : null;
        int lo = 0;
        int hi = 0;
        try {
            if (cfgFilterBandLo != null) {
                String s = cfgFilterBandLo.getText().toString().trim();
                if (!s.isEmpty()) {
                    lo = Integer.parseInt(s);
                }
            }
            if (cfgFilterBandHi != null) {
                String s = cfgFilterBandHi.getText().toString().trim();
                if (!s.isEmpty()) {
                    hi = Integer.parseInt(s);
                }
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        // 先隐藏配置弹窗与面板，等 300ms 让窗口合成刷新（同取色），
        // 否则截屏会拿到移除前的残影帧
        removeNodeConfigOverlayOnly();
        stashPanel();
        toast("正在测试识别…");
        final int fTol = Math.max(0, Math.min(255, tol));
        final int fLo = Math.max(0, lo);
        final int fHi = hi;
        new Handler(Looper.getMainLooper()).postDelayed(() ->
                ColorFindEngine.testOnce(this, col, region, fTol, fLo, fHi,
                        (msg, blocks, frame) ->
                                showColorTestMarkers(blocks, msg, frame)), 300);
    }


    void removeColorTestOverlay() {
        if (colorTestOverlay != null) {
            try {
                windowManager.removeView(colorTestOverlay);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            colorTestOverlay = null;
        }
        if (colorTestBar != null) {
            try {
                windowManager.removeView(colorTestBar);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            colorTestBar = null;
        }
    }

    void safeUpdate(View v, WindowManager.LayoutParams lp) {
        try {
            windowManager.updateViewLayout(v, lp);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
    }

    // ------------------------------------------------------------ EngineState.Listener

    private void onStateChanged(EngineState.Status status, long scriptId,
                               int actionIndex, int totalActions) {
        updateBall();
        renderRunning();
        // v2.37.49：任务开始执行时自动隐藏悬浮面板（覆盖所有入口：
        // 立即执行/队列/分享/定时），执行中不遮挡屏幕；结束不自动弹出
        if (status == EngineState.Status.RUNNING && panelShown) {
            hidePanel();
        }
    }

    private void onScriptFinished(long scriptId, boolean completed) {
        updateBall();
        if (panelShown) {
            renderRunning();
            // 刷新历史（异步读库后回调里渲染）
            TaskRunner.run(
                    () -> ExecutionLog.Repository.get(this).getRecent(5),
                    history -> {
                        if (panelShown) {
                            renderHistory(history);
                            updatePanelHeight();
                        }
                    });
        }
    }

    private void onQueueChanged(List<EngineState.QueueItem> queue) {
        updateBall();
        if (panelShown) {
            renderQueue();
            updatePanelHeight();
        }
    }

    // 悬浮球刷新合并节流（P5 性能）：onStateChanged 每个动作都触发，
    // onQueueChanged 也会叠加——removeCallbacks 合并同帧多次调用，
    // 再限制最快 80ms 一次，避免高频脚本下频繁跨进程 setText。










    void showOcrTest(int conf, int lineN, int keep, String target, int matchMode) {
        testDiag.showOcrTest(conf, lineN, keep, target, matchMode);
    }
    void showMaskPainter() { testDiag.showMaskPainter(); }
    void showCustomStrategyBuilder() { testDiag.showCustomStrategyBuilder(); }
    void showColorTestMarkers(java.util.List<ColorFindEngine.ColorBlock> blocks, String msg, Bitmap frame) {
        testDiag.showColorTestMarkers(blocks, msg, frame);
    }
}
