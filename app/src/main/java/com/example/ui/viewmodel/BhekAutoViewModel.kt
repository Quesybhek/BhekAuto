package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.WorkflowAiEngine
import com.example.data.model.StarterTemplates
import com.example.data.model.StepRunResult
import com.example.data.model.StepType
import com.example.data.model.Workflow
import com.example.data.model.WorkflowJsonSerializer
import com.example.data.model.WorkflowRun
import com.example.data.model.WorkflowStep
import com.example.data.model.WorkflowTags
import com.example.data.repository.WorkflowRepository
import com.example.ui.components.validateWorkflowSteps
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface AiActionState {
    data object Idle : AiActionState
    data object Loading : AiActionState
    data class Error(val message: String) : AiActionState
}

enum class NodeExecStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED
}

data class LiveNodeExecution(
    val step: WorkflowStep,
    val status: NodeExecStatus = NodeExecStatus.PENDING,
    val output: String = "",
    val durationMs: Long = 0L,
    val errorMessage: String? = null,
    val contextSource: String = ""
)

data class RunnerUiState(
    val workflow: Workflow? = null,
    val inputText: String = "",
    val attachedImage: Bitmap? = null,
    val isRunning: Boolean = false,
    val currentStepIndex: Int = -1,
    val nodeStates: List<LiveNodeExecution> = emptyList(),
    val finalOutput: String = "",
    val errorMessage: String? = null,
    val totalDurationMs: Long = 0L,
    val savedRunId: String? = null
)

data class EditorUiState(
    val workflowId: String = "",
    val isNew: Boolean = true,
    val name: String = "",
    val description: String = "",
    val category: String = "Productivity",
    val tags: List<String> = emptyList(),
    val sampleInput: String = "",
    val steps: List<WorkflowStep> = emptyList(),
    val runCount: Long = 0L,
    val hasUnsavedChanges: Boolean = false,
    val isSaving: Boolean = false,
    val isSuggestingStep: Boolean = false,
    val errorMessage: String? = null
)

class BhekAutoViewModel(
    private val repository: WorkflowRepository,
    private val aiEngine: WorkflowAiEngine,
    private val currentUserId: String
) : ViewModel() {

    val workflowsState: StateFlow<UiState<List<Workflow>>> = repository.observeWorkflows(currentUserId)
        .map<List<Workflow>, UiState<List<Workflow>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing workflows", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load workflows."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val runsState: StateFlow<UiState<List<WorkflowRun>>> = repository.observeRuns(currentUserId)
        .map<List<WorkflowRun>, UiState<List<WorkflowRun>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing runs", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load execution history."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val _aiBuilderState = MutableStateFlow<AiActionState>(AiActionState.Idle)
    val aiBuilderState: StateFlow<AiActionState> = _aiBuilderState.asStateFlow()

    private val _editorState = MutableStateFlow(EditorUiState())
    val editorState: StateFlow<EditorUiState> = _editorState.asStateFlow()

    private val _runnerState = MutableStateFlow(RunnerUiState())
    val runnerState: StateFlow<RunnerUiState> = _runnerState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var activeRunJob: Job? = null

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun showStatusMessage(message: String) {
        _statusMessage.value = message
    }

    fun clearAiBuilderError() {
        if (_aiBuilderState.value is AiActionState.Error) {
            _aiBuilderState.value = AiActionState.Idle
        }
    }

    fun generateWorkflowWithAi(idea: String, onSuccess: (String) -> Unit) {
        val trimmed = idea.trim()
        if (trimmed.isEmpty()) {
            _aiBuilderState.value = AiActionState.Error("Enter an automation idea first.")
            return
        }
        viewModelScope.launch {
            _aiBuilderState.value = AiActionState.Loading
            try {
                val generated = aiEngine.generateWorkflowFromIdea(trimmed)
                val createRes = repository.createWorkflow(currentUserId, generated)
                createRes.onSuccess { newId ->
                    _aiBuilderState.value = AiActionState.Idle
                    _statusMessage.value = "Created \"${generated.name}\""
                    onSuccess(newId)
                }.onFailure { err ->
                    _aiBuilderState.value = AiActionState.Error(
                        err.localizedMessage ?: "Generated workflow, but failed to save to Firestore."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI workflow generation failed", e)
                _aiBuilderState.value = AiActionState.Error(
                    e.localizedMessage ?: "Failed to generate workflow."
                )
            }
        }
    }

    fun cloneTemplate(template: Workflow, onCloned: (String) -> Unit) {
        viewModelScope.launch {
            val res = repository.createWorkflow(currentUserId, template.copy(id = "", runCount = 0L))
            res.onSuccess { newId ->
                _statusMessage.value = "Added \"${template.name}\" to your studio"
                onCloned(newId)
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to clone blueprint."
            }
        }
    }

    fun deleteWorkflow(workflow: Workflow) {
        if (workflow.id.isBlank()) return
        viewModelScope.launch {
            repository.deleteWorkflow(currentUserId, workflow.id)
                .onSuccess { _statusMessage.value = "Deleted \"${workflow.name}\"" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Delete failed." }
        }
    }

    fun deleteRun(run: WorkflowRun) {
        if (run.id.isBlank()) return
        viewModelScope.launch {
            repository.deleteRun(currentUserId, run.id)
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to delete log." }
        }
    }

    // --- Editor Operations ---

    fun startNewWorkflowEditor() {
        _editorState.value = EditorUiState(
            workflowId = "",
            isNew = true,
            name = "",
            description = "",
            category = "Productivity",
            tags = listOf("Draft"),
            sampleInput = "",
            steps = listOf(
                WorkflowStep(
                    stepId = "s_${UUID.randomUUID().toString().take(6)}",
                    title = "Analyze & Process",
                    stepType = StepType.AI_PROMPT.name,
                    promptTemplate = StepType.AI_PROMPT.defaultPrompt,
                    systemInstruction = StepType.AI_PROMPT.defaultSystemInstruction,
                    configParam = StepType.AI_PROMPT.defaultConfigParam
                )
            )
        )
    }

    fun openWorkflowInEditor(workflow: Workflow) {
        _editorState.value = EditorUiState(
            workflowId = workflow.id,
            isNew = workflow.id.isBlank(),
            name = workflow.name,
            description = workflow.description,
            category = workflow.category,
            tags = WorkflowTags.sanitizeList(workflow.tags),
            sampleInput = workflow.sampleInput,
            steps = workflow.steps.ifEmpty { StarterTemplates.templates.first().steps },
            runCount = workflow.runCount,
            hasUnsavedChanges = false
        )
    }

    fun exportEditorWorkflowJson(): String {
        val state = _editorState.value
        val snapshot = Workflow(
            id = state.workflowId,
            userId = currentUserId,
            name = state.name.ifBlank { "Untitled Workflow" },
            description = state.description,
            category = state.category,
            tags = WorkflowTags.sanitizeList(state.tags),
            sampleInput = state.sampleInput,
            steps = state.steps,
            runCount = state.runCount
        )
        return WorkflowJsonSerializer.toJson(snapshot)
    }

    fun exportWorkflowJson(workflow: Workflow): String =
        WorkflowJsonSerializer.toJson(workflow)

    fun importWorkflowFromJson(jsonText: String): Result<Workflow> {
        val result = WorkflowJsonSerializer.fromJson(jsonText)
        result.onSuccess { imported ->
            _editorState.value = EditorUiState(
                workflowId = "",
                isNew = true,
                name = imported.name,
                description = imported.description,
                category = imported.category,
                tags = WorkflowTags.sanitizeList(imported.tags),
                sampleInput = imported.sampleInput,
                steps = imported.steps,
                runCount = 0L,
                hasUnsavedChanges = true,
                errorMessage = null
            )
            _statusMessage.value = "Imported \"${imported.name}\" (${imported.steps.size} steps)"
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Invalid workflow JSON format."
            _editorState.update { it.copy(errorMessage = msg) }
            _statusMessage.value = msg
        }
        return result
    }

    fun updateEditorMetadata(
        name: String? = null,
        description: String? = null,
        category: String? = null,
        sampleInput: String? = null
    ) {
        _editorState.update { state ->
            state.copy(
                name = name ?: state.name,
                description = description ?: state.description,
                category = category ?: state.category,
                sampleInput = sampleInput ?: state.sampleInput,
                hasUnsavedChanges = true,
                errorMessage = null
            )
        }
    }

    fun toggleEditorTag(rawTag: String) {
        val normalized = WorkflowTags.normalize(rawTag)
        if (normalized.isEmpty()) return
        _editorState.update { state ->
            val exists = state.tags.any { it.equals(normalized, ignoreCase = true) }
            val updatedTags = if (exists) {
                state.tags.filterNot { it.equals(normalized, ignoreCase = true) }
            } else {
                WorkflowTags.sanitizeList(state.tags + normalized)
            }
            state.copy(tags = updatedTags, hasUnsavedChanges = true, errorMessage = null)
        }
    }

    fun addCustomEditorTag(rawTag: String) {
        val normalized = WorkflowTags.normalize(rawTag)
        if (normalized.isEmpty()) return
        _editorState.update { state ->
            val updatedTags = WorkflowTags.sanitizeList(state.tags + normalized)
            state.copy(tags = updatedTags, hasUnsavedChanges = true, errorMessage = null)
        }
    }

    fun appendEmptyStep() {
        _editorState.update { state ->
            if (state.steps.size >= 12) {
                return@update state.copy(errorMessage = "Maximum 12 steps reached.")
            }
            val nextIndex = state.steps.size + 1
            val emptyStep = WorkflowStep(
                stepId = "s_${UUID.randomUUID().toString().replace("-", "").take(6)}",
                title = "Step $nextIndex",
                stepType = StepType.AI_PROMPT.name,
                promptTemplate = "",
                systemInstruction = StepType.AI_PROMPT.defaultSystemInstruction,
                configParam = StepType.AI_PROMPT.defaultConfigParam
            )
            state.copy(steps = state.steps + emptyStep, hasUnsavedChanges = true, errorMessage = null)
        }
    }

    fun addOrUpdateStep(step: WorkflowStep, indexToReplace: Int? = null) {
        _editorState.update { state ->
            val mutable = state.steps.toMutableList()
            if (indexToReplace != null && indexToReplace in mutable.indices) {
                mutable[indexToReplace] = step
            } else if (mutable.size < 12) {
                mutable.add(step)
            }
            state.copy(steps = mutable, hasUnsavedChanges = true, errorMessage = null)
        }
    }

    fun removeStep(index: Int) {
        _editorState.update { state ->
            if (state.steps.size <= 1) {
                state.copy(errorMessage = "Workflow must have at least 1 step.")
            } else {
                val mutable = state.steps.toMutableList()
                if (index in mutable.indices) mutable.removeAt(index)
                state.copy(steps = mutable, hasUnsavedChanges = true, errorMessage = null)
            }
        }
    }

    fun duplicateStep(index: Int) {
        _editorState.update { state ->
            if (index !in state.steps.indices) {
                return@update state
            }
            if (state.steps.size >= 12) {
                return@update state.copy(errorMessage = "Maximum 12 steps reached.")
            }
            val source = state.steps[index]
            val baseTitle = source.title.ifBlank { "Step ${index + 1}" }.take(93)
            val cloned = source.copy(
                stepId = "s_${UUID.randomUUID().toString().replace("-", "").take(6)}",
                title = "$baseTitle (Copy)"
            )
            val mutable = state.steps.toMutableList()
            mutable.add(index + 1, cloned)
            state.copy(steps = mutable, hasUnsavedChanges = true, errorMessage = null)
        }
    }

    fun moveStep(index: Int, delta: Int) {
        reorderStep(index, index + delta)
    }

    fun reorderStep(fromIndex: Int, toIndex: Int) {
        _editorState.update { state ->
            if (fromIndex !in state.steps.indices || toIndex !in state.steps.indices || fromIndex == toIndex) {
                return@update state
            }
            val mutable = state.steps.toMutableList()
            val item = mutable.removeAt(fromIndex)
            mutable.add(toIndex, item)
            state.copy(steps = mutable, hasUnsavedChanges = true)
        }
    }

    fun suggestNextStepWithAi() {
        val current = _editorState.value
        if (current.steps.size >= 12) {
            _editorState.update { it.copy(errorMessage = "Maximum 12 steps reached.") }
            return
        }
        viewModelScope.launch {
            _editorState.update { it.copy(isSuggestingStep = true, errorMessage = null) }
            try {
                val draftWorkflow = Workflow(
                    name = current.name.ifBlank { "Custom Workflow" },
                    description = current.description.ifBlank { "Multi-step AI automation" },
                    category = current.category,
                    steps = current.steps
                )
                val suggested = aiEngine.suggestNextStep(draftWorkflow)
                _editorState.update {
                    it.copy(
                        steps = it.steps + suggested,
                        hasUnsavedChanges = true,
                        isSuggestingStep = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _editorState.update {
                    it.copy(
                        isSuggestingStep = false,
                        errorMessage = e.localizedMessage ?: "Failed to suggest next step."
                    )
                }
            }
        }
    }

    fun saveEditedWorkflow(onSaved: (String) -> Unit) {
        val state = _editorState.value
        val trimmedName = state.name.trim()
        if (trimmedName.isEmpty()) {
            _editorState.update { it.copy(errorMessage = "Workflow name is required.") }
            return
        }
        if (state.steps.isEmpty()) {
            _editorState.update { it.copy(errorMessage = "Add at least one step before saving.") }
            return
        }
        val stepValidation = validateWorkflowSteps(state.steps)
        if (!stepValidation.isValid) {
            _editorState.update {
                it.copy(errorMessage = stepValidation.errorMessage ?: "Every step must have a prompt before saving.")
            }
            return
        }

        viewModelScope.launch {
            _editorState.update { it.copy(isSaving = true, errorMessage = null) }
            val model = Workflow(
                id = state.workflowId,
                userId = currentUserId,
                name = trimmedName,
                description = state.description.trim(),
                category = state.category,
                tags = WorkflowTags.sanitizeList(state.tags),
                sampleInput = state.sampleInput,
                steps = state.steps,
                runCount = state.runCount
            )
            if (state.isNew || state.workflowId.isBlank()) {
                repository.createWorkflow(currentUserId, model)
                    .onSuccess { newId ->
                        _editorState.update {
                            it.copy(
                                isSaving = false,
                                workflowId = newId,
                                isNew = false,
                                hasUnsavedChanges = false
                            )
                        }
                        _statusMessage.value = "Workflow saved & synced to cloud"
                        onSaved(newId)
                    }
                    .onFailure { err ->
                        _editorState.update {
                            it.copy(isSaving = false, errorMessage = err.localizedMessage ?: "Save failed.")
                        }
                    }
            } else {
                repository.updateWorkflow(currentUserId, model)
                    .onSuccess {
                        _editorState.update { it.copy(isSaving = false, hasUnsavedChanges = false) }
                        if (_runnerState.value.workflow?.id == state.workflowId && !_runnerState.value.isRunning) {
                            _runnerState.update { runner ->
                                runner.copy(
                                    workflow = model,
                                    nodeStates = model.steps.map { step -> LiveNodeExecution(step = step) }
                                )
                            }
                        }
                        _statusMessage.value = "Workflow synced to cloud"
                        onSaved(state.workflowId)
                    }
                    .onFailure { err ->
                        _editorState.update {
                            it.copy(isSaving = false, errorMessage = err.localizedMessage ?: "Update failed.")
                        }
                    }
            }
        }
    }

    // --- Live Pipeline Runner ---

    fun prepareRunner(workflow: Workflow, prefillInput: String? = null) {
        activeRunJob?.cancel()
        val initialInput = prefillInput ?: workflow.sampleInput
        _runnerState.value = RunnerUiState(
            workflow = workflow,
            inputText = initialInput,
            attachedImage = null,
            isRunning = false,
            currentStepIndex = -1,
            nodeStates = workflow.steps.mapIndexed { idx, step ->
                LiveNodeExecution(
                    step = step,
                    contextSource = describeContextSource(idx, step)
                )
            },
            finalOutput = "",
            errorMessage = null,
            totalDurationMs = 0L,
            savedRunId = null
        )
    }

    fun updateRunnerInput(text: String) {
        _runnerState.update { it.copy(inputText = text, errorMessage = null) }
    }

    fun updateRunnerImage(bitmap: Bitmap?) {
        _runnerState.update { it.copy(attachedImage = bitmap, errorMessage = null) }
    }

    fun loadSampleInputIntoRunner() {
        val sample = _runnerState.value.workflow?.sampleInput.orEmpty()
        if (sample.isNotBlank()) {
            _runnerState.update { it.copy(inputText = sample, errorMessage = null) }
        }
    }

    fun executePipeline() {
        val state = _runnerState.value
        val workflow = state.workflow ?: return
        if (state.isRunning) return
        if (workflow.steps.isEmpty()) {
            _runnerState.update {
                it.copy(errorMessage = "Add at least one step to run this workflow.")
            }
            return
        }
        val firstStep = workflow.steps.first()
        val requiresInitialInput = firstStep.promptTemplate.isBlank() ||
            firstStep.promptTemplate.contains("{{input}}") ||
            firstStep.promptTemplate.contains("{{prev}}")
        if (requiresInitialInput && state.inputText.isBlank() && state.attachedImage == null) {
            _runnerState.update {
                it.copy(errorMessage = "Provide input text or attach an image to run this workflow.")
            }
            return
        }

        activeRunJob?.cancel()
        activeRunJob = viewModelScope.launch {
            val pipelineStartMs = System.currentTimeMillis()
            val initialNodes = workflow.steps.mapIndexed { idx, step ->
                LiveNodeExecution(
                    step = step,
                    contextSource = describeContextSource(idx, step)
                )
            }
            _runnerState.update {
                it.copy(
                    isRunning = true,
                    currentStepIndex = 0,
                    nodeStates = initialNodes,
                    finalOutput = "",
                    errorMessage = null,
                    totalDurationMs = 0L,
                    savedRunId = null
                )
            }

            // Create an initial 'running' record in Firestore
            val initialRun = WorkflowRun(
                userId = currentUserId,
                workflowId = workflow.id.ifBlank { "template" },
                workflowName = workflow.name,
                status = "running",
                inputText = state.inputText,
                finalOutput = "",
                durationMs = 0L,
                stepCount = workflow.steps.size.toLong(),
                stepResults = emptyList()
            )
            val createdRunId = repository.createRun(currentUserId, initialRun).getOrNull()

            var previousOutput = state.inputText
            val stepOutputs = mutableListOf<String>()
            val completedResults = mutableListOf<StepRunResult>()
            var failedMessage: String? = null

            for ((index, step) in workflow.steps.withIndex()) {
                val stepStartMs = System.currentTimeMillis()
                _runnerState.update { current ->
                    val updatedNodes = current.nodeStates.toMutableList()
                    updatedNodes[index] = updatedNodes[index].copy(
                        status = NodeExecStatus.RUNNING,
                        output = "",
                        errorMessage = null
                    )
                    current.copy(
                        currentStepIndex = index,
                        nodeStates = updatedNodes
                    )
                }

                try {
                    var stepFinalText = ""
                    aiEngine.executeStepStream(
                        step = step,
                        initialInput = state.inputText,
                        previousOutput = previousOutput,
                        stepOutputs = stepOutputs,
                        attachedImage = if (index == 0) state.attachedImage else null
                    ).collect { partial ->
                        stepFinalText = partial
                        _runnerState.update { current ->
                            val updatedNodes = current.nodeStates.toMutableList()
                            updatedNodes[index] = updatedNodes[index].copy(output = partial)
                            current.copy(nodeStates = updatedNodes)
                        }
                    }

                    val stepDuration = (System.currentTimeMillis() - stepStartMs).coerceAtLeast(1L)
                    previousOutput = stepFinalText
                    stepOutputs.add(stepFinalText)

                    completedResults.add(
                        StepRunResult(
                            stepId = step.stepId,
                            stepTitle = step.title,
                            stepType = step.stepType,
                            status = "completed",
                            output = stepFinalText,
                            durationMs = stepDuration
                        )
                    )

                    _runnerState.update { current ->
                        val updatedNodes = current.nodeStates.toMutableList()
                        updatedNodes[index] = updatedNodes[index].copy(
                            status = NodeExecStatus.COMPLETED,
                            output = stepFinalText,
                            durationMs = stepDuration
                        )
                        current.copy(nodeStates = updatedNodes)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val stepDuration = (System.currentTimeMillis() - stepStartMs).coerceAtLeast(1L)
                    val errMsg = e.localizedMessage ?: "Step '${step.title}' failed."
                    failedMessage = errMsg
                    completedResults.add(
                        StepRunResult(
                            stepId = step.stepId,
                            stepTitle = step.title,
                            stepType = step.stepType,
                            status = "failed",
                            output = errMsg,
                            durationMs = stepDuration
                        )
                    )
                    _runnerState.update { current ->
                        val updatedNodes = current.nodeStates.toMutableList()
                        updatedNodes[index] = updatedNodes[index].copy(
                            status = NodeExecStatus.FAILED,
                            errorMessage = errMsg,
                            durationMs = stepDuration
                        )
                        current.copy(nodeStates = updatedNodes)
                    }
                    break
                }
            }

            val totalDuration = (System.currentTimeMillis() - pipelineStartMs).coerceAtLeast(1L)
            val finalStatus = if (failedMessage == null) "completed" else "failed"
            val finalText = if (failedMessage == null) previousOutput else ""

            if (createdRunId != null) {
                repository.completeRun(
                    userId = currentUserId,
                    runId = createdRunId,
                    status = finalStatus,
                    finalOutput = finalText,
                    errorMessage = failedMessage,
                    durationMs = totalDuration,
                    stepResults = completedResults
                )
            }
            if (workflow.id.isNotBlank()) {
                repository.recordWorkflowRunStats(
                    userId = currentUserId,
                    workflowId = workflow.id,
                    newRunCount = workflow.runCount + 1L,
                    status = finalStatus
                )
            }

            _runnerState.update {
                it.copy(
                    isRunning = false,
                    currentStepIndex = -1,
                    finalOutput = finalText,
                    errorMessage = failedMessage,
                    totalDurationMs = totalDuration,
                    savedRunId = createdRunId
                )
            }
        }
    }

    private fun describeContextSource(index: Int, step: WorkflowStep): String {
        val template = step.promptTemplate
        return when {
            index == 0 -> "Context: Initial workflow input"
            template.contains("{{prev}}") || template.isBlank() -> "Context: Output from Step $index"
            template.contains("{{step_") -> "Context: Captured earlier step output"
            template.contains("{{input}}") -> "Context: Initial workflow input"
            else -> "Context: Auto-chained from Step $index"
        }
    }

    private companion object {
        const val TAG = "BhekAutoVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
