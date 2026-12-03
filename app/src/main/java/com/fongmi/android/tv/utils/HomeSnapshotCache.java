package com.fongmi.android.tv.utils;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight Stale-While-Revalidate local home snapshot cache.
 * Renders the last valid home screen + category metadata in <100ms on cold start,
 * while VodConfig + homeContent refresh silently in the background.
 */
public final class HomeSnapshotCache {

    private static final String FILE_NAME = "cupo_home_snapshot.json";
    private static final int MAX_LIST_ITEMS = 60;
    private static final Object LOCK = new Object();

    public static final class Snapshot {
        public final String configUrl;
        public final String siteKey;
        public final String siteName;
        public final boolean siteIndex;
        public final long timestamp;
        public final Result result;

        public Snapshot(String configUrl, String siteKey, String siteName, boolean siteIndex, long timestamp, Result result) {
            this.configUrl = configUrl;
            this.siteKey = siteKey;
            this.siteName = siteName;
            this.siteIndex = siteIndex;
            this.timestamp = timestamp;
            this.result = result;
        }
    }

    private HomeSnapshotCache() {
    }

    private static File snapshotFile() {
        return new File(App.get().getFilesDir(), FILE_NAME);
    }

    public static void saveAsync(String configUrl, String siteKey, String siteName, boolean siteIndex, @Nullable Result result) {
        if (TextUtils.isEmpty(configUrl) || result == null) return;
        boolean hasList = !result.getList().isEmpty();
        boolean hasTypes = !result.getTypes().isEmpty();
        if (!hasList && !hasTypes) return;

        final String trimmedUrl = configUrl.trim();
        final String key = siteKey == null ? "" : siteKey;
        final String name = siteName == null ? "" : siteName;

        Result compact = new Result();
        if (hasTypes) compact.setTypes(new ArrayList<>(result.getTypes()));
        if (hasList) {
            List<Vod> src = result.getList();
            int limit = Math.min(src.size(), MAX_LIST_ITEMS);
            compact.setList(new ArrayList<>(src.subList(0, limit)));
        }

        Task.execute(() -> {
            synchronized (LOCK) {
                File target = snapshotFile();
                File tmp = new File(target.getParentFile(), FILE_NAME + ".tmp");
                try {
                    JsonObject root = new JsonObject();
                    root.addProperty("configUrl", trimmedUrl);
                    root.addProperty("siteKey", key);
                    root.addProperty("siteName", name);
                    root.addProperty("siteIndex", siteIndex);
                    root.addProperty("timestamp", System.currentTimeMillis());
                    root.add("result", App.gson().toJsonTree(compact));
                    byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        fos.write(bytes);
                        fos.getFD().sync();
                    }
                    if (!tmp.renameTo(target)) {
                        try (FileOutputStream fos = new FileOutputStream(target)) {
                            fos.write(bytes);
                        }
                        tmp.delete();
                    }
                } catch (Throwable ignored) {
                    if (tmp.exists()) tmp.delete();
                }
            }
        });
    }

    @Nullable
    public static Snapshot loadSync(String expectedConfigUrl) {
        if (TextUtils.isEmpty(expectedConfigUrl)) return null;
        String targetUrl = expectedConfigUrl.trim();
        synchronized (LOCK) {
            File file = snapshotFile();
            if (!file.exists() || !file.isFile() || file.length() <= 2) return null;
            try {
                byte[] bytes = new byte[(int) file.length()];
                try (FileInputStream fis = new FileInputStream(file)) {
                    int offset = 0;
                    int read;
                    while (offset < bytes.length && (read = fis.read(bytes, offset, bytes.length - offset)) != -1) {
                        offset += read;
                    }
                }
                String json = new String(bytes, StandardCharsets.UTF_8);
                JsonElement el = JsonParser.parseString(json);
                if (!el.isJsonObject()) return null;
                JsonObject root = el.getAsJsonObject();
                String storedUrl = root.has("configUrl") && !root.get("configUrl").isJsonNull()
                        ? root.get("configUrl").getAsString().trim() : "";
                if (!targetUrl.equals(storedUrl)) return null;

                JsonElement resEl = root.get("result");
                if (resEl == null || !resEl.isJsonObject()) return null;
                Result result = Result.objectFrom(resEl.toString());
                if (result == null || (result.getList().isEmpty() && result.getTypes().isEmpty())) return null;

                String siteKey = root.has("siteKey") && !root.get("siteKey").isJsonNull()
                        ? root.get("siteKey").getAsString() : "";
                String siteName = root.has("siteName") && !root.get("siteName").isJsonNull()
                        ? root.get("siteName").getAsString() : "";
                boolean siteIndex = root.has("siteIndex") && !root.get("siteIndex").isJsonNull()
                        && root.get("siteIndex").getAsBoolean();
                long ts = root.has("timestamp") && !root.get("timestamp").isJsonNull()
                        ? root.get("timestamp").getAsLong() : 0L;
                return new Snapshot(storedUrl, siteKey, siteName, siteIndex, ts, result);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    public static void clearAsync() {
        Task.execute(() -> {
            synchronized (LOCK) {
                File file = snapshotFile();
                if (file.exists()) file.delete();
            }
        });
    }
}
