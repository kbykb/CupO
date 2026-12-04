package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.PaintDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.MediaMeta;
import com.fongmi.android.tv.databinding.ViewCinemaBackdropBinding;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TitleCleaner;
import com.google.android.material.shape.CornerFamily;

import java.util.Locale;

public class CinemaBackdropView extends FrameLayout {

    private static final int CANVAS_COLOR = 0xFF0A0B0E;

    private final ViewCinemaBackdropBinding binding;
    private boolean compactMode;
    private boolean detailCanvasMode;
    private String lastBackdropUrl;
    private String lastModeBPosterUrl;
    private String lastLogoUrl;
    private String lastFallbackTitle;
    private String lastFallbackPosterUrl;

    public CinemaBackdropView(@NonNull Context context) {
        this(context, null);
    }

    public CinemaBackdropView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CinemaBackdropView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setBackgroundColor(CANVAS_COLOR);
        binding = ViewCinemaBackdropBinding.inflate(LayoutInflater.from(context), this);
        applyModeBPosterCornerRadius(16);
        applyCinemaScrims();
        applyStageBounds();
    }

    private void applyModeBPosterCornerRadius(int dp) {
        float radius = ResUtil.dp2px(dp);
        binding.modeBPoster.setShapeAppearanceModel(
                binding.modeBPoster.getShapeAppearanceModel().toBuilder()
                        .setAllCorners(CornerFamily.ROUNDED, radius)
                        .build()
        );
    }

    private void applyStageBounds() {
        int widthDp;
        int heightDp;
        if (detailCanvasMode) {
            widthDp = 680;
            heightDp = 390;
        } else if (compactMode) {
            widthDp = 600;
            heightDp = 250;
        } else {
            widthDp = 650;
            heightDp = 355;
        }
        LayoutParams stageLp = (LayoutParams) binding.backdropStage.getLayoutParams();
        stageLp.gravity = Gravity.TOP | Gravity.END;
        stageLp.width = ResUtil.dp2px(widthDp);
        stageLp.height = ResUtil.dp2px(heightDp);
        binding.backdropStage.setLayoutParams(stageLp);
    }

    private void applyCinemaScrims() {
        // 1. Left-edge 8-stop S-curve feather (100% pure obsidian at x=0 for seamless stage blend)
        final int[] hColors = new int[]{
                0xFF0A0B0E,
                0xF70A0B0E,
                0xD90A0B0E,
                0x990A0B0E,
                0x470A0B0E,
                0x140A0B0E,
                0x000A0B0E,
                0x000A0B0E
        };
        final float[] hStops = new float[]{0.00f, 0.08f, 0.18f, 0.30f, 0.42f, 0.54f, 0.66f, 1.00f};
        PaintDrawable hDrawable = new PaintDrawable();
        hDrawable.setShape(new RectShape());
        hDrawable.setDither(true);
        hDrawable.getPaint().setDither(true);
        hDrawable.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override
            public Shader resize(int width, int height) {
                return new LinearGradient(0f, 0f, Math.max(width, 1), 0f, hColors, hStops, Shader.TileMode.CLAMP);
            }
        });
        binding.scrimHorizontal.setBackground(hDrawable);

        // 2. Bottom-edge 8-stop feather (gentle top vignette -> clear stage -> 100% pure obsidian at y=h)
        final int[] vColors = new int[]{
                0x380A0B0E,
                0x000A0B0E,
                0x000A0B0E,
                0x2E0A0B0E,
                0x800A0B0E,
                0xCC0A0B0E,
                0xF20A0B0E,
                0xFF0A0B0E
        };
        final float[] vStops = new float[]{0.00f, 0.12f, 0.46f, 0.60f, 0.73f, 0.85f, 0.94f, 1.00f};
        PaintDrawable vDrawable = new PaintDrawable();
        vDrawable.setShape(new RectShape());
        vDrawable.setDither(true);
        vDrawable.getPaint().setDither(true);
        vDrawable.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override
            public Shader resize(int width, int height) {
                return new LinearGradient(0f, 0f, 0f, Math.max(height, 1), vColors, vStops, Shader.TileMode.CLAMP);
            }
        });
        binding.scrimVertical.setBackground(vDrawable);

        // 3. Bottom-left diagonal corner feather (melts the lower-left right angle seamlessly into obsidian)
        final int[] cColors = new int[]{
                0xF20A0B0E,
                0x9E0A0B0E,
                0x330A0B0E,
                0x000A0B0E
        };
        final float[] cStops = new float[]{0.00f, 0.30f, 0.60f, 1.00f};
        PaintDrawable cDrawable = new PaintDrawable();
        cDrawable.setShape(new RectShape());
        cDrawable.setDither(true);
        cDrawable.getPaint().setDither(true);
        cDrawable.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override
            public Shader resize(int width, int height) {
                float w = Math.max(width, 1);
                float h = Math.max(height, 1);
                return new LinearGradient(0f, h, w * 0.58f, h * 0.35f, cColors, cStops, Shader.TileMode.CLAMP);
            }
        });
        binding.scrimCorner.setBackground(cDrawable);
    }

    public void setCompactMode(boolean compact) {
        this.compactMode = compact;
        LayoutParams metaLp = (LayoutParams) binding.metaContainer.getLayoutParams();
        LayoutParams posterLp = (LayoutParams) binding.modeBPosterContainer.getLayoutParams();
        posterLp.gravity = Gravity.END | Gravity.TOP;
        if (compact) {
            metaLp.topMargin = ResUtil.dp2px(16);
            metaLp.width = ResUtil.dp2px(540);
            binding.titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            binding.titleText.setMaxLines(1);
            binding.overviewText.setMaxLines(2);
            binding.titleLogo.getLayoutParams().height = ResUtil.dp2px(44);
            posterLp.width = ResUtil.dp2px(104);
            posterLp.height = ResUtil.dp2px(156);
            posterLp.topMargin = ResUtil.dp2px(18);
            posterLp.setMarginEnd(ResUtil.dp2px(52));
        } else {
            metaLp.topMargin = ResUtil.dp2px(26);
            metaLp.width = ResUtil.dp2px(480);
            binding.titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
            binding.titleText.setMaxLines(2);
            binding.overviewText.setMaxLines(2);
            binding.titleLogo.getLayoutParams().height = ResUtil.dp2px(60);
            posterLp.width = ResUtil.dp2px(140);
            posterLp.height = ResUtil.dp2px(210);
            posterLp.topMargin = ResUtil.dp2px(30);
            posterLp.setMarginEnd(ResUtil.dp2px(56));
        }
        binding.metaContainer.setLayoutParams(metaLp);
        binding.modeBPosterContainer.setLayoutParams(posterLp);
        applyStageBounds();
    }

    public void setDetailCanvasMode(boolean detailCanvas) {
        this.detailCanvasMode = detailCanvas;
        binding.metaContainer.setVisibility(detailCanvas ? View.GONE : View.VISIBLE);
        if (detailCanvas) {
            LayoutParams posterLp = (LayoutParams) binding.modeBPosterContainer.getLayoutParams();
            posterLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            posterLp.width = ResUtil.dp2px(156);
            posterLp.height = ResUtil.dp2px(234);
            posterLp.topMargin = 0;
            posterLp.bottomMargin = ResUtil.dp2px(48);
            posterLp.setMarginEnd(ResUtil.dp2px(56));
            binding.modeBPosterContainer.setLayoutParams(posterLp);
        }
        applyStageBounds();
    }

    public void bindVisualOnly(String rawTitle, String fallbackPosterUrl, @Nullable MediaMeta meta) {
        String cleanTitle = TitleCleaner.cleanTitle(rawTitle);
        String displayTitle = TextUtils.isEmpty(cleanTitle) ? rawTitle : cleanTitle;
        lastFallbackTitle = displayTitle;
        lastFallbackPosterUrl = fallbackPosterUrl;
        if (meta != null && meta.hasValidBackdrop()) {
            showModeA(meta.backdropUrl);
        } else {
            showModeB(displayTitle, fallbackPosterUrl);
        }
    }

    public void showWelcome(String eyebrow, String title, String desc) {
        lastBackdropUrl = null;
        lastModeBPosterUrl = null;
        lastLogoUrl = null;
        ImgUtil.clear(binding.backdropImage);
        ImgUtil.clear(binding.modeBPoster);
        ImgUtil.clear(binding.titleLogo);
        binding.backdropStage.setVisibility(View.GONE);
        binding.modeBPosterContainer.setVisibility(View.GONE);
        binding.titleLogo.setVisibility(View.GONE);
        binding.titleText.setVisibility(View.VISIBLE);
        binding.eyebrowText.setText(eyebrow);
        binding.titleText.setText(title);
        binding.ratingBadge.setVisibility(View.GONE);
        binding.yearBadge.setVisibility(View.GONE);
        binding.genreBadge.setVisibility(View.GONE);
        binding.remarkBadge.setVisibility(View.GONE);
        binding.overviewText.setText(desc);
        applyRadialAtmosphere(0xFF1A1114);
    }

    public void bind(String eyebrow, String rawTitle, String fallbackPosterUrl, String rawRemarks, String rawYear, String rawDesc, @Nullable MediaMeta meta) {
        String cleanTitle = TitleCleaner.cleanTitle(rawTitle);
        String cleanRemark = TitleCleaner.cleanRemarks(rawRemarks);
        String year = meta != null && !TextUtils.isEmpty(meta.year) ? meta.year : TitleCleaner.extractYear(rawYear);
        if (TextUtils.isEmpty(year)) year = TitleCleaner.extractYear(rawTitle);
        String genres = meta != null ? meta.genres : "";
        String overview = meta != null && !TextUtils.isEmpty(meta.overview) ? meta.overview : (rawDesc == null ? "" : rawDesc.trim());
        if (TextUtils.isEmpty(overview)) {
            overview = compactMode ? "按确认键进入影院详情页，或继续浏览更多影片。" : "按确认键立即播放，或查看跨站详情与选集。";
        }

        binding.eyebrowText.setText(eyebrow);
        binding.titleText.setText(TextUtils.isEmpty(cleanTitle) ? rawTitle : cleanTitle);

        // Optional TMDB ClearLogo
        if (meta != null && meta.hasLogo()) {
            if (!TextUtils.equals(lastLogoUrl, meta.logoUrl)) {
                final String reqLogo = meta.logoUrl;
                lastLogoUrl = reqLogo;
                binding.titleLogo.setVisibility(View.VISIBLE);
                ImgUtil.loadClearLogo(getContext(), reqLogo, binding.titleLogo,
                        () -> {
                            if (!TextUtils.equals(lastLogoUrl, reqLogo)) return;
                            binding.titleText.setVisibility(View.GONE);
                        },
                        () -> {
                            if (!TextUtils.equals(lastLogoUrl, reqLogo)) return;
                            binding.titleLogo.setVisibility(View.GONE);
                            binding.titleText.setVisibility(View.VISIBLE);
                        });
            }
        } else {
            lastLogoUrl = null;
            ImgUtil.clear(binding.titleLogo);
            binding.titleLogo.setVisibility(View.GONE);
            binding.titleText.setVisibility(View.VISIBLE);
        }

        // Gold Douban/TMDB Rating Badge (strictly > 0)
        boolean hasRating = meta != null && meta.hasValidRating();
        if (hasRating) {
            binding.ratingBadge.setText(String.format(Locale.US, "★ %.1f", meta.rating));
            binding.ratingBadge.setVisibility(View.VISIBLE);
        } else {
            binding.ratingBadge.setVisibility(View.GONE);
        }

        bindPill(binding.yearBadge, year);
        bindPill(binding.genreBadge, genres);
        // Deduplicate: hide pure numeric rating remark when gold Douban/TMDB rating pill is already shown
        String effectiveRemark = (hasRating && TitleCleaner.isPureRatingRemark(cleanRemark)) ? "" : cleanRemark;
        bindPill(binding.remarkBadge, effectiveRemark);
        binding.overviewText.setText(overview);

        // Mode A (verified 16:9 HD backdrop) vs Mode B (anti-blur split poster + Palette atmosphere)
        String displayTitle = TextUtils.isEmpty(cleanTitle) ? rawTitle : cleanTitle;
        lastFallbackTitle = displayTitle;
        lastFallbackPosterUrl = fallbackPosterUrl;
        if (meta != null && meta.hasValidBackdrop()) {
            showModeA(meta.backdropUrl);
        } else {
            showModeB(displayTitle, fallbackPosterUrl);
        }
    }

    private void showModeA(String backdropUrl) {
        ImgUtil.clearToneTarget(binding.modeBAtmosphere);
        lastModeBPosterUrl = null;
        ImgUtil.clear(binding.modeBPoster);
        binding.modeBPosterContainer.setVisibility(View.GONE);
        binding.modeBAtmosphere.setBackgroundColor(CANVAS_COLOR);
        binding.backdropStage.setVisibility(View.VISIBLE);
        binding.backdropImage.setVisibility(View.VISIBLE);
        if (!TextUtils.equals(lastBackdropUrl, backdropUrl)) {
            final String reqUrl = backdropUrl;
            lastBackdropUrl = reqUrl;
            ImgUtil.loadHero(getContext(), reqUrl, binding.backdropImage, () -> {
                if (TextUtils.equals(lastBackdropUrl, reqUrl)) {
                    showModeB(lastFallbackTitle, lastFallbackPosterUrl);
                }
            });
        }
    }

    private void showModeB(String title, String posterUrl) {
        lastBackdropUrl = null;
        ImgUtil.clear(binding.backdropImage);
        binding.backdropStage.setVisibility(View.GONE);
        if (TextUtils.isEmpty(posterUrl)) {
            lastModeBPosterUrl = null;
            ImgUtil.clear(binding.modeBPoster);
            binding.modeBPosterContainer.setVisibility(View.GONE);
            applyRadialAtmosphere(0xFF171923);
            return;
        }
        binding.modeBPosterContainer.setVisibility(View.VISIBLE);
        if (!TextUtils.equals(lastModeBPosterUrl, posterUrl)) {
            lastModeBPosterUrl = posterUrl;
            ImgUtil.load(title, posterUrl, binding.modeBPoster);
            ImgUtil.extractCinemaTone(getContext(), posterUrl, binding.modeBAtmosphere, this::applyRadialAtmosphere);
        }
    }

    private void applyRadialAtmosphere(int toneColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        gd.setGradientCenter(0.74f, 0.34f);
        gd.setGradientRadius(ResUtil.dp2px(compactMode ? 540 : 680));
        int center = (toneColor & 0x00FFFFFF) | 0xFF000000;
        int midR = (Color.red(center) + Color.red(CANVAS_COLOR)) / 2;
        int midG = (Color.green(center) + Color.green(CANVAS_COLOR)) / 2;
        int midB = (Color.blue(center) + Color.blue(CANVAS_COLOR)) / 2;
        int mid = Color.rgb(midR, midG, midB);
        gd.setColors(new int[]{center, mid, CANVAS_COLOR});
        gd.setDither(true);
        binding.modeBAtmosphere.setBackground(gd);
    }

    private void bindPill(android.widget.TextView view, String text) {
        if (TextUtils.isEmpty(text)) {
            view.setVisibility(View.GONE);
        } else {
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        }
    }

    public View getBackdropStage() {
        return binding.backdropStage;
    }

    public View getMetaContainer() {
        return binding.metaContainer;
    }

    public View getModeBPosterContainer() {
        return binding.modeBPosterContainer;
    }

    public void setContentAlpha(float alpha) {
        binding.metaContainer.setAlpha(alpha);
        binding.modeBPosterContainer.setAlpha(alpha);
    }

    public void setFilterExpandedMode(boolean expanded) {
        int vis = expanded ? View.GONE : View.VISIBLE;
        binding.metaPillsRow.setVisibility(vis);
        binding.overviewText.setVisibility(vis);
        if (expanded) {
            binding.modeBPosterContainer.setVisibility(View.GONE);
            binding.metaContainer.setTranslationY(ResUtil.dp2px(-12));
        } else {
            binding.metaContainer.setTranslationY(0f);
        }
    }

    public void clear() {
        lastBackdropUrl = null;
        lastModeBPosterUrl = null;
        lastLogoUrl = null;
        ImgUtil.clearToneTarget(binding.modeBAtmosphere);
        ImgUtil.clear(binding.backdropImage);
        ImgUtil.clear(binding.modeBPoster);
        ImgUtil.clear(binding.titleLogo);
    }
}
