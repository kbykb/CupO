package com.fongmi.android.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.fongmi.android.tv.bean.MediaMeta;

@Dao
public abstract class MediaMetaDao {

    @Query("SELECT * FROM MediaMeta WHERE cacheKey = :cacheKey LIMIT 1")
    public abstract MediaMeta find(String cacheKey);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void save(MediaMeta item);

    @Query("DELETE FROM MediaMeta WHERE updatedAt < :threshold")
    public abstract void pruneOld(long threshold);

    @Query("SELECT COUNT(*) FROM MediaMeta")
    public abstract int count();

    @Query("DELETE FROM MediaMeta")
    public abstract void clear();
}
