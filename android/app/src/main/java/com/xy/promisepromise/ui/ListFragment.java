package com.xy.promisepromise.ui;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.AppState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 清单视图：活动清单的增删改、预估番茄数、最后期限、计划外 U 标记，
 * 以及「提交为今日承诺」（POST /api/today/commit）。
 */
public class ListFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private LinearLayout activityContainer;
    private MaterialButton btnAdd;
    private MaterialButton btnCommit;

    /** 已勾选待提交的活动 id（跨重绘保持） */
    private final Set<String> selected = new LinkedHashSet<String>();

    /** 已经播过进场动画的活动 id（避免轮询刷新时反复重播，SPEC §15.5） */
    private final Set<String> animatedActivityIds = new LinkedHashSet<String>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_list, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        activityContainer = v.findViewById(R.id.activity_container);
        btnAdd = v.findViewById(R.id.btn_add);
        btnCommit = v.findViewById(R.id.btn_commit);
        btnAdd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showActivityDialog(null);
            }
        });
        btnCommit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                commitSelection();
            }
        });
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
        toast(message);
    }

    @Override
    public void onNotice(String message) {
        toast(message);
    }

    private void render() {
        final AppState s = controller.state();
        if (s == null) return;
        activityContainer.removeAllViews();
        final List<ActivityItem> activities = s.openActivities();
        if (activities.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_list,
                    "清单是空的。先写下一个「完成后的状态」，比如「客厅整洁」，再填预估番茄数。",
                    "新增第一个活动",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            showActivityDialog(null);
                        }
                    });
            activityContainer.addView(empty);
            return;
        }
        int newIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (final ActivityItem activity : activities) {
            View row = inflater.inflate(R.layout.item_activity, activityContainer, false);
            TextView title = row.findViewById(R.id.title);
            TextView sub = row.findViewById(R.id.sub);
            CheckBox check = row.findViewById(R.id.check);
            MaterialButton edit = row.findViewById(R.id.btn_edit);
            MaterialButton delete = row.findViewById(R.id.btn_delete);

            title.setText((activity.unplanned ? "U " : "") + activity.title);
            StringBuilder sb = new StringBuilder();
            sb.append("预估 ").append(activity.estimate).append(" 个番茄钟");
            if (activity.deadline != null && !activity.deadline.isEmpty()) {
                sb.append(" · 期限 ").append(activity.deadline);
            }
            sub.setText(sb.toString());

            check.setChecked(selected.contains(activity.id));
            check.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (check.isChecked()) {
                        selected.add(activity.id);
                    } else {
                        selected.remove(activity.id);
                    }
                }
            });

            edit.setContentDescription("编辑活动：" + activity.title);
            delete.setContentDescription("删除活动：" + activity.title);

            edit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showActivityDialog(activity);
                }
            });
            delete.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    confirmDelete(activity);
                }
            });
            activityContainer.addView(row);
            if (!animatedActivityIds.contains(activity.id)) {
                animatedActivityIds.add(activity.id);
                newIndex = Math.min(newIndex, activityContainer.getChildCount() - 1);
            }
        }
        if (newIndex < activityContainer.getChildCount()) {
            Motion.staggerIn(activityContainer, newIndex);
        }
    }

    private void commitSelection() {
        if (selected.isEmpty()) {
            toast("请至少选择一个活动");
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityIds", new ArrayList<String>(selected));
        controller.write("POST", "/api/today/commit", body);
        selected.clear();
    }

    private void confirmDelete(final ActivityItem activity) {
        new AlertDialog.Builder(requireContext())
                .setTitle("删除活动？")
                .setMessage("「" + activity.title + "」将从清单中移除。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    controller.write("DELETE", "/api/activities/" + activity.id, null);
                    selected.remove(activity.id);
                })
                .show();
    }

    /** 新增 / 编辑活动 */
    private void showActivityDialog(final ActivityItem existing) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_activity, null, false);
        final EditText etTitle = view.findViewById(R.id.et_title);
        final EditText etEstimate = view.findViewById(R.id.et_estimate);
        final EditText etDeadline = view.findViewById(R.id.et_deadline);
        final androidx.appcompat.widget.SwitchCompat swUnplanned = view.findViewById(R.id.sw_unplanned);

        if (existing != null) {
            etTitle.setText(existing.title);
            etEstimate.setText(String.valueOf(existing.estimate));
            if (existing.deadline != null) {
                etDeadline.setText(existing.deadline);
            }
            swUnplanned.setChecked(existing.unplanned);
        }

        final boolean isNew = (existing == null);
        new AlertDialog.Builder(requireContext())
                .setTitle(isNew ? "新增活动" : "编辑活动")
                .setView(view)
                .setNegativeButton("取消", null)
                .setPositiveButton(isNew ? "新增" : "保存", (dialog, which) -> {
                    String title = etTitle.getText().toString().trim();
                    if (title.isEmpty()) {
                        toast("活动标题不能为空");
                        return;
                    }
                    int estimate;
                    try {
                        estimate = Integer.parseInt(etEstimate.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        estimate = 0;
                    }
                    Map<String, Object> body = new LinkedHashMap<String, Object>();
                    body.put("title", title);
                    body.put("estimate", estimate);
                    String deadline = etDeadline.getText().toString().trim();
                    body.put("deadline", deadline.isEmpty() ? null : deadline);
                    body.put("unplanned", swUnplanned.isChecked());
                    if (isNew) {
                        controller.write("POST", "/api/activities", body);
                    } else {
                        controller.write("PATCH", "/api/activities/" + existing.id, body);
                    }
                })
                .show();
    }

    private void toast(String message) {
        if (message == null || message.isEmpty()) return;
        if (getContext() == null) return;
        Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
    }
}
