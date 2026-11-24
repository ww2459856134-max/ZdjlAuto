package com.zdjl.auto.model;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 单个脚本动作。
 *
 * <p>一条动作描述"在屏幕上做一件什么事"，由 {@link ActionType} 区分种类，
 * 参数统一存放在若干字段里，便于序列化成 JSON 存进数据库。
 */
public class Action {

    /** IF 节点的比较运算符标签，下标即 op 值：0=等于,1=不等于,2=包含,3=大于,4=小于,5=为空,6=不为空。 */
    public static final String[] IF_OPERATORS = {"等于", "不等于", "包含", "大于", "小于", "为空", "不为空"};

    /**
     * 控件识别的特征类型标签，下标即 matchType 值。
     * 3=控件ID（viewIdResourceName，支持 "pkg:id/name" 或裸 "name"）。
     */
    public static final String[] MATCH_TYPES = {"文本", "类名", "描述", "控件ID", "文本正则"};

    /**
     * 列表操作节点的操作类型标签，下标即 op 值（LIST_OP 复用 op）。
     * 列表 = 用分隔符连接的字符串（分隔符存 text3，默认英文逗号）。
     */
    public static final String[] LIST_OPS = {"拆分取项", "计数", "随机取一项", "追加", "拼接",
            "字典取值", "字典写入", "CSV取值", "拆分到多项", "移除索引项", "移除指定值",
            "是否包含", "元素索引", "排序", "翻转", "取子列表", "去重", "清空",
            "字典删除键", "字典取所有键", "字典长度", "字典是否为空",
            "是否包含键", "是否包含值", "字典拼接", "清空字典"};
    /** v2.35.0 设置变量快捷运算，下标即 op 值（SET_VAR 复用 op）。 */
    // ---- v2.35.8 系统控制节点「方式」数组 ----
    // ---- v2.35.9 文件 / 交互 / 网络节点「方式」数组 ----
    public static final String[] FILE_MGR_OPS = {"复制", "移动", "重命名",
            "删除", "新建目录", "是否存在"};
    public static final String[] LIST_DIR_OPS = {"全部", "仅目录", "仅文件"};
    public static final String[] FILE_LINE_OPS = {"取指定行", "总行数"};
    public static final String[] ZIP_OPS = {"压缩", "解压"};
    public static final String[] VIBRATE_OPS = {"短振", "长振", "自定义"};
    public static final String[] TTS_OPS = {"排队播报", "打断播报"};
    /** v2.35.12/13 发通知方式：0发送 1更新 2移除 3清除全部 4定时提醒 5禁其他应用通知 6监听开关 7通知历史 8读取当前通知 */
    public static final String[] NOTIFY_OPS = {"发送", "更新(ID)", "移除(ID)",
            "清除全部", "定时提醒(秒)", "禁其他应用通知🌙",
            "监听其他通知(开关)", "通知历史(条数)", "读取当前通知"};
    public static final String[] NOTIFY_PRI = {"默认", "重要(横幅)", "静默",
            "重要+震动"};
    public static final String[] NET_DIAG_OPS = {"Ping", "HTTP探测"};

    /** v2.35.14/15 Excel 表格方式：读 5 种 + 写 5 种 + 增强 13 种。 */
    public static final String[] EXCEL_OPS = {"读取单元格", "读取一行",
            "逐行递进读取", "读取全部到列表", "条件查找",
            "写入单元格", "追加一行", "覆盖指定行", "插入一行", "删除指定行",
            "列表写入",
            // v2.35.15 增强
            "读取区域", "倒序递进读取", "多条件查找", "模糊/正则查找",
            "读取到字典", "查找替换", "排序", "去重", "追加去重(防重复)",
            "行列数查询", "游标重置", "导出CSV", "新建表格(模板)"};

    public static final String[] SYS_MODE_BRIGHT = {"设置亮度", "自动亮度"};
    public static final String[] SYS_MODE_POWER = {"息屏", "亮屏"};
    public static final String[] SYS_MODE_ONOFF = {"开启", "关闭"};
    public static final String[] SYS_MODE_MEDIA = {"播放/暂停", "暂停", "播放",
            "上一曲", "下一曲"};
    public static final String[] SYS_MODE_DND = {"关闭", "开启(全部屏蔽)", "仅允许闹钟"};
    public static final String[] SYS_MODE_RINGER = {"响铃", "振动", "静音"};
    public static final String[] SYS_MODE_KEY = {"返回", "主页", "最近任务",
            "下拉通知栏", "电源键", "音量+", "音量-"};
    public static final String[] SYS_MODE_REBOOT = {"重启", "重启到Bootloader"};
    public static final String[] SYS_MODE_INSTALL = {"安装APK", "卸载应用"};
    public static final String[] SYS_MODE_APPLIST = {"全部应用", "仅用户应用"};

    /** v2.35.7 列表操作显示子集（面板/编辑器用）及其到引擎 op 的映射。 */
    public static final String[] LIST_UI_OPS = {"拆分取项", "计数", "随机取一项",
            "追加", "拼接", "拆分到多项", "移除索引项", "移除指定值", "是否包含",
            "元素索引", "排序", "翻转", "取子列表", "去重", "清空"};
    public static final int[] LIST_UI_OP_MAP = {0, 1, 2, 3, 4, 8, 9, 10, 11,
            12, 13, 14, 15, 16, 17};
    /** v2.35.7 字典操作显示子集及其到引擎 op 的映射。 */
    public static final String[] DICT_OPS = {"字典取值", "字典写入", "字典删除键",
            "字典取所有键", "字典长度", "字典是否为空", "是否包含键", "是否包含值",
            "字典拼接", "清空字典"};
    public static final int[] DICT_OP_MAP = {5, 6, 18, 19, 20, 21, 22, 23, 24, 25};

    /** UI 下标 → 引擎 op。 */
    public static int uiToEngineOp(int[] map, int ui) {
        return ui >= 0 && ui < map.length ? map[ui] : 0;
    }

    /** 引擎 op → UI 下标（找不到回 0）。 */
    public static int engineToUiOp(int[] map, int op) {
        for (int i = 0; i < map.length; i++) {
            if (map[i] == op) {
                return i;
            }
        }
        return 0;
    }

    public static final String[] SET_VAR_MODES = {"赋值", "自增", "自减", "追加", "类型判断", "随机数", "临时赋值"};

    /**
     * 多点触控节点的手势类型标签，下标即 op 值（MULTI_TOUCH 复用 op）。
     * text 存间距/距离（px），text2 存滑动方向或双击点距，duration 存时长。
     */
    public static final String[] MULTI_GESTURES = {"捏合", "张开", "双指滑动", "双击"};

    /** 控件识别「匹配成功后执行」的动作标签，下标即 nodeAction 值。 */
    public static final String[] NODE_ACTIONS = {"点击元素", "文本给变量", "坐标给变量", "长按控件",
            "区域坐标给变量", "复制到剪贴板", "跳转节点", "跳转任务",
            "结束任务", "跳转下一个节点", "点击后跳节点", "点击后跳任务",
            "控件信息给变量"};
    /** 控件信息给变量：保存内容（0=ID 1=描述 2=类名 3=全部）。 */
    public static final String[] NODE_PROPS = {"ID", "描述", "类名", "全部"};

    /** 图片识别「匹配成功后执行」的动作标签，下标即 nodeAction 值。 */
    public static final String[] IMAGE_ACTIONS = {"点击图片", "坐标给变量", "长按图片"};
    public static final String[] COLOR_ACTIONS = {"点击色块", "坐标给变量", "长按色块"};

    /** 条件等待的检测类型标签，下标即 op 值（WAIT_COND 复用 op 存检测类型）。 */
    public static final String[] WAIT_COND_TYPES = {"控件文本", "图片", "颜色", "变量条件", "文件内容"};
    /** 音量/按键节点可模拟的动作，下标即 op 值（VOLUME 复用 op 存动作序号）。 */
    public static final String[] VOLUME_KEYS = {"音量+", "音量-", "静音切换", "亮屏", "息屏"};
    /** HTTP 请求方式，下标即 op 值（HTTP 复用 op 存方式）。 */
    public static final String[] HTTP_METHODS = {"GET", "POST"};
    /** 提示节点显示位置，下标即 op 值（TOAST 复用 op 存位置）。 */
    public static final String[] TOAST_POSITIONS = {"顶部", "居中", "底部"};

    /** v2.24.92 随机存变量方式（RANDOM_VAR 复用 op）。 */
    public static final String[] RANDOM_MODES = {
            "数字区间（坐标x1=最小值，时长=最大值）",
            "随机字符串（坐标x1=长度）",
            "列表随机（文本2=来源，文本3=分隔符）"};
    /** v2.24.92 文本处理方式（STR_OP 复用 op）。 */
    public static final String[] STR_OPS = {
            "转数字", "转大写", "转小写", "去空格",
            "替换（文本3填 旧=新）", "截取（坐标x1=起点，时长=长度）",
            "取第N段（坐标x1=索引，文本3=分隔符）"};
    /** v2.24.92 变量快照方向（VAR_SNAPSHOT 复用 op）。 */
    public static final String[] SNAPSHOT_MODES = {"导出全部变量", "从文件恢复",
            "导出部分变量", "剪贴板导入恢复", "定时快照"};
    /** v2.24.99 Shell 命令执行方式（SHELL_CMD 复用 op）；2=Shizuku v2.25.0。 */
    public static final String[] SHELL_MODES = {
            "普通 sh（免 root）", "su（需 root 设备）", "Shizuku（adb 权限）"};
    /** 节点运行条件类型，下标即 condType 值。 */
    public static final String[] COND_TYPES = {"不设条件", "出现文字", "出现图片",
            "出现颜色", "限制运行次数", "随机运行", "在时间之后", "时间间隔", "出现控件"};

    /** 动作类型。 */
    public enum ActionType {
        /** 单击某个坐标。 */
        CLICK("点击", 0xFF3DDC84),
        /** 长按某个坐标。 */
        LONG_CLICK("长按", 0xFF29B6F6),
        /** 从一点滑动到另一点。 */
        SWIPE("滑动", 0xFFAB47BC),
        /** 输入文本。 */
        INPUT("输入", 0xFFFFA726),
        /** 等待若干毫秒。 */
        WAIT("等待", 0xFF78909C),
        /** 按下系统返回键。 */
        BACK("返回", 0xFF8D6E63),
        /** 按下 Home 键回到桌面。 */
        HOME("主页", 0xFF8D6E63),
        /** 启动指定包名的应用。 */
        LAUNCH_APP("应用启停", 0xFF26A69A),
        /**
         * 关闭应用：包名为空时关闭执行时的当前前台应用，否则关闭指定包名。
         * 免 root 方案——先回桌面把目标切到后台，再清理其后台进程。
         */
        CLOSE_APP("关闭应用", 0xFFEF5350),
        /** 设置变量：变量名 + 值（值支持 {{其他变量}} 与系统变量插值）。 */
        SET_VAR("设置变量", 0xFF7E57C2),
        /** 读取剪贴板内容，存入指定变量。 */
        VAR_FROM_CLIPBOARD("剪贴板存变量", 0xFF5C6BC0),
        /** 把变量值写入剪贴板。 */
        VAR_TO_CLIPBOARD("变量写剪贴板", 0xFF42A5F5),
        /** 从文件读取内容，存入指定变量。 */
        VAR_FROM_FILE("文件读变量", 0xFF26C6DA),
        /** 把变量值写入文件（覆盖写入）。 */
        VAR_TO_FILE("变量写文件", 0xFF66BB6A),
        /**
         * 公式计算：text2 为计算公式（支持 + - * / % 括号与 {{变量}} 插值），
         * 结果存入 text 指定的变量。
         */
        CALC("公式计算", 0xFFFF7043),
        /**
         * v2.24.92 系统信息存变量：text=变量名，text2=信息类型
         * （电量/电池温度/分辨率/包名/前台应用/音量/WiFi/IP）。
         */
        SYS_INFO("系统信息", 0xFF4DB6AC),
        /**
         * v2.24.92 时间存变量：text=变量名，text2=格式
         * （timestamp=毫秒时间戳，week=星期几，其他=SimpleDateFormat 格式，
         * 空=yyyy-MM-dd HH:mm:ss）。
         */
        TIME_VAR("时间存变量", 0xFF7986CB),
        /**
         * v2.24.92 随机值存变量：text=变量名，op=方式
         * （0=数字区间 x1~duration，1=随机字符串 x1=长度，
         * 2=从列表随机取一项 text2=来源 text3=分隔符）。
         */
        RANDOM_VAR("随机存变量", 0xFFBA68C8),
        /**
         * v2.24.92 JSON 取值：text=结果变量名，text2=JSON 文本/来源，
         * text3=路径（如 data.list[0].name）。
         */
        JSON_GET("JSON取值", 0xFF26A69A),
        /**
         * v2.24.92 正则提取：text=源文本（支持 {{变量}}），text2=正则，
         * text3=结果变量名逗号分隔（第 1 组,第 2 组…；无组存整匹配）。
         */
        REGEX_GET("正则提取", 0xFF5C6BC0),
        /**
         * v2.24.92 文本处理：text=变量名（结果回写），text2=来源文本
         * （空=用变量当前值），op=操作（0=转数字 1=转大写 2=转小写
         * 3=去空格 4=替换 text3="旧=新" 5=截取 x1=起点 x2=长度
         * 6=取第 N 段 x1=索引 text3=分隔符）。
         */
        STR_OP("文本处理", 0xFFFFB74D),
        /**
         * v2.24.92 变量快照：text=文件路径，op=操作
         * （0=导出全部变量为 JSON，1=从 JSON 恢复）。
         */
        VAR_SNAPSHOT("变量快照", 0xFF9575CD),
        /**
         * v2.24.99 Shell 命令执行：text=命令内容（支持 {{变量}} 插值），
         * text2=结果变量名（输出存该变量，退出码存该变量+"_code"），
         * op=执行方式（0=普通 sh，1=su 需 root），duration=超时毫秒（默认 15000）。
         */
        SHELL_CMD("Shell命令", 0xFF78909C),
        // ---- v2.35.8 系统控制节点组（多数经 Shizuku/root 的 shell 通道执行） ----
        SCREEN_BRIGHT("屏幕亮度", 0xFFFFB300),
        SCREEN_POWER("息屏亮屏", 0xFFFFB300),
        AUTO_ROTATE("自动旋转", 0xFFFFB300),
        FLASHLIGHT("手电筒", 0xFFFFB300),
        MEDIA_CTRL("媒体控制", 0xFF26A69A),
        DND_MODE("勿扰模式", 0xFF26A69A),
        RINGER_MODE("铃声模式", 0xFF26A69A),
        WIFI_SWITCH("WiFi开关", 0xFF42A5F5),
        DATA_SWITCH("流量开关", 0xFF42A5F5),
        AIRPLANE_MODE("飞行模式", 0xFF42A5F5),
        SYS_KEY("系统按键", 0xFF7E57C2),
        REBOOT_DEVICE("重启设备", 0xFFEF5350),
        CLEAR_APP_DATA("清除应用数据", 0xFFEF5350),
        APP_INSTALL("安装卸载", 0xFFEF5350),
        FORCE_STOP("强停应用", 0xFFEF5350),
        BATTERY_INFO("电量信息", 0xFF66BB6A),
        APP_LIST("应用列表", 0xFF66BB6A),
        // ---- v2.35.9 文件 / 交互 / 网络节点组 ----
        FILE_MGR("文件管理", 0xFF8D6E63),
        LIST_DIR("列目录", 0xFF8D6E63),
        FILE_LINES("文件行读取", 0xFF8D6E63),
        FILE_ZIP("压缩解压", 0xFF8D6E63),
        ASK_CHOICE("用户选择弹窗", 0xFF5C6BC0),
        ASK_INPUT("用户输入弹窗", 0xFF5C6BC0),
        VIBRATE("振动", 0xFF26C6DA),
        TTS_SPEAK("语音播报", 0xFF26C6DA),
        NOTIFY_SEND("发通知", 0xFF26C6DA),
        NET_DIAG("网络诊断", 0xFF66BB6A),
        DOWNLOAD_FILE("下载文件", 0xFF66BB6A),
        /** v2.35.14 Excel/CSV 表格读写（xlsx 手写 zip+xml 解析 + csv）。 */
        EXCEL_OP("Excel表格", 0xFF8D6E63),
        /** v2.34.6 Shell点击：通过 shell `input tap` 命令点击。 */
        SHELL_CLICK("Shell点击", 0xFF00897B),
        /**
         * 控件识别：按特征（文本/类名/描述）在识别区域内查找无障碍节点，
         * 命中后执行动作（点击/读文本/取坐标/长按）。text 存特征值，
         * text2 存结果变量名，x1,y1-x2,y2 为识别区域（全 0 表示全屏），
         * duration 为匹配超时毫秒。
         */
        FIND_NODE("控件识别", 0xFF00897B),
        /**
         * 图片识别：截取当前屏幕，在识别区域内用模板匹配查找与模板图片相似的位置，
         * 命中后执行动作（点击/长按/取坐标）。text 存模板图片绝对路径，
         * similarity 为匹配相似度（0-99，默认 80），x1,y1-x2,y2 为识别区域
         * （全 0 表示全屏），duration 为匹配超时毫秒。
         */
        FIND_IMAGE("图片识别", 0xFF7E57C2),
        /**
         * 颜色识别：在识别区域内查找与目标颜色相近的像素点，命中后执行动作。
         * text 存色值 "#RRGGBB"，similarity 复用为颜色容差（0-255，默认 30），
         * x1,y1-x2,y2 为识别区域（全 0 表示全屏），duration 为匹配超时毫秒，
         * matchType 复用为多目标策略（0-3）。
         */
        FIND_COLOR("颜色识别", 0xFF26C6DA),
        /**
         * OCR 文字识别（v2.13.0）：截屏后在识别区域内做文字识别（ML Kit 中文
         * 内置模型），识别全文存入变量。text 存结果变量名，x1,y1-x2,y2 为
         * 识别区域（全 0 表示全屏），duration 为识别超时毫秒（超时前每隔
         * 500ms 重试直到识别到非空文字）。
         */
        OCR_TEXT("文字识别", 0xFF5C6BC0),
        /** v2.24.66 找字点击：识别屏幕文字找目标词，命中点击其坐标框。 */
        OCR_FIND("找字点击", 0xFF26A69A),
        /** 条件跳转：比较两个值，成立则跳转到指定节点，否则顺序执行下一节点。 */
        IF("条件跳转", 0xFFEC407A),
        /** 无条件跳转到指定节点（targetIndex，0=继续；监听动作可用）。 */
        JUMP("跳转节点", 0xFFEC407A),
        /** 停止当前脚本运行（监听动作可用，如「失败后」停止脚本）。 */
        STOP_SCRIPT("停止脚本", 0xFFEF5350),
        /**
         * 循环开始：与其后配对的「循环结束」组成循环体。duration 存循环次数
         * （0=无限循环，受引擎死循环保护），支持嵌套。
         */
        LOOP_START("循环开始", 0xFF26A69A),
        /** 循环结束：回到配对的「循环开始」处，次数用完则继续往下执行。 */
        LOOP_END("循环结束", 0xFF26A69A),
        /**
         * v2.37.30 遍历列表：与其后配对的「循环结束」组成循环体，逐项迭代。
         * text 存来源变量名（逗号/顿号/空格/换行分隔，或 JSON 数组字符串），
         * text2 存当前项变量名，text3 存下标变量名（可选，1-based），
         * duration 存上限轮数（0=不限）。
         */
        FOR_EACH("遍历列表", 0xFF26A69A),
        /** 跳出循环：结束当前所在的最内层循环，从其「循环结束」之后继续。 */
        BREAK("跳出循环", 0xFFEF5350),
        /**
         * 条件等待：轮询检测（每 300ms 一次）直到目标出现或超时。
         * op 复用为检测类型（0=控件文本,1=图片,2=颜色），text 存特征值/
         * 模板路径/色值，similarity 存相似度或颜色容差，duration 存超时毫秒，
         * x1,y1-x2,y2 为检测区域（全 0 表示全屏）。
         */
        WAIT_COND("条件等待", 0xFF00ACC1),
        /** 随机点击：在区域 x1,y1-x2,y2 内随机取一点点击，duration 为按住毫秒。 */
        RANDOM_CLICK("随机点击", 0xFF9CCC65),
        /** 随机等待：随机延迟 x1~duration 毫秒。 */
        RANDOM_WAIT("随机等待", 0xFFA1887F),
        /** 提示：弹 Toast 显示 text（支持 {{变量}} 插值），不产生屏幕操作。 */
        TOAST("提示", 0xFFFFB74D),
        /** 读通知栏：取最近通知文字（可按 text 关键字过滤），存入 text2 变量。 */
        NOTIFY_READ("读通知栏", 0xFF4FC3F7),
        /** 截图存文件：截当前屏保存为 PNG，text 存文件名（空=按时间自动命名）。 */
        SCREENSHOT_SAVE("截图存文件", 0xFF4DD0E1),
        /** 多点滑动：text 存轨迹点 "x1,y1;x2,y2;…"，duration 为总时长毫秒。 */
        GESTURE_PATH("多点滑动", 0xFFBA68C8),
        /** 音量/按键：op 存动作（0=音量+,1=音量-,2=静音切换,3=亮屏,4=息屏）。 */
        VOLUME("音量/按键", 0xFFFF8A65),
        /**
         * HTTP 请求：text 存 URL，text2 存结果变量名，op 存方式
         * （0=GET,1=POST），body 存 POST 请求体。
         */
        HTTP("HTTP请求", 0xFF8D6E63),
        /**
         * 列表操作（v2.15.0）：列表 = 用分隔符（text3，默认英文逗号）连接的字符串。
         * text 存列表来源（{{变量}} 或字面量），op 存操作（下标对应 {@link #LIST_OPS}）：
         * 0=拆分取项（nodeIndex 第 N 项）1=计数 2=随机取一项 3=追加（text2 存要追加的值，
         * 写回 text 指定的变量名）4=拼接（去空项重新连接）。
         * 结果存入 text2 指定的变量（op=3 时 text2 为追加值，结果写回 text 变量）。
         */
        LIST_OP("列表操作", 0xFF7E57C2),
        /** v2.35.7 字典操作：独立节点，复用 LIST_OP 执行器，op 经 DICT_OP_MAP 映射。 */
        DICT_OP("字典操作", 0xFF00897B),
        /**
         * 多点触控（v2.15.0）：双指并行手势。op 存手势（下标对应 {@link #MULTI_GESTURES}）：
         * 0=捏合 1=张开 2=双指滑动 3=双击。x1,y1 为中心坐标；
         * text 存间距/距离（px，捏合=起距，张开=终距，双指滑动=滑动距离，双击=两指点距）；
         * text2 存滑动方向（上下左右，仅双指滑动）；duration 为手势总时长毫秒。
         */
        MULTI_TOUCH("多点触控", 0xFFBA68C8),
        /** v2.34.8 多指点击：N 行坐标 = N 根手指同时点击。 */
        MULTI_CLICK("多指点击", 0xFF8D6E63),
        /** 注释，仅用于阅读，不产生实际操作。 */
        COMMENT("注释", 0xFFBDBDBD);

        private final String label;
        private final int color;

        ActionType(String label, int color) {
            this.label = label;
            this.color = color;
        }

        public String getLabel() {
            return label;
        }

        public int getColor() {
            return color;
        }

        public static ActionType fromName(String name) {
            for (ActionType t : values()) {
                if (t.name().equals(name)) {
                    return t;
                }
            }
            return WAIT;
        }
    }

    private long id;
    private long scriptId;
    /** 在脚本中的顺序，从 0 开始。 */
    private int order;
    private ActionType type;

    /** 起始点 X。 */
    private int x1;
    /** v2.22.0：自定义框选区域（与控件区域分开存储，互不覆盖）。 */
    private int frameX1;
    private int frameY1;
    private int frameX2;
    private int frameY2;
    /** 区域来源：0=控件区域(x1..y2)，1=自定义框选(frame*)。 */
    private int regionSrc;
    /** v2.23.0：控件识别轮询间隔(ms)，0=默认 300。 */
    private int pollMs;
    /** 起始点 Y。 */
    private int y1;
    /** 终止点 X（滑动时使用）。 */
    private int x2;
    /** 终止点 Y（滑动时使用）。 */
    private int y2;
    /** 时长（毫秒）：滑动时长或等待时长；长按时为按住时长。 */
    private long duration;
    /** 输入文本、启动的包名、或注释内容。 */
    private String text;
    /**
     * 第二文本：设置变量的值、文件读写的路径。
     * 变量类节点统一约定 {@link #text} 存变量名，本字段存「值」或「文件路径」。
     */
    private String text2;
    /**
     * 条件跳转运算符：下标对应 {@link #IF_OPERATORS}。仅 IF 类型使用。
     */
    private int op;
    /**
     * 条件跳转目标：1-based 节点序号（脚本中第几个动作）。0 表示未设置，
     * 条件成立时顺序执行下一节点。仅 IF 类型使用。
     */
    private int targetIndex;
    /**
     * 控件识别特征类型：0=文本,1=类名,2=描述（下标对应 {@link #MATCH_TYPES}）。
     * 仅 FIND_NODE 类型使用。
     */
    private int matchType;
    /**
     * 控件识别匹配成功后的动作：0=点击元素,1=文本给变量,2=坐标给变量,3=长按控件
     * （下标对应 {@link #NODE_ACTIONS}）。仅 FIND_NODE 类型使用。
     */
    private int nodeAction;
    /**
     * 控件识别选择第几个元素操作（1-based）。仅 FIND_NODE 类型使用。
     */
    private int nodeIndex;
    /**
     * 图片识别匹配相似度（0-99，默认 80）：模板匹配得分须不小于该值才算命中。
     * 仅 FIND_IMAGE 类型使用。
     */
    private int similarity = 80;
    /**
     * 图片识别多目标策略 4（自选多个）的点击序号表，如 "1,3,5"（1-based，
     * 逗号分隔，支持中英文逗号/空格）。仅 FIND_IMAGE + matchType=4 使用。
     */
    private String pickList;
    /** HTTP 请求的 POST 请求体（仅 HTTP + op=1 使用）。 */
    private String body;
    /**
     * 第三文本（v2.15.0）：LIST_OP 存分隔符（默认英文逗号）；
     * OCR_TEXT 存提取结果变量名（配合 text2 的正则）。
     */
    private String text3;
    /**
     * 控件识别「仅匹配可点击控件」开关（v2.15.0）：1=只认 isClickable() 的节点。
     * 仅 FIND_NODE 类型使用，旧数据缺省 0 行为不变。
     */
    private int clickOnly;

    /** v2.37.30 控件识别多命中：命中总数写入的变量名（空=不写）。仅 FIND_NODE。 */
    private String nodeCountVar;
    /** v2.37.30 控件识别多命中：全部命中坐标写入的变量名，格式 "x1,y1;x2,y2;…"。仅 FIND_NODE。 */
    private String nodeAllVar;

    /** 控件识别附加特征（v2.16.9「节点位置」多字段）：控件 ID 资源名（裸名或全名）。 */
    private String nodeIdRes;
    /** 附加特征：控件类名（包含匹配，如 android.widget.TextView）。 */
    private String nodeClass;
    /** 附加特征：控件描述（contentDescription，精确匹配）。 */
    private String nodeDesc;
    /** 附加特征：应用包名（包含匹配）。 */
    private String nodePkg;
    /** 附加特征：节点深度（根为 0，-1=不限制）。 */
    private int nodeDepth = -1;
    /** v2.24.17：控件路径（根到目标的类名简单名链，"A/B/C"；空=不启用）。 */
    private String nodePath;
    /** v2.24.20：子文本锚（要求目标子树内存在该文字的节点；空=不启用）。 */
    private String nodeSubText;
    /** v2.24.20：尺寸约束——拾取时冻结的宽/高（0=不限），匹配容差 25%。 */
    private int nodeSW;
    private int nodeSH;
    /** v2.24.20：仅匹配应用主窗口（排除输入法/系统弹窗里的同名控件）。 */
    private int nodeAppWin;
    /** v2.24.27：节点点击方式。0=自动（先 ACTION_CLICK 退手势）1=直接点击 2=手势点击 3=双击（手势）。 */
    private int nodeClickMode;
    /** v2.24.42：控件信息给变量——保存内容。0=ID 1=描述 2=类名 3=全部。 */
    private int nodeProp;
    /** v2.24.43：节点运行次数（1=单次，-1=无限直到脚本停止）。 */
    private int nodeRunCount = 1;
    /** v2.24.43：连击/运行间隔区间上限（0=固定值，与 nodeDblGapMs 配合）。 */
    private int nodeDblGapMax;
    /** v2.24.44：相对定位锚点方向。0=无 1=控件左侧 2=右侧 3=上方 4=下方。 */
    private int nodeAnchorDir;
    /** v2.24.44：相对定位偏移距离 px。 */
    private int nodeAnchorDist;
    /** v2.24.45：匹配缓存开关（1=本节点循环查找复用上次命中）。 */
    private int nodeCacheMatch;
    /** v2.24.27：手势点击按压时长 ms（0=默认 80）。 */
    private int nodePressMs;
    /** v2.24.27：点击随机偏移半径 px（0=控件中心）。 */
    private int nodeJitter;
    /** v2.24.30：匹配成功后、执行操作前的自定义延迟 ms（默认 0，区间下限）。 */
    private int nodeActDelay;
    /** v2.24.32：操作前延迟区间上限（>下限时每次随机取值，0=固定值）。 */
    private int nodeActDelayMax;
    /** v2.24.32：双击间隔 ms（0=默认 100）。 */
    private int nodeDblGapMs;
    /** v2.24.34：Shizuku 注入点击压力（0~100，默认 70 → 0.7）。 */
    private int nodePressure;
    /** v2.24.34：Shizuku 注入触点大小（0~100，默认 15 → 0.15）。 */
    private int nodeTouchSize;
    /** v2.24.34：Shizuku 连击次数（1~5，默认 1；2=双击）。 */
    private int nodeTapCount;
    /** v2.33.8：连击次数上限（区间随机；0=固定 nodeTapCount）。 */
    private int nodeTapCountMax;
    /**
     * v2.34.2 点击链：每点独立 次数/间隔 区间，JSON 数组
     * [{"x":..,"y":..,"n1":..,"n2":..,"g1":..,"g2":..}]，坐标与 text
     * 点列同基准系；空/非法=不启用链（用全局连击区间）。
     */
    private String nodeChain;
    /**
     * 前置等待（v2.15.3，照官方节点列表「⏱ 等待：Xms」行）：本节点执行前先延迟。
     * preWaitMin 存最小毫秒（0=无等待），preWaitMax 存最大毫秒
     * （max&gt;min 时在区间内随机取值，即官方「使用随机延迟时间」）。
     */
    private int preWaitMin;
    /** 前置等待最大毫秒（与 preWaitMin 搭配，0 或 ≤min 表示固定延迟）。 */
    private int preWaitMax;
    /**
     * 图片识别预处理：降噪/模糊半径（0=关，1=3×3 均值，2=5×5）。仅 FIND_IMAGE。
     */
    private int filterDenoise;
    /**
     * 图片识别预处理：对比度增强强度（-100~100，0=关）。仅 FIND_IMAGE。
     */
    private int filterContrast;
    /** 图片识别预处理：是否反色（亮度反转）。仅 FIND_IMAGE。 */
    private boolean filterInvert;
    /** 图片识别预处理：二值化阈值（-1=关，0-255）。仅 FIND_IMAGE。 */
    private int filterThreshold = -1;
    /** 图片识别预处理：多尺度匹配（false=仅原尺寸，true=0.8/0.9/1.0/1.1/1.2）。 */
    private boolean filterMultiScale;
    /** v2.24.51 多模板组：除主模板(text)外的追加模板路径，逗号分隔；任一命中即成功。 */
    private String tplExtra;
    /** v2.24.51 等待消失：命中视为「还在」，未命中才算成功（如等加载圈消失）。 */
    private boolean imgWaitGone;
    /** v2.37.56 诊断显示开关：false（默认）=命中/超时弹帧检查窗+诊断条+toast；true=静默执行（仍存 diag 诊断图到磁盘）。 */
    private boolean imgQuiet;
    /** v2.24.51 命中随机偏移：点击点在命中矩形内随机取，更像真人。 */
    private boolean imgRandOffset;
    /** v2.24.56 匹配算法：0=普通 NCC（默认），1=分块投票（抗遮挡）。 */
    private int imgMatchMode;
    /** v2.24.56 场景门控：仅前台界面包名含此关键字时才匹配，空=不限。 */
    private String imgGatePkg;
    /** v2.24.64 多分辨率模板集：自动生成 0.75x/1.5x 副本参与匹配。 */
    private boolean imgTplScales;
    /** v2.24.66 OCR 多目标：0=点第一个 1=点最后一个 2=点第 N 个 3=全部点击。 */
    private int ocrMulti;
    /** v2.24.66 OCR 只留字符：0=全部 1=只留数字 2=数字+字母。 */
    private int ocrKeep;
    /** v2.24.66 OCR 置信度过滤（0=默认 60，1-99 为百分比下限）。 */
    private int ocrConf;
    /** v2.24.66 OCR 按行提取：0=全文，≥1=只取第 N 行（OCR_TEXT）。 */
    private int ocrLineN;
    /** v2.24.66 OCR 等待消失：文字还在=继续等，消失=成功（OCR_FIND）。 */
    private boolean ocrWaitGone;
    /** v2.24.68 OCR 引擎：0=本地 ML Kit（默认），1=百度云·高精度（OCR_TEXT）。 */
    private int ocrEngine;
    /** v2.24.74 OCR 等待变化：0=关 1=与上次识别结果不同才算成功（OCR_TEXT）。 */
    private int ocrChange;
    /** v2.24.74 找字点击方式：0=点击 1=长按 2=双击（OCR_FIND）。 */
    private int ocrAct;
    /** v2.24.74 识别结果动作位掩码：bit0=复制到剪贴板 bit1=系统通知。 */
    private int ocrShare;
    /** v2.24.74 区域变量：变量里存 "l,t,r,b" 时作为识别区域（优先于 x1..y2）。 */
    private String regionVar;
    /** 图片识别预处理：颜色通道 0=灰度(亮度)，1=R，2=G，3=B。仅 FIND_IMAGE。 */
    private int filterChannel;
    /** 图片识别预处理：灰度容差带下限（-1=关，0-255）。仅 FIND_IMAGE。 */
    private int filterBandLo = -1;
    /** 图片识别预处理：灰度容差带上限（-1=自动 255）。仅 FIND_IMAGE。 */
    private int filterBandHi = -1;
    /** 图片识别预处理：Sobel 边缘提取。仅 FIND_IMAGE。 */
    private boolean filterEdge;
    /** 图片识别预处理：模板屏蔽区域 "x,y,w,h"（相对模板左上，空=关）。仅 FIND_IMAGE。 */
    private String filterMask;
    /** 是否启用；禁用的节点在悬浮窗详情页可临时关掉，执行时直接跳过。 */
    private boolean enabled = true;
    /**
     * 运行条件类型（v2.10.8）：下标对应 {@link #COND_TYPES}。
     * 0=不设条件 1=出现文字 2=出现图片 3=出现颜色 4=限制运行次数
     * 5=随机运行 6=在时间之后 7=时间间隔。
     */
    private int condType;
    /**
     * 运行条件参数：出现文字=文字值；出现图片=模板路径；出现颜色=色值
     * #RRGGBB；在时间之后="HH:mm"。
     */
    private String condText;
    /**
     * 运行条件数值参数：出现图片=相似度(默认80)；出现颜色=容差(默认30)；
     * 限制运行次数=次数上限(0=不限)；随机运行=概率%(默认50)；时间间隔=秒。
     */
    private int condNum;
    /**
     * 运行条件「重复检查直到成功」：出现类条件的额外检查次数上限
     * （0=无限，直到成功为止）。仅出现文字/图片/颜色/控件条件使用。
     */
    private int retryLimit;
    /** 重复检查的间隔毫秒（默认 1000）。 */
    private int retryInterval;
    /**
     * 出现图片/颜色/控件条件的限制区域，"x1,y1,x2,y2"；
     * null 或空 = 全屏查找。仅 condType 2/3/8 使用。
     */
    private String condRegion;
    /**
     * 监听动作：7 个运行时机钩子（0检查运行条件前/1条件满足后/2条件失败后/
     * 3动作开始运行前/4运行成功后/5运行失败后/6运行继续后），
     * JSON：{"0":{..子动作..},"4":{..}}，子动作为完整 Action 序列化。
     */
    private String listen;

    public Action() {
    }

    public Action(ActionType type) {
        this.type = type;
    }

    public static Action click(int x, int y) {
        Action a = new Action(ActionType.CLICK);
        a.x1 = x;
        a.y1 = y;
        return a;
    }

    public static Action longClick(int x, int y, long duration) {
        Action a = new Action(ActionType.LONG_CLICK);
        a.x1 = x;
        a.y1 = y;
        a.duration = duration;
        return a;
    }

    public static Action swipe(int x1, int y1, int x2, int y2, long duration) {
        Action a = new Action(ActionType.SWIPE);
        a.x1 = x1;
        a.y1 = y1;
        a.x2 = x2;
        a.y2 = y2;
        a.duration = duration;
        return a;
    }

    public static Action input(String text) {
        Action a = new Action(ActionType.INPUT);
        a.text = text;
        return a;
    }

    /**
     * 等待动作。
     *
     * <p>注意：不能命名为 {@code wait(long)}——那会与 {@link Object#wait(long)}
     * 冲突（静态方法无法覆盖实例方法），编译器会直接报错。因此这里用 {@code ofWait}。
     */
    public static Action ofWait(long millis) {
        Action a = new Action(ActionType.WAIT);
        a.duration = millis;
        return a;
    }

    public static Action back() {
        return new Action(ActionType.BACK);
    }

    public static Action home() {
        return new Action(ActionType.HOME);
    }

    public static Action launchApp(String packageName) {
        Action a = new Action(ActionType.LAUNCH_APP);
        a.text = packageName;
        return a;
    }

    public static Action comment(String text) {
        Action a = new Action(ActionType.COMMENT);
        a.text = text;
        return a;
    }

    /** 设置变量：text 存变量名，text2 存值。 */
    public static Action setVar(String name, String value) {
        Action a = new Action(ActionType.SET_VAR);
        a.text = name;
        a.text2 = value;
        return a;
    }

    // ---------------------------------------------------------------- 展示

    /** 生成一行摘要，用于编辑器列表展示，例如 "点击 (540, 1200)"。 */
    public String getSummary() {
        switch (type) {
            case CLICK:
                return "点击 (" + x1 + ", " + y1 + ")";
            case MULTI_CLICK:
                // v2.34.8 节点摘要：几根手指 + 点位
                return "多指点击 "
                        + (text != null && text.contains(",")
                                ? text.split(";").length + "指 " : "")
                        + "(" + x1 + ", " + y1 + ")";
            case SHELL_CLICK:
                // v2.34.6 节点摘要：单点或多点点位
                return "Shell点击 ("
                        + (text != null && text.contains(",")
                                ? text : x1 + ", " + y1)
                        + ")";
            case LONG_CLICK:
                return "长按 (" + x1 + ", " + y1 + ") " + duration + "ms";
            case SWIPE:
                return "滑动 (" + x1 + ", " + y1 + ") → (" + x2 + ", " + y2 + ") " + duration + "ms";
            case INPUT:
                if (x1 > 0 && y1 > 0) {
                    return "输入 (" + x1 + ", " + y1 + ") 「"
                            + (text == null ? "" : text) + "」";
                }
                return "输入「" + (text == null ? "" : text) + "」";
            case WAIT:
                // 随机延迟（v2.15.2）：x1 存最小值，显示「等待 50-500ms」
                if (x1 > 0 && duration >= x1) {
                    return "等待 " + x1 + "-" + duration + "ms";
                }
                return "等待 " + formatDuration(duration);
            case BACK:
                return "按返回键";
            case HOME:
                return "回到桌面";
            case LAUNCH_APP:
                return (op == 1 ? "关闭 " : "启动 ")
                        + (text == null || text.isEmpty()
                                ? (op == 1 ? "当前应用" : "(未填包名)") : text)
                        + (targetIndex == 1 ? " [Shizuku]" : "");
            case CLOSE_APP:
                return "关闭 " + (text == null || text.isEmpty() ? "当前应用" : text);
            case SYS_INFO:
                return "系统信息." + (text2 == null ? "" : text2)
                        + " → " + (text == null ? "" : text);
            case TIME_VAR:
                return "时间[" + (text2 == null || text2.isEmpty()
                        ? "默认" : text2) + "] → " + (text == null ? "" : text);
            case RANDOM_VAR:
                return "随机值 → " + (text == null ? "" : text);
            case JSON_GET:
                return "JSON取值 " + (text3 == null ? "" : text3)
                        + " → " + (text == null ? "" : text);
            case REGEX_GET:
                return "正则提取 → " + (text3 == null ? "" : text3);
            case STR_OP:
                return "文本处理(" + op + ") → " + (text == null ? "" : text);
            case SHELL_CMD:
                return (op == 2 ? "shizuku$ " : op == 1 ? "su# " : "$ ") + (text == null || text.length() > 20
                        ? (text == null ? "" : text.substring(0, Math.min(20, text.length())) + "…")
                        : text)
                        + " → " + (text2 == null || text2.isEmpty() ? "(丢弃输出)" : text2);
            case VAR_SNAPSHOT:
                return op == 1 ? "恢复变量 ← " + text
                        : "导出变量 → " + text;
            case SET_VAR:
                return "设置 " + (text == null || text.isEmpty() ? "变量" : text)
                        + " = " + (text2 == null ? "" : text2);
            case VAR_FROM_CLIPBOARD:
                return "剪贴板 → " + (text == null || text.isEmpty() ? "变量" : text);
            case VAR_TO_CLIPBOARD:
                return (text == null || text.isEmpty() ? "变量" : text) + " → 剪贴板";
            case VAR_FROM_FILE:
                return "文件 → " + (text == null || text.isEmpty() ? "变量" : text)
                        + "（" + (text2 == null || text2.isEmpty() ? "默认文件" : text2) + "）";
            case VAR_TO_FILE:
                return (text == null || text.isEmpty() ? "变量" : text) + " → 文件（"
                        + (text2 == null || text2.isEmpty() ? "默认文件" : text2) + "）";
            case CALC:
                return "计算 「" + (text2 == null || text2.isEmpty() ? "公式" : text2)
                        + "」 → " + (text == null || text.isEmpty() ? "变量" : text);
            case FIND_NODE: {
                int mt = matchType >= 0 && matchType < MATCH_TYPES.length ? matchType : 0;
                int na = nodeAction >= 0 && nodeAction < NODE_ACTIONS.length ? nodeAction : 0;
                String region;
                if (x1 == 0 && y1 == 0 && x2 == 0 && y2 == 0) {
                    region = "全屏";
                } else {
                    region = "(" + x1 + "," + y1 + ")-(" + x2 + "," + y2 + ")";
                }
                int idx = Math.max(1, nodeIndex);
                return "识别 " + MATCH_TYPES[mt] + "「" + (text == null ? "" : text)
                        + "」" + region + " 第" + idx + "个"
                        + (clickOnly == 1 ? " 仅可点击" : "")
                        + " → " + NODE_ACTIONS[na]
                        + (text2 != null && !text2.isEmpty() && na >= 1 && na <= 2
                        ? "（存入 " + text2 + "）" : "");
            }
            case FIND_IMAGE: {
                int na = nodeAction >= 0 && nodeAction < IMAGE_ACTIONS.length ? nodeAction : 0;
                String region;
                if (x1 == 0 && y1 == 0 && x2 == 0 && y2 == 0) {
                    region = "全屏";
                } else {
                    region = "(" + x1 + "," + y1 + ")-(" + x2 + "," + y2 + ")";
                }
                String tpl = text == null ? "" : text;
                int slash = tpl.lastIndexOf('/');
                if (slash >= 0 && slash < tpl.length() - 1) {
                    tpl = tpl.substring(slash + 1);
                }
                return "识别图片「" + tpl + "」" + region + " 相似度" + similarity + " → "
                        + IMAGE_ACTIONS[na]
                        + (text2 != null && !text2.isEmpty() && na == 1
                        ? "（存入 " + text2 + "）" : "");
            }
            case FIND_COLOR: {
                int na = nodeAction >= 0 && nodeAction < IMAGE_ACTIONS.length ? nodeAction : 0;
                String region;
                if (x1 == 0 && y1 == 0 && x2 == 0 && y2 == 0) {
                    region = "全屏";
                } else {
                    region = "(" + x1 + "," + y1 + ")-(" + x2 + "," + y2 + ")";
                }
                return "找色 " + (text == null ? "#??????" : text) + " " + region
                        + " 容差" + similarity + " → " + COLOR_ACTIONS[na]
                        + (text2 != null && !text2.isEmpty() && na == 1
                        ? "（存入 " + text2 + "）" : "");
            }

            case IF: {
                int opIdx = op >= 0 && op < IF_OPERATORS.length ? op : 0;
                String cond;
                if (opIdx == 5 || opIdx == 6) {
                    // 为空 / 不为空：只看左值
                    cond = (text == null ? "" : text) + " " + IF_OPERATORS[opIdx];
                } else {
                    cond = (text == null ? "" : text) + " " + IF_OPERATORS[opIdx]
                            + " " + (text2 == null ? "" : text2);
                }
                String jump = targetIndex > 0 ? (" → 跳到第 " + targetIndex + " 步")
                        : " → 继续下一步";
                return "若 " + cond + jump;
            }

            case COMMENT:
                return "// " + (text == null ? "" : text);
            case LOOP_START:
                return duration > 0 ? "循环 " + duration + " 次开始" : "无限循环开始";
            case LOOP_END:
                return "循环结束（回到配对开始）";
            case FOR_EACH:
                return "遍历「" + (text == null || text.isEmpty() ? "列表变量"
                        : text) + "」→ " + (text2 == null || text2.isEmpty()
                        ? "当前项" : text2)
                        + (text3 != null && !text3.isEmpty()
                        ? "（下标存 " + text3 + "）" : "")
                        + (duration > 0 ? " 最多" + duration + "轮" : "");
            case BREAK:
                return "跳出当前循环";
            case WAIT_COND: {
                int dt = op >= 0 && op < WAIT_COND_TYPES.length ? op : 0;
                String region = (x1 == 0 && y1 == 0 && x2 == 0 && y2 == 0)
                        ? "全屏" : "(" + x1 + "," + y1 + ")-(" + x2 + "," + y2 + ")";
                return "等待" + WAIT_COND_TYPES[dt] + "「"
                        + (text == null ? "" : text) + "」" + region
                        + " 最多 " + formatDuration(duration > 0 ? duration : 5000);
            }
            case RANDOM_CLICK: {
                String region = (x1 == 0 && y1 == 0 && x2 == 0 && y2 == 0)
                        ? "未设置区域" : "(" + x1 + "," + y1 + ")-(" + x2 + "," + y2 + ")";
                return "随机点击 " + region
                        + (duration > 0 ? " 按住 " + duration + "ms" : "");
            }
            case RANDOM_WAIT:
                return "随机等待 " + Math.max(0, x1) + "~"
                        + Math.max(0, duration) + "ms";
            case TOAST: {
                int pos = op >= 0 && op < TOAST_POSITIONS.length ? op : 0;
                return "提示「" + (text == null ? "" : text) + "」"
                        + TOAST_POSITIONS[pos] + " "
                        + (duration > 0 ? formatDuration(duration) : "2.2s");
            }
            case NOTIFY_READ:
                return "读通知栏 → " + (text2 == null || text2.isEmpty() ? "变量" : text2)
                        + (text != null && !text.isEmpty() ? "（含「" + text + "」）" : "");
            case SCREENSHOT_SAVE:
                return "截图 → " + (text == null || text.isEmpty() ? "自动命名" : text) + ".png";
            case GESTURE_PATH:
                return "多点滑动 " + (text == null ? "" : text)
                        + " " + formatDuration(duration);
            case VOLUME: {
                int k = op >= 0 && op < VOLUME_KEYS.length ? op : 0;
                return VOLUME_KEYS[k];
            }
            case HTTP:
                return "HTTP " + (op == 1 ? "POST" : "GET") + " "
                        + (text == null ? "" : text) + " → "
                        + (text2 == null || text2.isEmpty() ? "变量" : text2);
            case SCREEN_BRIGHT: case SCREEN_POWER: case AUTO_ROTATE:
            case FLASHLIGHT: case MEDIA_CTRL: case DND_MODE: case RINGER_MODE:
            case WIFI_SWITCH: case DATA_SWITCH: case AIRPLANE_MODE: case SYS_KEY:
            case REBOOT_DEVICE: case CLEAR_APP_DATA: case APP_INSTALL:
            case FORCE_STOP: case BATTERY_INFO: case APP_LIST:
            case FILE_MGR: case LIST_DIR: case FILE_LINES: case FILE_ZIP:
            case ASK_CHOICE: case ASK_INPUT: case VIBRATE: case TTS_SPEAK:
            case NOTIFY_SEND: case NET_DIAG: case DOWNLOAD_FILE:
            case EXCEL_OP:
                return type.getLabel()
                        + (text == null || text.isEmpty() ? "" : " " + text);
            case DICT_OP: {
                int di = engineToUiOp(DICT_OP_MAP, op >= 0 ? op : 0);
                return "字典" + DICT_OPS[di] + " 「"
                        + (text == null ? "" : text) + "」";
            }
            case LIST_OP: {
                int li = op >= 0 && op < LIST_OPS.length ? op : 0;
                if (li == 3) {
                    return "列表追加 「" + (text2 == null ? "" : text2) + "」 → "
                            + (text == null || text.isEmpty() ? "变量" : text);
                }
                return "列表" + LIST_OPS[li] + " 「" + (text == null ? "" : text) + "」"
                        + (li == 0 ? " 第" + Math.max(1, nodeIndex) + "项" : "")
                        + " → " + (text2 == null || text2.isEmpty() ? "变量" : text2);
            }
            case MULTI_TOUCH: {
                int gi = op >= 0 && op < MULTI_GESTURES.length ? op : 0;
                return MULTI_GESTURES[gi] + " (" + x1 + ", " + y1 + ")"
                        + (text != null && !text.isEmpty() ? " 距离" + text : "")
                        + (gi == 2 && text2 != null && !text2.isEmpty() ? " 向" + text2 : "")
                        + " " + formatDuration(duration > 0 ? duration : 500);
            }
            default:
                return type.getLabel();
        }
    }

    public static String formatDuration(long millis) {
        if (millis < 1000) {
            return millis + "ms";
        }
        double seconds = millis / 1000.0;
        if (seconds < 60) {
            return (seconds == Math.floor(seconds) ? String.valueOf((long) seconds) : String.format("%.1f", seconds)) + "s";
        }
        long minutes = (long) (seconds / 60);
        long rest = Math.round(seconds - minutes * 60);
        return minutes + "分" + rest + "秒";
    }

    // ------------------------------------------------------------ 序列化

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("type", type.name());
        o.put("x1", x1);
        o.put("y1", y1);
        o.put("x2", x2);
        o.put("y2", y2);
        o.put("duration", duration);
        o.put("text", text == null ? "" : text);
        o.put("text2", text2 == null ? "" : text2);
        o.put("op", op);
        o.put("targetIndex", targetIndex);
        o.put("matchType", matchType);
        o.put("nodeAction", nodeAction);
        o.put("nodeIndex", nodeIndex);
        o.put("similarity", similarity);
        o.put("pickList", pickList == null ? "" : pickList);
        o.put("body", body == null ? "" : body);
        o.put("text3", text3 == null ? "" : text3);
        o.put("clickOnly", clickOnly);
        o.put("nodeCountVar", nodeCountVar == null ? "" : nodeCountVar);
        o.put("nodeAllVar", nodeAllVar == null ? "" : nodeAllVar);
        o.put("nodeIdRes", nodeIdRes == null ? "" : nodeIdRes);
        o.put("nodeClass", nodeClass == null ? "" : nodeClass);
        o.put("nodeDesc", nodeDesc == null ? "" : nodeDesc);
        o.put("nodePkg", nodePkg == null ? "" : nodePkg);
        o.put("nodeDepth", nodeDepth);
        o.put("nodePath", nodePath == null ? "" : nodePath);
        o.put("nodeSubText", nodeSubText == null ? "" : nodeSubText);
        o.put("nodeSW", nodeSW);
        o.put("nodeSH", nodeSH);
        o.put("nodeAppWin", nodeAppWin);
        o.put("nodeClickMode", nodeClickMode);
        o.put("nodeProp", nodeProp);
        o.put("nodeRunCount", nodeRunCount);
        o.put("nodeDblGapMax", nodeDblGapMax);
        o.put("nodeAnchorDir", nodeAnchorDir);
        o.put("nodeAnchorDist", nodeAnchorDist);
        o.put("nodeCacheMatch", nodeCacheMatch);
        o.put("nodePressMs", nodePressMs);
        o.put("nodeJitter", nodeJitter);
        o.put("nodeActDelay", nodeActDelay);
        o.put("nodeActDelayMax", nodeActDelayMax);
        o.put("nodeDblGapMs", nodeDblGapMs);
        o.put("nodePressure", nodePressure);
        o.put("nodeTouchSize", nodeTouchSize);
        o.put("nodeTapCount", nodeTapCount);
        o.put("nodeTapCountMax", nodeTapCountMax);
        o.putOpt("nodeChain", nodeChain == null ? "" : nodeChain);
        o.put("frameX1", frameX1);
        o.put("frameY1", frameY1);
        o.put("frameX2", frameX2);
        o.put("frameY2", frameY2);
        o.put("regionSrc", regionSrc);
        o.put("pollMs", pollMs);
        o.put("preWaitMin", preWaitMin);
        o.put("preWaitMax", preWaitMax);
        o.put("filterDenoise", filterDenoise);
        o.put("filterContrast", filterContrast);
        o.put("filterInvert", filterInvert);
        o.put("filterThreshold", filterThreshold);
        o.put("filterMultiScale", filterMultiScale);
        o.put("filterChannel", filterChannel);
        o.put("filterBandLo", filterBandLo);
        o.put("filterBandHi", filterBandHi);
        o.put("filterEdge", filterEdge);
        o.put("filterMask", filterMask == null ? "" : filterMask);
        o.put("tplExtra", tplExtra == null ? "" : tplExtra);
        o.put("imgWaitGone", imgWaitGone);
        o.put("imgRandOffset", imgRandOffset);
        o.put("imgQuiet", imgQuiet);
        o.put("imgMatchMode", imgMatchMode);
        o.put("imgGatePkg", imgGatePkg == null ? "" : imgGatePkg);
        o.put("imgTplScales", imgTplScales);
        o.put("ocrMulti", ocrMulti);
        o.put("ocrKeep", ocrKeep);
        o.put("ocrConf", ocrConf);
        o.put("ocrLineN", ocrLineN);
        o.put("ocrWaitGone", ocrWaitGone);
        o.put("ocrEngine", ocrEngine);
        o.put("ocrChange", ocrChange);
        o.put("ocrAct", ocrAct);
        o.put("ocrShare", ocrShare);
        if (regionVar != null) {
            o.put("regionVar", regionVar);
        }
        o.put("enabled", enabled);
        o.put("condType", condType);
        o.put("condText", condText == null ? "" : condText);
        o.put("condNum", condNum);
        o.put("retryLimit", retryLimit);
        o.put("retryInterval", retryInterval);
        o.put("condRegion", condRegion == null ? "" : condRegion);
        o.put("listen", listen == null ? "" : listen);
        return o;
    }

    public static Action fromJson(JSONObject o) {
        Action a = new Action();
        a.type = ActionType.fromName(o.optString("type", ActionType.WAIT.name()));
        a.x1 = o.optInt("x1", 0);
        a.y1 = o.optInt("y1", 0);
        a.x2 = o.optInt("x2", 0);
        a.y2 = o.optInt("y2", 0);
        a.duration = o.optLong("duration", 0);
        String text = o.optString("text", "");
        a.text = text.isEmpty() ? null : text;
        String text2 = o.optString("text2", "");
        a.text2 = text2.isEmpty() ? null : text2;
        a.op = o.optInt("op", 0);
        a.targetIndex = o.optInt("targetIndex", 0);
        a.matchType = o.optInt("matchType", 0);
        a.nodeAction = o.optInt("nodeAction", 0);
        a.nodeIndex = o.optInt("nodeIndex", 1);
        a.similarity = o.optInt("similarity", 80);
        String pickList = o.optString("pickList", "");
        a.pickList = pickList.isEmpty() ? null : pickList;
        String body = o.optString("body", "");
        a.body = body.isEmpty() ? null : body;
        String text3 = o.optString("text3", "");
        a.text3 = text3.isEmpty() ? null : text3;
        a.clickOnly = o.optInt("clickOnly", 0);
        String nodeCountVar = o.optString("nodeCountVar", "");
        a.nodeCountVar = nodeCountVar.isEmpty() ? null : nodeCountVar;
        String nodeAllVar = o.optString("nodeAllVar", "");
        a.nodeAllVar = nodeAllVar.isEmpty() ? null : nodeAllVar;
        String nodeIdRes = o.optString("nodeIdRes", "");
        a.nodeIdRes = nodeIdRes.isEmpty() ? null : nodeIdRes;
        String nodeClass = o.optString("nodeClass", "");
        a.nodeClass = nodeClass.isEmpty() ? null : nodeClass;
        String nodeDesc = o.optString("nodeDesc", "");
        a.nodeDesc = nodeDesc.isEmpty() ? null : nodeDesc;
        String nodePkg = o.optString("nodePkg", "");
        a.nodePkg = nodePkg.isEmpty() ? null : nodePkg;
        a.nodeDepth = o.optInt("nodeDepth", -1);
        String nodePathS = o.optString("nodePath", "");
        a.nodePath = nodePathS.isEmpty() ? null : nodePathS;
        String nodeSubS = o.optString("nodeSubText", "");
        a.nodeSubText = nodeSubS.isEmpty() ? null : nodeSubS;
        a.nodeSW = o.optInt("nodeSW", 0);
        a.nodeSH = o.optInt("nodeSH", 0);
        a.nodeAppWin = o.optInt("nodeAppWin", 0);
        a.nodeClickMode = o.optInt("nodeClickMode", 0);
        a.nodeProp = o.optInt("nodeProp", 0);
        a.nodeRunCount = o.optInt("nodeRunCount", 1);
        a.nodeDblGapMax = o.optInt("nodeDblGapMax", 0);
        a.nodeAnchorDir = o.optInt("nodeAnchorDir", 0);
        a.nodeAnchorDist = o.optInt("nodeAnchorDist", 0);
        a.nodeCacheMatch = o.optInt("nodeCacheMatch", 0);
        a.nodePressMs = o.optInt("nodePressMs", 0);
        a.nodeJitter = o.optInt("nodeJitter", 0);
        a.nodeActDelay = o.optInt("nodeActDelay", 0);
        a.nodeActDelayMax = o.optInt("nodeActDelayMax", 0);
        a.nodeDblGapMs = o.optInt("nodeDblGapMs", 0);
        a.nodePressure = o.optInt("nodePressure", 0);
        a.nodeTouchSize = o.optInt("nodeTouchSize", 0);
        a.nodeTapCount = o.optInt("nodeTapCount", 1);
        a.nodeTapCountMax = o.optInt("nodeTapCountMax", 0);
        String ch = o.optString("nodeChain", null);
        a.nodeChain = (ch == null || ch.isEmpty()) ? null : ch;
        a.frameX1 = o.optInt("frameX1", 0);
        a.frameY1 = o.optInt("frameY1", 0);
        a.frameX2 = o.optInt("frameX2", 0);
        a.frameY2 = o.optInt("frameY2", 0);
        a.regionSrc = o.optInt("regionSrc", 0);
        a.pollMs = o.optInt("pollMs", 0);
        a.preWaitMin = o.optInt("preWaitMin", 0);
        a.preWaitMax = o.optInt("preWaitMax", 0);
        a.filterDenoise = o.optInt("filterDenoise", 0);
        a.filterContrast = o.optInt("filterContrast", 0);
        a.filterInvert = o.optBoolean("filterInvert", false);
        a.filterThreshold = o.optInt("filterThreshold", -1);
        a.filterMultiScale = o.optBoolean("filterMultiScale", false);
        a.filterChannel = o.optInt("filterChannel", 0);
        a.filterBandLo = o.optInt("filterBandLo", -1);
        a.filterBandHi = o.optInt("filterBandHi", -1);
        a.filterEdge = o.optBoolean("filterEdge", false);
        String filterMask = o.optString("filterMask", "");
        a.filterMask = filterMask.isEmpty() ? null : filterMask;
        String tplExtra = o.optString("tplExtra", "");
        a.tplExtra = tplExtra.isEmpty() ? null : tplExtra;
        a.imgWaitGone = o.optBoolean("imgWaitGone", false);
        a.imgRandOffset = o.optBoolean("imgRandOffset", false);
        a.imgQuiet = o.optBoolean("imgQuiet", false);
        a.imgMatchMode = o.optInt("imgMatchMode", 0);
        String imgGatePkg = o.optString("imgGatePkg", "");
        a.imgGatePkg = imgGatePkg.isEmpty() ? null : imgGatePkg;
        a.imgTplScales = o.optBoolean("imgTplScales", false);
        a.ocrMulti = o.optInt("ocrMulti", 0);
        a.ocrKeep = o.optInt("ocrKeep", 0);
        a.ocrConf = o.optInt("ocrConf", 0);
        a.ocrLineN = o.optInt("ocrLineN", 0);
        a.ocrWaitGone = o.optBoolean("ocrWaitGone", false);
        a.ocrEngine = o.optInt("ocrEngine", 0);
        a.ocrChange = o.optInt("ocrChange", 0);
        a.ocrAct = o.optInt("ocrAct", 0);
        a.ocrShare = o.optInt("ocrShare", 0);
        String rv = o.optString("regionVar", "");
        a.regionVar = rv.isEmpty() ? null : rv;
        a.enabled = o.optBoolean("enabled", true);
        a.condType = o.optInt("condType", 0);
        String condText = o.optString("condText", "");
        a.condText = condText.isEmpty() ? null : condText;
        a.condNum = o.optInt("condNum", 0);
        a.retryLimit = o.optInt("retryLimit", 0);
        a.retryInterval = o.optInt("retryInterval", 0);
        String condRegionS = o.optString("condRegion", "");
        a.condRegion = condRegionS.isEmpty() ? null : condRegionS;
        String listenS = o.optString("listen", "");
        a.listen = listenS.isEmpty() ? null : listenS;
        a.listenCacheValid = false;
        return a;
    }

    public Action copy() {
        Action a = new Action();
        a.id = id;
        a.scriptId = scriptId;
        a.order = order;
        a.type = type;
        a.x1 = x1;
        a.y1 = y1;
        a.x2 = x2;
        a.y2 = y2;
        a.duration = duration;
        a.text = text;
        a.text2 = text2;
        a.op = op;
        a.targetIndex = targetIndex;
        a.matchType = matchType;
        a.nodeAction = nodeAction;
        a.nodeIndex = nodeIndex;
        a.similarity = similarity;
        a.pickList = pickList;
        a.body = body;
        a.text3 = text3;
        a.clickOnly = clickOnly;
        a.nodeIdRes = nodeIdRes;
        a.nodeClass = nodeClass;
        a.nodeDesc = nodeDesc;
        a.nodePkg = nodePkg;
        a.nodeDepth = nodeDepth;
        a.nodePath = nodePath;
        a.nodeSubText = nodeSubText;
        a.nodeSW = nodeSW;
        a.nodeSH = nodeSH;
        a.nodeAppWin = nodeAppWin;
        a.nodeClickMode = nodeClickMode;
        a.nodeProp = nodeProp;
        a.nodeRunCount = nodeRunCount;
        a.nodeDblGapMax = nodeDblGapMax;
        a.nodeAnchorDir = nodeAnchorDir;
        a.nodeAnchorDist = nodeAnchorDist;
        a.nodeCacheMatch = nodeCacheMatch;
        a.nodePressMs = nodePressMs;
        a.nodeJitter = nodeJitter;
        a.nodeActDelay = nodeActDelay;
        a.nodeActDelayMax = nodeActDelayMax;
        a.nodeDblGapMs = nodeDblGapMs;
        a.nodePressure = nodePressure;
        a.nodeTouchSize = nodeTouchSize;
        a.nodeTapCount = nodeTapCount;
        a.nodeTapCountMax = nodeTapCountMax;
        a.nodeChain = nodeChain;
        a.frameX1 = frameX1;
        a.frameY1 = frameY1;
        a.frameX2 = frameX2;
        a.frameY2 = frameY2;
        a.regionSrc = regionSrc;
        a.pollMs = pollMs;
        a.preWaitMin = preWaitMin;
        a.preWaitMax = preWaitMax;
        a.filterDenoise = filterDenoise;
        a.filterContrast = filterContrast;
        a.filterInvert = filterInvert;
        a.filterThreshold = filterThreshold;
        a.filterMultiScale = filterMultiScale;
        a.filterChannel = filterChannel;
        a.filterBandLo = filterBandLo;
        a.filterBandHi = filterBandHi;
        a.filterEdge = filterEdge;
        a.filterMask = filterMask;
        a.tplExtra = tplExtra;
        a.imgWaitGone = imgWaitGone;
        a.imgRandOffset = imgRandOffset;
        a.imgQuiet = imgQuiet;
        a.imgMatchMode = imgMatchMode;
        a.imgGatePkg = imgGatePkg;
        a.imgTplScales = imgTplScales;
        a.ocrMulti = ocrMulti;
        a.ocrKeep = ocrKeep;
        a.ocrConf = ocrConf;
        a.ocrLineN = ocrLineN;
        a.ocrWaitGone = ocrWaitGone;
        a.ocrEngine = ocrEngine;
        a.ocrChange = ocrChange;
        a.ocrAct = ocrAct;
        a.ocrShare = ocrShare;
        a.regionVar = regionVar;
        a.enabled = enabled;
        a.condType = condType;
        a.condText = condText;
        a.condNum = condNum;
        a.retryLimit = retryLimit;
        a.retryInterval = retryInterval;
        a.condRegion = condRegion;
        a.listen = listen;
        return a;
    }

    // ------------------------------------------------------------ 访问器

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getScriptId() {
        return scriptId;
    }

    public void setScriptId(long scriptId) {
        this.scriptId = scriptId;
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    public ActionType getType() {
        return type;
    }

    public void setType(ActionType type) {
        this.type = type;
    }

    public int getX1() {
        return x1;
    }

    public void setX1(int x1) {
        this.x1 = x1;
    }

    public int getFrameX1() {
        return frameX1;
    }

    public void setFrameX1(int v) {
        this.frameX1 = v;
    }

    public int getFrameY1() {
        return frameY1;
    }

    public void setFrameY1(int v) {
        this.frameY1 = v;
    }

    public int getFrameX2() {
        return frameX2;
    }

    public void setFrameX2(int v) {
        this.frameX2 = v;
    }

    public int getFrameY2() {
        return frameY2;
    }

    public void setFrameY2(int v) {
        this.frameY2 = v;
    }

    public int getRegionSrc() {
        return regionSrc;
    }

    public void setRegionSrc(int v) {
        this.regionSrc = v;
    }

    public int getPollMs() {
        return pollMs;
    }

    public void setPollMs(int v) {
        this.pollMs = v;
    }

    public int getY1() {
        return y1;
    }

    public void setY1(int y1) {
        this.y1 = y1;
    }

    public int getX2() {
        return x2;
    }

    public void setX2(int x2) {
        this.x2 = x2;
    }

    public int getY2() {
        return y2;
    }

    public void setY2(int y2) {
        this.y2 = y2;
    }

    public long getDuration() {
        return duration;
    }

    public void setDuration(long duration) {
        this.duration = duration;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getText2() {
        return text2;
    }

    public void setText2(String text2) {
        this.text2 = text2;
    }

    public int getOp() {
        return op;
    }

    public void setOp(int op) {
        this.op = op;
    }

    public int getTargetIndex() {
        return targetIndex;
    }

    public void setTargetIndex(int targetIndex) {
        this.targetIndex = targetIndex;
    }

    public int getMatchType() {
        return matchType;
    }

    public void setMatchType(int matchType) {
        this.matchType = matchType;
    }

    public int getNodeAction() {
        return nodeAction;
    }

    public void setNodeAction(int nodeAction) {
        this.nodeAction = nodeAction;
    }

    public int getNodeIndex() {
        return nodeIndex;
    }

    public void setNodeIndex(int nodeIndex) {
        this.nodeIndex = nodeIndex;
    }

    public String getPickList() {
        return pickList;
    }

    public void setPickList(String pickList) {
        this.pickList = pickList;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public String getText3() {
        return text3;
    }

    public void setText3(String text3) {
        this.text3 = text3;
    }

    public int getClickOnly() {
        return clickOnly;
    }

    public void setClickOnly(int clickOnly) {
        this.clickOnly = clickOnly;
    }

    public int getPreWaitMin() {
        return preWaitMin;
    }

    public void setPreWaitMin(int preWaitMin) {
        this.preWaitMin = preWaitMin;
    }

    public int getPreWaitMax() {
        return preWaitMax;
    }

    public void setPreWaitMax(int preWaitMax) {
        this.preWaitMax = preWaitMax;
    }

    public int getCondType() {
        return condType;
    }

    public void setCondType(int condType) {
        this.condType = condType;
    }

    public String getCondText() {
        return condText;
    }

    public void setCondText(String condText) {
        this.condText = condText;
    }

    public int getCondNum() {
        return condNum;
    }

    public void setCondNum(int condNum) {
        this.condNum = condNum;
    }

    public int getRetryLimit() {
        return retryLimit;
    }

    public void setRetryLimit(int retryLimit) {
        this.retryLimit = retryLimit;
    }

    public int getRetryInterval() {
        return retryInterval;
    }

    public void setRetryInterval(int retryInterval) {
        this.retryInterval = retryInterval;
    }

    public String getCondRegion() {
        return condRegion;
    }

    public void setCondRegion(String condRegion) {
        this.condRegion = (condRegion == null || condRegion.isEmpty())
                ? null : condRegion;
    }

    public String getListen() {
        return listen;
    }

    public void setListen(String listen) {
        this.listen = (listen == null || listen.isEmpty()) ? null : listen;
        listenCacheValid = false;
    }

    /** 监听动作时机数：0~6=节点生命周期 7 时机，7=重试前，8=重试后。 */
    public static final int LISTEN_SLOTS = 9;

    /** 监听动作时机名（下标即时机号），供 UI 与引擎日志统一使用。 */
    public static final String[] LISTEN_AT_NAMES = {
            "检查运行条件前", "运行条件满足后", "运行条件失败后",
            "动作开始运行前", "动作运行成功后", "动作运行失败后",
            "动作运行继续后", "动作重试前", "动作重试后"};

    // ---- 监听钩子解析缓存（v2.37.30）：listen 是 JSON 字符串，
    // 此前每次 listenHookAt 都重新 new JSONObject——一次节点执行最多
    // 解析 7 次。这里在 listen 变更时失效重建，读取走内存缓存。 ----
    private transient Action[] listenHookCache;
    private transient boolean[] listenHookOffCache;
    private transient boolean listenCacheValid;

    private void invalidateListenCache() {
        listenCacheValid = false;
    }

    /** 解析 listen JSON 到缓存（停用键为 "Noff"）。 */
    private void ensureListenCache() {
        if (listenCacheValid) {
            return;
        }
        listenHookCache = new Action[LISTEN_SLOTS];
        listenHookOffCache = new boolean[LISTEN_SLOTS];
        if (listen != null) {
            try {
                org.json.JSONObject o = new org.json.JSONObject(listen);
                for (int i = 0; i < LISTEN_SLOTS; i++) {
                    org.json.JSONObject h = o.optJSONObject(String.valueOf(i));
                    if (h != null) {
                        listenHookCache[i] = Action.fromJson(h);
                    }
                    listenHookOffCache[i] = o.optBoolean(i + "off", false);
                }
            } catch (Exception ignored) {
                // G18: 静默吞异常改为留痕，线上问题可查
                android.util.Log.w("ZdjlIgnored",
                        "Action listen parse: " + ignored);
            }
        }
        listenCacheValid = true;
    }

    /**
     * 读取某时机的监听子动作，未设置或已停用返回 null。
     * 引擎执行与 UI 摘要共用本方法；需要含停用态的原始钩子用 {@link #listenHookRawAt}。
     */
    public Action listenHookAt(int at) {
        Action h = listenHookRawAt(at);
        return h == null || isListenHookOff(at) ? null : h;
    }

    /** 读取某时机的原始监听子动作（不管停用态），未设置返回 null。 */
    public Action listenHookRawAt(int at) {
        if (at < 0 || at >= LISTEN_SLOTS) {
            return null;
        }
        ensureListenCache();
        return listenHookCache[at];
    }

    /** 某时机的钩子是否处于停用态。 */
    public boolean isListenHookOff(int at) {
        if (at < 0 || at >= LISTEN_SLOTS) {
            return false;
        }
        ensureListenCache();
        return listenHookOffCache[at];
    }

    /** 停用/启用某时机的钩子（未设置钩子时无效果）。 */
    public void setListenHookOff(int at, boolean off) {
        if (at < 0 || at >= LISTEN_SLOTS || listenHookRawAt(at) == null) {
            return;
        }
        try {
            org.json.JSONObject o = listen == null
                    ? new org.json.JSONObject()
                    : new org.json.JSONObject(listen);
            if (off) {
                o.put(at + "off", true);
            } else {
                o.remove(at + "off");
            }
            setListen(o.length() == 0 ? null : o.toString());
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "Action Exception: " + ignored);
        }
    }

    /** 读取全部时机（数组长度 LISTEN_SLOTS，未设置为 null）。 */
    public Action[] listenHooksAll() {
        Action[] arr = new Action[LISTEN_SLOTS];
        for (int i = 0; i < LISTEN_SLOTS; i++) {
            arr[i] = listenHookAt(i);
        }
        return arr;
    }

    /** 设置/清除某时机的监听子动作（hook 为 null 清除，同时清除停用标记）。 */
    public void setListenHook(int at, Action hook) {
        if (at < 0 || at >= LISTEN_SLOTS) {
            return;
        }
        try {
            org.json.JSONObject o = listen == null
                    ? new org.json.JSONObject()
                    : new org.json.JSONObject(listen);
            if (hook == null) {
                o.remove(String.valueOf(at));
                o.remove(at + "off");
            } else {
                o.put(String.valueOf(at), hook.toJson());
            }
            setListen(o.length() == 0 ? null : o.toString());
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "Action Exception: " + ignored);
        }
    }

    /** 已设置的监听动作个数（不含停用标记键）。 */
    public int listenCount() {
        if (listen == null) {
            return 0;
        }
        ensureListenCache();
        int n = 0;
        for (int i = 0; i < LISTEN_SLOTS; i++) {
            if (listenHookCache[i] != null) {
                n++;
            }
        }
        return n;
    }

    /** 运行条件的单行摘要（配置对话框「执行条件」行与说明用）。 */
    public String condSummary() {
        switch (condType) {
            case 1:
                return "出现文字「" + (condText == null ? "" : condText) + "」";
            case 2: {
                String p = condText == null ? "" : condText;
                int slash = p.lastIndexOf('/');
                return "出现图片「" + (slash >= 0 ? p.substring(slash + 1) : p)
                        + "」" + regionSuffix();
            }
            case 3:
                return "出现颜色 " + (condText == null ? "未设置" : condText)
                        + regionSuffix();
            case 4:
                return condNum > 0 ? "最多运行 " + condNum + " 次" : "不限制次数";
            case 5:
                return "随机运行 " + (condNum > 0 ? condNum : 50) + "%";
            case 6:
                return "在 " + (condText == null || condText.isEmpty()
                        ? "未设置时间" : condText) + " 之后";
            case 7:
                return "间隔 " + Math.max(0, condNum) + " 秒";
            case 8: {
                int mt = condNum >= 0 && condNum < MATCH_TYPES.length
                        ? condNum : 0;
                return "出现" + MATCH_TYPES[mt] + "「"
                        + (condText == null ? "" : condText) + "」"
                        + regionSuffix();
            }
            default:
                return "默认直接执行";
        }
    }

    /** 限制区域摘要（condType 2/3/8）。 */
    private String regionSuffix() {
        if (condType < 2 || condType > 8
                || condRegion == null || condRegion.isEmpty()) {
            return "";
        }
        return "（区域 " + condRegion + "）";
    }

    /** 出现类条件的重复检查摘要，如「·重复检查至成功」。 */
    public String retrySummary() {
        if (condType != 1 && condType != 2 && condType != 3 && condType != 8) {
            return null;
        }
        if (retryLimit > 0) {
            return "重复检查最多 " + retryLimit + " 次";
        }
        return "重复检查直到成功";
    }

    public int getFilterDenoise() {
        return filterDenoise;
    }

    public void setFilterDenoise(int filterDenoise) {
        this.filterDenoise = filterDenoise;
    }

    public int getFilterContrast() {
        return filterContrast;
    }

    public void setFilterContrast(int filterContrast) {
        this.filterContrast = filterContrast;
    }

    public boolean isFilterInvert() {
        return filterInvert;
    }

    public void setFilterInvert(boolean filterInvert) {
        this.filterInvert = filterInvert;
    }

    public int getFilterThreshold() {
        return filterThreshold;
    }

    public void setFilterThreshold(int filterThreshold) {
        this.filterThreshold = filterThreshold;
    }

    public boolean isFilterMultiScale() {
        return filterMultiScale;
    }

    public void setFilterMultiScale(boolean filterMultiScale) {
        this.filterMultiScale = filterMultiScale;
    }

    public int getFilterChannel() {
        return filterChannel;
    }

    public void setFilterChannel(int filterChannel) {
        this.filterChannel = filterChannel;
    }

    public int getFilterBandLo() {
        return filterBandLo;
    }

    public void setFilterBandLo(int filterBandLo) {
        this.filterBandLo = filterBandLo;
    }

    public int getFilterBandHi() {
        return filterBandHi;
    }

    public void setFilterBandHi(int filterBandHi) {
        this.filterBandHi = filterBandHi;
    }

    public boolean isFilterEdge() {
        return filterEdge;
    }

    public void setFilterEdge(boolean filterEdge) {
        this.filterEdge = filterEdge;
    }

    public String getTplExtra() {
        return tplExtra;
    }

    public void setTplExtra(String tplExtra) {
        this.tplExtra = tplExtra;
    }

    public boolean isImgWaitGone() {
        return imgWaitGone;
    }

    public boolean isImgQuiet() {
        return imgQuiet;
    }

    public void setImgQuiet(boolean imgQuiet) {
        this.imgQuiet = imgQuiet;
    }

    public boolean isImgTplScales() {
        return imgTplScales;
    }

    public void setImgTplScales(boolean imgTplScales) {
        this.imgTplScales = imgTplScales;
    }

    public int getOcrMulti() {
        return ocrMulti;
    }

    public void setOcrMulti(int ocrMulti) {
        this.ocrMulti = ocrMulti;
    }

    public int getOcrKeep() {
        return ocrKeep;
    }

    public void setOcrKeep(int ocrKeep) {
        this.ocrKeep = ocrKeep;
    }

    public int getOcrConf() {
        return ocrConf;
    }

    public void setOcrConf(int ocrConf) {
        this.ocrConf = ocrConf;
    }

    public int getOcrLineN() {
        return ocrLineN;
    }

    public void setOcrLineN(int ocrLineN) {
        this.ocrLineN = ocrLineN;
    }

    public boolean isOcrWaitGone() {
        return ocrWaitGone;
    }

    public void setOcrWaitGone(boolean ocrWaitGone) {
        this.ocrWaitGone = ocrWaitGone;
    }

    public int getOcrEngine() {
        return ocrEngine;
    }

    public void setOcrEngine(int ocrEngine) {
        this.ocrEngine = ocrEngine;
    }

    public int getOcrChange() {
        return ocrChange;
    }

    public void setOcrChange(int ocrChange) {
        this.ocrChange = ocrChange;
    }

    public int getOcrAct() {
        return ocrAct;
    }

    public void setOcrAct(int ocrAct) {
        this.ocrAct = ocrAct;
    }

    public int getOcrShare() {
        return ocrShare;
    }

    public void setOcrShare(int ocrShare) {
        this.ocrShare = ocrShare;
    }

    public String getRegionVar() {
        return regionVar;
    }

    public void setRegionVar(String regionVar) {
        this.regionVar = regionVar;
    }

    public void setImgWaitGone(boolean imgWaitGone) {
        this.imgWaitGone = imgWaitGone;
    }

    public boolean isImgRandOffset() {
        return imgRandOffset;
    }

    public void setImgRandOffset(boolean imgRandOffset) {
        this.imgRandOffset = imgRandOffset;
    }

    public int getImgMatchMode() {
        return imgMatchMode;
    }

    public void setImgMatchMode(int imgMatchMode) {
        this.imgMatchMode = imgMatchMode;
    }

    public String getImgGatePkg() {
        return imgGatePkg;
    }

    public void setImgGatePkg(String imgGatePkg) {
        this.imgGatePkg = imgGatePkg;
    }

    public String getFilterMask() {
        return filterMask;
    }

    public void setFilterMask(String filterMask) {
        this.filterMask = filterMask;
    }

    public int getSimilarity() {
        return similarity;
    }

    public void setSimilarity(int similarity) {
        this.similarity = similarity;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getNodeIdRes() {
        return nodeIdRes;
    }

    public String getNodeCountVar() {
        return nodeCountVar;
    }

    public void setNodeCountVar(String nodeCountVar) {
        this.nodeCountVar = nodeCountVar;
    }

    public String getNodeAllVar() {
        return nodeAllVar;
    }

    public void setNodeAllVar(String nodeAllVar) {
        this.nodeAllVar = nodeAllVar;
    }

    public void setNodeIdRes(String nodeIdRes) {
        this.nodeIdRes = nodeIdRes;
    }

    public String getNodeClass() {
        return nodeClass;
    }

    public void setNodeClass(String nodeClass) {
        this.nodeClass = nodeClass;
    }

    public String getNodeDesc() {
        return nodeDesc;
    }

    public void setNodeDesc(String nodeDesc) {
        this.nodeDesc = nodeDesc;
    }

    public String getNodePkg() {
        return nodePkg;
    }

    public void setNodePkg(String nodePkg) {
        this.nodePkg = nodePkg;
    }

    public int getNodeDepth() {
        return nodeDepth;
    }

    public void setNodeDepth(int nodeDepth) {
        this.nodeDepth = nodeDepth;
    }

    public String getNodePath() {
        return nodePath;
    }

    public void setNodePath(String nodePath) {
        this.nodePath = (nodePath == null || nodePath.isEmpty()) ? null : nodePath;
    }

    public String getNodeSubText() {
        return nodeSubText;
    }

    public void setNodeSubText(String nodeSubText) {
        this.nodeSubText = (nodeSubText == null || nodeSubText.isEmpty())
                ? null : nodeSubText;
    }

    public int getNodeSW() {
        return nodeSW;
    }

    public void setNodeSW(int nodeSW) {
        this.nodeSW = nodeSW;
    }

    public int getNodeSH() {
        return nodeSH;
    }

    public void setNodeSH(int nodeSH) {
        this.nodeSH = nodeSH;
    }

    public int getNodeAppWin() {
        return nodeAppWin;
    }

    public void setNodeAppWin(int nodeAppWin) {
        this.nodeAppWin = nodeAppWin;
    }

    public int getNodeRunCount() {
        return nodeRunCount;
    }

    public void setNodeRunCount(int nodeRunCount) {
        this.nodeRunCount = nodeRunCount;
    }

    public int getNodeAnchorDir() {
        return nodeAnchorDir;
    }

    public void setNodeAnchorDir(int nodeAnchorDir) {
        this.nodeAnchorDir = nodeAnchorDir;
    }

    public int getNodeCacheMatch() {
        return nodeCacheMatch;
    }

    public void setNodeCacheMatch(int nodeCacheMatch) {
        this.nodeCacheMatch = nodeCacheMatch;
    }

    public int getNodeAnchorDist() {
        return nodeAnchorDist;
    }

    public void setNodeAnchorDist(int nodeAnchorDist) {
        this.nodeAnchorDist = nodeAnchorDist;
    }

    public int getNodeDblGapMax() {
        return nodeDblGapMax;
    }

    public void setNodeDblGapMax(int nodeDblGapMax) {
        this.nodeDblGapMax = nodeDblGapMax;
    }

    public int getNodeProp() {
        return nodeProp;
    }

    public void setNodeProp(int nodeProp) {
        this.nodeProp = nodeProp;
    }

    public int getNodeClickMode() {
        return nodeClickMode;
    }

    public void setNodeClickMode(int nodeClickMode) {
        this.nodeClickMode = nodeClickMode;
    }

    public int getNodePressMs() {
        return nodePressMs;
    }

    public void setNodePressMs(int nodePressMs) {
        this.nodePressMs = nodePressMs;
    }

    public String getNodeChain() {
        return nodeChain;
    }

    public void setNodeChain(String nodeChain) {
        this.nodeChain = (nodeChain == null || nodeChain.trim().isEmpty())
                ? null : nodeChain;
    }

    public int getNodeTapCountMax() {
        return nodeTapCountMax;
    }

    public void setNodeTapCountMax(int nodeTapCountMax) {
        this.nodeTapCountMax = nodeTapCountMax;
    }

    public int getNodeJitter() {
        return nodeJitter;
    }

    public void setNodeJitter(int nodeJitter) {
        this.nodeJitter = nodeJitter;
    }

    public int getNodeActDelay() {
        return nodeActDelay;
    }

    public void setNodeActDelay(int nodeActDelay) {
        this.nodeActDelay = nodeActDelay;
    }

    public int getNodeActDelayMax() {
        return nodeActDelayMax;
    }

    public void setNodeActDelayMax(int nodeActDelayMax) {
        this.nodeActDelayMax = nodeActDelayMax;
    }

    public int getNodeDblGapMs() {
        return nodeDblGapMs;
    }

    public void setNodeDblGapMs(int nodeDblGapMs) {
        this.nodeDblGapMs = nodeDblGapMs;
    }

    public int getNodePressure() {
        return nodePressure;
    }

    public void setNodePressure(int nodePressure) {
        this.nodePressure = nodePressure;
    }

    public int getNodeTouchSize() {
        return nodeTouchSize;
    }

    public void setNodeTouchSize(int nodeTouchSize) {
        this.nodeTouchSize = nodeTouchSize;
    }

    public int getNodeTapCount() {
        return nodeTapCount;
    }

    public void setNodeTapCount(int nodeTapCount) {
        this.nodeTapCount = nodeTapCount;
    }
}
