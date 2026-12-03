package com.fongmi.android.tv.ui.fragment;

import android.text.InputType;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.Setting;
import com.fongmi.android.tv.Updater;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.databinding.FragmentCinemaSettingBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.base.CupoPageFragment;
import com.fongmi.android.tv.ui.dialog.BufferDialog;
import com.fongmi.android.tv.ui.dialog.ConfigDialog;
import com.fongmi.android.tv.ui.dialog.DohDialog;
import com.fongmi.android.tv.ui.dialog.HistoryDialog;
import com.fongmi.android.tv.ui.dialog.LiveDialog;
import com.fongmi.android.tv.ui.dialog.RestoreDialog;
import com.fongmi.android.tv.ui.dialog.SiteDialog;
import com.fongmi.android.tv.ui.dialog.SpeedDialog;
import com.fongmi.android.tv.ui.dialog.UaDialog;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.MetaScraper;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;
import com.github.catvod.bean.Doh;
import com.github.catvod.utils.Path;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.text.DecimalFormat;
import java.util.List;

public class CinemaSettingFragment extends BaseFragment implements CupoPageFragment {

    private static final int GROUP_SOURCE = 0;
    private static final int GROUP_PLAYER = 1;
    private static final int GROUP_SCRAPER = 2;
    private static final int GROUP_ABOUT = 3;

    private FragmentCinemaSettingBinding mBinding;
    private final DecimalFormat mSpeedFormat = new DecimalFormat("0.#");
    private String[] mRenderOptions;
    private String[] mScaleOptions;
    private int mActiveGroup = GROUP_SOURCE;
    private View mLastFocusedView;

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentCinemaSettingBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        if (Setting.getBackground() == 2) Setting.putBackground(1);
        mRenderOptions = ResUtil.getStringArray(R.array.select_render);
        mScaleOptions = ResUtil.getStringArray(R.array.select_scale);
        selectGroup(GROUP_SOURCE);
        refreshValues();
    }

    @Override
    protected void initEvent() {
        bindGroup(mBinding.groupSource, GROUP_SOURCE);
        bindGroup(mBinding.groupPlayer, GROUP_PLAYER);
        bindGroup(mBinding.groupScraper, GROUP_SCRAPER);
        bindGroup(mBinding.groupAbout, GROUP_ABOUT);

        // Panel 0: Source & Multi-Repo
        mBinding.cardVodConfig.setOnClickListener(v -> openConfigDialog(0, false));
        mBinding.cardVodConfig.setOnLongClickListener(v -> {
            openConfigDialog(0, true);
            return true;
        });
        mBinding.cardVodHome.setOnClickListener(v -> {
            if (VodConfig.get().getSites().isEmpty()) {
                Notify.show("尚未配置点播站源，请先配置点播接口");
                return;
            }
            SiteDialog.create(requireActivity()).action().show();
        });
        mBinding.cardVodHistory.setOnClickListener(v -> {
            if (Config.getAll(0).isEmpty()) {
                Notify.show("暂无点播历史仓库记录");
                return;
            }
            HistoryDialog.create(requireActivity()).type(0).show();
        });
        mBinding.cardLiveConfig.setOnClickListener(v -> openConfigDialog(1, false));
        mBinding.cardLiveConfig.setOnLongClickListener(v -> {
            openConfigDialog(1, true);
            return true;
        });
        mBinding.cardLiveHome.setOnClickListener(v -> {
            if (LiveConfig.get().getLives().isEmpty()) {
                Notify.show("尚未配置直播源，请先配置直播接口");
                return;
            }
            LiveDialog.create(requireActivity()).action().show();
        });
        mBinding.cardLiveHome.setOnLongClickListener(v -> {
            if (Config.getAll(1).isEmpty()) {
                Notify.show("暂无直播历史接口记录");
                return true;
            }
            HistoryDialog.create(requireActivity()).type(1).show();
            return true;
        });
        mBinding.cardBackup.setOnClickListener(v -> onBackup());
        mBinding.cardRestore.setOnClickListener(v -> onRestore());

        // Panel 1: Player & Decode
        mBinding.cardRender.setOnClickListener(v -> toggleRender());
        mBinding.cardVideoDecode.setOnClickListener(v -> {
            Setting.putVideoPrefer(!Setting.isVideoPrefer());
            refreshPlayerValues();
        });
        mBinding.cardAudioDecode.setOnClickListener(v -> {
            Setting.putAudioPrefer(!Setting.isAudioPrefer());
            refreshPlayerValues();
        });
        mBinding.cardScale.setOnClickListener(v -> {
            int next = (Setting.getScale() + 1) % mScaleOptions.length;
            Setting.putScale(next);
            refreshPlayerValues();
        });
        mBinding.cardBuffer.setOnClickListener(v -> BufferDialog.create(requireActivity()).show());
        mBinding.cardSpeed.setOnClickListener(v -> SpeedDialog.create(requireActivity()).show());
        mBinding.cardDanmaku.setOnClickListener(v -> {
            Setting.putDanmakuLoad(!Setting.isDanmakuLoad());
            refreshPlayerValues();
        });
        mBinding.cardAdblock.setOnClickListener(v -> {
            Setting.putAdblock(!Setting.isAdblock());
            refreshPlayerValues();
        });
        mBinding.cardBackground.setOnClickListener(v -> {
            Setting.putBackground(Setting.isBackgroundOn() ? 0 : 1);
            refreshPlayerValues();
        });
        mBinding.cardUa.setOnClickListener(v -> UaDialog.create(requireActivity()).show());

        // Panel 2: Metadata Scraping (CupO 2.0)
        mBinding.cardDoubanScrape.setOnClickListener(v -> {
            Setting.putDoubanScrape(!Setting.isDoubanScrape());
            refreshScraperValues();
            Notify.show(Setting.isDoubanScrape() ? "已开启豆瓣高清剧照刮削" : "已关闭豆瓣剧照刮削");
        });
        mBinding.cardTmdbToken.setOnClickListener(v -> showTmdbTokenDialog());
        mBinding.cardClearMetaCache.setOnClickListener(v -> MetaScraper.get().clearCache(() -> {
            refreshMetaCacheCount();
            Notify.show("已清空剧照与评分元数据缓存");
        }));

        // Panel 3: Storage & About
        mBinding.cardAppCache.setOnClickListener(v -> onClearAppCache());
        mBinding.cardDoh.setOnClickListener(v -> DohDialog.create(requireActivity()).index(getDohIndex()).show());
        mBinding.cardIncognito.setOnClickListener(v -> {
            Setting.putIncognito(!Setting.isIncognito());
            refreshAboutValues();
        });
        mBinding.cardVersion.setOnClickListener(v -> Updater.create().force().start(requireActivity()));
    }

    private void bindGroup(View groupView, int groupIndex) {
        groupView.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                mLastFocusedView = v;
                selectGroup(groupIndex);
            }
        });
        groupView.setOnClickListener(v -> {
            selectGroup(groupIndex);
            focusFirstCardInActivePanel();
        });
    }

    private void selectGroup(int group) {
        mActiveGroup = group;
        mBinding.groupSource.setActivated(group == GROUP_SOURCE);
        mBinding.groupPlayer.setActivated(group == GROUP_PLAYER);
        mBinding.groupScraper.setActivated(group == GROUP_SCRAPER);
        mBinding.groupAbout.setActivated(group == GROUP_ABOUT);

        mBinding.indSource.setVisibility(group == GROUP_SOURCE ? View.VISIBLE : View.INVISIBLE);
        mBinding.indPlayer.setVisibility(group == GROUP_PLAYER ? View.VISIBLE : View.INVISIBLE);
        mBinding.indScraper.setVisibility(group == GROUP_SCRAPER ? View.VISIBLE : View.INVISIBLE);
        mBinding.indAbout.setVisibility(group == GROUP_ABOUT ? View.VISIBLE : View.INVISIBLE);

        mBinding.panelSource.setVisibility(group == GROUP_SOURCE ? View.VISIBLE : View.GONE);
        mBinding.panelPlayer.setVisibility(group == GROUP_PLAYER ? View.VISIBLE : View.GONE);
        mBinding.panelScraper.setVisibility(group == GROUP_SCRAPER ? View.VISIBLE : View.GONE);
        mBinding.panelAbout.setVisibility(group == GROUP_ABOUT ? View.VISIBLE : View.GONE);
        mBinding.detailScroll.scrollTo(0, 0);

        if (group == GROUP_SCRAPER) refreshMetaCacheCount();
        else if (group == GROUP_ABOUT) refreshAppCacheSize();
    }

    private void focusFirstCardInActivePanel() {
        switch (mActiveGroup) {
            case GROUP_SOURCE:
                mBinding.cardVodConfig.requestFocus();
                break;
            case GROUP_PLAYER:
                mBinding.cardRender.requestFocus();
                break;
            case GROUP_SCRAPER:
                mBinding.cardDoubanScrape.requestFocus();
                break;
            case GROUP_ABOUT:
                mBinding.cardAppCache.requestFocus();
                break;
        }
    }

    private View getActiveGroupView() {
        switch (mActiveGroup) {
            case GROUP_PLAYER:
                return mBinding.groupPlayer;
            case GROUP_SCRAPER:
                return mBinding.groupScraper;
            case GROUP_ABOUT:
                return mBinding.groupAbout;
            default:
                return mBinding.groupSource;
        }
    }

    public void refreshValues() {
        if (mBinding == null) return;
        refreshSourceValues();
        refreshPlayerValues();
        refreshScraperValues();
        refreshAboutValues();
    }

    private void refreshSourceValues() {
        String vodDesc = VodConfig.getDesc();
        mBinding.vodUrlText.setText(TextUtils.isEmpty(vodDesc) ? "未配置（点击扫码或输入地址）" : vodDesc);
        String liveDesc = LiveConfig.getDesc();
        mBinding.liveUrlText.setText(TextUtils.isEmpty(liveDesc) ? "未配置" : liveDesc);
        String cleanHome = TitleCleaner.cleanSiteName(VodConfig.get().getHome().getName());
        mBinding.vodHomeText.setText(TextUtils.isEmpty(cleanHome) ? "未选择" : cleanHome);
    }

    private void refreshPlayerValues() {
        mBinding.renderText.setText(mRenderOptions[Math.min(Setting.getRender(), mRenderOptions.length - 1)]);
        mBinding.videoDecodeText.setText(getSwitch(Setting.isVideoPrefer()));
        mBinding.audioDecodeText.setText(getSwitch(Setting.isAudioPrefer()));
        mBinding.scaleText.setText(mScaleOptions[Math.min(Setting.getScale(), mScaleOptions.length - 1)]);
        mBinding.bufferText.setText(Setting.getBuffer() + "x");
        mBinding.speedText.setText(mSpeedFormat.format(Setting.getSpeed()) + "x");
        mBinding.danmakuText.setText(getSwitch(Setting.isDanmakuLoad()));
        mBinding.adblockText.setText(getSwitch(Setting.isAdblock()));
        mBinding.backgroundText.setText(getSwitch(Setting.isBackgroundOn()));
        String ua = Setting.getUa();
        mBinding.uaText.setText(TextUtils.isEmpty(ua) ? "默认" : ua);
    }

    private void refreshScraperValues() {
        boolean douban = Setting.isDoubanScrape();
        mBinding.doubanText.setText(douban ? "已开启" : "已关闭");
        String token = Setting.getTmdbToken();
        mBinding.tmdbText.setText(TextUtils.isEmpty(token) ? "未配置（使用免 Key 豆瓣）" : "已配置（TMDB + ClearLogo）");
        refreshMetaCacheCount();
    }

    private void refreshMetaCacheCount() {
        MetaScraper.get().getCacheCount(count -> {
            if (isAdded() && mBinding != null) {
                mBinding.metaCacheText.setText("已缓存 " + count + " 条");
            }
        });
    }

    private void refreshAboutValues() {
        mBinding.brandVersionPill.setText("v" + BuildConfig.VERSION_NAME);
        mBinding.versionText.setText("CupO " + BuildConfig.VERSION_NAME);
        mBinding.incognitoText.setText(getSwitch(Setting.isIncognito()));
        List<Doh> dohList = VodConfig.get().getDoh();
        if (!dohList.isEmpty()) {
            mBinding.dohText.setText(dohList.get(getDohIndex()).getName());
        } else {
            mBinding.dohText.setText("系统默认");
        }
        refreshAppCacheSize();
    }

    private void refreshAppCacheSize() {
        FileUtil.getCacheSize(new Callback() {
            @Override
            public void success(String result) {
                if (isAdded() && mBinding != null) {
                    mBinding.appCacheText.setText(result);
                }
            }
        });
    }

    private void openConfigDialog(int type, boolean edit) {
        if (getActivity() instanceof HomeActivity home) {
            ConfigDialog dialog = ConfigDialog.create(home).launcher(home.prepareConfigLauncher(type)).type(type);
            if (edit) dialog.edit();
            dialog.show();
        }
    }

    private void toggleRender() {
        if (Setting.isTunnel() && Setting.getRender() == 0) Setting.putTunnel(false);
        int next = (Setting.getRender() + 1) % mRenderOptions.length;
        Setting.putRender(next);
        refreshPlayerValues();
    }

    private void showTmdbTokenDialog() {
        EditText input = new EditText(requireContext());
        input.setSingleLine(true);
        input.setFocusable(true);
        input.setFocusableInTouchMode(true);
        input.setBackgroundResource(R.drawable.bg_setting_card);
        int pad = ResUtil.dp2px(12);
        input.setPadding(pad, pad, pad, pad);
        input.setTextColor(ResUtil.getColor(R.color.cupo_text_primary));
        input.setHintTextColor(ResUtil.getColor(R.color.cupo_text_tertiary));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setHint("粘贴 TMDB v4 Bearer Token 或 v3 API Key（留空即清除）");
        input.setText(Setting.getTmdbToken());
        input.setSelection(input.getText().length());

        FrameLayout wrapper = new FrameLayout(requireContext());
        int padH = ResUtil.dp2px(20);
        int padV = ResUtil.dp2px(12);
        wrapper.setPadding(padH, padV, padH, padV);
        wrapper.addView(input);

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("TMDB API Token / Key")
                .setMessage("配置后将优先从 TMDB 获取高清横版剧照与透明艺术标题 ClearLogo；留空则自动回退到免 Key 豆瓣刮削。")
                .setView(wrapper)
                .setPositiveButton("保存", (d, w) -> {
                    String value = input.getText() == null ? "" : input.getText().toString().trim();
                    Setting.putTmdbToken(value);
                    refreshScraperValues();
                    Notify.show(TextUtils.isEmpty(value) ? "已清除 TMDB Token" : "已保存 TMDB Token");
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(d -> input.requestFocus());
        dialog.show();
    }

    private void onClearAppCache() {
        Glide.get(requireContext()).clearMemory();
        FileUtil.clearCache(new Callback() {
            @Override
            public void success() {
                refreshAppCacheSize();
                Notify.show("已清除图片与应用缓存");
            }
        });
    }

    private void onBackup() {
        PermissionUtil.requestFile(requireActivity(), allGranted -> AppDatabase.backup(new Callback() {
            @Override
            public void success() {
                Notify.show(R.string.backup_success);
            }

            @Override
            public void error() {
                Notify.show(R.string.backup_fail);
            }
        }));
    }

    private boolean hasLocalBackups() {
        File[] files = Path.tv().listFiles();
        if (files == null) return false;
        for (File file : files) {
            if (file.getName().startsWith("tv") && file.getName().endsWith(".bk.gz")) return true;
        }
        return false;
    }

    private void onRestore() {
        PermissionUtil.requestFile(requireActivity(), allGranted -> {
            if (!hasLocalBackups()) {
                Notify.show("未找到本地备份文件（请先执行一次备份）");
                return;
            }
            RestoreDialog.create(requireActivity()).show(new Callback() {
                @Override
                public void success() {
                    Notify.show(R.string.restore_success);
                    refreshValues();
                    if (getActivity() instanceof HomeActivity home) home.reloadAllConfigs();
                }

                @Override
                public void error() {
                    Notify.show(R.string.restore_fail);
                }
            });
        });
    }

    private String getSwitch(boolean value) {
        return getString(value ? R.string.setting_on : R.string.setting_off);
    }

    private int getDohIndex() {
        List<Doh> list = VodConfig.get().getDoh();
        if (list.isEmpty()) return 0;
        return Math.max(0, list.indexOf(Doh.objectFrom(Setting.getDoh())));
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
        refreshValues();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) refreshValues();
    }

    @Override
    public boolean requestContentFocus() {
        if (mBinding == null) return false;
        if (mLastFocusedView != null && mLastFocusedView.isAttachedToWindow() && mLastFocusedView.isFocusable()) {
            if (mLastFocusedView.requestFocus()) return true;
        }
        return getActiveGroupView().requestFocus();
    }

    @Override
    public boolean canEnterNavRail() {
        if (mBinding == null || getActivity() == null) return true;
        View focused = getActivity().getCurrentFocus();
        return focused == null || isDescendantOf(focused, mBinding.leftGroupRail);
    }

    @Override
    public boolean onBackPressed() {
        if (mBinding == null || getActivity() == null) return false;
        View focused = getActivity().getCurrentFocus();
        if (isDescendantOf(focused, mBinding.detailScroll)) {
            getActiveGroupView().requestFocus();
            return true;
        }
        return false;
    }

    @Override
    public void onSiteChanged() {
        refreshSourceValues();
    }

    @Override
    public void onDestroyView() {
        mLastFocusedView = null;
        super.onDestroyView();
    }
}
