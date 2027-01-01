package com.xy.promisepromise.net;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * 明文（http）局域网连接闸门。
 *
 * 背景：Android 的 network security config 不支持 CIDR，而电脑端地址是用户运行时
 * 手填的局域网 IP，静态配置无法枚举，所以系统层仍然全局放行明文（见
 * res/xml/network_security_config.xml）。明文范围改由本类在应用层强制收窄：
 *
 * 放行：
 *   - https：全部放行；
 *   - http 且主机是 127.0.0.0/8（含 127.0.0.1）、::1、10.0.0.0/8、172.16.0.0/12、
 *     192.168.0.0/16、169.254.0.0/16，或以 .local 结尾的主机名。
 *
 * 其余 http 一律拒绝，并给出中文原因（由调用方包装成 ApiException 抛给 UI 展示）。
 * AI 客户端（ai/AiClient）有自己的明文开关，不受本类限制。
 */
public final class LanHostGuard {

    private LanHostGuard() {
    }

    /** 该地址是否允许走明文 http。 */
    public static boolean isPlaintextAllowed(String url) {
        return rejectionReason(url) == null;
    }

    /**
     * 明文地址不在允许范围内时返回中文原因；允许时返回 null。
     */
    public static String rejectionReason(String url) {
        String u = (url == null) ? "" : url.trim();
        if (u.isEmpty()) {
            return "电脑端地址为空，请先在设置里填写局域网地址";
        }
        String scheme;
        String host;
        try {
            URI uri = new URI(u);
            scheme = (uri.getScheme() == null) ? "" : uri.getScheme().toLowerCase(Locale.US);
            host = uri.getHost();
        } catch (URISyntaxException e) {
            return "电脑端地址格式不正确：" + u;
        }
        if ("https".equals(scheme)) {
            return null; // https 全部放行
        }
        if (!"http".equals(scheme)) {
            return "电脑端地址协议不受支持（只支持 http / https）";
        }
        if (host == null || host.isEmpty()) {
            host = hostOf(u); // URI 解析不出主机名时（例如带下划线的主机名）回退到手写解析
        }
        if (host == null || host.isEmpty()) {
            return "无法解析电脑端地址的主机名：" + u;
        }
        String h = host.toLowerCase(Locale.US);
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        if ("::1".equals(h) || "0:0:0:0:0:0:0:1".equals(h)) {
            return null; // IPv6 回环
        }
        if (h.endsWith(".local")) {
            return null; // mDNS 局域网主机名
        }
        if (isPrivateIpv4(h)) {
            return null; // 局域网 IPv4
        }
        return "电脑端地址不在局域网范围，出于安全考虑不允许明文连接，请改用 https 或填写局域网 IP";
    }

    /** 违规时抛 ApiException（status 0 表示网络层被应用层闸门拦下，UI 会展示该中文消息）。 */
    public static void ensureAllowed(String url) throws ApiException {
        String reason = rejectionReason(url);
        if (reason != null) {
            throw new ApiException(0, reason);
        }
    }

    /** 局域网 IPv4 判定：127/8、10/8、172.16/12、192.168/16、169.254/16。 */
    private static boolean isPrivateIpv4(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        int[] octet = new int[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.isEmpty() || p.length() > 3) {
                return false;
            }
            for (int c = 0; c < p.length(); c++) {
                char ch = p.charAt(c);
                if (ch < '0' || ch > '9') {
                    return false;
                }
            }
            int v = Integer.parseInt(p);
            if (v > 255) {
                return false;
            }
            octet[i] = v;
        }
        if (octet[0] == 127) {
            return true; // 127.0.0.0/8
        }
        if (octet[0] == 10) {
            return true; // 10.0.0.0/8
        }
        if (octet[0] == 172 && octet[1] >= 16 && octet[1] <= 31) {
            return true; // 172.16.0.0/12
        }
        if (octet[0] == 192 && octet[1] == 168) {
            return true; // 192.168.0.0/16
        }
        if (octet[0] == 169 && octet[1] == 254) {
            return true; // 169.254.0.0/16
        }
        return false;
    }

    /** 手写解析 scheme 之后、端口 / 路径之前的主机名。 */
    private static String hostOf(String url) {
        String rest = url;
        int idx = rest.indexOf("://");
        if (idx >= 0) {
            rest = rest.substring(idx + 3);
        }
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char ch = rest.charAt(i);
            if (ch == ':' || ch == '/' || ch == '?' || ch == '#') {
                end = i;
                break;
            }
        }
        String host = rest.substring(0, end);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        return host;
    }
}
