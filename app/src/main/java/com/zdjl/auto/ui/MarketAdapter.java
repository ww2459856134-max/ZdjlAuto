package com.zdjl.auto.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.zdjl.auto.R;
import com.zdjl.auto.model.MarketScript;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 脚本市场列表适配器。 */
public class MarketAdapter extends RecyclerView.Adapter<MarketAdapter.VH> {

    public interface Listener {
        void onImport(MarketScript script, View anchor);
    }

    private final List<MarketScript> data = new ArrayList<>();
    private Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<MarketScript> scripts) {
        data.clear();
        if (scripts != null) {
            data.addAll(scripts);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_market, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        MarketScript s = data.get(position);
        holder.name.setText(s.getName());
        holder.author.setText(s.getAuthor());
        holder.desc.setText(s.getDescription());
        holder.stats.setText(String.format(Locale.getDefault(),
                "★ %.1f  ·  %s次下载  ·  %d 个动作",
                s.getRating(), formatCount(s.getDownloads()), s.getActions().size()));

        holder.tag.setText(s.getCategory());

        holder.importBtn.setOnClickListener(v -> {
            if (listener != null) {
                listener.onImport(s, v);
            }
        });
    }

    private String formatCount(int n) {
        if (n >= 10000) {
            return String.format(Locale.getDefault(), "%.1f万", n / 10000.0);
        }
        return String.valueOf(n);
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView author;
        final TextView desc;
        final TextView stats;
        final TextView tag;
        final TextView importBtn;

        VH(@NonNull View itemView) {
            super(itemView);
            // v2.37.4 单层玻璃卡片底
            GlassCards.applyScript((com.google.android.material.card.MaterialCardView) itemView);
            name = itemView.findViewById(R.id.market_name);
            author = itemView.findViewById(R.id.market_author);
            desc = itemView.findViewById(R.id.market_desc);
            stats = itemView.findViewById(R.id.market_stats);
            tag = itemView.findViewById(R.id.market_tag);
            importBtn = itemView.findViewById(R.id.market_import);
        }
    }
}
