package com.opspilot.agent;

public class AgentAiUnavailableException extends RuntimeException {
    public AgentAiUnavailableException() {
        super("The local agent model is temporarily unavailable");
    }
}
