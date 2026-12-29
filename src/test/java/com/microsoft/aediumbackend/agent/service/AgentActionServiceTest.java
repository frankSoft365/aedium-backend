package com.microsoft.aediumbackend.agent.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentMessageVO;
import com.microsoft.aediumbackend.agent.entity.AgentPendingAction;
import com.microsoft.aediumbackend.agent.mapper.AgentPendingActionMapper;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Agent 待确认动作状态机测试")
class AgentActionServiceTest {

    @Mock
    private AgentPendingActionMapper actionMapper;

    private AgentChatProperties properties;
    private RecordingWriteTool writeTool;
    private AgentActionService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AgentPendingAction.class);
    }

    @BeforeEach
    void setUp() {
        properties = new AgentChatProperties();
        writeTool = new RecordingWriteTool();
        service = new AgentActionService(actionMapper, List.of(writeTool), properties,
                new AgentMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));
    }

    @Test
    @DisplayName("提案落库为 PENDING 并返回 SSE 负载与过期时间")
    void createProposal_persistsPendingAction() {
        when(actionMapper.insert(any(AgentPendingAction.class))).thenAnswer(invocation -> {
            AgentPendingAction entity = invocation.getArgument(0);
            entity.setId(5L);
            return 1;
        });
        AgentTurnContext context = context();

        Map<String, Object> payload = service.createProposal(context, writeTool,
                new AgentActionDraft(Map.of("targetId", 12L), "给文章点赞", false));

        ArgumentCaptor<AgentPendingAction> captor = ArgumentCaptor.forClass(AgentPendingAction.class);
        verify(actionMapper).insert(captor.capture());
        AgentPendingAction saved = captor.getValue();
        assertEquals(2L, saved.getConversationId());
        assertEquals(102L, saved.getMessageId());
        assertEquals(1L, saved.getUserId());
        assertEquals("demo_write", saved.getToolName());
        assertEquals(Map.of("targetId", 12L), saved.getParams());
        assertEquals(AgentPendingAction.STATUS_PENDING, saved.getStatus());
        assertNotNull(saved.getExpireTime());
        assertTrue(saved.getExpireTime().isAfter(LocalDateTime.now().plusMinutes(9)));
        assertTrue(saved.getExpireTime().isBefore(LocalDateTime.now().plusMinutes(11)));

        assertEquals(5L, payload.get("actionId"));
        assertEquals("demo_write", payload.get("toolName"));
        assertEquals("给文章点赞", payload.get("summary"));
        assertEquals(false, payload.get("editable"));
        assertNotNull(payload.get("expireAt"));
    }

    @Test
    @DisplayName("摘要超长截断到500字")
    void createProposal_truncatesSummary() {
        when(actionMapper.insert(any(AgentPendingAction.class))).thenReturn(1);
        AgentTurnContext context = context();

        service.createProposal(context, writeTool,
                new AgentActionDraft(Map.of(), "a".repeat(600), false));

        ArgumentCaptor<AgentPendingAction> captor = ArgumentCaptor.forClass(AgentPendingAction.class);
        verify(actionMapper).insert(captor.capture());
        assertEquals(500, captor.getValue().getPreviewSummary().length());
    }

    @Test
    @DisplayName("缺少助手消息ID时拒绝创建提案")
    void createProposal_requiresAssistantMessageId() {
        AgentTurnContext context = new AgentTurnContext(1L, 2L, "turn-1");
        assertThrows(IllegalStateException.class,
                () -> service.createProposal(context, writeTool, new AgentActionDraft(Map.of(), "s", false)));
    }

    @Test
    @DisplayName("他人动作返回403000，不存在动作返回404000")
    void requireOwned_ownershipAndExistence() {
        when(actionMapper.selectById(5L)).thenReturn(action(AgentPendingAction.STATUS_PENDING, 2L, null));
        BusinessException forbidden = assertThrows(BusinessException.class,
                () -> service.confirm(1L, 5L, null));
        assertEquals(ErrorCode.NO_AUTH.getCode(), forbidden.getCode());

        when(actionMapper.selectById(999L)).thenReturn(null);
        BusinessException notFound = assertThrows(BusinessException.class,
                () -> service.cancel(1L, 999L));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), notFound.getCode());
    }

    @Test
    @DisplayName("确认成功：抢占 EXECUTING 后执行并置 EXECUTED 记录结果")
    void confirm_success() {
        AgentPendingAction pending = action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().plusMinutes(9));
        AgentPendingAction executed = action(AgentPendingAction.STATUS_EXECUTED, 1L, LocalDateTime.now().plusMinutes(9));
        when(actionMapper.selectById(5L)).thenReturn(pending, executed);
        when(actionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        AgentPendingAction result = service.confirm(1L, 5L, null);

        assertEquals(AgentPendingAction.STATUS_EXECUTED, result.getStatus());
        assertEquals(1, writeTool.executeCount);
        assertEquals(12L, writeTool.lastParams.get("targetId"));

        ArgumentCaptor<AgentPendingAction> captor = ArgumentCaptor.forClass(AgentPendingAction.class);
        verify(actionMapper).updateById(captor.capture());
        AgentPendingAction update = captor.getValue();
        assertEquals(5L, update.getId());
        assertEquals(AgentPendingAction.STATUS_EXECUTED, update.getStatus());
        assertEquals(Map.of("ok", true), update.getResult());
        assertNotNull(update.getExecutedAt());
        assertNotNull(update.getExecutedParams());
    }

    @Test
    @DisplayName("重复确认已执行动作幂等返回，不再执行")
    void confirm_idempotentWhenAlreadyExecuted() {
        when(actionMapper.selectById(5L))
                .thenReturn(action(AgentPendingAction.STATUS_EXECUTED, 1L, LocalDateTime.now().plusMinutes(9)));

        AgentPendingAction result = service.confirm(1L, 5L, null);

        assertEquals(AgentPendingAction.STATUS_EXECUTED, result.getStatus());
        assertEquals(0, writeTool.executeCount);
        verify(actionMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("并发确认抢占失败时返回最新状态且不执行")
    void confirm_claimLostReturnsLatest() {
        AgentPendingAction pending = action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().plusMinutes(9));
        AgentPendingAction executing = action(AgentPendingAction.STATUS_EXECUTING, 1L, LocalDateTime.now().plusMinutes(9));
        when(actionMapper.selectById(5L)).thenReturn(pending, executing);
        when(actionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        AgentPendingAction result = service.confirm(1L, 5L, null);

        assertEquals(AgentPendingAction.STATUS_EXECUTING, result.getStatus());
        assertEquals(0, writeTool.executeCount);
        verify(actionMapper, never()).updateById(any(AgentPendingAction.class));
    }

    @Test
    @DisplayName("过期动作确认被拒绝并置 EXPIRED")
    void confirm_expired() {
        when(actionMapper.selectById(5L))
                .thenReturn(action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().minusMinutes(1)));
        when(actionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.confirm(1L, 5L, null));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), exception.getCode());
        assertTrue(exception.getDescription().contains("已过期"));
        assertEquals(0, writeTool.executeCount);
        ArgumentCaptor<LambdaUpdateWrapper<AgentPendingAction>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(actionMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("status"));
    }

    @Test
    @DisplayName("不可编辑动作传 editContent 被拒绝")
    void confirm_editContentRejectedForNonEditable() {
        when(actionMapper.selectById(5L))
                .thenReturn(action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().plusMinutes(9)));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.confirm(1L, 5L, "改成别的内容"));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), exception.getCode());
        assertTrue(exception.getDescription().contains("不支持修改内容"));
        assertEquals(0, writeTool.executeCount);
    }

    @Test
    @DisplayName("可编辑动作用 editContent 覆盖评论正文并记录实际执行参数")
    void confirm_editContentAppliedForEditableTool() {
        writeTool.editable = true;
        AgentPendingAction pending = action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().plusMinutes(9));
        pending.setParams(new LinkedHashMap<>(Map.of("content", "原始草稿")));
        AgentPendingAction executed = action(AgentPendingAction.STATUS_EXECUTED, 1L, LocalDateTime.now().plusMinutes(9));
        when(actionMapper.selectById(5L)).thenReturn(pending, executed);
        when(actionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        service.confirm(1L, 5L, "  用户修改后的评论  ");

        assertEquals("用户修改后的评论", writeTool.lastParams.get("content"));
        ArgumentCaptor<AgentPendingAction> captor = ArgumentCaptor.forClass(AgentPendingAction.class);
        verify(actionMapper).updateById(captor.capture());
        assertEquals("用户修改后的评论", captor.getValue().getExecutedParams().get("content"));
    }

    @Test
    @DisplayName("执行失败置 FAILED 并保留业务错误原因")
    void confirm_executionFailureMarksFailed() {
        writeTool.failure = new BusinessException(ErrorCode.NOT_FOUND_ERROR, "文章不存在或已删除");
        when(actionMapper.selectById(5L))
                .thenReturn(action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().plusMinutes(9)));
        when(actionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.confirm(1L, 5L, null));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), exception.getCode());

        ArgumentCaptor<AgentPendingAction> captor = ArgumentCaptor.forClass(AgentPendingAction.class);
        verify(actionMapper).updateById(captor.capture());
        assertEquals(AgentPendingAction.STATUS_FAILED, captor.getValue().getStatus());
        assertEquals("文章不存在或已删除", captor.getValue().getErrorMessage());
    }

    @Test
    @DisplayName("取消仅允许 PENDING；已取消幂等；已执行拒绝")
    void cancel_stateRules() {
        when(actionMapper.selectById(5L))
                .thenReturn(action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().plusMinutes(9)));
        when(actionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        AgentPendingAction cancelled = service.cancel(1L, 5L);
        assertEquals(AgentPendingAction.STATUS_CANCELLED, cancelled.getStatus());

        when(actionMapper.selectById(6L))
                .thenReturn(action(AgentPendingAction.STATUS_CANCELLED, 1L, LocalDateTime.now().plusMinutes(9)));
        AgentPendingAction again = service.cancel(1L, 6L);
        assertEquals(AgentPendingAction.STATUS_CANCELLED, again.getStatus());

        when(actionMapper.selectById(7L))
                .thenReturn(action(AgentPendingAction.STATUS_EXECUTED, 1L, LocalDateTime.now().plusMinutes(9)));
        BusinessException exception = assertThrows(BusinessException.class, () -> service.cancel(1L, 7L));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), exception.getCode());
    }

    @Test
    @DisplayName("消息历史回填动作状态列表")
    void fillActions_groupsByMessage() {
        AgentMessageVO first = new AgentMessageVO();
        first.setId(102L);
        AgentMessageVO second = new AgentMessageVO();
        second.setId(103L);
        AgentPendingAction a1 = action(AgentPendingAction.STATUS_EXECUTED, 1L, LocalDateTime.now());
        a1.setId(5L);
        a1.setMessageId(102L);
        when(actionMapper.selectList(any())).thenReturn(List.of(a1));

        service.fillActions(List.of(first, second));

        assertEquals(1, first.getActions().size());
        assertEquals(5L, first.getActions().get(0).getId());
        assertEquals(AgentPendingAction.STATUS_EXECUTED, first.getActions().get(0).getStatus());
        assertTrue(second.getActions().isEmpty());
    }

    @Test
    @DisplayName("VO 转换暴露 editable 与执行结果")
    void toVO_mapsFields() {
        AgentPendingAction action = action(AgentPendingAction.STATUS_PENDING, 1L, LocalDateTime.now().plusMinutes(9));
        action.setId(5L);

        var vo = service.toVO(action);

        assertEquals(5L, vo.getId());
        assertEquals("demo_write", vo.getToolName());
        assertFalse(vo.getEditable());
        assertEquals(AgentPendingAction.STATUS_PENDING, vo.getStatus());
    }

    private AgentTurnContext context() {
        AgentTurnContext context = new AgentTurnContext(1L, 2L, "turn-1");
        context.setAssistantMessageId(102L);
        return context;
    }

    private AgentPendingAction action(String status, Long userId, LocalDateTime expireTime) {
        AgentPendingAction action = new AgentPendingAction();
        action.setId(5L);
        action.setConversationId(2L);
        action.setMessageId(102L);
        action.setUserId(userId);
        action.setToolName("demo_write");
        action.setParams(new LinkedHashMap<>(Map.of("targetId", 12L)));
        action.setPreviewSummary("给文章点赞");
        action.setStatus(status);
        action.setExpireTime(expireTime);
        return action;
    }

    private static final class RecordingWriteTool extends AbstractWriteTool {
        private final Map<String, Object> lastParams = new LinkedHashMap<>();
        private int executeCount;
        private boolean editable;
        private RuntimeException failure;

        @Override
        public String name() {
            return "demo_write";
        }

        @Override
        public String description() {
            return "测试写工具";
        }

        @Override
        public Map<String, Object> parameters() {
            return Map.of("type", "object", "properties", Map.of());
        }

        @Override
        public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
            return new AgentActionDraft(arguments, "测试提案", editable);
        }

        @Override
        public boolean editable() {
            return editable;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
            executeCount++;
            lastParams.clear();
            lastParams.putAll(params);
            if (failure != null) {
                throw failure;
            }
            return Map.of("ok", true);
        }
    }
}
