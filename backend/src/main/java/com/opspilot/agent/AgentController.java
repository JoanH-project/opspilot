package com.opspilot.agent;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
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

    public AgentController(AgentService agent, PendingAgentActionService actions) {
        this.agent = agent;
        this.actions = actions;
    }

    @PostMapping("/chat")
    public AgentChatResponse chat(Authentication authentication,
                                  @PathVariable Long workspaceId,
                                  @Valid @RequestBody AgentChatRequest request) {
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
}
