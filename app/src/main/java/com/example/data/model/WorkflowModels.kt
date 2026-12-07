package com.example.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.UUID

enum class StepType(
    val displayName: String,
    val badge: String,
    val subtitle: String,
    val defaultPrompt: String,
    val defaultSystemInstruction: String,
    val defaultConfigParam: String,
    val configLabel: String
) {
    AI_PROMPT(
        displayName = "Gemini Prompt",
        badge = "AI",
        subtitle = "Custom reasoning, generation, or transformation with Gemini 3.8 Flash",
        defaultPrompt = "Process the following input and produce a clear, actionable response:\n\n{{prev}}",
        defaultSystemInstruction = "You are BhekAuto, a precise AI workflow engine. Be direct, structured, and accurate.",
        defaultConfigParam = "standard",
        configLabel = "Mode (standard / concise / detailed)"
    ),
    AI_SUMMARIZE(
        displayName = "AI Summarize",
        badge = "SUM",
        subtitle = "Distill dense content into structured executive key takeaways",
        defaultPrompt = "Summarize the key points, decisions, and risks from:\n\n{{prev}}",
        defaultSystemInstruction = "Output crisp bullet points grouped by priority.",
        defaultConfigParam = "5 bullets",
        configLabel = "Target format"
    ),
    AI_EXTRACT_JSON(
        displayName = "Extract JSON",
        badge = "JSON",
        subtitle = "Extract structured fields and entities into clean JSON",
        defaultPrompt = "Extract structured entities, metrics, dates, and action items from:\n\n{{prev}}",
        defaultSystemInstruction = "Return clean, valid JSON with descriptive snake_case keys.",
        defaultConfigParam = "entities, summary, action_items",
        configLabel = "Fields to extract"
    ),
    AI_TRANSLATE(
        displayName = "AI Translate",
        badge = "LANG",
        subtitle = "Translate content naturally while preserving formatting & tone",
        defaultPrompt = "Translate the following content accurately while keeping Markdown formatting intact:\n\n{{prev}}",
        defaultSystemInstruction = "Preserve technical terms and formatting.",
        defaultConfigParam = "Spanish",
        configLabel = "Target language"
    ),
    HTTP_GET(
        displayName = "HTTP Fetch",
        badge = "HTTP",
        subtitle = "Fetch live JSON or text from an HTTPS endpoint to feed downstream AI nodes",
        defaultPrompt = "https://jsonplaceholder.typicode.com/posts/1",
        defaultSystemInstruction = "Fetches response body via HTTP GET.",
        defaultConfigParam = "GET",
        configLabel = "HTTP Method"
    ),
    TEXT_TRANSFORM(
        displayName = "Text Utility",
        badge = "UTIL",
        subtitle = "Deterministic local text formatting, stats, or Markdown wrapping",
        defaultPrompt = "{{prev}}",
        defaultSystemInstruction = "Applies local deterministic transform.",
        defaultConfigParam = "MARKDOWN_REPORT",
        configLabel = "Transform (MARKDOWN_REPORT / UPPERCASE / EXTRACT_URLS / WORD_STATS)"
    );

    companion object {
        fun fromName(value: String): StepType =
            entries.firstOrNull { it.name == value } ?: AI_PROMPT
    }
}

object WorkflowCategories {
    val all = listOf("Productivity", "Content", "Engineering", "Research", "Operations")
}

object WorkflowTags {
    val presets = listOf("Draft", "Production", "Utility", "Experimental", "Scheduled", "Internal")

    fun normalize(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(24)

    fun sanitizeList(tags: List<String>): List<String> =
        tags.mapNotNull { raw ->
            normalize(raw).takeIf { it.isNotEmpty() }
        }.distinctBy { it.lowercase() }.take(8)
}

@IgnoreExtraProperties
data class WorkflowStep(
    val stepId: String = UUID.randomUUID().toString().take(8),
    val title: String = "",
    val stepType: String = StepType.AI_PROMPT.name,
    val promptTemplate: String = "",
    val systemInstruction: String = "",
    val configParam: String = ""
) {
    fun resolvedType(): StepType = StepType.fromName(stepType)

    fun toMap(): Map<String, Any> = mapOf(
        "stepId" to stepId.ifBlank { UUID.randomUUID().toString().take(8) },
        "title" to title.take(100),
        "stepType" to resolvedType().name,
        "promptTemplate" to promptTemplate.take(3000),
        "systemInstruction" to systemInstruction.take(1000),
        "configParam" to configParam.take(300)
    )
}

@IgnoreExtraProperties
data class Workflow(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = "Productivity",
    val tags: List<String> = emptyList(),
    val sampleInput: String = "",
    val steps: List<WorkflowStep> = emptyList(),
    val runCount: Long = 0L,
    val lastRunStatus: String? = null,
    val lastRunAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class StepRunResult(
    val stepId: String = "",
    val stepTitle: String = "",
    val stepType: String = StepType.AI_PROMPT.name,
    val status: String = "completed",
    val output: String = "",
    val durationMs: Long = 0L
) {
    fun toMap(): Map<String, Any> = mapOf(
        "stepId" to stepId,
        "stepTitle" to stepTitle.take(100),
        "stepType" to stepType,
        "status" to status,
        "output" to output.take(4000),
        "durationMs" to durationMs.coerceAtLeast(0L)
    )
}

@IgnoreExtraProperties
data class WorkflowRun(
    @DocumentId val id: String = "",
    val userId: String = "",
    val workflowId: String = "",
    val workflowName: String = "",
    val status: String = "running",
    val inputText: String = "",
    val finalOutput: String = "",
    val errorMessage: String? = null,
    val durationMs: Long = 0L,
    val stepCount: Long = 0L,
    val stepResults: List<StepRunResult> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

object StarterTemplates {
    val templates: List<Workflow> = listOf(
        Workflow(
            name = "Meeting Action Engine",
            description = "Turns messy meeting notes into prioritized action items, owners, and a ready-to-send follow-up email.",
            category = "Productivity",
            tags = listOf("Production", "Utility"),
            sampleInput = "Sync with Maya & Devon (Nov 14): API rate limits are hitting 85% during batch imports. Devon will implement exponential backoff by Wednesday. Maya needs to update onboarding docs and notify enterprise pilot users before Friday's release. Budget for extra GPU quota approved at $450/mo.",
            steps = listOf(
                WorkflowStep(
                    stepId = "s1",
                    title = "Extract Action Items",
                    stepType = StepType.AI_SUMMARIZE.name,
                    promptTemplate = "Extract all concrete decisions, action items with owners & deadlines, and open risks from these notes:\n\n{{input}}",
                    systemInstruction = "Use crisp Markdown sections: Decisions, Action Items, Risks.",
                    configParam = "Action Matrix"
                ),
                WorkflowStep(
                    stepId = "s2",
                    title = "Draft Follow-Up Email",
                    stepType = StepType.AI_PROMPT.name,
                    promptTemplate = "Based on these extracted action items:\n{{prev}}\n\nWrite a concise, friendly team follow-up email with a clear subject line.",
                    systemInstruction = "Keep tone collaborative, crisp, and under 180 words.",
                    configParam = "concise"
                )
            )
        ),
        Workflow(
            name = "Live API Brief & Digest",
            description = "Fetches live JSON data over HTTPS, extracts key fields, and generates an executive briefing.",
            category = "Engineering",
            tags = listOf("Utility"),
            sampleInput = "https://api.github.com/repos/JetBrains/kotlin",
            steps = listOf(
                WorkflowStep(
                    stepId = "s1",
                    title = "Fetch Endpoint JSON",
                    stepType = StepType.HTTP_GET.name,
                    promptTemplate = "{{input}}",
                    systemInstruction = "Fetches public JSON payload from the URL in input.",
                    configParam = "GET"
                ),
                WorkflowStep(
                    stepId = "s2",
                    title = "Analyze Payload",
                    stepType = StepType.AI_PROMPT.name,
                    promptTemplate = "Analyze this raw API response and produce a clean health & metrics summary:\n\n{{prev}}",
                    systemInstruction = "Highlight key numbers, timestamps, and status indicators clearly.",
                    configParam = "detailed"
                )
            )
        ),
        Workflow(
            name = "Bug Triage & Fix Plan",
            description = "Converts user bug reports or stack traces into structured JSON metadata plus a step-by-step engineering fix plan.",
            category = "Engineering",
            tags = listOf("Production"),
            sampleInput = "Users on Android 15 report a crash when opening the PDF exporter twice in a row. Log shows IllegalStateException: Stream already closed inside ExportWorker.doWork() after rotation.",
            steps = listOf(
                WorkflowStep(
                    stepId = "s1",
                    title = "Structure Bug Metadata",
                    stepType = StepType.AI_EXTRACT_JSON.name,
                    promptTemplate = "Extract severity, affected_component, root_cause_hypothesis, and repro_steps from:\n\n{{input}}",
                    systemInstruction = "Return valid structured JSON.",
                    configParam = "severity, affected_component, root_cause_hypothesis, repro_steps"
                ),
                WorkflowStep(
                    stepId = "s2",
                    title = "Root Cause & Fix Checklist",
                    stepType = StepType.AI_PROMPT.name,
                    promptTemplate = "Original report: {{input}}\n\nStructured triage:\n{{prev}}\n\nPropose a concrete engineering fix checklist and regression test cases.",
                    systemInstruction = "Be specific, practical, and reference defensive Android lifecycle patterns.",
                    configParam = "standard"
                )
            )
        ),
        Workflow(
            name = "Multilingual Launch Kit",
            description = "Polishes product release notes, translates them into a target language, and formats a shareable Markdown report.",
            category = "Content",
            tags = listOf("Draft"),
            sampleInput = "BhekAuto v2.4 introduces parallel node caching, 2x faster streaming previews, and instant template cloning for mobile teams.",
            steps = listOf(
                WorkflowStep(
                    stepId = "s1",
                    title = "Craft Launch Announcement",
                    stepType = StepType.AI_PROMPT.name,
                    promptTemplate = "Turn these raw release bullets into an engaging, punchy product announcement:\n\n{{input}}",
                    systemInstruction = "Use a modern, confident product voice without fluff.",
                    configParam = "standard"
                ),
                WorkflowStep(
                    stepId = "s2",
                    title = "Localize Announcement",
                    stepType = StepType.AI_TRANSLATE.name,
                    promptTemplate = "Translate this launch announcement naturally:\n\n{{prev}}",
                    systemInstruction = "Keep product names untranslated.",
                    configParam = "Spanish"
                ),
                WorkflowStep(
                    stepId = "s3",
                    title = "Wrap Markdown Report",
                    stepType = StepType.TEXT_TRANSFORM.name,
                    promptTemplate = "{{prev}}",
                    systemInstruction = "Wrap final deliverable in a clean report header.",
                    configParam = "MARKDOWN_REPORT"
                )
            )
        )
    )
}
