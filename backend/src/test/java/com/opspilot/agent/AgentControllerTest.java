package com.opspilot.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;

import java.util.List;
import java.util.UUID;

import com.opspilot.workspace.WorkspaceAccessService;
import com.opspilot.workspace.WorkspaceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

class AgentControllerTest {
    private final AgentService agent = mock(AgentService.class);
    private final PendingAgentActionService actions = mock(PendingAgentActionService.class);
    private final WorkspaceAccessService access = mock(WorkspaceAccessService.class);
    private final Authentication authentication = new UsernamePasswordAuthenticationToken(9L, "test");

    @Test
    void disabledStatusRequiresWorkspaceMembershipAndChatDoesNotReachModel() {
        AgentController controller = new AgentController(agent, actions, access, false);

        assertEquals(new AgentAvailabilityResponse(false), controller.status(authentication, 7L));
        assertThrows(AgentDisabledException.class, () -> controller.chat(authentication, 7L,
                new AgentChatRequest(UUID.randomUUID().toString(), List.of(), "check tasks")));

        verify(access, org.mockito.Mockito.times(2)).requireMembership(7L, 9L);
        verify(agent, never()).chat(anyLong(), anyLong(), any());
    }

    @Test
    void disabledStatusDoesNotRevealAvailabilityOutsideWorkspaceMembership() {
        AgentController controller = new AgentController(agent, actions, access, false);
        org.mockito.Mockito.doThrow(new WorkspaceNotFoundException())
                .when(access).requireMembership(7L, 9L);

        assertThrows(WorkspaceNotFoundException.class, () -> controller.status(authentication, 7L));
        assertThrows(WorkspaceNotFoundException.class, () -> controller.chat(authentication, 7L,
                new AgentChatRequest(UUID.randomUUID().toString(), List.of(), "check tasks")));
        verify(agent, never()).chat(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any());
    }
}
