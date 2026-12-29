package com.microsoft.aediumbackend.agent.tool;

import com.microsoft.aediumbackend.commen.CursorPageRequest;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public final class AgentCursorCodec {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private AgentCursorCodec() {
    }

    public record Cursor(LocalDateTime time, Long id) {
    }

    public static String encode(LocalDateTime time, Long id) {
        if (time == null || id == null) {
            return null;
        }
        return time.format(FORMATTER) + "|" + id;
    }

    public static Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        String trimmed = cursor.trim();
        int separator = trimmed.lastIndexOf('|');
        if (separator <= 0 || separator == trimmed.length() - 1) {
            throw new IllegalArgumentException("cursor 格式不合法");
        }
        try {
            LocalDateTime time = LocalDateTime.parse(trimmed.substring(0, separator), FORMATTER);
            long id = Long.parseLong(trimmed.substring(separator + 1));
            if (id <= 0) {
                throw new IllegalArgumentException("cursor 格式不合法");
            }
            return new Cursor(time, id);
        } catch (DateTimeParseException | NumberFormatException e) {
            throw new IllegalArgumentException("cursor 格式不合法");
        }
    }

    public static CursorPageRequest toRequest(String cursor, int size) {
        Cursor decoded = decode(cursor);
        if (decoded == null) {
            return new CursorPageRequest(null, null, size);
        }
        return new CursorPageRequest(decoded.time(), decoded.id(), size);
    }
}
