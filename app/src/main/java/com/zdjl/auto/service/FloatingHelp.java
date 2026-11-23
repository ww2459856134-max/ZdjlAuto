package com.zdjl.auto.service;

import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.zdjl.auto.model.Action;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第一批：帮助对话框簇。
 * 从 FloatingService 迁出（约 560 行）：使用说明按钮路由、通用帮助弹窗、
 * Shell点击/多指点击/变量/点击/输入节点说明、通用节点说明（showNodeHelp）。
 * 通过包内可见的 s.dp/s.boxBg/s.showOverlayDialog/s.configAction 与宿主协作，
 * Service 内保留同名一行委托，调用点零改动。
 */
final class FloatingHelp {

    private final FloatingService s;

    FloatingHelp(FloatingService s) {
        this.s = s;
    }

    /** v2.37.50 按当前配置节点类型路由到对应帮助弹窗（顶栏图标按钮共用）。 */
    void openHelpForCurrent() {
        Action a = s.configAction;
        if (a == null) return;
        switch (a.getType()) {
            case SHELL_CLICK: showShellClickHelp(); break;
            case MULTI_CLICK: showMultiClickHelp(); break;
            case SET_VAR: case LIST_OP: case DICT_OP: case CALC:
            case VAR_SNAPSHOT: case WAIT_COND: showVarHelp(); break;
            case CLICK: case LONG_CLICK: case SWIPE:
                showClickHelp(); break;
            default: showNodeHelp(a.getType()); break;
        }
    }

    /** v2.37.50 节点配置面板右上角的「?」圆形图标按钮。 */
    TextView makeHelpIconBtn() {
        TextView btn = new TextView(s);
        btn.setText("?");
        btn.setTextColor(0xFF3D6BFB);
        btn.setTextSize(14);
        btn.setTypeface(null, android.graphics.Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bg.setColor(0x143D6BFB);
        btn.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                s.dp(28), s.dp(28));
        btn.setLayoutParams(lp);
        btn.setClickable(true);
        btn.setContentDescription("使用说明");
        btn.setOnClickListener(v -> openHelpForCurrent());
        return btn;
    }

    /** v2.35.1 使用说明按钮：按当前配置节点类型路由到对应帮助弹窗。 */
    TextView makeHelpBtnRow() {
        TextView btn = new TextView(s);
        btn.setText("使用说明");
        btn.setTextColor(0xFF3D6BFB);
        btn.setTextSize(12);
        btn.setTypeface(null, android.graphics.Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setHeight(s.dp(30));
        btn.setBackground(s.boxBg());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                s.dp(30));
        lp.topMargin = s.dp(8);
        btn.setLayoutParams(lp);
        btn.setTag("help");
        btn.setOnClickListener(v -> openHelpForCurrent());
        return btn;
    }

    /** v2.35.1 通用帮助弹窗：标题 + 正文。 */
    void showHelpDialog(String title, String text) {
        ScrollView sv = new ScrollView(s);
        TextView tv = new TextView(s);
        tv.setTextColor(0xDE000000);
        tv.setTextSize(12.5f);
        tv.setLineSpacing(s.dp(2), 1f);
        tv.setPadding(s.dp(6), s.dp(4), s.dp(6), s.dp(4));
        tv.setText(text);
        sv.addView(tv);
        s.showOverlayDialog(new android.app.AlertDialog.Builder(s)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("知道了", null)
                .create());
    }

    /** v2.35.1 Shell点击节点使用说明。 */
    void showShellClickHelp() {
        showHelpDialog("Shell点击使用说明",
                "【原理】\n"
                + "· 不走无障碍手势，而是以 shell 身份执行 input tap 命令注入点击\n"
                + "· 通道自动：先试 Shizuku（免 root 首选，需在「我的」页连接并授权），"
                + "失败自动换 su（root 设备）\n\n"
                + "【坐标】\n"
                + "· 点击坐标：手动输入或 ◎ 屏幕拾取\n"
                + "· 多点坐标：结构化行编辑，每行一点，按顺序逐点点击；"
                + "多指同时点请用「多指点击」节点\n"
                + "· 坐标为物理屏像素，所见即所点\n\n"
                + "【连击/点击链】\n"
                + "· 连击次数、间隔支持区间随机；点击链每点独立参数，"
                + "与「点击」节点同规则\n\n"
                + "【按住】\n"
                + "· 按住时长 ≥100ms 时用 input swipe 原地模拟按压\n\n"
                + "【常见问题】\n"
                + "· 提示失败：检查 Shizuku 是否运行并已授权，或设备已 root\n"
                + "· 部分应用检测 input 命令：改用「点击」节点（无障碍手势）");
    }

    /** v2.35.1 多指点击节点使用说明。 */
    void showMultiClickHelp() {
        showHelpDialog("多指点击使用说明",
                "【原理】\n"
                + "· 每行坐标 = 一根手指，运行时所有手指【同时】按下、同时抬起\n"
                + "· 与「点击」多点的区别：多点=依次点，多指=同时点\n\n"
                + "【手指模式】\n"
                + "· 按：原地点击\n"
                + "· 滑：按住从起点滑到终点（行内填 X2/Y2），适合滑动缩放等\n"
                + "· 每行可自由混合，如两指按住+一指点击\n\n"
                + "【按下方式】\n"
                + "· 同时按下：所有手指零延迟\n"
                + "· 错峰按下：每指随机延迟 0~50ms，更像真人\n\n"
                + "【分组】\n"
                + "· 分组数 N：手指分 N 批依次按下，组内同时\n"
                + "· 组间隔：两组之间的等待毫秒\n"
                + "· 例：4 指分 2 组 = 先按 1、2 指，隔 300ms 再按 3、4 指\n\n"
                + "【按压时长】\n"
                + "· 下限/上限区间随机（默认 60ms）；滑动时即滑行时间\n\n"
                + "【预览】\n"
                + "· ▶ 预览手势：不实际点击，按真实时序播放按下/抬起动画\n\n"
                + "【其他】\n"
                + "· 每次执行坐标自动 ±3px 抖动拟人化\n"
                + "· 连击次数/间隔支持区间随机；走无障碍手势，免 root 可用");
    }

    /** v2.35.1 变量功能使用说明。 */
    void showVarHelp() {
        showHelpDialog("变量功能使用说明",
                "【设置变量】\n"
                + "· 运算方式：赋值 / 自增 / 自减 / 追加（自增填步长，追加=尾部拼接）\n"
                + "· 变量名以 g. 开头 = 全局变量，跨脚本共享（如 g.总签到次数）\n"
                + "· 变量自动持久化：重启应用后仍在\n\n"
                + "【公式计算】\n"
                + "· 支持 + - * / % 括号，函数：abs floor ceil round sqrt "
                + "random(a,b) max min\n"
                + "· 例：random(1,10) * {{倍率}}\n\n"
                + "【列表操作】\n"
                + "· 基础：拆分取项/计数/随机取一项/追加/拼接/拆分到多项\n"
                + "· 增强v2.35.5：移除索引项/移除指定值/是否包含/元素索引/排序/翻转/"
                + "取子列表(起,止)/去重/清空\n"
                + "· 字典：取值/写入/删除键/取所有键/长度/是否为空/包含键/包含值/拼接/清空\n"
                + "· CSV取值：来源填 CSV 文本，键/行列 填 行,列（1-based，如 2,3）\n\n"
                + "【条件等待】\n"
                + "· 变量条件：目标填「次数>=100」「状态==完成」「文本包含xx」"
                + "（支持 > < >= <= == != 包含；变量名直接写即可，"
                + "{{次数}}>=100 两种写法都行；两侧可用公式）\n"
                + "· 文件内容：目标填文件路径，附加文字留空=文件存在即可\n\n"
                + "【变量快照】\n"
                + "· 导出全部/部分（名单逗号分隔）/从文件恢复/剪贴板导入恢复\n"
                + "· 定时快照：运行期间每 N 秒自动导出，停止脚本自动结束\n\n"
                + "【调试】\n"
                + "· 悬浮面板「变量」页实时查看；点行可 修改/删除/复制\n"
                + "· 插入变量弹窗（{{}} 按钮）支持搜索并显示当前值");
    }

    /** v2.33.9 点击节点使用说明弹窗（样式同 showInputHelp）。 */
    void showClickHelp() {
        ScrollView sv = new ScrollView(s);
        TextView tv = new TextView(s);
        tv.setTextColor(0xDE000000);
        tv.setTextSize(12.5f);
        tv.setLineSpacing(s.dp(2), 1f);
        tv.setPadding(s.dp(6), s.dp(4), s.dp(6), s.dp(4));
        tv.setText("【点击模式】\n"
                + "· 单点：只点一个坐标（点击坐标拾取/输入）\n"
                + "· 多点：按点列依次点击；多点框填 x,y;x,y;…，"
                + "执行方式可选 顺序点击 / 随机取一点\n\n"
                + "【多点拾取】\n"
                + "· 进入拾取界面后拖动放置取点指针（支持滑动微调）\n"
                + "· ＋ 把当前指针位置加入点列（带序号标记）\n"
                + "· ✓ 完成并写回多点框；未加点时视为取消\n"
                + "· ← 取消拾取并关闭拾取界面\n\n"
                + "【连击】\n"
                + "· 次数(下限/上限)：每个点执行时在区间内随机取次数，"
                + "上限填 0 = 固定为下限次数\n"
                + "· 间隔(ms 下限/上限)：每次连击间隔区间随机，"
                + "上限 0 = 固定间隔\n"
                + "· 点击链(多点)：按多点坐标生成链后，每个点可单独填"
                + "次数区间与间隔区间，留空沿用全局连击设置\n\n"
                + "【力度】\n"
                + "· 标准：常规 60ms 点击\n"
                + "· 轻点：30ms 快速点按\n"
                + "· 重按：带 2px 微动轨迹、时长更长，模拟重按压感\n\n"
                + "【相对偏移】\n"
                + "· 在坐标基础上叠加 dx/dy（支持 {{变量}} 场景做动态落点）\n\n"
                + "【坐标说明】\n"
                + "· 拾取与点击统一使用物理屏坐标，所见即所点\n"
                + "· 换分辨率设备复用脚本请开启「我的」页的分辨率自适应");
        sv.addView(tv);
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(s)
                .setTitle("点击节点使用说明")
                .setView(sv)
                .setPositiveButton("知道了", null)
                .create();
        s.showOverlayDialog(dlg);
    }

    /** v2.29.9 输入节点使用说明弹窗。 */
    void showInputHelp() {
        ScrollView sv = new ScrollView(s);
        TextView tv = new TextView(s);
        tv.setTextColor(0xDE000000);
        tv.setTextSize(12.5f);
        tv.setLineSpacing(s.dp(2), 1f);
        tv.setPadding(s.dp(6), s.dp(4), s.dp(6), s.dp(4));
        tv.setText(joinHelpText());
        sv.addView(tv);
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(s)
                .setTitle("输入节点使用说明")
                .setView(sv)
                .setPositiveButton("知道了", null)
                .create();
        s.showOverlayDialog(dlg);
    }

    String joinHelpText() {
        return "【执行方式】\n"
                + "· 常规：逐字符输入到当前焦点输入框，支持间隔与校验重输"
                + "（输入不符自动清空重写，最多 2 轮）\n"
                + "· Shizuku：通过 shell input 输入，英文数字逐字符；"
                + "中文/多行自动改为剪贴板粘贴，需已连接 Shizuku\n"
                + "· 剪贴板：把输入内容写入剪贴板，再对目标输入框执行粘贴"
                + "（粘贴一次性完成，无需间隔/列表等配置）\n"
                + "· 文件：从文本文件读取内容输入（配合下方读取方式）\n\n"
                + "【输入方式】\n"
                + "· 直接：输入上方文字框内容，支持 {{变量}} 与多行；"
                + "「历史」可回填最近 20 条输入\n"
                + "· 随机列表：每次从「文字列表」随机取一条输入\n"
                + "· 顺序列表：每次按顺序取下一条，循环往复（进度持久保存）\n\n"
                + "【读取方式】（执行方式=文件时）\n"
                + "· 循环：每次运行取文件下一行，到末尾回到第一行\n"
                + "· 取完：依次取下一行，取完后跳过本节点\n"
                + "· 随机：每次随机取文件中的一行\n"
                + "· 全部：整个文件内容一次输入（多行换行合并）\n"
                + "· 指定：按「行号」取某一行；行号支持 {{变量}}，"
                + "填 last 取最后一行，填 3~10 取第 3 到 10 行合并输入；"
                + "越界时跳过本节点\n"
                + "· 行过滤：填正则，仅保留匹配的行（文件与列表模式都生效）\n\n"
                + "【输入行为】\n"
                + "· 覆盖：先清空再输入；追加：在原有内容后接续输入\n"
                + "· 输入后回车：输入完成后按一次回车（搜索/发送）\n"
                + "· 逐字符间隔：如 100，或区间 50~150（随机取值），0=瞬间写入\n"
                + "· 焦点重试次数：目标输入框未就绪时重试定位的次数\n\n"
                + "【目标定位】\n"
                + "· 目标控件文字：按文字找输入框；也可填控件 id，"
                + "如 id:et_search（自动补包名前缀）；留空=当前焦点框\n"
                + "· 匹配第几个：多个匹配时选首个 / 最后一个 / 填 n 取第 n 个\n"
                + "· 输入框坐标：可点击拾取，文字与 id 都找不到时按坐标点击聚焦\n\n"
                + "【套用模板】\n"
                + "一键填充常用组合：搜索回车 / 文件逐行循环 / 文件随机取行 /"
                + " 文件按行号取行 / 变量验证码；只改配置选项，已填内容保留\n\n"
                + "【文件浏览】\n"
                + "自动打开上次所在目录，顶部「★ 最近」可直接选最近用过的文件\n\n"
                + "【示例】\n"
                + "1. 搜索：常规 + 覆盖，目标文字填搜索框提示文字，"
                + "输入后回车=回车，间隔 50~150（可直接套模板）\n"
                + "2. 依次发送多句话：执行方式=文件 + 读取方式=循环，"
                + "文件里每行一句话\n"
                + "3. 只取有效账号：行过滤填 @，自动跳过不含邮箱的行\n"
                + "4. 批量注册取随机邮箱：执行方式=文件 + 读取方式=随机\n"
                + "5. 只填第 3 行：读取方式=指定，行号填 3；"
                + "填 3~10 一次填多行\n"
                + "6. 验证码动态输入：执行方式=常规，内容填 {{验证码}}";
    }

    /** v2.35.11 通用节点使用说明（覆盖所有内置节点类型）。 */
    void showNodeHelp(Action.ActionType t) {
        String s;
        switch (t) {
            case INPUT:
                s = "在当前输入框粘贴/逐字输入指定文字。\n· 文本支持 {{变量}}\n"
                        + "· 需先点击聚焦目标输入框，再执行本节点\n"
                        + "· 输入方式=粘贴（快）或逐字输入（兼容性好）";
                break;
            case WAIT:
                s = "暂停指定毫秒后继续。\n· 填区间则随机等待，更像真人\n"
                        + "· 例：等 500ms 让界面加载完成";
                break;
            case BACK: case HOME:
                s = "模拟系统返回/主页按键。\n· 走无障碍全局动作，免 root\n"
                        + "· 常用于退出页面、回到桌面";
                break;
            case LAUNCH_APP:
                s = "启动指定应用。\n· 方式=常规（桌面图标语义）或直接拉起\n"
                        + "· 包名可手填或用「选择应用」搜索\n"
                        + "· 留空包名则回到当前前台应用";
                break;
            case CLOSE_APP:
                s = "关闭指定应用（返回桌面语义的温和关闭）。\n"
                        + "· 需要彻底杀进程用「强停应用」（需 Shizuku/root）";
                break;
            case VAR_FROM_CLIPBOARD:
                s = "把当前剪贴板内容存入指定变量。\n"
                        + "· 常配合「点击」长按复制后取文本";
                break;
            case VAR_TO_CLIPBOARD:
                s = "把变量值复制到剪贴板。\n· 变量未设置过则为空串";
                break;
            case VAR_FROM_FILE:
                s = "读取文件全部文本存入变量。\n"
                        + "· 相对路径基于应用目录 Android/data/com.zdjl.auto/files/";
                break;
            case VAR_TO_FILE:
                s = "把变量值写入文件（覆盖）。\n· 想追加用「文件管理」或换文件名";
                break;
            case SYS_INFO:
                s = "把系统信息存入变量：屏幕宽高、当前应用、电量等，"
                        + "按所选项目写入。";
                break;
            case TIME_VAR:
                s = "把当前时间按格式存入变量。\n"
                        + "· 格式如 yyyy-MM-dd HH:mm:ss；{{时间}} 内置变量也可直接用";
                break;
            case RANDOM_VAR:
                s = "区间随机数存入变量（下限/上限）。\n"
                        + "· 更复杂随机用「设置变量·随机数」（支持小数位）";
                break;
            case JSON_GET:
                s = "从 JSON 文本取字段。\n· 来源=JSON 文本或变量，键=字段路径"
                        + "（如 data.list.0.name）\n· 结果存入变量";
                break;
            case REGEX_GET:
                s = "正则提取。\n· 来源=文本，表达式=正则；取第 N 组或全部匹配\n"
                        + "· 例：从网页源码提取链接";
                break;
            case STR_OP:
                s = "文本处理：截取/替换/大小写/长度/去空格等，结果存入变量。\n"
                        + "· 参数按所选操作变化";
                break;
            case SHELL_CMD:
                s = "执行 shell 命令。\n· 执行方式=普通 / su（root）/ Shizuku\n"
                        + "· 输出可存入变量（含 _code 退出码）\n"
                        + "· 例：pm list packages";
                break;
            case JUMP:
                s = "无条件跳到指定节点继续执行。\n"
                        + "· 配合「条件跳转」实现分支；注意避免死循环";
                break;
            case STOP_SCRIPT:
                s = "立即停止整个脚本（含监听触发）。\n"
                        + "· 常用于「动作失败后」兜底终止";
                break;
            case IF:
                s = "条件满足时跳到指定节点，不满足继续往下。\n"
                        + "· 条件类型支持控件存在/变量比较等\n"
                        + "· 与「跳转节点」配合实现 if/else";
                break;
            case RANDOM_CLICK:
                s = "在矩形区域内随机取一点点击。\n"
                        + "· 参数=区域（左,上,右,下）；拟人防检测利器";
                break;
            case RANDOM_WAIT:
                s = "区间随机等待（下限/上限毫秒）。\n· 与「等待」等价但语义明确";
                break;
            case TOAST:
                s = "弹出提示文字。\n· 支持 {{变量}}，调试脚本时打印中间值";
                break;
            case NOTIFY_READ:
                s = "读取当前通知栏文本存入变量。\n"
                        + "· 需授予通知读取权限；配合「文本处理/正则提取」解析验证码";
                break;
            case SCREENSHOT_SAVE:
                s = "截取当前屏幕保存为图片文件。\n"
                        + "· 相对路径基于应用目录；供「图片识别」用素材";
                break;
            case GESTURE_PATH:
                s = "多点滑动：按路径点序列和每段时长执行复杂手势。\n"
                        + "· 适合绘制解锁图案、曲线滑动";
                break;
            case VOLUME:
                s = "音量调节（上/下/静音）与按键模拟。\n· 免 root";
                break;
            case HTTP:
                s = "发送 HTTP 请求。\n· 方式=GET/POST；URL、请求头(JSON)、"
                        + "请求体\n· 响应文本存入变量；配合「JSON取值」解析接口";
                break;
            case MULTI_TOUCH:
                s = "双指手势：捏合/张开/双指滑动/双击。\n"
                        + "· 中心坐标+间距/方向参数；地图缩放常用";
                break;
            case COMMENT:
                s = "纯注释节点，不执行任何动作。\n· 给脚本分段加说明，提高可读性";
                break;
            case OCR_TEXT:
                s = "识别屏幕文字。\n· 区域可选，结果存入变量；配合「找字点击」取坐标";
                break;
            case OCR_FIND:
                s = "在屏幕上找到指定文字并点击。\n"
                        + "· 支持相似度；找不到时走失败动作";
                break;
            case FIND_IMAGE:
                s = "在屏幕上找模板图片。\n· 模板来自截图或相册；相似度可调\n"
                        + "· 命中后可点击其中心；区域越小越快";
                break;
            case FIND_COLOR:
                s = "在屏幕指定区域找颜色（#RRGGBB）。\n· 命中可点击；配合多点找色更准";
                break;
            case FIND_NODE:
                s = "按控件属性（文本/ID/类名/描述）查找界面元素。\n"
                        + "· 可点击/读取其文本；无障碍能力，免 root\n"
                        + "· 用「选择器调试」验证属性再上线";
                break;
            case NOTIFY_SEND:
                s = "发送/管理/监听 Android 通知（v2.35.13）。\n"
                        + "【方式】\n"
                        + "· 发送：新建一条通知\n"
                        + "· 更新(ID)：用同一通知ID刷新内容（进度/倒计时场景）\n"
                        + "· 移除(ID)：撤回指定通知；清除全部：撤回本应用所有通知\n"
                        + "· 定时提醒(秒)：延迟 N 秒后自动发出\n"
                        + "· 禁其他应用通知🌙：屏蔽其他应用通知（需 Shizuku/Root）\n"
                        + "· 监听其他通知(开关)：开启后，任何应用来通知都会写入变量\n"
                        + "  「通知_来源 / 通知_标题 / 通知_内容」，\n"
                        + "  首次开启需在系统「通知使用权」授权（会自动打开设置）\n"
                        + "· 通知历史(条数)：取最近 N 条（1~50）拼成文本存入变量\n"
                        + "  （参数1=条数，参数2=结果变量名，空=「通知历史」；\n"
                        + "  格式 每行: 时间 来源|标题|内容）\n"
                        + "· 读取当前通知：一次性快照通知栏现在挂着的全部通知，\n"
                        + "  每行「来源|标题|内容」存入变量（参数2，空=「当前通知」）；\n"
                        + "  需已授予通知使用权，与监听开关共用一次授权\n"
                        + "【内容】多行内容自动折叠成收件箱列表，点开逐行看\n"
                        + "【点击动作】包名=打开应用；网址=浏览器打开；\n"
                        + "  「脚本:脚本名」=点击通知直接运行该脚本；留空=仅收起\n"
                        + "【重要性】默认/重要(横幅+响铃)/静默/重要+震动 四档\n"
                        + "【通知ID】同一ID=同一条通知被更新/移除；不同ID=并存多条\n"
                        + "【通知按钮】格式「标签=值」，多个按钮用 | 或逗号分隔"
                        + "（如 执行=1|跳过=0，最多3个，中间别漏分隔符！）；\n"
                        + "  用户点击后把「值」写入固定变量「通知按钮」；\n"
                        + "  值填已有变量名时，发送瞬间取该变量的当前值\n"
                        + "【定时秒数】方式=定时提醒时生效，可为变量/公式\n"
                        + "【验证码模板】监听其他通知(开) → 条件等待 通知_内容 ≠ 空\n"
                        + "  → 正则提取验证码 → 发通知(重要)+按钮";
                break;
            case EXCEL_OP:
                s = "读写 Excel(.xlsx) 和 CSV 表格（v2.35.15，免依赖）。\n"
                        + "【读】\n"
                        + "· 读取单元格：行,列（1-based）→ 变量\n"
                        + "· 读取一行：整行按表头自动建变量（前缀_列名），\n"
                        + "  无表头用 列1/列2…；行号变量=前缀_行号\n"
                        + "· 逐行递进读取：每次执行自动读下一行（内置游标，\n"
                        + "  按文件分别记忆），读完走失败动作\n"
                        + "· 倒序递进读取：从末行往前读（新数据在下的账单类）\n"
                        + "· 读取全部到列表：一行一项（单元格用 | 连接）\n"
                        + "· 读取区域：起行:止行,起列:止列（止空=到末尾）\n"
                        + "· 读取到字典：某行按表头建成 k=v,k=v 字典变量\n"
                        + "【查找】\n"
                        + "· 条件查找：列号,值 → 首个匹配行号+前缀_整行\n"
                        + "· 多条件查找：列=值,列=值 全部满足才命中\n"
                        + "· 模糊/正则查找：匹配模式可选 精确/包含/正则\n"
                        + "【写】\n"
                        + "· 写入单元格 / 追加一行 / 覆盖指定行 / 插入一行\n"
                        + "  / 删除指定行 / 列表写入（一项一行，单元格 | 分隔）\n"
                        + "  多列内容用 | 分隔，支持变量\n"
                        + "· 追加去重(防重复)：追加前查重，判重列号空=整行；\n"
                        + "  csv 追加直接写文件末尾（大文件快）\n"
                        + "【批量处理】\n"
                        + "· 查找替换：旧值,新值[,仅限列号] → 替换次数\n"
                        + "· 排序：列号,升/降（数字感知排序）\n"
                        + "· 去重：判重列号（空=整行）→ 删除行数\n"
                        + "【工具】\n"
                        + "· 行列数查询：得 前缀_行数 / 前缀_列数\n"
                        + "· 游标重置：清空该文件正序/倒序递进游标\n"
                        + "· 导出CSV：转存为 csv（空=同名.csv）\n"
                        + "· 新建表格(模板)：按表头模板新建文件（已存在不覆盖）\n"
                        + "【通用】\n"
                        + "· 按扩展名自动识别 .xlsx/.csv\n"
                        + "· 工作表：填名称（Sheet2）或序号（2），空=第1个；\n"
                        + "  写入会重建文件（只保留第一个工作表 Sheet1）\n"
                        + "· 文件不存在时写入类操作自动新建；\n"
                        + "  每次覆盖保存前自动备份为 文件名.bak\n"
                        + "· 路径相对=应用目录，可用 {{变量}}；"
                        + "点输入框旁 🁀 可从文件管理器选文件";
                break;
            case TTS_SPEAK: case VIBRATE: case NET_DIAG:
            case DOWNLOAD_FILE: case FILE_MGR: case LIST_DIR: case FILE_LINES:
            case FILE_ZIP:
                s = "文件·交互·网络节点。\n· 相对路径基于应用目录 "
                        + "Android/data/com.zdjl.auto/files/\n"
                        + "· 弹窗类会暂停脚本等待用户操作，取消存空\n"
                        + "· 网络诊断/Ping 结果配合变量条件可做断网重连\n"
                        + "· 发通知：长文本自动完整显示；重要性=重要可横幅弹出；"
                        + "更新/移除需固定通知ID；定时提醒按秒数\n"
                        + "· 验证码模板：读通知栏 → 正则提取 → 发通知（重要）";
                break;
            default:
                s = "该节点的详细说明见面板内各输入框提示。";
                break;
        }
        showHelpDialog(t.getLabel() + " · 使用说明", s);
    }
}
