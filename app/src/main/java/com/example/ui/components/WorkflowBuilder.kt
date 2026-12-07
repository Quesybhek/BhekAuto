package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.model.StepType
import com.example.data.model.WorkflowStep
import com.example.ui.theme.BhekAutoTheme
import kotlin.math.roundToInt

data class WorkflowValidationResult(
    val isValid: Boolean,
    val emptyPromptStepIndices: Set<Int>,
    val errorMessage: String?
)

fun validateWorkflowSteps(steps: List<WorkflowStep>): WorkflowValidationResult {
    if (steps.isEmpty()) {
        return WorkflowValidationResult(
            isValid = false,
            emptyPromptStepIndices = emptySet(),
            errorMessage = "Add at least one step before saving."
        )
    }
    val emptyIndices = steps.mapIndexedNotNull { index, step ->
        if (step.promptTemplate.isBlank()) index else null
    }
    if (emptyIndices.isNotEmpty()) {
        val stepLabels = emptyIndices.joinToString(", ") { "Step ${it + 1}" }
        val message = if (emptyIndices.size == 1) {
            "$stepLabels prompt cannot be empty. Enter a prompt before saving."
        } else {
            "Empty prompts in $stepLabels. Enter a prompt for every step before saving."
        }
        return WorkflowValidationResult(
            isValid = false,
            emptyPromptStepIndices = emptyIndices.toSet(),
            errorMessage = message
        )
    }
    return WorkflowValidationResult(
        isValid = true,
        emptyPromptStepIndices = emptySet(),
        errorMessage = null
    )
}

/**
 * Displays an ordered list of workflow steps (each representing a Gemini prompt or pipeline node),
 * allowing users to append new empty prompt configuration blocks, edit prompts inline,
 * duplicate steps, reorder steps via drag-and-drop or move-up/move-down buttons, or delete steps.
 */
@Composable
fun WorkflowBuilder(
    steps: List<WorkflowStep>,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    onDeleteStep: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    onAddStep: (() -> Unit)? = null,
    onUpdateStep: ((index: Int, updated: WorkflowStep) -> Unit)? = null,
    onEditStep: ((index: Int) -> Unit)? = null,
    onDuplicateStep: ((index: Int) -> Unit)? = null,
    maxSteps: Int = 12,
    allowDeleteLastStep: Boolean = false,
    showValidationErrors: Boolean = false,
    onValidationChanged: ((WorkflowValidationResult) -> Unit)? = null
) {
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var averageItemHeightPx by remember { mutableIntStateOf(160) }
    val validation = validateWorkflowSteps(steps)

    LaunchedEffect(validation) {
        onValidationChanged?.invoke(validation)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
            )
            .testTag("workflow_builder_list"),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        if (showValidationErrors && !validation.isValid && validation.errorMessage != null) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .testTag("workflow_builder_validation_error")
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Validation error",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = validation.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        if (steps.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workflow_builder_empty")
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "No Gemini prompt steps yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tap Add Step below to start chaining prompts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            steps.forEachIndexed { index, step ->
                key(step.stepId) {
                    val isDragging = draggingIndex == index
                    val canDelete = allowDeleteLastStep || steps.size > 1

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 10f else 0f)
                            .offset {
                                IntOffset(
                                    x = 0,
                                    y = if (isDragging) dragOffsetY.roundToInt() else 0
                                )
                            }
                            .graphicsLayer {
                                if (isDragging) {
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                    alpha = 0.94f
                                }
                            }
                            .onSizeChanged { size ->
                                if (size.height > 0) {
                                    averageItemHeightPx = size.height
                                }
                            }
                    ) {
                        WorkflowStepCard(
                            index = index,
                            totalSteps = steps.size,
                            step = step,
                            isDragging = isDragging,
                            canDelete = canDelete,
                            canDuplicate = steps.size < maxSteps,
                            showValidationError = showValidationErrors,
                            onMoveUp = {
                                if (index > 0) onReorder(index, index - 1)
                            },
                            onMoveDown = {
                                if (index < steps.lastIndex) onReorder(index, index + 1)
                            },
                            onUpdateStep = onUpdateStep?.let { update ->
                                { updatedStep -> update(index, updatedStep) }
                            },
                            onEdit = onEditStep?.let { edit -> { edit(index) } },
                            onDuplicate = onDuplicateStep?.let { duplicate -> { duplicate(index) } },
                            onDelete = { onDeleteStep(index) },
                            dragModifier = Modifier.pointerInput(index, steps.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingIndex = index
                                        dragOffsetY = 0f
                                    },
                                    onDragEnd = {
                                        draggingIndex = null
                                        dragOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        draggingIndex = null
                                        dragOffsetY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val activeIdx = draggingIndex ?: return@detectDragGesturesAfterLongPress
                                        dragOffsetY += dragAmount.y
                                        val threshold = (averageItemHeightPx * 0.55f).coerceAtLeast(64f)
                                        if (dragOffsetY > threshold && activeIdx < steps.lastIndex) {
                                            onReorder(activeIdx, activeIdx + 1)
                                            draggingIndex = activeIdx + 1
                                            dragOffsetY -= averageItemHeightPx
                                        } else if (dragOffsetY < -threshold && activeIdx > 0) {
                                            onReorder(activeIdx, activeIdx - 1)
                                            draggingIndex = activeIdx - 1
                                            dragOffsetY += averageItemHeightPx
                                        }
                                    }
                                )
                            }
                        )
                    }

                    if (index < steps.lastIndex) {
                        StepPipelineConnector()
                    }
                }
            }
        }

        if (onAddStep != null) {
            if (steps.isNotEmpty()) {
                StepPipelineConnector()
            } else {
                Spacer(modifier = Modifier.height(12.dp))
            }

            OutlinedButton(
                onClick = onAddStep,
                enabled = steps.size < maxSteps,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("workflow_builder_add_step_button"),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    1.dp,
                    if (steps.size < maxSteps) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    }
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (steps.size < maxSteps) "Add Step" else "Maximum $maxSteps Steps Reached",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkflowStepCard(
    index: Int,
    totalSteps: Int,
    step: WorkflowStep,
    isDragging: Boolean,
    canDelete: Boolean,
    canDuplicate: Boolean,
    showValidationError: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onUpdateStep: ((WorkflowStep) -> Unit)?,
    onEdit: (() -> Unit)?,
    onDuplicate: (() -> Unit)?,
    onDelete: () -> Unit,
    dragModifier: Modifier
) {
    val type = step.resolvedType()
    var editedToBlank by remember(step.stepId) { mutableStateOf(false) }
    val isPromptInvalid = (showValidationError || editedToBlank) && step.promptTemplate.isBlank()
    val borderColor = when {
        isDragging -> MaterialTheme.colorScheme.primary
        isPromptInvalid -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isDragging) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(if (isDragging || isPromptInvalid) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("workflow_step_card_$index")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = dragModifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("drag_step_handle_$index"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = "Long press and drag to reorder step ${index + 1}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${(index + 1).toString().padStart(2, '0')} ${type.badge}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Text(
                        text = step.title.ifBlank { "Step ${index + 1}" },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (onDuplicate != null) {
                        TextButton(
                            onClick = onDuplicate,
                            enabled = canDuplicate,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("duplicate_step_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Duplicate step ${index + 1}",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Duplicate",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onMoveUp,
                            enabled = index > 0,
                            modifier = Modifier.testTag("move_step_up_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "Move step ${index + 1} up"
                            )
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = index < totalSteps - 1,
                            modifier = Modifier.testTag("move_step_down_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Move step ${index + 1} down"
                            )
                        }
                        if (onEdit != null) {
                            IconButton(
                                onClick = onEdit,
                                modifier = Modifier.testTag("edit_step_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Configure step ${index + 1}",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = onDelete,
                            enabled = canDelete,
                            modifier = Modifier.testTag("delete_step_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete step ${index + 1}",
                                tint = if (canDelete) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                }
                            )
                        }
                    }
                }
            }

            if (onUpdateStep != null) {
                // Inline editable prompt configuration block
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("prompt_config_block_$index"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = step.promptTemplate,
                        onValueChange = { newPrompt ->
                            editedToBlank = newPrompt.isBlank()
                            onUpdateStep(step.copy(promptTemplate = newPrompt))
                        },
                        label = {
                            Text(
                                text = if (type == StepType.HTTP_GET) "HTTPS URL" else "GEMINI PROMPT",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        placeholder = {
                            Text("Enter Gemini prompt (use {{input}} or {{prev}})...")
                        },
                        isError = isPromptInvalid,
                        minLines = 2,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("step_prompt_input_$index"),
                        shape = MaterialTheme.shapes.small,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            errorBorderColor = MaterialTheme.colorScheme.error
                        )
                    )

                    if (isPromptInvalid) {
                        Text(
                            text = if (type == StepType.HTTP_GET) {
                                "HTTPS URL cannot be empty"
                            } else {
                                "Prompt input cannot be empty"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("step_prompt_error_$index")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val tokens = if (index > 0) {
                            listOf("{{input}}", "{{prev}}", "{{step_1}}")
                        } else {
                            listOf("{{input}}")
                        }
                        tokens.forEach { token ->
                            SuggestionChip(
                                onClick = {
                                    val updated = if (step.promptTemplate.isBlank()) {
                                        token
                                    } else {
                                        "${step.promptTemplate} $token"
                                    }
                                    editedToBlank = updated.isBlank()
                                    onUpdateStep(step.copy(promptTemplate = updated))
                                },
                                label = {
                                    Text(
                                        text = "+ $token",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (isPromptInvalid) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    modifier = Modifier.testTag("prompt_config_block_$index")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "GEMINI PROMPT",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPromptInvalid) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                        Text(
                            text = if (isPromptInvalid) {
                                "Prompt input cannot be empty"
                            } else {
                                step.promptTemplate.ifBlank { "Empty prompt — tap to configure" }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                isPromptInvalid -> MaterialTheme.colorScheme.error
                                step.promptTemplate.isBlank() -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (isPromptInvalid) {
                                Modifier.testTag("step_prompt_error_$index")
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepPipelineConnector() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(8.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(8.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun WorkflowBuilderPreview() {
    BhekAutoTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            WorkflowBuilder(
                steps = listOf(
                    WorkflowStep(
                        stepId = "p1",
                        title = "Summarize Notes",
                        stepType = StepType.AI_SUMMARIZE.name,
                        promptTemplate = "Summarize key decisions and owners from:\n{{input}}"
                    ),
                    WorkflowStep(
                        stepId = "p2",
                        title = "Step 2",
                        stepType = StepType.AI_PROMPT.name,
                        promptTemplate = ""
                    )
                ),
                onReorder = { _, _ -> },
                onDeleteStep = {},
                onAddStep = {},
                onUpdateStep = { _, _ -> },
                onEditStep = {},
                onDuplicateStep = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
