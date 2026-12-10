package com.opspilot.project;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, Long> {
    List<Project> findByWorkspace_IdAndStatusOrderByCreatedAtDesc(Long workspaceId, ProjectStatus status);

    long countByWorkspace_IdAndStatus(Long workspaceId, ProjectStatus status);

    @Query("""
            select project from Project project
            where project.workspace.id = :workspaceId
              and project.status = :status
              and lower(project.name) like lower(concat('%', :query, '%'))
            order by project.createdAt desc
            """)
    List<Project> findAgentCandidates(@Param("workspaceId") Long workspaceId,
                                      @Param("status") ProjectStatus status,
                                      @Param("query") String query,
                                      Pageable pageable);

    @Query("select project from Project project where project.id = :projectId and project.workspace.id = :workspaceId")
    java.util.Optional<Project> findByIdAndWorkspace(@Param("projectId") Long projectId,
                                                     @Param("workspaceId") Long workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select project from Project project where project.id = :projectId and project.workspace.id = :workspaceId")
    Optional<Project> findForUpdateByIdAndWorkspace(@Param("projectId") Long projectId,
                                                    @Param("workspaceId") Long workspaceId);
}
