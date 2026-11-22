package com.zdjl.auto.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.zdjl.auto.R;

/**
 * v2.37.32 TouchTool 风格「工具」页：双列宫格聚合既有工具入口。
 * 仅在 TouchTool 皮肤下作为第二个 Tab 使用（替代「脚本市场」位置）。
 */
public class ToolsFragment extends Fragment {

    /** 工具入口：icon / 名称 / 目标 Activity / 说明（🔗 图标弹窗展示）。 */
    private static final String[][] TOOLS = {
            {"ic_tool_record", "屏幕录制",
                    "com.zdjl.auto.ui.ScreenRecordActivity",
                    "把屏幕操作录制成 MP4 视频，保存到 Movies/ZdjlAuto 目录，"
                            + "可用于演示、教程或问题复盘。点击行开始使用。"},
            {"ic_tool_model", "模型管理",
                    "com.zdjl.auto.ui.OcrModelActivity",
                    "管理文字识别（OCR）服务：配置百度云 API 密钥，"
                            + "并可用当前屏幕截图做识别测试。"},
            {"ic_tool_app", "应用信息",
                    "com.zdjl.auto.ui.AppInfoActivity",
                    "查看已安装应用的名称、包名与版本，点击可跳转系统应用详情页"
                            + "（常用于查抄目标应用的包名）。"},
            {"ic_tool_widget", "控件信息",
                    "com.zdjl.auto.ui.NodeInfoActivity",
                    "通过无障碍服务读取当前屏幕上的控件树"
                            + "（文本 / ID / 坐标 / 可点击性），用于控件识别节点选点参考。"},
            {"ic_md3_search", "颜色信息",
                    "com.zdjl.auto.ui.ColorPickActivity",
                    "屏幕取色器：拾取屏幕任意位置的颜色值。"},
            {"ic_md3_agenda", "任务日志",
                    "com.zdjl.auto.ui.TriggerRunActivity",
                    "查看定时任务与脚本的运行记录。"},
            {"ic_md3_grid", "文件管理",
                    "com.zdjl.auto.ui.FilePickActivity",
                    "浏览与导入导出脚本文件。"},
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_tools, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view,
                              @Nullable Bundle savedInstanceState) {
        RecyclerView rv = view.findViewById(R.id.tools_recycler);
        rv.setLayoutManager(new GridLayoutManager(getContext(), 2));
        rv.setAdapter(new RecyclerView.Adapter<TH>() {
            @NonNull
            @Override
            public TH onCreateViewHolder(@NonNull ViewGroup parent,
                                         int viewType) {
                return new TH(LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_tool, parent, false));
            }

            @Override
            public void onBindViewHolder(@NonNull TH h, int pos) {
                String[] t = TOOLS[pos];
                h.name.setText(t[1]);
                int res = requireContext().getResources().getIdentifier(
                        t[0], "drawable", requireContext().getPackageName());
                h.icon.setImageResource(res);
                h.itemView.setOnClickListener(v -> {
                    try {
                        startActivity(new Intent(v.getContext(),
                                Class.forName(t[2])));
                    } catch (Exception e) {
                        Toast.makeText(v.getContext(),
                                t[1] + " 暂未开放", Toast.LENGTH_SHORT).show();
                    }
                });
                // v2.37.32 对齐 TouchTool 的 🔗 图标：弹窗展示工具说明
                h.link.setOnClickListener(v -> new android.app.AlertDialog.Builder(
                        requireContext(), com.zdjl.auto.R.style.Theme_Zdjl)
                        .setTitle(t[1])
                        .setMessage(t[3])
                        .setPositiveButton("打开", (d, w) -> h.itemView.callOnClick())
                        .setNegativeButton("关闭", null)
                        .show());
            }

            @Override
            public int getItemCount() {
                return TOOLS.length;
            }
        });
    }

    static class TH extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView name;
        final ImageView link;

        TH(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.tool_icon);
            name = itemView.findViewById(R.id.tool_name);
            link = itemView.findViewById(R.id.tool_link);
        }
    }
}
