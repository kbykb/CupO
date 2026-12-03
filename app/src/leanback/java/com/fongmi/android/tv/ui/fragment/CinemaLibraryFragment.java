package com.fongmi.android.tv.ui.fragment;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.databinding.AdapterHistoryBinding;
import com.fongmi.android.tv.databinding.AdapterLibraryKeepBinding;
import com.fongmi.android.tv.databinding.FragmentCinemaLibraryBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.ui.activity.CollectActivity;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.base.CupoPageFragment;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class CinemaLibraryFragment extends BaseFragment implements CupoPageFragment {

    private static final int MODE_HISTORY = 0;
    private static final int MODE_KEEP = 1;
    private static final int HISTORY_COLUMNS = 4;
    private static final int KEEP_COLUMNS = 6;

    private FragmentCinemaLibraryBinding mBinding;
    private LibraryHistoryAdapter mHistoryAdapter;
    private LibraryKeepAdapter mKeepAdapter;
    private int mMode = MODE_HISTORY;
    private boolean mDeleteMode;
    private View mLastFocusedView;

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentCinemaLibraryBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setupGrids();
        selectMode(MODE_HISTORY);
    }

    @Override
    protected void initEvent() {
        FocusAnimator.bindButton(mBinding.btnManage);
        FocusAnimator.bindButton(mBinding.btnClearAll);
        mBinding.tabHistory.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                mLastFocusedView = v;
                if (mMode != MODE_HISTORY) {
                    v.post(() -> {
                        if (isAdded() && mBinding != null && mMode != MODE_HISTORY) selectMode(MODE_HISTORY);
                    });
                }
            }
        });
        mBinding.tabKeep.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                mLastFocusedView = v;
                if (mMode != MODE_KEEP) {
                    v.post(() -> {
                        if (isAdded() && mBinding != null && mMode != MODE_KEEP) selectMode(MODE_KEEP);
                    });
                }
            }
        });
        mBinding.tabHistory.setOnClickListener(v -> {
            if (mMode != MODE_HISTORY) selectMode(MODE_HISTORY);
            else if (mHistoryAdapter.getItemCount() > 0) mBinding.historyGrid.requestFocus();
        });
        mBinding.tabKeep.setOnClickListener(v -> {
            if (mMode != MODE_KEEP) selectMode(MODE_KEEP);
            else if (mKeepAdapter.getItemCount() > 0) mBinding.keepGrid.requestFocus();
        });
        mBinding.btnManage.setOnClickListener(v -> toggleDeleteMode(!mDeleteMode));
        mBinding.btnClearAll.setOnClickListener(v -> confirmClearHistory());
    }

    private void setupGrids() {
        mHistoryAdapter = new LibraryHistoryAdapter();
        mBinding.historyGrid.setNumColumns(HISTORY_COLUMNS);
        mBinding.historyGrid.setHorizontalSpacing(ResUtil.dp2px(16));
        mBinding.historyGrid.setVerticalSpacing(ResUtil.dp2px(18));
        mBinding.historyGrid.setItemViewCacheSize(3);
        mBinding.historyGrid.setItemAnimator(null);
        mBinding.historyGrid.setAdapter(mHistoryAdapter);

        mKeepAdapter = new LibraryKeepAdapter();
        mBinding.keepGrid.setNumColumns(KEEP_COLUMNS);
        mBinding.keepGrid.setHorizontalSpacing(ResUtil.dp2px(14));
        mBinding.keepGrid.setVerticalSpacing(ResUtil.dp2px(18));
        mBinding.keepGrid.setItemViewCacheSize(3);
        mBinding.keepGrid.setItemAnimator(null);
        mBinding.keepGrid.setAdapter(mKeepAdapter);
    }

    private void selectMode(int mode) {
        mMode = mode;
        mDeleteMode = false;
        mBinding.tabHistory.setActivated(mode == MODE_HISTORY);
        mBinding.tabKeep.setActivated(mode == MODE_KEEP);
        mBinding.historyGrid.setVisibility(mode == MODE_HISTORY ? View.VISIBLE : View.GONE);
        mBinding.keepGrid.setVisibility(mode == MODE_KEEP ? View.VISIBLE : View.GONE);
        refreshData();
    }

    public void refreshData() {
        if (mBinding == null) return;
        List<History> histories = History.get();
        List<Keep> keeps = Keep.getVod();
        mHistoryAdapter.setItems(histories, mDeleteMode);
        mKeepAdapter.setItems(keeps, mDeleteMode);
        updateChrome(histories.size(), keeps.size());
    }

    private void updateChrome(int historyCount, int keepCount) {
        int activeCount = mMode == MODE_HISTORY ? historyCount : keepCount;
        if (activeCount == 0 && mDeleteMode) {
            mDeleteMode = false;
            mHistoryAdapter.setDelete(false);
            mKeepAdapter.setDelete(false);
        }
        boolean hasItems = activeCount > 0;
        mBinding.btnManage.setVisibility(hasItems ? View.VISIBLE : View.GONE);
        mBinding.btnManage.setText(mDeleteMode ? "完成管理" : (mMode == MODE_HISTORY ? "管理删除" : "取消收藏"));
        mBinding.btnClearAll.setVisibility(mMode == MODE_HISTORY && hasItems ? View.VISIBLE : View.GONE);

        if (mMode == MODE_HISTORY) {
            mBinding.countText.setText(hasItems ? ("共 " + historyCount + " 部观看记录 · 长按卡片可快捷删除") : "暂无观看记录");
            mBinding.emptyTitle.setText("暂无最近观看记录");
            mBinding.emptySub.setText("播放过的影片会自动同步到这里，方便下次一键续播");
        } else {
            mBinding.countText.setText(hasItems ? ("共收藏 " + keepCount + " 部影片 · 支持跨仓定位与长按管理") : "暂无收藏影片");
            mBinding.emptyTitle.setText("片单里还没有收藏的影片");
            mBinding.emptySub.setText("在影片详情页点击「收藏」，即可加入你的私人影院片单");
        }
        mBinding.emptyState.setVisibility(hasItems ? View.GONE : View.VISIBLE);
    }

    private void toggleDeleteMode(boolean enable) {
        mDeleteMode = enable;
        mHistoryAdapter.setDelete(enable);
        mKeepAdapter.setDelete(enable);
        updateChrome(mHistoryAdapter.getItemCount(), mKeepAdapter.getItemCount());
    }

    private void confirmClearHistory() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("清空观看记录")
                .setMessage("确定要清空当前仓库下的全部最近观看记录吗？")
                .setPositiveButton("确定清空", (d, w) -> {
                    History.delete(VodConfig.getCid());
                    mDeleteMode = false;
                    RefreshEvent.history();
                    refreshData();
                    Notify.show("已清空观看记录");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void onHistoryClick(History item) {
        if (mDeleteMode) {
            item.delete();
            RefreshEvent.history();
            refreshData();
            return;
        }
        VideoActivity.start(requireActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
    }

    private void onKeepClick(Keep item) {
        if (mDeleteMode) {
            item.delete();
            RefreshEvent.keep();
            refreshData();
            return;
        }
        Config config = Config.find(item.getCid());
        if (config == null) {
            if (getActivity() instanceof HomeActivity home) home.openSearch(item.getVodName());
            else CollectActivity.start(requireActivity(), item.getVodName());
        } else if (item.getCid() != VodConfig.getCid()) {
            VodConfig.load(config, new Callback() {
                @Override
                public void success() {
                    if (isAdded()) {
                        VideoActivity.start(requireActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
                    }
                }

                @Override
                public void error(String msg) {
                    Notify.show(msg);
                }
            });
        } else {
            VideoActivity.start(requireActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
        }
    }

    private String buildHistorySubtitle(History item) {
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

    private boolean isDescendantOf(View child, View parent) {
        if (child == null || parent == null) return false;
        if (child == parent) return true;
        ViewParent p = child.getParent();
        while (p != null) {
            if (p == parent) return true;
            p = p.getParent();
        }
        return false;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshData();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) refreshData();
    }

    @Override
    public boolean handleVerticalKey(boolean isDown) {
        if (mBinding == null || getActivity() == null) return false;
        View focused = getActivity().getCurrentFocus();
        if (isDown) {
            if (isDescendantOf(focused, mBinding.topBar)) {
                if (mMode == MODE_HISTORY && mHistoryAdapter.getItemCount() > 0) {
                    return mBinding.historyGrid.requestFocus();
                }
                if (mMode == MODE_KEEP && mKeepAdapter.getItemCount() > 0) {
                    return mBinding.keepGrid.requestFocus();
                }
                return true;
            }
        } else {
            if (mMode == MODE_HISTORY && isDescendantOf(focused, mBinding.historyGrid)) {
                int pos = mBinding.historyGrid.getSelectedPosition();
                if (pos >= 0 && pos < HISTORY_COLUMNS) {
                    return mBinding.tabHistory.requestFocus();
                }
            } else if (mMode == MODE_KEEP && isDescendantOf(focused, mBinding.keepGrid)) {
                int pos = mBinding.keepGrid.getSelectedPosition();
                if (pos >= 0 && pos < KEEP_COLUMNS) {
                    return mBinding.tabKeep.requestFocus();
                }
            }
        }
        return false;
    }

    @Override
    public boolean requestContentFocus() {
        if (mBinding == null) return false;
        if (mLastFocusedView != null && mLastFocusedView.isAttachedToWindow() && mLastFocusedView.isFocusable()) {
            if (mLastFocusedView.requestFocus()) return true;
        }
        if (mMode == MODE_HISTORY && mHistoryAdapter.getItemCount() > 0 && mBinding.historyGrid.requestFocus()) return true;
        if (mMode == MODE_KEEP && mKeepAdapter.getItemCount() > 0 && mBinding.keepGrid.requestFocus()) return true;
        return (mMode == MODE_HISTORY ? mBinding.tabHistory : mBinding.tabKeep).requestFocus();
    }

    @Override
    public boolean canEnterNavRail() {
        if (mBinding == null || getActivity() == null) return true;
        View focused = getActivity().getCurrentFocus();
        if (focused == null || focused == mBinding.tabHistory) return true;
        if (mMode == MODE_HISTORY && isDescendantOf(focused, mBinding.historyGrid)) {
            int pos = mBinding.historyGrid.getSelectedPosition();
            return pos <= 0 || (pos % HISTORY_COLUMNS == 0);
        }
        if (mMode == MODE_KEEP && isDescendantOf(focused, mBinding.keepGrid)) {
            int pos = mBinding.keepGrid.getSelectedPosition();
            return pos <= 0 || (pos % KEEP_COLUMNS == 0);
        }
        return false;
    }

    @Override
    public boolean onBackPressed() {
        if (mBinding == null) return false;
        if (mDeleteMode) {
            toggleDeleteMode(false);
            return true;
        }
        View focused = getActivity() != null ? getActivity().getCurrentFocus() : null;
        if (mMode == MODE_HISTORY && isDescendantOf(focused, mBinding.historyGrid)) {
            if (mBinding.historyGrid.getSelectedPosition() >= HISTORY_COLUMNS) {
                mBinding.historyGrid.setSelectedPosition(0);
                return true;
            }
            mBinding.tabHistory.requestFocus();
            return true;
        }
        if (mMode == MODE_KEEP && isDescendantOf(focused, mBinding.keepGrid)) {
            if (mBinding.keepGrid.getSelectedPosition() >= KEEP_COLUMNS) {
                mBinding.keepGrid.setSelectedPosition(0);
                return true;
            }
            mBinding.tabKeep.requestFocus();
            return true;
        }
        return false;
    }

    @Override
    public void onSiteChanged() {
        refreshData();
    }

    @Override
    public void onDestroyView() {
        mLastFocusedView = null;
        super.onDestroyView();
    }

    // ---- History 16:9 Wide Card Adapter ----

    private final class LibraryHistoryAdapter extends RecyclerView.Adapter<LibraryHistoryAdapter.Holder> {
        private final List<History> items = new ArrayList<>();
        private boolean delete;

        void setItems(List<History> list, boolean delete) {
            this.delete = delete;
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        void setDelete(boolean delete) {
            this.delete = delete;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterHistoryBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            History item = items.get(position);
            holder.binding.name.setText(item.getVodName());
            String cleanSite = TitleCleaner.cleanSiteName(item.getSiteName());
            holder.binding.site.setText(cleanSite);
            holder.binding.site.setVisibility(TextUtils.isEmpty(cleanSite) ? View.GONE : item.getSiteVisible());
            holder.binding.delete.setVisibility(delete ? View.VISIBLE : View.GONE);

            String sub = buildHistorySubtitle(item);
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

            holder.binding.getRoot().setOnClickListener(v -> onHistoryClick(item));
            holder.binding.getRoot().setOnLongClickListener(v -> {
                toggleDeleteMode(!mDeleteMode);
                return true;
            });
            FocusAnimator.bindCard(holder.binding.getRoot(), holder.binding.name, () -> {
                if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
            });
            ImgUtil.loadLandscape(item.getVodName(), item.getVodPic(), holder.binding.image);
        }

        @Override
        public void onViewRecycled(@NonNull Holder holder) {
            FocusAnimator.reset(holder.binding.getRoot(), holder.binding.name);
            ImgUtil.clear(holder.binding.image);
            super.onViewRecycled(holder);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final AdapterHistoryBinding binding;

            Holder(AdapterHistoryBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    // ---- Keep 2:3 Poster Wall Adapter ----

    private final class LibraryKeepAdapter extends RecyclerView.Adapter<LibraryKeepAdapter.Holder> {
        private final List<Keep> items = new ArrayList<>();
        private boolean delete;

        void setItems(List<Keep> list, boolean delete) {
            this.delete = delete;
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        void setDelete(boolean delete) {
            this.delete = delete;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterLibraryKeepBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Keep item = items.get(position);
            holder.binding.name.setText(item.getVodName());
            String cleanSite = TitleCleaner.cleanSiteName(item.getSiteName());
            holder.binding.site.setText(cleanSite);
            holder.binding.site.setVisibility(TextUtils.isEmpty(cleanSite) ? View.GONE : View.VISIBLE);
            holder.binding.delete.setVisibility(delete ? View.VISIBLE : View.GONE);
            holder.binding.getRoot().setOnClickListener(v -> onKeepClick(item));
            holder.binding.getRoot().setOnLongClickListener(v -> {
                toggleDeleteMode(!mDeleteMode);
                return true;
            });
            FocusAnimator.bind(holder.binding.getRoot(), holder.binding.name, 1.07f, ResUtil.dp2px(10), () -> {
                if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
            });
            ImgUtil.load(item.getVodName(), item.getVodPic(), holder.binding.image);
        }

        @Override
        public void onViewRecycled(@NonNull Holder holder) {
            FocusAnimator.reset(holder.binding.getRoot(), holder.binding.name);
            ImgUtil.clear(holder.binding.image);
            super.onViewRecycled(holder);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final AdapterLibraryKeepBinding binding;

            Holder(AdapterLibraryKeepBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
