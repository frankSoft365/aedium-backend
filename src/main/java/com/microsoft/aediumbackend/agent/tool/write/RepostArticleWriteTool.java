package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.repost.request.RepostRequest;
import com.microsoft.aediumbackend.model.dto.repost.response.RepostState;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.repost.RepostService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class RepostArticleWriteTool extends AbstractWriteTool {

    private final RepostService repostService;
    private final ArticleService articleService;

    public RepostArticleWriteTool(RepostService repostService, ArticleService articleService) {
        this.repostService = repostService;
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "repost_article";
    }

    @Override
    public String description() {
        return "转发一篇文章，可附不超过280字的按语 note。只会生成待确认动作，用户确认后才执行。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleId", Map.of("type", "integer", "description", "要转发的文章 ID"),
                        "note", Map.of("type", "string", "maxLength", 280, "description", "转发按语，可选，最长280字")
                ),
                "required", List.of("articleId")
        );
    }

    @Override
    public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
        Long articleId = AgentToolArgs.requirePositiveLong(arguments, "articleId");
        String note = AgentToolArgs.optionalString(arguments, "note");
        if (note != null && note.length() > 280) {
            throw new AgentToolException("转发按语不能超过280字");
        }
        ArticlePreview preview = WriteToolSupport.requireArticle(articleService, articleId);
        if (context.getUserId().equals(WriteToolSupport.articleAuthorId(preview))) {
            throw new AgentToolException("不能转发自己的文章");
        }
        RepostState state = repostService.getRepostStateForUser(context.getUserId(), articleId);
        if (state != null && Boolean.TRUE.equals(state.getHasReposted())) {
            throw new AgentToolException("已经转发过这篇文章");
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("articleId", articleId);
        if (note != null) {
            params.put("note", note);
        }
        String summary = "转发文章《" + WriteToolSupport.truncate(preview.getTitle(), 60) + "》"
                + (note == null ? "" : "，按语：" + WriteToolSupport.truncate(note, 80));
        return new AgentActionDraft(params, summary, false);
    }

    @Override
    public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
        Long articleId = WriteToolSupport.paramLong(params, "articleId");
        String note = params.get("note") == null ? null : String.valueOf(params.get("note"));
        RepostRequest request = new RepostRequest();
        request.setArticleId(articleId);
        request.setNote(note);
        repostService.repostAnArticle(userId, request);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", "repost");
        result.put("articleId", articleId);
        return result;
    }
}
