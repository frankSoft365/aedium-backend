package com.microsoft.aediumbackend.agent.tool;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public final class AgentToolArgs {

    private AgentToolArgs() {
    }

    public static String requireNonBlankString(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            throw new IllegalArgumentException("缺少参数 " + key);
        }
        if (!(value instanceof String str)) {
            throw new IllegalArgumentException("参数 " + key + " 必须是字符串");
        }
        String trimmed = str.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("参数 " + key + " 不能为空");
        }
        return trimmed;
    }

    public static String optionalString(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String str)) {
            throw new IllegalArgumentException("参数 " + key + " 必须是字符串");
        }
        String trimmed = str.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static Long requirePositiveLong(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            throw new IllegalArgumentException("缺少参数 " + key);
        }
        Long parsed = parseLong(key, value);
        if (parsed == null || parsed <= 0) {
            throw new IllegalArgumentException("参数 " + key + " 必须为正整数");
        }
        return parsed;
    }

    public static Long optionalPositiveLong(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof String str && str.trim().isEmpty()) {
            return null;
        }
        Long parsed = parseLong(key, value);
        if (parsed == null || parsed <= 0) {
            throw new IllegalArgumentException("参数 " + key + " 必须为正整数");
        }
        return parsed;
    }

    public static int optionalInt(Map<String, Object> args, String key, int defaultValue, int min, int max) {
        Object value = args.get(key);
        if (value == null) {
            return defaultValue;
        }
        Long parsed = parseLong(key, value);
        if (parsed == null || parsed < min || parsed > max) {
            throw new IllegalArgumentException("参数 " + key + " 需在 " + min + " 到 " + max + " 之间");
        }
        return parsed.intValue();
    }

    public static List<Long> optionalPositiveLongList(Map<String, Object> args, String key, int maxSize) {
        Object value = args.get(key);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("参数 " + key + " 必须是正整数数组");
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (Object item : list) {
            Long parsed = parseLong(key, item);
            if (parsed == null || parsed <= 0) {
                throw new IllegalArgumentException("参数 " + key + " 必须为正整数数组");
            }
            ids.add(parsed);
            if (ids.size() > maxSize) {
                throw new IllegalArgumentException("参数 " + key + " 最多 " + maxSize + " 个");
            }
        }
        return new ArrayList<>(ids);
    }

    private static Long parseLong(String key, Object value) {
        if (value == null) {
            throw new IllegalArgumentException("参数 " + key + " 必须为整数");
        }
        if (value instanceof Number number) {
            if (value instanceof Float || value instanceof Double || value instanceof BigDecimal) {
                try {
                    return new BigDecimal(value.toString()).longValueExact();
                } catch (ArithmeticException | NumberFormatException e) {
                    throw new IllegalArgumentException("参数 " + key + " 必须为整数");
                }
            }
            return number.longValue();
        }
        if (value instanceof String str) {
            String trimmed = str.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("参数 " + key + " 必须为整数");
            }
            try {
                return Long.parseLong(trimmed);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("参数 " + key + " 必须为整数");
            }
        }
        throw new IllegalArgumentException("参数 " + key + " 必须为整数");
    }
}
