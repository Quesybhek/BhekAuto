package com.example.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.model.StepType
import com.example.data.model.Workflow
import com.example.data.model.WorkflowStep
import com.example.data.model.WorkflowTags
import com.example.ui.theme.BhekAutoTheme
import com.example.ui.viewmodel.AiActionState
import com.example.ui.viewmodel.EditorUiState
import com.example.ui.viewmodel.UiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkflowTagSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun workflowEditor_allowsTogglingPresetTagsAndAddingCustomTags() {
        var editorState by mutableStateOf(
            EditorUiState(
                name = "Release Automation",
                tags = listOf("Draft"),
                steps = listOf(
                    WorkflowStep(
                        stepId = "s1",
                        title = "Summarize",
                        stepType = StepType.AI_SUMMARIZE.name,
                        promptTemplate = "Summarize: {{input}}"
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
                    onAddOrUpdateStep = { _, _ -> },
                    onRemoveStep = {},
                    onReorderStep = { _, _ -> },
                    onSuggestNextStep = {},
                    onSave = {},
                    onBack = {},
                    onToggleTag = { raw ->
                        val norm = WorkflowTags.normalize(raw)
                        val updated = if (editorState.tags.any { it.equals(norm, ignoreCase = true) }) {
                            editorState.tags.filterNot { it.equals(norm, ignoreCase = true) }
                        } else {
                            WorkflowTags.sanitizeList(editorState.tags + norm)
                        }
                        editorState = editorState.copy(tags = updated)
                    },
                    onAddCustomTag = { raw ->
                        editorState = editorState.copy(
                            tags = WorkflowTags.sanitizeList(editorState.tags + raw)
                        )
                    }
                )
            }
        }

        // Toggle off Draft, toggle on Production and Utility
        composeRule.onNodeWithTag("editor_tag_chip_Draft").performScrollTo().performClick()
        composeRule.onNodeWithTag("editor_tag_chip_Production").performScrollTo().performClick()
        composeRule.onNodeWithTag("editor_tag_chip_Utility").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("Production", "Utility"), editorState.tags)

        // Add a custom tag
        composeRule.onNodeWithTag("editor_custom_tag_input").performScrollTo().performTextInput("Q4-Audit")
        composeRule.onNodeWithTag("editor_add_tag_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("Production", "Utility", "Q4-Audit"), editorState.tags)
        composeRule.onNodeWithTag("editor_tag_chip_Q4-Audit").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun workflowsTab_displaysTagBadges_andFiltersSavedListByTag() {
        val draftFlow = Workflow(
            id = "wf_draft",
            userId = "u1",
            name = "Sandbox Summarizer",
            description = "Early prototype",
            category = "Productivity",
            tags = listOf("Draft"),
            steps = listOf(WorkflowStep(stepId = "s1", title = "Step 1", promptTemplate = "{{input}}"))
        )
        val prodFlow = Workflow(
            id = "wf_prod",
            userId = "u1",
            name = "Customer Escalation Router",
            description = "Production triage",
            category = "Operations",
            tags = listOf("Production", "Q4-Audit"),
            steps = listOf(WorkflowStep(stepId = "s1", title = "Triage", promptTemplate = "{{input}}"))
        )
        val utilityFlow = Workflow(
            id = "wf_util",
            userId = "u1",
            name = "JSON Formatter",
            description = "Helper utility",
            category = "Engineering",
            tags = listOf("Utility"),
            steps = listOf(WorkflowStep(stepId = "s1", title = "Format", promptTemplate = "{{input}}"))
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                WorkflowsTabScreen(
                    workflowsState = UiState.Success(listOf(draftFlow, prodFlow, utilityFlow)),
                    aiBuilderState = AiActionState.Idle,
                    totalRunsCount = 3,
                    onGenerateWithAi = {},
                    onClearAiError = {},
                    onRunWorkflow = {},
                    onEditWorkflow = {},
                    onDeleteWorkflow = {},
                    onCreateBlankWorkflow = {},
                    onBrowseTemplates = {}
                )
            }
        }

        // Filter by Production tag
        composeRule.onNodeWithTag("filter_tag_Production").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Customer Escalation Router").assertIsDisplayed()
        composeRule.onNodeWithTag("workflow_card_wf_prod_tag_Production").assertIsDisplayed()
        composeRule.onNodeWithTag("workflow_card_wf_draft").assertDoesNotExist()
        composeRule.onNodeWithTag("workflow_card_wf_util").assertDoesNotExist()

        // Filter by Utility tag
        composeRule.onNodeWithTag("filter_tag_Utility").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("JSON Formatter").assertIsDisplayed()
        composeRule.onNodeWithTag("workflow_card_wf_util_tag_Utility").assertIsDisplayed()
        composeRule.onNodeWithTag("workflow_card_wf_prod").assertDoesNotExist()

        // Filter by custom tag Q4-Audit surfaced automatically in the tag strip
        composeRule.onNodeWithTag("filter_tag_Q4-Audit").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Customer Escalation Router").assertIsDisplayed()

        // Switch back to All Tags
        composeRule.onNodeWithTag("filter_tag_All").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("workflow_card_wf_draft").assertIsDisplayed()
    }
}
