package com.fongmi.android.tv.utils;

import static android.widget.ImageView.ScaleType.CENTER_CROP;
import static android.widget.ImageView.ScaleType.FIT_CENTER;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.palette.graphics.Palette;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.BitmapImageViewTarget;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.request.transition.Transition;
import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.impl.CustomTarget;
import com.github.catvod.utils.Json;
import com.google.common.net.HttpHeaders;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import jahirfiquitiva.libs.textdrawable.TextDrawable;

public class ImgUtil {

    public static final int POSTER_WIDTH = 248;
    public static final int POSTER_HEIGHT = 372;
    public static final int LANDSCAPE_WIDTH = 480;
    public static final int LANDSCAPE_HEIGHT = 270;
    public static final int HERO_WIDTH = 1280;
    public static final int HERO_HEIGHT = 720;
    private static final int FALLBACK_BG = 0xFF0A0B0E;
    private static final String DOUBAN_MOBILE_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";
    private static final AtomicInteger PALETTE_SEQ = new AtomicInteger();

    private static final Set<String> failed = Collections.synchronizedSet(new HashSet<>());

    public static void logo(ImageView view) {
        try {
            String url = UrlUtil.convert(VodConfig.get().getConfig().getLogo());
            if (TextUtils.isEmpty(url)) {
                view.setImageResource(R.drawable.ic_logo);
                return;
            }
            Glide.with(view).load(url).circleCrop().override(96, 96).dontAnimate().error(R.drawable.ic_logo).into(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(String url, CustomTarget<Bitmap> target) {
        try {
            Glide.with(App.get()).asBitmap().load(getUrl(url)).override(ResUtil.dp2px(96), ResUtil.dp2px(96)).error(R.drawable.artwork).into(target);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(Context context, String url, CustomTarget<Drawable> target) {
        try {
            int w = Math.min(ResUtil.getScreenWidth(), HERO_WIDTH);
            int h = Math.min(ResUtil.getScreenHeight(), HERO_HEIGHT);
            Glide.with(context).load(getUrl(url)).override(w, h).format(DecodeFormat.PREFER_RGB_565).disallowHardwareConfig().error(R.drawable.artwork).into(target);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(String text, String url, ImageView view) {
        load(text, url, view, true);
    }

    public static void load(String text, String url, ImageView view, boolean vod) {
        view.setScaleType(vod ? CENTER_CROP : FIT_CENTER);
        if (!vod) view.setVisibility(TextUtils.isEmpty(url) ? View.GONE : View.VISIBLE);
        if (TextUtils.isEmpty(url) || failed.contains(url)) view.setImageDrawable(getTextDrawable(text, vod));
        else try {
            RequestBuilder<Drawable> builder = Glide.with(view)
                    .load(getUrl(url))
                    .format(DecodeFormat.PREFER_RGB_565)
                    .disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .dontAnimate()
                    .listener(getListener(text, url, view, vod));
            if (vod) builder.override(POSTER_WIDTH, POSTER_HEIGHT).centerCrop().into(view);
            else builder.override(240, 240).fitCenter().into(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void loadLandscape(String text, String url, ImageView view) {
        view.setScaleType(CENTER_CROP);
        if (TextUtils.isEmpty(url) || failed.contains(url)) {
            view.setImageDrawable(getTextDrawable(text, true));
            return;
        }
        try {
            Glide.with(view)
                    .load(getUrl(url))
                    .override(LANDSCAPE_WIDTH, LANDSCAPE_HEIGHT)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .dontAnimate()
                    .centerCrop()
                    .listener(getListener(text, url, view, true))
                    .into(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void loadHero(Context context, String url, ImageView view) {
        loadHero(context, url, view, null);
    }

    public static void loadHero(Context context, String url, ImageView view, @Nullable Runnable onFailed) {
        if (context == null || view == null) return;
        if (TextUtils.isEmpty(url) || failed.contains(url)) {
            view.setImageDrawable(new ColorDrawable(FALLBACK_BG));
            if (onFailed != null) onFailed.run();
            return;
        }
        try {
            Glide.with(context)
                    .load(getUrl(url))
                    .override(HERO_WIDTH, HERO_HEIGHT)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .centerCrop()
                    .transition(DrawableTransitionOptions.withCrossFade(220))
                    .error(new ColorDrawable(FALLBACK_BG))
                    .listener(new RequestListener<>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                            failed.add(url);
                            if (onFailed != null) view.post(onFailed);
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                            return false;
                        }
                    })
                    .into(view);
        } catch (Throwable e) {
            e.printStackTrace();
            if (onFailed != null) onFailed.run();
        }
    }

    public static void loadBackdropWithPalette(Context context, String url, ImageView view, Consumer<Integer> colorConsumer) {
        if (context == null || view == null) return;
        final int token = PALETTE_SEQ.incrementAndGet();
        view.setTag(R.id.tag_palette_token, token);
        if (TextUtils.isEmpty(url) || failed.contains(url)) {
            clear(view);
            view.setImageDrawable(new ColorDrawable(FALLBACK_BG));
            if (colorConsumer != null) colorConsumer.accept(FALLBACK_BG);
            return;
        }
        try {
            Glide.with(context)
                    .asBitmap()
                    .load(getUrl(url))
                    .override(HERO_WIDTH, HERO_HEIGHT)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .centerCrop()
                    .into(new BitmapImageViewTarget(view) {
                        @Override
                        public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                            super.onResourceReady(resource, transition);
                            if (colorConsumer == null) return;
                            if (!Integer.valueOf(token).equals(view.getTag(R.id.tag_palette_token))) return;
                            try {
                                Bitmap tiny = Bitmap.createScaledBitmap(resource, 64, 64, false);
                                Palette.from(tiny).maximumColorCount(8).generate(palette -> {
                                    if (tiny != resource && !tiny.isRecycled()) tiny.recycle();
                                    if (!Integer.valueOf(token).equals(view.getTag(R.id.tag_palette_token))) return;
                                    colorConsumer.accept(clampCinemaTone(palette));
                                });
                            } catch (Throwable ignored) {
                                if (Integer.valueOf(token).equals(view.getTag(R.id.tag_palette_token))) {
                                    colorConsumer.accept(FALLBACK_BG);
                                }
                            }
                        }

                        @Override
                        public void onLoadFailed(@Nullable Drawable errorDrawable) {
                            super.onLoadFailed(errorDrawable);
                            view.setImageDrawable(new ColorDrawable(FALLBACK_BG));
                            if (colorConsumer != null && Integer.valueOf(token).equals(view.getTag(R.id.tag_palette_token))) {
                                colorConsumer.accept(FALLBACK_BG);
                            }
                        }
                    });
        } catch (Throwable e) {
            e.printStackTrace();
            if (colorConsumer != null && Integer.valueOf(token).equals(view.getTag(R.id.tag_palette_token))) {
                colorConsumer.accept(FALLBACK_BG);
            }
        }
    }

    public static void loadClearLogo(Context context, String url, ImageView view, Runnable onReady, Runnable onFailed) {
        if (context == null || view == null || TextUtils.isEmpty(url)) {
            if (onFailed != null) onFailed.run();
            return;
        }
        try {
            Glide.with(context)
                    .load(getUrl(url))
                    .override(480, 140)
                    .format(DecodeFormat.PREFER_ARGB_8888)
                    .disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .fitCenter()
                    .listener(new RequestListener<>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                            if (onFailed != null) onFailed.run();
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                            if (onReady != null) onReady.run();
                            return false;
                        }
                    })
                    .into(view);
        } catch (Throwable ignored) {
            if (onFailed != null) onFailed.run();
        }
    }

    public static void clearToneTarget(View tokenHost) {
        if (tokenHost == null) return;
        tokenHost.setTag(R.id.tag_palette_token, 0);
        Object prev = tokenHost.getTag(R.id.tag_palette_target);
        tokenHost.setTag(R.id.tag_palette_target, null);
        if (prev instanceof Target<?> target) {
            try {
                Glide.with(tokenHost).clear(target);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void extractCinemaTone(Context context, String url, View tokenHost, Consumer<Integer> colorConsumer) {
        if (context == null || tokenHost == null || colorConsumer == null) return;
        clearToneTarget(tokenHost);
        final int token = PALETTE_SEQ.incrementAndGet();
        tokenHost.setTag(R.id.tag_palette_token, token);
        if (TextUtils.isEmpty(url) || failed.contains(url)) {
            colorConsumer.accept(FALLBACK_BG);
            return;
        }
        try {
            CustomTarget<Bitmap> target = new CustomTarget<>() {
                @Override
                public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                    if (!Integer.valueOf(token).equals(tokenHost.getTag(R.id.tag_palette_token))) return;
                    Bitmap copy = null;
                    try {
                        copy = resource.copy(Bitmap.Config.RGB_565, false);
                    } catch (Throwable ignored) {
                    }
                    if (copy == null) {
                        colorConsumer.accept(FALLBACK_BG);
                        return;
                    }
                    final Bitmap safeBitmap = copy;
                    try {
                        Palette.from(safeBitmap).maximumColorCount(8).generate(palette -> {
                            if (!safeBitmap.isRecycled()) safeBitmap.recycle();
                            if (!Integer.valueOf(token).equals(tokenHost.getTag(R.id.tag_palette_token))) return;
                            colorConsumer.accept(clampModeBTone(palette));
                        });
                    } catch (Throwable ignored) {
                        if (!safeBitmap.isRecycled()) safeBitmap.recycle();
                        if (Integer.valueOf(token).equals(tokenHost.getTag(R.id.tag_palette_token))) {
                            colorConsumer.accept(FALLBACK_BG);
                        }
                    }
                }

                @Override
                public void onLoadFailed(@Nullable Drawable errorDrawable) {
                    if (Integer.valueOf(token).equals(tokenHost.getTag(R.id.tag_palette_token))) {
                        colorConsumer.accept(FALLBACK_BG);
                    }
                }
            };
            tokenHost.setTag(R.id.tag_palette_target, target);
            Glide.with(context)
                    .asBitmap()
                    .load(getUrl(url))
                    .override(64, 64)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .into(target);
        } catch (Throwable ignored) {
            colorConsumer.accept(FALLBACK_BG);
        }
    }

    public static int clampModeBTone(@Nullable Palette palette) {
        if (palette == null) return FALLBACK_BG;
        int raw = palette.getDarkMutedColor(0);
        if (raw == 0) raw = palette.getDarkVibrantColor(0);
        if (raw == 0) raw = palette.getDominantColor(FALLBACK_BG);
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(raw, hsl);
        hsl[1] = Math.min(hsl[1], 0.30f);
        hsl[2] = Math.min(Math.max(hsl[2], 0.05f), 0.11f);
        return ColorUtils.HSLToColor(hsl);
    }

    public static int clampCinemaTone(@Nullable Palette palette) {
        if (palette == null) return FALLBACK_BG;
        int raw = palette.getDarkMutedColor(0);
        if (raw == 0) raw = palette.getDarkVibrantColor(0);
        if (raw == 0) raw = palette.getDominantColor(FALLBACK_BG);
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(raw, hsl);
        hsl[1] = Math.min(hsl[1], 0.35f);
        hsl[2] = Math.min(Math.max(hsl[2], 0.05f), 0.12f);
        return ColorUtils.HSLToColor(hsl);
    }

    public static void clear(ImageView view) {
        if (view == null) return;
        view.setTag(R.id.tag_palette_token, 0);
        try {
            Glide.with(view).clear(view);
        } catch (Throwable ignored) {
        }
    }

    public static Object getUrl(String url) {
        String param = null;
        url = UrlUtil.convert(url);
        if (url.startsWith("data:")) return url;
        boolean hasReferer = url.contains("@Referer=");
        boolean hasUa = url.contains("@User-Agent=");
        LazyHeaders.Builder builder = new LazyHeaders.Builder();
        if (url.contains("@Headers=")) addHeader(builder, param = url.split("@Headers=")[1].split("@")[0]);
        if (url.contains("@Cookie=")) builder.addHeader(HttpHeaders.COOKIE, param = url.split("@Cookie=")[1].split("@")[0]);
        if (hasReferer) builder.addHeader(HttpHeaders.REFERER, param = url.split("@Referer=")[1].split("@")[0]);
        if (hasUa) builder.addHeader(HttpHeaders.USER_AGENT, param = url.split("@User-Agent=")[1].split("@")[0]);
        url = param == null ? url : url.split("@")[0];
        if (!TextUtils.isEmpty(url) && url.contains("doubanio.com")) {
            if (!hasReferer) builder.addHeader(HttpHeaders.REFERER, "https://m.douban.com/");
            if (!hasUa) builder.addHeader(HttpHeaders.USER_AGENT, DOUBAN_MOBILE_UA);
        }
        return TextUtils.isEmpty(url) ? null : new GlideUrl(url, builder.build());
    }

    private static void addHeader(LazyHeaders.Builder builder, String header) {
        Map<String, String> map = Json.toMap(Json.parse(header));
        for (Map.Entry<String, String> entry : map.entrySet()) builder.addHeader(UrlUtil.fixHeader(entry.getKey()), entry.getValue());
    }

    private static Drawable getTextDrawable(String text, boolean vod) {
        TextDrawable.Builder builder = new TextDrawable.Builder();
        text = TextUtils.isEmpty(text) ? "C" : text.substring(0, 1);
        int bg = Color.parseColor("#1B1E28");
        if (vod) return builder.buildRoundRect(text, bg, ResUtil.dp2px(11));
        return builder.buildRoundRect(text, bg, ResUtil.dp2px(6));
    }

    private static RequestListener<Drawable> getListener(String text, String url, ImageView view, boolean vod) {
        return new RequestListener<>() {
            @Override
            public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                view.setImageDrawable(getTextDrawable(text, vod));
                failed.add(url);
                return true;
            }

            @Override
            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                return false;
            }
        };
    }
}
