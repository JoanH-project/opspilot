package com.opspilot.agent;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AgentHistoryMessage(
        @NotNull AgentRole role,
        @NotBlank @Size(max = 4000) String content) {
}
