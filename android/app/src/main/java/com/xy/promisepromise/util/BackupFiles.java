package com.xy.promisepromise.util;

import android.content.Context;
import android.net.Uri;

import com.xy.promisepromise.json.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 本地数据导出 / 导入的文件读写辅助（系统 SAF，仅本机文件，不联网）。
 * 导出内容与本机状态 / Windows state.json 同构：{version, settings, activityList, today, records, timer}。
 */
public final class BackupFiles {

    private BackupFiles() {
    }

    /** 默认导出文件名：pomodoro-promise-android-YYYY-MM-DD.json */
    public static String defaultExportName(LocalDate today) {
        LocalDate d = (today == null) ? LocalDate.now() : today;
        return "pomodoro-promise-android-" + d + ".json";
    }

    /** 解析并校验导出/导入的顶层结构；不是有效状态对象时返回 null（不抛出）。 */
    public static Map<String, Object> parseState(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            Object parsed = Json.parse(text);
            if (!(parsed instanceof Map)) return null;
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) parsed;
            if (!(map.get("settings") instanceof Map)) return null;
            if (!(map.get("activityList") instanceof List)) return null;
            if (!(map.get("today") instanceof Map)) return null;
            if (!(map.get("records") instanceof List)) return null;
            if (!(map.get("timer") instanceof Map)) return null;
            return map;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String readText(Context context, Uri uri) throws IOException {
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("无法打开文件");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    public static void writeText(Context context, Uri uri, String text) throws IOException {
        OutputStream out = context.getContentResolver().openOutputStream(uri, "wt");
        if (out == null) throw new IOException("无法打开文件");
        try {
            out.write((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            out.flush();
        } finally {
            try {
                out.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }
}
