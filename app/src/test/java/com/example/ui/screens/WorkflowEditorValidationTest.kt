package com.example.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.model.StepType
import com.example.data.model.WorkflowStep
import com.example.ui.theme.BhekAutoTheme
import com.example.ui.viewmodel.EditorUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkflowEditorValidationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun workflowEditor_preventsSavingWhenAnyStepPromptIsEmpty_andAllowsAfterFixing() {
        var saveCallCount = 0
        var editorState by mutableStateOf(
            EditorUiState(
                name = "Validation Pipeline",
                steps = listOf(
                    WorkflowStep(
                        stepId = "s1",
                        title = "Analyze",
                        stepType = StepType.AI_PROMPT.name,
                        promptTemplate = "Analyze: {{input}}"
                    ),
                    WorkflowStep(
                        stepId = "s2",
                        title = "Follow Up",
                        stepType = StepType.AI_PROMPT.name,
                        promptTemplate = ""
                    )
                )
            )
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                WorkflowEditorScreen(
                    state = editorState,
                    onUpdateMetadata = { _, _, _, _ -> },
                    onAppendEmptyStep = {},
                    onAddOrUpdateStep = { updated, idx ->
                        if (idx != null && idx in editorState.steps.indices) {
                            val mutable = editorState.steps.toMutableList()
                            mutable[idx] = updated
                            editorState = editorState.copy(steps = mutable)
                        }
                    },
                    onRemoveStep = {},
                    onReorderStep = { _, _ -> },
                    onSuggestNextStep = {},
                    onSave = { saveCallCount++ },
                    onBack = {}
                )
            }
        }

        // Top save button should block saving and reveal validation errors
        composeRule.onNodeWithTag("top_save_workflow_button").performClick()
        composeRule.waitForIdle()

        assertEquals(0, saveCallCount)
        composeRule.onNodeWithTag("workflow_builder_validation_error").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("step_prompt_error_1").performScrollTo().assertIsDisplayed()

        // Bottom save button should also block saving while step 2 prompt is empty
        composeRule.onNodeWithTag("save_workflow_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, saveCallCount)

        // Fill in step 2 prompt and verify saving succeeds
        composeRule.onNodeWithTag("step_prompt_input_1").performScrollTo().performTextInput("Draft summary: {{prev}}")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("save_workflow_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(1, saveCallCount)
    }
}
