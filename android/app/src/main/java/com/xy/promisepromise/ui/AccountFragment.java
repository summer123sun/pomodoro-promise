package com.xy.promisepromise.ui;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.RecordRow;

import java.time.LocalDate;

/**
 * 本地账号页：头像 / 昵称 / 加入天数 / 累计完成番茄（来自本机记录），
 * 支持编辑昵称与头像色、重看新手引导、重置本地数据（二次确认，保留账号与同步设置）。
 * 账号只保存在设备本地，不进入状态文件与同步账本。
 */
public class AccountFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private TextView tvAvatarBig;
    private TextView tvNickname;
    private TextView tvJoined;
    private TextView tvPomodoros;
    private boolean entered;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_account, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        v.findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                getParentFragmentManager().popBackStack();
            }
        });
        ((TextView) v.findViewById(R.id.tv_subpage_title)).setText(R.string.account_title);
        tvAvatarBig = v.findViewById(R.id.tv_avatar_big);
        tvNickname = v.findViewById(R.id.tv_nickname);
        tvJoined = v.findViewById(R.id.tv_joined);
        tvPomodoros = v.findViewById(R.id.tv_pomodoros);

        v.findViewById(R.id.btn_edit_account).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showEditDialog();
            }
        });
        v.findViewById(R.id.btn_replay_onboarding).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Intent intent = new Intent(requireContext(), OnboardingActivity.class);
                intent.putExtra(OnboardingActivity.EXTRA_REPLAY, true);
                startActivity(intent);
            }
        });
        v.findViewById(R.id.btn_reset_data).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                confirmReset();
            }
        });
        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                playEntrance();
            }
        });
    }

    /** 页面进入：返回标题 + 头像玻璃卡 + 操作卡错峰 3D 上浮，头像卡高光扫过一次（尊重系统动画开关）。 */
    private void playEntrance() {
        if (entered || getView() == null) return;
        entered = true;
        final View card = getView().findViewById(R.id.account_card);
        Motion.enterStagger(70L, getView().findViewById(R.id.account_header), card,
                getView().findViewById(R.id.account_actions));
        if (card != null) {
            card.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    Motion.sheen(card, 24f);
                }
            }, 140L);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        controller = ((MainActivity) requireActivity()).controller();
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
        Ui.applyAvatar(tvAvatarBig, profile);
        tvAvatarBig.setContentDescription(getString(R.string.account_avatar_desc, profile.nickname));
        tvNickname.setText(profile.nickname);
        tvJoined.setText(getString(R.string.account_joined, profile.joinedDays(LocalDate.now())));
        tvPomodoros.setText(getString(R.string.account_pomodoros, totalPomodoros()));
    }

    /** 累计完成番茄 = 历史记录之和 + 今日实时完成数（避免今日记录重复计数）。 */
    private int totalPomodoros() {
        AppState s = controller.state();
        if (s == null) return 0;
        int total = s.today.pomodorosCompleted;
        String today = s.today.date;
        for (RecordRow r : s.records) {
            if (!r.date.equals(today)) total += r.pomodoros;
        }
        return total;
    }

    private void showEditDialog() {
        if (controller == null) return;
        final Profile current = controller.profileStore().load();
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_edit_nickname, null, false);
        final EditText etNickname = view.findViewById(R.id.et_nickname);
        etNickname.setText(current.nickname);
        etNickname.setSelection(etNickname.getText().length());

        final MaterialButton[] options = {
                view.findViewById(R.id.avatar_tomato),
                view.findViewById(R.id.avatar_ok),
                view.findViewById(R.id.avatar_ink)
        };
        final String[] keys = Profile.AVATAR_KEYS;
        final String[] selectedKey = { current.avatarKey };
        refreshAvatarOptions(options, keys, selectedKey[0]);
        for (int i = 0; i < options.length; i++) {
            final int index = i;
            options[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedKey[0] = keys[index];
                    refreshAvatarOptions(options, keys, selectedKey[0]);
                }
            });
        }

        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.account_edit_title)
                .setView(view)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.account_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Profile updated = current
                    .withNickname(etNickname.getText().toString())
                    .withAvatarKey(selectedKey[0])
                    .withOnboarded(true);
            controller.profileStore().save(updated);
            render();
            Ui.show(getView(), getString(R.string.account_saved));
            dialog.dismiss();
        }));
        dialog.show();
    }

    private static void refreshAvatarOptions(MaterialButton[] options, String[] keys, String selectedKey) {
        for (int i = 0; i < options.length && i < keys.length; i++) {
            Ui.styleAvatarOption(options[i], keys[i].equals(selectedKey));
        }
    }

    private void confirmReset() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.account_reset_title)
                .setMessage(R.string.account_reset_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.account_reset_confirm, (dialog, which) -> {
                    if (controller == null) return;
                    controller.resetLocalData(new AppController.DoneCallback() {
                        @Override
                        public void onDone(boolean ok, String message) {
                            Ui.show(getView(), message);
                        }
                    });
                })
                .show();
    }
}
