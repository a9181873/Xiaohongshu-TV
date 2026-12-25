package com.jy.xiaohongshutv;

import java.util.IdentityHashMap;

/** Formats startup failures without touching WebView or other Android services. */
final class StartupFailure {
    private static final int MAX_CAUSES = 4;
    private static final int MAX_MESSAGE_CHARS = 400;

    private StartupFailure() {
    }

    static String describe(String stage, Throwable failure) {
        StringBuilder result = new StringBuilder("階段：");
        result.append(stage == null || stage.trim().isEmpty() ? "未知" : stage);
        if (failure == null) {
            return result.append("\n未取得錯誤資訊").toString();
        }

        IdentityHashMap<Throwable, Boolean> seen = new IdentityHashMap<>();
        Throwable current = failure;
        int count = 0;
        while (current != null && count < MAX_CAUSES) {
            if (seen.containsKey(current)) {
                return result.append("\n（原因鏈有循環，已停止）").toString();
            }
            seen.put(current, Boolean.TRUE);
            result.append('\n').append(current.getClass().getName());
            String message = current.getMessage();
            if (message != null && !message.isEmpty()) {
                message = message.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
                result.append(": ");
                if (message.codePointCount(0, message.length()) > MAX_MESSAGE_CHARS) {
                    result.append(message, 0, message.offsetByCodePoints(0, MAX_MESSAGE_CHARS - 1));
                    result.append('…');
                } else {
                    result.append(message);
                }
            }
            count++;
            current = current.getCause();
        }
        if (current != null) {
            result.append(seen.containsKey(current)
                    ? "\n（原因鏈有循環，已停止）"
                    : "\n（原因超過 4 層，已省略）");
        }
        return result.toString();
    }
}
