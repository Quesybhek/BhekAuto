package com.example.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.example.data.model.StepRunResult
import com.example.data.model.StepType
import com.example.data.model.Workflow
import com.example.data.model.WorkflowRun
import com.example.data.model.WorkflowStep
import com.example.ui.theme.BhekAutoTheme
import com.example.ui.viewmodel.UiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HistoryTabScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun workflowHistory_displaysPastRuns_filtersAndExpandsStepOutputs() {
        var rerunInputCaptured: String? = null
        val workflow = Workflow(
            id = "wf_1",
            name = "Executive Brief",
            steps = listOf(WorkflowStep(stepId = "s1", title = "Summarize", promptTemplate = "{{input}}"))
        )
        val completedRun = WorkflowRun(
            id = "run_ok",
            workflowId = "wf_1",
            workflowName = "Executive Brief",
            status = "completed",
            inputText = "Q4 roadmap items",
            finalOutput = "Summary: Ship AI automation studio",
            durationMs = 920L,
            stepCount = 2L,
            stepResults = listOf(
                StepRunResult(
                    stepId = "s1",
                    stepTitle = "Extract Key Points",
                    stepType = StepType.AI_SUMMARIZE.name,
                    status = "completed",
                    output = "Point 1: AI studio launch",
                    durationMs = 450L
                ),
                StepRunResult(
                    stepId = "s2",
                    stepTitle = "Polish Brief",
                    stepType = StepType.AI_PROMPT.name,
                    status = "completed",
                    output = "Summary: Ship AI automation studio",
                    durationMs = 470L
                )
            )
        )
        val failedRun = WorkflowRun(
            id = "run_err",
            workflowId = "wf_2",
            workflowName = "Webhook Fetcher",
            status = "failed",
            inputText = "https://example.invalid",
            finalOutput = "",
            errorMessage = "Connection timed out",
            durationMs = 500L,
            stepCount = 1L
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                HistoryTabScreen(
                    runsState = UiState.Success(listOf(completedRun, failedRun)),
                    availableWorkflows = listOf(workflow),
                    onRerunWorkflow = { _, input -> rerunInputCaptured = input },
                    onDeleteRun = {},
                    onShowMessage = {}
                )
            }
        }

        // Verify header and both logs are rendered
        composeRule.onNodeWithText("Workflow History").assertIsDisplayed()
        composeRule.onNodeWithText("Executive Brief").assertIsDisplayed()
        composeRule.onNodeWithText("Webhook Fetcher").assertIsDisplayed()

        // Filter by Failed
        composeRule.onNodeWithTag("history_filter_failed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Webhook Fetcher").assertIsDisplayed()
        composeRule.onNodeWithText("Executive Brief").assertDoesNotExist()

        // Switch back to All and search
        composeRule.onNodeWithTag("history_filter_all").performClick()
        composeRule.onNodeWithTag("history_search_input").performTextInput("Executive")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Executive Brief").assertIsDisplayed()
        composeRule.onNodeWithText("Webhook Fetcher").assertDoesNotExist()

        // Expand card to review step execution logs, final output, and re-run button
        composeRule.onNodeWithTag("run_history_card_run_ok").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("workflow_history_list").performScrollToNode(hasText("STEP EXECUTION LOGS"))
        composeRule.onNodeWithText("STEP EXECUTION LOGS").assertIsDisplayed()
        composeRule.onNodeWithText("Point 1: AI studio launch").assertIsDisplayed()

        composeRule.onNodeWithTag("workflow_history_list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("FINAL OUTPUT").assertIsDisplayed()
        composeRule.onNodeWithTag("rerun_history_run_ok").assertIsDisplayed()
        composeRule.onNodeWithTag("rerun_history_run_ok").performClick()
        composeRule.waitForIdle()
        assertEquals("Q4 roadmap items", rerunInputCaptured)
    }
}
