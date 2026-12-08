package com.opspilot.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opspilot.knowledge.WorkspaceKnowledgeService;
import com.opspilot.project.ProjectNotFoundException;
import com.opspilot.project.ProjectService;
import com.opspilot.task.TaskService;
import com.opspilot.workspace.WorkspaceAccessService;
import com.opspilot.workspace.WorkspaceService;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

class AgentToolServiceTest {
    private final WorkspaceAccessService access = mock(WorkspaceAccessService.class);
    private final WorkspaceService workspaces = mock(WorkspaceService.class);
    private final ProjectService projects = mock(ProjectService.class);
    private final TaskService tasks = mock(TaskService.class);
    private final WorkspaceKnowledgeService knowledge = mock(WorkspaceKnowledgeService.class);
    private final PendingAgentActionService pending = mock(PendingAgentActionService.class);
    private final AgentToolService service = new AgentToolService(access, workspaces, projects, tasks,
            knowledge, pending, new ObjectMapper().findAndRegisterModules(), mock(Validator.class));

    @Test
    void rejectsUnknownToolsAndUnknownArgumentsBeforeCallingBusinessServices() {
        assertThrows(AgentInvalidToolException.class,
                () -> service.execute("run_sql", Map.of("query", "select *"), 7L, 9L, "turn"));
        assertThrows(AgentInvalidToolException.class,
                () -> service.execute("search_documents", Map.of("query", "runbook", "workspaceId", 99),
                        7L, 9L, "turn"));

        verify(access, times(2)).requireMembership(7L, 9L);
        verify(knowledge, never()).search(any(), any(), any());
        verify(tasks, never()).searchWorkspace(any(), any(), any(), any(), any(), any(), any(), anyInt());
        verify(pending, never()).createPending(any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any());
    }

    @Test
    void projectIdOutsideWorkspaceCannotReachTaskSearch() {
        when(projects.getForWorkspace(88L, 7L, 9L)).thenThrow(new ProjectNotFoundException());

        assertThrows(ProjectNotFoundException.class,
                () -> service.execute("query_tasks", Map.of("projectId", 88), 7L, 9L, "turn"));

        verify(tasks, never()).searchWorkspace(any(), any(), any(), any(), any(), any(), any(), anyInt());
    }

    @Test
    void createWithoutProjectReturnsChoicesWithoutCreatingPendingAction() {
        when(projects.findAgentCandidates(7L, 9L, "", 8)).thenReturn(List.of());

        AgentToolOutcome outcome = service.execute("create_task", Map.of("title", "Fix login"),
                7L, 9L, "turn");

        assertEquals("Which active project should receive this task?", outcome.clarification().question());
        assertEquals(List.of(), outcome.clarification().candidates());
        verify(pending, never()).createPending(any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any());
    }
}
