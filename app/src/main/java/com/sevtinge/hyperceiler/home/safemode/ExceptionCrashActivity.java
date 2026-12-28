/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.home.safemode;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.BuildConfig;
import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.utils.LanguageHelper;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Date;

import fan.appcompat.app.AppCompatActivity;
import fan.springback.view.SpringBackLayout;

public class ExceptionCrashActivity extends AppCompatActivity implements View.OnLongClickListener {
    private String buildMsg;
    private String fullMsg;
    private String stackMsg;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LanguageHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_crash);

        Intent intent = getIntent();
        AppCrashStore.clear(this);

        String message = valueOrFallback(intent.getStringExtra("crash_message"), "Unknown");
        String exceptionType = valueOrFallback(intent.getStringExtra("crash_type"), "Unknown");
        String fileName = valueOrFallback(intent.getStringExtra("crash_file"), "Unknown");
        String className = valueOrFallback(intent.getStringExtra("crash_class"), "Unknown");
        String methodName = valueOrFallback(intent.getStringExtra("crash_method"), "Unknown");
        int lineNumber = intent.getIntExtra("crash_line", -1);
        long crashTime = intent.getLongExtra("crash_time", System.currentTimeMillis());
        String fullDetail = intent.getStringExtra("crash_stack");

        if (fullDetail == null) {
            Throwable throwable = intent.getSerializableExtra("crashInfo", Throwable.class);
            if (throwable != null) {
                message = valueOrFallback(throwable.getMessage(), message);
                exceptionType = throwable.getClass().getName();
                if (throwable.getStackTrace().length > 0) {
                    StackTraceElement element = throwable.getStackTrace()[0];
                    fileName = valueOrFallback(element.getFileName(), fileName);
                    className = valueOrFallback(element.getClassName(), className);
                    methodName = valueOrFallback(element.getMethodName(), methodName);
                    lineNumber = element.getLineNumber();
                }
                StringWriter sw = new StringWriter();
                PrintWriter pw = new PrintWriter(sw);
                throwable.printStackTrace(pw);
                fullDetail = sw.toString();
            } else {
                fullDetail = valueOrFallback(intent.getStringExtra("crashInfo"), "No stack trace");
            }
        }

        Date timestamp = new Date(crashTime);

        buildMsg = getString(com.sevtinge.hyperceiler.core.R.string.error_version_name) + ": "  + BuildConfig.VERSION_NAME +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.error_git_hash) + ": "  + BuildConfig.GIT_HASH +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.error_build_time) + ": "  + BuildConfig.BUILD_TIME;

        fullMsg = getString(com.sevtinge.hyperceiler.core.R.string.error_message) + ": "  + message +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.error_type) + ": "  + exceptionType +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.error_file_name) + ": "  + fileName +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.safe_mode_recorder_class) + ": "  + className +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.safe_mode_recorder_method) + ": "  + methodName +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.safe_mode_recorder_line) + ": "  + lineNumber +
            "\n" + getString(com.sevtinge.hyperceiler.core.R.string.error_time) + ": " + timestamp;

        AndroidLog.e("Crash", "App Crash, log:\n" + fullMsg);

        CrashInfoItem versionNameView = findViewById(R.id.version_name);
        versionNameView.setValue(BuildConfig.VERSION_NAME);
        CrashInfoItem gitHashView = findViewById(R.id.git_hash);
        gitHashView.setValue(BuildConfig.GIT_HASH);
        CrashInfoItem buildTimeView = findViewById(R.id.build_time);
        buildTimeView.setValue(BuildConfig.BUILD_TIME);

        CrashInfoItem msgView = findViewById(R.id.message);
        msgView.setValue(message);

        CrashInfoItem typeView = findViewById(R.id.e_type);
        typeView.setValue(exceptionType);
        CrashInfoItem filenameView = findViewById(R.id.filename);
        filenameView.setValue(fileName);
        CrashInfoItem classnameView = findViewById(R.id.classname);
        classnameView.setValue(className);
        CrashInfoItem methodnameView = findViewById(R.id.methodname);
        methodnameView.setValue(methodName);
        CrashInfoItem lineView = findViewById(R.id.e_line);
        lineView.setValue(String.valueOf(lineNumber));
        CrashInfoItem timeView = findViewById(R.id.e_time);
        timeView.setValue(timestamp.toString());

        TextView stackView = findViewById(R.id.stack);
        stackMsg = fullDetail;
        stackView.setText(stackMsg);

        LinearLayout buildViews = findViewById(R.id.build_views);
        LinearLayout messageViews = findViewById(R.id.message_views);

        buildViews.setOnLongClickListener(this);
        messageViews.setOnLongClickListener(this);
        stackView.setOnLongClickListener(this);

        SpringBackLayout springBackLayout = findViewById(R.id.scrollable_view_group);
        if (springBackLayout != null) {
            registerCoordinateScrollView(springBackLayout);
        }
    }

    @Override
    public boolean onLongClick(View v) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("text", buildMsg + "\n----------\n" + fullMsg + "\n----------\n" + stackMsg);
        cm.setPrimaryClip(clip);
        Toast.makeText(v.getContext(), getString(R.string.copy_ok), Toast.LENGTH_SHORT).show();

        return true;
    }

    private String valueOrFallback(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }
}
