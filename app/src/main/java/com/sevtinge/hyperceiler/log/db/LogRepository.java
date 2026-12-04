/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.log.db;

import android.content.Context;
import com.sevtinge.hyperceiler.common.log.ModuleLog;

import androidx.room.Room;

import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.log.XposedLogLoader;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 日志仓库 - 整个 App 唯一的数据库访问点
 */
public class LogRepository {

    private static final String TAG = "LogRepository";
    private static final String DATABASE_NAME = "hyperceiler_logs.db";
    private static volatile LogRepository sInstance;

    private volatile LogDatabase mDatabase;
    private volatile LogDao mLogDao;
    private volatile com.sevtinge.hyperceiler.diagnostics.DiagnosticDao mDiagnosticDao;
    private final Object mDbLock = new Object();
    private final Context mAppContext;
    // 专用线程池，处理数据库的写入和删除，避免阻塞主线程
    private final ExecutorService mIoExecutor;

    private LogRepository(Context context) {
        mAppContext = context.getApplicationContext();
        mIoExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "LogDbThread");
            t.setPriority(Thread.NORM_PRIORITY);
            return t;
        });
    }

    private LogDatabase ensureDatabase() {
        LogDatabase db = mDatabase;
        if (db != null) {
            return db;
        }
        synchronized (mDbLock) {
            db = mDatabase;
            if (db != null) {
                return db;
            }
            // Room opens the database lazily; ensure its parent exists before any DAO task can run.
            File databaseDir = mAppContext.getDatabasePath(DATABASE_NAME).getParentFile();
            if (databaseDir == null || (!databaseDir.isDirectory()
                && !databaseDir.mkdirs() && !databaseDir.isDirectory())) {
                ModuleLog.e(TAG, "Failed to create database directory: " + databaseDir);
            }

            // 1. 初始化 Room 数据库 (全项目仅此一处)
            db = Room.databaseBuilder(
                    mAppContext,
                    LogDatabase.class,
                    DATABASE_NAME
                )
                .addMigrations(LogDatabase.DIAGNOSTICS_MIGRATION)
                .fallbackToDestructiveMigration() // 版本升级时如果字段不匹配，直接重建表
                .build();

            mLogDao = db.logDao();
            mDiagnosticDao = db.diagnosticDao();
            mDatabase = db;
            return db;
        }
    }

    /**
     * 在 Application 中调用
     */
    public static void init(Context context) {
        if (sInstance == null) {
            synchronized (LogRepository.class) {
                if (sInstance == null) {
                    sInstance = new LogRepository(context);
                }
            }
        }
    }

    public static LogRepository getInstance() {
        if (sInstance == null) {
            throw new IllegalStateException("LogRepository must be initialized in Application first!");
        }
        return sInstance;
    }

    /**
     * 获取 DAO 接口
     */
    public com.sevtinge.hyperceiler.diagnostics.DiagnosticDao getDiagnosticDao() {
        ensureDatabase();
        return mDiagnosticDao;
    }

    public LogDao getDao() {
        ensureDatabase();
        return mLogDao;
    }


    /**
     * 异步插入单条日志
     */
    public void insertLog(LogEntry entry) {
        executeIo("insert log", () -> getDao().insert(entry));
    }

    /**
     * 异步清空指定模块日志
     */
    public void deleteLogsByModule(String module) {
        executeIo("delete module logs", () -> getDao().deleteByModule(module));
    }

    /**
     * 异步清空所有日志
     */
    public void clearAllLogs() {
        executeIo("clear all logs", () -> { getDao().clearAll(); getDiagnosticDao().clear(); });
    }

    /**
     * 自动裁剪日志，防止数据库过大 (保留最近 5000 条)
     */
    public void autoTrim() {
        executeIo("auto-trim logs", () -> getDao().autoTrim());
    }

    /**
     * 获取用于 IO 操作的线程池
     */
    public ExecutorService getIoExecutor() {
        return mIoExecutor;
    }

    public List<LogEntry> getLogsByModuleForExportSync(String module) {
        try {
            return mIoExecutor.submit(() -> getDao().getLogsByModuleForExport(module))
                .get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            AndroidLog.e(TAG, "Failed to query logs for export: " + module, e);
            return Collections.emptyList();
        }
    }

    public List<LogEntry> getLogsByModulePageForExportSync(String module, int limit, int offset) {
        try {
            return mIoExecutor.submit(() -> getDao().getLogsByModulePageForExport(module, limit, offset))
                .get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            AndroidLog.e(TAG, "Failed to query paged logs for export: " + module, e);
            return Collections.emptyList();
        }
    }

    public List<LogEntry> getLogsByModuleAndSourceGroupPageForExportSync(
        String module,
        String sourceGroup,
        int limit,
        int offset
    ) {
        try {
            return mIoExecutor.submit(() -> getDao().getLogsByModuleAndSourceGroupPageForExport(module, sourceGroup, limit, offset))
                .get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            AndroidLog.e(TAG, "Failed to query paged logs for export: " + module + ", " + sourceGroup, e);
            return Collections.emptyList();
        }
    }

    /**
     * 执行同步操作（将文件搬运到数据库）
     */
    public void syncXposedLogs() {
        executeIo("sync Xposed logs", () -> XposedLogLoader.syncLogsToDatabase(mAppContext));
    }

    /**
     * 清理指定模块的日志
     */
    public void clearLogs(String module) {
        executeIo("clear logs", () -> {
            if (module == null) {
                getDao().clearAll();
            } else {
                getDao().deleteByModule(module);
            }
        });
    }

    /**
     * 自动裁剪数据库，防止无限增长
     */
    public void trimDatabase() {
        executeIo("trim database", () -> getDao().autoTrim());
    }

    private void executeIo(String operation, Runnable task) {
        try {
            mIoExecutor.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    // AndroidLog is persisted by this repository; logging through it here would enqueue forever.
                    ModuleLog.e(TAG, "Failed to " + operation, e);
                }
            });
        } catch (RuntimeException e) {
            ModuleLog.e(TAG, "Failed to schedule " + operation, e);
        }
    }

    public Context getContext() {
        return mAppContext;
    }
}
