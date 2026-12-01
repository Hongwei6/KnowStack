package com.knowstack.engine.ai.config;

import com.knowstack.engine.chat.memory.DatabaseChatMemoryStore;
import com.knowstack.engine.ai.service.TitleSummaryService;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Map;

@Configuration
public class AiModelConfig {

    @Bean
    public ChatMemoryProvider chatMemoryProvider(DatabaseChatMemoryStore memoryStore) {
        return memoryId -> MessageWindowChatMemory.builder()
                .id(memoryId).maxMessages(10).chatMemoryStore(memoryStore).build();
    }

    @Bean
    public EmbeddingModel embeddingModel(
            @Value("${embedding.base-url}") String baseUrl,
            @Value("${embedding.model}") String model,
            @Value("${embedding.dimensions}") int dimensions) {
        return OpenAiEmbeddingModel.builder()
                .httpClientBuilder(JdkHttpClient.builder())
                .baseUrl(baseUrl + "/v1")
                .apiKey("ollama")
                .modelName(model)
                .dimensions(dimensions)
                .build();
    }

    @Bean
    public ChatModel chatModel(
            @Value("${deepseek.base-url}") String baseUrl,
            @Value("${deepseek.model}") String model,
            @Value("${deepseek.api-key}") String apiKey) {
        return OpenAiChatModel.builder().httpClientBuilder(JdkHttpClient.builder())
                .baseUrl(baseUrl).apiKey(apiKey).modelName(model).build();
    }

    @Bean
    public StreamingChatModel streamingChatModel(
            @Value("${deepseek.base-url}") String baseUrl,
            @Value("${deepseek.model}") String model,
            @Value("${deepseek.api-key}") String apiKey) {
        return OpenAiStreamingChatModel.builder().httpClientBuilder(JdkHttpClient.builder())
                .baseUrl(baseUrl).apiKey(apiKey).modelName(model).build();
    }

    @Bean
    public TitleSummaryService titleSummaryService(
            @Value("${title-summary.base-url:${deepseek.base-url}}") String baseUrl,
            @Value("${title-summary.model:${deepseek.model}}") String model,
            @Value("${title-summary.api-key:${deepseek.api-key}}") String apiKey) {
        var builder = OpenAiChatModel.builder()
                .httpClientBuilder(JdkHttpClient.builder())
                .baseUrl(baseUrl).apiKey(apiKey).modelName(model)
                .temperature(0.7).timeout(Duration.ofSeconds(30)).maxRetries(0);
        if (model.startsWith("qwen")) {
            builder.customParameters(Map.of("enable_thinking", false));
        }
        return AiServices.builder(TitleSummaryService.class).chatModel(builder.build()).build();
    }

    /**
     * 视觉模型（Yoga Ollama qwen3-vl），用于生成 Markdown 中图片的描述
     */
    @Bean
    public ChatModel visionChatModel(
            @Value("${vision.base-url}") String baseUrl,
            @Value("${vision.model}") String model) {
        return OpenAiChatModel.builder()
                .httpClientBuilder(JdkHttpClient.builder())
                .baseUrl(baseUrl + "/v1")
                .apiKey("ollama")
                .modelName(model)
                .maxTokens(2048)
                .timeout(Duration.ofMinutes(3))
                // 视觉描述是尽力而为(Yoga 上 MinerU 与 Ollama 共用 GPU,慢时单图可超 3 分钟):
                // 超时不重试,失败走默认 alt,避免一张图阻塞流水线最长 9 分钟
                .maxRetries(0)
                .build();
    }
}
