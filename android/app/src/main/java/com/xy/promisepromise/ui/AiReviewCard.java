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
import com.xy.promisepromise.ai.AiAnalysisStore;
import com.xy.promisepromise.ai.AiClient;
import com.xy.promisepromise.ai.AiConfig;
import com.xy.promisepromise.ai.AiConfigStore;
import com.xy.promisepromise.ai.AiException;
import com.xy.promisepromise.ai.AiPrompt;
import com.xy.promisepromise.ai.AiSummary;
import com.xy.promisepromise.local.AchievementStore;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Stats;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 回顾页的「AI 复盘」卡片控制器（需求 §1.3 / §1.4）。
 *
 * 职责：
 *   - 渲染当前档案已保存的复盘结果（四段结构或纯文本兜底）；
 *   - 收集近 7 日统计摘要，后台线程调用模型，主线程只更新界面；
 *   - 失败分类给出可读中文提示，并提供「打开设置」入口；
 *   - 首次生成前一次性说明「统计摘要会发给第三方模型服务」，用户确认后才发送。
 *
 * 结果按档案分区存放（见 AiAnalysisStore），切换档案后看到的是本档案自己的分析。
 */
public final class AiReviewCard {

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
    private AiAnalysisStore analysisStore;

    private boolean busy;
    private boolean released;

    public AiReviewCard(View root, Host host) {
        this.root = root;
        this.host = host;
        if (root == null) return;
        btnGenerate = root.findViewById(R.id.btn_ai_generate);
        btnOpenSettings = root.findViewById(R.id.btn_ai_open_settings);
        tvStatus = root.findViewById(R.id.tv_ai_status);
        tvGeneratedAt = root.findViewById(R.id.tv_ai_generated_at);
        contentContainer = root.findViewById(R.id.ai_content_container);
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

    /** 取字符串资源（视图脱离窗口后仍可用）。 */
    private String str(int resId) {
        Context ctx = (root == null) ? null : root.getContext();
        return (ctx == null) ? "" : ctx.getString(resId);
    }

    /** 取带占位符的字符串资源。 */
    private String str(int resId, Object arg) {
        Context ctx = (root == null) ? null : root.getContext();
        return (ctx == null) ? "" : ctx.getString(resId, arg);
    }

    /** 绑定控制器（页面进入时调用）。 */
    public void attach(AppController controller) {
        this.controller = controller;
        if (controller == null) return;
        Context ctx = root == null ? null : root.getContext();
        if (ctx == null) return;
        configStore = new AiConfigStore(ctx.getApplicationContext());
        analysisStore = new AiAnalysisStore(controller.localStore());
    }

    /** 刷新卡片：渲染当前档案已保存的结果。 */
    public void refresh() {
        if (released || root == null) return;
        if (analysisStore == null) attach(controller);
        AiAnalysis analysis = (analysisStore == null) ? null : analysisStore.load();
        renderAnalysis(analysis);
    }

    /** 释放资源（视图销毁时调用）。 */
    public void release() {
        released = true;
        executor.shutdownNow();
    }

    // ---------------- 生成流程 ----------------

    private void onGenerateClicked() {
        if (busy || released || controller == null) return;
        if (configStore == null) attach(controller);
        if (configStore == null) return;

        final AiConfig config = configStore.load();
        if (!config.isConfigured()) {
            showError(str(R.string.ai_review_not_configured), true);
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

    /** 首次生成前的一次性隐私说明。 */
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
        final AiSummary summary = buildSummary();
        final String profileId = currentProfileId();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                String content = null;
                String error = null;
                try {
                    content = new AiClient().requestCompletion(config, summary);
                } catch (AiException e) {
                    error = e.getMessage();
                } catch (RuntimeException e) {
                    error = str(R.string.ai_review_error_generic);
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
                        if (analysisStore != null && profileId.equals(currentProfileId())) {
                            analysisStore.save(analysis);
                            // 首次生成 AI 复盘：记一次事件（只记首次，不覆盖已有时间），供「首次 AI 复盘」成就使用
                            new AchievementStore(controller.localStore()).record("first_ai", nowIso());
                            renderAnalysis(analysis);
                        } else {
                            renderAnalysis(analysis);
                            Ui.show(root, str(R.string.ai_review_profile_switched));
                        }
                    }
                });
            }
        });
    }

    /** 汇总近 7 日统计（只取聚合数字与活动名称）。 */
    private AiSummary buildSummary() {
        if (controller == null) return AiSummary.empty();
        AppState state = controller.state();
        Stats stats = controller.stats();
        List<RecordRow> records = controller.records();
        RecordRow todayRow = controller.todayRecord();
        String todayIso = (state != null && state.today != null && !state.today.date.isEmpty())
                ? state.today.date : "";
        return AiSummary.build(todayIso, records, todayRow, stats, state);
    }

    private String currentProfileId() {
        if (controller == null || controller.currentProfile() == null) return "";
        return controller.currentProfile().id;
    }

    private static String nowIso() {
        return com.xy.promisepromise.engine.Rules.isoFromMs(System.currentTimeMillis());
    }

    // ---------------- 渲染 ----------------

    private void showLoading() {
        if (tvStatus == null) return;
        tvStatus.setText(R.string.ai_review_loading);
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
            tvStatus.setText(R.string.ai_review_empty);
            tvStatus.setTextColor(ContextCompat.getColor(root.getContext(), R.color.muted_ink));
            if (tvGeneratedAt != null) tvGeneratedAt.setVisibility(View.GONE);
            if (btnGenerate != null) btnGenerate.setText(R.string.ai_review_generate);
            return;
        }
        tvStatus.setText(R.string.ai_review_done);
        tvStatus.setTextColor(ContextCompat.getColor(root.getContext(), R.color.muted_ink));
        if (btnGenerate != null) btnGenerate.setText(R.string.ai_review_regenerate);
        if (tvGeneratedAt != null) {
            tvGeneratedAt.setVisibility(View.VISIBLE);
            tvGeneratedAt.setText(str(R.string.ai_review_generated_at, analysis.generatedAt));
        }

        LayoutInflater inflater = LayoutInflater.from(root.getContext());
        if (analysis.structured) {
            String[] titles = AiPrompt.SECTION_TITLES;
            for (int i = 0; i < titles.length && i < analysis.sections.size(); i++) {
                String body = analysis.section(i);
                View item = inflater.inflate(R.layout.item_ai_section, contentContainer, false);
                ((TextView) item.findViewById(R.id.tv_ai_section_title)).setText(titles[i]);
                ((TextView) item.findViewById(R.id.tv_ai_section_body)).setText(
                        body.isEmpty() ? str(R.string.ai_review_section_empty) : body);
                contentContainer.addView(item);
            }
        } else {
            View item = inflater.inflate(R.layout.item_ai_section, contentContainer, false);
            ((TextView) item.findViewById(R.id.tv_ai_section_title)).setText(R.string.ai_review_plain_title);
            ((TextView) item.findViewById(R.id.tv_ai_section_body)).setText(analysis.rawText);
            contentContainer.addView(item);
        }
    }
}
