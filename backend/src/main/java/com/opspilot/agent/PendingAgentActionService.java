package com.opspilot.agent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opspilot.project.ProjectService;
import com.opspilot.project.ProjectStatus;
import com.opspilot.project.dto.ProjectResponse;
import com.opspilot.task.TaskService;
import com.opspilot.task.TaskStatus;
import com.opspilot.task.dto.CreateTaskRequest;
import com.opspilot.task.dto.TaskResponse;
import com.opspilot.task.dto.UpdateTaskRequest;
import com.opspilot.task.dto.UpdateTaskStatusRequest;
import com.opspilot.workspace.WorkspaceAccessService;
import com.opspilot.workspace.WorkspaceMember;
import com.opspilot.workspace.WorkspaceNotFoundException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PendingAgentActionService {
    private static final Duration ACTION_LIFETIME = Duration.ofMinutes(10);

    private final PendingAgentActionRepository actions;
    private final WorkspaceAccessService workspaceAccess;
    private final ProjectService projects;
    private final TaskService tasks;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final ObservationRegistry observations;
    private final MeterRegistry metrics;

    public PendingAgentActionService(PendingAgentActionRepository actions,
                                     WorkspaceAccessService workspaceAccess,
                                     ProjectService projects,
                                     TaskService tasks,
                                     ObjectMapper mapper,
                                     Clock clock,
                                     ObservationRegistry observations,
                                     MeterRegistry metrics) {
        this.actions = actions;
        this.workspaceAccess = workspaceAccess;
        this.projects = projects;
        this.tasks = tasks;
        this.mapper = mapper;
        this.clock = clock;
        this.observations = observations;
        this.metrics = metrics;
    }

    @Transactional
    public AgentActionPreview createPending(String turnId, Long userId, Long workspaceId,
                                            WorkspaceMember membership, AgentActionType type,
                                            Object payload, String summary, String projectName,
                                            Long projectId, Long taskId, String taskTitle,
                                            Map<String, AgentFieldChange> changes) {
        var existing = actions.findByWorkspaceIdAndUserIdAndClientRequestId(workspaceId, userId, turnId);
        if (existing.isPresent()) {
            return existingPreviewOrConflict(workspaceId, userId, turnId);
        }

        // Lock the stable membership row before checking the absent unique turn key. This
        // serializes same-owner preview creation without relying on concurrent gap locks.
        WorkspaceMember currentMembership = workspaceAccess.requireMembershipForUpdate(workspaceId, userId);
        if (!currentMembership.getId().equals(membership.getId())) {
            throw new AgentActionConflictException();
        }
        existing = actions.findTurnForUpdate(workspaceId, userId, turnId);
        if (existing.isPresent()) {
            return previewOrConflict(existing.get());
        }

        Instant now = clock.instant();
        Instant expiresAt = now.plus(ACTION_LIFETIME);
        String actionId = UUID.randomUUID().toString();
        AgentActionPreview preview = new AgentActionPreview(actionId, type.name(), summary, projectName,
                projectId, taskId, taskTitle, Map.copyOf(changes), expiresAt);
        PendingAgentAction action = new PendingAgentAction(actionId, turnId, userId, workspaceId,
                currentMembership.getId(), type, write(payload), write(preview), expiresAt, now);
        actions.saveAndFlush(action);
        return preview;
    }

    private AgentActionPreview existingPreviewOrConflict(Long workspaceId, Long userId, String turnId) {
        PendingAgentAction action = actions.findTurnForUpdate(workspaceId, userId, turnId)
                .orElseThrow(AgentActionConflictException::new);
        return previewOrConflict(action);
    }

    private AgentActionPreview previewOrConflict(PendingAgentAction action) {
        if (action.getState() == AgentActionState.PENDING) {
            return read(action.getPreviewJson(), AgentActionPreview.class);
        }
        throw new AgentActionConflictException();
    }

    @Transactional
    public AgentActionResponse confirm(String actionId, Long workspaceId, Long userId) {
        Observation observation = Observation.createNotStarted("opspilot.agent.action.confirm", observations)
                .lowCardinalityKeyValue("operation", "confirm")
                .highCardinalityKeyValue("request.id", safeRequestId());
        AgentActionResponse response = observation.observe(() -> {
            AgentActionResponse result = confirmAction(actionId, workspaceId, userId);
            observation.highCardinalityKeyValue("outcome", result.status().toLowerCase());
            observation.highCardinalityKeyValue("replayed", Boolean.toString(result.replayed()));
            return result;
        });
        recordActionMetric("confirm", response);
        return response;
    }

    private AgentActionResponse confirmAction(String actionId, Long workspaceId, Long userId) {
        PendingAgentAction action = owned(actionId, workspaceId, userId);
        if (action.getState() == AgentActionState.EXECUTED) return replay(action);
        if (action.getState() != AgentActionState.PENDING) {
            return new AgentActionResponse(action.getState().name(), true, null, null);
        }

        Instant now = clock.instant();
        if (!now.isBefore(action.getExpiresAt())) {
            action.expire(now);
            actions.saveAndFlush(action);
            return new AgentActionResponse("EXPIRED", false, null, null);
        }

        WorkspaceMember currentMembership;
        try {
            currentMembership = workspaceAccess.requireMembershipForUpdate(workspaceId, userId);
        } catch (WorkspaceNotFoundException exception) {
            action.stale(now);
            actions.saveAndFlush(action);
            return new AgentActionResponse("STALE", false, null, null);
        }
        if (!currentMembership.getId().equals(action.getMembershipId())) {
            action.stale(now);
            actions.saveAndFlush(action);
            return new AgentActionResponse("STALE", false, null, null);
        }

        TaskResponse saved;
        if (action.getActionType() == AgentActionType.CREATE_TASK) {
            CreatePayload payload = read(action.getPayloadJson(), CreatePayload.class);
            ProjectResponse project = projects.lockForAgentAction(
                    payload.projectId(), workspaceId, userId);
            if (!sameProject(payload.project(), project) || project.status() != ProjectStatus.ACTIVE) {
                action.stale(now);
                actions.saveAndFlush(action);
                return new AgentActionResponse("STALE", false, null, null);
            }
            saved = tasks.create(payload.projectId(), userId, payload.request());
        } else {
            UpdatePayload payload = read(action.getPayloadJson(), UpdatePayload.class);
            ProjectResponse project = projects.lockForAgentAction(
                    payload.before().projectId(), workspaceId, userId);
            TaskResponse current = tasks.lockForAgentUpdate(payload.taskId(), workspaceId, userId);
            if (!sameProject(payload.project(), project)
                    || project.status() != ProjectStatus.ACTIVE
                    || !payload.before().equals(AgentTaskView.from(current))) {
                action.stale(now);
                actions.saveAndFlush(action);
                return new AgentActionResponse("STALE", false, null, null);
            }
            saved = hasFieldUpdate(payload.request())
                    ? tasks.update(payload.taskId(), userId, payload.request())
                    : current;
            if (payload.status() != null) {
                saved = tasks.status(payload.taskId(), userId, new UpdateTaskStatusRequest(payload.status()));
            }
        }

        AgentTaskView view = AgentTaskView.from(saved);
        String href = "/app/" + workspaceId + "/projects/" + saved.projectId() + "#task-" + saved.id();
        AgentActionResponse result = new AgentActionResponse("EXECUTED", false, view, href);
        action.executed(write(result), now);
        actions.saveAndFlush(action);
        return result;
    }

    @Transactional
    public AgentActionResponse cancel(String actionId, Long workspaceId, Long userId) {
        Observation observation = Observation.createNotStarted("opspilot.agent.action.cancel", observations)
                .lowCardinalityKeyValue("operation", "cancel")
                .highCardinalityKeyValue("request.id", safeRequestId());
        AgentActionResponse response = observation.observe(() -> {
            AgentActionResponse result = cancelAction(actionId, workspaceId, userId);
            observation.highCardinalityKeyValue("outcome", result.status().toLowerCase());
            observation.highCardinalityKeyValue("replayed", Boolean.toString(result.replayed()));
            return result;
        });
        recordActionMetric("cancel", response);
        return response;
    }

    private void recordActionMetric(String operation, AgentActionResponse response) {
        Counter.builder("opspilot.agent.action")
                .tag("operation", operation)
                .tag("outcome", response.status().toLowerCase())
                .tag("replayed", Boolean.toString(response.replayed()))
                .register(metrics)
                .increment();
    }

    private AgentActionResponse cancelAction(String actionId, Long workspaceId, Long userId) {
        PendingAgentAction action = owned(actionId, workspaceId, userId);
        if (action.getState() == AgentActionState.EXECUTED) return replay(action);
        if (action.getState() != AgentActionState.PENDING) {
            return new AgentActionResponse(action.getState().name(), true, null, null);
        }
        Instant now = clock.instant();
        if (!now.isBefore(action.getExpiresAt())) {
            action.expire(now);
            actions.saveAndFlush(action);
            return new AgentActionResponse("EXPIRED", false, null, null);
        }
        action.cancel(now);
        actions.saveAndFlush(action);
        return new AgentActionResponse("CANCELLED", false, null, null);
    }

    private PendingAgentAction owned(String actionId, Long workspaceId, Long userId) {
        PendingAgentAction action = actions.findForUpdate(actionId)
                .orElseThrow(AgentActionNotFoundException::new);
        if (!action.getWorkspaceId().equals(workspaceId) || !action.getUserId().equals(userId)) {
            throw new AgentActionNotFoundException();
        }
        return action;
    }

    private static String safeRequestId() {
        String value = MDC.get("requestId");
        return value != null && value.matches("[A-Za-z0-9._-]{1,64}") ? value : "unavailable";
    }

    private AgentActionResponse replay(PendingAgentAction action) {
        AgentActionResponse result = read(action.getResultJson(), AgentActionResponse.class);
        return new AgentActionResponse(result.status(), true, result.task(), result.href());
    }

    private boolean sameProject(ProjectFingerprint expected, ProjectResponse actual) {
        return expected.id().equals(actual.id())
                && expected.name().equals(actual.name())
                && expected.status().equals(actual.status().name())
                && expected.updatedAt().equals(actual.updatedAt());
    }

    private boolean hasFieldUpdate(UpdateTaskRequest request) {
        return request.title() != null || request.description() != null || request.priority() != null
                || request.assigneeId() != null || request.dueDate() != null
                || request.clearAssignee() || request.clearDueDate();
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to persist agent action", exception);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to read agent action", exception);
        }
    }

    public record ProjectFingerprint(Long id, String name, String status, Instant updatedAt) {
        public static ProjectFingerprint from(ProjectResponse project) {
            return new ProjectFingerprint(project.id(), project.name(), project.status().name(), project.updatedAt());
        }
    }

    public record CreatePayload(Long projectId, ProjectFingerprint project, CreateTaskRequest request) { }
    public record UpdatePayload(Long taskId, AgentTaskView before, ProjectFingerprint project,
                                UpdateTaskRequest request, TaskStatus status) { }
}
