package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentTime;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import com.microsoft.aediumbackend.model.dto.activity.response.PreviewContent;
import com.microsoft.aediumbackend.model.dto.article.response.ArticleDetail;
import com.microsoft.aediumbackend.model.vo.TopicInArticleVO;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.utils.BlockNoteUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class GetArticleDetailTool implements AgentTool {

    private static final int TRUNCATE_THRESHOLD = 6000;
    private static final int HEAD_CHARS = 4000;
    private static final int TAIL_CHARS = 2000;

    private final ArticleService articleService;

    public GetArticleDetailTool(ArticleService articleService) {
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "get_article_detail";
    }

    @Override
    public String description() {
        return "读取指定文章的详情：标题、副标题、作者、发布时间、点赞数、评论数、话题与纯文本正文。正文过长时会截断并标注。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleId", Map.of("type", "integer", "description", "文章 ID")
                ),
                "required", List.of("articleId")
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long articleId = AgentToolArgs.requirePositiveLong(arguments, "articleId");

        ArticleDetail detail;
        try {
            detail = articleService.getArticleDetailById(articleId);
        } catch (BusinessException e) {
            if (Objects.equals(e.getCode(), ErrorCode.NOT_FOUND_ERROR.getCode())) {
                throw new AgentToolException("文章不存在或已删除");
            }
            throw e;
        }
        if (detail == null) {
            throw new AgentToolException("文章不存在或已删除");
        }
        context.addArticleCitation(detail);

        String plainText = BlockNoteUtils.extractPlainText(detail.getContent());
        boolean truncated = plainText.length() > TRUNCATE_THRESHOLD;
        String body = plainText;
        if (truncated) {
            body = plainText.substring(0, HEAD_CHARS)
                    + "\n\n……（中间内容已截断，原文共 " + plainText.length() + " 字符）……\n\n"
                    + plainText.substring(plainText.length() - TAIL_CHARS);
        }

        String authorName = detail.getCreator() == null ? null : detail.getCreator().getUsername();
        Long authorId = detail.getCreator() == null ? null : detail.getCreator().getId();
        String subtitle = null;
        PreviewContent previewContent = detail.getExtendedPreviewContent();
        if (previewContent != null && !Boolean.TRUE.equals(previewContent.getIsFullContent())) {
            subtitle = previewContent.getSubtitle();
        }
        List<String> topics = new ArrayList<>();
        if (detail.getTopics() != null) {
            for (TopicInArticleVO topic : detail.getTopics()) {
                if (topic != null && topic.getName() != null) {
                    topics.add(topic.getName());
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("articleId", detail.getId());
        result.put("title", detail.getTitle());
        result.put("subtitle", subtitle);
        result.put("authorId", authorId);
        result.put("authorName", authorName);
        result.put("publishAt", AgentTime.format(detail.getPublishAt()));
        result.put("likeCount", detail.getClapCount());
        result.put("commentCount", detail.getResponseCount());
        result.put("topics", topics);
        result.put("content", body);
        result.put("contentTruncated", truncated);
        result.put("originalContentLength", plainText.length());
        return result;
    }
}
