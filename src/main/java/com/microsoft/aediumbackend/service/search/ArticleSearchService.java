package com.microsoft.aediumbackend.service.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.microsoft.aediumbackend.es.ArticleSyncService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Service
public class ArticleSearchService {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;

    private final ElasticsearchClient elasticsearchClient;

    public ArticleSearchService(ElasticsearchClient elasticsearchClient) {
        this.elasticsearchClient = elasticsearchClient;
    }

    /**
     * 关键词精准搜索，仅返回匹配的文章 ID 列表（保持 ES 的相关性得分排序）
     */
    public List<Long> searchArticleIds(String keyword) throws IOException {
        return searchArticleIds(keyword, DEFAULT_LIMIT);
    }

    public List<Long> searchArticleIds(String keyword, int limit) throws IOException {
        if (keyword == null || keyword.trim().isEmpty()) {
            return new ArrayList<>();
        }
        int size = Math.min(Math.max(limit, 1), MAX_LIMIT);

        SearchResponse<Void> response = elasticsearchClient.search(s -> s
                        .index(ArticleSyncService.INDEX)
                        .size(size)
                        .query(q -> q
                                .multiMatch(mm -> mm
                                        .query(keyword.trim())
                                        .fields(List.of("title^3", "subtitle^2", "plainContent"))
                                        .operator(Operator.And) // 精准匹配
                                )
                        ),
                Void.class // 只需要 ID 和顺序，不需要解析复杂的 Document 实体
        );

        List<Long> articleIds = new ArrayList<>();
        for (Hit<Void> hit : response.hits().hits()) {
            if (hit.id() != null) {
                articleIds.add(Long.valueOf(hit.id()));
            }
        }

        return articleIds;
    }
}
