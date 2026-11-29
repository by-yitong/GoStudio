package com.jmwl.gostudio.project

import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface project_creation_state {
    object idle : project_creation_state
    data class running(
        val project_name: String,
        val log_tail: String,
        val sequence: Long
    ) : project_creation_state

    data class completed(
        val project_dir: File,
        val after_create_message: String?,
        val sequence: Long
    ) : project_creation_state

    data class failed(
        val reason: String,
        val sequence: Long
    ) : project_creation_state
}

object project_creation_runner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sequences = AtomicLong(0)
    private val _state = MutableStateFlow<project_creation_state>(project_creation_state.idle)
    val state: StateFlow<project_creation_state> = _state.asStateFlow()

    val is_running: Boolean
        get() = _state.value is project_creation_state.running

    /** 异步启动一次项目创建（同一时刻仅允许一个任务，进行中调用直接忽略），进度与结果经 state 流对外广播。 */
    fun start(
        name: String,
        template_id: String,
        field_values: Map<String, String>,
        field_images: Map<String, String> = emptyMap(),
        content_resolver: android.content.ContentResolver? = null
    ) {
        if (is_running) return
        val sequence = sequences.incrementAndGet()
        _state.value = project_creation_state.running(project_name = name, log_tail = "", sequence = sequence)
        scope.launch {
            val result = project_manager.create_project(
                name = name,
                template_id = template_id,
                field_values = field_values,
                field_images = field_images,
                content_resolver = content_resolver,
                log = { line ->
                    _state.update { current ->
                        (current as? project_creation_state.running)?.copy(log_tail = line) ?: current
                    }
                }
            )
            val current = _state.value
            if ((current as? project_creation_state.running)?.sequence != sequence) return@launch
            _state.value = result.fold(
                onSuccess = { created ->
                    project_creation_state.completed(
                        project_dir = created.project_dir,
                        after_create_message = created.after_create_message,
                        sequence = sequence
                    )
                },
                onFailure = { error ->
                    project_creation_state.failed(reason = error.message ?: "创建失败", sequence = sequence)
                }
            )
        }
    }

    fun consume(sequence: Long) {
        _state.update { current ->
            val current_sequence = when (current) {
                is project_creation_state.completed -> current.sequence
                is project_creation_state.failed -> current.sequence
                else -> return@update current
            }
            if (current_sequence == sequence) project_creation_state.idle else current
        }
    }
}
