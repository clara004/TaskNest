package com.example.tasknest.agent

import com.example.tasknest.data.TaskAgentDataSource
import com.example.tasknest.data.TaskEntity
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.CancellationException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Executes only the explicitly exposed, validated TaskNest operations. */
class TaskAgentTools(private val data: TaskAgentDataSource) {
    suspend fun execute(name: String, args: Map<String, JsonElement>): Map<String, Any?> = try {
        when (name) {
            "list_tasks" -> listTasks(args.requiredString("status"))
            "search_tasks" -> searchTasks(args.requiredString("query"))
            "create_task" -> createTask(args)
            "set_task_completion" -> setTaskCompletion(args)
            "get_task_summary" -> getTaskSummary()
            else -> mapOf("ok" to false, "error" to "Unknown tool: $name")
        }
    } catch (error: IllegalArgumentException) {
        mapOf("ok" to false, "error" to (error.message ?: "Invalid tool arguments"))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        mapOf("ok" to false, "error" to "TaskNest could not complete this operation")
    }

    private suspend fun listTasks(status: String): Map<String, Any?> {
        require(status in setOf("all", "pending", "completed")) { "status must be all, pending, or completed" }
        val tasks = data.getTasksForAgent().filter {
            status == "all" || (status == "completed") == it.isCompleted
        }
        return mapOf("ok" to true, "tasks" to tasks.map { it.asMap() })
    }

    private suspend fun searchTasks(query: String): Map<String, Any?> {
        require(query.isNotBlank() && query.length <= 120) { "query must contain 1–120 characters" }
        val matches = data.getTasksForAgent().filter {
            it.title.contains(query, true) || it.subject.contains(query, true)
        }
        return mapOf("ok" to true, "tasks" to matches.map { it.asMap() }, "count" to matches.size)
    }

    private suspend fun createTask(args: Map<String, JsonElement>): Map<String, Any?> {
        val title = args.requiredString("title").trim()
        val subject = args.requiredString("subject").trim()
        val dueDate = args.requiredString("dueDate")
        val priority = args.requiredString("priority")
        require(title.length in 1..100) { "title must contain 1–100 characters" }
        require(subject.length in 1..80) { "subject must contain 1–80 characters" }
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        try {
            val parsed = dateFormat.parse(dueDate)
            require(parsed != null && dateFormat.format(parsed) == dueDate)
        } catch (_: Exception) {
            throw IllegalArgumentException("dueDate must be a real date in YYYY-MM-DD format")
        }
        require(priority in setOf("Low", "Medium", "High")) { "priority must be Low, Medium, or High" }
        val id = data.createTaskForAgent(TaskEntity(title = title, subject = subject, dueDate = dueDate, priority = priority))
        return mapOf("ok" to true, "createdTask" to TaskEntity(id, title, subject, dueDate, priority).asMap())
    }

    private suspend fun setTaskCompletion(args: Map<String, JsonElement>): Map<String, Any?> {
        val id = args.requiredString("taskId").toLongOrNull()
            ?: throw IllegalArgumentException("taskId must be a valid task ID")
        require(id > 0) { "taskId must be positive" }
        val completed = args.requiredString("completed").toBooleanStrictOrNull()
            ?: throw IllegalArgumentException("completed must be true or false")
        val task = data.getTasksForAgent().firstOrNull { it.id == id }
            ?: return mapOf("ok" to false, "error" to "Task $id was not found")
        data.setTaskCompletionForAgent(id, completed)
        return mapOf("ok" to true, "task" to task.copy(isCompleted = completed).asMap())
    }

    private suspend fun getTaskSummary(): Map<String, Any?> {
        val tasks = data.getTasksForAgent()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        return mapOf(
            "ok" to true,
            "total" to tasks.size,
            "pending" to tasks.count { !it.isCompleted },
            "completed" to tasks.count { it.isCompleted },
            "highPriorityPending" to tasks.count { !it.isCompleted && it.priority == "High" },
            "overdue" to tasks.count {
                !it.isCompleted && runCatching {
                    val due = dateFormat.parse(it.dueDate) ?: return@runCatching false
                    dateFormat.format(due) == it.dueDate && it.dueDate < dateFormat.format(Date())
                }.getOrDefault(false)
            }
        )
    }

    private fun TaskEntity.asMap() = mapOf(
        "id" to id, "title" to title, "subject" to subject, "dueDate" to dueDate,
        "priority" to priority, "isCompleted" to isCompleted
    )

    private fun Map<String, JsonElement>.requiredString(key: String): String {
        val value = this[key]?.jsonPrimitive?.contentOrNull
        require(!value.isNullOrBlank()) { "$key is required" }
        return value
    }
}
