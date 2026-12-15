package com.opspilot.agent;

import java.time.Instant;
import java.time.LocalDate;

import com.opspilot.task.TaskPriority;
import com.opspilot.task.TaskStatus;
import com.opspilot.task.dto.TaskResponse;

public record AgentTaskView(
        Long id,
        Long projectId,
        String title,
        String description,
        TaskStatus status,
        TaskPriority priority,
        Long assigneeId,
        String assigneeName,
        LocalDate dueDate,
        Instant updatedAt) {

    public static AgentTaskView from(TaskResponse task) {
        return new AgentTaskView(task.id(), task.projectId(), task.title(), task.description(),
                task.status(), task.priority(), task.assignee() == null ? null : task.assignee().id(),
                task.assignee() == null ? null : task.assignee().name(), task.dueDate(), task.updatedAt());
    }
}
