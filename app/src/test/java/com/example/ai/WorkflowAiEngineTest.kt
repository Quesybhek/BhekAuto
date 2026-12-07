package com.example.ai

import android.graphics.Bitmap
import com.example.data.model.StepType
import com.example.data.model.WorkflowStep
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowAiEngineTest {

    private class FakeGenerativeStepClient(
        private val handler: (systemInstruction: String, prompt: String) -> List<String>
    ) : GenerativeStepClient {
        val capturedPrompts = mutableListOf<String>()
        val capturedSystemInstructions = mutableListOf<String>()

        override fun streamContent(
            systemInstruction: String,
            prompt: String,
            image: Bitmap?,
            responseMimeType: String?
        ): Flow<String> = flow {
            capturedSystemInstructions.add(systemInstruction)
            capturedPrompts.add(prompt)
            val chunks = handler(systemInstruction, prompt)
            val accumulated = StringBuilder()
            for (chunk in chunks) {
                accumulated.append(chunk)
                emit(accumulated.toString())
            }
        }
    }

    @Test
    fun sequentialExecution_capturesEachStepOutputAndPassesContextToNextStep() = runTest {
        val fakeClient = FakeGenerativeStepClient { _, prompt ->
            when {
                prompt.startsWith("Summary=") -> listOf("Final combined result")
                prompt.contains("Action Items: Ship v2") -> listOf("Hola equipo: Enviar v2")
                prompt.contains("Raw meeting transcript") -> listOf("Action ", "Items: Ship v2")
                else -> listOf("Unexpected prompt: $prompt")
            }
        }
        val engine = WorkflowAiEngine(stepClient = fakeClient)

        val steps = listOf(
            WorkflowStep(
                stepId = "s1",
                title = "Summarize",
                stepType = StepType.AI_SUMMARIZE.name,
                promptTemplate = "Summarize:\n{{input}}",
                systemInstruction = "Be concise",
                configParam = "bullets"
            ),
            WorkflowStep(
                stepId = "s2",
                title = "Translate",
                stepType = StepType.AI_TRANSLATE.name,
                promptTemplate = "Translate into natural tone:\n{{prev}}\n\nOriginal:\n{{input}}",
                systemInstruction = "Keep formatting",
                configParam = "Spanish"
            ),
            WorkflowStep(
                stepId = "s3",
                title = "Combine",
                stepType = StepType.AI_PROMPT.name,
                promptTemplate = "Summary={{step_1}} | Spanish={{prev}}"
            )
        )

        val initialInput = "Raw meeting transcript: Ship v2 on Friday."
        var previousOutput = initialInput
        val capturedOutputs = mutableListOf<String>()

        for ((idx, step) in steps.withIndex()) {
            val emissions = engine.executeStepStream(
                step = step,
                initialInput = initialInput,
                previousOutput = previousOutput,
                stepOutputs = capturedOutputs,
                attachedImage = null
            ).toList()

            val finalStepOutput = emissions.last()
            previousOutput = finalStepOutput
            capturedOutputs.add(finalStepOutput)

            if (idx == 0) {
                assertEquals(listOf("Action ", "Action Items: Ship v2"), emissions)
            }
        }

        assertEquals(3, fakeClient.capturedPrompts.size)
        assertTrue(fakeClient.capturedPrompts[0].contains(initialInput))
        assertTrue(fakeClient.capturedPrompts[1].contains("Action Items: Ship v2"))
        assertTrue(fakeClient.capturedPrompts[1].contains(initialInput))
        assertEquals(
            "Summary=Action Items: Ship v2 | Spanish=Hola equipo: Enviar v2",
            fakeClient.capturedPrompts[2]
        )
    }

    @Test
    fun resolveVariables_withoutPlaceholders_automaticallyAppendsPreviousStepOutput() {
        val fakeClient = FakeGenerativeStepClient { _, _ -> listOf("ok") }
        val engine = WorkflowAiEngine(stepClient = fakeClient)

        val resolved = engine.resolveVariables(
            template = "Rewrite as an executive memo",
            initialInput = "Initial notes",
            previousOutput = "Step 1 distilled summary",
            stepOutputs = listOf("Step 1 distilled summary")
        )

        assertTrue(resolved.contains("Rewrite as an executive memo"))
        assertTrue(resolved.contains("Previous step output:\nStep 1 distilled summary"))
    }
}
