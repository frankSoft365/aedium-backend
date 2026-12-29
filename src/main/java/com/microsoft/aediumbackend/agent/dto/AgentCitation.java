package com.microsoft.aediumbackend.agent.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AgentCitation {
    private Long articleId;
    private String title;
    private String authorName;
    private String publishAt;
}
