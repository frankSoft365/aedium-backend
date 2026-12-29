package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.service.ArticleService;

import java.util.List;
import java.util.Map;

/**
 * 写工具共用校验辅助。
 */
public final class WriteToolSupport {

    private WriteToolSupport() {
    }

    public static ArticlePreview requireArticle(ArticleService articleService, Long articleId) {
        Map<Long, ArticlePreview> previewMap = articleService.getArticlePreviewByIds(List.of(articleId), false);
        ArticlePreview preview = previewMap == null ? null : previewMap.get(articleId);
        if (preview == null || preview.getTitle() == null || preview.getTitle().isBlank()) {
            throw new AgentToolException("文章不存在或已删除");
        }
        return preview;
    }

    public static Long articleAuthorId(ArticlePreview preview) {
        return preview.getCreator() == null ? null : preview.getCreator().getId();
    }

    public static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength) + "…";
    }

    public static Long paramLong(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String str && !str.isBlank()) {
            try {
                return Long.parseLong(str.trim());
            } catch (NumberFormatException e) {
                throw new AgentToolException("参数 " + key + " 非法");
            }
        }
        throw new AgentToolException("缺少参数 " + key);
    }

    public static Integer paramInt(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new AgentToolException("缺少参数 " + key);
    }

    public static String paramString(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value == null) {
            throw new AgentToolException("缺少参数 " + key);
        }
        String str = String.valueOf(value);
        if (str.isBlank()) {
            throw new AgentToolException("缺少参数 " + key);
        }
        return str;
    }

    public static Long optionalParamLong(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String str && !str.isBlank()) {
            try {
                return Long.parseLong(str.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
