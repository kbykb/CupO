package com.fongmi.android.tv.ui.holder;

import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.AdapterVodRectBinding;
import com.fongmi.android.tv.ui.base.BaseVodHolder;
import com.fongmi.android.tv.ui.custom.FocusAnimator;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.TitleCleaner;

public class VodRectHolder extends BaseVodHolder {

    private final VodPresenter.OnClickListener listener;
    private final AdapterVodRectBinding binding;
    private boolean land;

    public VodRectHolder(@NonNull AdapterVodRectBinding binding, VodPresenter.OnClickListener listener) {
        super(binding.getRoot());
        this.binding = binding;
        this.listener = listener;
    }

    public VodRectHolder size(int[] size) {
        binding.image.getLayoutParams().height = size[1];
        binding.getRoot().getLayoutParams().width = size[0];
        return this;
    }

    public VodRectHolder land(boolean land) {
        this.land = land;
        return this;
    }

    @Override
    public void initView(Vod item) {
        binding.name.setText(item.getName());
        String cleanSite = TitleCleaner.cleanSiteName(item.getSiteName());
        String cleanRemark = TitleCleaner.cleanRemarks(item.getRemarks());
        binding.site.setText(cleanSite);
        binding.remark.setText(cleanRemark);
        binding.year.setVisibility(View.GONE);
        binding.site.setVisibility(TextUtils.isEmpty(cleanSite) ? View.GONE : item.getSiteVisible());
        binding.name.setVisibility(item.getNameVisible());
        binding.remark.setVisibility(TextUtils.isEmpty(cleanRemark) ? View.GONE : View.VISIBLE);
        binding.getRoot().setOnClickListener(v -> listener.onItemClick(item));
        binding.getRoot().setOnLongClickListener(v -> listener.onLongClick(item));
        FocusAnimator.bindCard(binding.getRoot(), binding.name, () -> listener.onItemFocus(item));
        if (land) ImgUtil.loadLandscape(item.getName(), item.getPic(), binding.image);
        else ImgUtil.load(item.getName(), item.getPic(), binding.image);
    }

    @Override
    public void unbind() {
        FocusAnimator.reset(binding.getRoot(), binding.name);
        ImgUtil.clear(binding.image);
    }
}
