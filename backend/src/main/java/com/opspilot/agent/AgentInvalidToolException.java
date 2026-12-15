package com.opspilot.agent;

public class AgentInvalidToolException extends RuntimeException {
    public AgentInvalidToolException() {
        super("The agent returned an unsupported or invalid tool call");
    }
}
