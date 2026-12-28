package com.xy.promisepromise.ui;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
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
import java.util.List;

/**
 * 本地账号页：头像 / 昵称 / 加入天数 / 累计完成番茄（来自本机记录），
 * 设备内多档案列表（切换 / 新建 / 重命名改头像）、重看新手引导、
 * 重置当前档案数据（二次确认，保留其它档案与同步设置）。
 * 账号与档案只保存在设备本地，不进入状态文件与同步账本。
 */
public class AccountFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private TextView tvAvatarBig;
    private TextView tvNickname;
    private TextView tvJoined;
    private TextView tvPomodoros;
    private LinearLayout profileList;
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
        // 本轮 §A：头像分组白卡挂一层微动装饰（浆果 + 叶片），装饰层落在卡片内容之下。
        // 落位取卡片右上角：卡片正文居中排布，右上角是空白区，装饰不会压在文字与数字上。
        GardenDecorView.attach(v.findViewById(R.id.account_card),
                GardenDecorView.mask(GardenDecorView.KIND_BERRY, GardenDecorView.KIND_LEAF),
                GardenDecorView.ANCHOR_TOP_RIGHT, 51, 1, 0.8f);
        tvAvatarBig = v.findViewById(R.id.tv_avatar_big);
        tvNickname = v.findViewById(R.id.tv_nickname);
        tvJoined = v.findViewById(R.id.tv_joined);
        tvPomodoros = v.findViewById(R.id.tv_pomodoros);
        profileList = v.findViewById(R.id.profile_list);

        v.findViewById(R.id.btn_edit_account).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (controller == null) return;
                showEditProfileDialog(controller.currentProfile());
            }
        });
        v.findViewById(R.id.btn_new_profile).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showCreateProfileDialog();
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
        Profile profile = controller.currentProfile();
        Ui.applyAvatar(tvAvatarBig, profile);
        tvAvatarBig.setContentDescription(getString(R.string.account_avatar_desc, profile.nickname));
        tvNickname.setText(profile.nickname);
        tvJoined.setText(getString(R.string.account_joined, profile.joinedDays(LocalDate.now())));
        tvPomodoros.setText(getString(R.string.account_pomodoros, totalPomodoros()));
        renderProfiles();
    }

    /**
     * 档案列表：头像 + 昵称 + 创建 / 最近使用时间，当前档案带「当前」标识。
     * 点击其它档案即切换（切换前先落盘当前档案状态）；点击当前档案或长按任意行进入改名。
     */
    private void renderProfiles() {
        if (profileList == null || controller == null) return;
        profileList.removeAllViews();
        List<Profile> list = controller.profiles();
        String currentId = controller.currentProfile().id;
        for (final Profile p : list) {
            View row = LayoutInflater.from(requireContext())
                    .inflate(R.layout.item_profile_row, profileList, false);
            TextView avatar = row.findViewById(R.id.tv_profile_avatar);
            TextView name = row.findViewById(R.id.tv_profile_name);
            TextView meta = row.findViewById(R.id.tv_profile_meta);
            TextView badge = row.findViewById(R.id.tv_profile_badge);
            Ui.applyAvatar(avatar, p);
            avatar.setContentDescription(getString(R.string.account_avatar_desc, p.nickname));
            name.setText(p.nickname);
            meta.setText(getString(R.string.account_profile_meta, dateOf(p.createdAt), dateOf(p.lastUsedAt)));
            final boolean isCurrent = p.id.equals(currentId);
            badge.setVisibility(isCurrent ? View.VISIBLE : View.GONE);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (isCurrent) {
                        showEditProfileDialog(p);
                    } else {
                        confirmSwitch(p);
                    }
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showEditProfileDialog(p);
                    return true;
                }
            });
            profileList.addView(row);
        }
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

    /** 切换档案前确认：当前有运行中的计时时先提示，避免计时状态落到别的档案。 */
    private void confirmSwitch(final Profile target) {
        if (controller == null) return;
        if (!controller.isTimerRunning()) {
            doSwitch(target);
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.account_switch_running_title)
                .setMessage(R.string.account_switch_running_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.account_switch_stop_and_switch, (dialog, which) ->
                        controller.write("POST", "/api/timer/stop", null,
                                new AppController.WriteCallback() {
                                    @Override
                                    public void onSuccess(AppState state) {
                                        doSwitch(target);
                                    }
                                }))
                .show();
    }

    /** 执行切换：控制器负责当前档案落盘 → 换分区 → 载入目标档案 → 全局刷新。 */
    private void doSwitch(final Profile target) {
        if (controller == null) return;
        controller.switchProfile(target.id, new AppController.DoneCallback() {
            @Override
            public void onDone(boolean ok, String message) {
                Ui.show(getView(), message);
                render();
            }
        });
    }

    /** 重命名 / 改头像（复用昵称编辑弹层与头像色选项）。 */
    private void showEditProfileDialog(final Profile target) {
        if (controller == null || target == null) return;
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_edit_nickname, null, false);
        final EditText etNickname = view.findViewById(R.id.et_nickname);
        etNickname.setText(target.nickname);
        etNickname.setSelection(etNickname.getText().length());

        final MaterialButton[] options = {
                view.findViewById(R.id.avatar_tomato),
                view.findViewById(R.id.avatar_ok),
                view.findViewById(R.id.avatar_ink)
        };
        final String[] keys = Profile.AVATAR_KEYS;
        final String[] selectedKey = { target.avatarKey };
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
                .setTitle(R.string.account_profile_edit_title)
                .setView(view)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.account_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            controller.updateProfile(target.id, etNickname.getText().toString(), selectedKey[0],
                    new AppController.DoneCallback() {
                        @Override
                        public void onDone(boolean ok, String message) {
                            Ui.show(getView(), message);
                            render();
                        }
                    });
            dialog.dismiss();
        }));
        dialog.show();
    }

    /** 新建档案：填昵称 + 选头像，创建后直接切过去（空数据起步）。 */
    private void showCreateProfileDialog() {
        if (controller == null) return;
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_edit_nickname, null, false);
        final EditText etNickname = view.findViewById(R.id.et_nickname);
        final MaterialButton[] options = {
                view.findViewById(R.id.avatar_tomato),
                view.findViewById(R.id.avatar_ok),
                view.findViewById(R.id.avatar_ink)
        };
        final String[] keys = Profile.AVATAR_KEYS;
        final String[] selectedKey = { Profile.AVATAR_TOMATO };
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
                .setTitle(R.string.account_new_profile_title)
                .setView(view)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.account_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            controller.createProfile(etNickname.getText().toString(), selectedKey[0],
                    new AppController.DoneCallback() {
                        @Override
                        public void onDone(boolean ok, String message) {
                            Ui.show(getView(), message);
                            render();
                        }
                    });
            dialog.dismiss();
        }));
        dialog.show();
    }

    private static void refreshAvatarOptions(MaterialButton[] options, String[] keys, String selectedKey) {
        for (int i = 0; i < options.length && i < keys.length; i++) {
            Ui.styleAvatarOption(options[i], keys[i].equals(selectedKey));
        }
    }

    /** ISO 时间取日期部分（与账号页加入天数口径一致）。 */
    private static String dateOf(String iso) {
        if (iso == null || iso.length() < 10) return "";
        return iso.substring(0, 10);
    }

    private void confirmReset() {
        if (controller == null) return;
        final String who = controller.currentProfile().nickname;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.account_reset_title)
                .setMessage(getString(R.string.account_reset_message, who))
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
