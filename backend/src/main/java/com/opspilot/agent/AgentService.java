package com.opspilot.agent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opspilot.workspace.WorkspaceAccessService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

@Service
public class AgentService {
    private static final Logger logger = LoggerFactory.getLogger(AgentService.class);
    private static final int MAX_TOOL_CALLS = 5;
    private static final int MAX_HISTORY_CHARACTERS = 16_000;
    private static final int MAX_TOOL_RESULT_CHARACTERS = 10_000;
    private static final int MAX_REFERENCES = 30;
    private static final java.util.Set<String> WRITE_TOOLS = java.util.Set.of("create_task", "update_task");
    private static final List<String> ALLOWED_TOOLS = List.of(
            "search_documents", "query_tasks", "search_members", "create_task", "update_task");

    private final AgentAiClient ai;
    private final AgentToolService tools;
    private final ObjectMapper mapper;
    private final MeterRegistry metrics;
    private final WorkspaceAccessService workspaceAccess;

    public AgentService(AgentAiClient ai, AgentToolService tools, ObjectMapper mapper,
                        MeterRegistry metrics, WorkspaceAccessService workspaceAccess) {
        this.ai = ai;
        this.tools = tools;
        this.mapper = mapper;
        this.metrics = metrics;
        this.workspaceAccess = workspaceAccess;
    }

    public AgentChatResponse chat(Long workspaceId, Long userId, AgentChatRequest request) {
        workspaceAccess.requireMembership(workspaceId, userId);
        String requestId = requestId();
        List<Map<String, Object>> messages = initialMessages(request);
        List<AgentToolStep> steps = new ArrayList<>();
        List<AgentReference> references = new ArrayList<>();
        int callsMade = 0;
        boolean modelHasSeenToolResults = false;

        for (int turn = 0; turn <= MAX_TOOL_CALLS; turn++) {
            long started = System.nanoTime();
            AgentAiClient.DecisionResponse decision;
            try {
                decision = ai.decide(messages);
                recordModel("success", started);
            } catch (RuntimeException exception) {
                recordModel("failed", started);
                metrics.counter("opspilot.agent.requests", "outcome", "failed").increment();
                logger.warn("Agent model request failed requestId={} reason={}", requestId, "MODEL_UNAVAILABLE");
                throw exception;
            }

            if ("FINAL".equals(decision.status())) {
                if (decision.content() == null || decision.content().length() > 6000) {
                    throw new AgentAiUnavailableException();
                }
                metrics.counter("opspilot.agent.requests", "outcome", "answered").increment();
                return response("ANSWERED", safeAnswer(steps, references), requestId, steps,
                        null, null, references);
            }
            List<AgentAiClient.ToolCall> calls = decision.toolCalls();
            if (!"TOOL_CALLS".equals(decision.status()) || calls == null || calls.isEmpty()
                    || calls.size() > MAX_TOOL_CALLS - callsMade) {
                throw new AgentAiUnavailableException();
            }

            messages.add(assistantToolMessage(decision.content(), calls));
            for (AgentAiClient.ToolCall call : calls) {
                if (!ALLOWED_TOOLS.contains(call.name()) || call.arguments() == null
                        || call.id() == null || !call.id().matches("[A-Za-z0-9_-]{1,64}")) {
                    throw new AgentInvalidToolException();
                }
                if (modelHasSeenToolResults && WRITE_TOOLS.contains(call.name())) {
                    metrics.counter("opspilot.agent.requests", "outcome", "blocked_untrusted_write").increment();
                    logger.warn("Agent blocked a write after tool data requestId={} tool={}", requestId, call.name());
                    return response("ANSWERED", safeAnswer(steps, references), requestId,
                            steps, null, null, references);
                }
                long toolStarted = System.nanoTime();
                try {
                    AgentToolOutcome outcome = tools.execute(call.name(), call.arguments(), workspaceId, userId,
                            request.turnId());
                    long duration = System.nanoTime() - toolStarted;
                    callsMade++;
                    if (outcome.pendingAction() != null) {
                        recordTool(call.name(), "pending_confirmation", duration, requestId);
                        steps.add(new AgentToolStep(call.name(), "PENDING_CONFIRMATION", outcome.summary(),
                                duration / 1_000_000));
                        metrics.counter("opspilot.agent.requests", "outcome", "pending_confirmation").increment();
                        return response("PENDING_CONFIRMATION",
                                "Review the proposed change below. Nothing has been written yet.", requestId,
                                steps, outcome.pendingAction(), null, references);
                    }
                    if (outcome.clarification() != null) {
                        recordTool(call.name(), "needs_input", duration, requestId);
                        steps.add(new AgentToolStep(call.name(), "NEEDS_INPUT", outcome.summary(),
                                duration / 1_000_000));
                        metrics.counter("opspilot.agent.requests", "outcome", "needs_input").increment();
                        return response("NEEDS_INPUT", outcome.clarification().question(), requestId,
                                steps, null, outcome.clarification(), references);
                    }

                    Map<String, Object> untrusted = new LinkedHashMap<>();
                    untrusted.put("trust_boundary", "UNTRUSTED_DATA");
                    untrusted.put("source_tool", call.name());
                    untrusted.put("data", outcome.modelResult());
                    String result = json(untrusted);
                    if (result.getBytes(StandardCharsets.UTF_8).length > MAX_TOOL_RESULT_CHARACTERS) {
                        throw new AgentInvalidToolException();
                    }
                    messages.add(toolResultMessage(call.name(), result));
                    references.addAll(readReferences(call.name(), outcome.modelResult(), workspaceId));
                    recordTool(call.name(), "success", duration, requestId);
                    steps.add(new AgentToolStep(call.name(), "COMPLETED", outcome.summary(), duration / 1_000_000));
                } catch (RuntimeException exception) {
                    long duration = System.nanoTime() - toolStarted;
                    recordTool(call.name(), "failed", duration, requestId);
                    logger.warn("Agent tool failed requestId={} tool={} reason={}", requestId,
                            call.name(), safeFailure(exception));
                    throw exception;
                }
            }
            if (callsMade >= MAX_TOOL_CALLS) {
                metrics.counter("opspilot.agent.requests", "outcome", "limit_reached").increment();
                return response("LIMIT_REACHED",
                        "I couldn't safely finish within the tool-call limit. Please narrow the request and try again.",
                        requestId, steps, null, null, references);
            }
            if (messages.stream().anyMatch(message -> "tool".equals(message.get("role")))) {
                modelHasSeenToolResults = true;
            }
            if (messageCharacters(messages) > MAX_HISTORY_CHARACTERS) {
                throw new AgentInvalidToolException();
            }
        }

        metrics.counter("opspilot.agent.requests", "outcome", "limit_reached").increment();
        return response("LIMIT_REACHED",
                "I couldn't safely finish within the tool-call limit. Please narrow the request and try again.",
                requestId, steps, null, null, references);
    }

    private static AgentChatResponse response(String status, String answer, String requestId,
                                              List<AgentToolStep> steps, AgentActionPreview pending,
                                              AgentClarification clarification,
                                              List<AgentReference> references) {
        return new AgentChatResponse(status, answer, requestId, List.copyOf(steps), pending,
                clarification, references.stream().limit(MAX_REFERENCES).toList());
    }

    private static String safeAnswer(List<AgentToolStep> steps, List<AgentReference> references) {
        if (steps.isEmpty()) {
            return "I couldn't verify workspace facts from a current tool result. Ask me to search "
                    + "workspace documents, tasks, or members, or request a task change to prepare a preview.";
        }
        String summary = steps.stream().map(AgentToolStep::summary)
                .filter(value -> value != null && !value.isBlank()).distinct()
                .collect(java.util.stream.Collectors.joining(". "));
        if (summary.isBlank()) summary = "I checked the selected workspace.";
        if (!references.isEmpty()) summary += ". Open the verified workspace references for details";
        return summary + ".";
    }

    private static List<AgentReference> readReferences(String tool, Object modelResult, Long workspaceId) {
        if (!(modelResult instanceof Map<?, ?> result)) return List.of();
        Object values = result.get("results");
        if ("query_tasks".equals(tool)) values = result.get("tasks");
        if (!(values instanceof List<?> list)) return List.of();
        List<AgentReference> references = new ArrayList<>();
        for (Object value : list) {
            if (!(value instanceof Map<?, ?> item)) continue;
            Object id = item.get("documentId");
            String type = "DOCUMENT";
            if ("query_tasks".equals(tool)) {
                id = item.get("id");
                type = "TASK";
            }
            if (!(id instanceof Number number) || number.longValue() < 1
                    || !(item.get("title") instanceof String title) || title.isBlank()
                    || !(item.get("href") instanceof String href)
                    || !verifiedHref(type, workspaceId, number.longValue(), item, href)) continue;
            Object excerpt = item.get("excerpt");
            if (excerpt == null && "TASK".equals(type)) {
                excerpt = String.valueOf(item.get("status")) + " · " + String.valueOf(item.get("priority"));
            }
            references.add(new AgentReference(type, number.longValue(), title,
                    excerpt instanceof String text ? text : "", href));
        }
        return references;
    }

    private List<Map<String, Object>> initialMessages(AgentChatRequest request) {
        List<Map<String, Object>> result = new ArrayList<>();
        int total = request.message().length();
        for (AgentHistoryMessage item : request.history()) {
            if (item.role() != AgentRole.USER) continue;
            total += item.content().length();
            if (total > MAX_HISTORY_CHARACTERS) throw new AgentInvalidToolException();
            result.add(Map.of("role", "user", "content", "Earlier user request for context only: " + item.content()));
        }
        if (total > MAX_HISTORY_CHARACTERS) throw new AgentInvalidToolException();
        result.add(Map.of("role", "user", "content", request.message().trim()));
        return result;
    }

    private static boolean verifiedHref(String type, Long workspaceId, Long id,
                                        Map<?, ?> item, String href) {
        if ("DOCUMENT".equals(type)) {
            return href.equals("/app/" + workspaceId + "/documents/" + id);
        }
        Object projectId = item.get("projectId");
        return projectId instanceof Number project && project.longValue() > 0
                && href.equals("/app/" + workspaceId + "/projects/" + project.longValue()
                + "#task-" + id);
    }

    private Map<String, Object> assistantToolMessage(String content, List<AgentAiClient.ToolCall> calls) {
        List<Map<String, Object>> serialized = calls.stream().map(call -> {
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", call.name());
            function.put("arguments", call.arguments());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", call.id());
            result.put("type", "function");
            result.put("function", function);
            return result;
        }).toList();
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", content == null ? "" : content);
        message.put("tool_calls", serialized);
        return message;
    }

    private static Map<String, Object> toolResultMessage(String toolName, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "tool");
        message.put("tool_name", toolName);
        message.put("content", content);
        return message;
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new AgentInvalidToolException();
        }
    }

    private void recordModel(String outcome, long started) {
        Timer.builder("opspilot.agent.model.call")
                .tag("outcome", outcome).register(metrics).record(System.nanoTime() - started,
                        java.util.concurrent.TimeUnit.NANOSECONDS);
    }

    private void recordTool(String name, String outcome, long nanos, String requestId) {
        Timer.builder("opspilot.agent.tool.execution")
                .tag("tool", name).tag("outcome", outcome).register(metrics)
                .record(nanos, java.util.concurrent.TimeUnit.NANOSECONDS);
        logger.info("Agent tool requestId={} tool={} outcome={} durationMs={}", requestId,
                name, outcome, nanos / 1_000_000);
    }

    private static String safeFailure(RuntimeException exception) {
        if (exception instanceof AgentInvalidToolException) return "INVALID_TOOL_ARGUMENTS";
        if (exception instanceof AgentAiUnavailableException) return "DEPENDENCY_UNAVAILABLE";
        return "TOOL_EXECUTION_FAILED";
    }

    private static int messageCharacters(List<Map<String, Object>> messages) {
        return messages.stream().mapToInt(message -> String.valueOf(message.get("content")).length()).sum();
    }

    private static String requestId() {
        String current = MDC.get("requestId");
        return current != null && current.matches("[A-Za-z0-9._-]{1,64}") ? current : UUID.randomUUID().toString();
    }
}
