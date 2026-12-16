package com.opspilot.agent;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class AgentAiClient {
    private static final String TOKEN_HEADER = "X-Opspilot-Service-Token";

    private final RestClient client;
    private final String internalToken;

    public AgentAiClient(RestClient.Builder builder,
                         @Value("${app.knowledge.ai-service-url:http://localhost:8001}") String baseUrl,
                         @Value("${app.knowledge.internal-token:}") String internalToken) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(60));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.internalToken = internalToken;
    }

    public DecisionResponse decide(List<Map<String, Object>> messages) {
        if (internalToken == null || internalToken.length() < 32) {
            throw new AgentAiUnavailableException();
        }
        try {
            DecisionResponse response = client.post().uri("/internal/v1/agent/decide")
                    .header(TOKEN_HEADER, internalToken)
                    .header("X-Request-Id", safeRequestId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(new DecisionRequest(messages))
                    .retrieve()
                    .body(DecisionResponse.class);
            if (response == null) throw new AgentAiUnavailableException();
            return response;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.BAD_GATEWAY.value()
                    || exception.getStatusCode().value() == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
                throw new AgentInvalidToolException();
            }
            throw new AgentAiUnavailableException();
        } catch (RestClientException exception) {
            throw new AgentAiUnavailableException();
        }
    }

    private static String safeRequestId() {
        String value = MDC.get("requestId");
        return value != null && value.matches("[A-Za-z0-9._-]{1,64}") ? value : "agent-internal";
    }

    public record DecisionRequest(List<Map<String, Object>> messages) { }

    public record DecisionResponse(
            String status,
            String content,
            @JsonProperty("tool_calls") List<ToolCall> toolCalls,
            @JsonProperty("prompt_tokens") Integer promptTokens,
            @JsonProperty("completion_tokens") Integer completionTokens) {
        public DecisionResponse(String status, String content, List<ToolCall> toolCalls) {
            this(status, content, toolCalls, null, null);
        }
    }

    public record ToolCall(String id, String name, Map<String, Object> arguments) { }
}
