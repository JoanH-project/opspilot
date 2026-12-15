package com.opspilot.workspace;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkspaceMemberRepository extends JpaRepository<WorkspaceMember, Long> {
    Optional<WorkspaceMember> findByWorkspace_IdAndUser_Id(Long workspaceId, Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select member from WorkspaceMember member where member.workspace.id = :workspaceId and member.user.id = :userId")
    Optional<WorkspaceMember> findForUpdateByWorkspaceIdAndUserId(
            @Param("workspaceId") Long workspaceId, @Param("userId") Long userId);
    List<WorkspaceMember> findByUser_IdOrderByWorkspace_CreatedAtDesc(Long userId);
    List<WorkspaceMember> findByWorkspace_IdOrderByJoinedAtAsc(Long workspaceId);

    @Query("""
            select member from WorkspaceMember member
            where member.workspace.id = :workspaceId
              and lower(member.user.name) like lower(concat('%', :query, '%'))
            order by member.joinedAt asc
            """)
    List<WorkspaceMember> searchAgentMembers(@Param("workspaceId") Long workspaceId,
                                             @Param("query") String query,
                                             Pageable pageable);
}
