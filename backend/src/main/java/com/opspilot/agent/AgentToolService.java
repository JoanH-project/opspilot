package com.opspilot.agent;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opspilot.knowledge.KnowledgeQueryRequest;
import com.opspilot.knowledge.WorkspaceKnowledgeService;
import com.opspilot.project.ProjectService;
import com.opspilot.project.ProjectStatus;
import com.opspilot.project.dto.ProjectResponse;
import com.opspilot.task.TaskPriority;
import com.opspilot.task.TaskService;
import com.opspilot.task.TaskStatus;
import com.opspilot.task.dto.CreateTaskRequest;
import com.opspilot.task.dto.TaskResponse;
import com.opspilot.task.dto.UpdateTaskRequest;
import com.opspilot.workspace.WorkspaceAccessService;
import com.opspilot.workspace.WorkspaceService;
import com.opspilot.workspace.dto.WorkspaceMemberResponse;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;

@Service
public class AgentToolService {
    private static final int MAX_PROJECT_CANDIDATES = 8;
    private static final int MAX_MEMBER_CANDIDATES = 20;

    private final WorkspaceAccessService workspaceAccess;
    private final WorkspaceService workspaces;
    private final ProjectService projects;
    private final TaskService tasks;
    private final WorkspaceKnowledgeService knowledge;
    private final PendingAgentActionService pendingActions;
    private final ObjectMapper mapper;
    private final Validator validator;

    public AgentToolService(WorkspaceAccessService workspaceAccess,
                            WorkspaceService workspaces,
                            ProjectService projects,
                            TaskService tasks,
                            WorkspaceKnowledgeService knowledge,
                            PendingAgentActionService pendingActions,
                            ObjectMapper mapper,
                            Validator validator) {
        this.workspaceAccess = workspaceAccess;
        this.workspaces = workspaces;
        this.projects = projects;
        this.tasks = tasks;
        this.knowledge = knowledge;
        this.pendingActions = pendingActions;
        this.mapper = mapper;
        this.validator = validator;
    }

    public AgentToolOutcome execute(String name, Map<String, Object> rawArguments,
                                    Long workspaceId, Long userId, String turnId) {
        workspaceAccess.requireMembership(workspaceId, userId);
        return switch (name) {
            case "search_documents" -> searchDocuments(parse(rawArguments, SearchDocumentsArgs.class), workspaceId, userId);
            case "query_tasks" -> queryTasks(parse(rawArguments, QueryTasksArgs.class), workspaceId, userId);
            case "search_members" -> searchMembers(parse(rawArguments, SearchMembersArgs.class), workspaceId, userId);
            case "create_task" -> createTask(parse(rawArguments, CreateTaskArgs.class), workspaceId, userId, turnId);
            case "update_task" -> updateTask(parse(rawArguments, UpdateTaskArgs.class), workspaceId, userId, turnId);
            default -> throw new AgentInvalidToolException();
        };
    }

    private AgentToolOutcome searchDocuments(SearchDocumentsArgs args, Long workspaceId, Long userId) {
        validate(args);
        var response = knowledge.search(workspaceId, userId,
                new KnowledgeQueryRequest(args.query().trim(), args.limit() == null ? 5 : args.limit()));
        List<Map<String, Object>> results = response.results().stream().map(reference -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("documentId", reference.documentId());
            item.put("title", reference.title());
            item.put("excerpt", bounded(reference.excerpt(), 700));
            item.put("href", reference.href());
            item.put("revision", reference.revision());
            return item;
        }).toList();
        return AgentToolOutcome.result(Map.of("results", results),
                results.isEmpty() ? "No current matching documents" : "Found " + results.size() + " current document passage(s)");
    }

    private AgentToolOutcome queryTasks(QueryTasksArgs args, Long workspaceId, Long userId) {
        validate(args);
        if (args.projectId() != null && notBlank(args.projectName())) throw new AgentInvalidToolException();
        if (args.priority() == TaskPriority.URGENT) throw new AgentInvalidToolException();

        Long projectId = args.projectId();
        if (projectId != null) {
            ProjectResponse project = projects.getForWorkspace(projectId, workspaceId, userId);
            if (project.status() != ProjectStatus.ACTIVE) {
                return projectClarification(workspaceId, userId, "This project is archived. Choose an active project.", "projectId", "projectName");
            }
        } else if (notBlank(args.projectName())) {
            Resolution<ProjectResponse> project = resolveProject(null, args.projectName(), workspaceId, userId);
            if (project.clarification() != null) return AgentToolOutcome.clarification(project.clarification());
            projectId = project.value().id();
        }

        int limit = args.limit() == null ? 20 : args.limit();
        TaskService.AgentTaskSearch search = tasks.searchWorkspace(workspaceId, userId, projectId,
                args.status(), args.priority(), args.assigneeId(), args.query(), limit);
        List<Map<String, Object>> rows = search.tasks().stream().map(result -> taskData(
                AgentTaskView.from(result.task()), result.projectName(), workspaceId)).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tasks", rows);
        result.put("truncated", search.truncated());
        return AgentToolOutcome.result(result, rows.isEmpty()
                ? "No matching tasks" : "Found " + rows.size() + " task(s)" + (search.truncated() ? "; more results are available" : ""));
    }

    private AgentToolOutcome searchMembers(SearchMembersArgs args, Long workspaceId, Long userId) {
        validate(args);
        int limit = args.limit() == null ? 10 : args.limit();
        WorkspaceService.AgentMemberSearch search = workspaces.searchAgentMembers(
                workspaceId, userId, args.query(), limit);
        List<Map<String, Object>> members = search.members().stream().map(AgentToolService::memberData).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("members", members);
        result.put("truncated", search.truncated());
        return AgentToolOutcome.result(result, members.isEmpty()
                ? "No matching workspace members" : "Found " + members.size() + " workspace member(s)");
    }

    private AgentToolOutcome createTask(CreateTaskArgs args, Long workspaceId, Long userId, String turnId) {
        validate(args);
        boolean hasProjectId = args.projectId() != null;
        boolean hasProjectName = notBlank(args.projectName());
        if (!hasProjectId && !hasProjectName) {
            return AgentToolOutcome.clarification(projectClarificationValue(workspaceId, userId,
                    "Which active project should receive this task?", "projectId", ""));
        }
        if (hasProjectId && hasProjectName || args.assigneeId() != null && notBlank(args.assigneeName())) {
            throw new AgentInvalidToolException();
        }

        Resolution<ProjectResponse> resolvedProject = resolveProject(args.projectId(), args.projectName(), workspaceId, userId);
        if (resolvedProject.clarification() != null) return AgentToolOutcome.clarification(resolvedProject.clarification());
        ProjectResponse project = resolvedProject.value();
        if (project.status() != ProjectStatus.ACTIVE) {
            return projectClarification(workspaceId, userId,
                    "Archived projects cannot receive tasks. Choose an active project.", "projectId", "projectName");
        }

        Resolution<WorkspaceMemberResponse> assignee = resolveAssignee(
                args.assigneeId(), args.assigneeName(), workspaceId, userId);
        if (assignee.clarification() != null) return AgentToolOutcome.clarification(assignee.clarification());
        Long assigneeId = assignee.value() == null ? null : assignee.value().user().id();

        TaskPriority priority = parsePriority(args.priority());
        CreateTaskRequest request = new CreateTaskRequest(args.title().trim(), normalize(args.description()),
                priority == null ? TaskPriority.MEDIUM : priority, assigneeId, args.dueDate());
        validateBean(request);
        var membership = workspaceAccess.requireMembership(workspaceId, userId);
        PendingAgentActionService.CreatePayload payload = new PendingAgentActionService.CreatePayload(
                project.id(), PendingAgentActionService.ProjectFingerprint.from(project), request);
        Map<String, AgentFieldChange> changes = new LinkedHashMap<>();
        changes.put("title", new AgentFieldChange(null, request.title()));
        changes.put("priority", new AgentFieldChange(null, request.priority().name()));
        changes.put("assignee", new AgentFieldChange(null, assignee.value() == null ? "Unassigned" : assignee.value().user().name()));
        changes.put("dueDate", new AgentFieldChange(null, request.dueDate()));
        AgentActionPreview preview = pendingActions.createPending(turnId, userId, workspaceId, membership,
                AgentActionType.CREATE_TASK, payload, "Create task in " + project.name(), project.name(),
                project.id(), null, request.title(), changes);
        return AgentToolOutcome.pending(preview);
    }

    private AgentToolOutcome updateTask(UpdateTaskArgs args, Long workspaceId, Long userId, String turnId) {
        validate(args);
        if (args.title() != null && args.title().isBlank()) throw new AgentInvalidToolException();
        if (args.priority() != null && parsePriority(args.priority()) == null) throw new AgentInvalidToolException();
        if ((args.assigneeId() != null && notBlank(args.assigneeName()))
                || (args.clearAssignee() && (args.assigneeId() != null || notBlank(args.assigneeName())))
                || (args.clearDueDate() && args.dueDate() != null)) {
            throw new AgentInvalidToolException();
        }
        if (args.title() == null && args.description() == null && args.priority() == null
                && args.status() == null && args.assigneeId() == null && !args.clearAssignee()
                && args.dueDate() == null && !args.clearDueDate() && !notBlank(args.assigneeName())) {
            throw new AgentInvalidToolException();
        }

        TaskStatus status = parseStatus(args.status());
        TaskResponse current = tasks.getForWorkspace(args.taskId(), workspaceId, userId);
        ProjectResponse project = projects.getForWorkspace(current.projectId(), workspaceId, userId);
        if (project.status() != ProjectStatus.ACTIVE) {
            return AgentToolOutcome.result(Map.of("status", "REJECTED", "reason", "ARCHIVED_PROJECT"),
                    "Tasks in archived projects cannot be changed");
        }
        Resolution<WorkspaceMemberResponse> assignee = resolveAssignee(
                args.assigneeId(), args.assigneeName(), workspaceId, userId);
        if (assignee.clarification() != null) return AgentToolOutcome.clarification(assignee.clarification());
        Long assigneeId = args.assigneeName() == null ? args.assigneeId()
                : assignee.value() == null ? null : assignee.value().user().id();
        TaskPriority priority = args.priority() == null ? null : parsePriority(args.priority());
        UpdateTaskRequest update = new UpdateTaskRequest(args.title(), normalize(args.description()), priority,
                assigneeId, args.dueDate(), args.clearAssignee(), args.clearDueDate());
        validateBean(update);
        AgentTaskView before = AgentTaskView.from(current);
        Map<String, AgentFieldChange> changes = updateDiff(before, update, status,
                assignee.value() == null ? null : assignee.value().user().name());
        if (changes.isEmpty()) {
            return AgentToolOutcome.result(Map.of("status", "UNCHANGED", "taskId", current.id()), "Task already has those values");
        }

        var membership = workspaceAccess.requireMembership(workspaceId, userId);
        PendingAgentActionService.UpdatePayload payload = new PendingAgentActionService.UpdatePayload(
                current.id(), before, PendingAgentActionService.ProjectFingerprint.from(project), update, status);
        AgentActionPreview preview = pendingActions.createPending(turnId, userId, workspaceId, membership,
                AgentActionType.UPDATE_TASK, payload, "Update task " + current.id(), project.name(),
                project.id(), current.id(), current.title(), changes);
        return AgentToolOutcome.pending(preview);
    }

    private Resolution<ProjectResponse> resolveProject(Long projectId, String projectName,
                                                       Long workspaceId, Long userId) {
        if (projectId != null) {
            try {
                return Resolution.value(projects.getForWorkspace(projectId, workspaceId, userId));
            } catch (com.opspilot.project.ProjectNotFoundException exception) {
                return new Resolution<>(null, projectClarificationValue(workspaceId, userId,
                        "I couldn't match that project to an active project in this workspace.", "projectId", "projectName"));
            }
        }
        List<ProjectResponse> candidates = projects.findAgentCandidates(
                workspaceId, userId, projectName, MAX_PROJECT_CANDIDATES);
        List<ProjectResponse> exact = candidates.stream()
                .filter(project -> project.name().equalsIgnoreCase(projectName.trim())).toList();
        if (exact.size() == 1) return Resolution.value(exact.get(0));
        List<ProjectResponse> choices = exact.isEmpty() ? candidates : exact;
        return new Resolution<>(null, new AgentClarification("projectId",
                choices.isEmpty() ? "Which active project should receive this task?" : "Which project did you mean?",
                choices.stream().map(project -> new AgentClarification.Candidate(
                        project.id(), project.name(), "Active project")).toList()));
    }

    private Resolution<WorkspaceMemberResponse> resolveAssignee(Long memberId, String memberName,
                                                                Long workspaceId, Long userId) {
        if (memberId == null && !notBlank(memberName)) return Resolution.value(null);
        if (memberId != null) {
            WorkspaceMemberResponse member = workspaces.findAgentMember(workspaceId, userId, memberId);
            if (member != null) return Resolution.value(member);
            WorkspaceService.AgentMemberSearch candidates = workspaces.searchAgentMembers(
                    workspaceId, userId, "", MAX_MEMBER_CANDIDATES);
            return new Resolution<>(null, new AgentClarification("assigneeId",
                    "Choose a member of this workspace to assign the task to.", candidates.members().stream()
                    .map(candidate -> new AgentClarification.Candidate(candidate.user().id(),
                            candidate.user().name(), candidate.role().name())).toList()));
        }
        WorkspaceService.AgentMemberSearch search = workspaces.searchAgentMembers(
                workspaceId, userId, memberName, MAX_MEMBER_CANDIDATES);
        List<WorkspaceMemberResponse> exact = search.members().stream()
                .filter(member -> member.user().name().equalsIgnoreCase(memberName.trim())).toList();
        if (exact.size() == 1 && !search.truncated()) return Resolution.value(exact.get(0));
        List<WorkspaceMemberResponse> choices = exact.isEmpty() ? search.members() : exact;
        return new Resolution<>(null, new AgentClarification("assigneeId",
                choices.isEmpty() ? "Which workspace member should I assign this task to?" : "Which member did you mean?",
                choices.stream().map(member -> new AgentClarification.Candidate(
                        member.user().id(), member.user().name(), member.role().name())).toList()));
    }

    private AgentToolOutcome projectClarification(Long workspaceId, Long userId, String question,
                                                  String field, String query) {
        return AgentToolOutcome.clarification(projectClarificationValue(workspaceId, userId, question, field, query));
    }

    private AgentClarification projectClarificationValue(Long workspaceId, Long userId, String question,
                                                         String field, String query) {
        List<ProjectResponse> choices = projects.findAgentCandidates(
                workspaceId, userId, query == null ? "" : query, MAX_PROJECT_CANDIDATES);
        return new AgentClarification(field, question, choices.stream()
                .map(project -> new AgentClarification.Candidate(project.id(), project.name(), "Active project"))
                .toList());
    }

    private static Map<String, Object> taskData(AgentTaskView task, String projectName, Long workspaceId) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", task.id());
        item.put("projectId", task.projectId());
        item.put("projectName", projectName);
        item.put("title", task.title());
        item.put("status", task.status().name());
        item.put("priority", task.priority().name());
        item.put("assignee", task.assigneeName());
        item.put("dueDate", task.dueDate());
        item.put("href", "/app/" + workspaceId + "/projects/" + task.projectId() + "#task-" + task.id());
        return item;
    }

    private static Map<String, Object> memberData(WorkspaceMemberResponse member) {
        return Map.of("id", member.user().id(), "name", member.user().name(), "role", member.role().name());
    }

    private static Map<String, AgentFieldChange> updateDiff(AgentTaskView before, UpdateTaskRequest update,
                                                             TaskStatus status, String assigneeName) {
        Map<String, AgentFieldChange> changes = new LinkedHashMap<>();
        if (update.title() != null && !before.title().equals(update.title().trim())) {
            changes.put("title", new AgentFieldChange(before.title(), update.title().trim()));
        }
        if (update.description() != null && !java.util.Objects.equals(before.description(), update.description())) {
            changes.put("description", new AgentFieldChange(before.description(), update.description()));
        }
        if (update.priority() != null && before.priority() != update.priority()) {
            changes.put("priority", new AgentFieldChange(before.priority().name(), update.priority().name()));
        }
        if (status != null && before.status() != status) {
            changes.put("status", new AgentFieldChange(before.status().name(), status.name()));
        }
        if (update.clearAssignee() && before.assigneeId() != null) {
            changes.put("assignee", new AgentFieldChange(before.assigneeName(), "Unassigned"));
        } else if (update.assigneeId() != null && !update.assigneeId().equals(before.assigneeId())) {
            changes.put("assignee", new AgentFieldChange(before.assigneeName(), assigneeName));
        }
        if (update.clearDueDate() && before.dueDate() != null) {
            changes.put("dueDate", new AgentFieldChange(before.dueDate(), null));
        } else if (update.dueDate() != null && !update.dueDate().equals(before.dueDate())) {
            changes.put("dueDate", new AgentFieldChange(before.dueDate(), update.dueDate()));
        }
        return changes;
    }

    private <T> T parse(Map<String, Object> arguments, Class<T> type) {
        if (arguments == null) throw new AgentInvalidToolException();
        try {
            T value = mapper.readerFor(type).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(mapper.writeValueAsBytes(arguments));
            validate(value);
            return value;
        } catch (AgentInvalidToolException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new AgentInvalidToolException();
        }
    }

    private void validate(Object value) {
        if (!validator.validate(value).isEmpty()) throw new AgentInvalidToolException();
    }

    private void validateBean(Object value) {
        if (!validator.validate(value).isEmpty()) throw new AgentInvalidToolException();
    }

    private static TaskPriority parsePriority(String value) {
        if (value == null) return null;
        return switch (value.toUpperCase(Locale.ROOT)) {
            case "LOW" -> TaskPriority.LOW;
            case "MEDIUM" -> TaskPriority.MEDIUM;
            case "HIGH" -> TaskPriority.HIGH;
            default -> throw new AgentInvalidToolException();
        };
    }

    private static TaskStatus parseStatus(String value) {
        if (value == null) return null;
        try {
            return TaskStatus.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentInvalidToolException();
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String normalize(String value) {
        return value == null ? null : value.trim();
    }

    private static String bounded(String value, int limit) {
        if (value == null) return "";
        String normalized = value.strip();
        return normalized.length() <= limit ? normalized : normalized.substring(0, limit);
    }

    private record Resolution<T>(T value, AgentClarification clarification) {
        private static <T> Resolution<T> value(T value) { return new Resolution<>(value, null); }
    }

    public record SearchDocumentsArgs(@NotBlank @Size(max = 2000) String query,
                                      @Min(1) @Max(5) Integer limit) { }
    public record QueryTasksArgs(@Min(1) Long projectId, @Size(max = 150) String projectName,
                                 TaskStatus status, TaskPriority priority, @Min(1) Long assigneeId,
                                 @Size(max = 120) String query, @Min(1) @Max(25) Integer limit) { }
    public record SearchMembersArgs(@NotBlank @Size(max = 100) String query,
                                    @Min(1) @Max(20) Integer limit) { }
    public record CreateTaskArgs(@Min(1) Long projectId, @Size(max = 150) String projectName,
                                 @NotBlank @Size(max = 200) String title,
                                 @Size(max = 5000) String description, String priority,
                                 @Min(1) Long assigneeId, @Size(max = 100) String assigneeName,
                                 LocalDate dueDate) { }
    public record UpdateTaskArgs(@NotNull @Min(1) Long taskId, @Size(max = 200) String title,
                                 @Size(max = 5000) String description, String status, String priority,
                                 @Min(1) Long assigneeId, @Size(max = 100) String assigneeName,
                                 LocalDate dueDate, boolean clearAssignee, boolean clearDueDate) { }
}
