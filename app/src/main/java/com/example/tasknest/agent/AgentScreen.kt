package com.example.tasknest.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.tasknest.BuildConfig
import com.example.tasknest.data.TaskRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class AgentMessage(val text: String, val fromUser: Boolean)

/** Holds the assistant chat so it survives switching tabs. Create it once in MainActivity. */
class AgentChatState {
    val messages = mutableStateListOf(AgentMessage(
        "Hi! I can search your tasks, summarize your workload, create tasks, and update completion. What would you like to do?", false
    ))
    var input by mutableStateOf("")
    var isLoading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var service: TaskAgentService? = null

    // Not tied to the screen, so a reply still arrives if you switch tabs while waiting.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun send(prompt: String) {
        val activeService = service ?: return
        input = ""
        error = null
        messages.add(AgentMessage(prompt, true))
        isLoading = true
        scope.launch {
            try {
                messages.add(AgentMessage(activeService.sendMessage(prompt), false))
            } catch (timeout: AgentRequestTimeoutException) {
                error = timeout.message
            } catch (failure: AgentRequestFailureException) {
                error = failure.message ?: "The assistant request failed. Check your connection and try again."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = "The assistant request failed. Check your connection and try again."
            } finally {
                isLoading = false
            }
        }
    }
}

@Composable
fun AgentScreen(repository: TaskRepository, chat: AgentChatState) {
    val configured = BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.FIREBASE_APP_ID.isNotBlank() && BuildConfig.FIREBASE_PROJECT_ID.isNotBlank()
    val service = remember(chat, repository, configured) {
        chat.service ?: (if (configured) runCatching { TaskAgentService(TaskAgentTools(repository)) }.getOrNull() else null)
            .also { chat.service = it }
    }
    val messages = chat.messages
    val input = chat.input
    val isLoading = chat.isLoading
    val error = chat.error
    val listState = rememberLazyListState()

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("TaskNest Assistant", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Your task data is sent to Gemini only when needed to answer your request.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        if (!configured) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                Text("Connect Firebase AI Logic to enable the assistant. Add firebase.apiKey, firebase.appId, and firebase.projectId to your local.properties file, then rebuild.",
                    modifier = Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(12.dp))
        } else if (service == null) {
            Text("Firebase could not initialize. Check the Firebase configuration and try restarting the app.", color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages) { message ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (message.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(message.text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (isLoading) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Thinking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        LaunchedEffect(messages.size, isLoading) {
            if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex + if (isLoading) 1 else 0)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= 2_000) chat.input = it },
                modifier = Modifier.weight(1f),
                enabled = !isLoading && service != null,
                placeholder = { Text("Ask about your tasks…") },
                maxLines = 4
            )
            Button(
                enabled = input.isNotBlank() && !isLoading && service != null,
                onClick = { chat.send(input.trim()) }
            ) { Text("Send") }
        }
    }
}