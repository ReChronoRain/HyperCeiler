/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.home.share;

import android.app.Application;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.core.content.FileProvider;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.sevtinge.hyperceiler.common.log.ModuleLog;
import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.provider.HomeShareApkProtocol;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class HomeShareApkActivity extends ComponentActivity {
    private static final String TAG = "HyperCeiler.HomeShareApk";
    private static final String CACHE_DIRECTORY = "home_shared_apk";
    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final String APKS_MIME = "application/zip";
    private static final long CACHE_LIFETIME_MS = TimeUnit.HOURS.toMillis(24);
    private static final ExecutorService EXPORTS = Executors.newSingleThreadExecutor();

    private static Export export(Application app, String packageName) throws Exception {
        var pm = app.getPackageManager();
        PackageInfo installed = pm.getPackageInfo(packageName, 0);
        var info = installed.applicationInfo;
        if (info == null || info.sourceDir == null) throw new IOException("Base APK unavailable");
        boolean split = info.splitSourceDirs != null && info.splitSourceDirs.length > 0;
        Path root = Files.createDirectories(app.getCacheDir().toPath().resolve(CACHE_DIRECTORY));
        cleanExpired(root.toFile());
        Path request = Files.createTempDirectory(root, "share-");
        Path file = request.resolve(packageName.substring(0, Math.min(packageName.length(), 180))
            + "_" + installed.getLongVersionCode() + (split ? ".apks" : ".apk"));
        boolean completed = false;
        try {
            if (split) {
                try (var zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
                    zip.setLevel(Deflater.NO_COMPRESSION);
                    addApk(zip, Path.of(info.sourceDir), "base.apk");
                    for (String source : info.splitSourceDirs) {
                        Path apk = Path.of(source);
                        addApk(zip, apk, apk.getFileName().toString());
                    }
                }
            } else {
                Files.copy(Path.of(info.sourceDir), file);
            }
            PackageInfo current = pm.getPackageInfo(packageName, 0);
            var currentInfo = current.applicationInfo;
            if (currentInfo == null || current.lastUpdateTime != installed.lastUpdateTime
                || !info.sourceDir.equals(currentInfo.sourceDir)
                || !Arrays.equals(info.splitSourceDirs, currentInfo.splitSourceDirs)) {
                throw new IOException("The app changed while preparing its APK");
            }
            completed = true;
            return new Export(file.toFile(), split);
        } finally {
            if (!completed) {
                file.toFile().delete();
                request.toFile().delete();
            }
        }
    }

    private static void addApk(ZipOutputStream zip, Path source, String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        Files.copy(source, zip);
        zip.closeEntry();
    }

    private static void cleanExpired(File root) {
        long cutoff = System.currentTimeMillis() - CACHE_LIFETIME_MS;
        File[] requests = root.listFiles();
        if (requests == null) return;
        for (File request : requests) {
            if (!request.getName().startsWith("share-") || request.lastModified() >= cutoff)
                continue;
            File[] files = request.listFiles();
            if (files == null) continue;
            for (File file : files) file.delete();
            request.delete();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String packageName = getIntent().getStringExtra(Intent.EXTRA_PACKAGE_NAME);
        if (!HomeShareApkProtocol.validPackage(packageName)) {
            finish();
            return;
        }

        ExportJob job = new ViewModelProvider(this).get(ExportJob.class);
        job.result.observe(this, this::showShareSheet);
        if (job.start(getApplication(), packageName)) {
            Toast.makeText(this, R.string.home_share_apk_preparing, Toast.LENGTH_SHORT).show();
        }
    }

    private void showShareSheet(Export result) {
        if (isFinishing()) return;
        if (result.file() == null) {
            Toast.makeText(this, R.string.home_share_apk_prepare_failed, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        try {
            var uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", result.file());
            Intent send = new Intent(Intent.ACTION_SEND)
                .setType(result.split() ? APKS_MIME : APK_MIME)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri(result.file().getName(), uri));
            startActivity(Intent.createChooser(send, null));
        } catch (RuntimeException failure) {
            ModuleLog.w(TAG, "Cannot open the system share sheet", failure);
            Toast.makeText(this, R.string.home_share_apk_failed, Toast.LENGTH_SHORT).show();
        } finally {
            finish();
        }
    }

    private record Export(File file, boolean split) {
    }

    public static final class ExportJob extends ViewModel {
        private final MutableLiveData<Export> result = new MutableLiveData<>();
        private boolean started;

        private boolean start(Application app, String packageName) {
            if (started) return false;
            started = true;
            EXPORTS.execute(() -> {
                try {
                    result.postValue(export(app, packageName));
                } catch (Exception failure) {
                    ModuleLog.w(TAG, "Cannot prepare the installed APK", failure);
                    result.postValue(new Export(null, false));
                }
            });
            return true;
        }
    }
}
