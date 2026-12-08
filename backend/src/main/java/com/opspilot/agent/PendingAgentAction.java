package com.opspilot.agent;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "agent_pending_actions")
public class PendingAgentAction {
    @Id
    @Column(length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "client_request_id", length = 36, nullable = false, updatable = false)
    private String clientRequestId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private Long workspaceId;

    @Column(name = "membership_id", nullable = false, updatable = false)
    private Long membershipId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", length = 24, nullable = false, updatable = false)
    private AgentActionType actionType;

    @Enumerated(EnumType.STRING)
    @Column(length = 24, nullable = false)
    private AgentActionState state;

    @Column(name = "payload_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String payloadJson;

    @Column(name = "preview_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String previewJson;

    @Column(name = "result_json", columnDefinition = "TEXT")
    private String resultJson;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected PendingAgentAction() { }

    public PendingAgentAction(String id, String clientRequestId, Long userId, Long workspaceId,
                              Long membershipId, AgentActionType actionType, String payloadJson,
                              String previewJson, Instant expiresAt, Instant createdAt) {
        this.id = id;
        this.clientRequestId = clientRequestId;
        this.userId = userId;
        this.workspaceId = workspaceId;
        this.membershipId = membershipId;
        this.actionType = actionType;
        this.state = AgentActionState.PENDING;
        this.payloadJson = payloadJson;
        this.previewJson = previewJson;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public void executed(String resultJson, Instant now) {
        this.state = AgentActionState.EXECUTED;
        this.resultJson = resultJson;
        this.consumedAt = now;
    }

    public void cancel(Instant now) {
        this.state = AgentActionState.CANCELLED;
        this.consumedAt = now;
    }

    public void expire(Instant now) {
        this.state = AgentActionState.EXPIRED;
        this.consumedAt = now;
    }

    public void stale(Instant now) {
        this.state = AgentActionState.STALE;
        this.consumedAt = now;
    }

    public String getId() { return id; }
    public String getClientRequestId() { return clientRequestId; }
    public Long getUserId() { return userId; }
    public Long getWorkspaceId() { return workspaceId; }
    public Long getMembershipId() { return membershipId; }
    public AgentActionType getActionType() { return actionType; }
    public AgentActionState getState() { return state; }
    public String getPayloadJson() { return payloadJson; }
    public String getPreviewJson() { return previewJson; }
    public String getResultJson() { return resultJson; }
    public Instant getExpiresAt() { return expiresAt; }
}
