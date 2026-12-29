package com.microsoft.aediumbackend.agent.dto;

import lombok.Data;

@Data
public class AgentUserProfileRow {
    private Long id;
    private String username;
    private String avatar;
    private String bio;
    private String about;
    private Integer followerCount;
    private Integer followingCount;
    private java.time.LocalDateTime memberSince;
}
