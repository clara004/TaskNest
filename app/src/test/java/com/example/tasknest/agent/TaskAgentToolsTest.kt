package com.example.tasknest.agent

import com.example.tasknest.data.TaskAgentDataSource
import com.example.tasknest.data.TaskEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskAgentToolsTest {
    private val data = InMemoryTasks()
    private val tools = TaskAgentTools(data)

    @Test
    fun createAndListUsesTaskDataSource() = runBlocking {
        val created = tools.execute("create_task", args(
            "title" to "Read chapter 4", "subject" to "Biology", "dueDate" to "2027-01-16", "priority" to "High"
        ))
        assertEquals(true, created["ok"])
        assertEquals(1L, (created["createdTask"] as Map<*, *>)["id"])

        val pending = tools.execute("list_tasks", args("status" to "pending"))
        assertEquals(1, (pending["tasks"] as List<*>).size)
    }

    @Test
    fun sequentialSearchThenCompleteSupportsMultiStepTaskWorkflow() = runBlocking {
        val id = data.createTaskForAgent(TaskEntity(title = "Calculus problem set", subject = "Calculus", dueDate = "2027-01-20", priority = "Medium"))
        val search = tools.execute("search_tasks", args("query" to "calculus"))
        val match = (search["tasks"] as List<*>).single() as Map<*, *>
        val update = tools.execute("set_task_completion", args("taskId" to match["id"].toString(), "completed" to "true"))

        assertEquals(id, match["id"])
        assertEquals(true, update["ok"])
        assertTrue(data.tasks.single().isCompleted)
    }

    @Test
    fun invalidCreateArgumentsAreRejectedWithoutWriting() = runBlocking {
        val result = tools.execute("create_task", args(
            "title" to "", "subject" to "Math", "dueDate" to "2027-02-30", "priority" to "Urgent"
        ))
        assertEquals(false, result["ok"])
        assertTrue(data.tasks.isEmpty())
    }

    @Test
    fun missingTaskAndUnknownToolFailSafely() = runBlocking {
        val missing = tools.execute("set_task_completion", args("taskId" to "99", "completed" to "true"))
        val unknown = tools.execute("delete_everything", emptyMap())
        assertEquals(false, missing["ok"])
        assertEquals(false, unknown["ok"])
        assertFalse(data.tasks.isNotEmpty())
    }

    private fun args(vararg entries: Pair<String, String>) = buildJsonObject {
        entries.forEach { (key, value) -> put(key, value) }
    }.toMap()

    private class InMemoryTasks : TaskAgentDataSource {
        val tasks = mutableListOf<TaskEntity>()
        override suspend fun getTasksForAgent() = tasks.toList()
        override suspend fun createTaskForAgent(task: TaskEntity): Long {
            val id = (tasks.maxOfOrNull { it.id } ?: 0L) + 1L
            tasks.add(task.copy(id = id))
            return id
        }
        override suspend fun setTaskCompletionForAgent(taskId: Long, completed: Boolean) {
            val index = tasks.indexOfFirst { it.id == taskId }
            if (index >= 0) tasks[index] = tasks[index].copy(isCompleted = completed)
        }
    }
}
