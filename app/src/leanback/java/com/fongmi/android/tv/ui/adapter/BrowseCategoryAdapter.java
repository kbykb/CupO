package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.databinding.AdapterBrowseCategoryBinding;
import com.fongmi.android.tv.ui.custom.FocusAnimator;

import java.util.ArrayList;
import java.util.List;

public class BrowseCategoryAdapter extends RecyclerView.Adapter<BrowseCategoryAdapter.ViewHolder> {

    public interface Listener {
        void onCategorySelected(Class item, int position);

        void onCategoryFocused(Class item, int position);
    }

    private final Listener listener;
    private final List<Class> items = new ArrayList<>();
    private int selectedPos = 0;

    public BrowseCategoryAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<Class> list) {
        items.clear();
        if (list != null) items.addAll(list);
        selectedPos = 0;
        notifyDataSetChanged();
    }

    public void setSelectedPosition(int position) {
        if (position < 0 || position >= items.size() || position == selectedPos) return;
        int old = selectedPos;
        selectedPos = position;
        notifyItemChanged(old);
        notifyItemChanged(selectedPos);
    }

    public int getSelectedPosition() {
        return selectedPos;
    }

    public Class getItem(int position) {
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
        return new ViewHolder(AdapterBrowseCategoryBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Class item = items.get(position);
        holder.binding.text.setText(item.getTypeName());
        holder.binding.text.setActivated(position == selectedPos);
        holder.binding.text.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                setSelectedPosition(pos);
                listener.onCategorySelected(items.get(pos), pos);
            }
        });
        FocusAnimator.bindButton(holder.binding.text, () -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                listener.onCategoryFocused(items.get(pos), pos);
            }
        });
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        FocusAnimator.reset(holder.binding.text, null);
        super.onViewRecycled(holder);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final AdapterBrowseCategoryBinding binding;

        ViewHolder(@NonNull AdapterBrowseCategoryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
