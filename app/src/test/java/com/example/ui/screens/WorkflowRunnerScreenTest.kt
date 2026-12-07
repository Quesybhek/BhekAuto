package com.example.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.model.StepType
import com.example.data.model.Workflow
import com.example.data.model.WorkflowStep
import com.example.ui.theme.BhekAutoTheme
import com.example.ui.viewmodel.LiveNodeExecution
import com.example.ui.viewmodel.NodeExecStatus
import com.example.ui.viewmodel.RunnerUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkflowRunnerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun runWorkflow_displaysRunButtonContextFlowAndCapturedStepOutputs() {
        var executed = false
        val step1 = WorkflowStep(
            stepId = "s1",
            title = "Extract Key Points",
            stepType = StepType.AI_SUMMARIZE.name,
            promptTemplate = "Summarize: {{input}}"
        )
        val step2 = WorkflowStep(
            stepId = "s2",
            title = "Translate Output",
            stepType = StepType.AI_TRANSLATE.name,
            promptTemplate = "Translate: {{prev}}"
        )
        val workflow = Workflow(
            id = "wf_1",
            name = "Brief & Translate",
            category = "Productivity",
            sampleInput = "Launch Friday",
            steps = listOf(step1, step2)
        )
        val state = RunnerUiState(
            workflow = workflow,
            inputText = "Launch Friday",
            isRunning = false,
            nodeStates = listOf(
                LiveNodeExecution(
                    step = step1,
                    status = NodeExecStatus.COMPLETED,
                    output = "- Launch Friday",
                    durationMs = 310L,
                    contextSource = "Context: Initial workflow input"
                ),
                LiveNodeExecution(
                    step = step2,
                    status = NodeExecStatus.COMPLETED,
                    output = "- Lanzamiento el viernes",
                    durationMs = 290L,
                    contextSource = "Context: Output from Step 1"
                )
            ),
            finalOutput = "- Lanzamiento el viernes",
            totalDurationMs = 600L
        )

        composeRule.setContent {
            BhekAutoTheme(darkTheme = true) {
                WorkflowRunnerScreen(
                    state = state,
                    onUpdateInput = {},
                    onUpdateImage = {},
                    onLoadSample = {},
                    onExecute = { executed = true },
                    onEditWorkflow = {},
                    onShowMessage = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("Run Workflow").assertIsDisplayed()
        composeRule.onNodeWithTag("execute_pipeline_button").performClick()
        assertTrue(executed)

        composeRule.onNodeWithTag("runner_lazy_list").performScrollToNode(hasText("Context: Initial workflow input"))
        composeRule.onNodeWithText("Context: Initial workflow input").assertIsDisplayed()
        composeRule.onNodeWithText("- Launch Friday").assertIsDisplayed()

        composeRule.onNodeWithTag("runner_lazy_list").performScrollToNode(hasText("FINAL DELIVERABLE"))
        composeRule.onNodeWithText("Context: Output from Step 1").assertIsDisplayed()
        composeRule.onNodeWithText("FINAL DELIVERABLE").assertIsDisplayed()
    }
}
