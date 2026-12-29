package com.microsoft.aediumbackend.agent.tool;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class AgentTime {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private AgentTime() {
    }

    public static String format(LocalDateTime time) {
        return time == null ? null : time.format(FORMATTER);
    }

    public static String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        if (text.length() <= maxLength) {
            return text;
        }
        String suffix = "…(内容已截断)";
        int end = Math.max(0, maxLength - suffix.length());
        return text.substring(0, end) + suffix;
    }
}
