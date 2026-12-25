package com.jy.xiaohongshutv;

import java.util.Locale;

/**
 * 主站網址改寫：舊的 xiaohongshu.com 主站（含 www）改用官方國際站 www.rednote.com。
 * 官方舊站對外公告的內容頁在正常網路也會轉到 rednote；改用 rednote 可避免部分網路
 * 攔截舊網域時讓主頁面直接載入失敗。只改寫主站網域，不碰其他子網域（例如頁面資源用的
 * pages.xiaohongshu.com 或 picasso-static.xiaohongshu.com）。
 */
public final class SiteUrls {
    private static final String REDNOTE = "https://www.rednote.com";

    private SiteUrls() {
    }

    /** 網址主機是 xiaohongshu.com／www.xiaohongshu.com 時改寫為 https://www.rednote.com，保留路徑、查詢與片段。 */
    public static String preferRednote(String url) {
        if (url == null) {
            return null;
        }
        int schemeEnd = url.indexOf("://");
        if (schemeEnd <= 0) {
            return url;
        }
        String scheme = url.substring(0, schemeEnd);
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return url;
        }
        int authorityStart = schemeEnd + 3;
        int authorityEnd = url.length();
        for (int i = authorityStart; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                authorityEnd = i;
                break;
            }
        }
        String authority = url.substring(authorityStart, authorityEnd);
        int at = authority.lastIndexOf('@');
        String hostPort = at >= 0 ? authority.substring(at + 1) : authority;
        String host = hostPort;
        int colon = hostPort.lastIndexOf(':');
        if (colon >= 0 && hostPort.indexOf(']') < colon) {
            host = hostPort.substring(0, colon);
        }
        host = host.toLowerCase(Locale.US);
        if (!host.equals("xiaohongshu.com") && !host.equals("www.xiaohongshu.com")) {
            return url;
        }
        String rest = url.substring(authorityEnd);
        if (rest.length() > 0 && rest.charAt(0) != '/') {
            rest = "/" + rest;
        }
        return REDNOTE + rest;
    }
}
