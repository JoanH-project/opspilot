package com.opspilot.agent;

public class AgentDisabledException extends RuntimeException {
    public AgentDisabledException() {
        super("The Agent is disabled by deployment configuration");
    }
}
