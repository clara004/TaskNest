
package com.example.tasknest.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

interface TaskAgentDataSource {
    suspend fun getTasksForAgent(): List<TaskEntity>
    suspend fun createTaskForAgent(task: TaskEntity): Long
    suspend fun setTaskCompletionForAgent(taskId: Long, completed: Boolean)
}

class TaskRepository(
    private val taskDao: TaskDao
) : TaskAgentDataSource {
    val allTasks: Flow<List<TaskEntity>> =
        taskDao.getAllTasks()

    val pendingTasks: Flow<List<TaskEntity>> =
        taskDao.getPendingTasks()

    val completedTasks: Flow<List<TaskEntity>> =
        taskDao.getCompletedTasks()

    suspend fun insertTask(task: TaskEntity): Long {
        return taskDao.insertTask(task)
    }

    suspend fun updateTask(task: TaskEntity) {
        taskDao.updateTask(task)
    }

    suspend fun deleteTask(task: TaskEntity) {
        taskDao.deleteTask(task)
    }

    suspend fun setTaskCompleted(
        taskId: Long,
        completed: Boolean
    ) {
        taskDao.setTaskCompleted(taskId, completed)
    }

    suspend fun deleteAllTasks() {
        taskDao.deleteAllTasks()
    }

    override suspend fun getTasksForAgent(): List<TaskEntity> = taskDao.getAllTasks().first()

    override suspend fun createTaskForAgent(task: TaskEntity): Long = insertTask(task)

    override suspend fun setTaskCompletionForAgent(taskId: Long, completed: Boolean) {
        taskDao.setTaskCompleted(taskId, completed)
    }
}
