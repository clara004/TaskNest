package com.example.tasknest

import android.content.Context
import android.content.Intent
import androidx.lifecycle.lifecycleScope
import com.example.tasknest.data.TaskDatabase
import com.example.tasknest.data.TaskEntity
import com.example.tasknest.data.TaskRepository
import com.example.tasknest.settings.UserPreferences
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PomodoroActivity : FlutterActivity() {

    private var channel: MethodChannel? = null

    override fun getCachedEngineId(): String = TaskNestApplication.POMODORO_ENGINE_ID

    override fun shouldDestroyEngineWithHost(): Boolean = false

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val methodChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            CHANNEL_NAME
        )
        channel = methodChannel

        methodChannel.setMethodCallHandler { call, result ->
            when (call.method) {
                "getSessionInfo" -> result.success(buildSessionPayload())

                "completeTask" -> {
                    val rawId = call.argument<Number>("taskId")?.toLong()
                    if (rawId == null || rawId <= 0L) {
                        result.error("INVALID_TASK_ID", "Expected a positive taskId.", null)
                        return@setMethodCallHandler
                    }
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            val dao = TaskDatabase.getDatabase(applicationContext).taskDao()
                            TaskRepository(dao).setTaskCompleted(rawId, true)
                        }
                        result.success(null)
                    }
                }

                "closeTimer" -> {
                    result.success(null)
                    finish()
                }

                else -> result.notImplemented()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        channel?.invokeMethod("setSession", buildSessionPayload())
    }

    override fun onResume() {
        super.onResume()
        channel?.invokeMethod("setSession", buildSessionPayload())
    }

    private fun buildSessionPayload(): Map<String, Any?> {
        val prefs = UserPreferences(applicationContext)
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        return mapOf(
            "taskId" to if (taskId > 0L) taskId else null,
            "taskTitle" to intent.getStringExtra(EXTRA_TASK_TITLE),
            "subject" to intent.getStringExtra(EXTRA_TASK_SUBJECT),
            "isCompleted" to intent.getBooleanExtra(EXTRA_TASK_COMPLETED, false),
            "themeMode" to prefs.themeMode
        )
    }

    companion object {
        private const val CHANNEL_NAME = "com.example.tasknest/pomodoro"
        private const val EXTRA_TASK_ID = "extra_task_id"
        private const val EXTRA_TASK_TITLE = "extra_task_title"
        private const val EXTRA_TASK_SUBJECT = "extra_task_subject"
        private const val EXTRA_TASK_COMPLETED = "extra_task_completed"

        fun createIntent(context: Context, task: TaskEntity? = null): Intent {
            return Intent(context, PomodoroActivity::class.java).apply {
                if (task != null) {
                    putExtra(EXTRA_TASK_ID, task.id)
                    putExtra(EXTRA_TASK_TITLE, task.title)
                    putExtra(EXTRA_TASK_SUBJECT, task.subject)
                    putExtra(EXTRA_TASK_COMPLETED, task.isCompleted)
                }
            }
        }
    }
}
