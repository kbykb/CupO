package com.fongmi.android.tv.utils;

import android.text.TextUtils;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TitleCleaner {

    private static final Pattern YEAR_PATTERN = Pattern.compile("(?:^|[\\s(\\[（【\\-_/·])((?:19|20)\\d{2})(?:$|[\\s)\\]）】\\-_/·年])");
    private static final Pattern SEASON_PATTERN = Pattern.compile("(第[一二三四五六七八九十\\d]+季|S\\d{1,2}|Season\\s*\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKET_NOISE = Pattern.compile("[\\[【(（<《][^\\]】)）>》]*(?:4K|2160P|1080P|720P|HDR|DV|杜比|高码|蓝光|原盘|国语|粤语|中字|双语|抢先|TC|TS|HD|BD|WEB|更新|全\\d+集|完结|未删减|修复|重制|加长|无水印|独播|臻彩|高帧|60帧|扫码|夸父|夸克|阿里|UC|网盘|测速|线路|弹幕)[^\\]】)）>》]*[\\]】)）>》]", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANGLE_TAG = Pattern.compile("<[^>]*>");
    private static final Pattern SQUARE_TAG = Pattern.compile("[【\\[][^】\\]]*[】\\]]");
    private static final Pattern PAREN_NOISE = Pattern.compile("[（(][^）)]*(?:修复|扫码|更新|公告|线路|网盘|测速|备用|防走丢|切勿|推荐)[^）)]*[）)]");
    private static final Pattern TRAILING_NOISE = Pattern.compile("(?:[\\s\\-_/|·]+(?:4K|2160P|1080P|720P|HDR\\d*|DV|高码率?|蓝光|原盘|国语|粤语|中字|双语|中英|抢先版?|HD|BD|WEB-?DL|更新至?\\d+集?|全\\d+集|已?完结|未删减版?|高清|超清|臻彩|杜比视界|60帧))+\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ZERO_REMARK = Pattern.compile("^(?:(?:评分|豆瓣评分|豆瓣|TMDB|IMDb|热度)?\\s*[:：]?\\s*★?\\s*0+(?:\\.0+)?\\s*(?:分|集)?|更新至?0+集?|第0+集|null|none|n/a|nan|暂无|未知|-+|—+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PURE_RATING_REMARK = Pattern.compile("^(?:(?:豆瓣|评分|IMDb|TMDB)?\\s*[:：]?\\s*★?\\s*(?:\\d(?:\\.\\d{1,2})?|10(?:\\.0{1,2})?)\\s*分?)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SITE_SEP = Pattern.compile("\\s*[|｜]\\s*");
    private static final Pattern KEY_STRIP = Pattern.compile("[\\s\\p{Punct}：:，,。·—\\-_！？!？（）()\\[\\]【】《》<>\"'“”‘’]+");

    private TitleCleaner() {
    }

    public static final class ParsedTitle {
        public final String cleanTitle;
        public final String year;
        public final String season;
        public final String cacheKey;

        public ParsedTitle(String cleanTitle, String year, String season, String cacheKey) {
            this.cleanTitle = cleanTitle;
            this.year = year;
            this.season = season;
            this.cacheKey = cacheKey;
        }
    }

    public static ParsedTitle parse(String rawTitle, String rawYear) {
        String s = rawTitle == null ? "" : rawTitle.trim();
        String year = extractYear(rawYear);
        if (TextUtils.isEmpty(year)) year = extractYear(s);

        String season = "";
        Matcher sm = SEASON_PATTERN.matcher(s);
        if (sm.find()) season = sm.group(1).trim();

        String cleaned = cleanTitle(s);
        if (TextUtils.isEmpty(cleaned)) cleaned = s;

        String norm = normalizeKey(cleaned);
        String key = norm + "|" + (year == null ? "" : year);
        return new ParsedTitle(cleaned, year == null ? "" : year, season, key);
    }

    public static String cleanTitle(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String s = raw.trim();
        s = ANGLE_TAG.matcher(s).replaceAll(" ");
        s = BRACKET_NOISE.matcher(s).replaceAll(" ");
        s = TRAILING_NOISE.matcher(s).replaceAll("");
        s = s.replaceAll("\\s*[(（]\\s*(?:19|20)\\d{2}\\s*[)）]\\s*$", "");
        s = s.replaceAll("\\s{2,}", " ").trim();
        s = s.replaceAll("^[\\-_/|·\\s]+|[\\-_/|·\\s]+$", "").trim();
        return TextUtils.isEmpty(s) ? raw.trim() : s;
    }

    public static String cleanSiteName(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String s = raw.trim();
        s = ANGLE_TAG.matcher(s).replaceAll(" ");
        s = PAREN_NOISE.matcher(s).replaceAll(" ");
        s = SQUARE_TAG.matcher(s).replaceAll(" ");
        String[] parts = SITE_SEP.split(s);
        String best = "";
        for (String p : parts) {
            String t = p.trim();
            if (!TextUtils.isEmpty(t)) {
                best = t;
                break;
            }
        }
        best = best.replaceAll("\\s{2,}", " ").replaceAll("^[\\-_/|·\\s]+|[\\-_/|·\\s]+$", "").trim();
        if (TextUtils.isEmpty(best)) {
            best = raw.replaceAll("<[^>]*>", "").trim();
        }
        return best;
    }

    public static String cleanRemarks(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String s = raw.trim();
        s = ANGLE_TAG.matcher(s).replaceAll("").trim();
        if (!isValidRemark(s)) return "";
        return s;
    }

    public static boolean isValidRemark(String raw) {
        if (TextUtils.isEmpty(raw)) return false;
        String s = raw.trim();
        if (s.isEmpty()) return false;
        return !ZERO_REMARK.matcher(s).matches();
    }

    public static boolean isPureRatingRemark(String raw) {
        if (TextUtils.isEmpty(raw)) return false;
        String s = cleanRemarks(raw);
        return !TextUtils.isEmpty(s) && PURE_RATING_REMARK.matcher(s).matches();
    }

    public static boolean isWoggSite(String siteName, String siteKey) {
        if (!TextUtils.isEmpty(siteName) && siteName.contains("玩偶")) return true;
        if (!TextUtils.isEmpty(siteKey)) {
            String lower = siteKey.toLowerCase(Locale.ROOT);
            return lower.contains("wogg") || lower.contains("wanou") || siteKey.contains("玩偶");
        }
        return false;
    }

    public static String extractYear(String text) {
        if (TextUtils.isEmpty(text)) return "";
        Matcher m = YEAR_PATTERN.matcher(text.trim());
        if (m.find()) return m.group(1);
        return "";
    }

    public static String normalizeKey(String title) {
        if (TextUtils.isEmpty(title)) return "";
        return KEY_STRIP.matcher(title.toLowerCase(Locale.ROOT)).replaceAll("");
    }
}
