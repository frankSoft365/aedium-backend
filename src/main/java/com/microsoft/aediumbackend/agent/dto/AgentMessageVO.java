package com.microsoft.aediumbackend.agent.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AgentMessageVO {
    private Long id;
    private Long conversationId;
    private String role;
    private String content;
    private List<AgentCitation> citations;
    private List<AgentActionBriefVO> actions;
    private LocalDateTime createTime;
}
