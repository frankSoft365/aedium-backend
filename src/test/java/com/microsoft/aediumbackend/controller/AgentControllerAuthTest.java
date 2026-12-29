package com.microsoft.aediumbackend.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("Agent 接口鉴权测试")
class AgentControllerAuthTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("AC-01 未登录调用 /agent/chat 返回 HTTP 401")
    void chat_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(post("/agent/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conversationId\":1,\"message\":\"你好\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("未登录调用会话列表返回 HTTP 401")
    void conversations_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/agent/conversations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("未登录确认/取消/查询动作均返回 HTTP 401")
    void actions_unauthenticatedReturn401() throws Exception {
        mockMvc.perform(post("/agent/actions/5/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/agent/actions/5/cancel"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/agent/actions/5"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("无效 token 调用 /agent/chat 返回 HTTP 401")
    void chat_invalidTokenReturns401() throws Exception {
        mockMvc.perform(post("/agent/chat")
                        .cookie(new jakarta.servlet.http.Cookie("token", "invalid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conversationId\":1,\"message\":\"你好\"}"))
                .andExpect(status().isUnauthorized());
    }
}
