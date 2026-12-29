package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.model.vo.CollectionListVO;
import com.microsoft.aediumbackend.service.CollectionListService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetMyCollectionListsTool implements AgentTool {

    private final CollectionListService collectionListService;

    public GetMyCollectionListsTool(CollectionListService collectionListService) {
        this.collectionListService = collectionListService;
    }

    @Override
    public String name() {
        return "get_my_collection_lists";
    }

    @Override
    public String description() {
        return "查询当前登录用户自己的收藏夹列表，返回收藏夹 id、名称、描述、是否默认、是否公开与文章数。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        List<CollectionListVO> lists = collectionListService.getUserLists(context.getUserId());
        List<Map<String, Object>> items = new ArrayList<>();
        if (lists != null) {
            for (CollectionListVO list : lists) {
                if (list == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("listId", list.getId());
                item.put("name", list.getName());
                item.put("description", list.getDescription());
                item.put("isDefault", Integer.valueOf(1).equals(list.getIsDefault()));
                item.put("isPublic", Integer.valueOf(1).equals(list.getIsPublic()));
                item.put("articleCount", list.getArticleCount());
                items.add(item);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        return result;
    }
}
