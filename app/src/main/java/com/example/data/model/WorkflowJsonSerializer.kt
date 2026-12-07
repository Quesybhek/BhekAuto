package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

object WorkflowJsonSerializer {

    private const val SCHEMA_VERSION = 1

    fun toJson(workflow: Workflow): String {
        val root = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("app", "BhekAuto")
            put("exportedAt", isoTimestampNow())
            put("workflow", JSONObject().apply {
                put("name", workflow.name.trim().ifBlank { "Untitled Workflow" }.take(100))
                put("description", workflow.description.trim().take(500))
                put(
                    "category",
                    if (workflow.category in WorkflowCategories.all) {
                        workflow.category
                    } else {
                        WorkflowCategories.all.first()
                    }
                )
                put("sampleInput", workflow.sampleInput.take(4000))
                val stepsArray = JSONArray()
                workflow.steps.take(12).forEachIndexed { idx, step ->
                    stepsArray.put(
                        JSONObject().apply {
                            put("stepId", step.stepId.ifBlank { "step_${idx + 1}" })
                            put("title", step.title.ifBlank { "Step ${idx + 1}" }.take(100))
                            put("stepType", step.resolvedType().name)
                            put("promptTemplate", step.promptTemplate.take(3000))
                            put("systemInstruction", step.systemInstruction.take(1000))
                            put("configParam", step.configParam.take(300))
                        }
                    )
                }
                put("steps", stepsArray)
            })
        }
        return root.toString(2)
    }

    fun fromJson(jsonText: String): Result<Workflow> = runCatching {
        val trimmed = jsonText.trim()
        require(trimmed.isNotEmpty()) { "Workflow JSON string is empty." }

        val root = JSONObject(trimmed)
        val workflowObj = if (root.has("workflow") && root.optJSONObject("workflow") != null) {
            root.getJSONObject("workflow")
        } else {
            root
        }

        val stepsArray = workflowObj.optJSONArray("steps")
            ?: throw IllegalArgumentException("JSON must contain a 'steps' array.")
        require(stepsArray.length() > 0) { "Workflow JSON must contain at least 1 step." }

        val parsedSteps = (0 until stepsArray.length().coerceAtMost(12)).map { idx ->
            val stepObj = stepsArray.optJSONObject(idx)
                ?: throw IllegalArgumentException("Step ${idx + 1} is not a valid JSON object.")
            val rawType = stepObj.optString("stepType", StepType.AI_PROMPT.name)
            val resolvedType = StepType.fromName(rawType)
            val rawId = stepObj.optString("stepId", "").trim()
            val safeStepId = if (rawId.isNotBlank()) {
                rawId.take(64)
            } else {
                "s_${UUID.randomUUID().toString().replace("-", "").take(6)}"
            }
            WorkflowStep(
                stepId = safeStepId,
                title = stepObj.optString("title", "Step ${idx + 1}").trim()
                    .ifBlank { "Step ${idx + 1}" }
                    .take(100),
                stepType = resolvedType.name,
                promptTemplate = stepObj.optString("promptTemplate", "").take(3000),
                systemInstruction = stepObj.optString("systemInstruction", "").take(1000),
                configParam = stepObj.optString("configParam", "").take(300)
            )
        }

        val rawCategory = workflowObj.optString("category", WorkflowCategories.all.first()).trim()
        val safeCategory = if (rawCategory in WorkflowCategories.all) {
            rawCategory
        } else {
            WorkflowCategories.all.first()
        }

        val name = workflowObj.optString("name", "Imported Workflow").trim()
            .ifBlank { "Imported Workflow" }
            .take(100)

        Workflow(
            id = "",
            userId = "",
            name = name,
            description = workflowObj.optString("description", "").trim().take(500),
            category = safeCategory,
            sampleInput = workflowObj.optString("sampleInput", "").take(4000),
            steps = parsedSteps,
            runCount = 0L
        )
    }

    fun suggestedFileName(workflowName: String): String {
        val slug = workflowName
            .trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "bhekauto_workflow" }
        return "$slug.json"
    }

    private fun isoTimestampNow(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(Date())
    }
}
