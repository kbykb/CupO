package com.fongmi.android.tv.bean;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import java.util.concurrent.TimeUnit;

@Entity(tableName = "MediaMeta")
public class MediaMeta {

    public static final String SOURCE_DOUBAN = "douban";
    public static final String SOURCE_TMDB = "tmdb";
    public static final String SOURCE_NONE = "none";
    public static final String SOURCE_TEMP_FAIL = "temp_fail";

    private static final long TTL_HIT_MS = TimeUnit.DAYS.toMillis(30);
    private static final long TTL_MISS_MS = TimeUnit.DAYS.toMillis(3);
    private static final long TTL_TEMP_FAIL_MS = TimeUnit.MINUTES.toMillis(10);

    @PrimaryKey
    @NonNull
    public String cacheKey = "";
    public String backdropUrl;
    public int backdropW;
    public int backdropH;
    public String logoUrl;
    public float rating;
    public String overview;
    public String year;
    public String genres;
    public String cast;
    public String source;
    public long updatedAt;

    public MediaMeta() {
    }

    public static MediaMeta miss(@NonNull String cacheKey) {
        MediaMeta meta = new MediaMeta();
        meta.cacheKey = cacheKey;
        meta.source = SOURCE_NONE;
        meta.updatedAt = System.currentTimeMillis();
        return meta;
    }

    public static MediaMeta tempFailure(@NonNull String cacheKey) {
        MediaMeta meta = new MediaMeta();
        meta.cacheKey = cacheKey;
        meta.source = SOURCE_TEMP_FAIL;
        meta.updatedAt = System.currentTimeMillis();
        return meta;
    }

    public boolean isMiss() {
        return SOURCE_NONE.equals(source) || SOURCE_TEMP_FAIL.equals(source);
    }

    public boolean isTempFailure() {
        return SOURCE_TEMP_FAIL.equals(source);
    }

    public boolean hasValidBackdrop() {
        return !TextUtils.isEmpty(backdropUrl) && backdropW > backdropH && backdropW >= 780;
    }

    public boolean hasValidRating() {
        return rating > 0.05f && rating <= 10.0f;
    }

    public boolean hasLogo() {
        return !TextUtils.isEmpty(logoUrl);
    }

    public boolean isExpired(long nowMs) {
        long ttl;
        if (isTempFailure()) ttl = TTL_TEMP_FAIL_MS;
        else if (isMiss()) ttl = TTL_MISS_MS;
        else ttl = TTL_HIT_MS;
        return nowMs - updatedAt > ttl;
    }
}
