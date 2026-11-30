package com.knowstack.engine.chat.controller;

import com.knowstack.engine.auth.service.AuthService;
import com.knowstack.engine.chat.entity.ChatConversation;
import com.knowstack.engine.chat.service.ChatApplicationService;
import com.knowstack.engine.chat.service.ChatConversationService;
import com.knowstack.engine.chat.service.ChatMessageService;
import com.knowstack.engine.chat.entity.ChatMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * 流式对话接口
 */
@RestController
@RequestMapping("/chat")
@Slf4j
public class ChatController {

    @Autowired
    private ChatConversationService chatConversationService;

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private ChatApplicationService chatApplicationService;

    @Autowired
    private AuthService authService;

    /**
     * 流式对话接口
     * <p>
     * 入参：content（用户问题）、conversationId（可选）
     * 返回具名 SSE：conversation（会话ID）、token（JSON 字符串）、done（完成）、error（失败）。
     * <p>
     * userId 从 sa-token session 中获取，无需前端传递。
     *
     * @param content        用户问题
     * @param conversationId 会话ID（可选，不传则自动创建新会话）
     */
    @PostMapping(value = "/send", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> send(
            @RequestParam String content,
            @RequestParam(required = false) String conversationId) {
        String userId = authService.getCurrentUserId();
        return chatApplicationService.chat(userId, content, conversationId);
    }

    /**
     * 查询当前登录用户的对话列表，按更新时间倒序排序
     * <p>
     * userId 从 sa-token session 中获取。
     */
    @GetMapping("/list")
    public List<ChatConversation> listConversations() {
        String userId = authService.getCurrentUserId();
        return chatConversationService.getConversationsByUserId(userId);
    }

    /**
     * 查询指定对话的消息列表，按创建时间正序排序
     *
     * @param conversationId 会话ID
     */
    @GetMapping("/messages")
    public List<ChatMessage> listMessages(@RequestParam String conversationId) {
        requireOwnConversation(conversationId);
        return chatMessageService.getMessagesByConversationId(conversationId);
    }

    /**
     * 删除对话（同时删除该对话下所有消息）
     *
     * @param conversationId 会话ID
     */
    @DeleteMapping("/{conversationId}")
    public boolean deleteConversation(@PathVariable String conversationId) {
        requireOwnConversation(conversationId);
        chatMessageService.deleteMessagesByConversationId(conversationId);
        return chatConversationService.deleteConversation(conversationId);
    }

    private void requireOwnConversation(String conversationId) {
        ChatConversation conversation = chatConversationService.getByConversationId(conversationId);
        if (conversation == null || !authService.getCurrentUserId().equals(conversation.getUserId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在");
        }
    }
}
