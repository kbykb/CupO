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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import okhttp3.Call;
import okhttp3.Response;

public class CinemaSearchFragment extends BaseFragment implements CupoPageFragment {

    private static final int KEY_COLUMNS = 6;
    private static final int RESULT_COLUMNS = 4;
    private static final long AUTO_SEARCH_DEBOUNCE_MS = 350L;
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
    private Runnable mPendingAutoSearch;
    private Call mActiveWordCall;
    private int mWordEpoch = 0;
    private int mSearchEpoch = 0;
    private final List<String> mHistoryKeywords = new ArrayList<>();
    private final List<String> mSuggestWords = new ArrayList<>();
    private final List<Vod> mAllResults = new ArrayList<>();
    private final Map<String, SiteBucket> mBuckets = new LinkedHashMap<>();
    private String mSelectedSiteKey = "";
    private String mRawInputKeyword = "";
    private String mActiveKeyword = "";
    private String mSuggestSourceQuery = "";
    private String mPendingExternalKeyword = "";
    private int mWoggResultCount = 0;
    private long mNextBucketId = 1L;
    private boolean mSearchInFlight = false;
    private boolean mSearchCompleted = false;
    private boolean mTriedSuggestFallback = false;
    private boolean mAutoFocusFirstResult = false;
    private boolean mSuppressInputDebounce = false;
    private View mLastFocusedView;
    private View mLastKeyboardView;
    private final Runnable mStopLoadingRunnable = () -> {
        if (mBinding == null) return;
        mSearchInFlight = false;
        mSearchCompleted = true;
        if (mAllResults.isEmpty() && !TextUtils.isEmpty(mActiveKeyword)) {
            if (trySuggestFallbackIfNeeded()) return;
            mBinding.loadingBar.setVisibility(View.GONE);
            mAutoFocusFirstResult = false;
            showNoResultState();
            if (isVisible() && getActivity() != null && getActivity().getCurrentFocus() == null) {
                focusKeyboardPos(0);
            }
        } else {
            mBinding.loadingBar.setVisibility(View.GONE);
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
        FocusAnimator.bindButton(mBinding.btnSearch, () -> mLastFocusedView = mBinding.btnSearch);
        FocusAnimator.bindButton(mBinding.btnBackspace, () -> mLastFocusedView = mBinding.btnBackspace);
        FocusAnimator.bindButton(mBinding.btnClear, () -> mLastFocusedView = mBinding.btnClear);
        FocusAnimator.bindButton(mBinding.btnRemote, () -> mLastFocusedView = mBinding.btnRemote);
        FocusAnimator.bindButton(mBinding.btnSiteScope, () -> mLastFocusedView = mBinding.btnSiteScope);

        mBinding.btnSearch.setOnClickListener(v -> triggerManualSearch());
        mBinding.btnBackspace.setOnClickListener(v -> onBackspace());
        mBinding.btnClear.setOnClickListener(v -> onClearInput());
        mBinding.btnRemote.setOnClickListener(v -> PushActivity.start(requireActivity(), 1));
        mBinding.btnSiteScope.setOnClickListener(v -> SiteDialog.create(requireActivity()).search().show());

        mBinding.keyword.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) mLastFocusedView = v;
        });
        mBinding.keyword.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                triggerManualSearch();
                return true;
            }
            return false;
        });
        mBinding.keyword.addTextChangedListener(new CustomTextListener() {
            @Override
            public void afterTextChanged(Editable s) {
                if (mSuppressInputDebounce || mBinding == null) return;
                String text = s == null ? "" : s.toString().trim();
                onKeywordTextChanged(text);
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
        mBinding.sitePillGrid.setFocusScrollStrategy(HorizontalGridView.FOCUS_SCROLL_ITEM);
        mBinding.sitePillGrid.setWindowAlignment(HorizontalGridView.WINDOW_ALIGN_NO_EDGE);
        mBinding.sitePillGrid.setWindowAlignmentOffset(0);
        mBinding.sitePillGrid.setWindowAlignmentOffsetPercent(HorizontalGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        mBinding.sitePillGrid.setAdapter(mSitePillAdapter);

        mResultAdapter = new SearchVodAdapter(item -> {
            if (!TextUtils.isEmpty(mActiveKeyword)) saveHistoryKeyword(mActiveKeyword);
            VideoActivity.start(requireActivity(), item.getSiteKey(), item.getId(), item.getName(), item.getPic());
        });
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
    }

    public void search(@Nullable String rawKeyword) {
        String kw = rawKeyword == null ? "" : rawKeyword.trim();
        if (TextUtils.isEmpty(kw)) return;
        if (mBinding == null) {
            mPendingExternalKeyword = kw;
            return;
        }
        cancelPendingAutoSearch();
        setKeywordSilently(kw);
        Util.hideKeyboard(mBinding.keyword);
        refreshHistoryUi();
        mRawInputKeyword = kw;
        mTriedSuggestFallback = false;
        fetchSuggestWords(kw);
        executeSearch(kw, true, true, null, false);
    }

    public void triggerManualSearch() {
        if (mBinding == null) return;
        cancelPendingAutoSearch();
        Editable ed = mBinding.keyword.getText();
        String kw = ed == null ? "" : ed.toString().trim();
        if (TextUtils.isEmpty(kw)) {
            Notify.show("请输入影片关键词");
            return;
        }
        Util.hideKeyboard(mBinding.keyword);
        if (!TextUtils.equals(mSuggestSourceQuery, kw)) {
            fetchSuggestWords(kw);
        }
        if (TextUtils.equals(mRawInputKeyword, kw)) {
            if (!mAllResults.isEmpty()) {
                saveHistoryKeyword(!TextUtils.isEmpty(mActiveKeyword) ? mActiveKeyword : kw);
                focusFirstResult();
                return;
            }
            if (mSearchInFlight) {
                saveHistoryKeyword(kw);
                mAutoFocusFirstResult = true;
                return;
            }
        }
        mRawInputKeyword = kw;
        mTriedSuggestFallback = false;
        executeSearch(kw, true, true, null, false);
    }

    private void setKeywordSilently(String kw) {
        mSuppressInputDebounce = true;
        try {
            mBinding.keyword.setText(kw);
            mBinding.keyword.setSelection(kw.length());
        } finally {
            mSuppressInputDebounce = false;
        }
    }

    private void onKeywordTextChanged(String text) {
        cancelPendingAutoSearch();
        mAutoFocusFirstResult = false;
        refreshHistoryUi();
        if (TextUtils.isEmpty(text)) {
            resetSearchResultsState();
            fetchHotWords();
            return;
        }
        final String query = text;
        mPendingAutoSearch = () -> {
            mPendingAutoSearch = null;
            if (!isAdded() || mBinding == null || !isVisible()) return;
            Editable ed = mBinding.keyword.getText();
            String latest = ed == null ? "" : ed.toString().trim();
            if (!TextUtils.equals(query, latest) || TextUtils.isEmpty(latest)) return;
            mRawInputKeyword = latest;
            mTriedSuggestFallback = false;
            fetchSuggestWords(latest);
            executeSearch(latest, false, false, null, false);
        };
        mHandler.postDelayed(mPendingAutoSearch, AUTO_SEARCH_DEBOUNCE_MS);
    }

    private void cancelPendingAutoSearch() {
        if (mPendingAutoSearch != null) {
            mHandler.removeCallbacks(mPendingAutoSearch);
            mPendingAutoSearch = null;
        }
    }

    private void cancelActiveWordCall() {
        mWordEpoch++;
        if (mActiveWordCall != null) {
            mActiveWordCall.cancel();
            mActiveWordCall = null;
        }
    }

    private void onBackspace() {
        mAutoFocusFirstResult = false;
        Editable ed = mBinding.keyword.getText();
        if (ed == null || ed.length() == 0) return;
        ed.delete(ed.length() - 1, ed.length());
    }

    private void onClearInput() {
        cancelPendingAutoSearch();
        setKeywordSilently("");
        resetSearchResultsState();
        refreshHistoryUi();
        fetchHotWords();
    }

    private void resetSearchResultsState() {
        cancelPendingSiteFilter();
        mAutoFocusFirstResult = false;
        mSearchInFlight = false;
        mSearchCompleted = false;
        mTriedSuggestFallback = false;
        mWoggResultCount = 0;
        mRawInputKeyword = "";
        mActiveKeyword = "";
        mSuggestSourceQuery = "";
        mSuggestWords.clear();
        mSearchEpoch = mViewModel != null ? mViewModel.stopSearch() : mSearchEpoch + 1;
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
        mBinding.emptySub.setText("点首字母自动防抖实时搜片与联想，右键直达右侧海报墙");
        mBinding.emptyState.setVisibility(View.VISIBLE);
    }

    private void executeSearch(String keyword, boolean autoFocusFirst, boolean saveHistory, @Nullable String customTitle, boolean isFallback) {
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
            if (autoFocusFirst) Notify.show("当前未配置可搜索站源，请先在设置中配置片源");
            return;
        }

        cancelPendingSiteFilter();
        mHandler.removeCallbacks(mStopLoadingRunnable);
        if (!isFallback) mRawInputKeyword = keyword;
        mActiveKeyword = keyword;
        mSelectedSiteKey = "";
        mWoggResultCount = 0;
        mSearchInFlight = true;
        mSearchCompleted = false;
        mAutoFocusFirstResult = autoFocusFirst;
        mAllResults.clear();
        mBuckets.clear();
        mResultAdapter.setItems(new ArrayList<>());
        mSitePillAdapter.clear();
        mBinding.sitePillGrid.setVisibility(View.GONE);

        if (saveHistory) saveHistoryKeyword(keyword);
        mBinding.resultTitle.setText(TextUtils.isEmpty(customTitle) ? ("搜索「" + keyword + "」") : customTitle);
        mBinding.resultCount.setText("正在聚合 " + sites.size() + " 个站源...");
        mBinding.loadingBar.setVisibility(View.VISIBLE);
        mBinding.emptyTitle.setText(isFallback ? ("首字母未直接命中，正在联想搜「" + keyword + "」...") : ("正在跨站高速检索「" + keyword + "」..."));
        mBinding.emptySub.setText("结果将按站源实时流式呈现，无需等待全部完成");
        mBinding.emptyState.setVisibility(View.VISIBLE);

        mSearchEpoch = mViewModel.searchContentStream(sites, keyword, false, new SiteViewModel.SearchStreamCallback() {
            @Override
            public void onChunk(int epoch, Result result) {
                onSearchChunk(epoch, result);
            }

            @Override
            public void onComplete(int epoch) {
                onSearchComplete(epoch);
            }
        });
        mHandler.postDelayed(mStopLoadingRunnable, 12000L);
    }

    private void showNoResultState() {
        if (mBinding == null) return;
        mBinding.emptyTitle.setText("未找到「" + mActiveKeyword + "」相关片源");
        mBinding.emptySub.setText("试试点击左侧「猜你想搜」中文片名、精简关键词或切换搜索站源");
        mBinding.emptyState.setVisibility(View.VISIBLE);
    }

    private void onSearchComplete(int epoch) {
        if (!isAdded() || mBinding == null || epoch != mSearchEpoch) return;
        mSearchInFlight = false;
        mSearchCompleted = true;
        mHandler.removeCallbacks(mStopLoadingRunnable);
        if (mAllResults.isEmpty() && !TextUtils.isEmpty(mActiveKeyword)) {
            if (trySuggestFallbackIfNeeded()) return;
            mBinding.loadingBar.setVisibility(View.GONE);
            mAutoFocusFirstResult = false;
            showNoResultState();
        } else {
            mBinding.loadingBar.setVisibility(View.GONE);
        }
    }

    private boolean trySuggestFallbackIfNeeded() {
        if (mTriedSuggestFallback || !mAllResults.isEmpty()) return false;
        if (!isPureAsciiInitials(mRawInputKeyword)) return false;
        if (!TextUtils.equals(mSuggestSourceQuery, mRawInputKeyword)) return false;
        String topChinese = findTopChineseSuggestion(mSuggestWords);
        if (TextUtils.isEmpty(topChinese) || TextUtils.equals(topChinese, mActiveKeyword)) return false;
        mTriedSuggestFallback = true;
        boolean keepAutoFocus = mAutoFocusFirstResult;
        executeSearch(topChinese, keepAutoFocus, false, "联想「" + topChinese + "」(" + mRawInputKeyword + ")", true);
        return true;
    }

    private static boolean isPureAsciiInitials(@Nullable String text) {
        if (TextUtils.isEmpty(text) || text.length() < 2) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) return false;
        }
        return true;
    }

    @Nullable
    private static String findTopChineseSuggestion(List<String> words) {
        if (words == null || words.isEmpty()) return null;
        for (String w : words) {
            if (containsCjk(w)) return w;
        }
        return null;
    }

    private static boolean containsCjk(@Nullable String text) {
        if (TextUtils.isEmpty(text)) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') return true;
        }
        return false;
    }

    private String resolveSiteKey(Vod item) {
        String key = item.getSiteKey();
        if (!TextUtils.isEmpty(key)) return key;
        String name = item.getSiteName();
        return TextUtils.isEmpty(name) ? "unknown_site" : name;
    }

    private void onSearchChunk(int epoch, @Nullable Result result) {
        if (!isAdded() || mBinding == null || epoch != mSearchEpoch || result == null || result.getList().isEmpty() || TextUtils.isEmpty(mActiveKeyword)) return;
        if (mBinding.resultGrid.isComputingLayout() || mBinding.sitePillGrid.isComputingLayout()) {
            mBinding.resultGrid.post(() -> onSearchChunk(epoch, result));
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
            final int targetEpoch = epoch;
            mBinding.resultGrid.post(() -> {
                if (!isAdded() || mBinding == null || !isVisible() || mSearchEpoch != targetEpoch || mResultAdapter.getItemCount() == 0) return;
                View current = getActivity() != null ? getActivity().getCurrentFocus() : null;
                if (isDescendantOf(current, mBinding.keyboardGrid)) return;
                focusFirstResult();
            });
        } else if (!woggChunk.isEmpty() && TextUtils.isEmpty(mSelectedSiteKey) && isVisible()
                && getActivity() != null && isDescendantOf(getActivity().getCurrentFocus(), mBinding.resultGrid)
                && mBinding.resultGrid.getSelectedPosition() <= woggChunk.size()) {
            final int targetEpoch = epoch;
            mBinding.resultGrid.post(() -> {
                if (!isAdded() || mBinding == null || mSearchEpoch != targetEpoch || mResultAdapter.getItemCount() == 0) return;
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
        Editable ed = mBinding.keyword.getText();
        boolean typing = ed != null && !TextUtils.isEmpty(ed.toString().trim());
        boolean showHistory = !typing && !mHistoryKeywords.isEmpty();
        if (!showHistory && getActivity() != null && isDescendantOf(getActivity().getCurrentFocus(), mBinding.recordRecycler)) {
            mBinding.btnSearch.requestFocus();
        }
        mBinding.recordLabel.setVisibility(showHistory ? View.VISIBLE : View.GONE);
        mBinding.recordRecycler.setVisibility(showHistory ? View.VISIBLE : View.GONE);
        mRecordAdapter.setItems(mHistoryKeywords);
    }

    private void fetchHotWords() {
        if (mBinding == null) return;
        cancelActiveWordCall();
        final int epoch = mWordEpoch;
        mSuggestSourceQuery = "";
        mSuggestWords.clear();
        mBinding.wordLabel.setText("热门搜索");
        List<String> cached = extractWordStrings(Setting.getHot());
        if (!cached.isEmpty()) mWordAdapter.setItems(cached);
        Call call = OkHttp.newCall("https://api.web.360kan.com/v1/rank?cat=1", Map.of(HttpHeaders.REFERER, "https://www.360kan.com/rank/general"));
        mActiveWordCall = call;
        call.enqueue(wordCallback(true, "", epoch));
    }

    private void fetchSuggestWords(String text) {
        if (mBinding == null) return;
        String clean = text == null ? "" : text.trim();
        if (TextUtils.isEmpty(clean)) {
            fetchHotWords();
            return;
        }
        cancelActiveWordCall();
        final int epoch = mWordEpoch;
        mBinding.wordLabel.setText("猜你想搜");
        try {
            String normalized = ZhuToPin.get(clean).toLowerCase(Locale.ROOT);
            String encoded = URLEncoder.encode(normalized, StandardCharsets.UTF_8.name());
            Call call = OkHttp.newCall("https://suggest.video.iqiyi.com/?if=mobile&key=" + encoded);
            mActiveWordCall = call;
            call.enqueue(wordCallback(false, clean, epoch));
        } catch (Throwable ignored) {
        }
    }

    private Callback wordCallback(boolean saveHot, String sourceQuery, int epoch) {
        return new Callback() {
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String body = response.body() != null ? response.body().string() : "";
                if (TextUtils.isEmpty(body)) return;
                App.post(() -> {
                    if (!isAdded() || mBinding == null || epoch != mWordEpoch) return;
                    Editable ed = mBinding.keyword.getText();
                    String current = ed == null ? "" : ed.toString().trim();
                    if (!saveHot && !TextUtils.equals(current, sourceQuery)) return;
                    if (saveHot && !TextUtils.isEmpty(current)) return;
                    if (saveHot) Setting.putHot(body);
                    List<String> words = extractWordStrings(body);
                    if (saveHot) {
                        if (!words.isEmpty()) mWordAdapter.setItems(words);
                    } else {
                        mSuggestSourceQuery = sourceQuery;
                        mSuggestWords.clear();
                        mSuggestWords.addAll(words);
                        mWordAdapter.setItems(words);
                        mBinding.wordLabel.setText(words.isEmpty() ? "暂无首字母联想" : "猜你想搜 · 点选中文片名");
                        if (mSearchCompleted && mAllResults.isEmpty() && TextUtils.equals(mRawInputKeyword, sourceQuery)) {
                            trySuggestFallbackIfNeeded();
                        }
                    }
                });
            }
        };
    }

    private List<String> extractWordStrings(String json) {
        Set<String> dedup = new LinkedHashSet<>();
        if (TextUtils.isEmpty(json)) return new ArrayList<>();
        try {
            List<Word.Data> list = Word.objectFrom(json).getData();
            if (list != null) {
                for (Word.Data d : list) {
                    if (d != null && !TextUtils.isEmpty(d.getTitle())) {
                        String title = d.getTitle().trim();
                        if (!TextUtils.isEmpty(title)) {
                            dedup.add(title);
                            if (dedup.size() >= 10) break;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new ArrayList<>(dedup);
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

    private boolean isLastInRow(RecyclerView rv, View item) {
        int top = item.getTop();
        int right = item.getRight();
        for (int i = 0; i < rv.getChildCount(); i++) {
            View child = rv.getChildAt(i);
            if (Math.abs(child.getTop() - top) < 8 && child.getRight() > right) return false;
        }
        return true;
    }

    private boolean isFirstRow(RecyclerView rv, View item) {
        if (rv.getChildCount() == 0) return true;
        int minTop = Integer.MAX_VALUE;
        for (int i = 0; i < rv.getChildCount(); i++) {
            minTop = Math.min(minTop, rv.getChildAt(i).getTop());
        }
        return Math.abs(item.getTop() - minTop) < 8;
    }

    private boolean isLastRow(RecyclerView rv, View item) {
        if (rv.getChildCount() == 0) return true;
        int maxTop = Integer.MIN_VALUE;
        for (int i = 0; i < rv.getChildCount(); i++) {
            maxTop = Math.max(maxTop, rv.getChildAt(i).getTop());
        }
        return Math.abs(item.getTop() - maxTop) < 8;
    }

    @Nullable
    private View findNearestInLastRow(RecyclerView rv, int targetLeft) {
        if (rv.getChildCount() == 0) return null;
        int maxTop = Integer.MIN_VALUE;
        for (int i = 0; i < rv.getChildCount(); i++) {
            maxTop = Math.max(maxTop, rv.getChildAt(i).getTop());
        }
        View nearest = null;
        int minDist = Integer.MAX_VALUE;
        for (int i = 0; i < rv.getChildCount(); i++) {
            View child = rv.getChildAt(i);
            if (Math.abs(child.getTop() - maxTop) < 8) {
                int dist = Math.abs(child.getLeft() - targetLeft);
                if (dist < minDist) {
                    minDist = dist;
                    nearest = child;
                }
            }
        }
        return nearest;
    }

    @Nullable
    private View findKeyboardView(int pos) {
        if (mBinding == null || pos < 0 || pos >= KEYS.length) return null;
        RecyclerView.ViewHolder vh = mBinding.keyboardGrid.findViewHolderForAdapterPosition(pos);
        if (vh != null) return vh.itemView;
        return pos < mBinding.keyboardGrid.getChildCount() ? mBinding.keyboardGrid.getChildAt(pos) : null;
    }

    private boolean focusKeyboardPos(int pos) {
        View target = findKeyboardView(pos);
        return target != null && target.requestFocus();
    }

    private boolean focusKeyboardBottomRow(int targetLeft) {
        int lastRowStart = KEYS.length - KEY_COLUMNS;
        View nearest = null;
        int minDist = Integer.MAX_VALUE;
        for (int p = lastRowStart; p < KEYS.length; p++) {
            View child = findKeyboardView(p);
            if (child == null) continue;
            int dist = Math.abs(child.getLeft() - targetLeft);
            if (dist < minDist) {
                minDist = dist;
                nearest = child;
            }
        }
        if (nearest != null && nearest.requestFocus()) return true;
        return focusKeyboardPos(lastRowStart);
    }

    private boolean focusFirstVisiblePill() {
        if (mBinding.recordRecycler.getVisibility() == View.VISIBLE && mRecordAdapter.getItemCount() > 0) {
            View first = mBinding.recordRecycler.getChildAt(0);
            if (first != null && first.requestFocus()) return true;
        }
        if (mBinding.wordRecycler.getVisibility() == View.VISIBLE && mWordAdapter.getItemCount() > 0) {
            View first = mBinding.wordRecycler.getChildAt(0);
            if (first != null && first.requestFocus()) return true;
        }
        return false;
    }

    private boolean focusFirstResult() {
        if (mBinding == null || mResultAdapter.getItemCount() == 0) return false;
        mBinding.resultGrid.setSelectedPosition(0);
        return mBinding.resultGrid.requestFocus();
    }

    private boolean focusRightPane() {
        if (mBinding == null) return false;
        if (mResultAdapter.getItemCount() > 0) {
            if (mBinding.resultGrid.getSelectedPosition() < 0) {
                mBinding.resultGrid.setSelectedPosition(0);
            }
            if (mBinding.resultGrid.requestFocus()) return true;
        }
        if (mBinding.sitePillGrid.getVisibility() == View.VISIBLE && mSitePillAdapter.getItemCount() > 0) {
            if (mBinding.sitePillGrid.requestFocus()) return true;
        }
        return mBinding.btnSiteScope.requestFocus();
    }

    private boolean focusKeyboardFromRight() {
        if (mBinding == null) return false;
        if (mLastKeyboardView != null && mLastKeyboardView.isAttachedToWindow() && mLastKeyboardView.isFocusable()) {
            if (mLastKeyboardView.requestFocus()) return true;
        }
        if (focusKeyboardPos(KEY_COLUMNS - 1)) return true;
        if (focusKeyboardPos(0)) return true;
        return mBinding.btnRemote.requestFocus();
    }

    @Override
    public boolean handleVerticalKey(boolean isDown) {
        if (mBinding == null || getActivity() == null) return false;
        View focused = getActivity().getCurrentFocus();
        if (focused == null) return false;
        if (isDown) {
            if (focused == mBinding.keyword) {
                return mBinding.btnSearch.requestFocus();
            }
            if (focused == mBinding.btnSearch) return focusKeyboardPos(0);
            if (focused == mBinding.btnBackspace) return focusKeyboardPos(2);
            if (focused == mBinding.btnClear) return focusKeyboardPos(3);
            if (focused == mBinding.btnRemote) return focusKeyboardPos(5);
            View keyItem = mBinding.keyboardGrid.findContainingItemView(focused);
            if (keyItem != null) {
                int pos = mBinding.keyboardGrid.getChildAdapterPosition(keyItem);
                if (pos >= 0 && pos + KEY_COLUMNS < KEYS.length) {
                    return focusKeyboardPos(pos + KEY_COLUMNS);
                }
                focusFirstVisiblePill();
                return true;
            }
            View recItem = mBinding.recordRecycler.findContainingItemView(focused);
            if (recItem != null && isLastRow(mBinding.recordRecycler, recItem)) {
                if (mBinding.wordRecycler.getVisibility() == View.VISIBLE && mWordAdapter.getItemCount() > 0) {
                    View first = mBinding.wordRecycler.getChildAt(0);
                    if (first != null && first.requestFocus()) return true;
                }
                return true;
            }
            View wordItem = mBinding.wordRecycler.findContainingItemView(focused);
            if (wordItem != null && isLastRow(mBinding.wordRecycler, wordItem)) {
                return true;
            }
            if (focused == mBinding.btnSiteScope) {
                if (mBinding.sitePillGrid.getVisibility() == View.VISIBLE && mSitePillAdapter.getItemCount() > 0) {
                    return mBinding.sitePillGrid.requestFocus();
                }
                if (mResultAdapter.getItemCount() > 0) return focusFirstResult();
                return true;
            }
            if (isDescendantOf(focused, mBinding.sitePillGrid)) {
                if (mPendingSiteFilter != null) {
                    Runnable pending = mPendingSiteFilter;
                    cancelPendingSiteFilter();
                    pending.run();
                }
                if (mResultAdapter.getItemCount() > 0) return focusFirstResult();
                return true;
            }
        } else {
            if (focused == mBinding.keyword) {
                return true;
            }
            if (focused == mBinding.btnSearch || focused == mBinding.btnBackspace
                    || focused == mBinding.btnClear || focused == mBinding.btnRemote) {
                return mBinding.keyword.requestFocus();
            }
            View keyItem = mBinding.keyboardGrid.findContainingItemView(focused);
            if (keyItem != null) {
                int pos = mBinding.keyboardGrid.getChildAdapterPosition(keyItem);
                if (pos >= 0 && pos < KEY_COLUMNS) {
                    if (pos <= 1) return mBinding.btnSearch.requestFocus();
                    if (pos == 2) return mBinding.btnBackspace.requestFocus();
                    if (pos <= 4) return mBinding.btnClear.requestFocus();
                    return mBinding.btnRemote.requestFocus();
                }
                if (pos >= KEY_COLUMNS) {
                    return focusKeyboardPos(pos - KEY_COLUMNS);
                }
                return true;
            }
            View recItem = mBinding.recordRecycler.findContainingItemView(focused);
            if (recItem != null && isFirstRow(mBinding.recordRecycler, recItem)) {
                return focusKeyboardBottomRow(recItem.getLeft());
            }
            View wordItem = mBinding.wordRecycler.findContainingItemView(focused);
            if (wordItem != null && isFirstRow(mBinding.wordRecycler, wordItem)) {
                if (mBinding.recordRecycler.getVisibility() == View.VISIBLE && mRecordAdapter.getItemCount() > 0) {
                    View target = findNearestInLastRow(mBinding.recordRecycler, wordItem.getLeft());
                    if (target != null) {
                        mBinding.pillScroll.smoothScrollTo(0, 0);
                        if (target.requestFocus()) return true;
                    }
                }
                return focusKeyboardBottomRow(wordItem.getLeft());
            }
            if (focused == mBinding.btnSiteScope) {
                return true;
            }
            if (isDescendantOf(focused, mBinding.sitePillGrid)) {
                return mBinding.btnSiteScope.requestFocus();
            }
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
    public boolean handleHorizontalKey(boolean isRight) {
        if (mBinding == null || getActivity() == null) return false;
        View focused = getActivity().getCurrentFocus();
        if (focused == null) return false;
        if (isRight) {
            if (focused == mBinding.keyword) {
                Editable ed = mBinding.keyword.getText();
                int len = ed == null ? 0 : ed.length();
                if (mBinding.keyword.getSelectionEnd() >= len) {
                    return focusRightPane();
                }
                return false;
            }
            if (focused == mBinding.btnSearch) return mBinding.btnBackspace.requestFocus();
            if (focused == mBinding.btnBackspace) return mBinding.btnClear.requestFocus();
            if (focused == mBinding.btnClear) return mBinding.btnRemote.requestFocus();
            if (focused == mBinding.btnRemote) return focusRightPane();
            View keyItem = mBinding.keyboardGrid.findContainingItemView(focused);
            if (keyItem != null) {
                int pos = mBinding.keyboardGrid.getChildAdapterPosition(keyItem);
                if (pos >= 0) {
                    if ((pos % KEY_COLUMNS) == KEY_COLUMNS - 1) return focusRightPane();
                    return focusKeyboardPos(pos + 1);
                }
            }
            View recItem = mBinding.recordRecycler.findContainingItemView(focused);
            if (recItem != null && isLastInRow(mBinding.recordRecycler, recItem)) {
                return focusRightPane();
            }
            View wordItem = mBinding.wordRecycler.findContainingItemView(focused);
            if (wordItem != null && isLastInRow(mBinding.wordRecycler, wordItem)) {
                return focusRightPane();
            }
            if (focused == mBinding.btnSiteScope) return true;
            if (isDescendantOf(focused, mBinding.sitePillGrid)) {
                int pos = mBinding.sitePillGrid.getSelectedPosition();
                if (pos >= mSitePillAdapter.getItemCount() - 1) return true;
            }
            if (isDescendantOf(focused, mBinding.resultGrid)) {
                int pos = mBinding.resultGrid.getSelectedPosition();
                int count = mResultAdapter.getItemCount();
                if (pos >= 0 && ((pos % RESULT_COLUMNS) == RESULT_COLUMNS - 1 || pos >= count - 1)) {
                    return true;
                }
            }
        } else {
            if (focused == mBinding.btnBackspace) return mBinding.btnSearch.requestFocus();
            if (focused == mBinding.btnClear) return mBinding.btnBackspace.requestFocus();
            if (focused == mBinding.btnRemote) return mBinding.btnClear.requestFocus();
            View keyItem = mBinding.keyboardGrid.findContainingItemView(focused);
            if (keyItem != null) {
                int pos = mBinding.keyboardGrid.getChildAdapterPosition(keyItem);
                if (pos >= 0 && (pos % KEY_COLUMNS) > 0) {
                    return focusKeyboardPos(pos - 1);
                }
                return false;
            }
            if (focused == mBinding.btnSiteScope) return mBinding.btnRemote.requestFocus();
            if (isDescendantOf(focused, mBinding.sitePillGrid)) {
                if (mBinding.sitePillGrid.getSelectedPosition() <= 0) {
                    return focusKeyboardFromRight();
                }
                return false;
            }
            if (isDescendantOf(focused, mBinding.resultGrid)) {
                int pos = mBinding.resultGrid.getSelectedPosition();
                if (pos >= 0 && (pos % RESULT_COLUMNS == 0)) {
                    return focusKeyboardFromRight();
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
            if (focusFirstResult()) return true;
        }
        if (mLastFocusedView != null && mLastFocusedView.isAttachedToWindow()
                && mLastFocusedView.isFocusable() && mLastFocusedView.getVisibility() == View.VISIBLE) {
            if (mLastFocusedView.requestFocus()) return true;
        }
        if (mResultAdapter.getItemCount() > 0 && !TextUtils.isEmpty(mActiveKeyword)) {
            if (focusFirstResult()) return true;
        }
        if (focusKeyboardPos(0)) return true;
        if (mBinding.btnSearch.requestFocus()) {
            mBinding.keyboardGrid.post(() -> {
                if (!isAdded() || mBinding == null || !isVisible()) return;
                if (getActivity() != null && getActivity().getCurrentFocus() == mBinding.btnSearch) {
                    focusKeyboardPos(0);
                }
            });
            return true;
        }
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
            if (focusKeyboardFromRight()) return true;
            mBinding.keyword.requestFocus();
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
        if (hidden) {
            cancelPendingSiteFilter();
            cancelPendingAutoSearch();
        }
    }

    @Override
    public void onDestroyView() {
        cancelPendingSiteFilter();
        cancelPendingAutoSearch();
        cancelActiveWordCall();
        mHandler.removeCallbacksAndMessages(null);
        if (mViewModel != null) mViewModel.stopSearch();
        mLastFocusedView = null;
        mLastKeyboardView = null;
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
                if (hasFocus) {
                    mLastFocusedView = v;
                    mLastKeyboardView = v;
                }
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
