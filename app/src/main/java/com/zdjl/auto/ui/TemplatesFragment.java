package com.zdjl.auto.ui;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.zdjl.auto.R;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.ui.editor.ScriptEditActivity;
import com.zdjl.auto.util.TaskRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * "模板"页（原论坛栏位）。
 *
 * <p>论坛需要服务端支持，这里替换成更实用的形态：把常用动作组合做成模板，
 * 一键生成一个新脚本并进入编辑器，避免每个脚本都从零开始录。
 */
public class TemplatesFragment extends Fragment {

    /** 一个模板：名称 + 说明 + 动作 */
    private static class Template {
        final String name;
        final String desc;
        final List<Action> actions;

        Template(String name, String desc, List<Action> actions) {
            this.name = name;
            this.desc = desc;
            this.actions = actions;
        }
    }

    private final List<Template> templates = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_templates, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        buildTemplates();

        ListView listView = view.findViewById(R.id.template_list);
        listView.setAdapter(new TemplateAdapter());
        listView.setOnItemClickListener((parent, v, position, id) ->
                confirmUse(templates.get(position)));
    }

    private void buildTemplates() {
        templates.clear();

        templates.add(new Template("等待界面加载",
                "打开应用后固定等待若干秒，适合加载较慢的场景。",
                Arrays.asList(
                        Action.ofWait(3000),
                        Action.ofWait(2000),
                        Action.comment("按需调整上面的等待时长"))));

        templates.add(new Template("连续点击同一位置",
                "在同一个坐标上连点若干次，用于快速领取、连续确认等。",
                Arrays.asList(
                        Action.click(540, 1600),
                        Action.ofWait(500),
                        Action.click(540, 1600),
                        Action.ofWait(500),
                        Action.click(540, 1600))));

        templates.add(new Template("下滑浏览一屏",
                "从屏幕中部向下滑动并停顿，适合信息流浏览。",
                Arrays.asList(
                        Action.swipe(540, 1700, 540, 600, 350),
                        Action.ofWait(2500))));

        templates.add(new Template("输入文本并搜索",
                "点击搜索框、输入关键词、按回车确认的完整流程。",
                Arrays.asList(
                        Action.click(540, 200),
                        Action.ofWait(800),
                        Action.input("关键词"),
                        Action.ofWait(500),
                        Action.comment("部分应用需要用「点击」动作点搜索按钮代替"))));

        templates.add(new Template("启动应用到回到桌面",
                "一个完整的任务骨架，两端接上具体操作即可。",
                Arrays.asList(
                        Action.launchApp("com.example.app"),
                        Action.ofWait(4000),
                        Action.comment("在这里插入具体操作"),
                        Action.back(),
                        Action.home())));
    }

    private void confirmUse(Template template) {
        new GlassDialogBuilder(requireContext())
                .setTitle(template.name)
                .setMessage(template.desc + "\n\n将创建一个包含 "
                        + template.actions.size() + " 个动作的新脚本。")
                .setNegativeButton("取消", null)
                .setPositiveButton("创建脚本", (d, w) -> createFromTemplate(template))
                .show();
    }

    private void createFromTemplate(Template template) {
        Script script = new Script(template.name);
        script.setDescription(template.desc);
        List<Action> actions = new ArrayList<>();
        for (Action a : template.actions) {
            actions.add(a.copy());
        }
        script.setActions(actions);

        TaskRunner.run(() -> ScriptRepository.get(requireContext()).save(script), id -> {
            if (!isAdded()) {
                return;
            }
            script.setId(id);
            Toast.makeText(requireContext(), "已创建，去编辑器里改坐标吧",
                    Toast.LENGTH_SHORT).show();
            android.content.Intent intent = new android.content.Intent(
                    requireContext(), ScriptEditActivity.class);
            intent.putExtra(ScriptEditActivity.EXTRA_SCRIPT_ID, id);
            startActivity(intent);
        });
    }

    /** 用最朴素的 BaseAdapter，模板列表是静态的，不需要复杂回收逻辑。 */
    private class TemplateAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return templates.size();
        }

        @Override
        public Object getItem(int position) {
            return templates.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(requireContext())
                        .inflate(R.layout.item_template, parent, false);
            }
            Template t = templates.get(position);
            TextView name = v.findViewById(R.id.template_name);
            TextView desc = v.findViewById(R.id.template_desc);
            TextView count = v.findViewById(R.id.template_count);
            name.setText(t.name);
            desc.setText(t.desc);
            count.setText(t.actions.size() + " 个动作");
            return v;
        }
    }
}
