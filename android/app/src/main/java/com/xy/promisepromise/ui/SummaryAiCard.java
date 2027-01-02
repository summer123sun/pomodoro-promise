package com.xy.promisepromise.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.R;
import com.xy.promisepromise.ai.AiAnalysis;
import com.xy.promisepromise.ai.AiClient;
import com.xy.promisepromise.ai.AiConfig;
import com.xy.promisepromise.ai.AiConfigStore;
import com.xy.promisepromise.ai.AiException;
import com.xy.promisepromise.ai.AiPrompt;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.local.LocalStore;
import com.xy.promisepromise.model.SummaryData;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 总结页的「AI 总结」卡片控制器（批次 7）。
 *
 * 与每日反思页的 AiReviewCard 结构相同（Host 接口 + attach / refresh / release），
 * 但口径不同：这里取的是**所看区间**（年 / 月）的真实数字，不是近 7 日。
 *
 * 落盘用独立的 META_KEY（summary_ai），按「区间」分桶存：
 *   - 不覆盖 ai_analysis（每日反思的 AI 复盘要原样保留）；
 *   - 换区间看到的是那个区间自己的总结，不会串。
 */
public final class SummaryAiCard {

    /** 宿主能力：打开 AI 分析设置子页。 */
    public interface Host {
        void openAiSettings();
    }

    private final View root;
    private final Host host;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private MaterialButton btnGenerate;
    private MaterialButton btnOpenSettings;
    private TextView tvStatus;
    private TextView tvGeneratedAt;
    private LinearLayout contentContainer;

    private AppController controller;
    private AiConfigStore configStore;
    private SummaryStore store;

    /** 当前区间（存储分桶键，年为 "2026"、月为 "2026-01"）。 */
    private String scope = "";
    /** 当前区间的展示名（"2026 年" / "2026 年 1 月"）。 */
    private String scopeLabel = "";
    /** 当前区间的聚合数字（提示词里的每个数字都来自它）。 */
    private SummaryData data;

    private boolean busy;
    private boolean released;

    public SummaryAiCard(View root, Host host) {
        this.root = root;
        this.host = host;
        if (root == null) return;
        btnGenerate = root.findViewById(R.id.btn_summary_ai_generate);
        btnOpenSettings = root.findViewById(R.id.btn_summary_ai_open_settings);
        tvStatus = root.findViewById(R.id.tv_summary_ai_status);
        tvGeneratedAt = root.findViewById(R.id.tv_summary_ai_generated_at);
        contentContainer = root.findViewById(R.id.summary_ai_content_container);
        if (btnGenerate != null) {
            btnGenerate.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    onGenerateClicked();
                }
            });
        }
        if (btnOpenSettings != null) {
            btnOpenSettings.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (host != null) host.openAiSettings();
                }
            });
        }
    }

    /** 绑定控制器（页面进入时调用）。 */
    public void attach(AppController controller) {
        this.controller = controller;
        if (controller == null) return;
        Context ctx = (root == null) ? null : root.getContext();
        if (ctx == null) return;
        configStore = new AiConfigStore(ctx.getApplicationContext());
        store = new SummaryStore(controller.localStore());
    }

    /** 切换到某个区间（区间变了就该看那个区间自己的总结）。 */
    public void setScope(String scope, String scopeLabel, SummaryData data) {
        this.scope = (scope == null) ? "" : scope;
        this.scopeLabel = (scopeLabel == null) ? "" : scopeLabel;
        this.data = data;
        refresh();
    }

    /** 刷新卡片：渲染当前区间已保存的结果。 */
    public void refresh() {
        if (released || root == null) return;
        if (store == null) attach(controller);
        AiAnalysis analysis = (store == null) ? null : store.load(scope);
        renderAnalysis(analysis);
    }

    /** 释放资源（视图销毁时调用）。 */
    public void release() {
        released = true;
        executor.shutdownNow();
    }

    private String str(int resId) {
        Context ctx = (root == null) ? null : root.getContext();
        return (ctx == null) ? "" : ctx.getString(resId);
    }

    /** 取带占位符的字符串资源。 */
    private String str(int resId, Object arg) {
        Context ctx = (root == null) ? null : root.getContext();
        return (ctx == null) ? "" : ctx.getString(resId, arg);
    }

    // ---------------- 生成流程 ----------------

    private void onGenerateClicked() {
        if (busy || released || controller == null) return;
        if (configStore == null) attach(controller);
        if (configStore == null) return;
        if (data == null) {
            showError(str(R.string.summary_ai_empty_scope), false);
            return;
        }

        final AiConfig config = configStore.load();
        if (!config.isConfigured()) {
            showError(str(R.string.summary_ai_not_configured), true);
            return;
        }
        if (config.isPlaintextBlocked()) {
            showError(str(R.string.ai_settings_need_https), true);
            return;
        }
        if (!configStore.privacyAcknowledged()) {
            confirmPrivacyThenGenerate(config);
            return;
        }
        startGenerate(config);
    }

    /** 首次生成前的一次性隐私说明（与 AI 复盘同一套口径）。 */
    private void confirmPrivacyThenGenerate(final AiConfig config) {
        if (root == null || !root.isAttachedToWindow()) return;
        new AlertDialog.Builder(root.getContext())
                .setTitle(R.string.ai_review_privacy_title)
                .setMessage(R.string.ai_review_privacy_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.ai_review_privacy_ok,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                if (configStore != null) configStore.setPrivacyAcknowledged(true);
                                startGenerate(config);
                            }
                        })
                .show();
    }

    /** 后台调用模型，主线程刷新界面。 */
    private void startGenerate(final AiConfig config) {
        busy = true;
        showLoading();
        final String systemPrompt = config.systemPrompt.isEmpty()
                ? str(R.string.summary_ai_system_prompt) : config.systemPrompt;
        final String userPrompt = buildUserPrompt();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                String content = null;
                String error = null;
                try {
                    content = new AiClient().requestCompletion(config, systemPrompt, userPrompt);
                } catch (AiException e) {
                    error = e.getMessage();
                } catch (RuntimeException e) {
                    error = str(R.string.summary_ai_error_generic);
                }
                final String reply = content;
                final String failure = error;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (released || root == null) return;
                        if (reply == null) {
                            showError(failure == null ? "" : failure, true);
                            return;
                        }
                        AiAnalysis analysis = AiAnalysis.parse(reply, nowIso());
                        if (store != null) {
                            store.save(scope, analysis);
                        }
                        renderAnalysis(analysis);
                    }
                });
            }
        });
    }

    /** 提示词：只带这个区间的真实聚合数字，不带任何逐条记录原文。 */
    private String buildUserPrompt() {
        SummaryData d = data;
        String head = str(R.string.summary_ai_prompt_head_fmt);
        String tail = str(R.string.summary_ai_prompt_tail_fmt);
        String top = "";
        if (d.topActivityTitles != null && !d.topActivityTitles.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String title : d.topActivityTitles) {
                if (sb.length() > 0) sb.append("、");
                sb.append(title);
            }
            top = sb.toString();
        } else {
            top = str(R.string.summary_ai_no_activity);
        }
        String signedError = d.totalEstimateError > 0
                ? ("+" + d.totalEstimateError) : String.valueOf(d.totalEstimateError);
        head = String.format(head, scopeLabel,
                Integer.valueOf(d.calendarDays),
                Integer.valueOf(d.totalPomodoros),
                Integer.valueOf(d.totalMinutes),
                Integer.valueOf(d.activeDays),
                Integer.valueOf(d.daysWithRecord),
                fmt1(d.avgPerRecordDay),
                Integer.valueOf(d.longestStreak),
                Integer.valueOf(d.currentStreak));
        tail = String.format(tail,
                Integer.valueOf(d.bestDayPomodoros),
                (d.bestDay == null || d.bestDay.isEmpty()) ? "-" : d.bestDay,
                signedError,
                fmt1(d.avgEstimateError),
                Integer.valueOf(d.reestimates),
                Integer.valueOf(d.tasksTotal),
                Integer.valueOf(d.tasksDone),
                Integer.valueOf(d.completionRate),
                top);
        return head + "\n" + tail;
    }

    /** 小数保留一位（去掉多余的 0）。 */
    private static String fmt1(double value) {
        double v = Math.round(value * 10d) / 10d;
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private static String nowIso() {
        return Rules.isoFromMs(System.currentTimeMillis());
    }

    // ---------------- 渲染 ----------------

    private void showLoading() {
        if (tvStatus == null) return;
        tvStatus.setText(R.string.summary_ai_status_loading);
        tvStatus.setTextColor(ContextCompat.getColor(root.getContext(), R.color.muted_ink));
        setOpenSettingsVisible(false);
        Ui.setEnabledVisible(btnGenerate, false);
        if (contentContainer != null) contentContainer.removeAllViews();
        if (tvGeneratedAt != null) tvGeneratedAt.setVisibility(View.GONE);
    }

    private void showError(String message, boolean openSettings) {
        if (tvStatus == null) return;
        tvStatus.setText(message == null ? "" : message);
        tvStatus.setTextColor(ContextCompat.getColor(root.getContext(), R.color.danger));
        setOpenSettingsVisible(openSettings);
        Ui.setEnabledVisible(btnGenerate, true);
        if (contentContainer != null) contentContainer.removeAllViews();
        if (tvGeneratedAt != null) tvGeneratedAt.setVisibility(View.GONE);
    }

    private void setOpenSettingsVisible(boolean visible) {
        if (btnOpenSettings == null) return;
        btnOpenSettings.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    /** 渲染已保存的结果：四段结构或纯文本兜底。 */
    private void renderAnalysis(AiAnalysis analysis) {
        if (tvStatus == null || contentContainer == null) return;
        contentContainer.removeAllViews();
        Ui.setEnabledVisible(btnGenerate, true);
        setOpenSettingsVisible(false);
        if (analysis == null || !analysis.hasContent()) {
            tvStatus.setText(R.string.summary_ai_status_empty);
            tvStatus.setTextColor(ContextCompat.getColor(root.getContext(), R.color.muted_ink));
            if (tvGeneratedAt != null) tvGeneratedAt.setVisibility(View.GONE);
            if (btnGenerate != null) btnGenerate.setText(R.string.summary_ai_generate);
            return;
        }
        tvStatus.setText(R.string.summary_ai_status_done);
        tvStatus.setTextColor(ContextCompat.getColor(root.getContext(), R.color.muted_ink));
        if (btnGenerate != null) btnGenerate.setText(R.string.summary_ai_regenerate);
        if (tvGeneratedAt != null) {
            tvGeneratedAt.setVisibility(View.VISIBLE);
            tvGeneratedAt.setText(str(R.string.summary_ai_generated_at_fmt, analysis.generatedAt));
        }

        LayoutInflater inflater = LayoutInflater.from(root.getContext());
        if (analysis.structured) {
            String[] titles = AiPrompt.SECTION_TITLES;
            for (int i = 0; i < titles.length && i < analysis.sections.size(); i++) {
                String body = analysis.section(i);
                View item = inflater.inflate(R.layout.item_ai_section, contentContainer, false);
                ((TextView) item.findViewById(R.id.tv_ai_section_title)).setText(titles[i]);
                ((TextView) item.findViewById(R.id.tv_ai_section_body)).setText(
                        body.isEmpty() ? str(R.string.summary_ai_section_empty) : body);
                contentContainer.addView(item);
            }
        } else {
            View item = inflater.inflate(R.layout.item_ai_section, contentContainer, false);
            ((TextView) item.findViewById(R.id.tv_ai_section_title)).setText(R.string.summary_ai_plain_title);
            ((TextView) item.findViewById(R.id.tv_ai_section_body)).setText(analysis.rawText);
            contentContainer.addView(item);
        }
    }

    /**
     * 总结 AI 结果的本机 sidecar（按档案分区，键 summary_ai）。
     *
     * 值是一个「区间 → 分析结果」的映射：换区间看的是那个区间自己的总结；
     * 不动 ai_analysis，每日反思的 AI 复盘保持原样。
     */
    static final class SummaryStore {

        /** LocalStore 扩展元数据键名（分区后形如 meta_p_xxx_summary_ai）。 */
        static final String META_KEY = "summary_ai";

        private final LocalStore store;

        SummaryStore(LocalStore store) {
            this.store = store;
        }

        /** 读取某个区间已保存的结果（没有时返回 null）。 */
        AiAnalysis load(String scope) {
            if (store == null || scope == null || scope.isEmpty()) return null;
            Map<String, Object> all = loadAll();
            Map<String, Object> one = Values.asMap(all.get(scope));
            if (one == null) return null;
            return AiAnalysis.fromJson(one);
        }

        /** 写入某个区间的结果（覆盖同区间的旧结果，其它区间不动）。 */
        void save(String scope, AiAnalysis analysis) {
            if (store == null || scope == null || scope.isEmpty() || analysis == null) return;
            Map<String, Object> all = loadAll();
            all.put(scope, analysis.toJson());
            synchronized (LocalStore.LOCK) {
                store.saveMeta(META_KEY, JsonWriter.write(all));
            }
        }

        private Map<String, Object> loadAll() {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            if (store == null) return out;
            String raw;
            synchronized (LocalStore.LOCK) {
                raw = store.loadMeta(META_KEY);
            }
            if (raw == null || raw.trim().isEmpty()) return out;
            try {
                Map<String, Object> parsed = Json.parseObject(raw);
                if (parsed != null) out.putAll(parsed);
            } catch (RuntimeException e) {
                // 存坏了就当没有结果，不让展示层崩
                return new LinkedHashMap<String, Object>();
            }
            return out;
        }
    }
}
