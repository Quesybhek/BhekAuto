package com.example.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.model.StepType
import com.example.data.model.WorkflowJsonSerializer
import com.example.data.model.WorkflowStep
import com.example.ui.theme.BhekAutoTheme
import com.example.ui.viewmodel.EditorUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkflowEditorExportImportTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun workflowEditor_displaysImportAndExportJsonButtons_andLoadsImportedWorkflowIntoBuilder() {
        var editorState by mutableStateOf(
            EditorUiState(
                name = "Draft Flow",
                steps = listOf(
                    WorkflowStep(
                        stepId = "s1",
                        title = "Analyze",
                        stepType = StepType.AI_PROMPT.name,
                        promptTemplate = "Analyze: {{input}}"
                    )
                )
            )
        )

        var exportedPayload = ""
        val importHandler: (String) -> Result<*> = { json ->
            WorkflowJsonSerializer.fromJson(json).onSuccess { wf ->
                editorState = EditorUiState(
                    isNew = true,
                    name = wf.name,
                    description = wf.description,
                    category = wf.category,
                    sampleInput = wf.sampleInput,
                    steps = wf.steps,
                    hasUnsavedChanges = true
                )
            }
        }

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
                    onExportJson = {
                        exportedPayload = WorkflowJsonSerializer.toJson(
                            com.example.data.model.Workflow(
                                name = editorState.name,
                                steps = editorState.steps
                            )
                        )
                        exportedPayload
                    },
                    onImportJson = importHandler
                )
            }
        }

        composeRule.onNodeWithTag("editor_import_json_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("editor_export_json_button").performScrollTo().assertIsDisplayed().assertIsEnabled()

        val incomingJson = """
            {
              "schemaVersion": 1,
              "workflow": {
                "name": "Imported JSON Flow",
                "description": "Loaded from file",
                "category": "Engineering",
                "steps": [
                  {
                    "stepId": "imp1",
                    "title": "Imported Node",
                    "stepType": "AI_SUMMARIZE",
                    "promptTemplate": "Summarize: {{input}}"
                  }
                ]
              }
            }
        """.trimIndent()

        val result = importHandler(incomingJson)
        assertEquals(true, result.isSuccess)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Imported JSON Flow").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Imported Node").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun workflowEditor_exportJsonDialogShowsJsonStringAndCopyShare_andImportDialogLoadsJsonString() {
        var editorState by mutableStateOf(
            EditorUiState(
                name = "Shareable Pipeline",
                category = "Engineering",
                steps = listOf(
                    WorkflowStep(
                        stepId = "s1",
                        title = "Review Code",
                        stepType = StepType.AI_PROMPT.name,
                        promptTemplate = "Review diff: {{input}}"
                    )
                )
            )
        )
        var exportedJsonString = ""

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
                    onExportJson = {
                        exportedJsonString = WorkflowJsonSerializer.toJson(
                            com.example.data.model.Workflow(
                                name = editorState.name,
                                category = editorState.category,
                                steps = editorState.steps
                            )
                        )
                        exportedJsonString
                    },
                    onImportJson = { raw ->
                        WorkflowJsonSerializer.fromJson(raw).onSuccess { wf ->
                            editorState = EditorUiState(
                                isNew = true,
                                name = wf.name,
                                description = wf.description,
                                category = wf.category,
                                sampleInput = wf.sampleInput,
                                steps = wf.steps,
                                hasUnsavedChanges = true
                            )
                        }
                    }
                )
            }
        }

        // 1. Open Export JSON dialog and verify JSON string + Copy + Share controls
        composeRule.onNodeWithTag("editor_export_json_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue(exportedJsonString.contains("Shareable Pipeline"))
        composeRule.onNodeWithTag("export_json_string_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("export_json_string_preview").assertTextContains("Shareable Pipeline", substring = true)
        composeRule.onNodeWithTag("copy_json_string_button").assertIsDisplayed()
        composeRule.onNodeWithTag("share_json_string_button").assertIsDisplayed()
        composeRule.onNodeWithTag("save_json_file_button").assertIsDisplayed()

        // Copy JSON string to clipboard and close dialog
        composeRule.onNodeWithTag("copy_json_string_button").performClick()
        composeRule.onNodeWithTag("close_export_json_dialog").performClick()
        composeRule.waitForIdle()

        // 2. Open Import JSON dialog, verify validation on invalid input, then paste/import valid JSON string
        composeRule.onNodeWithTag("editor_import_json_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import_json_string_input").performTextInput("{invalid")
        composeRule.onNodeWithTag("confirm_import_json_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("import_json_error_text").assertIsDisplayed()

        // Clear via paste from clipboard (which holds our exported JSON) and confirm import
        composeRule.onNodeWithTag("paste_json_string_button").performClick()
        composeRule.onNodeWithTag("confirm_import_json_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Shareable Pipeline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Review Code").performScrollTo().assertIsDisplayed()
    }
}
