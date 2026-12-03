package com.fongmi.android.tv.utils;

import android.text.TextUtils;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Setting;
import com.fongmi.android.tv.bean.MediaMeta;
import com.fongmi.android.tv.db.AppDatabase;
import com.github.catvod.net.OkHttp;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class MetaScraper {

    private static final String MOBILE_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";
    private static final String DOUBAN_REFERER_SUFFIX = "@Referer=https://m.douban.com/";
    private static final int MIN_BACKDROP_WIDTH = 780;
    private static final long PRUNE_AGE_MS = TimeUnit.DAYS.toMillis(30);

    private static final MetaScraper INSTANCE = new MetaScraper();

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final LruCache<String, MediaMeta> memCache = new LruCache<>(96);
    private final Map<String, List<PendingCallback>> inflight = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> tagTokens = new ConcurrentHashMap<>();
    private final AtomicBoolean prunedOnce = new AtomicBoolean(false);
    private volatile OkHttpClient httpClient;

    private static final class HttpResult {
        final boolean ok;
        final String body;

        HttpResult(boolean ok, String body) {
            this.ok = ok;
            this.body = body;
        }
    }

    private static final class ScrapeOutcome {
        @Nullable
        final MediaMeta meta;
        final boolean networkError;

        ScrapeOutcome(@Nullable MediaMeta meta, boolean networkError) {
            this.meta = meta;
            this.networkError = networkError;
        }
    }

    public interface Callback {
        void onResult(@Nullable MediaMeta meta);
    }

    public interface CountCallback {
        void onCount(int count);
    }

    private static final class PendingCallback {
        final String tag;
        final int token;
        final Callback callback;

        PendingCallback(String tag, int token, Callback callback) {
            this.tag = tag;
            this.token = token;
            this.callback = callback;
        }
    }

    public static MetaScraper get() {
        return INSTANCE;
    }

    private OkHttpClient client() {
        if (httpClient == null) {
            synchronized (this) {
                if (httpClient == null) httpClient = OkHttp.client(6000);
            }
        }
        return httpClient;
    }

    public void cancel(@NonNull String tag) {
        AtomicInteger counter = tagTokens.computeIfAbsent(tag, k -> new AtomicInteger(0));
        counter.incrementAndGet();
    }

    public void getCacheCount(@NonNull CountCallback callback) {
        executor.execute(() -> {
            int count = 0;
            try {
                count = AppDatabase.get().getMediaMetaDao().count();
            } catch (Throwable ignored) {
            }
            final int result = count;
            App.post(() -> callback.onCount(result));
        });
    }

    public void clearCache(@Nullable Runnable onDone) {
        memCache.evictAll();
        executor.execute(() -> {
            try {
                AppDatabase.get().getMediaMetaDao().clear();
            } catch (Throwable ignored) {
            }
            if (onDone != null) App.post(onDone);
        });
    }

    public void fetch(@NonNull String tag, String rawTitle, String rawYear, @NonNull Callback callback) {
        TitleCleaner.ParsedTitle parsed = TitleCleaner.parse(rawTitle, rawYear);
        if (TextUtils.isEmpty(parsed.cleanTitle) || TextUtils.isEmpty(parsed.cacheKey)) {
            callback.onResult(null);
            return;
        }

        AtomicInteger counter = tagTokens.computeIfAbsent(tag, k -> new AtomicInteger(0));
        final int token = counter.incrementAndGet();

        long now = System.currentTimeMillis();
        MediaMeta mem = memCache.get(parsed.cacheKey);
        if (mem != null && !mem.isExpired(now)) {
            callback.onResult(mem.isMiss() ? null : mem);
            return;
        }

        PendingCallback entry = new PendingCallback(tag, token, callback);
        List<PendingCallback> waiters = inflight.compute(parsed.cacheKey, (k, existing) -> {
            if (existing != null) {
                existing.add(entry);
                return existing;
            }
            List<PendingCallback> list = new ArrayList<>();
            list.add(entry);
            return list;
        });

        if (waiters != null && waiters.size() > 1) return;

        executor.execute(() -> {
            MediaMeta resolved = null;
            try {
                resolved = loadFromDbOrNetwork(parsed);
            } catch (Throwable ignored) {
            }
            if (resolved != null) {
                memCache.put(parsed.cacheKey, resolved);
            }
            List<PendingCallback> pending = inflight.remove(parsed.cacheKey);
            if (pending == null || pending.isEmpty()) return;
            MediaMeta deliver = (resolved != null && !resolved.isMiss()) ? resolved : null;
            App.post(() -> {
                for (PendingCallback cb : pending) {
                    AtomicInteger c = tagTokens.get(cb.tag);
                    if (c != null && c.get() == cb.token) {
                        cb.callback.onResult(deliver);
                    }
                }
            });
        });
    }

    @Nullable
    private MediaMeta loadFromDbOrNetwork(TitleCleaner.ParsedTitle parsed) {
        long now = System.currentTimeMillis();
        if (prunedOnce.compareAndSet(false, true)) {
            try {
                AppDatabase.get().getMediaMetaDao().pruneOld(now - PRUNE_AGE_MS);
            } catch (Throwable ignored) {
            }
        }
        try {
            MediaMeta cached = AppDatabase.get().getMediaMetaDao().find(parsed.cacheKey);
            if (cached != null && !cached.isExpired(now)) return cached;
        } catch (Throwable ignored) {
        }

        MediaMeta scraped = null;
        boolean hadNetworkError = false;
        String tmdbToken = Setting.getTmdbToken();
        boolean hasTmdb = !TextUtils.isEmpty(tmdbToken);
        boolean doubanEnabled = Setting.isDoubanScrape();
        if (!hasTmdb && !doubanEnabled) {
            return null;
        }
        if (hasTmdb) {
            ScrapeOutcome out = scrapeTmdb(parsed, tmdbToken.trim());
            scraped = out.meta;
            hadNetworkError |= out.networkError;
        }
        if (scraped == null && doubanEnabled) {
            ScrapeOutcome out = scrapeDouban(parsed);
            scraped = out.meta;
            hadNetworkError |= out.networkError;
        }
        if (scraped == null) {
            if (hadNetworkError) {
                // Network error / timeout / 418: 10-min in-memory backoff ONLY, never persist Room miss
                return MediaMeta.tempFailure(parsed.cacheKey);
            }
            scraped = MediaMeta.miss(parsed.cacheKey);
        } else {
            scraped.cacheKey = parsed.cacheKey;
            scraped.updatedAt = System.currentTimeMillis();
        }

        try {
            AppDatabase.get().getMediaMetaDao().save(scraped);
        } catch (Throwable ignored) {
        }
        return scraped;
    }

    @NonNull
    private ScrapeOutcome scrapeTmdb(TitleCleaner.ParsedTitle parsed, String token) {
        try {
            String q = URLEncoder.encode(parsed.cleanTitle, StandardCharsets.UTF_8.name());
            boolean isBearer = token.length() > 40 || token.contains(".");
            String authSuffix = isBearer ? "" : ("&api_key=" + URLEncoder.encode(token, StandardCharsets.UTF_8.name()));
            String searchUrl = "https://api.tmdb.org/3/search/multi?language=zh-CN&include_adult=false&query=" + q + authSuffix;
            HttpResult searchRes = fetchHttp(searchUrl, isBearer ? token : null, null);
            if (!searchRes.ok) return new ScrapeOutcome(null, true);
            if (TextUtils.isEmpty(searchRes.body)) return new ScrapeOutcome(null, false);

            JsonObject root = JsonParser.parseString(searchRes.body).getAsJsonObject();
            JsonArray results = root.getAsJsonArray("results");
            if (results == null || results.isEmpty()) return new ScrapeOutcome(null, false);

            JsonObject best = pickBestTmdb(results, parsed);
            if (best == null) return new ScrapeOutcome(null, false);

            String mediaType = optString(best, "media_type");
            if (!"movie".equals(mediaType) && !"tv".equals(mediaType)) return new ScrapeOutcome(null, false);
            int id = best.has("id") ? best.get("id").getAsInt() : 0;
            if (id <= 0) return new ScrapeOutcome(null, false);

            String detailUrl = "https://api.tmdb.org/3/" + mediaType + "/" + id + "?language=zh-CN&append_to_response=images,credits&include_image_language=zh,en,null" + authSuffix;
            HttpResult detailRes = fetchHttp(detailUrl, isBearer ? token : null, null);
            if (!detailRes.ok) return new ScrapeOutcome(null, true);
            if (TextUtils.isEmpty(detailRes.body)) return new ScrapeOutcome(null, false);

            JsonObject detail = JsonParser.parseString(detailRes.body).getAsJsonObject();
            MediaMeta meta = new MediaMeta();
            meta.source = MediaMeta.SOURCE_TMDB;
            meta.overview = optString(detail, "overview");
            if (detail.has("vote_average") && !detail.get("vote_average").isJsonNull()) {
                meta.rating = detail.get("vote_average").getAsFloat();
            }
            String date = optString(detail, "movie".equals(mediaType) ? "release_date" : "first_air_date");
            meta.year = date.length() >= 4 ? date.substring(0, 4) : parsed.year;
            meta.genres = joinNames(detail.getAsJsonArray("genres"), 3);
            if (detail.has("credits") && detail.get("credits").isJsonObject()) {
                meta.cast = joinNames(detail.getAsJsonObject("credits").getAsJsonArray("cast"), 4);
            }

            String backdropPath = optString(detail, "backdrop_path");
            if (!TextUtils.isEmpty(backdropPath)) {
                meta.backdropUrl = "https://image.tmdb.org/t/p/w1280" + backdropPath;
                meta.backdropW = 1280;
                meta.backdropH = 720;
            }
            if (detail.has("images") && detail.get("images").isJsonObject()) {
                JsonArray logos = detail.getAsJsonObject("images").getAsJsonArray("logos");
                if (logos != null && !logos.isEmpty()) {
                    String logoPath = pickBestTmdbLogo(logos);
                    if (!TextUtils.isEmpty(logoPath)) {
                        meta.logoUrl = "https://image.tmdb.org/t/p/w500" + logoPath;
                    }
                }
            }
            return new ScrapeOutcome(meta, false);
        } catch (Throwable ignored) {
            return new ScrapeOutcome(null, true);
        }
    }

    @Nullable
    private JsonObject pickBestTmdb(JsonArray results, TitleCleaner.ParsedTitle parsed) {
        String targetNorm = TitleCleaner.normalizeKey(parsed.cleanTitle);
        JsonObject best = null;
        int bestScore = Integer.MIN_VALUE;
        for (JsonElement el : results) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String mt = optString(obj, "media_type");
            if (!"movie".equals(mt) && !"tv".equals(mt)) continue;
            String title = optString(obj, "movie".equals(mt) ? "title" : "name");
            String orig = optString(obj, "movie".equals(mt) ? "original_title" : "original_name");
            String date = optString(obj, "movie".equals(mt) ? "release_date" : "first_air_date");
            String y = date.length() >= 4 ? date.substring(0, 4) : "";
            int score = scoreCandidate(targetNorm, parsed.year, title, orig, y);
            if (!TextUtils.isEmpty(optString(obj, "backdrop_path"))) score += 10;
            if (score > bestScore) {
                bestScore = score;
                best = obj;
            }
        }
        return bestScore > 0 ? best : null;
    }

    @Nullable
    private String pickBestTmdbLogo(JsonArray logos) {
        String fallback = null;
        for (JsonElement el : logos) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            String path = optString(o, "file_path");
            if (TextUtils.isEmpty(path) || path.endsWith(".svg")) continue;
            String lang = optString(o, "iso_639_1");
            if ("zh".equals(lang)) return path;
            if (fallback == null && ("en".equals(lang) || TextUtils.isEmpty(lang))) fallback = path;
        }
        return fallback;
    }

    @NonNull
    private ScrapeOutcome scrapeDouban(TitleCleaner.ParsedTitle parsed) {
        try {
            String q = URLEncoder.encode(parsed.cleanTitle, StandardCharsets.UTF_8.name());
            String id = "";
            String kind = "movie";
            String bestYear = parsed.year;
            boolean searchNetworkErr = false;

            // Primary: Douban Mobile Rexxar search API (movie.douban.com/j/subject_suggest returns [] without cookies)
            String rexxarUrl = "https://m.douban.com/rexxar/api/v2/search/weixin?q=" + q + "&start=0&count=6";
            HttpResult rexxarRes = fetchHttp(rexxarUrl, null, "https://m.douban.com/search/");
            if (!rexxarRes.ok) {
                searchNetworkErr = true;
            } else if (!TextUtils.isEmpty(rexxarRes.body)) {
                JsonElement el = JsonParser.parseString(rexxarRes.body);
                if (el.isJsonObject()) {
                    JsonArray items = el.getAsJsonObject().getAsJsonArray("items");
                    if (items != null && !items.isEmpty()) {
                        JsonObject best = pickBestDoubanRexxar(items, parsed);
                        if (best != null) {
                            id = optString(best, "id");
                            kind = "tv".equalsIgnoreCase(optString(best, "_kind")) ? "tv" : "movie";
                            if (!TextUtils.isEmpty(optString(best, "year"))) bestYear = optString(best, "year");
                        }
                    }
                }
            }

            // Fallback: legacy subject_suggest
            if (TextUtils.isEmpty(id)) {
                String suggestUrl = "https://movie.douban.com/j/subject_suggest?q=" + q;
                HttpResult suggestRes = fetchHttp(suggestUrl, null, "https://movie.douban.com/");
                if (!suggestRes.ok) {
                    searchNetworkErr = true;
                } else if (!TextUtils.isEmpty(suggestRes.body)) {
                    JsonElement el = JsonParser.parseString(suggestRes.body);
                    if (el.isJsonArray()) {
                        JsonArray arr = el.getAsJsonArray();
                        if (!arr.isEmpty()) {
                            JsonObject best = pickBestDouban(arr, parsed);
                            if (best != null) {
                                id = optString(best, "id");
                                kind = "tv".equalsIgnoreCase(optString(best, "type")) ? "tv" : "movie";
                                if (!TextUtils.isEmpty(optString(best, "year"))) bestYear = optString(best, "year");
                            }
                        }
                    }
                }
            }

            if (TextUtils.isEmpty(id)) return new ScrapeOutcome(null, searchNetworkErr);
            String referer = "https://m.douban.com/movie/subject/" + id + "/";

            boolean networkErr = false;
            JsonObject detail = fetchDoubanDetail(kind, id, referer);
            if (detail == null) {
                String alt = "movie".equals(kind) ? "tv" : "movie";
                detail = fetchDoubanDetail(alt, id, referer);
                if (detail != null) kind = alt;
                else networkErr = true;
            }

            MediaMeta meta = new MediaMeta();
            meta.source = MediaMeta.SOURCE_DOUBAN;
            meta.year = bestYear;

            if (detail != null) {
                if (detail.has("rating") && detail.get("rating").isJsonObject()) {
                    JsonObject r = detail.getAsJsonObject("rating");
                    if (r.has("value") && !r.get("value").isJsonNull()) {
                        float v = r.get("value").getAsFloat();
                        if (v > 0.05f) meta.rating = v;
                    }
                }
                String intro = optString(detail, "intro");
                if (!TextUtils.isEmpty(intro)) meta.overview = intro.replaceAll("\\s+", " ").trim();
                String dy = optString(detail, "year");
                if (!TextUtils.isEmpty(dy)) meta.year = dy;
                meta.genres = joinStrings(detail.getAsJsonArray("genres"), 3);
                meta.cast = joinNames(detail.getAsJsonArray("actors"), 4);
            }

            boolean photoErr = fetchDoubanLandscapeStill(meta, kind, id, referer);
            if (!meta.hasValidBackdrop() && TextUtils.isEmpty(meta.overview) && !meta.hasValidRating()) {
                return new ScrapeOutcome(null, networkErr || photoErr);
            }
            return new ScrapeOutcome(meta, false);
        } catch (Throwable ignored) {
            return new ScrapeOutcome(null, true);
        }
    }

    @Nullable
    private JsonObject fetchDoubanDetail(String kind, String id, String referer) {
        try {
            String url = "https://m.douban.com/rexxar/api/v2/" + kind + "/" + id;
            HttpResult res = fetchHttp(url, null, referer);
            if (!res.ok || TextUtils.isEmpty(res.body)) return null;
            JsonElement parsed = JsonParser.parseString(res.body);
            if (!parsed.isJsonObject()) return null;
            JsonObject obj = parsed.getAsJsonObject();
            if (obj.has("code") && !obj.has("id")) return null;
            return obj;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean fetchDoubanLandscapeStill(MediaMeta meta, String kind, String id, String referer) {
        HttpResult res = fetchHttp("https://m.douban.com/rexxar/api/v2/" + kind + "/" + id + "/photos?type=S&count=10", null, referer);
        if (!res.ok || TextUtils.isEmpty(res.body)) {
            String alt = "movie".equals(kind) ? "tv" : "movie";
            res = fetchHttp("https://m.douban.com/rexxar/api/v2/" + alt + "/" + id + "/photos?type=S&count=10", null, referer);
        }
        if (!res.ok) return true;
        String body = res.body;
        if (TextUtils.isEmpty(body)) return false;
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray photos = root.getAsJsonArray("photos");
            if (photos == null || photos.isEmpty()) return false;

            String bestUrl = null;
            int bestW = 0;
            int bestH = 0;
            double bestScore = -1.0;

            for (JsonElement el : photos) {
                if (!el.isJsonObject()) continue;
                JsonObject p = el.getAsJsonObject();
                JsonObject image = p.has("image") && p.get("image").isJsonObject() ? p.getAsJsonObject("image") : null;
                if (image == null) continue;
                JsonObject candidate = image.has("large") && image.get("large").isJsonObject()
                        ? image.getAsJsonObject("large")
                        : (image.has("normal") && image.get("normal").isJsonObject() ? image.getAsJsonObject("normal") : null);
                if (candidate == null) continue;

                String url = optString(candidate, "url");
                int w = optInt(candidate, "width");
                int h = optInt(candidate, "height");
                if (w <= 0) w = optInt(p, "width");
                if (h <= 0) h = optInt(p, "height");

                if (TextUtils.isEmpty(url) || w < MIN_BACKDROP_WIDTH || w <= h || h <= 0) continue;
                double ratio = (double) w / (double) h;
                if (ratio < 1.30 || ratio > 2.60) continue;

                double ratioPenalty = Math.abs(ratio - 1.777);
                double widthBonus = Math.min(w, 1920) / 1000.0;
                double score = 10.0 - ratioPenalty * 4.0 + widthBonus;
                if (score > bestScore) {
                    bestScore = score;
                    bestUrl = url;
                    bestW = w;
                    bestH = h;
                }
            }

            if (!TextUtils.isEmpty(bestUrl)) {
                String decorated = bestUrl;
                if (!decorated.contains("@Referer=")) decorated += DOUBAN_REFERER_SUFFIX;
                if (!decorated.contains("@User-Agent=")) decorated += "@User-Agent=" + MOBILE_UA;
                meta.backdropUrl = decorated;
                meta.backdropW = bestW;
                meta.backdropH = bestH;
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    @Nullable
    private JsonObject pickBestDoubanRexxar(JsonArray items, TitleCleaner.ParsedTitle parsed) {
        String targetNorm = TitleCleaner.normalizeKey(parsed.cleanTitle);
        JsonObject best = null;
        int bestScore = Integer.MIN_VALUE;
        for (JsonElement el : items) {
            if (!el.isJsonObject()) continue;
            JsonObject item = el.getAsJsonObject();
            if (!"subject".equals(optString(item, "layout"))) continue;
            String targetType = optString(item, "target_type");
            if (!"movie".equalsIgnoreCase(targetType) && !"tv".equalsIgnoreCase(targetType)) continue;
            if (!item.has("target") || !item.get("target").isJsonObject()) continue;
            JsonObject target = item.getAsJsonObject("target");
            String title = optString(target, "title");
            String subTitle = optString(target, "card_subtitle");
            String year = optString(target, "year");
            int score = scoreCandidate(targetNorm, parsed.year, title, subTitle, year);
            if (!TextUtils.isEmpty(parsed.season) && title.contains(parsed.season)) score += 18;
            if (score > bestScore) {
                bestScore = score;
                JsonObject copy = target.deepCopy();
                copy.addProperty("_kind", targetType);
                best = copy;
            }
        }
        return bestScore > 0 ? best : null;
    }

    @Nullable
    private JsonObject pickBestDouban(JsonArray arr, TitleCleaner.ParsedTitle parsed) {
        String targetNorm = TitleCleaner.normalizeKey(parsed.cleanTitle);
        JsonObject best = null;
        int bestScore = Integer.MIN_VALUE;
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String type = optString(obj, "type");
            if (!"movie".equalsIgnoreCase(type) && !"tv".equalsIgnoreCase(type)) continue;
            String title = optString(obj, "title");
            String subTitle = optString(obj, "sub_title");
            String year = optString(obj, "year");
            int score = scoreCandidate(targetNorm, parsed.year, title, subTitle, year);
            if (!TextUtils.isEmpty(parsed.season) && title.contains(parsed.season)) score += 18;
            if (score > bestScore) {
                bestScore = score;
                best = obj;
            }
        }
        return bestScore > 0 ? best : null;
    }

    private int scoreCandidate(String targetNorm, String targetYear, String title, String altTitle, String candYear) {
        String normTitle = TitleCleaner.normalizeKey(title);
        String normAlt = TitleCleaner.normalizeKey(altTitle);
        int score = 0;
        if (targetNorm.equals(normTitle) || targetNorm.equals(normAlt)) score += 100;
        else if (!normTitle.isEmpty() && (normTitle.startsWith(targetNorm) || targetNorm.startsWith(normTitle))) score += 65;
        else if (!normTitle.isEmpty() && (normTitle.contains(targetNorm) || targetNorm.contains(normTitle))) score += 40;
        else if (!normAlt.isEmpty() && (normAlt.contains(targetNorm) || targetNorm.contains(normAlt))) score += 30;
        else return -100;

        if (!TextUtils.isEmpty(targetYear) && !TextUtils.isEmpty(candYear)) {
            if (targetYear.equals(candYear)) score += 30;
            else {
                try {
                    int diff = Math.abs(Integer.parseInt(targetYear) - Integer.parseInt(candYear));
                    if (diff == 1) score += 10;
                    else if (diff >= 3) score -= 20;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return score;
    }

    @NonNull
    private HttpResult fetchHttp(String url, @Nullable String bearerToken, @Nullable String referer) {
        try {
            Request.Builder rb = new Request.Builder()
                    .url(url)
                    .header("User-Agent", MOBILE_UA)
                    .header("Accept", "application/json, text/plain, */*");
            if (!TextUtils.isEmpty(referer)) rb.header("Referer", referer);
            if (!TextUtils.isEmpty(bearerToken)) rb.header("Authorization", "Bearer " + bearerToken);
            try (Response res = client().newCall(rb.build()).execute()) {
                if (!res.isSuccessful() || res.body() == null) return new HttpResult(false, null);
                return new HttpResult(true, res.body().string());
            }
        } catch (Throwable ignored) {
            return new HttpResult(false, null);
        }
    }

    private String optString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return "";
        try {
            return obj.get(key).getAsString().trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private int optInt(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return 0;
        try {
            return obj.get(key).getAsInt();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private String joinStrings(@Nullable JsonArray arr, int limit) {
        if (arr == null || arr.isEmpty()) return "";
        List<String> out = new ArrayList<>();
        for (int i = 0; i < arr.size() && out.size() < limit; i++) {
            JsonElement e = arr.get(i);
            if (e != null && !e.isJsonNull()) {
                String s = e.getAsString().trim();
                if (!TextUtils.isEmpty(s)) out.add(s);
            }
        }
        return TextUtils.join(" · ", out);
    }

    private String joinNames(@Nullable JsonArray arr, int limit) {
        if (arr == null || arr.isEmpty()) return "";
        List<String> out = new ArrayList<>();
        for (int i = 0; i < arr.size() && out.size() < limit; i++) {
            JsonElement e = arr.get(i);
            if (e != null && e.isJsonObject()) {
                String name = optString(e.getAsJsonObject(), "name");
                if (!TextUtils.isEmpty(name)) out.add(name);
            }
        }
        return TextUtils.join(" / ", out);
    }
}
