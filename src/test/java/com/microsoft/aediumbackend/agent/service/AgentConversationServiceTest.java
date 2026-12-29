package com.microsoft.aediumbackend.agent.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.aediumbackend.agent.dto.AgentConversationPageVO;
import com.microsoft.aediumbackend.agent.dto.AgentConversationVO;
import com.microsoft.aediumbackend.agent.dto.AgentMessageVO;
import com.microsoft.aediumbackend.agent.entity.AgentConversation;
import com.microsoft.aediumbackend.agent.entity.AgentMessage;
import com.microsoft.aediumbackend.agent.entity.AgentPendingAction;
import com.microsoft.aediumbackend.agent.llm.LlmMessage;
import com.microsoft.aediumbackend.agent.mapper.AgentConversationMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentMessageMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentPendingActionMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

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
@DisplayName("Agent 会话服务测试")
class AgentConversationServiceTest {

    @Mock
    private AgentConversationMapper conversationMapper;
    @Mock
    private AgentMessageMapper messageMapper;
    @Mock
    private AgentUserMapper agentUserMapper;
    @Mock
    private AgentPendingActionMapper actionMapper;

    private AgentConversationService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AgentConversation.class);
        TableInfoHelper.initTableInfo(assistant, AgentMessage.class);
        TableInfoHelper.initTableInfo(assistant, AgentPendingAction.class);
    }

    @BeforeEach
    void setUp() {
        service = new AgentConversationService(conversationMapper, messageMapper, agentUserMapper, actionMapper, new ObjectMapper());
    }

    @Test
    @DisplayName("创建会话：空标题使用默认标题，显式标题去除首尾空白")
    void createConversation_titleNormalization() {
        when(conversationMapper.insert(any(AgentConversation.class))).thenAnswer(invocation -> {
            AgentConversation entity = invocation.getArgument(0);
            entity.setId(11L);
            return 1;
        });

        AgentConversationVO defaultTitle = service.createConversation(1L, "   ");
        assertEquals(11L, defaultTitle.getId());
        assertEquals("新对话", defaultTitle.getTitle());

        AgentConversationVO customTitle = service.createConversation(1L, "  我的标题  ");
        assertEquals("我的标题", customTitle.getTitle());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.createConversation(1L, "a".repeat(101)));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), exception.getCode());
    }

    @Test
    @DisplayName("访问他人会话返回 403000，不存在或已删除会话返回 404000")
    void requireOwned_ownershipAndExistence() {
        AgentConversation conversation = conversation(5L, 1L, "话题");
        when(conversationMapper.selectById(5L)).thenReturn(conversation);

        BusinessException otherUser = assertThrows(BusinessException.class,
                () -> service.requireOwned(5L, 2L));
        assertEquals(ErrorCode.NO_AUTH.getCode(), otherUser.getCode());

        BusinessException notFound = assertThrows(BusinessException.class,
                () -> service.requireOwned(999L, 1L));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), notFound.getCode());

        AgentConversation deleted = conversation(6L, 1L, "已删除");
        deleted.setIsDelete(1);
        when(conversationMapper.selectById(6L)).thenReturn(deleted);
        BusinessException deletedError = assertThrows(BusinessException.class,
                () -> service.requireOwned(6L, 1L));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), deletedError.getCode());
    }

    @Test
    @DisplayName("删除会话：逻辑删除更新 0 行时返回 404000")
    void deleteConversation_updateZeroRows() {
        when(conversationMapper.selectById(5L)).thenReturn(conversation(5L, 1L, "话题"));
        when(conversationMapper.update(isNull(), any())).thenReturn(0);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.deleteConversation(1L, 5L));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), exception.getCode());
    }

    @Test
    @DisplayName("首条用户消息生成前30字符标题并更新会话时间")
    @SuppressWarnings("unchecked")
    void prepareTurn_firstMessageDerivesTitle() {
        AgentConversation conversation = conversation(7L, 1L, "新对话");
        AtomicLong idSeq = new AtomicLong(100L);
        when(messageMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(messageMapper.insert(any(AgentMessage.class))).thenAnswer(invocation -> {
            AgentMessage message = invocation.getArgument(0);
            message.setId(idSeq.incrementAndGet());
            return 1;
        });
        when(conversationMapper.update(isNull(), any())).thenReturn(1);

        String longMessage = "  请帮我找一找关于人工智能与社区运营结合的文章，谢谢你的帮助和支持，这里还有更多字符  ";
        AgentConversationService.PreparedTurn turn = service.prepareTurn(conversation, longMessage);

        assertEquals(101L, turn.userMessage().getId());
        assertEquals(102L, turn.assistantMessage().getId());
        assertEquals("USER", turn.userMessage().getRole());
        assertEquals("ASSISTANT", turn.assistantMessage().getRole());
        assertEquals("", turn.assistantMessage().getContent());
        assertEquals(longMessage, turn.userMessage().getContent());
        assertEquals(30, conversation.getTitle().codePointCount(0, conversation.getTitle().length()));
        assertTrue(conversation.getTitle().startsWith("请帮我找一找关于人工智能与社区运营结合的文章"));
        assertNotNull(conversation.getUpdateTime());

        ArgumentCaptor<Wrapper<AgentConversation>> wrapperCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(conversationMapper).update(isNull(), wrapperCaptor.capture());
        LambdaUpdateWrapper<AgentConversation> wrapper = (LambdaUpdateWrapper<AgentConversation>) wrapperCaptor.getValue();
        assertTrue(wrapper.getSqlSet().contains("title"));
    }

    @Test
    @DisplayName("已有自定义标题或非首条消息时不再改写标题")
    @SuppressWarnings("unchecked")
    void prepareTurn_customTitlePreserved() {
        AgentConversation conversation = conversation(8L, 1L, "我的会话");
        when(messageMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(messageMapper.insert(any(AgentMessage.class))).thenAnswer(invocation -> {
            AgentMessage message = invocation.getArgument(0);
            message.setId(200L);
            return 1;
        });
        when(conversationMapper.update(isNull(), any())).thenReturn(1);

        service.prepareTurn(conversation, "你好");
        assertEquals("我的会话", conversation.getTitle());

        ArgumentCaptor<Wrapper<AgentConversation>> wrapperCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(conversationMapper).update(isNull(), wrapperCaptor.capture());
        LambdaUpdateWrapper<AgentConversation> wrapper = (LambdaUpdateWrapper<AgentConversation>) wrapperCaptor.getValue();
        assertFalse(wrapper.getSqlSet().contains("title"));
    }

    @Test
    @DisplayName("消息历史解析引用并持久化 assistant 额外字段")
    void listMessages_parsesCitationsAndUpdatesAssistantMessage() {
        AgentMessage assistant = new AgentMessage();
        assistant.setId(20L);
        assistant.setConversationId(5L);
        assistant.setRole("ASSISTANT");
        assistant.setContent("回答");
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("citations", List.of(Map.of(
                "articleId", 12L,
                "title", "标题",
                "authorName", "作者",
                "publishAt", "2026-01-01T10:00:00"
        )));
        assistant.setExtra(extra);
        when(conversationMapper.selectById(5L)).thenReturn(conversation(5L, 1L, "话题"));
        when(messageMapper.selectList(any())).thenReturn(List.of(assistant));

        List<AgentMessageVO> messages = service.listMessages(1L, 5L);
        assertEquals(1, messages.size());
        assertEquals(1, messages.get(0).getCitations().size());
        assertEquals(12L, messages.get(0).getCitations().get(0).getArticleId());
        assertEquals("标题", messages.get(0).getCitations().get(0).getTitle());
        assertTrue(messages.get(0).getActions().isEmpty());

        Map<String, Object> updateExtra = Map.of("finishReason", "stop", "citations", List.of());
        service.updateAssistantMessage(20L, "最终回答", updateExtra);
        ArgumentCaptor<AgentMessage> captor = ArgumentCaptor.forClass(AgentMessage.class);
        verify(messageMapper).updateById(captor.capture());
        assertEquals(20L, captor.getValue().getId());
        assertEquals("最终回答", captor.getValue().getContent());
        assertEquals(updateExtra, captor.getValue().getExtra());
    }

    @Test
    @DisplayName("会话列表游标分页返回 hasMore 与 nextCursor")
    void listConversations_cursorPaging() {
        LocalDateTime t3 = LocalDateTime.of(2026, 12, 29, 10, 0, 3);
        LocalDateTime t2 = LocalDateTime.of(2026, 12, 29, 10, 0, 2);
        LocalDateTime t1 = LocalDateTime.of(2026, 12, 29, 10, 0, 1);
        when(conversationMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(
                conversationPageRow(3L, t3),
                conversationPageRow(2L, t2),
                conversationPageRow(1L, t1)
        )));

        AgentConversationPageVO page = service.listConversations(1L, null, 2);
        assertTrue(page.isHasMore());
        assertEquals(2, page.getItems().size());
        assertEquals("2026-12-29T10:00:02|2", page.getNextCursor());

        BusinessException badCursor = assertThrows(BusinessException.class,
                () -> service.listConversations(1L, "bad-cursor", 2));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), badCursor.getCode());

        BusinessException badSize = assertThrows(BusinessException.class,
                () -> service.listConversations(1L, null, 51));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), badSize.getCode());
    }

    @Test
    @DisplayName("加载历史消息按时间正序并跳过空白内容")
    void loadRecentHistory_ordersAndSkipsBlank() {
        AgentMessage m3 = message(3L, "ASSISTANT", "回答");
        AgentMessage m2 = message(2L, "USER", "   ");
        AgentMessage m1 = message(1L, "USER", "提问");
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(m3, m2, m1)));

        List<LlmMessage> history = service.loadRecentHistory(5L, 20);
        assertEquals(2, history.size());
        assertEquals("user", history.get(0).role());
        assertEquals("提问", history.get(0).content());
        assertEquals("assistant", history.get(1).role());
        assertEquals("回答", history.get(1).content());

        assertTrue(service.loadRecentHistory(5L, 0).isEmpty());
        verify(messageMapper, org.mockito.Mockito.times(1)).selectList(any());
    }

    @Test
    @DisplayName("加载历史：有提案的助手消息追加结局注记，无提案消息保持原样")
    void loadRecentHistory_appendsActionOutcomeNote() {
        AgentMessage m2 = message(2L, "ASSISTANT", "已生成待确认操作");
        AgentMessage m1 = message(1L, "USER", "点赞");
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(m2, m1)));
        AgentPendingAction executed = new AgentPendingAction();
        executed.setId(7L);
        executed.setMessageId(2L);
        executed.setToolName("like_target");
        executed.setStatus(AgentPendingAction.STATUS_EXECUTED);
        AgentPendingAction cancelled = new AgentPendingAction();
        cancelled.setId(8L);
        cancelled.setMessageId(2L);
        cancelled.setToolName("create_comment");
        cancelled.setStatus(AgentPendingAction.STATUS_CANCELLED);
        when(actionMapper.selectList(any())).thenReturn(List.of(executed, cancelled));

        List<LlmMessage> history = service.loadRecentHistory(5L, 20);

        assertEquals("点赞", history.get(0).content());
        String content = history.get(1).content();
        assertTrue(content.startsWith("已生成待确认操作"));
        assertTrue(content.contains("#7 like_target=已确认执行"));
        assertTrue(content.contains("#8 create_comment=用户已取消"));
        assertTrue(content.contains("本轮如需新操作必须重新调用写工具"));
    }

    @Test
    @DisplayName("加载历史：提案仍待确认时注记为待用户确认")
    void loadRecentHistory_pendingActionNote() {
        AgentMessage m1 = message(1L, "ASSISTANT", "已生成待确认操作");
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(m1)));
        AgentPendingAction pending = new AgentPendingAction();
        pending.setId(9L);
        pending.setMessageId(1L);
        pending.setToolName("follow_user");
        pending.setStatus(AgentPendingAction.STATUS_PENDING);
        when(actionMapper.selectList(any())).thenReturn(List.of(pending));

        List<LlmMessage> history = service.loadRecentHistory(5L, 20);
        assertTrue(history.get(0).content().contains("#9 follow_user=待用户确认"));
    }

    @Test
    @DisplayName("加载历史：助手消息追加引用文章 ID 注记，与提案结局注记共存")
    void loadRecentHistory_appendsCitationNote() {
        AgentMessage m2 = message(2L, "ASSISTANT", "评论最多的是《测试封面图》");
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("citations", List.of(
                Map.of("articleId", 2076544116520132609L, "title", "测试封面图",
                        "authorName", "Franksoft", "publishAt", "2026-07-13T13:47:52"),
                Map.of("articleId", 12L, "title", "设计文章",
                        "authorName", "作者乙", "publishAt", "2026-12-01T08:00:00")
        ));
        m2.setExtra(extra);
        AgentMessage m1 = message(1L, "USER", "评论最多的文章");
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(m2, m1)));
        AgentPendingAction executed = new AgentPendingAction();
        executed.setId(7L);
        executed.setMessageId(2L);
        executed.setToolName("like_target");
        executed.setStatus(AgentPendingAction.STATUS_EXECUTED);
        when(actionMapper.selectList(any())).thenReturn(List.of(executed));

        List<LlmMessage> history = service.loadRecentHistory(5L, 20);

        assertEquals("评论最多的文章", history.get(0).content());
        String content = history.get(1).content();
        assertTrue(content.startsWith("评论最多的是《测试封面图》"));
        assertTrue(content.contains("[系统注记] 该轮引用文章"));
        assertTrue(content.contains("articleId=2076544116520132609《测试封面图》"));
        assertTrue(content.contains("articleId=12《设计文章》"));
        assertTrue(content.contains("#7 like_target=已确认执行"));
        assertTrue(content.indexOf("该轮引用文章") < content.indexOf("该轮提案后续结局"));
    }

    @Test
    @DisplayName("加载历史：无引用的助手消息不追加引用注记")
    void loadRecentHistory_noCitationNoteWithoutCitations() {
        AgentMessage m1 = message(1L, "ASSISTANT", "普通回答");
        m1.setExtra(Map.of("finishReason", "stop", "citations", List.of()));
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(m1)));

        List<LlmMessage> history = service.loadRecentHistory(5L, 20);
        assertEquals("普通回答", history.get(0).content());
    }

    @Test
    @DisplayName("加载历史：助手消息追加涉及用户 ID 注记，供追问轮直接取真实 userId")
    void loadRecentHistory_appendsUserRefNote() {
        AgentMessage m2 = message(2L, "ASSISTANT", "有1位用户Xiemingzhen关注了您");
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("citations", List.of(
                Map.of("articleId", 12L, "title", "设计文章",
                        "authorName", "作者乙", "publishAt", "2026-12-01T08:00:00")
        ));
        extra.put("userRefs", List.of(
                Map.of("userId", 2078770329305284609L, "username", "Xiemingzhen"),
                Map.of("userId", 2058768239488499714L, "username", "Franksoft")
        ));
        m2.setExtra(extra);
        AgentMessage m1 = message(1L, "USER", "有几个人关注我了呀？");
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(m2, m1)));
        AgentPendingAction executed = new AgentPendingAction();
        executed.setId(7L);
        executed.setMessageId(2L);
        executed.setToolName("follow_user");
        executed.setStatus(AgentPendingAction.STATUS_EXECUTED);
        when(actionMapper.selectList(any())).thenReturn(List.of(executed));

        List<LlmMessage> history = service.loadRecentHistory(5L, 20);

        String content = history.get(1).content();
        assertTrue(content.startsWith("有1位用户Xiemingzhen关注了您"));
        assertTrue(content.contains("[系统注记] 该轮涉及用户"));
        assertTrue(content.contains("userId=2078770329305284609 Xiemingzhen"));
        assertTrue(content.contains("userId=2058768239488499714 Franksoft"));
        assertTrue(content.contains("后续轮次可直接使用这些 userId"));
        assertTrue(content.indexOf("该轮引用文章") < content.indexOf("该轮涉及用户"));
        assertTrue(content.indexOf("该轮涉及用户") < content.indexOf("该轮提案后续结局"));
    }

    @Test
    @DisplayName("加载历史：无涉及用户的助手消息不追加用户注记")
    void loadRecentHistory_noUserRefNoteWithoutUserRefs() {
        AgentMessage m1 = message(1L, "ASSISTANT", "普通回答");
        m1.setExtra(Map.of("finishReason", "stop", "citations", List.of()));
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(m1)));

        List<LlmMessage> history = service.loadRecentHistory(5L, 20);
        assertEquals("普通回答", history.get(0).content());
    }

    @Test
    @DisplayName("用户名查询失败时回退为用户+id")
    void getUsername_fallback() {
        when(agentUserMapper.findPublicProfile(1L)).thenReturn(null);
        assertEquals("用户1", service.getUsername(1L));
    }

    private AgentConversation conversation(Long id, Long userId, String title) {
        AgentConversation conversation = new AgentConversation();
        conversation.setId(id);
        conversation.setUserId(userId);
        conversation.setTitle(title);
        conversation.setIsDelete(0);
        return conversation;
    }

    private AgentConversation conversationPageRow(Long id, LocalDateTime time) {
        AgentConversation conversation = conversation(id, 1L, "会话" + id);
        conversation.setCreateTime(time);
        conversation.setUpdateTime(time);
        return conversation;
    }

    private AgentMessage message(Long id, String role, String content) {
        AgentMessage message = new AgentMessage();
        message.setId(id);
        message.setConversationId(5L);
        message.setRole(role);
        message.setContent(content);
        return message;
    }
}
