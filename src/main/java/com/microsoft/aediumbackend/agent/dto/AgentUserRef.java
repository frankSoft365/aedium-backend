package com.microsoft.aediumbackend.agent.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AgentUserRef {
    private Long userId;
    private String username;
}