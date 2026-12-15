package com.opspilot.agent;

import java.util.List;

public record AgentClarification(String field, String question, List<Candidate> candidates) {
    public record Candidate(Long id, String label, String detail) { }
}
