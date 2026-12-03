package com.fongmi.android.tv.ui.fragment;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.leanback.widget.VerticalGridView;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.Product;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Cache;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.MediaMeta;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.FragmentCinemaHomeBinding;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.CollectActivity;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.activity.SettingActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.adapter.BaseDiffCallback;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.base.CupoPageFragment;
import com.fongmi.android.tv.ui.custom.CustomRowPresenter;
import com.fongmi.android.tv.ui.custom.CustomSelector;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.ui.presenter.HeaderPresenter;
import com.fongmi.android.tv.ui.presenter.HistoryPresenter;
import com.fongmi.android.tv.ui.presenter.ProgressPresenter;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.Clock;
import com.fongmi.android.tv.utils.HomeSnapshotCache;
import com.fongmi.android.tv.utils.MetaScraper;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;
import com.google.common.collect.Lists;

import java.util.ArrayList;
import java.util.List;

public class CinemaHomeFragment extends BaseFragment implements CupoPageFragment, VodPresenter.OnClickListener, HistoryPresenter.OnClickListener {

    private static final String SCRAPE_TAG = "cinema_home_hero";
    private static final long HERO_DEBOUNCE_MS = 220L;
    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.5f);

    private FragmentCinemaHomeBinding mBinding;
    private ArrayObjectAdapter mHistoryAdapter;
    private ArrayObjectAdapter mAdapter;
    private HistoryPresenter mPresenter;
    private SiteViewModel mViewModel;
    private Result mResult = Result.empty();
    private Clock mClock;

    private final Handler mHeroHandler = new Handler(Looper.getMainLooper());
    private Runnable mPendingHeroRunnable;
    private Vod mHeroVod;
    private History mHeroHistory;
    private boolean mHeroCollapsed;
    private boolean mHasSnapshotData;
    private boolean mSilentRefreshing;
    private boolean mPendingSilentRefresh;
    private HomeSnapshotCache.Snapshot mPendingSnapshot;
    private String mSnapshotSiteKey = "";
    private boolean mSnapshotSiteIndex;
    private View mLastFocusedView;

    private Site getHome() {
        return VodConfig.get().getHome();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentCinemaHomeBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        mClock = Clock.create(mBinding.clock);
        mBinding.heroBackdropView.setCompactMode(false);
        setRecyclerView();
        setViewModel();
        setAdapter();
        if (mPendingSnapshot != null) {
            renderSnapshotNow(mPendingSnapshot);
            if (mPendingSilentRefresh) {
                mPendingSilentRefresh = false;
                refreshHome(true);
            }
        } else if (VodConfig.hasSavedUrl()) {
            mBinding.progressLayout.showProgress();
            showLoadingHero();
        } else {
            showWelcomeHero();
            mBinding.progressLayout.showContent();
        }
    }

    @Override
    protected void initEvent() {
        Runnable ensureExpanded = () -> {
            setHeroCollapsed(false);
            if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
        };
        FocusAnimator.bindButton(mBinding.btnHeroPlay, ensureExpanded);
        FocusAnimator.bindButton(mBinding.btnHeroDetail, ensureExpanded);
        mBinding.btnHeroPlay.setOnClickListener(v -> onHeroPlay());
        mBinding.btnHeroDetail.setOnClickListener(v -> onHeroDetail());

        mBinding.recycler.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
                int firstContent = getFirstFocusableRowPosition();
                setHeroCollapsed(position > firstContent && firstContent >= 0);
                if (mPresenter != null && mPresenter.isDelete()) {
                    parent.post(() -> {
                        if (isAdded() && mPresenter != null && mPresenter.isDelete()) setHistoryDelete(false);
                    });
                }
            }
        });
    }

    @SuppressLint("RestrictedApi")
    private void setRecyclerView() {
        CustomSelector selector = new CustomSelector();
        selector.addPresenter(Integer.class, new HeaderPresenter());
        selector.addPresenter(String.class, new ProgressPresenter());
        selector.addPresenter(Vod.class, new VodPresenter(this, Style.list()));
        selector.addPresenter(ListRow.class, new CustomRowPresenter(16, FocusHighlight.ZOOM_FACTOR_NONE, HorizontalGridView.FOCUS_SCROLL_ITEM), VodPresenter.class);
        selector.addPresenter(ListRow.class, new CustomRowPresenter(16, FocusHighlight.ZOOM_FACTOR_NONE, HorizontalGridView.FOCUS_SCROLL_ALIGNED), HistoryPresenter.class);
        mBinding.recycler.setAdapter(new ItemBridgeAdapter(mAdapter = new ArrayObjectAdapter(selector)));
        mBinding.recycler.setVerticalSpacing(ResUtil.dp2px(12));
        mBinding.recycler.setItemViewCacheSize(3);
        mBinding.recycler.setItemAnimator(null);
        mBinding.recycler.setItemAlignmentOffset(0);
        mBinding.recycler.setItemAlignmentOffsetPercent(0f);
        mBinding.recycler.setWindowAlignment(VerticalGridView.WINDOW_ALIGN_LOW_EDGE);
        mBinding.recycler.setWindowAlignmentOffset(ResUtil.dp2px(278));
        mBinding.recycler.setWindowAlignmentOffsetPercent(VerticalGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(getViewLifecycleOwner(), result -> {
            boolean wasSilent = mSilentRefreshing;
            mSilentRefreshing = false;
            setBackgroundSyncing(false);
            mAdapter.remove("progress");

            Result incoming = result == null ? Result.empty() : result;
            boolean hasFreshData = !incoming.getList().isEmpty() || !incoming.getTypes().isEmpty();

            if (wasSilent && !hasFreshData && mHasSnapshotData) {
                return;
            }

            if (hasFreshData) {
                String cfgUrl = VodConfig.getUrl();
                Site homeSite = getHome();
                if (!TextUtils.isEmpty(cfgUrl)) {
                    HomeSnapshotCache.saveAsync(cfgUrl, homeSite.getKey(), homeSite.getName(), homeSite.isIndex(), incoming);
                }
            }

            boolean unchanged = wasSilent && mHasSnapshotData && isSameVodList(mResult.getList(), incoming.getList());
            mResult = incoming;
            mHasSnapshotData = false;
            mSnapshotSiteKey = "";
            mSnapshotSiteIndex = false;
            Cache.clear().put(mResult);
            if (getActivity() instanceof HomeActivity host) {
                host.onHomeResultUpdated(mResult);
            }

            if (unchanged) {
                return;
            }

            View currentFocused = getActivity() != null ? getActivity().getCurrentFocus() : null;
            boolean focusInRecycler = wasSilent && isDescendantOf(currentFocused, mBinding.recycler);
            int savedRow = focusInRecycler ? mBinding.recycler.getSelectedPosition() : -1;
            HorizontalGridView savedRowGrid = focusInRecycler ? findParentHorizontalGrid(currentFocused) : null;
            int savedCol = savedRowGrid != null ? savedRowGrid.getSelectedPosition() : -1;

            replaceRecommendRows(mResult);
            mBinding.progressLayout.showContent();
            if (mResult.getList().isEmpty()) {
                setHeroCollapsed(false);
                if (mHistoryAdapter == null || mHistoryAdapter.size() == 0) {
                    if (VodConfig.hasSavedUrl()) showConfiguredEmptyHero();
                    else showWelcomeHero();
                } else {
                    seedInitialHero();
                }
                if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
                    mBinding.btnHeroPlay.requestFocus();
                }
            } else {
                if (!wasSilent || (mHeroVod == null && mHeroHistory == null)) {
                    seedInitialHero();
                }
                if (focusInRecycler && savedRow >= 0 && mAdapter.size() > 0) {
                    int targetRow = Math.min(savedRow, mAdapter.size() - 1);
                    final int targetCol = savedCol;
                    mBinding.recycler.setSelectedPosition(targetRow);
                    mBinding.recycler.post(() -> {
                        if (!isAdded() || mBinding == null) return;
                        RecyclerView.ViewHolder vh = mBinding.recycler.findViewHolderForAdapterPosition(targetRow);
                        if (vh != null && targetCol >= 0) {
                            HorizontalGridView hg = findFirstHorizontalGrid(vh.itemView);
                            if (hg != null && hg.getAdapter() != null && hg.getAdapter().getItemCount() > 0) {
                                hg.setSelectedPosition(Math.min(targetCol, hg.getAdapter().getItemCount() - 1));
                                if (hg.requestFocus()) return;
                            }
                        }
                        if (!mBinding.recycler.requestFocus()) {
                            setHeroCollapsed(false);
                            mBinding.btnHeroPlay.requestFocus();
                        }
                    });
                } else if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
                    setHeroCollapsed(false);
                    mBinding.btnHeroPlay.requestFocus();
                }
            }
        });
    }

    private void setAdapter() {
        mHistoryAdapter = new ArrayObjectAdapter(mPresenter = new HistoryPresenter(this));
        mAdapter.add(R.string.home_recommend);
    }

    public Result getHomeResult() {
        return mResult;
    }

    public void applySnapshot(@NonNull HomeSnapshotCache.Snapshot snapshot) {
        if (snapshot.result == null) return;
        mPendingSnapshot = snapshot;
        mHasSnapshotData = true;
        mSnapshotSiteKey = snapshot.siteKey == null ? "" : snapshot.siteKey;
        mSnapshotSiteIndex = snapshot.siteIndex;
        if (mBinding == null || mAdapter == null) return;
        renderSnapshotNow(snapshot);
    }

    private void renderSnapshotNow(@NonNull HomeSnapshotCache.Snapshot snapshot) {
        mPendingSnapshot = null;
        mHasSnapshotData = true;
        mSnapshotSiteKey = snapshot.siteKey == null ? "" : snapshot.siteKey;
        mSnapshotSiteIndex = snapshot.siteIndex;
        mResult = snapshot.result;
        Cache.clear().put(mResult);
        refreshHistory(false);
        replaceRecommendRows(mResult);
        mBinding.progressLayout.showContent();
        setBackgroundSyncing(true);
        seedInitialHero();
        if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
            mBinding.btnHeroPlay.requestFocus();
        }
    }

    public void showLoadingState() {
        mPendingSnapshot = null;
        mPendingSilentRefresh = false;
        mHasSnapshotData = false;
        if (mBinding == null) return;
        showLoadingHero();
        mBinding.progressLayout.showProgress();
    }

    public void showUnconfiguredState() {
        mPendingSnapshot = null;
        mPendingSilentRefresh = false;
        mHasSnapshotData = false;
        if (mBinding == null) return;
        showWelcomeHero();
        mBinding.progressLayout.showContent();
        if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
            mBinding.btnHeroPlay.requestFocus();
        }
    }

    public void onConfigLoadError(String msg) {
        if (mBinding == null) return;
        setBackgroundSyncing(false);
        if (mHasSnapshotData || !mResult.getList().isEmpty()) return;
        if (VodConfig.hasSavedUrl()) {
            mHeroVod = null;
            mHeroHistory = null;
            mBinding.heroBackdropView.showWelcome(
                    "CupO 私人影院",
                    "片源连接受阻",
                    TextUtils.isEmpty(msg) ? "无法连接已配置的点播接口，请按确认键重试或前往设置检查地址。" : msg
            );
            mBinding.btnHeroPlay.setVisibility(View.VISIBLE);
            mBinding.btnHeroDetail.setVisibility(View.VISIBLE);
            mBinding.btnHeroPlay.setText("↻  重新加载");
            mBinding.btnHeroDetail.setText("检查接口");
            mBinding.progressLayout.showContent();
        } else {
            showUnconfiguredState();
        }
    }

    public void setBackgroundSyncing(boolean syncing) {
        if (mBinding == null) return;
        mBinding.syncIndicator.setVisibility(syncing ? View.VISIBLE : View.GONE);
    }

    public void showContentReady() {
        if (mBinding == null) return;
        mBinding.progressLayout.showContent();
        if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
            mBinding.btnHeroPlay.requestFocus();
        }
    }

    public void refreshHome() {
        refreshHome(false);
    }

    public void refreshHome(boolean silent) {
        if (silent && mHasSnapshotData) {
            if (mBinding == null || mViewModel == null) {
                mPendingSilentRefresh = true;
                return;
            }
            mSilentRefreshing = true;
            setBackgroundSyncing(true);
            mViewModel.homeContent();
            return;
        }
        mPendingSnapshot = null;
        mPendingSilentRefresh = false;
        if (mBinding == null || mViewModel == null) return;
        mSilentRefreshing = false;
        mHasSnapshotData = false;
        mSnapshotSiteKey = "";
        mSnapshotSiteIndex = false;
        setBackgroundSyncing(false);
        cancelPendingHero();
        MetaScraper.get().cancel(SCRAPE_TAG);
        mResult = Result.empty();
        mHeroVod = null;
        setHeroCollapsed(false);
        if (VodConfig.hasSavedUrl()) showLoadingHero();
        else showWelcomeHero();
        int index = getRecommendIndex();
        boolean gone = mAdapter.indexOf("progress") == -1;
        boolean hasItem = gone && mAdapter.size() > index;
        if (hasItem) mAdapter.removeItems(index, mAdapter.size() - index);
        if (gone) mAdapter.add("progress");
        if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
            mBinding.btnHeroPlay.requestFocus();
        }
        mViewModel.homeContent();
    }

    public void refreshHistory(boolean renew) {
        if (mBinding == null || mAdapter == null) return;
        cancelPendingHero();
        List<History> items = History.get();
        int headerIdx = mAdapter.indexOf(R.string.home_history);
        boolean exist = headerIdx != -1;
        if (renew) mHistoryAdapter = new ArrayObjectAdapter(mPresenter = new HistoryPresenter(this));
        if (items.isEmpty()) {
            if (exist) mAdapter.removeItems(headerIdx, 2);
            mHistoryAdapter.clear();
            if (mHeroHistory != null) {
                mHeroHistory = null;
                seedInitialHero();
            }
            return;
        }
        if (exist && renew) {
            mAdapter.removeItems(headerIdx, 2);
            exist = false;
        }
        if (!exist) {
            mAdapter.add(0, R.string.home_history);
            mAdapter.add(1, new ListRow(mHistoryAdapter));
        }
        mHistoryAdapter.setItems(items, new BaseDiffCallback<History>());
        if (mHeroHistory != null && !items.contains(mHeroHistory)) mHeroHistory = null;
        seedInitialHero();
    }

    private void replaceRecommendRows(Result result) {
        int index = getRecommendIndex();
        if (index >= 0 && mAdapter.size() > index) {
            mAdapter.removeItems(index, mAdapter.size() - index);
        }
        addVideo(result);
    }

    private boolean isSameVodList(List<Vod> a, List<Vod> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        boolean sameSize = a.size() == b.size()
                || (a.size() == 60 && b.size() >= 60)
                || (b.size() == 60 && a.size() >= 60);
        if (!sameSize) return false;
        int check = Math.min(24, Math.min(a.size(), b.size()));
        for (int i = 0; i < check; i++) {
            if (!TextUtils.equals(a.get(i).getId(), b.get(i).getId())
                    || !TextUtils.equals(a.get(i).getName(), b.get(i).getName())) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private HorizontalGridView findFirstHorizontalGrid(View root) {
        if (root instanceof HorizontalGridView hg) return hg;
        if (root instanceof ViewGroup vg) {
            for (int i = 0; i < vg.getChildCount(); i++) {
                HorizontalGridView found = findFirstHorizontalGrid(vg.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void addVideo(Result result) {
        Style style = result.getStyle(getHome().getStyle());
        if (style.isList()) mAdapter.addAll(mAdapter.size(), result.getList());
        else addGrid(result.getList(), style);
    }

    private void addGrid(List<Vod> items, Style style) {
        List<ListRow> rows = new ArrayList<>();
        VodPresenter presenter = new VodPresenter(this, style);
        for (List<Vod> part : Lists.partition(items, Product.getColumn(style))) {
            ArrayObjectAdapter adapter = new ArrayObjectAdapter(presenter);
            adapter.addAll(0, part);
            rows.add(new ListRow(adapter));
        }
        mAdapter.addAll(mAdapter.size(), rows);
    }

    private void setHeroCollapsed(boolean collapsed) {
        if (mBinding == null || mHeroCollapsed == collapsed) return;
        mHeroCollapsed = collapsed;
        int focusability = collapsed ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS;
        mBinding.heroActions.setDescendantFocusability(focusability);
        mBinding.recycler.setWindowAlignmentOffset(ResUtil.dp2px(collapsed ? 36 : 278));
        float shiftY = collapsed ? -ResUtil.dp2px(44) : 0f;
        float alpha = collapsed ? 0f : 1f;
        mBinding.heroActions.animate().cancel();
        mBinding.heroActions.animate().translationY(shiftY).alpha(alpha).setDuration(180).setInterpolator(DECEL).start();
        mBinding.heroBackdropView.getMetaContainer().animate().cancel();
        mBinding.heroBackdropView.getMetaContainer().animate().translationY(shiftY).alpha(alpha).setDuration(180).setInterpolator(DECEL).start();
        mBinding.heroBackdropView.getModeBPosterContainer().animate().cancel();
        mBinding.heroBackdropView.getModeBPosterContainer().animate().alpha(alpha).setDuration(180).setInterpolator(DECEL).start();
        mBinding.heroBackdropView.animate().cancel();
        mBinding.heroBackdropView.animate().alpha(collapsed ? 0.20f : 1f).setDuration(240).setInterpolator(DECEL).start();
    }

    private void showLoadingHero() {
        mHeroVod = null;
        mHeroHistory = null;
        mBinding.heroBackdropView.showWelcome(
                "CupO 私人影院",
                "正在加载片源...",
                "正在连接点播接口并拉取最新影院片单，请稍候。"
        );
        mBinding.btnHeroPlay.setVisibility(View.VISIBLE);
        mBinding.btnHeroDetail.setVisibility(View.VISIBLE);
        mBinding.btnHeroPlay.setText("正在加载...");
        mBinding.btnHeroDetail.setText("浏览片库");
    }

    private void showConfiguredEmptyHero() {
        mHeroVod = null;
        mHeroHistory = null;
        mBinding.heroBackdropView.showWelcome(
                "CupO 私人影院",
                getString(R.string.app_name),
                "当前站源暂无推荐片单，请按确认键重新加载或前往片库浏览。"
        );
        mBinding.btnHeroPlay.setVisibility(View.VISIBLE);
        mBinding.btnHeroDetail.setVisibility(View.VISIBLE);
        mBinding.btnHeroPlay.setText("↻  重新加载");
        mBinding.btnHeroDetail.setText("浏览片库");
    }

    private void showWelcomeHero() {
        mHeroVod = null;
        mHeroHistory = null;
        mBinding.heroBackdropView.showWelcome(
                "CupO 私人影院",
                getString(R.string.app_name),
                "尚未配置点播接口，请按确认键前往设置配置点播地址。"
        );
        mBinding.btnHeroPlay.setVisibility(View.VISIBLE);
        mBinding.btnHeroDetail.setVisibility(View.VISIBLE);
        mBinding.btnHeroPlay.setText("⚙  配置接口");
        mBinding.btnHeroDetail.setText("浏览片库");
    }

    private void seedInitialHero() {
        if (mBinding == null) return;
        if (mHeroVod != null || mHeroHistory != null) return;
        if (mHistoryAdapter != null && mHistoryAdapter.size() > 0) {
            applyHeroFromHistory((History) mHistoryAdapter.get(0));
            return;
        }
        if (mResult != null && !mResult.getList().isEmpty()) {
            applyHeroFromVod(mResult.getList().get(0));
            return;
        }
        if (VodConfig.hasSavedUrl()) showLoadingHero();
        else showWelcomeHero();
    }

    private void cancelPendingHero() {
        if (mPendingHeroRunnable != null) {
            mHeroHandler.removeCallbacks(mPendingHeroRunnable);
            mPendingHeroRunnable = null;
        }
    }

    private void scheduleHeroUpdate(Vod vod) {
        if (vod == null) return;
        cancelPendingHero();
        mPendingHeroRunnable = () -> applyHeroFromVod(vod);
        mHeroHandler.postDelayed(mPendingHeroRunnable, HERO_DEBOUNCE_MS);
    }

    private void scheduleHeroUpdate(History history) {
        if (history == null) return;
        cancelPendingHero();
        mPendingHeroRunnable = () -> applyHeroFromHistory(history);
        mHeroHandler.postDelayed(mPendingHeroRunnable, HERO_DEBOUNCE_MS);
    }

    private void applyHeroFromVod(Vod item) {
        if (!isAdded() || mBinding == null || item == null) return;
        mHeroVod = item;
        mHeroHistory = null;
        String fallbackDesc = !TextUtils.isEmpty(item.getContent()) ? item.getContent() : buildVodSummary(item);
        mBinding.heroBackdropView.bind("CupO 热门推荐", item.getName(), item.getPic(), item.getRemarks(), item.getYear(), fallbackDesc, null);
        mBinding.btnHeroPlay.setText("▶  立即播放");
        mBinding.btnHeroDetail.setText("更多详情");

        final String targetId = item.getId();
        MetaScraper.get().fetch(SCRAPE_TAG, item.getName(), item.getYear(), (MediaMeta meta) -> {
            if (!isAdded() || mBinding == null || mHeroVod == null || !TextUtils.equals(targetId, mHeroVod.getId())) return;
            if (meta != null) {
                mBinding.heroBackdropView.bind("CupO 热门推荐", item.getName(), item.getPic(), item.getRemarks(), item.getYear(), fallbackDesc, meta);
            }
        });
    }

    private void applyHeroFromHistory(History item) {
        if (!isAdded() || mBinding == null || item == null) return;
        mHeroHistory = item;
        mHeroVod = null;
        String cleanEp = TitleCleaner.cleanRemarks(item.getVodRemarks());
        String sub = TextUtils.isEmpty(cleanEp) ? "上次观看记录，按确认键无缝续播。" : ("上次观看到 " + cleanEp + "，按确认键继续播放。");
        mBinding.heroBackdropView.bind("继续观看", item.getVodName(), item.getVodPic(), cleanEp, "", sub, null);
        mBinding.btnHeroPlay.setText("▶  继续播放");
        mBinding.btnHeroDetail.setText("跨站搜片");

        final String targetKey = item.getKey();
        MetaScraper.get().fetch(SCRAPE_TAG, item.getVodName(), "", (MediaMeta meta) -> {
            if (!isAdded() || mBinding == null || mHeroHistory == null || !TextUtils.equals(targetKey, mHeroHistory.getKey())) return;
            if (meta != null) {
                mBinding.heroBackdropView.bind("继续观看", item.getVodName(), item.getVodPic(), cleanEp, "", sub, meta);
            }
        });
    }

    private String buildVodSummary(Vod item) {
        List<String> parts = new ArrayList<>();
        if (!TextUtils.isEmpty(item.getTypeName())) parts.add(item.getTypeName());
        if (!TextUtils.isEmpty(item.getArea())) parts.add(item.getArea());
        String r = TitleCleaner.cleanRemarks(item.getRemarks());
        if (!TextUtils.isEmpty(r) && !TitleCleaner.isPureRatingRemark(r)) parts.add(r);
        return parts.isEmpty() ? "按确认键进入影院详情页选集或立即播放。" : TextUtils.join(" · ", parts);
    }

    private void onHeroPlay() {
        if (mHeroHistory != null) {
            onItemClick(mHeroHistory);
        } else if (mHeroVod != null) {
            onItemClick(mHeroVod);
        } else if (VodConfig.hasSavedUrl()) {
            if (getActivity() instanceof HomeActivity host) host.reloadAllConfigs();
            else refreshHome(false);
        } else if (getActivity() instanceof HomeActivity host) {
            host.openSetting();
        } else {
            SettingActivity.start(requireActivity());
        }
    }

    private void onHeroDetail() {
        if (mHeroHistory != null) {
            openCrossSearch(mHeroHistory.getVodName());
        } else if (mHeroVod != null) {
            openCrossSearch(mHeroVod.getName());
        } else if (VodConfig.hasSavedUrl() && mResult.getList().isEmpty() && VodConfig.get().getSites().isEmpty()) {
            if (getActivity() instanceof HomeActivity host) host.openSetting();
        } else if (getActivity() instanceof HomeActivity host) {
            host.switchToBrowse();
        }
    }

    private void openCrossSearch(String keyword) {
        if (getActivity() instanceof HomeActivity host) host.openSearch(keyword);
        else CollectActivity.start(requireActivity(), keyword);
    }

    private void setHistoryDelete(boolean delete) {
        if (mPresenter == null) return;
        mPresenter.setDelete(delete);
        mHistoryAdapter.notifyArrayItemRangeChanged(0, mHistoryAdapter.size());
    }

    private void clearHistory() {
        cancelPendingHero();
        int headerIdx = mAdapter.indexOf(R.string.home_history);
        if (headerIdx != -1) mAdapter.removeItems(headerIdx, 2);
        History.delete(VodConfig.getCid());
        mPresenter.setDelete(false);
        mHistoryAdapter.clear();
        mHeroHistory = null;
        setHeroCollapsed(false);
        seedInitialHero();
        if (getActivity() != null && getActivity().getCurrentFocus() == null) mBinding.btnHeroPlay.requestFocus();
    }

    private int getRecommendIndex() {
        return mAdapter.indexOf(R.string.home_recommend) + 1;
    }

    private int getFirstFocusableRowPosition() {
        if (mAdapter == null) return -1;
        for (int i = 0; i < mAdapter.size(); i++) {
            Object obj = mAdapter.get(i);
            if (obj instanceof ListRow || obj instanceof Vod) return i;
        }
        return -1;
    }

    public boolean handleVerticalKey(boolean isDown) {
        if (mBinding == null || getActivity() == null) return false;
        View focused = getActivity().getCurrentFocus();
        if (isDown) {
            if (focused == mBinding.btnHeroPlay || focused == mBinding.btnHeroDetail) {
                int firstRow = getFirstFocusableRowPosition();
                if (firstRow >= 0) {
                    mBinding.recycler.setSelectedPosition(firstRow);
                    return mBinding.recycler.requestFocus();
                }
                return true;
            }
        } else {
            if (isDescendantOf(focused, mBinding.recycler)) {
                int firstRow = getFirstFocusableRowPosition();
                if (firstRow >= 0 && mBinding.recycler.getSelectedPosition() <= firstRow) {
                    setHeroCollapsed(false);
                    return mBinding.btnHeroPlay.requestFocus();
                }
            }
        }
        return false;
    }

    private boolean isDescendantOf(View child, View parent) {
        if (child == null || parent == null) return false;
        ViewParent p = child.getParent();
        while (p != null) {
            if (p == parent) return true;
            p = p.getParent();
        }
        return false;
    }

    @Override
    public boolean requestContentFocus() {
        if (mBinding == null) return false;
        if (mLastFocusedView != null && mLastFocusedView.isAttachedToWindow() && mLastFocusedView.isFocusable()) {
            if (mLastFocusedView.requestFocus()) return true;
        }
        setHeroCollapsed(false);
        mBinding.recycler.setSelectedPosition(0);
        return mBinding.btnHeroPlay.requestFocus();
    }

    @Override
    public boolean canEnterNavRail() {
        if (mBinding == null || getActivity() == null) return true;
        View focused = getActivity().getCurrentFocus();
        if (focused == null || focused == mBinding.btnHeroPlay) return true;
        if (focused == mBinding.btnHeroDetail) return false;
        if (isDescendantOf(focused, mBinding.recycler)) {
            HorizontalGridView rowGrid = findParentHorizontalGrid(focused);
            if (rowGrid != null) {
                return rowGrid.getSelectedPosition() <= 0;
            }
            return true;
        }
        return false;
    }

    @Nullable
    private HorizontalGridView findParentHorizontalGrid(View view) {
        ViewParent p = view.getParent();
        while (p != null && p != mBinding.recycler) {
            if (p instanceof HorizontalGridView hg) return hg;
            p = p.getParent();
        }
        return null;
    }

    @Override
    public boolean onBackPressed() {
        if (mBinding == null) return false;
        if (mBinding.progressLayout.isProgress()) {
            showContentReady();
            return true;
        }
        if (mPresenter != null && mPresenter.isDelete()) {
            setHistoryDelete(false);
            return true;
        }
        View focused = getActivity() != null ? getActivity().getCurrentFocus() : null;
        if (isDescendantOf(focused, mBinding.recycler) && mBinding.recycler.getSelectedPosition() > getFirstFocusableRowPosition()) {
            setHeroCollapsed(false);
            mBinding.recycler.setSelectedPosition(0);
            mBinding.btnHeroPlay.requestFocus();
            return true;
        }
        return false;
    }

    @Override
    public void onSiteChanged() {
        refreshHome();
    }

    @Override
    public void onItemClick(Vod item) {
        Site home = getHome();
        if (home.isEmpty()) {
            if (mSnapshotSiteIndex) openCrossSearch(item.getName());
            else Notify.show("正在完成片源连接，请稍候...");
            return;
        }
        if (item.isAction()) mViewModel.action(home.getKey(), item.getAction());
        else if (home.isIndex()) openCrossSearch(item.getName());
        else VideoActivity.start(requireActivity(), home.getKey(), item.getId(), item.getName(), item.getPic());
    }

    @Override
    public boolean onLongClick(Vod item) {
        if (item.isAction()) return false;
        openCrossSearch(item.getName());
        return true;
    }

    @Override
    public void onItemFocus(Vod item) {
        if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
        scheduleHeroUpdate(item);
    }

    @Override
    public void onItemClick(History item) {
        VideoActivity.start(requireActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
    }

    @Override
    public void onItemDelete(History item) {
        cancelPendingHero();
        mHistoryAdapter.remove(item.delete());
        if (item.equals(mHeroHistory)) mHeroHistory = null;
        if (mHistoryAdapter.size() == 0) {
            int headerIdx = mAdapter.indexOf(R.string.home_history);
            if (headerIdx != -1) mAdapter.removeItems(headerIdx, 2);
            mPresenter.setDelete(false);
            setHeroCollapsed(false);
        }
        seedInitialHero();
        if (getActivity() != null && getActivity().getCurrentFocus() == null) mBinding.btnHeroPlay.requestFocus();
    }

    @Override
    public boolean onLongClick() {
        if (mPresenter.isDelete()) clearHistory();
        else setHistoryDelete(true);
        return true;
    }

    @Override
    public void onItemFocus(History item) {
        if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
        scheduleHeroUpdate(item);
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (mBinding == null) return;
        if (hidden) {
            cancelPendingHero();
            MetaScraper.get().cancel(SCRAPE_TAG);
            mBinding.heroBackdropView.clear();
            if (mClock != null) mClock.stop();
        } else {
            if (mClock != null) mClock.start();
            if (mHeroHistory != null) applyHeroFromHistory(mHeroHistory);
            else if (mHeroVod != null) applyHeroFromVod(mHeroVod);
            else seedInitialHero();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!isHidden() && mClock != null) mClock.start();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (mClock != null) mClock.stop();
    }

    @Override
    public void onDestroyView() {
        cancelPendingHero();
        MetaScraper.get().cancel(SCRAPE_TAG);
        mHeroHandler.removeCallbacksAndMessages(null);
        if (mClock != null) mClock.release();
        if (mBinding != null) mBinding.heroBackdropView.clear();
        mLastFocusedView = null;
        super.onDestroyView();
    }
}
