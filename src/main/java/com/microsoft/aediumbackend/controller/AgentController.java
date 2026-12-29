package com.microsoft.aediumbackend.controller;

import com.microsoft.aediumbackend.agent.dto.AgentChatRequest;
import com.microsoft.aediumbackend.agent.dto.AgentConversationPageVO;
import com.microsoft.aediumbackend.agent.dto.AgentConversationVO;
import com.microsoft.aediumbackend.agent.dto.AgentCreateConversationRequest;
import com.microsoft.aediumbackend.agent.dto.AgentMessageVO;
import com.microsoft.aediumbackend.agent.service.AgentChatService;
import com.microsoft.aediumbackend.agent.service.AgentConversationService;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.commen.Result;
import com.microsoft.aediumbackend.exception.BusinessException;
import com.microsoft.aediumbackend.utils.CurrentHold;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/agent")
public class AgentController {

    @Resource
    private AgentConversationService conversationService;
    @Resource
    private AgentChatService chatService;

    @PostMapping("/conversations")
    public Result<AgentConversationVO> createConversation(
            @RequestBody(required = false) @Valid AgentCreateConversationRequest request) {
        Long userId = currentUserId();
        String title = request == null ? null : request.getTitle();
        return Result.success(conversationService.createConversation(userId, title));
    }

    @GetMapping("/conversations")
    public Result<AgentConversationPageVO> listConversations(
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "size", required = false) Integer size) {
        Long userId = currentUserId();
        return Result.success(conversationService.listConversations(userId, cursor, size));
    }

    @GetMapping("/conversations/{id}/messages")
    public Result<List<AgentMessageVO>> listMessages(@PathVariable("id") Long id) {
        Long userId = currentUserId();
        return Result.success(conversationService.listMessages(userId, id));
    }

    @DeleteMapping("/conversations/{id}")
    public Result<Void> deleteConversation(@PathVariable("id") Long id) {
        Long userId = currentUserId();
        conversationService.deleteConversation(userId, id);
        return Result.success();
    }

    @PostMapping("/chat")
    public SseEmitter chat(@Valid @RequestBody AgentChatRequest request) {
        Long userId = currentUserId();
        return chatService.chat(request, userId);
    }

    private Long currentUserId() {
        Long userId = CurrentHold.getCurrentId();
        if (userId == null || userId <= 0) {
            throw new BusinessException(ErrorCode.NO_AUTH, "请先登录");
        }
        return userId;
    }
}
