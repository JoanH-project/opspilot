package com.opspilot.agent;

import jakarta.validation.Valid;
import com.opspilot.workspace.WorkspaceAccessService;
import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/agent")
public class AgentController {
    private final AgentService agent;
    private final PendingAgentActionService actions;
    private final WorkspaceAccessService workspaceAccess;
    private final boolean enabled;

    public AgentController(AgentService agent, PendingAgentActionService actions,
                           WorkspaceAccessService workspaceAccess,
                           @Value("${app.agent.enabled:false}") boolean enabled) {
        this.agent = agent;
        this.actions = actions;
        this.workspaceAccess = workspaceAccess;
        this.enabled = enabled;
    }

    @GetMapping("/status")
    public AgentAvailabilityResponse status(Authentication authentication,
                                           @PathVariable Long workspaceId) {
        workspaceAccess.requireMembership(workspaceId, userId(authentication));
        return new AgentAvailabilityResponse(enabled);
    }

    @PostMapping("/chat")
    public AgentChatResponse chat(Authentication authentication,
                                  @PathVariable Long workspaceId,
                                  @Valid @RequestBody AgentChatRequest request) {
        requireEnabled(workspaceId, userId(authentication));
        return agent.chat(workspaceId, userId(authentication), request);
    }

    @PostMapping("/actions/{actionId}/confirm")
    public AgentActionResponse confirm(Authentication authentication,
                                       @PathVariable String actionId,
                                       @PathVariable Long workspaceId) {
        return actions.confirm(actionId, workspaceId, userId(authentication));
    }

    @PostMapping("/actions/{actionId}/cancel")
    public AgentActionResponse cancel(Authentication authentication,
                                      @PathVariable String actionId,
                                      @PathVariable Long workspaceId) {
        return actions.cancel(actionId, workspaceId, userId(authentication));
    }

    private static Long userId(Authentication authentication) {
        return (Long) authentication.getPrincipal();
    }

    private void requireEnabled(Long workspaceId, Long userId) {
        if (enabled) return;
        workspaceAccess.requireMembership(workspaceId, userId);
        throw new AgentDisabledException();
    }
}
