package com.zdjl.auto.ui.editor;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.zdjl.auto.ui.GlassDialogBuilder;
import com.zdjl.auto.R;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.util.TaskRunner;

import android.widget.ArrayAdapter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 脚本编辑器：可视化增删改动作、拖拽排序、调整等待时长与循环设置。
 */
public class ScriptEditActivity extends AppCompatActivity {

    public static final String EXTRA_SCRIPT_ID = "extra_script_id";

    private Script script;
    private ActionAdapter adapter;

    private TextView titleView;
    private TextView summaryView;
    private RecyclerView recyclerView;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // v2.37.21 应用界面风格（玻璃 / 经典），须在 setContentView 之前
        com.zdjl.auto.ui.Skin.apply(this);
        setContentView(R.layout.activity_script_edit);

        long id = getIntent().getLongExtra(EXTRA_SCRIPT_ID, -1);
        if (id <= 0) {
            Toast.makeText(this, "脚本不存在", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        MaterialToolbar toolbar = findViewById(R.id.edit_toolbar);
        toolbar.setNavigationOnClickListener(v -> {
            saveAndFinish();
        });
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_save) {
                saveAndFinish();
                return true;
            } else if (item.getItemId() == R.id.action_settings) {
                showScriptSettings();
                return true;
            }
            return false;
        });

        titleView = findViewById(R.id.edit_title);
        summaryView = findViewById(R.id.edit_summary);
        recyclerView = findViewById(R.id.action_recycler);

        adapter = new ActionAdapter();
        adapter.setListener(new ActionAdapter.Listener() {
            @Override
            public void onEdit(Action action, int position) {
                showActionEditor(action, position, true);
            }

            @Override
            public void onDelete(int position) {
                // adapter 与 script.getActions() 是同一个列表，
                // removeItem 内部删除即同步作用于 script，无需再删一遍
                adapter.removeItem(position);
                refreshSummary();
            }
        });
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);

        // 长按拖拽排序
        ItemTouchHelper helper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView rv,
                                  @NonNull RecyclerView.ViewHolder from,
                                  @NonNull RecyclerView.ViewHolder to) {
                int fromPos = from.getAdapterPosition();
                int toPos = to.getAdapterPosition();
                if (fromPos < 0 || toPos < 0) {
                    return false;
                }
                Collections.swap(script.getActions(), fromPos, toPos);
                adapter.notifyItemMoved(fromPos, toPos);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                // 不支持侧滑删除，避免误操作
            }
        });
        helper.attachToRecyclerView(recyclerView);

        FloatingActionButton fab = findViewById(R.id.fab_add_action);
        fab.setOnClickListener(v -> showActionTypePicker());

        MaterialButton addWait = findViewById(R.id.btn_quick_wait);
        addWait.setOnClickListener(v -> quickAddWait());

        loadScript(id);
    }

    private void loadScript(long id) {
        TaskRunner.run(() -> ScriptRepository.get(this).getScript(id), loaded -> {
            if (loaded == null) {
                Toast.makeText(this, "脚本已被删除", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            script = loaded;
            adapter.submit(script.getActions());
            titleView.setText(script.getName());
            refreshSummary();
        });
    }

    private void refreshSummary() {
        if (script == null) {
            return;
        }
        String loop = script.isLoop()
                ? (script.getLoopCount() > 0 ? "循环 " + script.getLoopCount() + " 次" : "无限循环")
                : "执行一次";
        summaryView.setText(script.getExecutableCount() + " 个动作 · " + loop
                + " · 预计 " + Action.formatDuration(script.estimateDuration()));
    }

    // ------------------------------------------------------------ 添加动作

    /** v2.24.94 最后聚焦的输入框（插入变量目标）。 */
    private EditText lastVarTarget;

    /** v2.24.94 弹出变量候选列表，选择后插入到目标输入框光标处。 */
    private void showVarInsertPicker(EditText target) {
        java.util.LinkedHashSet<String> names = com.zdjl.auto.util.VarUtils
                .collect(script, null);
        java.util.List<String> list = new java.util.ArrayList<>(names);
        if (list.isEmpty()) {
            Toast.makeText(this, "暂无可用变量，先用「设置变量」创建",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String n = list.get(i);
            items[i] = (com.zdjl.auto.util.VarUtils.isBuiltin(n)
                    ? "⚙ " : "{{ ") + n
                    + (com.zdjl.auto.util.VarUtils.isBuiltin(n) ? "" : " }}");
        }
        new GlassDialogBuilder(this)
                .setTitle("插入变量")
                .setItems(items, (d, which) -> {
                    String ph = "{{" + list.get(which) + "}}";
                    int start = Math.max(0, target.getSelectionStart());
                    int end = Math.max(start, target.getSelectionEnd());
                    target.getText().replace(Math.min(start, target.length()),
                            Math.min(end, target.length()), ph);
                    target.requestFocus();
                    target.setSelection(start + ph.length());
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v2.24.94 占位符合法性检查：返回未在本脚本定义的变量名列表。 */
    /** v2.25.2 Shizuku 连接状态文案（Shell 命令编辑框用）。 */
    private String shizukuStatusText() {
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

    private java.util.List<String> unknownPlaceholders(Action action) {
        java.util.LinkedHashSet<String> defined =
                com.zdjl.auto.util.VarUtils.collect(script, null);
        java.util.List<String> unknown = new java.util.ArrayList<>();
        for (String src : new String[]{action.getText(), action.getText2(),
                action.getText3(), action.getBody()}) {
            for (String ph : com.zdjl.auto.util.VarUtils.placeholders(src)) {
                if (!defined.contains(ph)
                        && !com.zdjl.auto.util.VarUtils.isBuiltin(ph)
                        && !unknown.contains(ph)) {
                    unknown.add(ph);
                }
            }
        }
        return unknown;
    }

    private void showActionTypePicker() {
        if (script == null) {
            Toast.makeText(this, "脚本加载中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        final Action.ActionType[] types = {
                Action.ActionType.CLICK,
                Action.ActionType.LONG_CLICK,
                Action.ActionType.SHELL_CLICK,
                Action.ActionType.SWIPE,
                Action.ActionType.INPUT,
                Action.ActionType.WAIT,
                Action.ActionType.FIND_NODE,
                Action.ActionType.FIND_IMAGE,
                Action.ActionType.BACK,
                Action.ActionType.HOME,
                Action.ActionType.LAUNCH_APP,
                Action.ActionType.SET_VAR,
                // v2.24.93 变量类按 取值 → 加工 → 读写 排列，与悬浮窗菜单一致
                Action.ActionType.TIME_VAR,
                Action.ActionType.RANDOM_VAR,
                Action.ActionType.SYS_INFO,
                Action.ActionType.VAR_FROM_CLIPBOARD,
                Action.ActionType.VAR_FROM_FILE,
                Action.ActionType.NOTIFY_READ,
                Action.ActionType.CALC,
                Action.ActionType.JSON_GET,
                Action.ActionType.REGEX_GET,
                Action.ActionType.STR_OP,
                Action.ActionType.LIST_OP,
                Action.ActionType.EXCEL_OP,
                Action.ActionType.DICT_OP,
                Action.ActionType.VAR_TO_CLIPBOARD,
                Action.ActionType.VAR_TO_FILE,
                Action.ActionType.VAR_SNAPSHOT,
                Action.ActionType.SHELL_CMD,
                Action.ActionType.HTTP,
                Action.ActionType.SCREEN_BRIGHT,
                Action.ActionType.SCREEN_POWER,
                Action.ActionType.AUTO_ROTATE,
                Action.ActionType.FLASHLIGHT,
                Action.ActionType.MEDIA_CTRL,
                Action.ActionType.DND_MODE,
                Action.ActionType.RINGER_MODE,
                Action.ActionType.WIFI_SWITCH,
                Action.ActionType.DATA_SWITCH,
                Action.ActionType.AIRPLANE_MODE,
                Action.ActionType.SYS_KEY,
                Action.ActionType.REBOOT_DEVICE,
                Action.ActionType.CLEAR_APP_DATA,
                Action.ActionType.APP_INSTALL,
                Action.ActionType.FORCE_STOP,
                Action.ActionType.BATTERY_INFO,
                Action.ActionType.APP_LIST,
                Action.ActionType.IF,
                Action.ActionType.LOOP_START,
                Action.ActionType.LOOP_END,
                Action.ActionType.FOR_EACH,
                Action.ActionType.BREAK,
                Action.ActionType.WAIT_COND,
                Action.ActionType.RANDOM_CLICK,
                Action.ActionType.RANDOM_WAIT,
                Action.ActionType.TOAST,
                Action.ActionType.NOTIFY_READ,
                Action.ActionType.SCREENSHOT_SAVE,
                Action.ActionType.GESTURE_PATH,
                Action.ActionType.VOLUME,
                Action.ActionType.HTTP,
                Action.ActionType.OCR_TEXT,
                Action.ActionType.LIST_OP,
                Action.ActionType.EXCEL_OP,
                Action.ActionType.DICT_OP,
                Action.ActionType.MULTI_TOUCH,
                Action.ActionType.MULTI_CLICK,
                Action.ActionType.COMMENT
        };
        String[] labels = new String[types.length];
        for (int i = 0; i < types.length; i++) {
            labels[i] = types[i].getLabel();
        }
        new GlassDialogBuilder(this)
                .setTitle("添加动作")
                .setItems(labels, (d, which) -> {
                    Action action = new Action(types[which]);
                    if (types[which] == Action.ActionType.WAIT) {
                        action.setDuration(1000);
                    } else if (types[which] == Action.ActionType.LONG_CLICK) {
                        action.setDuration(1000);
                    } else if (types[which] == Action.ActionType.SWIPE) {
                        action.setDuration(300);
                    }
                    showActionEditor(action, -1, false);
                })
                .show();
    }

    private void quickAddWait() {
        if (script == null) {
            Toast.makeText(this, "脚本加载中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        Action action = Action.ofWait(1000);
        script.getActions().add(action);
        adapter.notifyItemInserted(script.getActions().size() - 1);
        recyclerView.scrollToPosition(script.getActions().size() - 1);
        refreshSummary();
    }

    /**
     * 动作编辑对话框。
     *
     * @param position 已有动作的下标；-1 表示新增
     * @param existing 是否是对已有动作的修改
     */
    private void showActionEditor(Action action, int position, boolean existing) {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_edit_action, null);
        LinearLayout coordGroup = content.findViewById(R.id.group_coords);
        LinearLayout swipeGroup = content.findViewById(R.id.group_swipe);
        LinearLayout durationGroup = content.findViewById(R.id.group_duration);
        LinearLayout textGroup = content.findViewById(R.id.group_text);
        LinearLayout text2Group = content.findViewById(R.id.group_text2);
        LinearLayout text3Group = content.findViewById(R.id.group_text3);
        LinearLayout ifOpGroup = content.findViewById(R.id.group_if_op);
        LinearLayout ifJumpGroup = content.findViewById(R.id.group_jump);
        Spinner inputOp = content.findViewById(R.id.input_op);
        Spinner inputJump = content.findViewById(R.id.input_jump);
        TextView ifJumpLabel = content.findViewById(R.id.label_jump);

        EditText x1 = content.findViewById(R.id.input_x1);
        EditText y1 = content.findViewById(R.id.input_y1);
        EditText x2 = content.findViewById(R.id.input_x2);
        EditText y2 = content.findViewById(R.id.input_y2);
        EditText duration = content.findViewById(R.id.input_duration);
        EditText text = content.findViewById(R.id.input_text);
        EditText text2 = content.findViewById(R.id.input_text2);
        EditText text3 = content.findViewById(R.id.input_text3);
        TextView text3Label = content.findViewById(R.id.label_text3);
        TextView durationLabel = content.findViewById(R.id.label_duration);
        TextView textLabel = content.findViewById(R.id.label_text);
        TextView text2Label = content.findViewById(R.id.label_text2);
        TextView ifOpLabel = content.findViewById(R.id.label_if_op);
        LinearLayout failGroup = content.findViewById(R.id.group_fail);
        Spinner inputFail = content.findViewById(R.id.input_fail);
        TextView failLabel = content.findViewById(R.id.label_fail);

        x1.setText(String.valueOf(action.getX1()));
        y1.setText(String.valueOf(action.getY1()));
        x2.setText(String.valueOf(action.getX2()));
        y2.setText(String.valueOf(action.getY2()));
        duration.setText(String.valueOf(action.getDuration()));
        text.setText(action.getText() == null ? "" : action.getText());
        text2.setText(action.getText2() == null ? "" : action.getText2());
        text3.setText(action.getText3() == null ? "" : action.getText3());
        text3Group.setVisibility(View.GONE);

        // v2.24.94 变量插入：记录最后聚焦的输入框，供「{{}}」按钮插入
        android.view.View.OnFocusChangeListener varFocus = (v, hasFocus) -> {
            if (hasFocus) {
                lastVarTarget = (EditText) v;
            }
        };
        text.setOnFocusChangeListener(varFocus);
        text2.setOnFocusChangeListener(varFocus);
        text3.setOnFocusChangeListener(varFocus);

        // v2.37.30 节点级监听动作入口（9 时机，含重试前/后）
        android.widget.TextView lsRow = new android.widget.TextView(this);
        int lsN = action.listenCount();
        lsRow.setText(lsN > 0
                ? "⎋ 监听动作（已设置 " + lsN + " 个） ›"
                : "⎋ 监听动作（未设置） ›");
        lsRow.setTextSize(13);
        lsRow.setTextColor(lsN > 0 ? 0xFF3D6BFB : 0x8A000000);
        lsRow.setPadding(0, (int) (12 * getResources().getDisplayMetrics()
                .density), 0, 0);
        lsRow.setOnClickListener(v -> openListenManager(action, "监听动作",
                () -> { /* 保存时随脚本一起落库 */ }));

        // v2.24.94 「{{}}」插入变量按钮：列出脚本可用变量，点选插入光标处
        android.widget.Button insertBtn = new android.widget.Button(this);
        insertBtn.setText("{{  插入变量  }}");
        insertBtn.setTextSize(12);
        insertBtn.setAllCaps(false);
        insertBtn.setOnClickListener(v ->
                showVarInsertPicker(lastVarTarget != null ? lastVarTarget : text2));
        // v2.25.1 修复：布局根是 ScrollView（只允许一个直接子 View），
        // 插入按钮必须加到其内层 LinearLayout
        android.view.ViewGroup insertHost = content instanceof android.widget.ScrollView
                && ((android.widget.ScrollView) content).getChildCount() > 0
                && ((android.widget.ScrollView) content).getChildAt(0)
                        instanceof android.view.ViewGroup
                ? (android.view.ViewGroup) ((android.widget.ScrollView) content)
                        .getChildAt(0)
                : (android.view.ViewGroup) content;
        insertHost.addView(insertBtn,
                new LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        // v2.37.30 监听动作入口行加在插入按钮之后（insertHost 此时才声明）
        insertHost.addView(lsRow);

        // 第二文本（变量值/文件路径）默认隐藏，仅变量类节点打开
        text2Group.setVisibility(View.GONE);
        // 条件跳转专用组默认隐藏
        ifOpGroup.setVisibility(View.GONE);
        ifJumpGroup.setVisibility(View.GONE);
        failGroup.setVisibility(View.GONE);
        ifOpLabel.setText("比较方式");

        switch (action.getType()) {
            case CLICK:
                coordGroup.setVisibility(View.VISIBLE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.GONE);
                break;
            case LONG_CLICK:
                coordGroup.setVisibility(View.VISIBLE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.VISIBLE);
                durationLabel.setText("按住时长（毫秒）");
                textGroup.setVisibility(View.GONE);
                break;
            case SWIPE:
                coordGroup.setVisibility(View.VISIBLE);
                swipeGroup.setVisibility(View.VISIBLE);
                durationGroup.setVisibility(View.VISIBLE);
                durationLabel.setText("滑动时长（毫秒）");
                textGroup.setVisibility(View.GONE);
                break;
            case WAIT:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.VISIBLE);
                durationLabel.setText("等待时长（毫秒）");
                textGroup.setVisibility(View.GONE);
                break;
            case INPUT:
                coordGroup.setVisibility(View.VISIBLE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.VISIBLE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("要输入的文本（支持 {{变量}} 与多行）");
                if (durationLabel != null) {
                    durationLabel.setText("逐字符间隔毫秒（0=瞬间）");
                }
                text2Group.setVisibility(View.GONE);
                text3Group.setVisibility(View.VISIBLE);
                text3Label.setText("目标控件文字（可选，输入前自动点击聚焦）");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("输入方式");
                ArrayAdapter<String> inAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        new String[]{"常规（无障碍）", "Shizuku（input text）"});
                inAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(inAdapter);
                inputOp.setSelection(action.getOp() == 1 ? 1 : 0);
                ifJumpGroup.setVisibility(View.VISIBLE);
                ifJumpLabel.setText("输入选项");
                ArrayAdapter<String> ioAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        new String[]{"直接输入", "追加", "输入后回车",
                                "追加+回车"});
                ioAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputJump.setAdapter(ioAdapter);
                int ioSel = (action.getTargetIndex() & 1) != 0 ? 1 : 0;
                if ((action.getTargetIndex() & 2) != 0) {
                    ioSel += 2;
                }
                inputJump.setSelection(ioSel);
                break;
            case LAUNCH_APP:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("应用包名，例如 com.tencent.mm");
                // v2.25.8 合并启停：op=动作（启动/关闭），targetIndex=执行通道
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("动作");
                ArrayAdapter<String> ldAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        new String[]{"启动", "关闭"});
                ldAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(ldAdapter);
                inputOp.setSelection(action.getOp() == 1 ? 1 : 0);
                ifJumpGroup.setVisibility(View.VISIBLE);
                ifJumpLabel.setText("执行通道");
                ArrayAdapter<String> laAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        new String[]{"常规", "Shizuku"});
                laAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputJump.setAdapter(laAdapter);
                inputJump.setSelection(action.getTargetIndex() == 1 ? 1 : 0);
                break;
            case CLOSE_APP:
                // v2.25.8 已并入「应用启停」，仅旧脚本兼容显示
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("目标包名，留空则关闭当前前台应用");
                break;
            case SET_VAR:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("变量名");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("变量值（支持 {{其他变量}} 引用）");
                break;
            case SYS_INFO:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("结果变量名");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("信息类型：电量 / 电池温度 / 分辨率 / 包名 / 前台应用 / 音量 / WiFi / IP");
                break;
            case TIME_VAR:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("结果变量名");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("格式：timestamp=毫秒 / week=星期几 / 其他=日期格式（空=yyyy-MM-dd HH:mm:ss）");
                break;
            case RANDOM_VAR: {
                swipeGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("结果变量名");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("列表随机时的来源（其余方式留空；支持 {{变量}}）");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("随机方式");
                ArrayAdapter<String> rvAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item, Action.RANDOM_MODES);
                rvAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(rvAdapter);
                inputOp.setSelection(action.getOp() > 2 ? 0 : action.getOp());
                boolean listMode = action.getOp() == 2;
                coordGroup.setVisibility(listMode ? View.GONE : View.VISIBLE);
                durationGroup.setVisibility(listMode ? View.GONE : View.VISIBLE);
                if (!listMode) {
                    durationLabel.setText("最大值（字符串方式时忽略）");
                }
                break;
            }
            case JSON_GET:
            case REGEX_GET:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText(action.getType() == Action.ActionType.JSON_GET
                        ? "结果变量名" : "源文本（支持 {{变量}}）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText(action.getType() == Action.ActionType.JSON_GET
                        ? "JSON 文本（支持 {{变量}}）" : "正则表达式");
                text3Group.setVisibility(View.VISIBLE);
                text3Label.setText(action.getType() == Action.ActionType.JSON_GET
                        ? "取值路径（如 data.list[0].name；根为数组用 [0].x）"
                        : "结果变量名，逗号分隔对应捕获组（无组=整匹配存第一个）");
                break;
            case STR_OP: {
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("变量名（结果回写该变量）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("来源文本（留空=用变量当前值；支持 {{变量}}）");
                text3Group.setVisibility(View.VISIBLE);
                text3Label.setText("附加参数：替换填 旧=新；取段填分隔符；其余留空");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("处理方式");
                ArrayAdapter<String> soAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item, Action.STR_OPS);
                soAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(soAdapter);
                inputOp.setSelection(action.getOp() > 6 ? 0 : action.getOp());
                break;
            }
            case VAR_SNAPSHOT: {
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("文件路径（留空=默认 vars_snapshot.json）");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("方向");
                ArrayAdapter<String> vsAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item, Action.SNAPSHOT_MODES);
                vsAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(vsAdapter);
                inputOp.setSelection(action.getOp() == 1 ? 1 : 0);
                break;
            }
            case SHELL_CMD: {
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("命令内容（支持 {{变量}} 插值；下方可插入常用模板）");
                text.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                text.setMinLines(3);
                text.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("结果变量名（输出存该变量，退出码存该变量+_code）");
                text3Group.setVisibility(View.GONE);
                durationGroup.setVisibility(View.VISIBLE);
                if (durationLabel != null) {
                    durationLabel.setText("超时毫秒（0=默认 15000）");
                }
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("执行方式");
                ArrayAdapter<String> shAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item, Action.SHELL_MODES);
                shAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(shAdapter);
                inputOp.setSelection(action.getOp() >= 0 && action.getOp() <= 2
                        ? action.getOp() : 0);
                // v2.25.2 输出写入模式（写 targetIndex）与失败动作（写 x1）
                ifJumpGroup.setVisibility(View.VISIBLE);
                ifJumpLabel.setText("输出写入");
                ArrayAdapter<String> apAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        new String[]{"覆盖", "追加"});
                apAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputJump.setAdapter(apAdapter);
                inputJump.setSelection(action.getTargetIndex() == 1 ? 1 : 0);
                failGroup.setVisibility(View.VISIBLE);
                failLabel.setText("失败时动作（退出码非 0）");
                ArrayAdapter<String> flAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        new String[]{"继续执行", "停止脚本"});
                flAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputFail.setAdapter(flAdapter);
                inputFail.setSelection(action.getX1() == 1 ? 1 : 0);
                break;
            }
            case VAR_FROM_CLIPBOARD:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("变量名（剪贴板内容存入该变量）");
                break;
            case VAR_TO_CLIPBOARD:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("变量名（该变量的值复制到剪贴板）");
                break;
            case VAR_FROM_FILE:
            case VAR_TO_FILE:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText(Action.ActionType.VAR_FROM_FILE.equals(action.getType())
                        ? "变量名（文件内容存入该变量）"
                        : "变量名（该变量的值写入文件）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("文件路径（留空用默认 zdjl_var.txt）");
                break;
            case CALC:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("变量名（计算结果存入该变量）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("计算公式（支持 + - * / % 括号与 {{变量}}）");
                break;
            case FIND_NODE:
                // 应用内编辑器提供基础参数；识别特征类型与成功动作请在悬浮窗配置
                coordGroup.setVisibility(View.VISIBLE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.VISIBLE);
                durationLabel.setText("匹配超时（毫秒）");
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("识别特征值（悬浮窗点「选取控件」自动填写）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("结果变量名（读文本/取坐标时用）");
                break;
            case FIND_IMAGE:
                // 应用内编辑器提供基础参数；截模板/相似度/成功动作请在悬浮窗配置
                coordGroup.setVisibility(View.VISIBLE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.VISIBLE);
                durationLabel.setText("匹配超时（毫秒）");
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("模板图片路径（悬浮窗点「截取模板」自动填写）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("坐标存入变量名（「坐标给变量」时用）");
                break;
            case COMMENT:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("备注内容（不会被执行）");
                break;
            case IF:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("左值（被比较，支持 {{变量}}）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("右值（比较对象，支持 {{变量}}）");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifJumpGroup.setVisibility(View.VISIBLE);
                ArrayAdapter<CharSequence> opAdapter = new ArrayAdapter<>(
                        this, android.R.layout.simple_spinner_item,
                        Action.IF_OPERATORS);
                opAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(opAdapter);
                inputOp.setSelection(action.getOp());
                // 跳转目标：列出脚本全部节点（含自身；选自己由执行引擎死循环保护兜底）
                List<String> jumpLabels = new ArrayList<>();
                jumpLabels.add("继续（默认下一步）");
                for (int i = 0; i < script.getActions().size(); i++) {
                    jumpLabels.add("第 " + (i + 1) + " 步 · "
                            + script.getActions().get(i).getSummary());
                }
                ArrayAdapter<String> jumpAdapter = new ArrayAdapter<>(
                        this, android.R.layout.simple_spinner_item, jumpLabels);
                jumpAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputJump.setAdapter(jumpAdapter);
                inputJump.setSelection(action.getTargetIndex());
                break;
            case LIST_OP:
            case DICT_OP:
                // 应用内编辑器提供基础参数；分隔符/序号等细节可在悬浮窗配置
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("列表来源（{{list}} 或字面量；追加时填目标变量名）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText(action.getOp() == 3
                        ? "要追加的值（结果写回来源变量）" : "结果存入变量名");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("操作");
                boolean isDict = action.getType() == Action.ActionType.DICT_OP;
                String[] uiOps = isDict ? Action.DICT_OPS : Action.LIST_UI_OPS;
                int[] uiMap = isDict ? Action.DICT_OP_MAP : Action.LIST_UI_OP_MAP;
                ArrayAdapter<String> listOpAdapter = new ArrayAdapter<>(
                        this, android.R.layout.simple_spinner_item, uiOps);
                listOpAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(listOpAdapter);
                inputOp.setSelection(Action.engineToUiOp(uiMap,
                        action.getOp() >= 0 ? action.getOp() : 0));
                break;
            case EXCEL_OP:
                // v2.35.14 应用内提供基础参数；行列表头等细节在悬浮窗配置
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("Excel 文件路径（.xlsx/.csv）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("值 / 内容 / 结果变量");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("方式");
                ArrayAdapter<String> xlAdapter = new ArrayAdapter<>(
                        this, android.R.layout.simple_spinner_item,
                        Action.EXCEL_OPS);
                xlAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(xlAdapter);
                inputOp.setSelection(action.getOp() >= 0
                        ? action.getOp() : 0);
                break;
            case MULTI_TOUCH:
                coordGroup.setVisibility(View.VISIBLE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.VISIBLE);
                durationLabel.setText("手势时长（毫秒）");
                textGroup.setVisibility(View.VISIBLE);
                textLabel.setText("间距/距离（px：捏合=起距 张开=终距 滑动=距离 双击=点距）");
                text2Group.setVisibility(View.VISIBLE);
                text2Label.setText("滑动方向（上/下/左/右，仅双指滑动用）");
                ifOpGroup.setVisibility(View.VISIBLE);
                ifOpLabel.setText("手势");
                ArrayAdapter<CharSequence> mtAdapter = new ArrayAdapter<>(
                        this, android.R.layout.simple_spinner_item, Action.MULTI_GESTURES);
                mtAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                inputOp.setAdapter(mtAdapter);
                inputOp.setSelection(action.getOp());
                break;
            default:
                coordGroup.setVisibility(View.GONE);
                swipeGroup.setVisibility(View.GONE);
                durationGroup.setVisibility(View.GONE);
                textGroup.setVisibility(View.GONE);
                break;
        }

        // v2.25.2 Shell 命令专属：模板按钮行 + 命令预览 + Shizuku 状态
        if (action.getType() == Action.ActionType.SHELL_CMD) {
            android.widget.LinearLayout tplRow = new android.widget.LinearLayout(this);
            tplRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            tplRow.setPadding(0, 8, 0, 0);
            android.widget.Spinner tplSpin = new android.widget.Spinner(this);
            java.util.List<String> names = new java.util.ArrayList<>(
                    com.zdjl.auto.util.VarUtils.SHELL_TEMPLATES.keySet());
            ArrayAdapter<String> tplAdapter;
            java.util.List<String> all = new java.util.ArrayList<>();
            all.add("插入模板…");
            all.addAll(names);
            tplAdapter = new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_item, all);
            tplAdapter.setDropDownViewResource(
                    android.R.layout.simple_spinner_dropdown_item);
            tplSpin.setAdapter(tplAdapter);
            tplSpin.setOnItemSelectedListener(
                    new android.widget.AdapterView.OnItemSelectedListener() {
                        @Override public void onItemSelected(
                                android.widget.AdapterView<?> p, View v,
                                int pos, long id) {
                            if (pos > 0) {
                                String cmd = com.zdjl.auto.util.VarUtils
                                        .SHELL_TEMPLATES.get(names.get(pos - 1));
                                String cur = text.getText().toString();
                                text.setText(cur.isEmpty()
                                        ? cmd : cur + "\n" + cmd);
                                text.setSelection(text.getText().length());
                            }
                        }
                        @Override public void onNothingSelected(
                                android.widget.AdapterView<?> p) { }
                    });
            tplRow.addView(tplSpin, new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            textGroup.addView(tplRow);

            android.widget.TextView preview = new android.widget.TextView(this);
            preview.setTextSize(12);
            preview.setTextColor(0xFF888888);
            Runnable refreshPreview = () -> preview.setText("预览："
                    + com.zdjl.auto.util.VarUtils.previewInterpolate(
                            text.getText().toString(), script,
                            com.zdjl.auto.service.ScriptEngine.engineVarsSnapshot()));
            refreshPreview.run();
            text.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence c,
                        int a, int b, int n) { }
                @Override public void onTextChanged(CharSequence c,
                        int a, int b, int n) { }
                @Override public void afterTextChanged(
                        android.text.Editable e) { refreshPreview.run(); }
            });
            textGroup.addView(preview);

            android.widget.TextView szStatus = new android.widget.TextView(this);
            szStatus.setTextSize(12);
            szStatus.setTextColor(0xFF888888);
            szStatus.setText(shizukuStatusText());
            textGroup.addView(szStatus);
        }

        new GlassDialogBuilder(this)
                .setTitle(action.getType().getLabel() + (existing ? " · 修改" : " · 新增"))
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    action.setX1(parseInt(x1, action.getX1()));
                    action.setY1(parseInt(y1, action.getY1()));
                    action.setX2(parseInt(x2, action.getX2()));
                    action.setY2(parseInt(y2, action.getY2()));
                    action.setDuration(parseLong(duration, action.getDuration()));
                    String t = text.getText().toString();
                    action.setText(t.isEmpty() ? null : t);
                    if (text2Group.getVisibility() == View.VISIBLE) {
                        String t2 = text2.getText().toString();
                        action.setText2(t2.isEmpty() ? null : t2);
                    }
                    if (text3Group.getVisibility() == View.VISIBLE) {
                        String t3 = text3.getText().toString();
                        action.setText3(t3.isEmpty() ? null : t3);
                    }
                    if (ifOpGroup.getVisibility() == View.VISIBLE) {
                        if (action.getType() == Action.ActionType.LIST_OP) {
                            action.setOp(Action.uiToEngineOp(Action.LIST_UI_OP_MAP,
                                    inputOp.getSelectedItemPosition()));
                        } else if (action.getType() == Action.ActionType.DICT_OP) {
                            action.setOp(Action.uiToEngineOp(Action.DICT_OP_MAP,
                                    inputOp.getSelectedItemPosition()));
                        } else {
                            action.setOp(inputOp.getSelectedItemPosition());
                        }
                    }
                    if (ifJumpGroup.getVisibility() == View.VISIBLE) {
                        action.setTargetIndex(inputJump.getSelectedItemPosition());
                    }
                    if (failGroup.getVisibility() == View.VISIBLE) {
                        action.setX1(inputFail.getSelectedItemPosition());
                    }

                    // v2.24.94 占位符合法性提示（不阻断保存）
                    java.util.List<String> unknown = unknownPlaceholders(action);
                    if (!unknown.isEmpty()) {
                        Toast.makeText(this,
                                "提示：「{{" + unknown.get(0) + "}}」未在本脚本定义，"
                                        + "运行时将取空值",
                                Toast.LENGTH_LONG).show();
                    }

                    if (existing) {
                        adapter.notifyItemChanged(position);
                    } else {
                        script.getActions().add(action);
                        adapter.notifyItemInserted(script.getActions().size() - 1);
                        recyclerView.scrollToPosition(script.getActions().size() - 1);
                    }
                    refreshSummary();
                })
                .show();
    }

    private int parseInt(EditText e, int def) {
        try {
            String s = e.getText().toString().trim();
            return s.isEmpty() ? def : Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private long parseLong(EditText e, long def) {
        try {
            String s = e.getText().toString().trim();
            return s.isEmpty() ? def : Long.parseLong(s);
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    // ------------------------------------------------------------ 脚本设置

    private void showScriptSettings() {
        View content = LayoutInflater.from(this)
                .inflate(R.layout.dialog_script_settings, null);
        EditText name = content.findViewById(R.id.input_name);
        EditText desc = content.findViewById(R.id.input_desc);
        EditText startDelay = content.findViewById(R.id.input_start_delay);
        EditText loopCount = content.findViewById(R.id.input_loop_count);
        CheckBox loop = content.findViewById(R.id.check_loop);

        name.setText(script.getName());
        desc.setText(script.getDescription());
        startDelay.setText(String.valueOf(script.getStartDelay()));
        loopCount.setText(String.valueOf(script.getLoopCount()));
        loop.setChecked(script.isLoop());
        loopCount.setEnabled(script.isLoop());

        loop.setOnCheckedChangeListener((b, checked) -> loopCount.setEnabled(checked));

        // v2.37.30 脚本级监听钩子入口（开始/结束/任意节点失败后）
        android.widget.TextView hookRow = new android.widget.TextView(this);
        int shCount = countScriptHooks();
        hookRow.setText(shCount > 0
                ? "⎋ 脚本级监听钩子（已设置 " + shCount + " 个） ›"
                : "⎋ 脚本级监听钩子（未设置） ›");
        hookRow.setTextSize(13);
        hookRow.setTextColor(shCount > 0 ? 0xFF3D6BFB : 0x8A000000);
        hookRow.setPadding(0, (int) (14 * getResources().getDisplayMetrics()
                .density), 0, 0);
        hookRow.setOnClickListener(v -> openListenManager(null, "脚本级监听钩子",
                this::refreshSummary));
        ((android.view.ViewGroup) content).addView(hookRow);

        new GlassDialogBuilder(this)
                .setTitle("脚本设置")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (!n.isEmpty()) {
                        script.setName(n);
                        titleView.setText(n);
                    }
                    script.setDescription(desc.getText().toString());
                    script.setStartDelay(parseLong(startDelay, 0));
                    script.setLoop(loop.isChecked());
                    script.setLoopCount((int) parseLong(loopCount, 1));
                    refreshSummary();
                })
                .show();
    }

    // ---------------- v2.37.30 监听动作（编辑页入口） ----------------

    /** 脚本级钩子计数（s/e/f）。 */
    private int countScriptHooks() {
        int n = 0;
        for (String k : new String[]{"s", "e", "f"}) {
            if (script.scriptHook(k) != null) {
                n++;
            }
        }
        return n;
    }

    /**
     * 监听动作管理对话框（Activity 版，悬浮窗面板之外的第二个入口）。
     * target 为 null 时管理脚本级钩子（s/e/f），否则管理节点级 9 时机钩子。
     */
    private void openListenManager(Action target, String title,
                                   Runnable onChanged) {
        float den = getResources().getDisplayMetrics().density;
        boolean scriptLevel = target == null;
        String[] keys = scriptLevel
                ? new String[]{"s", "e", "f"}
                : null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * den), (int) (8 * den),
                (int) (20 * den), 0);
        android.widget.TextView hint = new android.widget.TextView(this);
        hint.setTextSize(12);
        hint.setTextColor(0x8A000000);
        box.addView(hint);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(box);

        final Runnable[] rebuildRef = new Runnable[1];
        Runnable rebuild = () -> {
            box.removeAllViews();
            box.addView(hint);
            if (scriptLevel) {
                int n = countScriptHooks();
                hint.setText(n > 0
                        ? "已设置 " + n + " 个脚本级钩子；点击各行编辑，长按清除。"
                        : "脚本开始/结束/任意节点失败时触发，对所有节点生效；点击各行设置。");
                String[] labels = {"脚本开始时", "脚本结束时", "任意节点失败后"};
                for (int i = 0; i < keys.length; i++) {
                    final int slot = i;
                    final String key = keys[i];
                    Action h = script.scriptHook(key);
                    box.addView(hookRowView(labels[i], h, false,
                            () -> showHookQuickEditor(null, slot, labels[slot],
                                    onChanged),
                            () -> {
                                script.setScriptHook(key, null);
                                onChanged.run();
                                rebuildRef[0].run();
                            }));
                }
            } else {
                int n = target.listenCount();
                hint.setText(n > 0
                        ? "已设置 " + n + " 个钩子；点击各行编辑，长按清除。"
                        : "9 个时机（含重试前/后）；点击各行设置。");
                for (int i = 0; i < Action.LISTEN_SLOTS; i++) {
                    final int idx = i;
                    Action h = target.listenHookRawAt(idx);
                    box.addView(hookRowView(Action.LISTEN_AT_NAMES[idx], h,
                            target.isListenHookOff(idx),
                            () -> showHookQuickEditor(target, idx,
                                    Action.LISTEN_AT_NAMES[idx], onChanged),
                            () -> {
                                target.setListenHook(idx, null);
                                onChanged.run();
                                rebuildRef[0].run();
                            }));
                }
            }
        };
        rebuildRef[0] = rebuild;
        rebuild.run();
        new GlassDialogBuilder(this)
                .setTitle(title)
                .setView(scroll)
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 管理列表行（时机名 + 摘要，点击编辑，长按清除）。 */
    private android.widget.TextView hookRowView(String label, Action h,
            boolean off, Runnable onClick, Runnable onClear) {
        android.widget.TextView row = new android.widget.TextView(this);
        String text = label + "："
                + (h == null ? "未设置"
                    : h.getType().getLabel() + (off ? "（已停用）" : ""));
        row.setText(text);
        row.setTextSize(14);
        float den = getResources().getDisplayMetrics().density;
        row.setPadding(0, (int) (12 * den), 0, (int) (12 * den));
        row.setTextColor(h == null ? 0x8A000000
                : (off ? 0x61000000 : 0xFF3D6BFB));
        row.setOnClickListener(v -> onClick.run());
        row.setOnLongClickListener(v -> {
            if (h != null) {
                onClear.run();
            }
            return true;
        });
        return row;
    }

    /**
     * 钩子快速编辑：提示 / 等待 / 设置变量 / 返回 / 停用切换 / 清除。
     * 覆盖失败通知类高频用法；复杂类型仍建议用悬浮窗面板的完整编辑器。
     * target 为 null 时写脚本级钩子（slot 参数此时为键名下标）。
     */
    private void showHookQuickEditor(Action target, int slot, String label,
                                     Runnable onChanged) {
        boolean scriptLevel = target == null;
        Action cur = scriptLevel
                ? script.scriptHook(slotKey(slot))
                : target.listenHookRawAt(slot);
        java.util.List<String> kinds = new java.util.ArrayList<>(
                java.util.Arrays.asList("提示", "等待", "设置变量", "返回"));
        if (cur != null) {
            if (scriptLevel) {
                kinds.add("清除");
            } else if (target.isListenHookOff(slot)) {
                kinds.add("启用");
                kinds.add("清除");
            } else {
                kinds.add("停用");
                kinds.add("清除");
            }
        }
        new GlassDialogBuilder(this)
                .setTitle(label)
                .setItems(kinds.toArray(new String[0]), (d, w) -> {
                    String k = kinds.get(w);
                    if ("提示".equals(k)) {
                        askHookText("提示内容", "监听提示", s -> {
                            Action a = new Action(Action.ActionType.TOAST);
                            a.setText(s);
                            writeHook(target, slot, a);
                            onChanged.run();
                        });
                    } else if ("等待".equals(k)) {
                        askHookText("等待毫秒", "500", s -> {
                            Action a = new Action(Action.ActionType.WAIT);
                            long ms = 500;
                            try {
                                ms = Long.parseLong(s.trim());
                            } catch (Exception ignored) {
                            }
                            a.setDuration(Math.max(0, ms));
                            writeHook(target, slot, a);
                            onChanged.run();
                        });
                    } else if ("设置变量".equals(k)) {
                        askHookText("变量名=变量值", "名=值", s -> {
                            int eq = s.indexOf('=');
                            Action a = new Action(Action.ActionType.SET_VAR);
                            a.setText(eq < 0 ? s.trim()
                                    : s.substring(0, eq).trim());
                            a.setText2(eq < 0 ? "" : s.substring(eq + 1));
                            writeHook(target, slot, a);
                            onChanged.run();
                        });
                    } else if ("返回".equals(k)) {
                        writeHook(target, slot,
                                new Action(Action.ActionType.BACK));
                        onChanged.run();
                    } else if ("清除".equals(k)) {
                        writeHook(target, slot, null);
                        onChanged.run();
                    } else if ("停用".equals(k)) {
                        target.setListenHookOff(slot, true);
                        onChanged.run();
                    } else if ("启用".equals(k)) {
                        target.setListenHookOff(slot, false);
                        onChanged.run();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 脚本级槽位下标 → 键（0=s 1=e 2=f）。 */
    private static String slotKey(int i) {
        return i == 0 ? "s" : i == 1 ? "e" : "f";
    }

    private void writeHook(Action target, int slot, Action hook) {
        if (target == null) {
            script.setScriptHook(slotKey(slot), hook);
        } else {
            target.setListenHook(slot, hook);
        }
    }

    private void askHookText(String title, String hint,
                             java.util.function.Consumer<String> onOk) {
        android.widget.EditText et = new android.widget.EditText(this);
        et.setHint(hint);
        float den = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout wrap = new android.widget.LinearLayout(this);
        wrap.setOrientation(android.widget.LinearLayout.VERTICAL);
        wrap.setPadding((int) (20 * den), (int) (8 * den),
                (int) (20 * den), 0);
        wrap.addView(et);
        new GlassDialogBuilder(this)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("确定", (d, w) -> onOk.accept(
                        et.getText().toString()))
                .setNegativeButton("取消", null)
                .show();
    }

    private void saveAndFinish() {
        if (script == null) {
            finish();
            return;
        }
        TaskRunner.run(() -> ScriptRepository.get(this).save(script), id -> {
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    @Override
    public void onBackPressed() {
        saveAndFinish();
    }
}
