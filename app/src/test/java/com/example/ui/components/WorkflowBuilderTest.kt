package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.model.StepType
import com.example.data.model.WorkflowStep
import com.example.ui.theme.BhekAutoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkflowBuilderTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun workflowBuilder_displaysSteps_andAllowsReorderingAndDeleting() {
        val steps = mutableStateListOf(
            WorkflowStep(
                stepId = "s1",
                title = "Summarize Notes",
                stepType = StepType.AI_SUMMARIZE.name,
                promptTemplate = "Summarize: {{input}}"
            ),
            WorkflowStep(
                stepId = "s2",
                title = "Translate Spanish",
                stepType = StepType.AI_TRANSLATE.name,
                promptTemplate = "Translate: {{prev}}"
            )
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                WorkflowBuilder(
                    steps = steps,
                    onReorder = { from, to ->
                        val item = steps.removeAt(from)
                        steps.add(to, item)
                    },
                    onDeleteStep = { index ->
                        steps.removeAt(index)
                    }
                )
            }
        }

        // Verify both Gemini prompt steps are displayed
        composeRule.onNodeWithText("Summarize Notes").assertIsDisplayed()
        composeRule.onNodeWithText("Summarize: {{input}}").assertIsDisplayed()
        composeRule.onNodeWithText("Translate Spanish").assertIsDisplayed()
        composeRule.onNodeWithText("Translate: {{prev}}").assertIsDisplayed()

        // Reorder step 0 down to index 1
        composeRule.onNodeWithTag("move_step_down_0").performClick()
        composeRule.waitForIdle()

        assertEquals("s2", steps[0].stepId)
        assertEquals("s1", steps[1].stepId)

        // Delete the first step
        composeRule.onNodeWithTag("delete_step_0").performClick()
        composeRule.waitForIdle()

        assertEquals(1, steps.size)
        assertEquals("s1", steps[0].stepId)

        // Remaining last step delete button is disabled when allowDeleteLastStep = false
        composeRule.onNodeWithTag("delete_step_0").assertIsNotEnabled()
    }

    @Test
    fun workflowBuilder_addStepButton_appendsNewEmptyPromptConfigurationBlock() {
        val steps = mutableStateListOf(
            WorkflowStep(
                stepId = "s1",
                title = "Step 1",
                stepType = StepType.AI_PROMPT.name,
                promptTemplate = "Analyze: {{input}}"
            )
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                WorkflowBuilder(
                    steps = steps,
                    onReorder = { from, to ->
                        val item = steps.removeAt(from)
                        steps.add(to, item)
                    },
                    onDeleteStep = { index -> steps.removeAt(index) },
                    onAddStep = {
                        steps.add(
                            WorkflowStep(
                                stepId = "s_${steps.size + 1}",
                                title = "Step ${steps.size + 1}",
                                stepType = StepType.AI_PROMPT.name,
                                promptTemplate = ""
                            )
                        )
                    },
                    onUpdateStep = { index, updated ->
                        steps[index] = updated
                    }
                )
            }
        }

        composeRule.onNodeWithTag("workflow_builder_add_step_button").assertIsDisplayed()
        composeRule.onNodeWithTag("workflow_builder_add_step_button").performClick()
        composeRule.waitForIdle()

        assertEquals(2, steps.size)
        assertEquals("", steps[1].promptTemplate)
        composeRule.onNodeWithTag("prompt_config_block_1").assertIsDisplayed()
        composeRule.onNodeWithTag("step_prompt_input_1").performTextInput("Refine: {{prev}}")
        composeRule.waitForIdle()

        assertEquals("Refine: {{prev}}", steps[1].promptTemplate)
    }

    @Test
    fun workflowBuilder_duplicateButton_clonesStepConfigurationDirectlyAfterSource() {
        val steps = mutableStateListOf(
            WorkflowStep(
                stepId = "s_orig_1",
                title = "Extract Key Claims",
                stepType = StepType.AI_EXTRACT_JSON.name,
                promptTemplate = "Extract claims from {{input}} as JSON",
                systemInstruction = "Return valid JSON array only.",
                configParam = "claims[], confidence"
            ),
            WorkflowStep(
                stepId = "s_orig_2",
                title = "Final Report",
                stepType = StepType.AI_SUMMARIZE.name,
                promptTemplate = "Summarize {{prev}}"
            )
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                WorkflowBuilder(
                    steps = steps,
                    onReorder = { from, to ->
                        val item = steps.removeAt(from)
                        steps.add(to, item)
                    },
                    onDeleteStep = { index -> steps.removeAt(index) },
                    onDuplicateStep = { index ->
                        val source = steps[index]
                        val cloned = source.copy(
                            stepId = "s_copy_${steps.size + 1}",
                            title = "${source.title.take(93)} (Copy)"
                        )
                        steps.add(index + 1, cloned)
                    }
                )
            }
        }

        composeRule.onNodeWithTag("duplicate_step_0").assertIsDisplayed()
        composeRule.onNodeWithTag("duplicate_step_0").performClick()
        composeRule.waitForIdle()

        assertEquals(3, steps.size)
        val duplicated = steps[1]
        assertEquals("s_copy_3", duplicated.stepId)
        assertEquals("Extract Key Claims (Copy)", duplicated.title)
        assertEquals(StepType.AI_EXTRACT_JSON.name, duplicated.stepType)
        assertEquals("Extract claims from {{input}} as JSON", duplicated.promptTemplate)
        assertEquals("Return valid JSON array only.", duplicated.systemInstruction)
        assertEquals("claims[], confidence", duplicated.configParam)
        assertEquals("s_orig_2", steps[2].stepId)

        composeRule.onNodeWithText("Extract Key Claims (Copy)").assertIsDisplayed()
    }

    @Test
    fun workflowBuilder_duplicateButton_disabledWhenMaxStepsReached() {
        val steps = mutableStateListOf(
            WorkflowStep(
                stepId = "s1",
                title = "Step 1",
                stepType = StepType.AI_PROMPT.name,
                promptTemplate = "Prompt 1"
            ),
            WorkflowStep(
                stepId = "s2",
                title = "Step 2",
                stepType = StepType.AI_PROMPT.name,
                promptTemplate = "Prompt 2"
            )
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                WorkflowBuilder(
                    steps = steps,
                    onReorder = { _, _ -> },
                    onDeleteStep = {},
                    onDuplicateStep = {},
                    maxSteps = 2
                )
            }
        }

        composeRule.onNodeWithTag("duplicate_step_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("duplicate_step_1").assertIsNotEnabled()
    }

    @Test
    fun workflowBuilder_validation_flagsEmptyPromptsAndClearsWhenFilled() {
        val steps = mutableStateListOf(
            WorkflowStep(
                stepId = "s1",
                title = "Valid Step",
                stepType = StepType.AI_PROMPT.name,
                promptTemplate = "Summarize: {{input}}"
            ),
            WorkflowStep(
                stepId = "s2",
                title = "Blank Step",
                stepType = StepType.AI_PROMPT.name,
                promptTemplate = "   "
            )
        )
        var latestValidation: WorkflowValidationResult? = null

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    WorkflowBuilder(
                        steps = steps,
                        onReorder = { _, _ -> },
                        onDeleteStep = {},
                        onUpdateStep = { index, updated -> steps[index] = updated },
                        showValidationErrors = true,
                        onValidationChanged = { latestValidation = it }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals(false, latestValidation?.isValid)
        assertEquals(setOf(1), latestValidation?.emptyPromptStepIndices)
        composeRule.onNodeWithTag("workflow_builder_validation_error").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("step_prompt_error_1").performScrollTo().assertIsDisplayed()

        // Fill in the blank prompt
        composeRule.onNodeWithTag("step_prompt_input_1").performScrollTo().performTextInput("Translate: {{prev}}")
        composeRule.waitForIdle()

        assertEquals(true, latestValidation?.isValid)
        assertEquals(emptySet<Int>(), latestValidation?.emptyPromptStepIndices)
        composeRule.onNodeWithTag("workflow_builder_validation_error").assertDoesNotExist()
        composeRule.onNodeWithTag("step_prompt_error_1").assertDoesNotExist()
    }
}
