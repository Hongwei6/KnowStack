package com.knowstack.engine.chat.service;

import com.alibaba.fastjson2.JSON;
import com.knowstack.engine.ai.service.CommonChatService;
import com.knowstack.engine.chat.entity.ChatConversation;
import com.knowstack.engine.chat.memory.DatabaseChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.time.Duration;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ChatApplicationServiceTest {
    private final ChatApplicationService service = new ChatApplicationService();
    private final CommonChatService model = mock(CommonChatService.class);
    private final ChatConversationService conversations = mock(ChatConversationService.class);
    private final ChatMessageService messages = mock(ChatMessageService.class);
    private final DatabaseChatMemoryStore memory = mock(DatabaseChatMemoryStore.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "commonChatService", model);
        ReflectionTestUtils.setField(service, "chatConversationService", conversations);
        ReflectionTestUtils.setField(service, "chatMessageService", messages);
        ReflectionTestUtils.setField(service, "databaseChatMemoryStore", memory);
        when(conversations.createConversation(anyString(), anyString())).thenReturn("conversation-1");
        when(messages.saveAssistantMessage("conversation-1")).thenReturn("assistant-1");
    }

    @Test
    void streamsLosslessTokensAndPersistsTheAnswerWithConversationScopedMemory() {
        when(model.streamChat("conversation-1", "你好")).thenReturn(Flux.just("你好", "\n  world"));
        var events = service.chat("staff_hongwei", "你好", null).collectList().block(Duration.ofSeconds(5));
        assertThat(events).extracting(e -> e.event()).containsExactly("conversation", "token", "token", "done");
        assertThat(events.getFirst().data()).isEqualTo("conversation-1");
        assertThat(JSON.parseObject(events.get(2).data(), String.class)).isEqualTo("\n  world");
        verify(messages).saveUserMessage("conversation-1", "你好");
        verify(messages).updateContent("assistant-1", "你好\n  world");
        verify(model).streamChat("conversation-1", "你好");
    }

    @Test
    void rejectsAnotherUsersConversationBeforeSavingOrCallingTheModel() {
        ChatConversation other = new ChatConversation();
        other.setUserId("someone-else");
        when(conversations.getByConversationId("private")).thenReturn(other);
        assertThatThrownBy(() -> service.chat("staff_hongwei", "你好", "private"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode().value()).isEqualTo(404));
        verifyNoInteractions(messages, model, memory);
    }

    @Test
    void modelFailureReportsAnErrorInsteadOfSuccessfulCompletionAndKeepsPartialText() {
        when(model.streamChat("conversation-1", "你好"))
                .thenReturn(Flux.concat(Flux.just("部分回答"), Flux.error(new IllegalStateException("upstream failed"))));
        var events = service.chat("staff_hongwei", "你好", null).collectList().block(Duration.ofSeconds(5));
        assertThat(events).extracting(e -> e.event()).containsExactly("conversation", "token", "error");
        verify(messages).updateContent("assistant-1", "部分回答");
    }
}
