package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.StepType
import com.example.data.model.Workflow
import com.example.data.model.WorkflowCategories
import com.example.data.model.WorkflowStep
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val TAG = "WorkflowAiEngine"
private const val DEFAULT_MODEL = "gemini-3.8-flash"
private const val AI_TIMEOUT_MS = 60_000L
private val STEP_REF_REGEX = Regex("\\{\\{step_\\d+\\}\\}")

interface GenerativeStepClient {
    fun streamContent(
        systemInstruction: String,
        prompt: String,
        image: Bitmap?,
        responseMimeType: String? = null
    ): Flow<String>
}

object FirebaseAiStepClient : GenerativeStepClient {
    private val generalModel by lazy {
        Firebase.ai.generativeModel(modelName = DEFAULT_MODEL)
    }

    override fun streamContent(
        systemInstruction: String,
        prompt: String,
        image: Bitmap?,
        responseMimeType: String?
    ): Flow<String> = flow {
        val model = when {
            responseMimeType != null -> Firebase.ai.generativeModel(
                modelName = DEFAULT_MODEL,
                generationConfig = generationConfig {
                    this.responseMimeType = responseMimeType
                },
                systemInstruction = systemInstruction.takeIf { it.isNotBlank() }?.let {
                    content { text(it) }
                }
            )
            systemInstruction.isNotBlank() -> Firebase.ai.generativeModel(
                modelName = DEFAULT_MODEL,
                systemInstruction = content { text(systemInstruction) }
            )
            else -> generalModel
        }

        val fullText = StringBuilder()
        try {
            withTimeout(AI_TIMEOUT_MS) {
                val inputContent = content {
                    if (image != null) {
                        image(image)
                    }
                    text(prompt)
                }
                model.generateContentStream(inputContent).collect { chunk ->
                    val delta = chunk.text.orEmpty()
                    if (delta.isNotEmpty()) {
                        fullText.append(delta)
                        emit(fullText.toString())
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Firebase AI step timed out", e)
            throw IllegalStateException("Gemini step timed out after 60 seconds. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI step failed", e)
            throw e
        }

        if (fullText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
    }
}

class WorkflowAiEngine(
    private val stepClient: GenerativeStepClient = FirebaseAiStepClient
) {

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val workflowSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "name" to Schema.string(description = "Concise 2-5 word workflow title"),
                "description" to Schema.string(description = "One-sentence summary of the automation"),
                "category" to Schema.enumeration(
                    values = WorkflowCategories.all,
                    description = "Best matching category"
                ),
                "sampleInput" to Schema.string(description = "Realistic sample input to test the workflow"),
                "steps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Short 2-4 word step node title"),
                            "stepType" to Schema.enumeration(
                                values = StepType.entries.map { it.name },
                                description = "Execution node type"
                            ),
                            "promptTemplate" to Schema.string(
                                description = "Prompt or template referencing {{input}} or {{prev}}"
                            ),
                            "systemInstruction" to Schema.string(
                                description = "System instruction guiding this node"
                            ),
                            "configParam" to Schema.string(
                                description = "Configuration value such as target language, format, or transform mode"
                            )
                        )
                    ),
                    description = "Ordered list of 2 to 5 automation steps"
                )
            )
        )
    }

    private val nextStepSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Short 2-4 word step node title"),
                "stepType" to Schema.enumeration(
                    values = StepType.entries.map { it.name },
                    description = "Execution node type"
                ),
                "promptTemplate" to Schema.string(
                    description = "Prompt referencing {{prev}} or {{input}}"
                ),
                "systemInstruction" to Schema.string(description = "System guidance for the step"),
                "configParam" to Schema.string(description = "Optional parameter (e.g. language or format)")
            )
        )
    }

    private val workflowGeneratorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = workflowSchema
            },
            systemInstruction = content {
                text(
                    "You are BhekAuto, an expert AI workflow architect. Design practical, multi-step " +
                        "automation pipelines where earlier nodes prepare or extract context and later " +
                        "nodes transform, synthesize, translate, or format it using {{input}} and {{prev}}."
                )
            }
        )
    }

    private val stepSuggesterModel by lazy {
        Firebase.ai.generativeModel(
            modelName = DEFAULT_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = nextStepSchema
            }
        )
    }

    suspend fun generateWorkflowFromIdea(idea: String): Workflow {
        val cleanIdea = idea.trim()
        require(cleanIdea.isNotEmpty()) { "Please describe the workflow you want to automate." }

        return try {
            val response = withTimeout(AI_TIMEOUT_MS) {
                workflowGeneratorModel.generateContent(
                    "Design an end-to-end automation workflow for this goal:\n$cleanIdea"
                )
            }
            val jsonText = response.text
                ?: throw IllegalStateException("Gemini returned an empty workflow specification.")

            val json = JSONObject(jsonText)
            val stepsArray = json.getJSONArray("steps")
            val parsedSteps = (0 until stepsArray.length()).map { idx ->
                val obj = stepsArray.getJSONObject(idx)
                val typeName = obj.optString("stepType", StepType.AI_PROMPT.name)
                WorkflowStep(
                    stepId = "step_${idx + 1}_${UUID.randomUUID().toString().take(4)}",
                    title = obj.optString("title", "Step ${idx + 1}").take(100),
                    stepType = StepType.fromName(typeName).name,
                    promptTemplate = obj.optString("promptTemplate", "{{prev}}").take(3000),
                    systemInstruction = obj.optString("systemInstruction", "").take(1000),
                    configParam = obj.optString("configParam", "standard").take(300)
                )
            }.take(12)

            if (parsedSteps.isEmpty()) {
                throw IllegalStateException("Generated workflow contained no executable steps.")
            }

            val rawCategory = json.optString("category", "Productivity")
            val safeCategory = if (rawCategory in WorkflowCategories.all) rawCategory else "Productivity"

            Workflow(
                name = json.optString("name", "AI Workflow").take(100),
                description = json.optString("description", cleanIdea).take(500),
                category = safeCategory,
                sampleInput = json.optString("sampleInput", cleanIdea).take(4000),
                steps = parsedSteps
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Workflow generation timed out", e)
            throw IllegalStateException("Workflow generation timed out after 60 seconds. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate workflow from idea", e)
            throw e
        }
    }

    suspend fun suggestNextStep(workflow: Workflow): WorkflowStep {
        val stepSummary = workflow.steps.mapIndexed { index, step ->
            "${index + 1}. [${step.stepType}] ${step.title}: ${step.promptTemplate.take(120)}"
        }.joinToString("\n")

        val prompt = buildString {
            appendLine("Workflow: ${workflow.name}")
            appendLine("Goal: ${workflow.description}")
            appendLine("Existing steps:")
            appendLine(stepSummary.ifBlank { "(none yet)" })
            appendLine()
            append("Suggest the single best next automation step to follow step ${workflow.steps.size}.")
        }

        return try {
            val response = withTimeout(AI_TIMEOUT_MS) {
                stepSuggesterModel.generateContent(prompt)
            }
            val jsonText = response.text
                ?: throw IllegalStateException("Gemini returned an empty step suggestion.")
            val obj = JSONObject(jsonText)
            WorkflowStep(
                stepId = "step_${workflow.steps.size + 1}_${UUID.randomUUID().toString().take(4)}",
                title = obj.optString("title", "Refine Output").take(100),
                stepType = StepType.fromName(obj.optString("stepType", StepType.AI_PROMPT.name)).name,
                promptTemplate = obj.optString("promptTemplate", "Refine and improve:\n\n{{prev}}").take(3000),
                systemInstruction = obj.optString("systemInstruction", "Be concise and clear.").take(1000),
                configParam = obj.optString("configParam", "standard").take(300)
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Step suggestion timed out", e)
            throw IllegalStateException("Step suggestion timed out after 60 seconds.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to suggest next step", e)
            throw e
        }
    }

    fun executeStepStream(
        step: WorkflowStep,
        initialInput: String,
        previousOutput: String,
        stepOutputs: List<String>,
        attachedImage: Bitmap?
    ): Flow<String> = flow {
        val resolvedPrompt = resolveVariables(
            template = step.promptTemplate.ifBlank { "{{prev}}" },
            initialInput = initialInput,
            previousOutput = previousOutput,
            stepOutputs = stepOutputs
        )

        when (step.resolvedType()) {
            StepType.HTTP_GET -> {
                val url = resolvedPrompt.trim().lineSequence().firstOrNull()?.trim().orEmpty()
                val fetched = executeHttpGet(url)
                emit(fetched)
            }

            StepType.TEXT_TRANSFORM -> {
                val transformed = executeTextTransform(
                    mode = step.configParam,
                    text = resolvedPrompt,
                    stepTitle = step.title
                )
                emit(transformed)
            }

            StepType.AI_EXTRACT_JSON -> {
                val systemMsg = buildSystemInstruction(step)
                stepClient.streamContent(
                    systemInstruction = systemMsg,
                    prompt = resolvedPrompt,
                    image = attachedImage,
                    responseMimeType = "application/json"
                ).collect { emit(it) }
            }

            StepType.AI_PROMPT,
            StepType.AI_SUMMARIZE,
            StepType.AI_TRANSLATE -> {
                val systemMsg = buildSystemInstruction(step)
                stepClient.streamContent(
                    systemInstruction = systemMsg,
                    prompt = resolvedPrompt,
                    image = attachedImage,
                    responseMimeType = null
                ).collect { emit(it) }
            }
        }
    }

    private fun buildSystemInstruction(step: WorkflowStep): String {
        val base = step.systemInstruction.trim()
        val param = step.configParam.trim()
        return when (step.resolvedType()) {
            StepType.AI_TRANSLATE -> {
                val lang = param.ifBlank { "Spanish" }
                "Translate the content naturally into $lang. $base".trim()
            }
            StepType.AI_SUMMARIZE -> {
                val formatHint = if (param.isNotBlank()) "Output format: $param." else ""
                "$base $formatHint".trim()
            }
            StepType.AI_EXTRACT_JSON -> {
                val fieldsHint = if (param.isNotBlank()) "Target fields: $param." else ""
                "Return valid JSON only. $base $fieldsHint".trim()
            }
            else -> {
                val modeHint = if (param.isNotBlank() && param != "standard") "Style/mode: $param." else ""
                "$base $modeHint".trim()
            }
        }
    }

    private suspend fun executeHttpGet(url: String): String = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            throw IllegalArgumentException("HTTP Fetch step requires a valid http:// or https:// URL. Received: '$url'")
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "BhekAuto-Android/1.0")
            .header("Accept", "application/json, text/plain, */*")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${response.message} (${body.take(200)})")
            }
            if (body.length > 12_000) {
                body.take(12_000) + "\n... [truncated ${body.length - 12_000} chars]"
            } else {
                body.ifBlank { "(empty HTTP 200 response)" }
            }
        }
    }

    private fun executeTextTransform(mode: String, text: String, stepTitle: String): String {
        return when (mode.trim().uppercase()) {
            "UPPERCASE" -> text.uppercase()
            "LOWERCASE" -> text.lowercase()
            "EXTRACT_URLS" -> {
                val urls = Regex("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")
                    .findAll(text)
                    .map { it.value }
                    .distinct()
                    .toList()
                if (urls.isEmpty()) "No URLs found in input." else urls.joinToString("\n")
            }
            "WORD_STATS" -> {
                val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                val lines = text.lines().size
                val chars = text.length
                "Words: ${words.size}\nLines: $lines\nCharacters: $chars\n\n---\n$text"
            }
            else -> {
                // MARKDOWN_REPORT default
                buildString {
                    appendLine("# ${stepTitle.ifBlank { "Automation Report" }}")
                    appendLine()
                    append(text.trim())
                }
            }
        }
    }

    internal fun resolveVariables(
        template: String,
        initialInput: String,
        previousOutput: String,
        stepOutputs: List<String>
    ): String {
        val trimmedTemplate = template.trim()
        if (trimmedTemplate.isEmpty()) {
            return previousOutput.ifBlank { initialInput }
        }
        val hasPlaceholder = trimmedTemplate.contains("{{input}}") ||
            trimmedTemplate.contains("{{prev}}") ||
            STEP_REF_REGEX.containsMatchIn(trimmedTemplate)

        var resolved = template
            .replace("{{input}}", initialInput)
            .replace("{{prev}}", previousOutput)
        stepOutputs.forEachIndexed { index, output ->
            resolved = resolved.replace("{{step_${index + 1}}}", output)
        }

        if (!hasPlaceholder) {
            val context = previousOutput.ifBlank { initialInput }
            if (context.isNotBlank()) {
                val label = if (stepOutputs.isEmpty()) "Input" else "Previous step output"
                resolved = "$resolved\n\n$label:\n$context"
            }
        }
        return resolved
    }
}
