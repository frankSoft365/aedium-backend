package com.microsoft.aediumbackend.es;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.microsoft.aediumbackend.mapper.ArticleMapper;
import com.microsoft.aediumbackend.model.entity.Article;
import com.microsoft.aediumbackend.utils.BlockNoteUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ArticleSyncService implements CommandLineRunner {

    public static final String INDEX = "articles";

    private static final int SCAN_SIZE = 10000;

    private final ElasticsearchClient elasticsearchClient;
    private final ArticleMapper articleMapper;

    @Value("${search.sync.full-on-startup:false}")
    private boolean fullSyncOnStartup;

    public ArticleSyncService(ElasticsearchClient elasticsearchClient, ArticleMapper articleMapper) {
        this.elasticsearchClient = elasticsearchClient;
        this.articleMapper = articleMapper;
    }

    @Override
    public void run(String... args) {
        try {
            ensureIndex();
            if (fullSyncOnStartup || countIndexedDocs() == 0) {
                fullSync();
            }
        } catch (Exception e) {
            log.error("Elasticsearch 初始化/同步失败，搜索功能暂不可用: {}", e.getMessage());
        }
    }

    public void ensureIndex() throws IOException {
        boolean exists = elasticsearchClient.indices().exists(e -> e.index(INDEX)).value();
        if (exists) {
            return;
        }
        elasticsearchClient.indices().create(c -> c
                .index(INDEX)
                .settings(s -> s.numberOfShards("1").numberOfReplicas("0"))
                .mappings(m -> m
                        .properties("title", p -> p.text(t -> t))
                        .properties("subtitle", p -> p.text(t -> t))
                        .properties("plainContent", p -> p.text(t -> t))
                        .properties("authorId", p -> p.long_(l -> l))
                        .properties("createTime", p -> p.date(d -> d))
                ));
        log.info("已创建 Elasticsearch 索引: {}", INDEX);
    }

    public long countIndexedDocs() throws IOException {
        return elasticsearchClient.count(c -> c.index(INDEX)).count();
    }

    /**
     * 全量同步：以数据库为准写入/覆盖全部未删除文章，并清理 ES 中多余的文档
     */
    public void fullSync() throws IOException {
        List<Article> articles = articleMapper.selectList(null);
        for (Article article : articles) {
            indexArticleDoc(article, Refresh.False);
        }

        Set<String> aliveIds = articles.stream()
                .map(article -> String.valueOf(article.getId()))
                .collect(Collectors.toSet());

        SearchResponse<Void> response = elasticsearchClient.search(s -> s
                .index(INDEX)
                .size(SCAN_SIZE)
                .query(q -> q.matchAll(m -> m)), Void.class);
        int removed = 0;
        for (Hit<Void> hit : response.hits().hits()) {
            if (hit.id() != null && !aliveIds.contains(hit.id())) {
                deleteDoc(hit.id(), Refresh.False);
                removed++;
            }
        }
        elasticsearchClient.indices().refresh(r -> r.index(INDEX));
        log.info("Elasticsearch 全量同步完成：写入 {} 篇，清理 {} 篇", articles.size(), removed);
    }

    /**
     * 立即同步单篇文章：存在则写入/更新，不存在（已删除）则移除文档
     */
    public void syncArticle(Long articleId) {
        if (articleId == null) {
            return;
        }
        try {
            Article article = articleMapper.selectById(articleId);
            if (article == null) {
                deleteDoc(String.valueOf(articleId), Refresh.WaitFor);
            } else {
                indexArticleDoc(article, Refresh.WaitFor);
            }
        } catch (Exception e) {
            log.error("同步文章到 Elasticsearch 失败, articleId={}: {}", articleId, e.getMessage());
        }
    }

    /**
     * 事务提交后再同步，避免索引到回滚的数据；同步失败不影响业务
     */
    public void syncArticleAfterCommit(Long articleId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    syncArticle(articleId);
                }
            });
        } else {
            syncArticle(articleId);
        }
    }

    private void indexArticleDoc(Article article, Refresh refresh) throws IOException {
        Map<String, Object> doc = new HashMap<>();
        doc.put("title", article.getTitle());
        if (article.getSubtitle() != null) {
            doc.put("subtitle", article.getSubtitle());
        }
        doc.put("plainContent", BlockNoteUtils.extractPlainText(article.getContent()));
        if (article.getAuthorId() != null) {
            doc.put("authorId", article.getAuthorId());
        }
        if (article.getCreateTime() != null) {
            doc.put("createTime", article.getCreateTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        elasticsearchClient.index(i -> i
                .index(INDEX)
                .id(String.valueOf(article.getId()))
                .refresh(refresh)
                .document(doc));
    }

    private void deleteDoc(String id, Refresh refresh) throws IOException {
        try {
            elasticsearchClient.delete(d -> d.index(INDEX).id(id).refresh(refresh));
        } catch (ElasticsearchException e) {
            if (e.status() != 404) {
                throw e;
            }
        }
    }
}
