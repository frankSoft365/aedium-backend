package com.microsoft.aediumbackend.controller;

import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.commen.Result;
import com.microsoft.aediumbackend.exception.BusinessException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.search.ArticleSearchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.microsoft.aediumbackend.constant.ErrorDescriptionConstant.PARAM_INVALID;
import static com.microsoft.aediumbackend.constant.ErrorDescriptionConstant.SEARCH_SERVICE_ERROR;

@Slf4j
@RestController
@RequestMapping("/search")
public class SearchController {

    private final ArticleSearchService searchService;
    private final ArticleService articleService;

    public SearchController(ArticleSearchService searchService, ArticleService articleService) {
        this.searchService = searchService;
        this.articleService = articleService;
    }

    @GetMapping("/article")
    public Result<List<ArticlePreview>> search(
            @RequestParam("keyword") String keyword,
            @RequestParam(value = "limit", defaultValue = "10") Integer limit
    ) {
        if (limit == null || limit < 1 || limit > 50) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, PARAM_INVALID);
        }
        try {
            List<Long> articleIds = searchService.searchArticleIds(keyword, limit);
            Map<Long, ArticlePreview> articlePreviewByIds = articleService.getArticlePreviewByIds(articleIds, true);
            // 保持检索id顺序，转list
            List<ArticlePreview> resultList = articleIds.stream()
                    .map(articlePreviewByIds::get)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

            return Result.success(resultList);
        } catch (Exception e) {
            log.error("搜索引擎异常", e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, SEARCH_SERVICE_ERROR);
        }
    }
}
