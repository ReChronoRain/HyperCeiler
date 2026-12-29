package com.sevtinge.hyperceiler.search.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ModDao {
    @Insert
    void insertAll(List<ModEntity> mods);

    @Query("DELETE FROM mods")
    void deleteAll();

    @Query("SELECT mods.* FROM mods " +
        "JOIN mods_fts ON (mods.id = mods_fts.rowid) " +
        "WHERE mods_fts MATCH :query " +
        "ORDER BY mods.groupName ASC, mods.item_order ASC")
    List<ModEntity> search(String query);

    // 按字面查找中文和标点，百分号、下划线均不作为通配符。
    @Query("SELECT * FROM mods WHERE instr(lower(title), lower(:query)) > 0")
    List<ModEntity> searchTitle(String query);

    @Query("SELECT COUNT(*) FROM mods")
    int getCount();

}
