package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.AutoAwesomeMosaic
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ai.WorkflowAiEngine
import com.example.auth.attemptAutoSignIn
import com.example.auth.authStateFlow
import com.example.auth.signOutUser
import com.example.core.configureAppCheck
import com.example.data.model.Workflow
import com.example.data.model.WorkflowJsonSerializer
import com.example.data.repository.WorkflowRepository
import com.example.ui.components.WorkflowJsonExportDialog
import com.example.ui.components.WorkflowJsonImportDialog
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HistoryTabScreen
import com.example.ui.screens.TemplatesTabScreen
import com.example.ui.screens.WorkflowEditorScreen
import com.example.ui.screens.WorkflowRunnerScreen
import com.example.ui.screens.WorkflowsTabScreen
import com.example.ui.theme.BhekAutoTheme
import com.example.ui.viewmodel.BhekAutoViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

const val ROUTE_HOME = "home"
const val ROUTE_EDITOR = "editor"
const val ROUTE_RUNNER = "runner"

private enum class HomeTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    WORKFLOWS("Studio", Icons.Rounded.Hub, Icons.Outlined.Hub),
    TEMPLATES("Blueprints", Icons.Rounded.AutoAwesomeMosaic, Icons.Outlined.AutoAwesomeMosaic),
    HISTORY("History", Icons.Rounded.History, Icons.Outlined.History)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before rendering UI or creating ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            var isDarkTheme by rememberSaveable { mutableStateOf(true) }
            BhekAutoTheme(darkTheme = isDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppRoot(
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = { isDarkTheme = !isDarkTheme }
                    )
                }
            }
        }
    }
}

@Composable
fun AppRoot(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit
) {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = this
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            val viewModel: BhekAutoViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        BhekAutoViewModel(
                            repository = WorkflowRepository(db),
                            aiEngine = WorkflowAiEngine(),
                            currentUserId = user.uid
                        )
                    }
                }
            )
            BhekAutoAppNavigation(
                viewModel = viewModel,
                userDisplayName = user.displayName ?: user.email ?: "BhekAuto User",
                userEmail = user.email.orEmpty(),
                isDarkTheme = isDarkTheme,
                onToggleTheme = onToggleTheme,
                onSignOut = { scope ->
                    signOutUser(credentialManager = credentialManager, scope = scope)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BhekAutoAppNavigation(
    viewModel: BhekAutoViewModel,
    userDisplayName: String,
    userEmail: String,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSignOut: (kotlinx.coroutines.CoroutineScope) -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val workflowsState by viewModel.workflowsState.collectAsStateWithLifecycle()
    val runsState by viewModel.runsState.collectAsStateWithLifecycle()
    val aiBuilderState by viewModel.aiBuilderState.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val runnerState by viewModel.runnerState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.WORKFLOWS) }
    var workflowToDelete by remember { mutableStateOf<Workflow?>(null) }
    var workflowPendingExport by remember { mutableStateOf<Workflow?>(null) }
    var studioExportDialogWorkflow by remember { mutableStateOf<Workflow?>(null) }
    var showStudioImportDialog by remember { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }

    val studioImportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val jsonText = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                viewModel.importWorkflowFromJson(jsonText)
                    .onSuccess {
                        navController.navigate(ROUTE_EDITOR)
                    }
            } catch (e: Exception) {
                viewModel.showStatusMessage(e.localizedMessage ?: "Failed to read workflow JSON file.")
            }
        }
    }

    val studioExportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val wf = workflowPendingExport
        workflowPendingExport = null
        if (uri != null && wf != null) {
            try {
                val json = viewModel.exportWorkflowJson(wf)
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open destination file.")
                viewModel.showStatusMessage("Exported \"${wf.name}\" to JSON")
            } catch (e: Exception) {
                viewModel.showStatusMessage(e.localizedMessage ?: "Failed to export workflow JSON.")
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME
    ) {
        composable(ROUTE_HOME) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavRail = maxWidth >= 600.dp

                Row(modifier = Modifier.fillMaxSize()) {
                    if (useNavRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            Spacer(modifier = Modifier.height(16.dp))
                            HomeTab.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = selectedTab == tab,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selectedTab == tab) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) }
                                )
                            }
                        }
                    }

                    Scaffold(
                        modifier = Modifier.weight(1f),
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            TopAppBar(
                                title = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.img_bhekauto_icon),
                                            contentDescription = "BhekAuto icon",
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(10.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                        Column {
                                            Text(
                                                text = "BhekAuto",
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                            Text(
                                                text = "Automation Studio",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                },
                                actions = {
                                    IconButton(
                                        onClick = onToggleTheme,
                                        modifier = Modifier.testTag("toggle_theme_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                            contentDescription = "Toggle theme"
                                        )
                                    }
                                    TextButton(
                                        onClick = { showAccountDialog = true },
                                        modifier = Modifier.testTag("account_button")
                                    ) {
                                        Text(
                                            text = userDisplayName.substringBefore(" ").take(12),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.background
                                )
                            )
                        },
                        floatingActionButton = {
                            if (selectedTab == HomeTab.WORKFLOWS) {
                                ExtendedFloatingActionButton(
                                    onClick = {
                                        viewModel.startNewWorkflowEditor()
                                        navController.navigate(ROUTE_EDITOR)
                                    },
                                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                    text = { Text("New Flow") },
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.testTag("new_workflow_fab")
                                )
                            }
                        },
                        bottomBar = {
                            if (!useNavRail) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    windowInsets = WindowInsets.navigationBars
                                ) {
                                    HomeTab.entries.forEach { tab ->
                                        NavigationBarItem(
                                            selected = selectedTab == tab,
                                            onClick = { selectedTab = tab },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selectedTab == tab) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = tab.label
                                                )
                                            },
                                            label = { Text(tab.label) },
                                            modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 840.dp)
                            ) {
                                val totalRuns = (runsState as? UiState.Success)?.data?.size ?: 0
                                when (selectedTab) {
                                    HomeTab.WORKFLOWS -> WorkflowsTabScreen(
                                        workflowsState = workflowsState,
                                        aiBuilderState = aiBuilderState,
                                        totalRunsCount = totalRuns,
                                        onGenerateWithAi = { idea ->
                                            viewModel.generateWorkflowWithAi(idea) { newId ->
                                                val created = (workflowsState as? UiState.Success)
                                                    ?.data?.firstOrNull { it.id == newId }
                                                if (created != null) {
                                                    viewModel.prepareRunner(created)
                                                    navController.navigate(ROUTE_RUNNER)
                                                }
                                            }
                                        },
                                        onClearAiError = viewModel::clearAiBuilderError,
                                        onRunWorkflow = { wf ->
                                            viewModel.prepareRunner(wf)
                                            navController.navigate(ROUTE_RUNNER)
                                        },
                                        onEditWorkflow = { wf ->
                                            viewModel.openWorkflowInEditor(wf)
                                            navController.navigate(ROUTE_EDITOR)
                                        },
                                        onDeleteWorkflow = { wf -> workflowToDelete = wf },
                                        onCreateBlankWorkflow = {
                                            viewModel.startNewWorkflowEditor()
                                            navController.navigate(ROUTE_EDITOR)
                                        },
                                        onBrowseTemplates = { selectedTab = HomeTab.TEMPLATES },
                                        onImportJsonClick = {
                                            showStudioImportDialog = true
                                        },
                                        onExportWorkflow = { wf ->
                                            studioExportDialogWorkflow = wf
                                        }
                                    )

                                    HomeTab.TEMPLATES -> TemplatesTabScreen(
                                        onCloneTemplate = { template ->
                                            viewModel.cloneTemplate(template) { newId ->
                                                viewModel.prepareRunner(template.copy(id = newId))
                                                navController.navigate(ROUTE_RUNNER)
                                            }
                                        }
                                    )

                                    HomeTab.HISTORY -> HistoryTabScreen(
                                        runsState = runsState,
                                        availableWorkflows = (workflowsState as? UiState.Success)?.data.orEmpty(),
                                        onRerunWorkflow = { workflow, input ->
                                            viewModel.prepareRunner(workflow, prefillInput = input)
                                            navController.navigate(ROUTE_RUNNER)
                                        },
                                        onDeleteRun = viewModel::deleteRun,
                                        onShowMessage = { msg ->
                                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        composable(ROUTE_EDITOR) {
            WorkflowEditorScreen(
                state = editorState,
                onUpdateMetadata = viewModel::updateEditorMetadata,
                onAppendEmptyStep = viewModel::appendEmptyStep,
                onAddOrUpdateStep = viewModel::addOrUpdateStep,
                onRemoveStep = viewModel::removeStep,
                onReorderStep = viewModel::reorderStep,
                onSuggestNextStep = viewModel::suggestNextStepWithAi,
                onSave = {
                    viewModel.saveEditedWorkflow {
                        navController.popBackStack()
                    }
                },
                onBack = { navController.popBackStack() },
                onDuplicateStep = viewModel::duplicateStep,
                onExportJson = viewModel::exportEditorWorkflowJson,
                onImportJson = viewModel::importWorkflowFromJson
            )
        }

        composable(ROUTE_RUNNER) {
            WorkflowRunnerScreen(
                state = runnerState,
                onUpdateInput = viewModel::updateRunnerInput,
                onUpdateImage = viewModel::updateRunnerImage,
                onLoadSample = viewModel::loadSampleInputIntoRunner,
                onExecute = viewModel::executePipeline,
                onEditWorkflow = { wf ->
                    viewModel.openWorkflowInEditor(wf)
                    navController.navigate(ROUTE_EDITOR)
                },
                onShowMessage = { msg ->
                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                },
                onBack = { navController.popBackStack() }
            )
        }
    }

    val pendingDelete = workflowToDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { workflowToDelete = null },
            title = { Text("Delete workflow?") },
            text = { Text("Remove \"${pendingDelete.name}\" from your cloud studio? Existing run logs will be preserved.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteWorkflow(pendingDelete)
                        workflowToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { workflowToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAccountDialog) {
        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            title = { Text("BhekAuto Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(userDisplayName, style = MaterialTheme.typography.titleMedium)
                    if (userEmail.isNotBlank()) {
                        Text(
                            userEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Workflows and run traces are synced privately to your Firestore workspace.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccountDialog = false
                        onSignOut(coroutineScope)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sign Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccountDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    val studioExportTarget = studioExportDialogWorkflow
    if (studioExportTarget != null) {
        val exportedJson = remember(studioExportTarget) {
            viewModel.exportWorkflowJson(studioExportTarget)
        }
        WorkflowJsonExportDialog(
            workflowName = studioExportTarget.name,
            jsonString = exportedJson,
            onDismiss = { studioExportDialogWorkflow = null },
            onCopied = {
                viewModel.showStatusMessage("Copied \"${studioExportTarget.name}\" JSON to clipboard")
            },
            onSaveToFile = {
                workflowPendingExport = studioExportTarget
                studioExportJsonLauncher.launch(
                    WorkflowJsonSerializer.suggestedFileName(studioExportTarget.name)
                )
            }
        )
    }

    if (showStudioImportDialog) {
        WorkflowJsonImportDialog(
            onDismiss = { showStudioImportDialog = false },
            onImportJson = viewModel::importWorkflowFromJson,
            onLoadFromFile = {
                studioImportJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onImportSuccess = {
                navController.navigate(ROUTE_EDITOR)
            }
        )
    }
}
