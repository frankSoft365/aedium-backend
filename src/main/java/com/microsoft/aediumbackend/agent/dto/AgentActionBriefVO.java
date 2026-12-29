package com.microsoft.aediumbackend.agent.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AgentActionBriefVO {
    private Long id;
    private String toolName;
    private String previewSummary;
    private String status;
    private LocalDateTime expireAt;
}
