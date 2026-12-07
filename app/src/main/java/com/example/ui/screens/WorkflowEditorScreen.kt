package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.StepType
import com.example.data.model.WorkflowCategories
import com.example.data.model.WorkflowJsonSerializer
import com.example.data.model.WorkflowStep
import com.example.ui.components.WorkflowBuilder
import com.example.ui.components.WorkflowJsonExportDialog
import com.example.ui.components.WorkflowJsonImportDialog
import com.example.ui.components.validateWorkflowSteps
import com.example.ui.viewmodel.EditorUiState
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowEditorScreen(
    state: EditorUiState,
    onUpdateMetadata: (name: String?, description: String?, category: String?, sampleInput: String?) -> Unit,
    onAppendEmptyStep: () -> Unit,
    onAddOrUpdateStep: (WorkflowStep, Int?) -> Unit,
    onRemoveStep: (Int) -> Unit,
    onReorderStep: (fromIndex: Int, toIndex: Int) -> Unit,
    onSuggestNextStep: () -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
    onDuplicateStep: ((Int) -> Unit)? = null,
    onExportJson: (() -> String)? = null,
    onImportJson: ((String) -> Result<*>) ? = null
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var editingStepIndex by remember { mutableStateOf<Int?>(null) }
    var showStepSheet by remember { mutableStateOf(false) }
    var showStepValidationErrors by remember(state.workflowId) { mutableStateOf(false) }
    var showExportJsonDialog by remember { mutableStateOf(false) }
    var showImportJsonDialog by remember { mutableStateOf(false) }

    val attemptSave: () -> Unit = {
        val validation = validateWorkflowSteps(state.steps)
        if (!validation.isValid) {
            showStepValidationErrors = true
            coroutineScope.launch {
                snackbarHostState.showSnackbar(
                    validation.errorMessage ?: "Every step prompt must be filled before saving."
                )
            }
        } else {
            showStepValidationErrors = false
            onSave()
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null && onExportJson != null) {
            try {
                val json = onExportJson()
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open destination file.")
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Exported workflow configuration to JSON")
                }
            } catch (e: Exception) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(e.localizedMessage ?: "Failed to export workflow JSON.")
                }
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && onImportJson != null) {
            try {
                val jsonText = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }.orEmpty()
                val res = onImportJson(jsonText)
                coroutineScope.launch {
                    if (res.isSuccess) {
                        snackbarHostState.showSnackbar("Loaded workflow configuration into builder")
                    } else {
                        snackbarHostState.showSnackbar(
                            res.exceptionOrNull()?.localizedMessage ?: "Invalid workflow JSON file."
                        )
                    }
                }
            } catch (e: Exception) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(e.localizedMessage ?: "Failed to read selected JSON file.")
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (state.isNew) "New Workflow" else "Edit Pipeline",
                            style = MaterialTheme.typography.titleLarge
                        )
                        val syncText = when {
                            state.isSaving -> "Syncing to Firestore..."
                            state.hasUnsavedChanges || state.isNew -> "Unsaved local changes"
                            else -> "Synced to Firestore"
                        }
                        Text(
                            text = syncText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.hasUnsavedChanges || state.isNew) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    Button(
                        onClick = attemptSave,
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .height(48.dp)
                            .testTag("top_save_workflow_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.errorMessage.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(
                        text = state.errorMessage,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "WORKFLOW METADATA",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (state.hasUnsavedChanges || state.isNew) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.hasUnsavedChanges || state.isNew) {
                                        Icons.Rounded.CloudSync
                                    } else {
                                        Icons.Rounded.CloudDone
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (state.hasUnsavedChanges || state.isNew) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                                Text(
                                    text = if (state.hasUnsavedChanges || state.isNew) "UNSYNCED" else "CLOUD SYNCED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.hasUnsavedChanges || state.isNew) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = state.name,
                        onValueChange = { onUpdateMetadata(it, null, null, null) },
                        label = { Text("Workflow Name") },
                        placeholder = { Text("e.g. Executive Brief & Translator") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_name_input")
                    )

                    OutlinedTextField(
                        value = state.description,
                        onValueChange = { onUpdateMetadata(null, it, null, null) },
                        label = { Text("Description") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WorkflowCategories.all.forEach { cat ->
                            FilterChip(
                                selected = state.category == cat,
                                onClick = { onUpdateMetadata(null, null, cat, null) },
                                label = { Text(cat) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.sampleInput,
                        onValueChange = { onUpdateMetadata(null, null, null, it) },
                        label = { Text("Sample Test Input") },
                        placeholder = { Text("Default text or URL to prefill when running") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (onImportJson != null || onExportJson != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (onImportJson != null) {
                                OutlinedButton(
                                    onClick = { showImportJsonDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("editor_import_json_button"),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FileOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Import JSON")
                                }
                            }
                            if (onExportJson != null) {
                                OutlinedButton(
                                    onClick = { showExportJsonDialog = true },
                                    enabled = state.steps.isNotEmpty(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("editor_export_json_button"),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export JSON")
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PIPELINE NODES (${state.steps.size}/12)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Long-press or tap arrows to reorder",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            WorkflowBuilder(
                steps = state.steps,
                onReorder = onReorderStep,
                onDeleteStep = onRemoveStep,
                onAddStep = onAppendEmptyStep,
                onUpdateStep = { idx, updated -> onAddOrUpdateStep(updated, idx) },
                onEditStep = { idx ->
                    editingStepIndex = idx
                    showStepSheet = true
                },
                onDuplicateStep = onDuplicateStep,
                showValidationErrors = showStepValidationErrors,
                onValidationChanged = { result ->
                    if (result.isValid && showStepValidationErrors) {
                        showStepValidationErrors = false
                    }
                }
            )

            OutlinedButton(
                onClick = onSuggestNextStep,
                enabled = !state.isSuggestingStep && state.steps.size < 12,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ai_suggest_step_button"),
                shape = MaterialTheme.shapes.small
            ) {
                if (state.isSuggestingStep) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Thinking...")
                } else {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("AI Suggest Next Step")
                }
            }

            Button(
                onClick = attemptSave,
                enabled = !state.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_workflow_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onSecondary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Syncing to Firestore...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Workflow", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(36.dp))
        }
    }

    if (showStepSheet) {
        val existingStep = editingStepIndex?.let { state.steps.getOrNull(it) }
        StepConfigBottomSheet(
            initialStep = existingStep,
            stepCount = state.steps.size,
            onDismiss = { showStepSheet = false },
            onSaveStep = { updatedStep ->
                onAddOrUpdateStep(updatedStep, editingStepIndex)
                showStepSheet = false
            }
        )
    }

    if (showExportJsonDialog && onExportJson != null) {
        val exportedJson = remember(
            state.name,
            state.description,
            state.category,
            state.sampleInput,
            state.steps
        ) {
            onExportJson()
        }
        WorkflowJsonExportDialog(
            workflowName = state.name,
            jsonString = exportedJson,
            onDismiss = { showExportJsonDialog = false },
            onCopied = {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Copied workflow JSON to clipboard")
                }
            },
            onSaveToFile = {
                exportJsonLauncher.launch(WorkflowJsonSerializer.suggestedFileName(state.name))
            }
        )
    }

    if (showImportJsonDialog && onImportJson != null) {
        WorkflowJsonImportDialog(
            onDismiss = { showImportJsonDialog = false },
            onImportJson = onImportJson,
            onLoadFromFile = {
                importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onImportSuccess = {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Loaded workflow configuration into builder")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StepConfigBottomSheet(
    initialStep: WorkflowStep?,
    stepCount: Int,
    onDismiss: () -> Unit,
    onSaveStep: (WorkflowStep) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedType by remember {
        mutableStateOf(initialStep?.resolvedType() ?: StepType.AI_PROMPT)
    }
    var title by remember {
        mutableStateOf(initialStep?.title ?: selectedType.displayName)
    }
    var promptTemplate by remember {
        mutableStateOf(initialStep?.promptTemplate ?: selectedType.defaultPrompt)
    }
    var systemInstruction by remember {
        mutableStateOf(initialStep?.systemInstruction ?: selectedType.defaultSystemInstruction)
    }
    var configParam by remember {
        mutableStateOf(initialStep?.configParam ?: selectedType.defaultConfigParam)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (initialStep == null) "Add Pipeline Node" else "Configure Node",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "Node Type",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StepType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = {
                            selectedType = type
                            if (initialStep == null) {
                                title = type.displayName
                                promptTemplate = type.defaultPrompt
                                systemInstruction = type.defaultSystemInstruction
                                configParam = type.defaultConfigParam
                            }
                        },
                        label = { Text("${type.badge} • ${type.displayName}") }
                    )
                }
            }

            Text(
                text = selectedType.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Node Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = configParam,
                onValueChange = { configParam = it },
                label = { Text(selectedType.configLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = promptTemplate,
                onValueChange = { promptTemplate = it },
                label = { Text(if (selectedType == StepType.HTTP_GET) "HTTPS URL Template" else "Prompt Template") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("{{input}}", "{{prev}}", "{{step_1}}").take(if (stepCount > 1) 3 else 2).forEach { token ->
                    SuggestionChip(
                        onClick = { promptTemplate = "$promptTemplate $token".trimStart() },
                        label = { Text("+ $token", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            if (selectedType != StepType.HTTP_GET && selectedType != StepType.TEXT_TRANSFORM) {
                OutlinedTextField(
                    value = systemInstruction,
                    onValueChange = { systemInstruction = it },
                    label = { Text("System Instruction") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    onSaveStep(
                        WorkflowStep(
                            stepId = initialStep?.stepId ?: "s_${UUID.randomUUID().toString().take(6)}",
                            title = title.trim().ifBlank { selectedType.displayName },
                            stepType = selectedType.name,
                            promptTemplate = promptTemplate.ifBlank { "{{prev}}" },
                            systemInstruction = systemInstruction,
                            configParam = configParam
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("confirm_step_button")
            ) {
                Text(if (initialStep == null) "Insert Node" else "Update Node")
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
