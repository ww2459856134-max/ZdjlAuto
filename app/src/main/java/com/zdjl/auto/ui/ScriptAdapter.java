package com.zdjl.auto.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.zdjl.auto.R;
import com.zdjl.auto.model.Script;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 脚本列表适配器。 */
public class ScriptAdapter extends RecyclerView.Adapter<ScriptAdapter.VH> {

    public interface Listener {
        void onOpen(Script script);

        void onRun(Script script);

        void onMore(Script script, View anchor);

        /** v2.36.11 长按浮起预览（Context Menu Preview）。 */
        void onLongPress(Script script, View card);
    }

    private final List<Script> data = new ArrayList<>();
    /** v2.24.91 置顶脚本 id 集合（展示 ⭐ 标）。 */
    private final java.util.Set<Long> pinnedIds = new java.util.HashSet<>();
    private Listener listener;
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public java.util.Set<Long> getPinnedIds() {
        return pinnedIds;
    }

    public void setPinnedIds(java.util.Set<Long> ids) {
        pinnedIds.clear();
        if (ids != null) {
            pinnedIds.addAll(ids);
        }
    }

    public void submit(List<Script> scripts) {
        submit(scripts, null);
    }

    /** v2.24.91 带置顶集合提交。 */
    public void submit(List<Script> scripts, java.util.Set<Long> pinned) {
        setPinnedIds(pinned);
        data.clear();
        if (scripts != null) {
            data.addAll(scripts);
        }
        notifyDataSetChanged();
    }

    public int getItemCount() {
        return data.size();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_script, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Script s = data.get(position);
        // v2.24.91 置顶脚本 ⭐ 标识
        holder.name.setText(pinnedIds.contains(s.getId())
                ? "⭐ " + s.getName() : s.getName());

        String desc = s.getDescription();
        if (desc == null || desc.trim().isEmpty()) {
            desc = s.getExecutableCount() + " 个动作 · 预计 "
                    + Script.formatDurationStatic(s.estimateDuration());
        }
        holder.desc.setText(desc);

        String meta = "更新于 " + dateFormat.format(new Date(s.getUpdatedAt()))
                + " · 运行 " + s.getRunCount() + " 次";
        if (s.isLoop()) {
            meta += s.getLoopCount() > 0
                    ? " · 循环 " + s.getLoopCount() + " 次"
                    : " · 无限循环";
        }
        holder.meta.setText(meta);

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onOpen(s);
            }
        });

        // v2.37.29 复用防串态：先重置回静态 play 图标，再取消未完成的还原回调
        holder.run.setImageResource(R.drawable.ic_md3_play);
        holder.run.removeCallbacks(holder.runRestore);

        holder.run.setOnClickListener(v -> {
            if (listener == null) return;
            // v2.37.29 运行一次性反馈（motion）：Circle→Tick 描边动画，播完还原 play
            android.graphics.drawable.Drawable fb = androidx.appcompat.content.res.AppCompatResources.getDrawable(
                    v.getContext(), R.drawable.ic_run_tick_feedback);
            ((android.widget.ImageButton) v).setImageDrawable(fb);
            if (fb instanceof android.graphics.drawable.Animatable) {
                ((android.graphics.drawable.Animatable) fb).start();
            }
            listener.onRun(s);
            v.removeCallbacks(holder.runRestore);
            v.postDelayed(holder.runRestore, 900);
        });

        holder.more.setOnClickListener(v -> {
            if (listener != null) {
                // v2.36.18「更多」改为唤起长按浮起预览（传入整卡，替代旧弹窗）
                listener.onMore(s, v);
            }
        });

        // v2.36.11 长按浮起预览：长按卡片触发
        holder.itemView.setOnLongClickListener(v -> {
            if (listener != null) {
                listener.onLongPress(s, v);
                return true;
            }
            return false;
        });
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView desc;
        final TextView meta;
        final ImageButton run;
        final ImageButton more;
        /** v2.37.29 反馈动画播完还原 play 图标的回调（复用前可取消）。 */
        final Runnable runRestore;

        VH(@NonNull View itemView) {
            super(itemView);
            // v2.37.4 单层玻璃卡片底（替换 CardView 自绘白底 + 内层玻璃的两层叠加）
            GlassCards.applyScript((com.google.android.material.card.MaterialCardView) itemView);
            name = itemView.findViewById(R.id.script_name);
            desc = itemView.findViewById(R.id.script_desc);
            meta = itemView.findViewById(R.id.script_meta);
            run = itemView.findViewById(R.id.script_run);
            more = itemView.findViewById(R.id.script_more);
            runRestore = () -> run.setImageResource(R.drawable.ic_md3_play);
        }
    }
}
