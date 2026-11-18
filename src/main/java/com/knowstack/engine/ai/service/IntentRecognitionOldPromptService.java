package com.knowstack.engine.ai.service;

import com.knowstack.engine.ai.model.IntentRecognitionResult;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.spring.AiService;
import dev.langchain4j.service.spring.AiServiceWiringMode;

/**
 * 意图识别服务 - 使用旧版提示词（用于对比测试）
 *
 * @author Hollis
 */
@AiService(wiringMode = AiServiceWiringMode.EXPLICIT, chatModel = "chatModel")
public interface IntentRecognitionOldPromptService {

    @SystemMessage(fromResource = "prompts/intent-recognition-old-prompt.txt")
    IntentRecognitionResult chat(@UserMessage String userMessage);
}
