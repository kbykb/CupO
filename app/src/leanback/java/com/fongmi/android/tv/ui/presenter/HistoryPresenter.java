package com.fongmi.android.tv.ui.presenter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.leanback.widget.Presenter;

import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.databinding.AdapterHistoryBinding;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.TitleCleaner;

import java.util.concurrent.TimeUnit;

public class HistoryPresenter extends Presenter {

    private final OnClickListener listener;
    private boolean delete;

    public HistoryPresenter(OnClickListener listener) {
        this.listener = listener;
    }

    public interface OnClickListener {

        void onItemClick(History item);

        void onItemDelete(History item);

        boolean onLongClick();

        default void onItemFocus(History item) {
        }
    }

    public boolean isDelete() {
        return delete;
    }

    public void setDelete(boolean delete) {
        this.delete = delete;
    }

    private void setClickListener(View root, History item) {
        root.setOnLongClickListener(view -> listener.onLongClick());
        root.setOnClickListener(view -> {
            if (isDelete()) listener.onItemDelete(item);
            else listener.onItemClick(item);
        });
    }

    private String buildSubtitle(History item) {
        String ep = TitleCleaner.cleanRemarks(item.getVodRemarks());
        if (item.getVodName() != null && item.getVodName().equals(ep)) ep = "";
        long pos = item.getPosition();
        long dur = item.getDuration();
        String remain = "";
        if (dur > 0 && pos > 0 && dur > pos) {
            long min = TimeUnit.MILLISECONDS.toMinutes(dur - pos);
            remain = min > 0 ? ("剩 " + min + " 分钟") : "即将看完";
        }
        if (!TextUtils.isEmpty(ep) && !TextUtils.isEmpty(remain)) return ep + " · " + remain;
        if (!TextUtils.isEmpty(ep)) return ep;
        if (!TextUtils.isEmpty(remain)) return remain;
        return TitleCleaner.cleanSiteName(item.getSiteName());
    }

    @NonNull
    @Override
    public Presenter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
        return new ViewHolder(AdapterHistoryBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Presenter.ViewHolder viewHolder, Object object) {
        History item = (History) object;
        ViewHolder holder = (ViewHolder) viewHolder;
        setClickListener(holder.view, item);
        holder.binding.name.setText(item.getVodName());
        String cleanSite = TitleCleaner.cleanSiteName(item.getSiteName());
        holder.binding.site.setText(cleanSite);
        holder.binding.site.setVisibility(TextUtils.isEmpty(cleanSite) ? View.GONE : item.getSiteVisible());
        holder.binding.delete.setVisibility(!delete ? View.GONE : View.VISIBLE);

        String sub = buildSubtitle(item);
        holder.binding.remark.setText(sub);
        holder.binding.remark.setVisibility(delete || TextUtils.isEmpty(sub) ? View.GONE : View.VISIBLE);

        long pos = item.getPosition();
        long dur = item.getDuration();
        if (!delete && dur > 0 && pos > 0) {
            int pct = (int) Math.min(100, Math.max(3, (pos * 100L) / dur));
            holder.binding.progress.setProgress(pct);
            holder.binding.progress.setVisibility(View.VISIBLE);
        } else {
            holder.binding.progress.setVisibility(View.GONE);
        }

        FocusAnimator.bindCard(holder.binding.getRoot(), holder.binding.name, () -> listener.onItemFocus(item));
        ImgUtil.loadLandscape(item.getVodName(), item.getVodPic(), holder.binding.image);
    }

    @Override
    public void onUnbindViewHolder(@NonNull Presenter.ViewHolder viewHolder) {
        ViewHolder holder = (ViewHolder) viewHolder;
        FocusAnimator.reset(holder.binding.getRoot(), holder.binding.name);
        ImgUtil.clear(holder.binding.image);
    }

    public static class ViewHolder extends Presenter.ViewHolder {

        private final AdapterHistoryBinding binding;

        public ViewHolder(@NonNull AdapterHistoryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
