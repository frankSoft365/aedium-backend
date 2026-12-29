package com.microsoft.aediumbackend.utils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class BlockNoteUtils {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    public static String extractPlainText(String jsonString) {
        if (jsonString == null || jsonString.trim().isEmpty()) {
            return "";
        }
        try {
            JsonNode rootNode = objectMapper.readTree(jsonString);
            StringBuilder plainText = new StringBuilder();

            if (rootNode.isArray()) {
                for (JsonNode block : rootNode) {
                    extractBlockText(block, plainText);
                }
            }
            return plainText.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static void extractBlockText(JsonNode block, StringBuilder plainText) {
        if (block == null || !block.isObject()) {
            return;
        }

        // 1. 提取当前 block 的 content
        JsonNode content = block.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode fragment : content) {
                // 递归提取 content 片段中的文本（兼容普通文本、带链接的文本等）
                extractContentFragment(fragment, plainText);
            }
            plainText.append("\n"); // 段落换行
        }

        // 2. 递归解析 children 嵌套块（如列表、折叠块）
        JsonNode children = block.get("children");
        if (children != null && children.isArray()) {
            for (JsonNode childBlock : children) {
                extractBlockText(childBlock, plainText);
            }
        }
    }

    /**
     * 递归解析 content 片段（处理 link、mention 或纯文本对象）
     */
    private static void extractContentFragment(JsonNode fragment, StringBuilder plainText) {
        if (fragment == null) {
            return;
        }

        // 情况 A：如果是普通文本节点，直接取 text 字段
        if (fragment.has("text") && fragment.get("text").isTextual()) {
            plainText.append(fragment.get("text").asText());
        }

        // 情况 B：如果是带有嵌套内容的节点（如 link 标签里面又包了一层 content）
        if (fragment.has("content") && fragment.get("content").isArray()) {
            for (JsonNode subFragment : fragment.get("content")) {
                extractContentFragment(subFragment, plainText);
            }
        }
    }
}