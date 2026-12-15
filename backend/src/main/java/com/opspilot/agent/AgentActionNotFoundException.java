package com.opspilot.agent;

public class AgentActionNotFoundException extends RuntimeException {
    public AgentActionNotFoundException() {
        super("Pending agent action not found");
    }
}
