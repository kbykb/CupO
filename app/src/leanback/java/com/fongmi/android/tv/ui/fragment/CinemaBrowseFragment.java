package com.fongmi.android.tv.ui.fragment;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.RowPresenter;
import androidx.leanback.widget.VerticalGridView;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Cache;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Filter;
import com.fongmi.android.tv.bean.MediaMeta;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Value;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.FragmentCinemaBrowseBinding;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.CollectActivity;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.adapter.BrowseCategoryAdapter;
import com.fongmi.android.tv.ui.adapter.BrowseVodAdapter;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.base.CupoPageFragment;
import com.fongmi.android.tv.ui.custom.CustomRowPresenter;
import com.fongmi.android.tv.ui.custom.CustomSelector;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.ui.presenter.FilterPresenter;
import com.fongmi.android.tv.utils.MetaScraper;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;

public class CinemaBrowseFragment extends BaseFragment implements CupoPageFragment, BrowseCategoryAdapter.Listener, BrowseVodAdapter.Listener {

    private static final String SCRAPE_TAG = "cinema_browse_preview";
    private static final String KEY_CHANNEL = "__cupo_channel__";
    private static final long PREVIEW_DEBOUNCE_MS = 220L;
    private static final long CATEGORY_DEBOUNCE_MS = 260L;
    private static final long CATEGORY_SETTLE_MS = 900L;
    private static final long FILTER_GUARD_WINDOW_MS = 1200L;
    private static final int GRID_COLUMNS = 6;

    private FragmentCinemaBrowseBinding mBinding;
    private BrowseCategoryAdapter mCategoryAdapter;
    private BrowseVodAdapter mVodAdapter;
    private ArrayObjectAdapter mFilterAdapter;
    private SiteViewModel mViewModel;

    private final Handler mPreviewHandler = new Handler(Looper.getMainLooper());
    private Runnable mPendingPreview;
    private Runnable mPendingCategory;
    private Runnable mSettleCategoryRunnable;
    private final HashMap<String, String> mExtends = new HashMap<>();
    private final Deque<String> mFolderStack = new ArrayDeque<>();
    private List<Filter> mCurrentFilters = new ArrayList<>();
    private Class mCurrentType;
    private Class mSettledType;
    private int mSettledPosition;
    private long mLastCategorySwitchAtMs;
    private String mActiveTypeId = "";
    private String mSiteKey = "";
    private int mPage = 1;
    private boolean mLoading;
    private boolean mNoMore;
    private boolean mFilterOpen;
    private boolean mHasChannelRow;
    private boolean mTypesLoaded;
    private Vod mPreviewVod;
    private View mLastFocusedView;
    private String mPendingSnapSiteKey;
    private String mPendingSnapSiteName;
    private Result mPendingSnapResult;

    private Site getHome() {
        return VodConfig.get().getHome();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentCinemaBrowseBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        mBinding.previewBackdrop.setCompactMode(true);
        mBinding.previewBackdrop.showWelcome("CupO 影院片库", "片库浏览", "选择上方分类或在下方 6 列海报墙移动焦点实时预览剧照与评分。");
        setCategoryGrid();
        setFilterGrid();
        setPosterGrid();
        setViewModel();
        if (mPendingSnapResult != null) {
            renderSnapshotNow(mPendingSnapSiteKey, mPendingSnapSiteName, mPendingSnapResult);
        }
    }

    @Override
    protected void initEvent() {
        FocusAnimator.bindButton(mBinding.btnFilter);
        FocusAnimator.bindButton(mBinding.btnResetFilter);
        FocusAnimator.bindButton(mBinding.btnApplyFilter);
        mBinding.btnFilter.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) guardSettledCategoryBeforeFilter();
        });
        mBinding.btnFilter.setOnClickListener(v -> {
            guardSettledCategoryBeforeFilter();
            toggleFilterDrawer(!mFilterOpen);
        });
        mBinding.btnApplyFilter.setOnClickListener(v -> {
            toggleFilterDrawer(false);
            focusFirstPoster();
        });
        mBinding.btnResetFilter.setOnClickListener(v -> resetFilters());
    }

    @SuppressLint("RestrictedApi")
    private void setCategoryGrid() {
        mCategoryAdapter = new BrowseCategoryAdapter(this);
        mBinding.categoryGrid.setHorizontalSpacing(ResUtil.dp2px(10));
        mBinding.categoryGrid.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        mBinding.categoryGrid.setItemViewCacheSize(3);
        mBinding.categoryGrid.setItemAnimator(null);
        mBinding.categoryGrid.setFocusScrollStrategy(HorizontalGridView.FOCUS_SCROLL_ITEM);
        mBinding.categoryGrid.setWindowAlignment(HorizontalGridView.WINDOW_ALIGN_NO_EDGE);
        mBinding.categoryGrid.setWindowAlignmentOffset(0);
        mBinding.categoryGrid.setWindowAlignmentOffsetPercent(HorizontalGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        mBinding.categoryGrid.setAdapter(mCategoryAdapter);
    }

    @SuppressLint("RestrictedApi")
    private void setFilterGrid() {
        CustomSelector selector = new CustomSelector();
        CustomRowPresenter filterRowPresenter = new CustomRowPresenter(6, FocusHighlight.ZOOM_FACTOR_NONE, HorizontalGridView.FOCUS_SCROLL_ITEM) {
            @Override
            protected void initializeRowViewHolder(RowPresenter.ViewHolder holder) {
                super.initializeRowViewHolder(holder);
                ViewHolder vh = (ViewHolder) holder;
                vh.view.setPadding(0, 0, 0, 0);
                HorizontalGridView grid = vh.getGridView();
                grid.setPadding(0, ResUtil.dp2px(2), 0, ResUtil.dp2px(2));
                if (grid.getLayoutParams() instanceof ViewGroup.MarginLayoutParams mlp) {
                    mlp.topMargin = 0;
                    mlp.bottomMargin = 0;
                    grid.setLayoutParams(mlp);
                }
            }
        };
        filterRowPresenter.setHeaderPresenter(null);
        selector.addPresenter(ListRow.class, filterRowPresenter, FilterPresenter.class);
        mFilterAdapter = new ArrayObjectAdapter(selector);
        mBinding.filterGrid.setVerticalSpacing(ResUtil.dp2px(3));
        mBinding.filterGrid.setItemViewCacheSize(3);
        mBinding.filterGrid.setItemAnimator(null);
        mBinding.filterGrid.setWindowAlignment(VerticalGridView.WINDOW_ALIGN_NO_EDGE);
        mBinding.filterGrid.setAdapter(new ItemBridgeAdapter(mFilterAdapter));
    }

    @SuppressLint("RestrictedApi")
    private void setPosterGrid() {
        mVodAdapter = new BrowseVodAdapter(this);
        mBinding.posterGrid.setNumColumns(GRID_COLUMNS);
        mBinding.posterGrid.setHorizontalSpacing(ResUtil.dp2px(14));
        mBinding.posterGrid.setVerticalSpacing(ResUtil.dp2px(18));
        mBinding.posterGrid.setItemViewCacheSize(3);
        mBinding.posterGrid.setItemAnimator(null);
        mBinding.posterGrid.setItemAlignmentOffset(0);
        mBinding.posterGrid.setItemAlignmentOffsetPercent(0f);
        mBinding.posterGrid.setWindowAlignment(VerticalGridView.WINDOW_ALIGN_LOW_EDGE);
        mBinding.posterGrid.setWindowAlignmentOffset(ResUtil.dp2px(14));
        mBinding.posterGrid.setWindowAlignmentOffsetPercent(VerticalGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        mBinding.posterGrid.setAdapter(mVodAdapter);
        mBinding.posterGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (mLoading || mNoMore || mVodAdapter.getItemCount() == 0) return;
                int selected = mBinding.posterGrid.getSelectedPosition();
                if (selected >= mVodAdapter.getItemCount() - GRID_COLUMNS * 2) {
                    loadNextPage();
                }
            }
        });
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(getViewLifecycleOwner(), this::onPageResult);
        mViewModel.getAction().observe(getViewLifecycleOwner(), result -> {
            if (result != null) Notify.show(result.getMsg());
        });
    }

    public void bindSnapshot(String siteKey, String siteName, @Nullable Result result) {
        if (result == null) return;
        mPendingSnapSiteKey = siteKey;
        mPendingSnapSiteName = siteName;
        mPendingSnapResult = result;
        if (mBinding == null || mCategoryAdapter == null) return;
        renderSnapshotNow(siteKey, siteName, result);
    }

    private void renderSnapshotNow(String siteKey, String siteName, @NonNull Result result) {
        mPendingSnapResult = null;
        List<Class> types = result.getTypes();
        if (types.isEmpty()) return;
        Cache.clear().put(result);
        mCategoryAdapter.setItems(types);
        mBinding.categoryGrid.setSelectedPosition(0);
        mCurrentType = types.get(0);
        mActiveTypeId = mCurrentType.getTypeId();
        mCategoryAdapter.setSelectedPosition(0);
        setupFilters(mCurrentType);
        if (!result.getList().isEmpty()) {
            mVodAdapter.setItems(result.getList());
            mBinding.progressLayout.showContent(true, result.getList().size());
            applyPreview(result.getList().get(0));
        }
    }

    public void bindHomeResult(@Nullable Result result) {
        if (mBinding == null) return;
        String key = getHome().getKey();
        if (TextUtils.isEmpty(key)) return;
        if (result != null) Cache.clear().put(result);
        List<Class> types = result != null ? result.getTypes() : new ArrayList<>();
        boolean siteChanged = !TextUtils.equals(mSiteKey, key);
        if (!siteChanged && mTypesLoaded && !types.isEmpty()) {
            if (mCurrentType != null && mCurrentFilters.isEmpty()) {
                setupFilters(mCurrentType);
                if (isFilterCategory(mCurrentType) && !mCurrentFilters.isEmpty()) {
                    toggleFilterDrawer(true, false);
                }
            }
            return;
        }

        mSiteKey = key;
        mTypesLoaded = !types.isEmpty();
        mFolderStack.clear();
        mExtends.clear();
        toggleFilterDrawer(false);
        mCategoryAdapter.setItems(types);

        if (types.isEmpty()) {
            mCurrentType = null;
            mActiveTypeId = "";
            mVodAdapter.clear();
            mBinding.btnFilter.setVisibility(View.GONE);
            mBinding.progressLayout.showEmpty();
            String siteClean = TitleCleaner.cleanSiteName(getHome().getName());
            mBinding.previewBackdrop.showWelcome("CupO 影院片库", TextUtils.isEmpty(siteClean) ? "暂无分类" : siteClean, "当前站源暂无分类片库，可在左栏切换其他站源。");
        } else {
            mBinding.categoryGrid.setSelectedPosition(0);
            selectCategory(types.get(0), 0);
        }
    }

    private void cancelPendingCategory() {
        if (mPendingCategory != null) {
            mPreviewHandler.removeCallbacks(mPendingCategory);
            mPendingCategory = null;
        }
    }

    private void cancelSettleCategory() {
        if (mSettleCategoryRunnable != null) {
            mPreviewHandler.removeCallbacks(mSettleCategoryRunnable);
            mSettleCategoryRunnable = null;
        }
    }

    private void markCurrentCategorySettled() {
        cancelSettleCategory();
        if (mCurrentType == null || mCategoryAdapter == null) return;
        mSettledType = mCurrentType;
        int pos = mBinding != null ? mBinding.categoryGrid.getSelectedPosition() : 0;
        if (pos >= 0 && pos < mCategoryAdapter.getItemCount()) {
            mSettledPosition = pos;
        }
    }

    private void guardSettledCategoryBeforeFilter() {
        cancelPendingCategory();
        cancelSettleCategory();
        long elapsed = android.os.SystemClock.elapsedRealtime() - mLastCategorySwitchAtMs;
        if (mSettledType != null
                && !TextUtils.equals(mActiveTypeId, mSettledType.getTypeId())
                && elapsed < FILTER_GUARD_WINDOW_MS) {
            selectCategory(mSettledType, mSettledPosition, true);
        } else {
            markCurrentCategorySettled();
        }
    }

    @Override
    public void onCategoryFocused(Class item, int position) {
        if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
        if (item == null || TextUtils.equals(mActiveTypeId, item.getTypeId())) return;
        cancelPendingCategory();
        mPendingCategory = () -> {
            mPendingCategory = null;
            if (!isAdded() || mBinding == null || !isVisible()) return;
            if (mBinding.btnFilter.hasFocus()) return;
            selectCategory(item, position, false);
        };
        mPreviewHandler.postDelayed(mPendingCategory, CATEGORY_DEBOUNCE_MS);
    }

    private boolean isFilterCategory(@Nullable Class item) {
        return item != null && item.getTypeName().contains("筛选");
    }

    @Override
    public void onCategorySelected(Class item, int position) {
        cancelPendingCategory();
        if (item == null) return;
        if (!TextUtils.equals(mActiveTypeId, item.getTypeId())) {
            selectCategory(item, position, true);
        } else {
            markCurrentCategorySettled();
            if (!mCurrentFilters.isEmpty() && (isFilterCategory(item) || !mFilterOpen)) {
                toggleFilterDrawer(true, true);
            } else if (mVodAdapter.getItemCount() > 0 && mBinding != null) {
                mBinding.posterGrid.requestFocus();
            }
        }
    }

    private void selectCategory(Class item, int position) {
        selectCategory(item, position, true);
    }

    private void selectCategory(Class item, int position, boolean settledImmediately) {
        if (item == null || mBinding == null) return;
        if (mBinding.categoryGrid.isComputingLayout() || mBinding.posterGrid.isComputingLayout()) {
            mBinding.posterGrid.post(() -> selectCategory(item, position, settledImmediately));
            return;
        }
        cancelSettleCategory();
        mCurrentType = item;
        mActiveTypeId = item.getTypeId();
        mLastCategorySwitchAtMs = android.os.SystemClock.elapsedRealtime();
        if (settledImmediately) {
            mSettledType = item;
            mSettledPosition = position;
        } else {
            final String targetId = item.getTypeId();
            mSettleCategoryRunnable = () -> {
                mSettleCategoryRunnable = null;
                if (isAdded() && mBinding != null && TextUtils.equals(mActiveTypeId, targetId) && !mBinding.btnFilter.hasFocus()) {
                    mSettledType = item;
                    mSettledPosition = position;
                }
            };
            mPreviewHandler.postDelayed(mSettleCategoryRunnable, CATEGORY_SETTLE_MS);
        }
        mFolderStack.clear();
        mExtends.clear();
        mCategoryAdapter.setSelectedPosition(position);
        setupFilters(item);
        toggleFilterDrawer(isFilterCategory(item) && !mCurrentFilters.isEmpty(), false);
        loadFirstPage();
    }

    private void setupFilters(Class type) {
        setupFilters(type, null);
    }

    private void setupFilters(Class type, @Nullable HashMap<String, String> preserveExtends) {
        mFilterAdapter.clear();
        mHasChannelRow = false;
        List<Filter> copied = Cache.copy(type.getTypeId());
        if (copied.isEmpty() && !type.getFilters().isEmpty()) {
            copied = new ArrayList<>();
            for (Filter f : type.getFilters()) copied.add(f.copy());
        }
        mCurrentFilters = copied;
        mBinding.btnFilter.setVisibility(mCurrentFilters.isEmpty() ? View.GONE : View.VISIBLE);
        if (!mCurrentFilters.isEmpty() && mCategoryAdapter != null && mCategoryAdapter.getItemCount() > 1) {
            FilterPresenter channelPresenter = new FilterPresenter(KEY_CHANNEL);
            ArrayObjectAdapter channelAdapter = new ArrayObjectAdapter(channelPresenter);
            channelPresenter.setOnClickListener((key, value) -> switchChannelFromFilter(value));
            List<Value> channelValues = new ArrayList<>();
            for (int i = 0; i < mCategoryAdapter.getItemCount(); i++) {
                Class cat = mCategoryAdapter.getItem(i);
                if (cat == null) continue;
                Value cv = Value.create(cat.getTypeName(), cat.getTypeId());
                cv.setActivated(TextUtils.equals(cat.getTypeId(), type.getTypeId()));
                channelValues.add(cv);
            }
            channelAdapter.setItems(channelValues, null);
            mFilterAdapter.add(new ListRow(channelAdapter));
            mHasChannelRow = true;
        }
        for (Filter filter : mCurrentFilters) {
            List<Value> vals = filter.getValue();
            String preservedVal = preserveExtends != null ? preserveExtends.get(filter.getKey()) : null;
            boolean matchedPreserved = false;
            if (!TextUtils.isEmpty(preservedVal)) {
                for (Value v : vals) {
                    if (TextUtils.equals(v.getV(), preservedVal)) {
                        v.setActivated(true);
                        mExtends.put(filter.getKey(), preservedVal);
                        matchedPreserved = true;
                        break;
                    }
                }
            }
            if (!matchedPreserved) {
                if (!TextUtils.isEmpty(filter.getInit())) {
                    filter.setActivated(filter.getInit());
                    mExtends.put(filter.getKey(), filter.getInit());
                } else if (!vals.isEmpty()) {
                    // Default-highlight row's first "全部" pill without putting empty param in mExtends.
                    boolean anyActivated = vals.stream().anyMatch(Value::isActivated);
                    if (!anyActivated) {
                        vals.get(0).setActivated(true);
                    }
                }
            }
            FilterPresenter presenter = new FilterPresenter(filter.getKey());
            ArrayObjectAdapter rowAdapter = new ArrayObjectAdapter(presenter);
            presenter.setOnClickListener((key, value) -> onFilterClick(rowAdapter, key, value));
            rowAdapter.setItems(vals, null);
            mFilterAdapter.add(new ListRow(rowAdapter));
        }
        updateFilterStatusUi();
    }

    private void switchChannelFromFilter(Value item) {
        if (item == null || mBinding == null || mCategoryAdapter == null) return;
        String targetTypeId = item.getV();
        if (TextUtils.equals(mActiveTypeId, targetTypeId)) {
            toggleFilterDrawer(false);
            focusFirstPoster();
            return;
        }
        Class targetClass = null;
        int targetPos = -1;
        for (int i = 0; i < mCategoryAdapter.getItemCount(); i++) {
            Class cat = mCategoryAdapter.getItem(i);
            if (cat != null && TextUtils.equals(cat.getTypeId(), targetTypeId)) {
                targetClass = cat;
                targetPos = i;
                break;
            }
        }
        if (targetClass == null || targetPos < 0) return;

        cancelPendingCategory();
        cancelSettleCategory();
        HashMap<String, String> prevExtends = new HashMap<>(mExtends);
        mCurrentType = targetClass;
        mActiveTypeId = targetTypeId;
        mSettledType = targetClass;
        mSettledPosition = targetPos;
        mLastCategorySwitchAtMs = android.os.SystemClock.elapsedRealtime();
        mFolderStack.clear();
        mExtends.clear();

        mCategoryAdapter.setSelectedPosition(targetPos);
        mBinding.categoryGrid.setSelectedPosition(targetPos);
        setupFilters(targetClass, prevExtends);
        if (mCurrentFilters.isEmpty()) {
            toggleFilterDrawer(false);
        } else {
            toggleFilterDrawer(true, false);
            mBinding.filterGrid.post(() -> {
                if (mBinding != null && mFilterOpen) {
                    mBinding.filterGrid.setSelectedPosition(0);
                    mBinding.filterGrid.requestFocus();
                }
            });
        }
        loadFirstPage();
    }

    private void onFilterClick(ArrayObjectAdapter rowAdapter, String key, Value item) {
        // Clicking an already-activated filter confirms it, closes drawer, and jumps to posters.
        if (item.isActivated()) {
            toggleFilterDrawer(false);
            focusFirstPoster();
            return;
        }
        for (int i = 0; i < rowAdapter.size(); i++) {
            Value v = (Value) rowAdapter.get(i);
            v.setActivated(v == item);
        }
        rowAdapter.notifyArrayItemRangeChanged(0, rowAdapter.size());
        if (TextUtils.isEmpty(item.getV())) mExtends.remove(key);
        else mExtends.put(key, item.getV());
        updateFilterStatusUi();
        loadFirstPage();
    }

    private void resetFilters() {
        mExtends.clear();
        int startRow = mHasChannelRow ? 1 : 0;
        for (int r = startRow; r < mFilterAdapter.size(); r++) {
            Object rowObj = mFilterAdapter.get(r);
            if (rowObj instanceof ListRow listRow && listRow.getAdapter() instanceof ArrayObjectAdapter rowAdapter) {
                for (int i = 0; i < rowAdapter.size(); i++) {
                    ((Value) rowAdapter.get(i)).setActivated(i == 0);
                }
                rowAdapter.notifyArrayItemRangeChanged(0, rowAdapter.size());
            }
        }
        updateFilterStatusUi();
        loadFirstPage();
    }

    private void updateFilterStatusUi() {
        if (mBinding == null) return;
        int activeCount = mExtends.size();
        String scopeName = (mCurrentType != null && !TextUtils.isEmpty(mCurrentType.getTypeName()))
                ? mCurrentType.getTypeName()
                : "片库";
        mBinding.btnFilter.setText(activeCount > 0 ? "筛选 · 已选" + activeCount + "项" : "筛选");
        mBinding.btnFilter.setActivated(mFilterOpen || activeCount > 0);
        mBinding.btnApplyFilter.setActivated(true);
        if (activeCount == 0) {
            mBinding.filterSummary.setText("当前范围：" + scopeName + " · 条件：全部（再次确认已选项或按「完成筛选」去选片）");
        } else {
            List<String> labels = new ArrayList<>();
            int startRow = mHasChannelRow ? 1 : 0;
            for (int r = startRow; r < mFilterAdapter.size(); r++) {
                Object rowObj = mFilterAdapter.get(r);
                if (rowObj instanceof ListRow listRow && listRow.getAdapter() instanceof ArrayObjectAdapter rowAdapter) {
                    for (int i = 0; i < rowAdapter.size(); i++) {
                        Value v = (Value) rowAdapter.get(i);
                        if (v.isActivated() && !TextUtils.isEmpty(v.getV())) {
                            labels.add(v.getN());
                            break;
                        }
                    }
                }
            }
            String joined = labels.isEmpty() ? activeCount + " 项" : TextUtils.join(" · ", labels);
            mBinding.filterSummary.setText("当前范围：" + scopeName + " · 已选 " + activeCount + " 项：" + joined);
        }
    }

    private boolean focusFirstPoster() {
        if (mBinding == null || mVodAdapter.getItemCount() <= 0) return false;
        mBinding.posterGrid.setSelectedPosition(0);
        return mBinding.posterGrid.requestFocus();
    }

    private void toggleFilterDrawer(boolean open) {
        toggleFilterDrawer(open, open);
    }

    private void toggleFilterDrawer(boolean open, boolean requestFocus) {
        if (mBinding == null) return;
        if (open && mCurrentFilters.isEmpty()) open = false;
        // Move focus to posterGrid BEFORE hiding filterDrawer so Android ViewGroup
        // never bounces focus back to categoryGrid[0] and triggers category switch!
        if (!open && mFilterOpen && getActivity() != null) {
            View focused = getActivity().getCurrentFocus();
            if (isDescendantOf(focused, mBinding.filterDrawer)) {
                if (!focusFirstPoster()) {
                    mBinding.btnFilter.requestFocus();
                }
            }
        }
        mFilterOpen = open;
        mBinding.filterDrawer.setVisibility(open ? View.VISIBLE : View.GONE);
        mBinding.previewBackdrop.setFilterExpandedMode(open);
        // Tightly shrink top padding when filter drawer is open so at least one full row of posters stays visible!
        int topPx = ResUtil.dp2px(open ? 58 : 186);
        mBinding.browseContainer.setPadding(0, topPx, 0, 0);
        // Cap filterGrid height explicitly (Leanback VerticalGridView expands abnormally with WRAP_CONTENT).
        ViewGroup.LayoutParams lp = mBinding.filterGrid.getLayoutParams();
        if (lp != null) {
            int rowCount = mFilterAdapter != null ? mFilterAdapter.size() : 0;
            int visibleRows = Math.min(rowCount, 4);
            lp.height = visibleRows > 0 ? ResUtil.dp2px(visibleRows * 37 + 4) : 0;
            mBinding.filterGrid.setLayoutParams(lp);
        }
        updateFilterStatusUi();
        if (open && requestFocus) {
            mBinding.filterGrid.post(() -> {
                if (mBinding != null && mFilterOpen) {
                    mBinding.filterGrid.setSelectedPosition(0);
                    mBinding.filterGrid.requestFocus();
                }
            });
        }
    }

    private void loadFirstPage() {
        if (TextUtils.isEmpty(mSiteKey) || TextUtils.isEmpty(mActiveTypeId)) return;
        cancelPendingPreview();
        mPage = 1;
        mNoMore = false;
        mLoading = true;
        mPreviewVod = null;
        mVodAdapter.clear();
        mBinding.progressLayout.showProgress();
        mViewModel.categoryContent(mSiteKey, mActiveTypeId, "1", true, new HashMap<>(mExtends));
    }

    private void loadNextPage() {
        if (mLoading || mNoMore || TextUtils.isEmpty(mSiteKey) || TextUtils.isEmpty(mActiveTypeId)) return;
        mLoading = true;
        mPage++;
        mViewModel.categoryContent(mSiteKey, mActiveTypeId, String.valueOf(mPage), true, new HashMap<>(mExtends));
    }

    private void onPageResult(Result result) {
        mLoading = false;
        if (TextUtils.isEmpty(mSiteKey)) return;
        if (mBinding == null) return;
        List<Vod> list = result != null ? result.getList() : new ArrayList<>();
        if (mPage == 1) {
            mVodAdapter.setItems(list);
            mBinding.progressLayout.showContent(true, list.size());
            if (!list.isEmpty()) {
                mBinding.posterGrid.setSelectedPosition(0);
                applyPreview(list.get(0));
            }
        } else {
            if (list.isEmpty()) mNoMore = true;
            else mVodAdapter.addItems(list);
        }
        if (result != null && result.getPageCount() > 0 && mPage >= result.getPageCount()) {
            mNoMore = true;
        }
    }

    private void cancelPendingPreview() {
        if (mPendingPreview != null) {
            mPreviewHandler.removeCallbacks(mPendingPreview);
            mPendingPreview = null;
        }
    }

    private void schedulePreview(Vod item) {
        if (item == null) return;
        cancelPendingPreview();
        mPendingPreview = () -> applyPreview(item);
        mPreviewHandler.postDelayed(mPendingPreview, PREVIEW_DEBOUNCE_MS);
    }

    private void applyPreview(Vod item) {
        if (!isAdded() || mBinding == null || item == null) return;
        mPreviewVod = item;
        String catLabel = mCurrentType != null ? ("片库 · " + mCurrentType.getTypeName()) : "CupO 影院片库";
        String fallbackDesc = !TextUtils.isEmpty(item.getContent()) ? item.getContent() : buildSummary(item);
        mBinding.previewBackdrop.bind(catLabel, item.getName(), item.getPic(), item.getRemarks(), item.getYear(), fallbackDesc, null);

        final String targetId = item.getId();
        MetaScraper.get().fetch(SCRAPE_TAG, item.getName(), item.getYear(), (MediaMeta meta) -> {
            if (!isAdded() || mBinding == null || mPreviewVod == null || !TextUtils.equals(targetId, mPreviewVod.getId())) return;
            if (meta != null) {
                mBinding.previewBackdrop.bind(catLabel, item.getName(), item.getPic(), item.getRemarks(), item.getYear(), fallbackDesc, meta);
            }
        });
    }

    private String buildSummary(Vod item) {
        List<String> parts = new ArrayList<>();
        if (!TextUtils.isEmpty(item.getTypeName())) parts.add(item.getTypeName());
        if (!TextUtils.isEmpty(item.getArea())) parts.add(item.getArea());
        String r = TitleCleaner.cleanRemarks(item.getRemarks());
        if (!TextUtils.isEmpty(r) && !TitleCleaner.isPureRatingRemark(r)) parts.add(r);
        return parts.isEmpty() ? "按确认键进入影院详情页，支持一键全屏播放与跨站换源。" : TextUtils.join(" · ", parts);
    }

    @Override
    public void onVodClick(Vod item) {
        if (item == null) return;
        if (TextUtils.isEmpty(mSiteKey)) {
            Notify.show("正在完成片源连接，请稍候...");
            return;
        }
        if (item.isAction()) {
            mViewModel.action(mSiteKey, item.getAction());
        } else if (item.isFolder()) {
            mFolderStack.push(mActiveTypeId);
            mActiveTypeId = item.getId();
            loadFirstPage();
        } else if (getHome().isIndex()) {
            if (getActivity() instanceof HomeActivity home) home.openSearch(item.getName());
            else CollectActivity.start(requireActivity(), item.getName());
        } else {
            VideoActivity.start(requireActivity(), mSiteKey, item.getId(), item.getName(), item.getPic());
        }
    }

    @Override
    public boolean onVodLongClick(Vod item) {
        if (item.isAction() || item.isFolder()) return false;
        if (getActivity() instanceof HomeActivity home) home.openSearch(item.getName());
        else CollectActivity.start(requireActivity(), item.getName());
        return true;
    }

    @Override
    public void onVodFocus(Vod item, int position) {
        if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
        schedulePreview(item);
        if (!mLoading && !mNoMore && position >= mVodAdapter.getItemCount() - GRID_COLUMNS * 2) {
            loadNextPage();
        }
    }

    @Override
    public boolean handleVerticalKey(boolean isDown) {
        if (mBinding == null || getActivity() == null) return false;
        View focused = getActivity().getCurrentFocus();
        if (isDown) {
            if (isDescendantOf(focused, mBinding.categoryBar)) {
                if (mPendingCategory != null) {
                    Runnable pending = mPendingCategory;
                    cancelPendingCategory();
                    pending.run();
                }
                if (focused != mBinding.btnFilter) {
                    markCurrentCategorySettled();
                }
                if (mFilterOpen) return mBinding.filterGrid.requestFocus();
                if (mVodAdapter.getItemCount() > 0) return focusFirstPoster();
                return true;
            } else if (focused == mBinding.btnResetFilter || focused == mBinding.btnApplyFilter) {
                return focusFirstPoster();
            } else if (isDescendantOf(focused, mBinding.filterGrid)) {
                int lastRow = mFilterAdapter != null ? mFilterAdapter.size() - 1 : -1;
                if (lastRow >= 0 && mBinding.filterGrid.getSelectedPosition() >= lastRow) {
                    return mBinding.btnApplyFilter.requestFocus();
                }
            }
        } else {
            if (isDescendantOf(focused, mBinding.posterGrid)) {
                int pos = mBinding.posterGrid.getSelectedPosition();
                if (pos >= 0 && pos < GRID_COLUMNS) {
                    if (!mCurrentFilters.isEmpty() && (mFilterOpen || isFilterCategory(mCurrentType) || !mExtends.isEmpty())) {
                        if (!mFilterOpen) toggleFilterDrawer(true, true);
                        else mBinding.btnApplyFilter.requestFocus();
                        return true;
                    }
                    return mBinding.categoryGrid.requestFocus();
                }
            } else if (focused == mBinding.btnResetFilter || focused == mBinding.btnApplyFilter) {
                int lastRow = mFilterAdapter != null ? mFilterAdapter.size() - 1 : -1;
                if (lastRow >= 0) mBinding.filterGrid.setSelectedPosition(lastRow);
                return mBinding.filterGrid.requestFocus();
            } else if (isDescendantOf(focused, mBinding.filterGrid)) {
                if (mBinding.filterGrid.getSelectedPosition() <= 0) {
                    return mBinding.categoryGrid.requestFocus();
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
        if (mVodAdapter.getItemCount() > 0 && mBinding.posterGrid.requestFocus()) return true;
        if (mCategoryAdapter.getItemCount() > 0 && mBinding.categoryGrid.requestFocus()) return true;
        return false;
    }

    @Override
    public boolean canEnterNavRail() {
        if (mBinding == null || getActivity() == null) return true;
        View focused = getActivity().getCurrentFocus();
        if (focused == null) return true;
        if (isDescendantOf(focused, mBinding.categoryGrid)) {
            return mBinding.categoryGrid.getSelectedPosition() <= 0;
        }
        if (focused == mBinding.btnFilter) {
            return mCategoryAdapter.getItemCount() == 0;
        }
        if (focused == mBinding.btnResetFilter || focused == mBinding.btnApplyFilter) {
            return false;
        }
        if (isDescendantOf(focused, mBinding.posterGrid)) {
            int pos = mBinding.posterGrid.getSelectedPosition();
            return pos <= 0 || (pos % GRID_COLUMNS == 0);
        }
        if (isDescendantOf(focused, mBinding.filterGrid)) {
            ViewParent p = focused.getParent();
            while (p != null && p != mBinding.filterGrid) {
                if (p instanceof HorizontalGridView hg) return hg.getSelectedPosition() <= 0;
                p = p.getParent();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean onBackPressed() {
        if (mBinding == null) return false;
        if (mFilterOpen) {
            toggleFilterDrawer(false);
            if (mVodAdapter.getItemCount() > 0 || !mExtends.isEmpty()) {
                if (!focusFirstPoster()) {
                    mBinding.btnFilter.requestFocus();
                }
            } else {
                mBinding.btnFilter.requestFocus();
            }
            return true;
        }
        if (!mFolderStack.isEmpty()) {
            mActiveTypeId = mFolderStack.pop();
            loadFirstPage();
            return true;
        }
        View focused = getActivity() != null ? getActivity().getCurrentFocus() : null;
        if (isDescendantOf(focused, mBinding.posterGrid)) {
            if (mBinding.posterGrid.getSelectedPosition() >= GRID_COLUMNS) {
                mBinding.posterGrid.setSelectedPosition(0);
                return true;
            }
            if (mCategoryAdapter.getItemCount() > 0) {
                mBinding.categoryGrid.requestFocus();
                return true;
            }
        }
        return false;
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (mBinding == null) return;
        if (hidden) {
            cancelPendingPreview();
            cancelPendingCategory();
            MetaScraper.get().cancel(SCRAPE_TAG);
            mBinding.previewBackdrop.clear();
        } else if (mPreviewVod != null) {
            applyPreview(mPreviewVod);
        }
    }

    @Override
    public void onSiteChanged() {
        cancelPendingPreview();
        cancelPendingCategory();
        cancelSettleCategory();
        MetaScraper.get().cancel(SCRAPE_TAG);
        mPendingSnapResult = null;
        mTypesLoaded = false;
        mSiteKey = "";
        mActiveTypeId = "";
        mCurrentType = null;
        mSettledType = null;
        mSettledPosition = 0;
        mLastCategorySwitchAtMs = 0L;
        mPreviewVod = null;
        mLastFocusedView = null;
        mFolderStack.clear();
        mExtends.clear();
        mHasChannelRow = false;
        if (mBinding != null) {
            toggleFilterDrawer(false);
            mCategoryAdapter.setItems(new ArrayList<>());
            mVodAdapter.clear();
            mBinding.btnFilter.setVisibility(View.GONE);
            mBinding.progressLayout.showProgress();
        }
    }

    @Override
    public void onDestroyView() {
        cancelPendingPreview();
        cancelPendingCategory();
        cancelSettleCategory();
        MetaScraper.get().cancel(SCRAPE_TAG);
        mPreviewHandler.removeCallbacksAndMessages(null);
        if (mBinding != null) mBinding.previewBackdrop.clear();
        mLastFocusedView = null;
        super.onDestroyView();
    }
}
