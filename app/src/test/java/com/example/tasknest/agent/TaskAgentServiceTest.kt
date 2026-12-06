package com.example.tasknest.agent

import com.example.tasknest.data.TaskAgentDataSource
import com.example.tasknest.data.TaskEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancelAndJoin
import java.net.UnknownHostException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskAgentServiceTest {
    @Test
    fun listTasksToolResultIsReturnedToSameModelSessionForReadableAnswer() = runBlocking {
        val data = MemoryData().apply {
            tasks.add(TaskEntity(id = 12, title = "Physics lab report", subject = "Physics", dueDate = "2027-02-03", priority = "Medium"))
        }
        val model = QueuedModel(mutableListOf(
            AgentModelResponse(null, listOf(call("list_tasks", "status" to "all"))),
            AgentModelResponse("You have one task: Physics lab report for Physics, due 2027-02-03.", emptyList())
        ))
        val service = TaskAgentService(TaskAgentTools(data)) { model }

        val answer = service.sendMessage("Show me my current tasks")

        assertEquals("You have one task: Physics lab report for Physics, due 2027-02-03.", answer)
        assertEquals(1, model.toolRounds)
        assertEquals("list_tasks", model.receivedResults.single().single().call.name)
        assertEquals(true, model.receivedResults.single().single().response["ok"])
        val task = (model.receivedResults.single().single().response["tasks"] as List<*>).single() as Map<*, *>
        assertEquals("Physics lab report", task["title"])
        assertEquals("Physics", task["subject"])
    }

    @Test
    fun modelToolCallsAreExecutedAcrossRoundsBeforeFinalAnswer() = runBlocking {
        val data = MemoryData().apply {
            tasks.add(TaskEntity(id = 7, title = "Calculus problem set", subject = "Calculus", dueDate = "2027-01-20", priority = "High"))
        }
        val model = QueuedModel(mutableListOf(
            AgentModelResponse(null, listOf(call("search_tasks", "query" to "calculus"))),
            AgentModelResponse(null, listOf(call("set_task_completion", "taskId" to "7", "completed" to "true"))),
            AgentModelResponse("Marked Calculus problem set complete.", emptyList())
        ))
        val service = TaskAgentService(TaskAgentTools(data)) { model }

        val answer = service.sendMessage("Find my calculus assignment and mark it complete")

        assertEquals("Marked Calculus problem set complete.", answer)
        assertTrue(data.tasks.single().isCompleted)
        assertEquals(2, model.toolRounds)
        assertEquals("search_tasks", model.receivedResults[0].single().call.name)
        assertEquals("set_task_completion", model.receivedResults[1].single().call.name)
    }

    @Test
    fun modelErrorsFromInvalidToolArgumentsAreReturnedForRecovery() = runBlocking {
        val model = QueuedModel(mutableListOf(
            AgentModelResponse(null, listOf(call("create_task", "title" to "Task"))),
            AgentModelResponse("I need the subject, due date, and priority before I can add it.", emptyList())
        ))
        val service = TaskAgentService(TaskAgentTools(MemoryData())) { model }

        assertEquals("I need the subject, due date, and priority before I can add it.", service.sendMessage("Add a task"))
        assertEquals(false, model.receivedResults.single().single().response["ok"])
    }

    @Test
    fun timeoutCoversToolExecutionAndReturnsSpecificTimeoutFailure() = runBlocking {
        val model = QueuedModel(mutableListOf(
            AgentModelResponse(null, listOf(call("get_task_summary")))
        ))
        val service = TaskAgentService(TaskAgentTools(SlowData()), requestTimeoutMillis = 20) { model }

        val failure = runCatching { service.sendMessage("Summarize my tasks") }.exceptionOrNull()

        assertTrue(failure is AgentRequestTimeoutException)
        assertTrue(model.wasReset)
    }

    @Test
    fun callerCancellationIsPropagatedInsteadOfReportedAsTimeout() = runBlocking {
        val model = DelayedModel()
        val service = TaskAgentService(TaskAgentTools(MemoryData()), requestTimeoutMillis = 5_000) { model }
        val request = launch { service.sendMessage("Summarize my tasks") }
        delay(20)
        request.cancelAndJoin()

        assertTrue(request.isCancelled)
        assertTrue(model.wasReset)
    }

    @Test
    fun connectionFailureReturnsActionableErrorForTheUi() = runBlocking {
        val model = object : AgentModelSession {
            override suspend fun sendPrompt(message: String): AgentModelResponse = throw UnknownHostException("firebasevertexai.googleapis.com")
            override suspend fun sendToolResults(results: List<AgentToolResult>) = AgentModelResponse(null, emptyList())
            override fun reset() { }
        }
        val service = TaskAgentService(TaskAgentTools(MemoryData())) { model }

        val failure = runCatching { service.sendMessage("Show me my current tasks") }.exceptionOrNull()

        assertTrue(failure is AgentRequestFailureException)
        assertTrue(failure?.message.orEmpty().contains("could not connect to Firebase AI Logic"))
    }

    @Test
    fun failedToolResultRequestResetsChatBeforeNextUserRequest() = runBlocking {
        val data = MemoryData().apply {
            tasks.add(TaskEntity(id = 3, title = "Read chapter", subject = "Biology", dueDate = "2027-01-10", priority = "Low"))
        }
        val model = ToolResultFailureModel()
        val service = TaskAgentService(TaskAgentTools(data)) { model }

        val failure = runCatching { service.sendMessage("Show my tasks") }.exceptionOrNull()
        val answer = service.sendMessage("Try again")

        assertTrue(failure is AgentRequestFailureException)
        assertEquals("Recovered with a fresh conversation.", answer)
        assertEquals(1, model.toolResultAttempts)
        assertEquals(1, model.resetCount)
    }

    private fun call(name: String, vararg values: Pair<String, String>) = AgentFunctionCall(
        name,
        buildJsonObject { values.forEach { (key, value) -> put(key, value) } }.toMap(),
        id = "call-id"
    )

    private class QueuedModel(private val turns: MutableList<AgentModelResponse>) : AgentModelSession {
        val receivedResults = mutableListOf<List<AgentToolResult>>()
        var toolRounds = 0
            private set
        override suspend fun sendPrompt(message: String) = turns.removeAt(0)
        override suspend fun sendToolResults(results: List<AgentToolResult>): AgentModelResponse {
            receivedResults.add(results)
            toolRounds++
            return turns.removeAt(0)
        }
        var wasReset = false
        override fun reset() { wasReset = true }
    }

    private class DelayedModel : AgentModelSession {
        var wasReset = false
        override suspend fun sendPrompt(message: String): AgentModelResponse {
            delay(5_000)
            return AgentModelResponse("done", emptyList())
        }
        override suspend fun sendToolResults(results: List<AgentToolResult>) = AgentModelResponse("done", emptyList())
        override fun reset() { wasReset = true }
    }

    private class ToolResultFailureModel : AgentModelSession {
        var toolResultAttempts = 0
        var resetCount = 0
        private var nextPromptIsRecovery = false

        override suspend fun sendPrompt(message: String): AgentModelResponse =
            if (nextPromptIsRecovery) {
                AgentModelResponse("Recovered with a fresh conversation.", emptyList())
            } else {
                AgentModelResponse(
                    null,
                    listOf(
                        AgentFunctionCall(
                            "list_tasks",
                            buildJsonObject { put("status", "all") }.toMap(),
                            id = "call-id"
                        )
                    )
                )
            }

        override suspend fun sendToolResults(results: List<AgentToolResult>): AgentModelResponse {
            toolResultAttempts++
            throw IllegalStateException("simulated follow-up request failure")
        }

        override fun reset() {
            resetCount++
            nextPromptIsRecovery = true
        }
    }

    private class SlowData : TaskAgentDataSource {
        override suspend fun getTasksForAgent(): List<TaskEntity> {
            delay(5_000)
            return emptyList()
        }
        override suspend fun createTaskForAgent(task: TaskEntity) = 1L
        override suspend fun setTaskCompletionForAgent(taskId: Long, completed: Boolean) { }
    }

    private class MemoryData : TaskAgentDataSource {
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
