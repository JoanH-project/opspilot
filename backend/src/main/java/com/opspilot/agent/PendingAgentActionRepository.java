package com.opspilot.agent;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PendingAgentActionRepository extends JpaRepository<PendingAgentAction, String> {
    Optional<PendingAgentAction> findByWorkspaceIdAndUserIdAndClientRequestId(
            Long workspaceId, Long userId, String clientRequestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select action from PendingAgentAction action where action.workspaceId = :workspaceId "
            + "and action.userId = :userId and action.clientRequestId = :clientRequestId")
    Optional<PendingAgentAction> findTurnForUpdate(@Param("workspaceId") Long workspaceId,
                                                   @Param("userId") Long userId,
                                                   @Param("clientRequestId") String clientRequestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select action from PendingAgentAction action where action.id = :id")
    Optional<PendingAgentAction> findForUpdate(@Param("id") String id);
}
