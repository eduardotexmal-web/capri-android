package com.capri.android

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future

class LocalGemmaService {

    interface Listener {
        fun onComplete(id: Long, ok: Boolean, text: String, error: String?, code: String?)
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val jobs = ConcurrentHashMap<Long, Future<*>>()

    @Volatile private var engine: Engine? = null
    @Volatile private var loadedModelPath: String? = null
    @Volatile private var activeConversation: Conversation? = null
    @Volatile private var closed = false

    fun send(id: Long, modelPath: String, messagesText: String, listener: Listener): Boolean {
        if (closed || modelPath.isBlank() || messagesText.isBlank()) return false

        return try {
            val job = executor.submit {
                try {
                    val modelFile = File(modelPath)
                    if (!modelFile.isFile) {
                        throw IllegalStateException("No se encontró el archivo del modelo.")
                    }

                    val currentEngine = getEngine(modelFile.absolutePath)
                    val parsed = parseMessages(JSONArray(messagesText))

                    if (parsed.lastUserText.isBlank()) {
                        throw IllegalArgumentException("No se encontró un mensaje del usuario.")
                    }

                    val config = ConversationConfig(
                        systemInstruction = parsed.systemText?.let { Message.system(it).contents },
                        initialMessages = parsed.history
                    )

                    val conversation = currentEngine.createConversation(config)
                    activeConversation = conversation

                    try {
                        val response = conversation.sendMessage(parsed.lastUserText)
                        val answer = response.contents.contents
                            .filterIsInstance<Content.Text>()
                            .joinToString("") { it.text }
                            .trim()

                        if (answer.isEmpty()) {
                            listener.onComplete(id, false, "", "Gemma devolvió una respuesta vacía.", "empty")
                        } else {
                            listener.onComplete(id, true, answer, null, null)
                        }
                    } finally {
                        if (activeConversation === conversation) activeConversation = null
                        conversation.close()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Local Gemma request failed", e)
                    listener.onComplete(
                        id, false, "",
                        e.message ?: "No se pudo ejecutar el modelo local.",
                        if (e is InterruptedException) "cancelled" else "local_error"
                    )
                } finally {
                    jobs.remove(id)
                }
            }
            jobs[id] = job
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not queue local Gemma request", e)
            false
        }
    }

    private fun getEngine(modelPath: String): Engine {
        val existing = engine
        if (existing != null && loadedModelPath == modelPath) return existing

        synchronized(this) {
            val current = engine
            if (current != null && loadedModelPath == modelPath) return current

            try {
                current?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing previous Gemma engine", e)
            }

            val created = Engine(EngineConfig(modelPath, Backend.CPU()))
            created.initialize()
            engine = created
            loadedModelPath = modelPath
            return created
        }
    }

    private data class ParsedMessages(
        val systemText: String?,
        val history: List<Message>,
        val lastUserText: String
    )

    private fun parseMessages(messages: JSONArray): ParsedMessages {
        var systemText: String? = null
        var lastUserIndex = -1
        var lastUserText = ""

        for (i in 0 until messages.length()) {
            val item = messages.optJSONObject(i) ?: continue
            val role = item.optString("role", "")
            val content = item.optString("content", "")

            if (role == "system" && systemText == null) systemText = content
            if (role == "user") {
                lastUserIndex = i
                lastUserText = content
            }
        }

        val history = ArrayList<Message>()
        for (i in 0 until lastUserIndex) {
            val item = messages.optJSONObject(i) ?: continue
            val content = item.optString("content", "")

            when (item.optString("role", "")) {
                "user" -> if (content.isNotBlank()) history.add(Message.user(content))
                "assistant" -> if (content.isNotBlank()) history.add(Message.model(content))
            }
        }

        return ParsedMessages(systemText, history, lastUserText)
    }

    fun stop(id: Long) {
        activeConversation?.cancelProcess()
        jobs[id]?.cancel(true)
    }

    fun shutdown() {
        if (closed) return
        closed = true

        try {
            activeConversation?.cancelProcess()
            activeConversation?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing active Gemma conversation", e)
        }

        executor.shutdownNow()

        synchronized(this) {
            try {
                engine?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing Gemma engine", e)
            }
            engine = null
            loadedModelPath = null
        }
    }

    companion object {
        private const val TAG = "CAPRI_GEMMA"
    }
}
