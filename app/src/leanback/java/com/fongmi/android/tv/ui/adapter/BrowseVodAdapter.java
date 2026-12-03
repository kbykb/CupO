package com.fongmi.android.tv.ui.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.AdapterBrowseVodBinding;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;

import java.util.ArrayList;
import java.util.List;

public class BrowseVodAdapter extends RecyclerView.Adapter<BrowseVodAdapter.ViewHolder> {

    public interface Listener {
        void onVodClick(Vod item);

        boolean onVodLongClick(Vod item);

        void onVodFocus(Vod item, int position);
    }

    private final Listener listener;
    private final List<Vod> items = new ArrayList<>();

    public BrowseVodAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<Vod> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    public void addItems(List<Vod> list) {
        if (list == null || list.isEmpty()) return;
        int start = items.size();
        items.addAll(list);
        notifyItemRangeInserted(start, list.size());
    }

    public void clear() {
        items.clear();
        notifyDataSetChanged();
    }

    public Vod getItem(int position) {
        if (position < 0 || position >= items.size()) return null;
        return items.get(position);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterBrowseVodBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Vod item = items.get(position);
        String cleanRemark = TitleCleaner.cleanRemarks(item.getRemarks());
        holder.binding.name.setText(item.getName());
        holder.binding.remark.setText(cleanRemark);
        holder.binding.remark.setVisibility(TextUtils.isEmpty(cleanRemark) ? View.GONE : View.VISIBLE);
        holder.binding.getRoot().setOnClickListener(v -> listener.onVodClick(item));
        holder.binding.getRoot().setOnLongClickListener(v -> listener.onVodLongClick(item));
        FocusAnimator.bind(holder.binding.getRoot(), holder.binding.name, 1.07f, ResUtil.dp2px(10), () -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onVodFocus(item, pos);
        });
        ImgUtil.load(item.getName(), item.getPic(), holder.binding.image);
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        FocusAnimator.reset(holder.binding.getRoot(), holder.binding.name);
        ImgUtil.clear(holder.binding.image);
        super.onViewRecycled(holder);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final AdapterBrowseVodBinding binding;

        ViewHolder(@NonNull AdapterBrowseVodBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
