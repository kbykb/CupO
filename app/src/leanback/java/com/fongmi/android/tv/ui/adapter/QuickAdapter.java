package com.fongmi.android.tv.ui.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.AdapterQuickBinding;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;

import java.util.ArrayList;
import java.util.List;

public class QuickAdapter extends RecyclerView.Adapter<QuickAdapter.ViewHolder> {

    private final OnClickListener mListener;
    private final List<Vod> mItems;
    private final int width;
    private int mWoggCount;

    public QuickAdapter(OnClickListener listener) {
        mListener = listener;
        mItems = new ArrayList<>();
        int space = ResUtil.dp2px(24) + ResUtil.dp2px(32);
        width = (ResUtil.getScreenWidth() - space) / 4;
    }

    public void addAll(List<Vod> items) {
        if (items == null || items.isEmpty()) return;
        List<Vod> wogg = new ArrayList<>();
        List<Vod> normal = new ArrayList<>();
        for (Vod v : items) {
            if (TitleCleaner.isWoggSite(v.getSiteName(), v.getSiteKey())) wogg.add(v);
            else normal.add(v);
        }
        if (!wogg.isEmpty()) {
            int pos = Math.max(0, Math.min(mWoggCount, mItems.size()));
            mItems.addAll(pos, wogg);
            notifyItemRangeInserted(pos, wogg.size());
            mWoggCount += wogg.size();
        }
        if (!normal.isEmpty()) {
            int start = mItems.size();
            mItems.addAll(normal);
            notifyItemRangeInserted(start, normal.size());
        }
    }

    public void remove(int position) {
        if (position < 0 || position >= mItems.size()) return;
        if (position < mWoggCount) mWoggCount = Math.max(0, mWoggCount - 1);
        mItems.remove(position);
        notifyItemRemoved(position);
    }

    public void clear() {
        mWoggCount = 0;
        mItems.clear();
        notifyDataSetChanged();
    }

    public Vod get(int position) {
        return mItems.get(position);
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ViewHolder holder = new ViewHolder(AdapterQuickBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        holder.binding.getRoot().getLayoutParams().width = width;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Vod item = mItems.get(position);
        holder.binding.name.setText(item.getName());
        String cleanSite = TitleCleaner.cleanSiteName(item.getSiteName());
        holder.binding.site.setText(TextUtils.isEmpty(cleanSite) ? item.getSiteName() : cleanSite);
        String cleanRemark = TitleCleaner.cleanRemarks(item.getRemarks());
        holder.binding.remark.setText(cleanRemark);
        holder.binding.remark.setVisibility(TextUtils.isEmpty(cleanRemark) ? View.GONE : View.VISIBLE);
        holder.binding.getRoot().setOnClickListener(v -> mListener.onItemClick(item));
        FocusAnimator.bindButton(holder.binding.getRoot());
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        FocusAnimator.reset(holder.binding.getRoot(), null);
        super.onViewRecycled(holder);
    }

    public interface OnClickListener {

        void onItemClick(Vod item);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterQuickBinding binding;

        ViewHolder(@NonNull AdapterQuickBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
