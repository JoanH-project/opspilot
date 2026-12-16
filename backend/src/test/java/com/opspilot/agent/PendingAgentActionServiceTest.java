package com.opspilot.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opspilot.project.ProjectStatus;
import com.opspilot.project.ProjectService;
import com.opspilot.project.dto.ProjectResponse;
import com.opspilot.task.TaskService;
import com.opspilot.task.TaskPriority;
import com.opspilot.task.TaskStatus;
import com.opspilot.task.dto.TaskResponse;
import com.opspilot.task.dto.UpdateTaskRequest;
import com.opspilot.task.dto.UpdateTaskStatusRequest;
import com.opspilot.workspace.WorkspaceAccessService;
import com.opspilot.workspace.WorkspaceMember;
import com.opspilot.workspace.WorkspaceNotFoundException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;

class PendingAgentActionServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-08T07:00:00Z");
    private final PendingAgentActionRepository actions = mock(PendingAgentActionRepository.class);
    private final WorkspaceAccessService access = mock(WorkspaceAccessService.class);
    private final ProjectService projects = mock(ProjectService.class);
    private final TaskService tasks = mock(TaskService.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final MeterRegistry metrics = new SimpleMeterRegistry();
    private final PendingAgentActionService service = new PendingAgentActionService(
            actions, access, projects, tasks, mapper, Clock.fixed(NOW, ZoneOffset.UTC),
            ObservationRegistry.create(), metrics);

    @Test
    void expiredActionIsConsumedWithoutCallingBusinessServices() {
        PendingAgentAction action = action("expired", 4L, 7L, NOW.minusSeconds(1));
        when(actions.findForUpdate("expired")).thenReturn(Optional.of(action));

        AgentActionResponse response = service.confirm("expired", 7L, 4L);

        assertEquals("EXPIRED", response.status());
        assertEquals(AgentActionState.EXPIRED, action.getState());
        assertEquals(1.0, metrics.get("opspilot.agent.action")
                .tag("operation", "confirm").tag("outcome", "expired")
                .tag("replayed", "false").counter().count());
        verify(actions).saveAndFlush(action);
        verify(access, never()).requireMembership(any(), any());
        verify(projects, never()).lockForAgentAction(any(), any(), any());
        verify(tasks, never()).create(any(), any(), any());
    }

    @Test
    void removedWorkspaceMemberMakesPendingActionStale() {
        PendingAgentAction action = action("pending", 4L, 7L, NOW.plusSeconds(60));
        when(actions.findForUpdate("pending")).thenReturn(Optional.of(action));
        when(access.requireMembershipForUpdate(7L, 4L)).thenThrow(new WorkspaceNotFoundException());

        AgentActionResponse response = service.confirm("pending", 7L, 4L);

        assertEquals("STALE", response.status());
        assertEquals(AgentActionState.STALE, action.getState());
        assertEquals(1.0, metrics.get("opspilot.agent.action")
                .tag("operation", "confirm").tag("outcome", "stale")
                .tag("replayed", "false").counter().count());
        verify(actions).saveAndFlush(action);
        verify(projects, never()).lockForAgentAction(any(), any(), any());
    }

    @Test
    void wrongUserOrWorkspaceCannotLoadAnAction() {
        PendingAgentAction action = action("pending", 4L, 7L, NOW.plusSeconds(60));
        when(actions.findForUpdate("pending")).thenReturn(Optional.of(action));

        assertThrows(AgentActionNotFoundException.class, () -> service.cancel("pending", 8L, 4L));
        assertThrows(AgentActionNotFoundException.class, () -> service.cancel("pending", 7L, 5L));
        verify(access, never()).requireMembership(any(), any());
        verify(actions, never()).saveAndFlush(any());
    }

    @Test
    void successfulConfirmationReplayReturnsStoredResponseWithoutAnotherWrite() throws Exception {
        PendingAgentAction action = action("done", 4L, 7L, NOW.plusSeconds(60));
        String result = mapper.writeValueAsString(new AgentActionResponse("EXECUTED", false, null, "/app/7/projects/2"));
        action.executed(result, NOW.minusSeconds(1));
        when(actions.findForUpdate("done")).thenReturn(Optional.of(action));

        AgentActionResponse response = service.confirm("done", 7L, 4L);

        assertEquals("EXECUTED", response.status());
        org.junit.jupiter.api.Assertions.assertTrue(response.replayed());
        assertEquals("/app/7/projects/2", response.href());
        verify(access, never()).requireMembership(any(), any());
        verify(tasks, never()).create(any(), any(), any());
    }

    @Test
    void sameTurnReusesTheLockedPendingPreview() throws Exception {
        String turnId = "6b4a44a8-7731-471b-8d0a-e47740a901aa";
        AgentActionPreview preview = new AgentActionPreview("pending", "CREATE_TASK", "Create task",
                "Ops", 22L, null, "Check backup", Map.of(), NOW.plusSeconds(60));
        PendingAgentAction action = new PendingAgentAction("pending", turnId, 4L, 7L, 3L,
                AgentActionType.CREATE_TASK, "{}", mapper.writeValueAsString(preview),
                NOW.plusSeconds(60), NOW);
        when(actions.findByWorkspaceIdAndUserIdAndClientRequestId(7L, 4L, turnId))
                .thenReturn(Optional.of(action));
        when(actions.findTurnForUpdate(7L, 4L, turnId)).thenReturn(Optional.of(action));

        AgentActionPreview replayed = service.createPending(turnId, 4L, 7L, mock(WorkspaceMember.class),
                AgentActionType.CREATE_TASK, Map.of(), "ignored", "ignored", 22L, null,
                "ignored", Map.of());

        assertEquals(preview, replayed);
        verify(actions, never()).saveAndFlush(any());
    }

    @Test
    void statusOnlyUpdateSkipsFieldUpdateAndChangesStatus() throws Exception {
        TaskResponse before = new TaskResponse(11L, 22L, "Review logs", null, TaskStatus.TODO,
                TaskPriority.MEDIUM, null, null, null, NOW.minusSeconds(300), NOW.minusSeconds(100));
        TaskResponse after = new TaskResponse(11L, 22L, "Review logs", null, TaskStatus.IN_PROGRESS,
                TaskPriority.MEDIUM, null, null, null, NOW.minusSeconds(300), NOW);
        ProjectResponse project = new ProjectResponse(22L, 7L, "Ops", null, ProjectStatus.ACTIVE,
                null, NOW.minusSeconds(500), NOW.minusSeconds(200));
        WorkspaceMember membership = mock(WorkspaceMember.class);
        when(membership.getId()).thenReturn(3L);
        when(access.requireMembershipForUpdate(7L, 4L)).thenReturn(membership);
        when(projects.lockForAgentAction(22L, 7L, 4L)).thenReturn(project);
        when(tasks.lockForAgentUpdate(11L, 7L, 4L)).thenReturn(before);
        when(tasks.status(11L, 4L, new UpdateTaskStatusRequest(TaskStatus.IN_PROGRESS))).thenReturn(after);

        UpdateTaskRequest noFieldChanges = new UpdateTaskRequest(null, null, null, null, null, false, false);
        PendingAgentActionService.UpdatePayload payload = new PendingAgentActionService.UpdatePayload(
                11L, AgentTaskView.from(before), PendingAgentActionService.ProjectFingerprint.from(project),
                noFieldChanges, TaskStatus.IN_PROGRESS);
        String payloadJson = mapper.writeValueAsString(payload);
        PendingAgentAction action = new PendingAgentAction("status-only", "6b4a44a8-7731-471b-8d0a-e47740a901aa",
                4L, 7L, 3L, AgentActionType.UPDATE_TASK, payloadJson, "{}", NOW.plusSeconds(60), NOW);
        when(actions.findForUpdate("status-only")).thenReturn(Optional.of(action));

        AgentActionResponse response = service.confirm("status-only", 7L, 4L);

        assertEquals("EXECUTED", response.status());
        assertEquals(TaskStatus.IN_PROGRESS, response.task().status());
        verify(tasks, never()).update(any(), any(), any());
        verify(tasks).status(11L, 4L, new UpdateTaskStatusRequest(TaskStatus.IN_PROGRESS));
    }

    @Test
    void changedTaskSnapshotMakesUpdateStaleWithoutWriting() throws Exception {
        TaskResponse before = new TaskResponse(11L, 22L, "Review logs", null, TaskStatus.TODO,
                TaskPriority.MEDIUM, null, null, null, NOW.minusSeconds(300), NOW.minusSeconds(100));
        TaskResponse changed = new TaskResponse(11L, 22L, "Review logs", "Updated elsewhere", TaskStatus.TODO,
                TaskPriority.MEDIUM, null, null, null, NOW.minusSeconds(300), NOW);
        ProjectResponse project = new ProjectResponse(22L, 7L, "Ops", null, ProjectStatus.ACTIVE,
                null, NOW.minusSeconds(500), NOW.minusSeconds(200));
        WorkspaceMember membership = mock(WorkspaceMember.class);
        when(membership.getId()).thenReturn(3L);
        when(access.requireMembershipForUpdate(7L, 4L)).thenReturn(membership);
        when(projects.lockForAgentAction(22L, 7L, 4L)).thenReturn(project);
        when(tasks.lockForAgentUpdate(11L, 7L, 4L)).thenReturn(changed);

        UpdateTaskRequest update = new UpdateTaskRequest("Review logs safely", null, null, null, null, false, false);
        PendingAgentActionService.UpdatePayload payload = new PendingAgentActionService.UpdatePayload(
                11L, AgentTaskView.from(before), PendingAgentActionService.ProjectFingerprint.from(project),
                update, null);
        PendingAgentAction action = new PendingAgentAction("stale-task", "6b4a44a8-7731-471b-8d0a-e47740a901aa",
                4L, 7L, 3L, AgentActionType.UPDATE_TASK, mapper.writeValueAsString(payload), "{}",
                NOW.plusSeconds(60), NOW);
        when(actions.findForUpdate("stale-task")).thenReturn(Optional.of(action));

        AgentActionResponse response = service.confirm("stale-task", 7L, 4L);

        assertEquals("STALE", response.status());
        assertEquals(AgentActionState.STALE, action.getState());
        verify(actions).saveAndFlush(action);
        verify(tasks, never()).update(any(), any(), any());
        verify(tasks, never()).status(any(), any(), any());
    }

    private PendingAgentAction action(String id, Long userId, Long workspaceId, Instant expiresAt) {
        return new PendingAgentAction(id, "6b4a44a8-7731-471b-8d0a-e47740a901aa",
                userId, workspaceId, 3L, AgentActionType.CREATE_TASK, "{}", "{}", expiresAt, NOW);
    }
}
