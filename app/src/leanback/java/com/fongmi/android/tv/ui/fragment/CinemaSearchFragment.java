package com.fongmi.android.tv.ui.fragment;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.VerticalGridView;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Setting;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.bean.Word;
import com.fongmi.android.tv.databinding.AdapterSearchKeyBinding;
import com.fongmi.android.tv.databinding.AdapterSearchPillBinding;
import com.fongmi.android.tv.databinding.AdapterSearchVodBinding;
import com.fongmi.android.tv.databinding.FragmentCinemaSearchBinding;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.activity.PushActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.base.CupoPageFragment;
import com.fongmi.android.tv.ui.custom.CustomTextListener;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.ui.dialog.SiteDialog;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;
import com.fongmi.android.tv.utils.Util;
import com.fongmi.android.tv.utils.ZhuToPin;
import com.github.catvod.net.OkHttp;
import com.google.android.flexbox.FlexDirection;
import com.google.android.flexbox.FlexWrap;
import com.google.android.flexbox.FlexboxLayoutManager;
import com.google.common.net.HttpHeaders;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Response;

public class CinemaSearchFragment extends BaseFragment implements CupoPageFragment {

    private static final int KEY_COLUMNS = 6;
    private static final int RESULT_COLUMNS = 4;
    private static final long SITE_FILTER_DEBOUNCE_MS = 100L;
    private static final String[] KEYS = {
            "A", "B", "C", "D", "E", "F",
            "G", "H", "I", "J", "K", "L",
            "M", "N", "O", "P", "Q", "R",
            "S", "T", "U", "V", "W", "X",
            "Y", "Z", "0", "1", "2", "3",
            "4", "5", "6", "7", "8", "9"
    };

    private FragmentCinemaSearchBinding mBinding;
    private SiteViewModel mViewModel;
    private KeyAdapter mKeyAdapter;
    private PillAdapter mRecordAdapter;
    private PillAdapter mWordAdapter;
    private SitePillAdapter mSitePillAdapter;
    private SearchVodAdapter mResultAdapter;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Runnable mPendingSiteFilter;
    private final List<String> mHistoryKeywords = new ArrayList<>();
    private final List<Vod> mAllResults = new ArrayList<>();
    private final Map<String, SiteBucket> mBuckets = new LinkedHashMap<>();
    private String mSelectedSiteKey = "";
    private String mActiveKeyword = "";
    private String mPendingExternalKeyword = "";
    private int mWoggResultCount = 0;
    private long mNextBucketId = 1L;
    private boolean mAutoFocusFirstResult = false;
    private View mLastFocusedView;
    private final Runnable mStopLoadingRunnable = () -> {
        if (mBinding == null) return;
        mBinding.loadingBar.setVisibility(View.GONE);
        if (mAllResults.isEmpty() && !TextUtils.isEmpty(mActiveKeyword)) {
            mAutoFocusFirstResult = false;
            mBinding.emptyTitle.setText("未找到「" + mActiveKeyword + "」相关片源");
            mBinding.emptySub.setText("试试精简片名、切换搜索站源，或点击左侧热词");
            mBinding.emptyState.setVisibility(View.VISIBLE);
            if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
                mBinding.keyword.requestFocus();
            }
        }
    };

    private static final class SiteBucket {
        final long stableId;
        final String siteKey;
        final String cleanName;
        final boolean isWogg;
        final List<Vod> items = new ArrayList<>();

        SiteBucket(long stableId, String siteKey, String cleanName, boolean isWogg) {
            this.stableId = stableId;
            this.siteKey = siteKey;
            this.cleanName = cleanName;
            this.isWogg = isWogg;
        }
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentCinemaSearchBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setupKeyboard();
        setupPills();
        setupResults();
        setupViewModel();
        loadHistoryKeywords();
        fetchHotWords();
        if (!TextUtils.isEmpty(mPendingExternalKeyword)) {
            String kw = mPendingExternalKeyword;
            mPendingExternalKeyword = "";
            search(kw);
        }
    }

    @Override
    protected void initEvent() {
        FocusAnimator.bindButton(mBinding.btnSearch);
        FocusAnimator.bindButton(mBinding.btnBackspace);
        FocusAnimator.bindButton(mBinding.btnClear);
        FocusAnimator.bindButton(mBinding.btnRemote);
        FocusAnimator.bindButton(mBinding.btnSiteScope);

        mBinding.btnSearch.setOnClickListener(v -> triggerSearchFromInput());
        mBinding.btnBackspace.setOnClickListener(v -> onBackspace());
        mBinding.btnClear.setOnClickListener(v -> onClearInput());
        mBinding.btnRemote.setOnClickListener(v -> PushActivity.start(requireActivity(), 1));
        mBinding.btnSiteScope.setOnClickListener(v -> SiteDialog.create(requireActivity()).search().show());

        mBinding.keyword.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                triggerSearchFromInput();
                return true;
            }
            return false;
        });
        mBinding.keyword.addTextChangedListener(new CustomTextListener() {
            @Override
            public void afterTextChanged(Editable s) {
                String text = s == null ? "" : s.toString().trim();
                if (TextUtils.isEmpty(text)) fetchHotWords();
                else fetchSuggestWords(text);
            }
        });
    }

    private void setupKeyboard() {
        mKeyAdapter = new KeyAdapter(key -> {
            mAutoFocusFirstResult = false;
            Editable ed = mBinding.keyword.getText();
            String cur = ed == null ? "" : ed.toString();
            String next = cur + key;
            mBinding.keyword.setText(next);
            mBinding.keyword.setSelection(next.length());
        });
        mBinding.keyboardGrid.setLayoutManager(new GridLayoutManager(requireContext(), KEY_COLUMNS));
        mBinding.keyboardGrid.setItemAnimator(null);
        mBinding.keyboardGrid.setHasFixedSize(true);
        mBinding.keyboardGrid.setAdapter(mKeyAdapter);
    }

    private void setupPills() {
        FlexboxLayoutManager recordLm = new FlexboxLayoutManager(requireContext(), FlexDirection.ROW);
        recordLm.setFlexWrap(FlexWrap.WRAP);
        mBinding.recordRecycler.setLayoutManager(recordLm);
        mBinding.recordRecycler.setItemAnimator(null);
        mRecordAdapter = new PillAdapter(
                text -> search(text),
                text -> removeHistoryKeyword(text)
        );
        mBinding.recordRecycler.setAdapter(mRecordAdapter);

        FlexboxLayoutManager wordLm = new FlexboxLayoutManager(requireContext(), FlexDirection.ROW);
        wordLm.setFlexWrap(FlexWrap.WRAP);
        mBinding.wordRecycler.setLayoutManager(wordLm);
        mBinding.wordRecycler.setItemAnimator(null);
        mWordAdapter = new PillAdapter(text -> search(text), null);
        mBinding.wordRecycler.setAdapter(mWordAdapter);
    }

    @SuppressLint("RestrictedApi")
    private void setupResults() {
        mSitePillAdapter = new SitePillAdapter(siteKey -> selectSiteFilter(siteKey));
        mBinding.sitePillGrid.setHorizontalSpacing(ResUtil.dp2px(8));
        mBinding.sitePillGrid.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        mBinding.sitePillGrid.setItemViewCacheSize(3);
        mBinding.sitePillGrid.setItemAnimator(null);
        mBinding.sitePillGrid.setItemAlignmentOffset(0);
        mBinding.sitePillGrid.setItemAlignmentOffsetPercent(0f);
        mBinding.sitePillGrid.setWindowAlignment(HorizontalGridView.WINDOW_ALIGN_LOW_EDGE);
        mBinding.sitePillGrid.setWindowAlignmentOffset(0);
        mBinding.sitePillGrid.setWindowAlignmentOffsetPercent(HorizontalGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        mBinding.sitePillGrid.setAdapter(mSitePillAdapter);

        mResultAdapter = new SearchVodAdapter(item ->
                VideoActivity.start(requireActivity(), item.getSiteKey(), item.getId(), item.getName(), item.getPic())
        );
        mBinding.resultGrid.setNumColumns(RESULT_COLUMNS);
        mBinding.resultGrid.setHorizontalSpacing(ResUtil.dp2px(12));
        mBinding.resultGrid.setVerticalSpacing(ResUtil.dp2px(16));
        mBinding.resultGrid.setItemViewCacheSize(3);
        mBinding.resultGrid.setItemAnimator(null);
        mBinding.resultGrid.setItemAlignmentOffset(0);
        mBinding.resultGrid.setItemAlignmentOffsetPercent(0f);
        mBinding.resultGrid.setWindowAlignment(VerticalGridView.WINDOW_ALIGN_LOW_EDGE);
        mBinding.resultGrid.setWindowAlignmentOffset(ResUtil.dp2px(8));
        mBinding.resultGrid.setWindowAlignmentOffsetPercent(VerticalGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        mBinding.resultGrid.setAdapter(mResultAdapter);
    }

    private void setupViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getSearch().observe(getViewLifecycleOwner(), this::onSearchChunk);
    }

    public void search(@Nullable String rawKeyword) {
        String kw = rawKeyword == null ? "" : rawKeyword.trim();
        if (TextUtils.isEmpty(kw)) return;
        if (mBinding == null) {
            mPendingExternalKeyword = kw;
            return;
        }
        mBinding.keyword.setText(kw);
        mBinding.keyword.setSelection(kw.length());
        Util.hideKeyboard(mBinding.keyword);
        executeSearch(kw);
    }

    private void triggerSearchFromInput() {
        Editable ed = mBinding.keyword.getText();
        String kw = ed == null ? "" : ed.toString().trim();
        if (TextUtils.isEmpty(kw)) {
            Notify.show("请输入影片关键词");
            return;
        }
        Util.hideKeyboard(mBinding.keyword);
        executeSearch(kw);
    }

    private void onBackspace() {
        mAutoFocusFirstResult = false;
        Editable ed = mBinding.keyword.getText();
        if (ed == null || ed.length() == 0) return;
        ed.delete(ed.length() - 1, ed.length());
    }

    private void onClearInput() {
        cancelPendingSiteFilter();
        mAutoFocusFirstResult = false;
        mWoggResultCount = 0;
        mBinding.keyword.setText("");
        mActiveKeyword = "";
        mViewModel.stopSearch();
        mHandler.removeCallbacks(mStopLoadingRunnable);
        mAllResults.clear();
        mBuckets.clear();
        mSelectedSiteKey = "";
        mSitePillAdapter.clear();
        mBinding.sitePillGrid.setVisibility(View.GONE);
        mResultAdapter.setItems(new ArrayList<>());
        mBinding.loadingBar.setVisibility(View.GONE);
        mBinding.resultTitle.setText("全站聚合搜索");
        mBinding.resultCount.setText("");
        mBinding.emptyTitle.setText("在左侧输入片名或点击热词开始全站搜片");
        mBinding.emptySub.setText("支持拼音首字母联想、多站实时流式聚合与手机扫码推字");
        mBinding.emptyState.setVisibility(View.VISIBLE);
    }

    private void executeSearch(String keyword) {
        List<Site> woggSites = new ArrayList<>();
        List<Site> otherSites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) {
            if (!site.isSearchable()) continue;
            if (TitleCleaner.isWoggSite(site.getName(), site.getKey())) woggSites.add(site);
            else otherSites.add(site);
        }
        List<Site> sites = new ArrayList<>(woggSites.size() + otherSites.size());
        sites.addAll(woggSites);
        sites.addAll(otherSites);
        if (sites.isEmpty()) {
            Notify.show("当前未配置可搜索站源，请先在设置中配置片源");
            return;
        }

        cancelPendingSiteFilter();
        mViewModel.stopSearch();
        mHandler.removeCallbacks(mStopLoadingRunnable);
        mActiveKeyword = keyword;
        mSelectedSiteKey = "";
        mWoggResultCount = 0;
        mAutoFocusFirstResult = true;
        mAllResults.clear();
        mBuckets.clear();
        mResultAdapter.setItems(new ArrayList<>());
        mSitePillAdapter.clear();
        mBinding.sitePillGrid.setVisibility(View.GONE);

        saveHistoryKeyword(keyword);
        mBinding.resultTitle.setText("搜索「" + keyword + "」");
        mBinding.resultCount.setText("正在聚合 " + sites.size() + " 个站源...");
        mBinding.loadingBar.setVisibility(View.VISIBLE);
        mBinding.emptyTitle.setText("正在跨站高速检索「" + keyword + "」...");
        mBinding.emptySub.setText("结果将按站源实时流式呈现，无需等待全部完成");
        mBinding.emptyState.setVisibility(View.VISIBLE);

        mViewModel.searchContent(sites, keyword, false);
        mHandler.postDelayed(mStopLoadingRunnable, 12000L);
    }

    private String resolveSiteKey(Vod item) {
        String key = item.getSiteKey();
        if (!TextUtils.isEmpty(key)) return key;
        String name = item.getSiteName();
        return TextUtils.isEmpty(name) ? "unknown_site" : name;
    }

    private void onSearchChunk(@Nullable Result result) {
        if (mBinding == null || result == null || result.getList().isEmpty() || TextUtils.isEmpty(mActiveKeyword)) return;
        if (mBinding.resultGrid.isComputingLayout() || mBinding.sitePillGrid.isComputingLayout()) {
            mBinding.resultGrid.post(() -> onSearchChunk(result));
            return;
        }
        List<Vod> chunk = result.getList();
        List<Vod> woggChunk = new ArrayList<>();
        List<Vod> normalChunk = new ArrayList<>();

        List<SiteBucket> newlyAdded = new ArrayList<>();
        List<SiteBucket> updated = new ArrayList<>();
        for (Vod item : chunk) {
            String key = resolveSiteKey(item);
            String cleanSite = TitleCleaner.cleanSiteName(item.getSiteName());
            if (TextUtils.isEmpty(cleanSite)) cleanSite = TextUtils.isEmpty(item.getSiteName()) ? "未知站源" : item.getSiteName();
            boolean isWogg = TitleCleaner.isWoggSite(item.getSiteName(), key) || TitleCleaner.isWoggSite(cleanSite, key);
            if (isWogg) woggChunk.add(item);
            else normalChunk.add(item);

            SiteBucket bucket = mBuckets.get(key);
            if (bucket == null) {
                bucket = new SiteBucket(mNextBucketId++, key, cleanSite, isWogg);
                mBuckets.put(key, bucket);
                newlyAdded.add(bucket);
            } else if (!newlyAdded.contains(bucket) && !updated.contains(bucket)) {
                updated.add(bucket);
            }
            bucket.items.add(item);
        }

        int woggInsertPos = mWoggResultCount;
        if (!woggChunk.isEmpty()) {
            mAllResults.addAll(woggInsertPos, woggChunk);
            mWoggResultCount += woggChunk.size();
        }
        if (!normalChunk.isEmpty()) {
            mAllResults.addAll(normalChunk);
        }

        for (SiteBucket b : newlyAdded) {
            mSitePillAdapter.upsertBucket(b, mAllResults.size(), mSelectedSiteKey);
        }
        for (SiteBucket b : updated) {
            mSitePillAdapter.updateBucketCount(b, mAllResults.size());
        }

        mBinding.emptyState.setVisibility(View.GONE);
        mBinding.resultCount.setText("已聚合 " + mAllResults.size() + " 条 · " + mBuckets.size() + " 站");
        mBinding.sitePillGrid.setVisibility(View.VISIBLE);

        if (TextUtils.isEmpty(mSelectedSiteKey)) {
            if (!woggChunk.isEmpty()) mResultAdapter.insertItemsAt(woggInsertPos, woggChunk);
            if (!normalChunk.isEmpty()) mResultAdapter.addItems(normalChunk);
        } else {
            List<Vod> addedForActive = new ArrayList<>();
            for (Vod v : chunk) {
                if (TextUtils.equals(mSelectedSiteKey, resolveSiteKey(v))) addedForActive.add(v);
            }
            if (!addedForActive.isEmpty()) mResultAdapter.addItems(addedForActive);
        }

        if (mAutoFocusFirstResult && mResultAdapter.getItemCount() > 0 && isVisible()) {
            mAutoFocusFirstResult = false;
            mBinding.resultGrid.post(() -> {
                if (!isAdded() || mBinding == null || mResultAdapter.getItemCount() == 0) return;
                mBinding.resultGrid.setSelectedPosition(0);
                mBinding.resultGrid.requestFocus();
            });
        } else if (!woggChunk.isEmpty() && TextUtils.isEmpty(mSelectedSiteKey) && isVisible()
                && getActivity() != null && isDescendantOf(getActivity().getCurrentFocus(), mBinding.resultGrid)
                && mBinding.resultGrid.getSelectedPosition() <= woggChunk.size()) {
            mBinding.resultGrid.post(() -> {
                if (!isAdded() || mBinding == null || mResultAdapter.getItemCount() == 0) return;
                mBinding.resultGrid.setSelectedPosition(0);
            });
        }

        mHandler.removeCallbacks(mStopLoadingRunnable);
        mHandler.postDelayed(mStopLoadingRunnable, 5000L);
    }

    private void cancelPendingSiteFilter() {
        if (mPendingSiteFilter != null) {
            mHandler.removeCallbacks(mPendingSiteFilter);
            mPendingSiteFilter = null;
        }
    }

    private void scheduleSiteFilter(String siteKey) {
        cancelPendingSiteFilter();
        if (TextUtils.equals(mSelectedSiteKey, siteKey)) return;
        mPendingSiteFilter = () -> {
            mPendingSiteFilter = null;
            if (!isAdded() || mBinding == null || !isVisible()) return;
            selectSiteFilter(siteKey);
        };
        mHandler.postDelayed(mPendingSiteFilter, SITE_FILTER_DEBOUNCE_MS);
    }

    private void selectSiteFilter(String siteKey) {
        if (mBinding == null) return;
        if (mBinding.sitePillGrid.isComputingLayout() || mBinding.resultGrid.isComputingLayout()) {
            mBinding.resultGrid.post(() -> selectSiteFilter(siteKey));
            return;
        }
        if (TextUtils.equals(mSelectedSiteKey, siteKey)) return;
        mSelectedSiteKey = siteKey;
        mSitePillAdapter.setActiveSiteKey(mSelectedSiteKey);
        if (TextUtils.isEmpty(siteKey)) {
            mResultAdapter.setItems(mAllResults);
        } else {
            SiteBucket bucket = mBuckets.get(siteKey);
            mResultAdapter.setItems(bucket != null ? bucket.items : new ArrayList<>());
        }
        if (mResultAdapter.getItemCount() > 0) {
            mBinding.resultGrid.setSelectedPosition(0);
        }
    }

    private void loadHistoryKeywords() {
        mHistoryKeywords.clear();
        String raw = Setting.getKeyword();
        if (!TextUtils.isEmpty(raw)) {
            try {
                List<String> parsed = App.gson().fromJson(raw, new TypeToken<List<String>>() {}.getType());
                if (parsed != null) mHistoryKeywords.addAll(parsed);
            } catch (Throwable ignored) {
            }
        }
        refreshHistoryUi();
    }

    private void saveHistoryKeyword(String keyword) {
        mHistoryKeywords.remove(keyword);
        mHistoryKeywords.add(0, keyword);
        while (mHistoryKeywords.size() > 9) mHistoryKeywords.remove(mHistoryKeywords.size() - 1);
        Setting.putKeyword(App.gson().toJson(mHistoryKeywords));
        refreshHistoryUi();
    }

    private void removeHistoryKeyword(String keyword) {
        mHistoryKeywords.remove(keyword);
        Setting.putKeyword(App.gson().toJson(mHistoryKeywords));
        refreshHistoryUi();
    }

    private void refreshHistoryUi() {
        if (mBinding == null) return;
        boolean has = !mHistoryKeywords.isEmpty();
        mBinding.recordLabel.setVisibility(has ? View.VISIBLE : View.GONE);
        mBinding.recordRecycler.setVisibility(has ? View.VISIBLE : View.GONE);
        mRecordAdapter.setItems(mHistoryKeywords);
    }

    private void fetchHotWords() {
        if (mBinding == null) return;
        mBinding.wordLabel.setText("热门搜索");
        List<String> cached = extractWordStrings(Setting.getHot());
        if (!cached.isEmpty()) mWordAdapter.setItems(cached);
        OkHttp.newCall("https://api.web.360kan.com/v1/rank?cat=1", Map.of(HttpHeaders.REFERER, "https://www.360kan.com/rank/general"))
                .enqueue(wordCallback(true));
    }

    private void fetchSuggestWords(String text) {
        if (mBinding == null) return;
        mBinding.wordLabel.setText("猜你想搜");
        try {
            String encoded = URLEncoder.encode(ZhuToPin.get(text), StandardCharsets.UTF_8.name());
            OkHttp.newCall("https://suggest.video.iqiyi.com/?if=mobile&key=" + encoded).enqueue(wordCallback(false));
        } catch (Throwable ignored) {
        }
    }

    private Callback wordCallback(boolean saveHot) {
        return new Callback() {
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String body = response.body() != null ? response.body().string() : "";
                if (TextUtils.isEmpty(body)) return;
                App.post(() -> {
                    if (!isAdded() || mBinding == null) return;
                    Editable ed = mBinding.keyword.getText();
                    boolean inputEmpty = ed == null || ed.toString().trim().isEmpty();
                    if (!saveHot && inputEmpty) return;
                    if (saveHot) Setting.putHot(body);
                    List<String> words = extractWordStrings(body);
                    if (!words.isEmpty()) mWordAdapter.setItems(words);
                });
            }
        };
    }

    private List<String> extractWordStrings(String json) {
        List<String> out = new ArrayList<>();
        if (TextUtils.isEmpty(json)) return out;
        try {
            List<Word.Data> list = Word.objectFrom(json).getData();
            if (list != null) {
                for (Word.Data d : list) {
                    if (d != null && !TextUtils.isEmpty(d.getTitle())) {
                        out.add(d.getTitle());
                        if (out.size() >= 10) break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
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

    private boolean isFirstInRow(RecyclerView rv, View item) {
        int top = item.getTop();
        int left = item.getLeft();
        for (int i = 0; i < rv.getChildCount(); i++) {
            View child = rv.getChildAt(i);
            if (Math.abs(child.getTop() - top) < 8 && child.getLeft() < left) return false;
        }
        return true;
    }

    @Override
    public boolean handleVerticalKey(boolean isDown) {
        if (mBinding == null || getActivity() == null) return false;
        View focused = getActivity().getCurrentFocus();
        if (isDown) {
            if (isDescendantOf(focused, mBinding.sitePillGrid)) {
                if (mPendingSiteFilter != null) {
                    Runnable pending = mPendingSiteFilter;
                    cancelPendingSiteFilter();
                    pending.run();
                }
                if (mResultAdapter.getItemCount() > 0) {
                    mBinding.resultGrid.setSelectedPosition(0);
                    return mBinding.resultGrid.requestFocus();
                }
                return true;
            }
        } else {
            if (isDescendantOf(focused, mBinding.resultGrid)) {
                int pos = mBinding.resultGrid.getSelectedPosition();
                if (pos >= 0 && pos < RESULT_COLUMNS) {
                    if (mBinding.sitePillGrid.getVisibility() == View.VISIBLE && mSitePillAdapter.getItemCount() > 0) {
                        return mBinding.sitePillGrid.requestFocus();
                    }
                    return mBinding.btnSiteScope.requestFocus();
                }
            }
        }
        return false;
    }

    @Override
    public boolean requestContentFocus() {
        if (mBinding == null) return false;
        if (mAutoFocusFirstResult && mResultAdapter.getItemCount() > 0) {
            mAutoFocusFirstResult = false;
            mBinding.resultGrid.setSelectedPosition(0);
            if (mBinding.resultGrid.requestFocus()) return true;
        }
        if (mLastFocusedView != null && mLastFocusedView.isAttachedToWindow() && mLastFocusedView.isFocusable()) {
            if (mLastFocusedView.requestFocus()) return true;
        }
        if (mResultAdapter.getItemCount() > 0 && !TextUtils.isEmpty(mActiveKeyword)) {
            mBinding.resultGrid.setSelectedPosition(0);
            if (mBinding.resultGrid.requestFocus()) return true;
        }
        View firstKey = mBinding.keyboardGrid.getChildAt(0);
        if (firstKey != null && firstKey.requestFocus()) return true;
        return mBinding.keyword.requestFocus();
    }

    @Override
    public boolean canEnterNavRail() {
        if (mBinding == null || getActivity() == null) return true;
        View focused = getActivity().getCurrentFocus();
        if (focused == null) return true;
        if (focused == mBinding.keyword) {
            return mBinding.keyword.getSelectionStart() <= 0;
        }
        if (focused == mBinding.btnSearch) return true;
        View keyItem = mBinding.keyboardGrid.findContainingItemView(focused);
        if (keyItem != null) {
            int pos = mBinding.keyboardGrid.getChildAdapterPosition(keyItem);
            return pos >= 0 && (pos % KEY_COLUMNS == 0);
        }
        View recItem = mBinding.recordRecycler.findContainingItemView(focused);
        if (recItem != null) return isFirstInRow(mBinding.recordRecycler, recItem);
        View wordItem = mBinding.wordRecycler.findContainingItemView(focused);
        if (wordItem != null) return isFirstInRow(mBinding.wordRecycler, wordItem);
        return false;
    }

    @Override
    public boolean onBackPressed() {
        if (mBinding == null || getActivity() == null) return false;
        if (getActivity() instanceof HomeActivity home && home.hasSearchReturnTab()) {
            cancelPendingSiteFilter();
            return false;
        }
        View focused = getActivity().getCurrentFocus();
        if (isDescendantOf(focused, mBinding.rightPane)) {
            View firstKey = mBinding.keyboardGrid.getChildAt(0);
            if (firstKey != null) firstKey.requestFocus();
            else mBinding.keyword.requestFocus();
            return true;
        }
        return false;
    }

    @Override
    public void onSiteChanged() {
        // Multi-site search always queries latest VodConfig searchable sites on demand.
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden) cancelPendingSiteFilter();
    }

    @Override
    public void onDestroyView() {
        cancelPendingSiteFilter();
        mHandler.removeCallbacksAndMessages(null);
        if (mViewModel != null) mViewModel.stopSearch();
        mLastFocusedView = null;
        super.onDestroyView();
    }

    // ---- Lightweight Internal Adapters ----

    private final class KeyAdapter extends RecyclerView.Adapter<KeyAdapter.Holder> {
        interface OnKey {
            void onKey(String k);
        }

        private final OnKey listener;

        KeyAdapter(OnKey listener) {
            this.listener = listener;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterSearchKeyBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            String key = KEYS[position];
            holder.binding.keyText.setText(key);
            holder.binding.keyText.setOnClickListener(v -> listener.onKey(key));
            holder.binding.keyText.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) mLastFocusedView = v;
            });
        }

        @Override
        public int getItemCount() {
            return KEYS.length;
        }

        class Holder extends RecyclerView.ViewHolder {
            final AdapterSearchKeyBinding binding;

            Holder(AdapterSearchKeyBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    private final class PillAdapter extends RecyclerView.Adapter<PillAdapter.Holder> {
        interface OnPillClick {
            void onClick(String text);
        }

        private final OnPillClick onClick;
        @Nullable
        private final OnPillClick onLongClick;
        private final List<String> items = new ArrayList<>();

        PillAdapter(OnPillClick onClick, @Nullable OnPillClick onLongClick) {
            this.onClick = onClick;
            this.onLongClick = onLongClick;
        }

        void setItems(List<String> list) {
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterSearchPillBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            String text = items.get(position);
            holder.binding.pillText.setText(text);
            holder.binding.pillText.setOnClickListener(v -> onClick.onClick(text));
            holder.binding.pillText.setOnLongClickListener(v -> {
                if (onLongClick == null) return false;
                onLongClick.onClick(text);
                return true;
            });
            holder.binding.pillText.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) mLastFocusedView = v;
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final AdapterSearchPillBinding binding;

            Holder(AdapterSearchPillBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    private final class SitePillAdapter extends RecyclerView.Adapter<SitePillAdapter.Holder> {
        interface OnSiteSelect {
            void onSelect(String siteKey);
        }

        private final OnSiteSelect listener;
        private final List<SiteBucket> buckets = new ArrayList<>();
        private int totalCount;
        private String activeSiteKey = "";

        SitePillAdapter(OnSiteSelect listener) {
            this.listener = listener;
            setHasStableIds(true);
        }

        void clear() {
            buckets.clear();
            totalCount = 0;
            activeSiteKey = "";
            notifyDataSetChanged();
        }

        void upsertBucket(SiteBucket bucket, int total, String activeKey) {
            boolean wasEmpty = buckets.isEmpty();
            totalCount = total;
            activeSiteKey = activeKey == null ? "" : activeKey;
            int insertIdx;
            if (bucket.isWogg) {
                insertIdx = 0;
                while (insertIdx < buckets.size() && buckets.get(insertIdx).isWogg) insertIdx++;
                buckets.add(insertIdx, bucket);
            } else {
                insertIdx = buckets.size();
                buckets.add(bucket);
            }
            if (wasEmpty) {
                notifyItemRangeInserted(0, 2);
            } else {
                notifyItemInserted(insertIdx + 1);
                notifyItemChanged(0);
            }
        }

        void updateBucketCount(SiteBucket bucket, int total) {
            totalCount = total;
            int idx = buckets.indexOf(bucket);
            notifyItemChanged(0);
            if (idx >= 0) notifyItemChanged(idx + 1);
        }

        void setActiveSiteKey(String newKey) {
            String prevKey = activeSiteKey;
            activeSiteKey = newKey == null ? "" : newKey;
            notifyKeyChanged(prevKey);
            notifyKeyChanged(activeSiteKey);
        }

        private void notifyKeyChanged(String key) {
            if (buckets.isEmpty()) return;
            if (TextUtils.isEmpty(key)) {
                notifyItemChanged(0);
                return;
            }
            for (int i = 0; i < buckets.size(); i++) {
                if (TextUtils.equals(buckets.get(i).siteKey, key)) {
                    notifyItemChanged(i + 1);
                    return;
                }
            }
        }

        @Override
        public long getItemId(int position) {
            if (position == 0) return 0L;
            int idx = position - 1;
            if (idx < 0 || idx >= buckets.size()) return RecyclerView.NO_ID;
            return buckets.get(idx).stableId;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterSearchPillBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            String key;
            String label;
            if (position == 0) {
                key = "";
                label = "全部 (" + totalCount + ")";
            } else {
                SiteBucket b = buckets.get(position - 1);
                key = b.siteKey;
                label = b.cleanName + " (" + b.items.size() + ")";
            }
            holder.binding.pillText.setText(label);
            holder.binding.pillText.setActivated(TextUtils.equals(key, activeSiteKey));
            holder.binding.pillText.setOnClickListener(v -> {
                cancelPendingSiteFilter();
                listener.onSelect(key);
                if (mResultAdapter.getItemCount() > 0 && mBinding != null) {
                    mBinding.resultGrid.setSelectedPosition(0);
                    mBinding.resultGrid.requestFocus();
                }
            });
            holder.binding.pillText.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    mLastFocusedView = v;
                    scheduleSiteFilter(key);
                }
            });
        }

        @Override
        public int getItemCount() {
            return buckets.isEmpty() ? 0 : buckets.size() + 1;
        }

        class Holder extends RecyclerView.ViewHolder {
            final AdapterSearchPillBinding binding;

            Holder(AdapterSearchPillBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    private final class SearchVodAdapter extends RecyclerView.Adapter<SearchVodAdapter.Holder> {
        interface OnVodClick {
            void onClick(Vod item);
        }

        private final OnVodClick listener;
        private final List<Vod> items = new ArrayList<>();

        SearchVodAdapter(OnVodClick listener) {
            this.listener = listener;
        }

        void setItems(List<Vod> list) {
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        void addItems(List<Vod> list) {
            if (list == null || list.isEmpty()) return;
            int start = items.size();
            items.addAll(list);
            notifyItemRangeInserted(start, list.size());
        }

        void insertItemsAt(int index, List<Vod> list) {
            if (list == null || list.isEmpty()) return;
            int pos = Math.max(0, Math.min(index, items.size()));
            items.addAll(pos, list);
            notifyItemRangeInserted(pos, list.size());
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterSearchVodBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            if (position < 0 || position >= items.size()) return;
            Vod item = items.get(position);
            holder.binding.name.setText(item.getName());
            String cleanSite = TitleCleaner.cleanSiteName(item.getSiteName());
            holder.binding.site.setText(cleanSite);
            holder.binding.site.setVisibility(TextUtils.isEmpty(cleanSite) ? View.GONE : View.VISIBLE);
            String cleanRemark = TitleCleaner.cleanRemarks(item.getRemarks());
            holder.binding.remark.setText(cleanRemark);
            holder.binding.remark.setVisibility(TextUtils.isEmpty(cleanRemark) ? View.GONE : View.VISIBLE);
            holder.binding.getRoot().setOnClickListener(v -> listener.onClick(item));
            FocusAnimator.bind(holder.binding.getRoot(), holder.binding.name, 1.07f, ResUtil.dp2px(10), () -> {
                if (getActivity() != null) mLastFocusedView = getActivity().getCurrentFocus();
            });
            ImgUtil.load(item.getName(), item.getPic(), holder.binding.image);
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
            final AdapterSearchVodBinding binding;

            Holder(AdapterSearchVodBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
