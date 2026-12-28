package com.xy.promisepromise.ai;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.model.J;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 复盘结果（需求 §1.3「App 侧做容错解析，模型未按格式返回时按纯文本展示，不丢内容」）。
 *
 * 结构化解析：模型按四段返回时，sections 与 {@link AiPrompt#SECTION_TITLES} 一一对应。
 * 兜底：标题缺失或顺序无法识别时 structured = false，整段原文保留在 rawText 里按纯文本展示。
 *
 * 本类是纯 Java 数据载体，JVM 单元测试可直接构造并断言解析行为。
 */
public final class AiAnalysis {

    /** 生成时间（ISO 字符串，由调用方传入，便于测试固定值）。 */
    public final String generatedAt;

    /** 是否成功解析出四段结构。 */
    public final boolean structured;

    /** 四段正文（structured 为 true 时长度等于段标题数；否则为空表）。 */
    public final List<String> sections;

    /** 模型原文（任何情况下都完整保留）。 */
    public final String rawText;

    public AiAnalysis(String generatedAt, boolean structured, List<String> sections, String rawText) {
        this.generatedAt = (generatedAt == null) ? "" : generatedAt;
        this.structured = structured;
        this.sections = (sections == null) ? new ArrayList<String>() : sections;
        this.rawText = (rawText == null) ? "" : rawText;
    }

    /** 第 index 段正文（越界返回空串）。 */
    public String section(int index) {
        if (index < 0 || index >= sections.size()) return "";
        String v = sections.get(index);
        return (v == null) ? "" : v;
    }

    /** 是否解析出可展示内容。 */
    public boolean hasContent() {
        if (rawText.trim().isEmpty()) return false;
        if (!structured) return true;
        for (String s : sections) {
            if (s != null && !s.trim().isEmpty()) return true;
        }
        return false;
    }

    /**
     * 解析模型回复。
     *
     * @param rawText     模型原文
     * @param generatedAt 生成时间（ISO）
     */
    public static AiAnalysis parse(String rawText, String generatedAt) {
        String raw = (rawText == null) ? "" : rawText;
        String[] titles = AiPrompt.SECTION_TITLES;

        // 逐行扫描，记录每个标题首次出现的位置（行首偏移、行内正文起点）
        List<int[]> hits = new ArrayList<int[]>();   // {titleIndex, lineStart, bodyStart}
        boolean[] seen = new boolean[titles.length];
        int offset = 0;
        String[] lines = raw.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int lineStart = offset;
            offset += line.length() + 1;
            // 行首空白与编号（1. / 1、/ 1)）都不属于标题本体，计算正文起点时要减掉
            int lead = 0;
            while (lead < line.length() && Character.isWhitespace(line.charAt(lead))) lead++;
            String clean = line.substring(lead);
            String numbered = clean.replaceFirst("^\\d+[.、)）]\\s*", "");
            int removed = lead + (clean.length() - numbered.length());
            int colon = indexOfColon(numbered);
            String label = stripDecor(colon >= 0 ? numbered.substring(0, colon) : numbered);
            for (int t = 0; t < titles.length; t++) {
                if (seen[t] || !titles[t].equals(label)) continue;
                seen[t] = true;
                int bodyStart = (colon >= 0)
                        ? (lineStart + removed + colon + 1)
                        : (lineStart + removed + numbered.length());
                hits.add(new int[]{ t, lineStart, bodyStart });
                break;
            }
        }

        boolean all = true;
        for (boolean b : seen) {
            if (!b) {
                all = false;
                break;
            }
        }
        if (!all || hits.size() < titles.length) {
            // 兜底：整段按纯文本展示，原始内容一字不丢
            return new AiAnalysis(generatedAt, false, new ArrayList<String>(), raw);
        }

        // 按文档顺序排好标题，再切出每段正文
        hits.sort((a, b) -> a[1] - b[1]);
        String[] body = new String[titles.length];
        for (int i = 0; i < hits.size(); i++) {
            int[] hit = hits.get(i);
            int bodyEnd = (i + 1 < hits.size()) ? hits.get(i + 1)[1] : raw.length();
            String text = raw.substring(Math.min(hit[2], raw.length()), Math.min(bodyEnd, raw.length())).trim();
            if (body[hit[0]] == null) body[hit[0]] = text;
        }
        List<String> sections = new ArrayList<String>();
        for (int t = 0; t < titles.length; t++) {
            sections.add(body[t] == null ? "" : body[t]);
        }
        return new AiAnalysis(generatedAt, true, sections, raw);
    }

    /** 序列化为可持久化的字段映射。 */
    public Map<String, Object> toJson() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("generatedAt", generatedAt);
        out.put("structured", Boolean.valueOf(structured));
        List<Object> list = new ArrayList<Object>();
        for (String s : sections) {
            list.add(s == null ? "" : s);
        }
        out.put("sections", list);
        out.put("rawText", rawText);
        return out;
    }

    /** 从持久化字段映射还原（字段缺失时回落为纯文本结果）。 */
    public static AiAnalysis fromJson(Map<String, Object> obj) {
        if (obj == null) return null;
        J j = J.of(obj);
        List<String> sections = new ArrayList<String>();
        Object raw = j.raw().get("sections");
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) {
                sections.add((o instanceof String) ? (String) o : "");
            }
        }
        return new AiAnalysis(j.str("generatedAt", ""), j.b("structured", false), sections,
                j.str("rawText", ""));
    }

    /** 从 JSON 文本还原（解析失败返回 null）。 */
    public static AiAnalysis fromJsonText(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            return fromJson(Json.parseObject(text));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 找出第一个中英文冒号的位置，没有则返回 -1。 */
    private static int indexOfColon(String line) {
        if (line == null) return -1;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '：' || c == ':') return i;
        }
        return -1;
    }

    /** 去掉标题两端的 markdown 装饰（#、*、>、-、方括号、书名号与空白）。 */
    private static String stripDecor(String raw) {
        String s = (raw == null) ? "" : raw.trim();
        boolean changed = true;
        while (changed) {
            changed = false;
            while (s.length() > 0 && isDecor(s.charAt(0))) {
                s = s.substring(1);
                changed = true;
            }
            while (s.length() > 0 && isDecor(s.charAt(s.length() - 1))) {
                s = s.substring(0, s.length() - 1);
                changed = true;
            }
        }
        return s.trim();
    }

    private static boolean isDecor(char c) {
        return c == '*' || c == '#' || c == '>' || c == '-' || c == '—' || c == '_'
                || c == '[' || c == ']' || c == '【' || c == '】' || c == '|'
                || c == ' ' || c == '\t' || c == '　';
    }
}
