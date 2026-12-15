package com.opspilot.task;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TaskRepository extends JpaRepository<Task, Long> {
    List<Task> findByProject_IdOrderByCreatedAtDesc(Long projectId);

    @Query("select task from Task task where task.id = :taskId and task.project.workspace.id = :workspaceId")
    Optional<Task> findByIdAndWorkspace(@Param("taskId") Long taskId,
                                        @Param("workspaceId") Long workspaceId);

    @Query("""
            select task from Task task join task.project project
            where project.workspace.id = :workspaceId
              and project.status = :projectStatus
              and (:projectId is null or project.id = :projectId)
              and (:status is null or task.status = :status)
              and (:priority is null or task.priority = :priority)
              and (:assigneeId is null or task.assignee.id = :assigneeId)
              and (:query is null or lower(task.title) like lower(concat('%', :query, '%')))
              and (:dueDateFrom is null or task.dueDate >= :dueDateFrom)
              and (:dueDateTo is null or task.dueDate <= :dueDateTo)
            order by task.createdAt desc
            """)
    List<Task> searchWorkspace(@Param("workspaceId") Long workspaceId,
                               @Param("projectStatus") com.opspilot.project.ProjectStatus projectStatus,
                               @Param("projectId") Long projectId,
                               @Param("status") TaskStatus status,
                               @Param("priority") TaskPriority priority,
                               @Param("assigneeId") Long assigneeId,
                               @Param("query") String query,
                               @Param("dueDateFrom") LocalDate dueDateFrom,
                               @Param("dueDateTo") LocalDate dueDateTo,
                               Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select task from Task task where task.id = :taskId and task.project.workspace.id = :workspaceId")
    Optional<Task> findForUpdateByIdAndWorkspace(@Param("taskId") Long taskId,
                                                 @Param("workspaceId") Long workspaceId);

    @Query("select count(task) from Task task where task.project.workspace.id = :workspaceId")
    long countForWorkspace(@Param("workspaceId") Long workspaceId);

    @Query("""
            select count(task) from Task task
            where task.project.workspace.id = :workspaceId and task.status = :status
            """)
    long countForWorkspaceByStatus(@Param("workspaceId") Long workspaceId,
                                   @Param("status") TaskStatus status);

    @Query("""
            select count(task) from Task task
            where task.project.workspace.id = :workspaceId
              and task.dueDate < :today
              and task.status <> com.opspilot.task.TaskStatus.DONE
            """)
    long countOverdueForWorkspace(@Param("workspaceId") Long workspaceId,
                                  @Param("today") LocalDate today);
}
