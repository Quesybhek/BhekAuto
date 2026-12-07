package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.data.model.StepRunResult
import com.example.data.model.Workflow
import com.example.data.model.WorkflowCategories
import com.example.data.model.WorkflowRun
import com.example.data.model.WorkflowTags
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class WorkflowRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun workflowsCollection(userId: String) =
        db.collection("users").document(userId).collection("workflows")

    private fun runsCollection(userId: String) =
        db.collection("users").document(userId).collection("runs")

    fun observeWorkflows(userId: String): Flow<List<Workflow>> {
        val path = "users/$userId/workflows"
        return workflowsCollection(userId)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    Workflow::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                if (error is CancellationException && error.cause == null) throw error
                handleFirestoreError(error, OperationType.LIST, path)
                throw error
            }
    }

    fun observeRuns(userId: String): Flow<List<WorkflowRun>> {
        val path = "users/$userId/runs"
        return runsCollection(userId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(40)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    WorkflowRun::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                if (error is CancellationException && error.cause == null) throw error
                handleFirestoreError(error, OperationType.LIST, path)
                throw error
            }
    }

    suspend fun getWorkflow(userId: String, workflowId: String): Result<Workflow?> {
        val docRef = workflowsCollection(userId).document(workflowId)
        return try {
            val snap = docRef.get().await()
            val workflow = snap.toObject(
                Workflow::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(workflow)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun createWorkflow(userId: String, workflow: Workflow): Result<String> {
        val safeId = workflow.id.takeIf { it.isNotBlank() && ID_REGEX.matches(it) }
            ?: "wf_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val docRef = workflowsCollection(userId).document(safeId)
        val safeCategory = if (workflow.category in WorkflowCategories.all) {
            workflow.category
        } else {
            WorkflowCategories.all.first()
        }
        val safeSteps = workflow.steps.take(12).map { it.toMap() }
        require(safeSteps.isNotEmpty()) { "Workflow must contain at least one step." }
        val safeTags = WorkflowTags.sanitizeList(workflow.tags)

        val payload = mapOf(
            "userId" to userId,
            "name" to workflow.name.trim().ifBlank { "Untitled Workflow" }.take(100),
            "description" to workflow.description.trim().take(500),
            "category" to safeCategory,
            "tags" to safeTags,
            "sampleInput" to workflow.sampleInput.take(4000),
            "steps" to safeSteps,
            "runCount" to workflow.runCount.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        return try {
            docRef.set(payload).await()
            Result.success(safeId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateWorkflow(userId: String, workflow: Workflow): Result<Unit> {
        require(workflow.id.isNotBlank()) { "Workflow ID is required for update." }
        val docRef = workflowsCollection(userId).document(workflow.id)
        val safeCategory = if (workflow.category in WorkflowCategories.all) {
            workflow.category
        } else {
            WorkflowCategories.all.first()
        }
        val safeSteps = workflow.steps.take(12).map { it.toMap() }
        require(safeSteps.isNotEmpty()) { "Workflow must contain at least one step." }
        val safeTags = WorkflowTags.sanitizeList(workflow.tags)

        val updates = mapOf(
            "name" to workflow.name.trim().ifBlank { "Untitled Workflow" }.take(100),
            "description" to workflow.description.trim().take(500),
            "category" to safeCategory,
            "tags" to safeTags,
            "sampleInput" to workflow.sampleInput.take(4000),
            "steps" to safeSteps,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        return try {
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun recordWorkflowRunStats(
        userId: String,
        workflowId: String,
        newRunCount: Long,
        status: String
    ): Result<Unit> {
        val docRef = workflowsCollection(userId).document(workflowId)
        val safeStatus = if (status == "failed") "failed" else "completed"
        val updates = mapOf(
            "runCount" to newRunCount.coerceAtLeast(0L),
            "lastRunStatus" to safeStatus,
            "lastRunAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        return try {
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteWorkflow(userId: String, workflowId: String): Result<Unit> {
        val docRef = workflowsCollection(userId).document(workflowId)
        return try {
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun createRun(userId: String, run: WorkflowRun): Result<String> {
        val safeId = run.id.takeIf { it.isNotBlank() && ID_REGEX.matches(it) }
            ?: "run_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val docRef = runsCollection(userId).document(safeId)
        val safeStatus = when (run.status) {
            "completed", "failed" -> run.status
            else -> "running"
        }

        val payload = buildMap<String, Any> {
            put("userId", userId)
            put("workflowId", run.workflowId.ifBlank { "adhoc" }.take(128))
            put("workflowName", run.workflowName.ifBlank { "Workflow" }.take(100))
            put("status", safeStatus)
            put("inputText", run.inputText.take(8000))
            put("finalOutput", run.finalOutput.take(20000))
            if (!run.errorMessage.isNullOrBlank()) {
                put("errorMessage", run.errorMessage.take(1000))
            }
            put("durationMs", run.durationMs.coerceAtLeast(0L))
            put("stepCount", run.stepCount.coerceIn(0L, 12L))
            put("stepResults", run.stepResults.take(12).map { it.toMap() })
            put("createdAt", FieldValue.serverTimestamp())
            put("updatedAt", FieldValue.serverTimestamp())
        }

        return try {
            docRef.set(payload).await()
            Result.success(safeId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun completeRun(
        userId: String,
        runId: String,
        status: String,
        finalOutput: String,
        errorMessage: String?,
        durationMs: Long,
        stepResults: List<StepRunResult>
    ): Result<Unit> {
        val docRef = runsCollection(userId).document(runId)
        val safeStatus = if (status == "failed") "failed" else "completed"
        val updates = buildMap<String, Any> {
            put("status", safeStatus)
            put("finalOutput", finalOutput.take(20000))
            if (!errorMessage.isNullOrBlank()) {
                put("errorMessage", errorMessage.take(1000))
            }
            put("durationMs", durationMs.coerceAtLeast(0L))
            put("stepResults", stepResults.take(12).map { it.toMap() })
            put("updatedAt", FieldValue.serverTimestamp())
        }

        return try {
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteRun(userId: String, runId: String): Result<Unit> {
        val docRef = runsCollection(userId).document(runId)
        return try {
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            Result.failure(e)
        }
    }

    companion object {
        private val ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
    }
}
