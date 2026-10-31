package com.zdjl.auto.ui.editor;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.zdjl.auto.R;
import com.zdjl.auto.model.Action;

import java.util.ArrayList;
import java.util.List;

/** 动作列表适配器：每条动作一个卡片，左侧序号+类型色块，右侧编辑与删除。 */
public class ActionAdapter extends RecyclerView.Adapter<ActionAdapter.VH> {

    public interface Listener {
        void onEdit(Action action, int position);

        void onDelete(int position);
    }

    private List<Action> data = new ArrayList<>();
    private Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     * 绑定数据源。注意：这里持有的是传入列表的<b>引用</b>而非副本，
     * 之后所有增删改（含拖拽排序）都直接作用于它——外部（ScriptEditActivity）
     * 持有的正是同一个列表，两边天然同步。
     */
    public void submit(List<Action> actions) {
        this.data = actions == null ? new ArrayList<>() : actions;
        notifyDataSetChanged();
    }

    /** 删除一条动作并刷新 UI。因持有引用，script 侧同步生效。 */
    public void removeItem(int position) {
        if (position < 0 || position >= data.size()) {
            return;
        }
        data.remove(position);
        notifyItemRemoved(position);
        notifyItemRangeChanged(position, data.size() - position);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_action, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Action a = data.get(position);
        holder.order.setText(String.valueOf(position + 1));
        // v2.37.30：挂了监听钩子的节点在类型行加 ⎋N 角标，编辑页一眼可见
        int hookN = a.listenCount();
        holder.type.setText(a.getType().getLabel()
                + (hookN > 0 ? "  ⎋" + hookN : ""));
        holder.summary.setText(a.getSummary());

        // 用类型色给序号做背景，列表扫一眼就能看出动作分布
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(a.getType().getColor());
        holder.order.setBackground(bg);

        final int pos = holder.getBindingAdapterPosition();
        holder.edit.setOnClickListener(v -> {
            if (listener != null && pos != RecyclerView.NO_POSITION) {
                listener.onEdit(data.get(pos), pos);
            }
        });
        holder.delete.setOnClickListener(v -> {
            if (listener != null && pos != RecyclerView.NO_POSITION) {
                listener.onDelete(pos);
            }
        });
        holder.itemView.setOnClickListener(v -> {
            if (listener != null && pos != RecyclerView.NO_POSITION) {
                listener.onEdit(data.get(pos), pos);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView order;
        final TextView type;
        final TextView summary;
        final ImageButton edit;
        final ImageButton delete;

        VH(@NonNull View itemView) {
            super(itemView);
            // v2.37.4 单层玻璃卡片底
            com.zdjl.auto.ui.GlassCards.apply(
                    (com.google.android.material.card.MaterialCardView) itemView);
            order = itemView.findViewById(R.id.action_order);
            type = itemView.findViewById(R.id.action_type);
            summary = itemView.findViewById(R.id.action_summary);
            edit = itemView.findViewById(R.id.action_edit);
            delete = itemView.findViewById(R.id.action_delete);
        }
    }
}
