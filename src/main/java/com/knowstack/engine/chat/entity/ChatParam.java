package com.knowstack.engine.chat.entity;


import com.knowstack.engine.ai.model.IntentRecognitionResult;
import com.knowstack.engine.chat.constant.ChatSource;

public record ChatParam(String userId, String conversationId, String messageId, String content, String assistantMessageId,
                        IntentRecognitionResult intentRecognitionResult, ChatSource chatSource) {
}
