package com.example.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class WorkflowJsonSerializerTest {

    @Test
    fun exportAndImport_roundTripPreservesWorkflowConfigurationAndOrderedSteps() {
        val original = Workflow(
            id = "wf_cloud_123",
            userId = "user_abc",
            name = "Brief & Translate",
            description = "Summarizes input and translates into Spanish",
            category = "Content",
            tags = listOf("Production", "Utility"),
            sampleInput = "Product launch is Friday.",
            steps = listOf(
                WorkflowStep(
                    stepId = "s1",
                    title = "Summarize",
                    stepType = StepType.AI_SUMMARIZE.name,
                    promptTemplate = "Summarize:\n{{input}}",
                    systemInstruction = "Concise bullets",
                    configParam = "3 bullets"
                ),
                WorkflowStep(
                    stepId = "s2",
                    title = "Translate",
                    stepType = StepType.AI_TRANSLATE.name,
                    promptTemplate = "Translate:\n{{prev}}",
                    systemInstruction = "Natural Spanish",
                    configParam = "Spanish"
                )
            )
        )

        val json = WorkflowJsonSerializer.toJson(original)
        val importedResult = WorkflowJsonSerializer.fromJson(json)

        assertTrue("Expected import to succeed: ${importedResult.exceptionOrNull()}", importedResult.isSuccess)
        val imported = importedResult.getOrThrow()

        assertEquals("", imported.id)
        assertEquals("Brief & Translate", imported.name)
        assertEquals("Summarizes input and translates into Spanish", imported.description)
        assertEquals("Content", imported.category)
        assertEquals(listOf("Production", "Utility"), imported.tags)
        assertEquals("Product launch is Friday.", imported.sampleInput)
        assertEquals(2, imported.steps.size)
        assertEquals("s1", imported.steps[0].stepId)
        assertEquals(StepType.AI_SUMMARIZE.name, imported.steps[0].stepType)
        assertEquals("Summarize:\n{{input}}", imported.steps[0].promptTemplate)
        assertEquals("s2", imported.steps[1].stepId)
        assertEquals(StepType.AI_TRANSLATE.name, imported.steps[1].stepType)
        assertEquals("Spanish", imported.steps[1].configParam)
    }

    @Test
    fun fromJson_supportsFlatWorkflowObjectFormat() {
        val flatJson = """
            {
              "name": "Quick JSON Extractor",
              "category": "Engineering",
              "steps": [
                {
                  "title": "Extract Entities",
                  "stepType": "AI_EXTRACT_JSON",
                  "promptTemplate": "Extract JSON from {{input}}"
                }
              ]
            }
        """.trimIndent()

        val result = WorkflowJsonSerializer.fromJson(flatJson)
        assertTrue(result.isSuccess)
        val wf = result.getOrThrow()
        assertEquals("Quick JSON Extractor", wf.name)
        assertEquals("Engineering", wf.category)
        assertEquals(1, wf.steps.size)
        assertEquals(StepType.AI_EXTRACT_JSON.name, wf.steps[0].stepType)
    }

    @Test
    fun fromJson_rejectsEmptyOrInvalidSteps() {
        assertTrue(WorkflowJsonSerializer.fromJson("").isFailure)
        assertTrue(WorkflowJsonSerializer.fromJson("""{"name":"Empty","steps":[]}""").isFailure)
        assertTrue(WorkflowJsonSerializer.fromJson("not json").isFailure)
    }

    @Test
    fun suggestedFileName_sanitizesWorkflowName() {
        assertEquals("brief_translate.json", WorkflowJsonSerializer.suggestedFileName("Brief & Translate!"))
        assertEquals("bhekauto_workflow.json", WorkflowJsonSerializer.suggestedFileName("   "))
    }
}
