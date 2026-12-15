package com.opspilot.agent;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AgentChatRequest(
        @NotBlank @Pattern(regexp = "[0-9a-fA-F-]{36}") String turnId,
        @NotNull @Size(max = 16) List<@Valid AgentHistoryMessage> history,
        @NotBlank @Size(max = 4000) String message) {
}
