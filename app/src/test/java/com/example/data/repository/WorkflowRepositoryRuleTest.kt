package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.example.data.model.StepRunResult
import com.example.data.model.StepType
import com.example.data.model.Workflow
import com.example.data.model.WorkflowRun
import com.example.data.model.WorkflowStep
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class WorkflowRepositoryRuleTest : FirestoreEmulatorTestBase() {

    private fun sampleWorkflow(userId: String) = Workflow(
        id = "wf_${UUID.randomUUID().toString().replace("-", "").take(12)}",
        userId = userId,
        name = "Test Automation",
        description = "Summarizes and formats text",
        category = "Productivity",
        tags = listOf("Draft", "Utility"),
        sampleInput = "Sample input text",
        steps = listOf(
            WorkflowStep(
                stepId = "s1",
                title = "Summarize",
                stepType = StepType.AI_SUMMARIZE.name,
                promptTemplate = "Summarize: {{input}}",
                systemInstruction = "Concise",
                configParam = "bullets"
            )
        ),
        runCount = 0L
    )

    @Test
    fun createAndObserveWorkflow_authenticatedOwner_succeeds() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = WorkflowRepository(firestore)
        val wf = sampleWorkflow(uid)

        val createResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.createWorkflow(uid, wf)
        }
        assertTrue("Expected workflow creation to succeed: ${createResult.exceptionOrNull()}", createResult.isSuccess)
        val createdId = createResult.getOrThrow()
        assertEquals(wf.id, createdId)

        val workflows = withTimeout(FLOW_TIMEOUT_MS) {
            repository.observeWorkflows(uid).first { list -> list.any { it.id == createdId } }
        }
        val fetched = workflows.first { it.id == createdId }
        assertEquals("Test Automation", fetched.name)
        assertEquals(listOf("Draft", "Utility"), fetched.tags)
        assertEquals(1, fetched.steps.size)
    }

    @Test
    fun updateWorkflowAndRecordRunStats_authenticatedOwner_succeeds() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = WorkflowRepository(firestore)
        val wf = sampleWorkflow(uid)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.createWorkflow(uid, wf).getOrThrow()
        }

        val editResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.updateWorkflow(uid, wf.copy(name = "Updated Engine"))
        }
        assertTrue("Edit workflow should succeed: ${editResult.exceptionOrNull()}", editResult.isSuccess)

        val statsResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.recordWorkflowRunStats(uid, wf.id, 1L, "completed")
        }
        assertTrue("Record stats should succeed: ${statsResult.exceptionOrNull()}", statsResult.isSuccess)
    }

    @Test
    fun saveWorkflow_updatedAndReorderedSteps_persistsAndSyncsFromFirestore() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = WorkflowRepository(firestore)
        val wf = sampleWorkflow(uid)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.createWorkflow(uid, wf).getOrThrow()
        }

        val appendedStep = WorkflowStep(
            stepId = "s2",
            title = "Translate Spanish",
            stepType = StepType.AI_TRANSLATE.name,
            promptTemplate = "Translate: {{prev}}",
            systemInstruction = "Natural Spanish",
            configParam = "Spanish"
        )
        val reorderedSteps = listOf(appendedStep, wf.steps.first())

        val saveResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.updateWorkflow(uid, wf.copy(tags = listOf("Production"), steps = reorderedSteps))
        }
        assertTrue("Save workflow steps should succeed: ${saveResult.exceptionOrNull()}", saveResult.isSuccess)

        val syncedWorkflows = withTimeout(FLOW_TIMEOUT_MS) {
            repository.observeWorkflows(uid).first { list ->
                val item = list.firstOrNull { it.id == wf.id }
                item != null && item.steps.size == 2 && item.steps.first().stepId == "s2"
            }
        }
        val synced = syncedWorkflows.first { it.id == wf.id }
        assertEquals(2, synced.steps.size)
        assertEquals("s2", synced.steps[0].stepId)
        assertEquals("s1", synced.steps[1].stepId)
        assertEquals(listOf("Production"), synced.tags)
    }

    @Test
    fun createAndCompleteRun_terminalStateLocking_enforced() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = WorkflowRepository(firestore)
        val runId = "run_${UUID.randomUUID().toString().replace("-", "").take(12)}"

        val run = WorkflowRun(
            id = runId,
            userId = uid,
            workflowId = "wf_1",
            workflowName = "Test Automation",
            status = "running",
            inputText = "Hello",
            finalOutput = "",
            durationMs = 0L,
            stepCount = 1L,
            stepResults = emptyList()
        )

        val createRunResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.createRun(uid, run)
        }
        assertTrue("Create run should succeed: ${createRunResult.exceptionOrNull()}", createRunResult.isSuccess)

        val completeResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.completeRun(
                userId = uid,
                runId = runId,
                status = "completed",
                finalOutput = "Done output",
                errorMessage = null,
                durationMs = 820L,
                stepResults = listOf(
                    StepRunResult(
                        stepId = "s1",
                        stepTitle = "Summarize",
                        stepType = StepType.AI_SUMMARIZE.name,
                        status = "completed",
                        output = "Done output",
                        durationMs = 820L
                    )
                )
            )
        }
        assertTrue("Complete run should succeed: ${completeResult.exceptionOrNull()}", completeResult.isSuccess)

        // Attempting to mutate a terminal ('completed') run must fail with PERMISSION_DENIED
        val tamperResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.completeRun(
                userId = uid,
                runId = runId,
                status = "failed",
                finalOutput = "Tampered",
                errorMessage = "Fake error",
                durationMs = 100L,
                stepResults = emptyList()
            )
        }
        assertTrue("Updating terminal run must fail", tamperResult.isFailure)
        val fsErr = tamperResult.exceptionOrNull()?.unwrapFirestoreException()
        assertNotNull("Expected FirebaseFirestoreException", fsErr)
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, fsErr?.code)
    }

    @Test
    fun observeRuns_persistsMultipleExecutionOutputs_andDeletesCleanly() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = WorkflowRepository(firestore)
        val run1Id = "run_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val run2Id = "run_${UUID.randomUUID().toString().replace("-", "").take(12)}"

        val run1 = WorkflowRun(
            id = run1Id,
            userId = uid,
            workflowId = "wf_hist_1",
            workflowName = "Executive Summary Flow",
            status = "completed",
            inputText = "Quarter 4 metrics notes",
            finalOutput = "Executive brief generated.",
            durationMs = 1240L,
            stepCount = 2L,
            stepResults = listOf(
                StepRunResult("s1", "Extract", StepType.AI_SUMMARIZE.name, "completed", "Bullet summary", 600L),
                StepRunResult("s2", "Format", StepType.AI_PROMPT.name, "completed", "Executive brief generated.", 640L)
            )
        )
        val run2 = WorkflowRun(
            id = run2Id,
            userId = uid,
            workflowId = "wf_hist_2",
            workflowName = "API Fetch Flow",
            status = "failed",
            inputText = "https://bad.invalid",
            finalOutput = "",
            errorMessage = "HTTP 502 Bad Gateway",
            durationMs = 310L,
            stepCount = 1L,
            stepResults = listOf(
                StepRunResult("s1", "Fetch", StepType.HTTP_GET.name, "failed", "HTTP 502 Bad Gateway", 310L)
            )
        )

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.createRun(uid, run1).getOrThrow()
            repository.createRun(uid, run2).getOrThrow()
        }

        val observed = withTimeout(FLOW_TIMEOUT_MS) {
            repository.observeRuns(uid).first { list ->
                list.any { it.id == run1Id } && list.any { it.id == run2Id }
            }
        }
        val fetchedRun1 = observed.first { it.id == run1Id }
        assertEquals("Executive Summary Flow", fetchedRun1.workflowName)
        assertEquals("Executive brief generated.", fetchedRun1.finalOutput)
        assertEquals(2, fetchedRun1.stepResults.size)

        val deleteRes = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.deleteRun(uid, run2Id)
        }
        assertTrue("Expected deleteRun to succeed: ${deleteRes.exceptionOrNull()}", deleteRes.isSuccess)
    }

    @Test
    fun crossUserAccess_deniedWithPermissionDenied() = runBlocking {
        val aliceUid = signInTestUser(ALICE_EMAIL)
        val aliceRepo = WorkflowRepository(firestore)
        val wf = sampleWorkflow(aliceUid)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            aliceRepo.createWorkflow(aliceUid, wf).getOrThrow()
        }

        signInTestUser(BOB_EMAIL)
        val bobRepo = WorkflowRepository(firestore)
        val readResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.getWorkflow(aliceUid, wf.id)
        }
        assertTrue("Cross-user read must fail", readResult.isFailure)
        val fsErr = readResult.exceptionOrNull()?.unwrapFirestoreException()
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, fsErr?.code)
    }

    @Test
    fun observeWorkflows_unauthenticatedUser_failsWithPermissionDenied() = runBlocking {
        auth.signOut()
        val repository = WorkflowRepository(firestore)

        var caught: Throwable? = null
        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                repository.observeWorkflows("some_user_id").first()
            }
        } catch (t: Throwable) {
            caught = t
        }
        assertNotNull("Expected PERMISSION_DENIED for unauthenticated caller", caught)
        val fsErr = caught?.unwrapFirestoreException()
        assertNotNull("Expected nested FirebaseFirestoreException, got $caught", fsErr)
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, fsErr?.code)
    }

    private companion object {
        const val ALICE_EMAIL = "alice@bhekauto.test"
        const val BOB_EMAIL = "bob@bhekauto.test"
        const val DEFAULT_TIMEOUT_MS = 5000L
        const val FLOW_TIMEOUT_MS = 3000L
    }
}
