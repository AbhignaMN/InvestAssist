package com.investassist.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * OpenAI-compatible Chat Completions client built on Java 21's standard {@link HttpClient}
 * (zero extra dependencies). Activated only when {@code LLM_API_KEY} is set in the environment.
 */
@Component
public class OpenAiCompatibleLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleLlmClient.class);

    static final String SYSTEM_PROMPT = """
            You are an assistant that explains sample investment opportunities using ONLY the verified facts provided.
            Strict rules you MUST follow:
            1. Use ONLY the verified facts provided in the prompt. Never add outside knowledge or invent facts.
            2. Never perform new arithmetic. Copy all numbers and calculations verbatim from the verified facts.
            3. Never recommend which opportunity to buy and never tell the user what to invest in.
            4. Never state or imply that any return is guaranteed or that any option is risk-free.
            5. The source data does NOT specify whether expected return percentages are annual or total. Never assume either, and never label returns as annual, yearly, per year, CAGR, or total.
            6. If the verified facts do not contain the answer, respond with: "I don't have that information."
            Keep your explanation clear, neutral, and concise.
            """;

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final Duration timeout;
    private final HttpClient httpClient;

    public OpenAiCompatibleLlmClient(
            ObjectMapper objectMapper,
            @Value("${app.llm.api-key:}") String apiKey,
            @Value("${app.llm.base-url:https://api.openai.com/v1/chat/completions}") String baseUrl,
            @Value("${app.llm.model:gpt-4o-mini}") String model,
            @Value("${app.llm.timeout-seconds:15}") int timeoutSeconds
    ) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.model = model == null ? "" : model.trim();
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(this.timeout)
                .build();
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isEmpty() && !baseUrl.isEmpty() && !model.isEmpty();
    }

    @Override
    public Optional<String> explain(String userQuestion, String verifiedFacts) {
        if (!isConfigured()) {
            return Optional.empty();
        }

        try {
            String userPrompt = "User question:\n" + userQuestion
                    + "\n\nVerified facts computed by the backend (use ONLY these):\n" + verifiedFacts;

            Map<String, Object> payload = Map.of(
                    "model", model,
                    "temperature", 0.0,
                    "messages", List.of(
                            Map.of("role", "system", "content", SYSTEM_PROMPT),
                            Map.of("role", "user", "content", userPrompt)
                    )
            );

            String requestBody = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("LLM provider returned HTTP {}; falling back to deterministic answer", response.statusCode());
                return Optional.empty();
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.asText().isBlank()) {
                log.warn("LLM provider returned empty content; falling back to deterministic answer");
                return Optional.empty();
            }

            return Optional.of(content.asText().trim());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("LLM request interrupted; falling back to deterministic answer");
            return Optional.empty();
        } catch (Exception ex) {
            log.warn("LLM request failed ({}); falling back to deterministic answer", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
