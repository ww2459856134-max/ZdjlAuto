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

    /** v2.37.32 TouchTool 皮肤：卡片呈现 编辑铅笔 + 启用开关 + 日期角标。 */
    private boolean ttSkin;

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
    /** v2.37.78 目标样式卡：处于展开态的脚本 id（复用不串态）。 */
    private final java.util.Set<Long> expandedIds = new java.util.HashSet<>();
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
        ttSkin = com.zdjl.auto.ui.Skin.current(parent.getContext())
                == com.zdjl.auto.ui.Skin.TOUCHTOOL;
        // v2.37.32 TT 皮肤用独立卡片布局（标题行带铅笔+开关、底行带日期+运行），
        // 不再依赖悬浮叠加，杜绝开关与运行按钮重叠
        View v = LayoutInflater.from(parent.getContext())
                .inflate(ttSkin ? R.layout.item_script_tt
                        : R.layout.item_script, parent, false);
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

        // v2.37.32 TouchTool 皮肤：铅笔编辑 + 启用开关 + 右下角日期
        holder.edit.setVisibility(ttSkin ? View.VISIBLE : View.GONE);
        holder.edit.setOnClickListener(v -> {
            if (listener != null) {
                listener.onOpen(s);
            }
        });
        holder.sw.setVisibility(ttSkin ? View.VISIBLE : View.GONE);
        holder.date.setVisibility(ttSkin ? View.VISIBLE : View.GONE);
        if (ttSkin) {
            holder.date.setText(dateFormat.format(new Date(s.getUpdatedAt())));
            holder.sw.setOnCheckedChangeListener(null);
            holder.sw.setChecked(s.isEnabled());
            holder.name.setAlpha(s.isEnabled() ? 1f : 0.45f);
            holder.sw.setOnCheckedChangeListener((btn, on) -> {
                s.setEnabled(on);
                holder.name.setAlpha(on ? 1f : 0.45f);
                com.zdjl.auto.data.ScriptRepository
                        .get(btn.getContext()).save(s);
                android.widget.Toast.makeText(btn.getContext(),
                        on ? "已启用「" + s.getName() + "」"
                                : "已停用「" + s.getName() + "」",
                        android.widget.Toast.LENGTH_SHORT).show();
            });
            // v2.37.78 目标样式卡：按记忆恢复展开态（复用防串态）
            boolean expanded = expandedIds.contains(s.getId());
            if (holder.actions != null) {
                holder.actions.setVisibility(expanded ? View.VISIBLE : View.GONE);
            }
            holder.more.setRotation(expanded ? 90f : 0f);
        }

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
            if (listener == null) {
                return;
            }
            if (ttSkin && holder.actions != null) {
                // v2.37.78 目标样式卡：箭头切换展开/收起（旋转 90°）
                boolean expand = holder.actions.getVisibility() != View.VISIBLE;
                holder.actions.setVisibility(expand ? View.VISIBLE : View.GONE);
                v.animate().rotation(expand ? 90f : 0f).setDuration(150).start();
                if (expand) {
                    expandedIds.add(s.getId());
                } else {
                    expandedIds.remove(s.getId());
                }
            } else {
                // 非 TT 皮肤保持旧「更多」行为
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
        /** v2.37.32 TouchTool 卡片：编辑铅笔 / 启用开关 / 日期角标。 */
        final ImageButton edit;
        final com.google.android.material.materialswitch.MaterialSwitch sw;
        final TextView date;
        /** v2.37.78 目标样式卡：图标方块（仅 TT 布局有）。 */
        final View iconFrame;
        /** v2.37.78 目标样式卡：展开操作区（仅 TT 布局有）。 */
        final View actions;
        /** v2.37.29 反馈动画播完还原 play 图标的回调（复用前可取消）。 */
        final Runnable runRestore;


    VH(@NonNull View itemView) {
        super(itemView);
        // v2.37.4 单层玻璃卡片底（替换 CardView 自绘白底 + 内层玻璃的两层叠加）
        // v2.37.146 主页任务卡：白底 + 外描边（参考图样式）
        GlassCards.applyTaskCard((com.google.android.material.card.MaterialCardView) itemView);
        name = itemView.findViewById(R.id.script_name);
        desc = itemView.findViewById(R.id.script_desc);
        meta = itemView.findViewById(R.id.script_meta);
        run = itemView.findViewById(R.id.script_run);
        more = itemView.findViewById(R.id.script_more);
        edit = itemView.findViewById(R.id.script_edit);
        sw = itemView.findViewById(R.id.script_switch);
        date = itemView.findViewById(R.id.script_date);
        iconFrame = itemView.findViewById(R.id.script_icon_frame);
        actions = itemView.findViewById(R.id.script_actions);
        runRestore = () -> run.setImageResource(R.drawable.ic_md3_play);
    }
    }
}
