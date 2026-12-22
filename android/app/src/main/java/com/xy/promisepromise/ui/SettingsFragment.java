package com.xy.promisepromise.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.xy.promisepromise.BuildConfig;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.Settings;
import com.xy.promisepromise.util.BackupFiles;

import java.io.IOException;
import java.time.LocalDate;

/**
 * 设置视图：分组行式 —— 账号（本地账号页）、计时（计时设置页）、局域网同步（同步子页）、
 * 数据（导出 / 导入本机数据）、关于（关于页）。各子页由 MainActivity 统一入返回栈。
 */
public class SettingsFragment extends Fragment implements AppController.Listener {

    private static final int REQ_EXPORT = 2001;
    private static final int REQ_IMPORT = 2002;

    private AppController controller;
    private TextView tvAvatar;
    private TextView tvAccountName;
    private TextView tvTimerSummary;
    private TextView tvSyncSummary;
    private TextView tvAboutVersion;
    private LinearLayout rowAccount;
    private LinearLayout rowTimer;
    private LinearLayout rowSync;
    private LinearLayout rowExport;
    private LinearLayout rowImport;
    private LinearLayout rowAbout;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        tvAvatar = v.findViewById(R.id.tv_avatar);
        tvAccountName = v.findViewById(R.id.tv_account_name);
        tvTimerSummary = v.findViewById(R.id.tv_timer_summary);
        tvSyncSummary = v.findViewById(R.id.tv_sync_summary);
        tvAboutVersion = v.findViewById(R.id.tv_about_version);
        rowAccount = v.findViewById(R.id.row_account);
        rowTimer = v.findViewById(R.id.row_timer);
        rowSync = v.findViewById(R.id.row_sync);
        rowExport = v.findViewById(R.id.row_export);
        rowImport = v.findViewById(R.id.row_import);
        rowAbout = v.findViewById(R.id.row_about);

        tvAboutVersion.setText(BuildConfig.VERSION_NAME);
        rowAccount.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showAccount();
            }
        });
        rowTimer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showTimerSettings();
            }
        });
        rowSync.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showSyncSettings();
            }
        });
        rowAbout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                main().showAbout();
            }
        });
        rowExport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startExport();
            }
        });
        rowImport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startImportPicker();
            }
        });
    }

    private MainActivity main() {
        return (MainActivity) requireActivity();
    }

    @Override
    public void onStart() {
        super.onStart();
        controller = main().controller();
        controller.addListener(this);
        if (controller.state() == null) {
            controller.refresh();
        } else {
            render();
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onChanged() {
        render();
    }

    @Override
    public void onError(String message) {
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(getView(), message);
    }

    private void render() {
        if (controller == null) return;
        Profile profile = controller.profileStore().load();
        Ui.applyAvatar(tvAvatar, profile);
        tvAvatar.setContentDescription(getString(R.string.account_avatar_desc, profile.nickname));
        tvAccountName.setText(profile.nickname);
        AppState state = controller.state();
        if (state != null) {
            Settings s = state.settings;
            tvTimerSummary.setText(getString(R.string.settings_timer_summary,
                    s.pomodoroMinutes, s.shortBreakMinutes, s.longBreakMinutes));
        }
        tvSyncSummary.setText(controller.syncSummary());
    }

    // ---------------- 导出 ----------------

    private void startExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, BackupFiles.defaultExportName(LocalDate.now()));
        try {
            startActivityForResult(intent, REQ_EXPORT);
        } catch (RuntimeException e) {
            feedback(getString(R.string.backup_export_failed, messageOf(e)));
        }
    }

    private void doExport(final Uri uri) {
        final Context ctx = requireContext().getApplicationContext();
        controller.exportStateJson(new AppController.StateCallback() {
            @Override
            public void onReady(final String json) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            BackupFiles.writeText(ctx, uri, json);
                            postResult(getString(R.string.backup_export_done));
                        } catch (IOException e) {
                            postResult(getString(R.string.backup_export_failed, messageOf(e)));
                        }
                    }
                }).start();
            }

            @Override
            public void onError(String message) {
                feedback(getString(R.string.backup_export_failed, message == null ? "" : message));
            }
        });
    }

    // ---------------- 导入 ----------------

    private void startImportPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{ "application/json", "text/plain", "application/octet-stream" });
        try {
            startActivityForResult(intent, REQ_IMPORT);
        } catch (RuntimeException e) {
            feedback(getString(R.string.backup_import_failed, messageOf(e)));
        }
    }

    private void confirmImport(final Uri uri) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.backup_import_title)
                .setMessage(R.string.backup_import_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.backup_import_confirm, (dialog, which) -> readAndImport(uri))
                .show();
    }

    private void readAndImport(final Uri uri) {
        final Context ctx = requireContext().getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String text;
                try {
                    text = BackupFiles.readText(ctx, uri);
                } catch (IOException e) {
                    postResult(getString(R.string.backup_read_failed, messageOf(e)));
                    return;
                }
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!isAdded() || controller == null) return;
                        controller.importStateJson(text, new AppController.DoneCallback() {
                            @Override
                            public void onDone(boolean ok, String message) {
                                feedback(message);
                            }
                        });
                    }
                });
            }
        }).start();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_EXPORT) {
            doExport(data.getData());
        } else if (requestCode == REQ_IMPORT) {
            confirmImport(data.getData());
        }
    }

    private static String messageOf(Throwable e) {
        if (e == null) return "";
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    /** 后台线程把结果投递回主线程显示（Fragment 已分离则忽略） */
    private void postResult(final String message) {
        Activity activity = getActivity();
        if (activity == null) return;
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!isAdded()) return;
                feedback(message);
            }
        });
    }

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(getView(), message);
    }
}
