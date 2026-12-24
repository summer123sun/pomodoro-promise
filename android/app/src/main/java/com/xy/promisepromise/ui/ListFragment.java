package com.xy.promisepromise.ui;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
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
 * 清单视图：搜索 + 分段筛选（全部 / 未完成 / 已完成 / 计划外）、点行编辑、长按或 ⋮ 菜单删除（二次确认）、
 * 底部固定「提交今日承诺（已选 n）」。
 */
public class ListFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private LinearLayout activityContainer;
    private MaterialButton btnAdd;
    private MaterialButton btnCommit;
    private EditText etSearch;
    private MaterialButton filterAll;
    private MaterialButton filterOpen;
    private MaterialButton filterDone;
    private MaterialButton filterUnplanned;

    private ListFilter.Mode mode = ListFilter.Mode.ALL;
    private String query = "";

    /** 已勾选待提交的活动 id（跨重绘保持） */
    private final Set<String> selected = new LinkedHashSet<String>();

    /** 已经播过进场动画的活动 id（避免刷新时反复重播，SPEC §15.5） */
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
        etSearch = v.findViewById(R.id.et_search);
        filterAll = v.findViewById(R.id.filter_all);
        filterOpen = v.findViewById(R.id.filter_open);
        filterDone = v.findViewById(R.id.filter_done);
        filterUnplanned = v.findViewById(R.id.filter_unplanned);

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
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString();
                render();
            }
        });
        filterAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.ALL);
            }
        });
        filterOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.OPEN);
            }
        });
        filterDone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.DONE);
            }
        });
        filterUnplanned.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.UNPLANNED);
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
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(getView(), message);
    }

    private void setMode(ListFilter.Mode next) {
        if (mode == next) return;
        mode = next;
        render();
    }

    private void clearFilters() {
        mode = ListFilter.Mode.ALL;
        query = "";
        if (etSearch != null) etSearch.setText("");
        render();
    }

    private void render() {
        if (controller == null) return;
        final AppState s = controller.state();
        if (s == null) return;

        // 清理已不存在或已完成（不可再提交）的选中项
        Set<String> committable = new LinkedHashSet<String>();
        for (ActivityItem a : s.activityList) {
            if (!a.done) committable.add(a.id);
        }
        selected.retainAll(committable);

        renderFilterButtons();
        updateCommitButton();

        activityContainer.removeAllViews();
        final List<ActivityItem> all = s.activityList;
        if (all.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_list,
                    getString(R.string.list_empty),
                    getString(R.string.list_empty_action),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            showActivityDialog(null);
                        }
                    });
            activityContainer.addView(empty);
            return;
        }
        final List<ActivityItem> filtered = ListFilter.apply(all, query, mode);
        if (filtered.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_list,
                    getString(R.string.list_empty_filtered),
                    getString(R.string.list_empty_filtered_action),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            clearFilters();
                        }
                    });
            activityContainer.addView(empty);
            return;
        }
        int newIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (final ActivityItem activity : filtered) {
            View row = inflater.inflate(R.layout.item_activity, activityContainer, false);
            TextView title = row.findViewById(R.id.title);
            TextView sub = row.findViewById(R.id.sub);
            CheckBox check = row.findViewById(R.id.check);
            MaterialButton more = row.findViewById(R.id.btn_more);

            title.setText((activity.unplanned ? "U " : "") + activity.title);
            if (activity.deadline != null && !activity.deadline.isEmpty()) {
                sub.setText(getString(R.string.list_deadline, activity.estimate, activity.deadline));
            } else {
                sub.setText(getString(R.string.list_estimate, activity.estimate));
            }

            if (activity.done) {
                check.setVisibility(View.INVISIBLE);
                check.setOnClickListener(null);
                title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                title.setTextColor(ContextCompat.getColor(requireContext(), R.color.muted));
            } else {
                check.setVisibility(View.VISIBLE);
                check.setChecked(selected.contains(activity.id));
                check.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        if (((CheckBox) view).isChecked()) {
                            selected.add(activity.id);
                        } else {
                            selected.remove(activity.id);
                        }
                        updateCommitButton();
                    }
                });
            }

            more.setContentDescription(getString(R.string.list_row_more_desc, activity.title));
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showRowMenu(activity);
                }
            });
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showActivityDialog(activity);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View view) {
                    showRowMenu(activity);
                    return true;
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

    private void renderFilterButtons() {
        styleFilterButton(filterAll, mode == ListFilter.Mode.ALL);
        styleFilterButton(filterOpen, mode == ListFilter.Mode.OPEN);
        styleFilterButton(filterDone, mode == ListFilter.Mode.DONE);
        styleFilterButton(filterUnplanned, mode == ListFilter.Mode.UNPLANNED);
    }

    private void styleFilterButton(MaterialButton button, boolean active) {
        if (button == null) return;
        if (active) {
            button.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.tomato_soft)));
            button.setTextColor(ContextCompat.getColor(requireContext(), R.color.ink));
            button.setStrokeColor(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.tomato)));
        } else {
            button.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
            button.setTextColor(ContextCompat.getColor(requireContext(), R.color.muted));
            button.setStrokeColor(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.line_strong)));
        }
    }

    private void updateCommitButton() {
        if (btnCommit == null) return;
        int count = selected.size();
        btnCommit.setText(count > 0
                ? getString(R.string.list_btn_commit_n, count)
                : getString(R.string.list_btn_commit));
        Ui.setEnabledVisible(btnCommit, count > 0);
    }

    private void commitSelection() {
        if (selected.isEmpty()) {
            feedback(getString(R.string.list_commit_need_one));
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityIds", new ArrayList<String>(selected));
        controller.write("POST", "/api/today/commit", body);
        selected.clear();
        updateCommitButton();
    }

    /** 行菜单（长按 / ⋮）：编辑或删除（删除带二次确认） */
    private void showRowMenu(final ActivityItem activity) {
        final String[] items = { getString(R.string.list_row_edit), getString(R.string.list_row_delete) };
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.list_row_menu)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        showActivityDialog(activity);
                    } else {
                        confirmDelete(activity);
                    }
                })
                .show();
    }

    private void confirmDelete(final ActivityItem activity) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.list_delete_title)
                .setMessage(getString(R.string.list_delete_message, activity.title))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.list_delete_confirm, (dialog, which) -> {
                    controller.write("DELETE", "/api/activities/" + activity.id, null);
                    selected.remove(activity.id);
                    updateCommitButton();
                    feedback(getString(R.string.list_deleted, activity.title));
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
                .setTitle(isNew ? R.string.dialog_activity_new_title : R.string.dialog_activity_edit_title)
                .setView(view)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(isNew ? R.string.dialog_activity_create : R.string.common_save,
                        (dialog, which) -> {
                            String title = etTitle.getText().toString().trim();
                            if (title.isEmpty()) {
                                feedback(getString(R.string.dialog_activity_title_required));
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

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(getView(), message);
    }
}
