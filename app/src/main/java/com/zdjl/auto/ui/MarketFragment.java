package com.zdjl.auto.ui;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.zdjl.auto.R;
import com.zdjl.auto.data.MarketRepository;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.MarketScript;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.util.TaskRunner;

import java.util.List;

/** 脚本市场页：浏览 + 一键导入。 */
public class MarketFragment extends Fragment {

    private MarketAdapter adapter;
    private TextView countView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_market, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        countView = view.findViewById(R.id.market_count);
        RecyclerView recycler = view.findViewById(R.id.market_recycler);
        ChipGroup chipGroup = view.findViewById(R.id.category_group);

        adapter = new MarketAdapter();
        adapter.setListener((marketScript, anchor) -> showImportDialog(marketScript));
        recycler.setLayoutManager(new LinearLayoutManager(getContext()));
        recycler.setAdapter(adapter);

        for (String category : MarketRepository.CATEGORIES) {
            Chip chip = new Chip(requireContext(), null, 0);
            chip.setText(category);
            chip.setCheckable(true);
            chip.setChipBackgroundColor(null);
            chip.setChipStrokeWidth(0f);
            chip.setBackgroundResource(R.drawable.bg_chip_glass);
            chip.setTextColor(androidx.core.content.ContextCompat.getColorStateList(
                    requireContext(), R.color.chip_text_glass));
            chip.setChipCornerRadius(18f * getResources().getDisplayMetrics().density);
            chip.setEnsureMinTouchTargetSize(false);
            chip.setChecked("全部".equals(category));
            chip.setOnClickListener(v -> {
                filter(category);
                // 单选效果
                for (int i = 0; i < chipGroup.getChildCount(); i++) {
                    View child = chipGroup.getChildAt(i);
                    if (child instanceof Chip) {
                        ((Chip) child).setChecked(child == v);
                    }
                }
            });
            chipGroup.addView(chip);
        }

        filter("全部");
    }

    private void filter(String category) {
        List<MarketScript> list = MarketRepository.byCategory(category);
        adapter.submit(list);
        countView.setText("共 " + list.size() + " 个脚本");
    }

    private void showImportDialog(MarketScript marketScript) {
        StringBuilder sb = new StringBuilder();
        sb.append(marketScript.getDescription()).append("\n\n");
        sb.append("作者：").append(marketScript.getAuthor()).append("\n");
        sb.append("分类：").append(marketScript.getCategory()).append("\n");
        sb.append("动作数：").append(marketScript.getActions().size()).append("\n\n");
        sb.append("示例动作：\n");
        int limit = Math.min(5, marketScript.getActions().size());
        for (int i = 0; i < limit; i++) {
            sb.append("  ").append(i + 1).append(". ")
                    .append(marketScript.getActions().get(i).getSummary()).append("\n");
        }
        if (marketScript.getActions().size() > limit) {
            sb.append("  ...\n");
        }
        sb.append("\n提示：脚本里的坐标是示例值，导入后请到编辑器里按你的屏幕尺寸调整。");

        new GlassDialogBuilder(requireContext())
                .setTitle(marketScript.getName())
                .setMessage(sb.toString())
                .setNegativeButton("取消", null)
                .setPositiveButton("导入到我的脚本", (d, w) -> importScript(marketScript))
                .show();
    }

    private void importScript(MarketScript marketScript) {
        Script script = marketScript.toScript();
        TaskRunner.run(() -> ScriptRepository.get(requireContext()).save(script), id -> {
            if (!isAdded()) {
                return;
            }
            Toast.makeText(requireContext(),
                    "已导入「" + script.getName() + "」，可在我的脚本里查看",
                    Toast.LENGTH_SHORT).show();
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).jumpToMyScripts();
            }
        });
    }
}
