package com.knowstack.engine.chat.service;

import com.alibaba.fastjson2.JSON;
import com.knowstack.engine.ai.service.CommonChatService;
import com.knowstack.engine.ai.service.TitleSummaryService;
import com.knowstack.engine.chat.entity.ChatConversation;
import com.knowstack.engine.chat.memory.DatabaseChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.time.Duration;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ChatApplicationServiceTest {
    private final ChatApplicationService service = new ChatApplicationService();
    private final CommonChatService model = mock(CommonChatService.class);
    private final ChatConversationService conversations = mock(ChatConversationService.class);
    private final ChatMessageService messages = mock(ChatMessageService.class);
    private final DatabaseChatMemoryStore memory = mock(DatabaseChatMemoryStore.class);
    private final TitleSummaryService titles = mock(TitleSummaryService.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "commonChatService", model);
        ReflectionTestUtils.setField(service, "chatConversationService", conversations);
        ReflectionTestUtils.setField(service, "chatMessageService", messages);
        ReflectionTestUtils.setField(service, "databaseChatMemoryStore", memory);
        ReflectionTestUtils.setField(service, "titleSummaryService", titles);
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

    @Test
    void titleGenerationDoesNotBlockStreamingAndUpdatesAfterCompletion() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(titles.generateTitle(anyString())).thenAnswer(invocation -> {
            assertThat(Thread.currentThread().isVirtual()).isTrue();
            assertThat(Thread.currentThread().getName()).isEqualTo("title-summary-conversation-1");
            started.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("title blocked");
            return "“这是模型生成的很长很长很长很长很长很长的标题”";
        });
        String question = "这是一个超过二十个字符的用户问题用于验证临时标题截断";
        when(model.streamChat("conversation-1", question)).thenReturn(Flux.just("正常回复"));
        try {
            var events = service.chat("staff_hongwei", question, null).collectList().block(Duration.ofSeconds(2));
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(events.getLast().event()).isEqualTo("done");
            verify(conversations).createConversation("staff_hongwei", question.substring(0, 20));
            verify(conversations, never()).updateTitle(anyString(), anyString());
        } finally {
            release.countDown();
        }
        verify(conversations, timeout(3000)).updateTitle("conversation-1", "这是模型生成的很长很长很长很长很长很长的标题".substring(0, 20));
    }

    @Test
    void titleFailureKeepsTemporaryTitleAndDoesNotAffectAnswer() throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        when(titles.generateTitle("你好")).thenAnswer(invocation -> {
            finished.countDown();
            throw new IllegalStateException("title unavailable");
        });
        when(model.streamChat("conversation-1", "你好")).thenReturn(Flux.just("你好"));
        var events = service.chat("staff_hongwei", "你好", null).collectList().block(Duration.ofSeconds(2));
        assertThat(finished.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(events.getLast().event()).isEqualTo("done");
        verify(conversations, never()).updateTitle(anyString(), anyString());
    }

    @Test
    void continuingConversationDoesNotRegenerateTitle() {
        ChatConversation conversation = new ChatConversation();
        conversation.setUserId("staff_hongwei");
        when(conversations.getByConversationId("conversation-1")).thenReturn(conversation);
        when(model.streamChat("conversation-1", "追问")).thenReturn(Flux.just("回答"));
        service.chat("staff_hongwei", "追问", "conversation-1").collectList().block(Duration.ofSeconds(2));
        verifyNoInteractions(titles);
        verify(conversations, never()).createConversation(anyString(), anyString());
    }
}
