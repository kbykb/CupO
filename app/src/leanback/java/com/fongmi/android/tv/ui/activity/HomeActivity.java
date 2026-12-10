package com.fongmi.android.tv.ui.activity;

import android.app.SearchManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewParent;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.splashscreen.SplashScreen;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.Setting;
import com.fongmi.android.tv.Updater;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.config.WallConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.ActivityHomeBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.event.CastEvent;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.impl.BufferCallback;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.impl.ConfigCallback;
import com.fongmi.android.tv.impl.DohCallback;
import com.fongmi.android.tv.impl.LiveCallback;
import com.fongmi.android.tv.impl.SiteCallback;
import com.fongmi.android.tv.impl.SpeedCallback;
import com.fongmi.android.tv.impl.UaCallback;
import com.fongmi.android.tv.player.Source;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.service.DLNARendererService;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.base.CupoPageFragment;
import com.fongmi.android.tv.ui.custom.CupoNavRail;
import com.fongmi.android.tv.ui.dialog.SiteDialog;
import com.fongmi.android.tv.ui.fragment.CinemaBrowseFragment;
import com.fongmi.android.tv.ui.fragment.CinemaHomeFragment;
import com.fongmi.android.tv.ui.fragment.CinemaLibraryFragment;
import com.fongmi.android.tv.ui.fragment.CinemaSearchFragment;
import com.fongmi.android.tv.ui.fragment.CinemaSettingFragment;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.HomeSnapshotCache;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.bean.Doh;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Path;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public class HomeActivity extends BaseActivity implements ConfigCallback, SiteCallback, LiveCallback, DohCallback, UaCallback, BufferCallback, SpeedCallback, CupoNavRail.Listener {

    private static final String TAG_HOME = "cupo_home";
    private static final String TAG_BROWSE = "cupo_browse";
    private static final String TAG_SEARCH = "cupo_search";
    private static final String TAG_LIBRARY = "cupo_library";
    private static final String TAG_SETTING = "cupo_setting";

    private ActivityHomeBinding mBinding;
    private CinemaHomeFragment mHomeFragment;
    private CinemaBrowseFragment mBrowseFragment;
    private CinemaSearchFragment mSearchFragment;
    private CinemaLibraryFragment mLibraryFragment;
    private CinemaSettingFragment mSettingFragment;
    private int mActiveTab = CupoNavRail.TAB_HOME;
    private int mSearchReturnTab = -1;
    private int mConfigPickType;
    private boolean mHasBootSnapshot;
    private boolean mBootSyncPending;
    private String mSnapshotSiteName = "";
    private final Runnable mDeferredSideConfigRunnable = () -> {
        LiveConfig.get().init().load();
        WallConfig.get().init();
    };

    private final ActivityResultLauncher<Intent> mConfigLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() != RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
        setConfig(Config.find("file:/" + FileChooser.getPathFromUri(result.getData().getData()).replace(Path.rootPath(), ""), mConfigPickType));
    });

    private Site getHome() {
        return VodConfig.get().getHome();
    }

    private Config getConfig() {
        return VodConfig.get().getConfig();
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityHomeBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        checkAction(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        DLNARendererService.start(this);
        Updater.create().start(this);
        VodConfig.get().init();
        initFragments();
        bootstrapFromSnapshot();
        initConfig();
        updateRailMeta();
    }

    private void bootstrapFromSnapshot() {
        String savedUrl = VodConfig.getUrl();
        if (TextUtils.isEmpty(savedUrl) && VodConfig.hasSavedUrl()) {
            for (Config c : Config.getAll(0)) {
                if (c != null && !TextUtils.isEmpty(c.getUrl())) {
                    savedUrl = c.getUrl();
                    break;
                }
            }
        }
        if (!TextUtils.isEmpty(savedUrl)) {
            HomeSnapshotCache.Snapshot snap = HomeSnapshotCache.loadSync(savedUrl);
            if (snap != null) {
                mHasBootSnapshot = true;
                mBootSyncPending = true;
                mSnapshotSiteName = snap.siteName == null ? "" : snap.siteName;
                if (mHomeFragment != null) mHomeFragment.applySnapshot(snap);
                if (mBrowseFragment != null) mBrowseFragment.bindSnapshot(snap.siteKey, snap.siteName, snap.result);
                if (!TextUtils.isEmpty(mSnapshotSiteName)) mBinding.navRail.setSiteName(mSnapshotSiteName);
            } else {
                if (mHomeFragment != null) mHomeFragment.showLoadingState();
            }
        } else {
            if (mHomeFragment != null) mHomeFragment.showUnconfiguredState();
        }
    }

    @Override
    protected void initEvent() {
        mBinding.navRail.setListener(this);
    }

    private void initFragments() {
        Fragment fHome = getSupportFragmentManager().findFragmentByTag(TAG_HOME);
        Fragment fBrowse = getSupportFragmentManager().findFragmentByTag(TAG_BROWSE);
        Fragment fSearch = getSupportFragmentManager().findFragmentByTag(TAG_SEARCH);
        Fragment fLibrary = getSupportFragmentManager().findFragmentByTag(TAG_LIBRARY);
        Fragment fSetting = getSupportFragmentManager().findFragmentByTag(TAG_SETTING);

        mHomeFragment = fHome instanceof CinemaHomeFragment ? (CinemaHomeFragment) fHome : new CinemaHomeFragment();
        mBrowseFragment = fBrowse instanceof CinemaBrowseFragment ? (CinemaBrowseFragment) fBrowse : new CinemaBrowseFragment();
        if (fSearch instanceof CinemaSearchFragment) mSearchFragment = (CinemaSearchFragment) fSearch;
        if (fLibrary instanceof CinemaLibraryFragment) mLibraryFragment = (CinemaLibraryFragment) fLibrary;
        if (fSetting instanceof CinemaSettingFragment) mSettingFragment = (CinemaSettingFragment) fSetting;

        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        if (!mHomeFragment.isAdded()) tx.add(R.id.contentContainer, mHomeFragment, TAG_HOME);
        if (!mBrowseFragment.isAdded()) tx.add(R.id.contentContainer, mBrowseFragment, TAG_BROWSE);
        tx.show(mHomeFragment).hide(mBrowseFragment);
        if (mSearchFragment != null && mSearchFragment.isAdded()) tx.hide(mSearchFragment);
        if (mLibraryFragment != null && mLibraryFragment.isAdded()) tx.hide(mLibraryFragment);
        if (mSettingFragment != null && mSettingFragment.isAdded()) tx.hide(mSettingFragment);
        tx.commitNowAllowingStateLoss();
        mActiveTab = CupoNavRail.TAB_HOME;
        mBinding.navRail.setActiveTab(mActiveTab);
    }

    private Fragment ensureTabFragment(int tab, FragmentTransaction tx) {
        switch (tab) {
            case CupoNavRail.TAB_BROWSE:
                return mBrowseFragment;
            case CupoNavRail.TAB_SEARCH:
                if (mSearchFragment == null) mSearchFragment = new CinemaSearchFragment();
                if (!mSearchFragment.isAdded()) tx.add(R.id.contentContainer, mSearchFragment, TAG_SEARCH);
                return mSearchFragment;
            case CupoNavRail.TAB_LIBRARY:
                if (mLibraryFragment == null) mLibraryFragment = new CinemaLibraryFragment();
                if (!mLibraryFragment.isAdded()) tx.add(R.id.contentContainer, mLibraryFragment, TAG_LIBRARY);
                return mLibraryFragment;
            case CupoNavRail.TAB_SETTING:
                if (mSettingFragment == null) mSettingFragment = new CinemaSettingFragment();
                if (!mSettingFragment.isAdded()) tx.add(R.id.contentContainer, mSettingFragment, TAG_SETTING);
                return mSettingFragment;
            default:
                return mHomeFragment;
        }
    }

    private void showTab(int tab) {
        showTab(tab, true);
    }

    private void showTab(int tab, boolean moveFocusToContent) {
        if (tab != CupoNavRail.TAB_SEARCH) mSearchReturnTab = -1;
        if (mActiveTab == tab) {
            if (moveFocusToContent && getActivePage().requestContentFocus()) {
                mBinding.navRail.setExpanded(false);
            }
            return;
        }
        mActiveTab = tab;
        mBinding.navRail.setActiveTab(tab);

        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        Fragment target = ensureTabFragment(tab, tx);
        Fragment[] all = new Fragment[]{mHomeFragment, mBrowseFragment, mSearchFragment, mLibraryFragment, mSettingFragment};
        for (Fragment f : all) {
            if (f != null && f.isAdded() && f != target) tx.hide(f);
        }
        tx.show(target).commitNowAllowingStateLoss();

        if (tab == CupoNavRail.TAB_BROWSE) {
            mBrowseFragment.bindHomeResult(mHomeFragment.getHomeResult());
        } else if (tab == CupoNavRail.TAB_LIBRARY && mLibraryFragment != null) {
            mLibraryFragment.refreshData();
        } else if (tab == CupoNavRail.TAB_SETTING && mSettingFragment != null) {
            mSettingFragment.refreshValues();
        }
        if (moveFocusToContent) {
            mBinding.contentContainer.post(() -> {
                if (getActivePage().requestContentFocus()) {
                    mBinding.navRail.setExpanded(false);
                }
            });
        }
    }

    public void switchToBrowse() {
        showTab(CupoNavRail.TAB_BROWSE);
    }

    public void openSearch(String keyword) {
        if (mActiveTab != CupoNavRail.TAB_SEARCH) {
            mSearchReturnTab = mActiveTab;
        }
        showTab(CupoNavRail.TAB_SEARCH);
        if (mSearchFragment != null && !TextUtils.isEmpty(keyword)) {
            mSearchFragment.search(keyword);
        }
    }

    public boolean hasSearchReturnTab() {
        return mActiveTab == CupoNavRail.TAB_SEARCH && mSearchReturnTab >= 0;
    }

    public void openSetting() {
        showTab(CupoNavRail.TAB_SETTING);
    }

    public ActivityResultLauncher<Intent> prepareConfigLauncher(int type) {
        mConfigPickType = type;
        return mConfigLauncher;
    }

    public void reloadAllConfigs() {
        mHasBootSnapshot = false;
        mBootSyncPending = false;
        mSnapshotSiteName = "";
        HomeSnapshotCache.clearAsync();
        initConfig();
    }

    public void onHomeResultUpdated(Result result) {
        if (mBrowseFragment != null && mBrowseFragment.isAdded()) {
            mBrowseFragment.bindHomeResult(result);
        }
    }

    private CupoPageFragment getActivePage() {
        switch (mActiveTab) {
            case CupoNavRail.TAB_BROWSE:
                return mBrowseFragment;
            case CupoNavRail.TAB_SEARCH:
                return mSearchFragment != null ? mSearchFragment : mHomeFragment;
            case CupoNavRail.TAB_LIBRARY:
                return mLibraryFragment != null ? mLibraryFragment : mHomeFragment;
            case CupoNavRail.TAB_SETTING:
                return mSettingFragment != null ? mSettingFragment : mHomeFragment;
            default:
                return mHomeFragment;
        }
    }

    private void updateRailMeta() {
        List<String> items = Arrays.asList(getHome().getName(), mSnapshotSiteName, getConfig().getName(), getString(R.string.app_name));
        Optional<String> optional = items.stream().filter(s -> !TextUtils.isEmpty(s)).findFirst();
        mBinding.navRail.setSiteName(optional.orElse(getString(R.string.app_name)));
        mBinding.navRail.setLiveVisible(LiveConfig.hasUrl());
        if (mSettingFragment != null && mSettingFragment.isAdded()) {
            mSettingFragment.refreshValues();
        }
    }

    private void initConfig() {
        App.removeCallbacks(mDeferredSideConfigRunnable);
        VodConfig.get().init().load(getCallback());
        App.post(mDeferredSideConfigRunnable, 1500);
    }

    private Callback getCallback() {
        return new Callback() {
            @Override
            public void success() {
                showContent();
            }

            @Override
            public void error(String msg) {
                if (mHasBootSnapshot) {
                    mBootSyncPending = false;
                    if (mHomeFragment != null) mHomeFragment.setBackgroundSyncing(false);
                    if (!TextUtils.isEmpty(msg)) Notify.show(msg);
                    updateRailMeta();
                    checkAction(getIntent());
                } else {
                    if (!TextUtils.isEmpty(msg)) Notify.show(msg);
                    if (mHomeFragment != null) mHomeFragment.onConfigLoadError(msg);
                    showContent();
                }
            }
        };
    }

    private Callback getConfigLoadCallback() {
        return new Callback() {
            @Override
            public void start() {
                Notify.progress(getActivity());
            }

            @Override
            public void success() {
                Notify.dismiss();
                updateRailMeta();
            }

            @Override
            public void error(String msg) {
                Notify.dismiss();
                Notify.show(msg);
            }
        };
    }

    private void showContent() {
        updateRailMeta();
        if (!mHasBootSnapshot && (!VodConfig.hasSavedUrl() || VodConfig.get().getSites().isEmpty())) {
            if (mHomeFragment != null) mHomeFragment.showContentReady();
        }
        checkAction(getIntent());
    }

    private void checkAction(Intent intent) {
        if (intent == null) return;
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            VideoActivity.push(this, intent.getStringExtra(Intent.EXTRA_TEXT));
        } else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            PermissionUtil.requestFile(this, allGranted -> checkType(intent));
        } else if (Intent.ACTION_SEARCH.equals(intent.getAction())) {
            String keyword = intent.getStringExtra(SearchManager.QUERY);
            if (!TextUtils.isEmpty(keyword)) openSearch(keyword);
        }
    }

    private void checkType(Intent intent) {
        if ("text/plain".equals(intent.getType()) || UrlUtil.path(intent.getData()).endsWith(".m3u")) {
            loadLive("file:/" + FileChooser.getPathFromUri(intent.getData()));
        } else {
            VideoActivity.push(this, intent.getData().toString());
        }
    }

    private void loadLive(String url) {
        LiveConfig.load(Config.find(url, 1), new Callback() {
            @Override
            public void success() {
                LiveActivity.start(getActivity());
            }
        });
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

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        switch (event.type()) {
            case VOD:
                RefreshEvent.history();
                if (!VodConfig.get().getSites().isEmpty()) RefreshEvent.home();
                updateRailMeta();
                break;
            case COMMON:
                updateRailMeta();
                break;
            case BOOT:
                LiveActivity.start(this);
                break;
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        switch (event.getType()) {
            case HOME:
                boolean silent = mBootSyncPending && mHasBootSnapshot;
                mBootSyncPending = false;
                updateRailMeta();
                if (silent) {
                    if (mHomeFragment != null) mHomeFragment.refreshHome(true);
                } else {
                    if (mBrowseFragment != null) mBrowseFragment.onSiteChanged();
                    if (mHomeFragment != null) mHomeFragment.refreshHome(false);
                }
                if (mLibraryFragment != null && mLibraryFragment.isAdded()) mLibraryFragment.refreshData();
                break;
            case HISTORY:
                if (mHomeFragment != null) mHomeFragment.refreshHistory(false);
                if (mLibraryFragment != null && mLibraryFragment.isAdded()) mLibraryFragment.refreshData();
                break;
            case KEEP:
                if (mLibraryFragment != null && mLibraryFragment.isAdded()) mLibraryFragment.refreshData();
                break;
            case SIZE:
                if (mHomeFragment != null) {
                    mHomeFragment.refreshHome();
                    mHomeFragment.refreshHistory(true);
                }
                break;
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        switch (event.type()) {
            case SEARCH:
                openSearch(event.text());
                break;
            case PUSH:
                VideoActivity.push(this, event.text());
                break;
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onCastEvent(CastEvent event) {
        if (VodConfig.get().getConfig().equals(event.config())) {
            VideoActivity.cast(this, event.history().save(VodConfig.getCid()));
        } else {
            VodConfig.load(event.config(), getCallback(event));
        }
    }

    private Callback getCallback(CastEvent event) {
        return new Callback() {
            @Override
            public void success() {
                onCastEvent(event);
            }

            @Override
            public void error(String msg) {
                Notify.show(msg);
            }
        };
    }

    // ---- CupoNavRail.Listener ----

    @Override
    public void onSelectTab(int tab) {
        if (tab != CupoNavRail.TAB_SEARCH) mSearchReturnTab = -1;
        showTab(tab, true);
    }

    @Override
    public void onFocusTab(int tab) {
        if (tab != CupoNavRail.TAB_SEARCH) mSearchReturnTab = -1;
        showTab(tab, false);
    }

    @Override
    public void onOpenLive() {
        LiveActivity.start(this);
    }

    @Override
    public void onOpenSiteDialog() {
        SiteDialog.create(this).show();
    }

    @Override
    public void onRefreshSite() {
        mHasBootSnapshot = false;
        mBootSyncPending = false;
        mSnapshotSiteName = "";
        HomeSnapshotCache.clearAsync();
        if (mHomeFragment != null) mHomeFragment.refreshHome(false);
    }

    // ---- Dialog Callbacks (Config / Site / Live / DoH / UA / Buffer / Speed) ----

    @Override
    public void setConfig(Config config) {
        if (config.getUrl().startsWith("file")) {
            PermissionUtil.requestFile(this, allGranted -> loadConfig(config));
        } else {
            loadConfig(config);
        }
    }

    private void loadConfig(Config config) {
        switch (config.getType()) {
            case 0:
                mHasBootSnapshot = false;
                mBootSyncPending = false;
                mSnapshotSiteName = "";
                HomeSnapshotCache.clearAsync();
                VodConfig.load(config, getConfigLoadCallback());
                break;
            case 1:
                LiveConfig.load(config, getConfigLoadCallback());
                break;
            case 2:
                Setting.putWall(0);
                WallConfig.load(config, getConfigLoadCallback());
                break;
        }
    }

    @Override
    public void setSite(Site item) {
        mHasBootSnapshot = false;
        mBootSyncPending = false;
        mSnapshotSiteName = "";
        HomeSnapshotCache.clearAsync();
        VodConfig.get().setHome(item);
        updateRailMeta();
    }

    @Override
    public void setLive(Live item) {
        LiveConfig.get().setHome(item);
        updateRailMeta();
    }

    @Override
    public void setDoh(Doh doh) {
        OkHttp.dns().setDoh(doh);
        Setting.putDoh(doh.toString());
        if (mSettingFragment != null && mSettingFragment.isAdded()) mSettingFragment.refreshValues();
    }

    @Override
    public void setUa(String ua) {
        Setting.putUa(ua);
        if (mSettingFragment != null && mSettingFragment.isAdded()) mSettingFragment.refreshValues();
    }

    @Override
    public void setBuffer(int times) {
        Setting.putBuffer(times);
        if (mSettingFragment != null && mSettingFragment.isAdded()) mSettingFragment.refreshValues();
    }

    @Override
    public void setSpeed(float speed) {
        Setting.putSpeed(speed);
        if (mSettingFragment != null && mSettingFragment.isAdded()) mSettingFragment.refreshValues();
    }

    // ---- Single-Shell 6-Entry D-Pad Focus Loop ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (KeyUtil.isMenuKey(event)) {
            onOpenSiteDialog();
            return true;
        }
        if (KeyUtil.isActionDown(event)) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_SEARCH) {
                if (mActiveTab != CupoNavRail.TAB_SEARCH) {
                    openSearch("");
                } else if (mSearchFragment != null) {
                    mSearchFragment.triggerManualSearch();
                }
                return true;
            }
            View focused = getCurrentFocus();
            if (isDescendantOf(focused, mBinding.navRail)) {
                if (KeyUtil.isRightKey(event)) {
                    mBinding.navRail.cancelPendingFocusTab();
                    int focusedTab = mBinding.navRail.getFocusedTab();
                    if (focusedTab >= 0 && focusedTab != mActiveTab) {
                        showTab(focusedTab, true);
                    } else if (getActivePage().requestContentFocus()) {
                        mBinding.navRail.setExpanded(false);
                    }
                    return true;
                }
            } else if (isDescendantOf(focused, mBinding.contentContainer)) {
                if (KeyUtil.isLeftKey(event)) {
                    if (getActivePage().handleHorizontalKey(false)) return true;
                    if (getActivePage().canEnterNavRail()) {
                        return mBinding.navRail.focusActiveItem();
                    }
                } else if (KeyUtil.isRightKey(event)) {
                    if (getActivePage().handleHorizontalKey(true)) return true;
                } else if (KeyUtil.isDownKey(event) || KeyUtil.isUpKey(event)) {
                    boolean isDown = KeyUtil.isDownKey(event);
                    if (getActivePage().handleVerticalKey(isDown)) return true;
                }
            } else if (focused == null) {
                if (KeyUtil.isLeftKey(event)) {
                    return mBinding.navRail.focusActiveItem();
                }
                if (KeyUtil.isUpKey(event) || KeyUtil.isDownKey(event) || KeyUtil.isRightKey(event)) {
                    if (getActivePage().requestContentFocus()) {
                        mBinding.navRail.setExpanded(false);
                        return true;
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onBackInvoked() {
        View focused = getCurrentFocus();
        if (isDescendantOf(focused, mBinding.navRail)) {
            mBinding.navRail.cancelPendingFocusTab();
            if (mActiveTab == CupoNavRail.TAB_SEARCH && mSearchReturnTab >= 0) {
                int returnTab = mSearchReturnTab;
                mSearchReturnTab = -1;
                showTab(returnTab, true);
            } else if (mActiveTab != CupoNavRail.TAB_HOME) {
                showTab(CupoNavRail.TAB_HOME);
            } else if (PlaybackService.isRunning()) {
                moveTaskToBack(true);
            } else {
                super.onBackInvoked();
            }
            return;
        }
        if (getActivePage().onBackPressed()) return;
        if (mActiveTab == CupoNavRail.TAB_SEARCH && mSearchReturnTab >= 0) {
            int returnTab = mSearchReturnTab;
            mSearchReturnTab = -1;
            showTab(returnTab, true);
            return;
        }
        mBinding.navRail.focusActiveItem();
    }

    @Override
    protected void onDestroy() {
        App.removeCallbacks(mDeferredSideConfigRunnable);
        if (mBinding != null) mBinding.navRail.cancelPendingFocusTab();
        DLNARendererService.stop(this);
        LiveConfig.get().clear();
        VodConfig.get().clear();
        AppDatabase.backup();
        OkHttp.get().clear();
        Source.get().exit();
        Server.get().stop();
        super.onDestroy();
    }
}
