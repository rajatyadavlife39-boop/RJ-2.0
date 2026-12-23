package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ChatMessage
import com.example.data.MessageRole
import com.example.data.StreamUiState
import com.example.ui.RJViewModel
import com.example.ui.components.ConfirmationGateCard
import com.example.ui.components.OrbMode
import com.example.ui.components.VoiceOrb
import com.example.ui.components.WebSourceChipRow
import com.example.ui.theme.AppThemeMode

@Composable
fun RjChatScreen(
    viewModel: RJViewModel,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onOpenWakeSettings: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val isListening by viewModel.voiceEngine.isListening.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.voiceEngine.isSpeaking.collectAsStateWithLifecycle()
    val speakingMessageId by viewModel.voiceEngine.speakingMessageId.collectAsStateWithLifecycle()
    val partialText by viewModel.voiceEngine.partialText.collectAsStateWithLifecycle()
    val rmsLevel by viewModel.voiceEngine.rmsLevel.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceEngine.voiceError.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val selectedAttachment by viewModel.selectedAttachment.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val wakeSettings by viewModel.wakeSettings.collectAsStateWithLifecycle()
    val wakeRunning by viewModel.wakeServiceRunning.collectAsStateWithLifecycle()
    val wakePaused by viewModel.wakePausedForAudio.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { viewModel.attachUri(it, forcedType = "IMAGE") }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.attachUri(it) }
    }

    val messages = (messagesState as? StreamUiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size, streamingReply.length) {
        if (messages.isNotEmpty() || streamingReply.isNotEmpty()) {
            val target = (messages.size + if (streamingReply.isNotEmpty()) 1 else 0).coerceAtLeast(1) - 1
            listState.animateScrollToItem(target)
        }
    }

    val orbMode = when {
        isListening -> OrbMode.LISTENING
        isGenerating -> OrbMode.THINKING
        isSpeaking -> OrbMode.SPEAKING
        else -> OrbMode.IDLE
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Studio Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "RJ",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.width(10.dp))
                Surface(
                    onClick = onOpenWakeSettings,
                    color = when {
                        wakeRunning && wakePaused -> MaterialTheme.colorScheme.primaryContainer
                        wakeRunning -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("wake_status_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Hearing,
                            contentDescription = null,
                            tint = when {
                                wakeRunning && wakePaused -> MaterialTheme.colorScheme.primary
                                wakeRunning -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                wakeRunning && wakePaused -> stringResource(R.string.wake_status_paused)
                                wakeRunning -> stringResource(R.string.wake_status_on, wakeSettings.phrase)
                                else -> stringResource(R.string.wake_status_off)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            IconButton(
                onClick = { viewModel.toggleTheme() },
                modifier = Modifier.testTag("header_theme_toggle")
            ) {
                Icon(
                    imageVector = if (themeMode == AppThemeMode.LIGHT) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                    contentDescription = stringResource(R.string.theme_switch_cd),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Animated VoiceOrb Centerpiece
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            VoiceOrb(
                mode = orbMode,
                rmsLevel = rmsLevel,
                size = 112.dp,
                onClick = {
                    when (orbMode) {
                        OrbMode.LISTENING -> viewModel.stopVoiceListening()
                        OrbMode.SPEAKING -> viewModel.stopSpeaking()
                        OrbMode.THINKING -> Unit
                        OrbMode.IDLE -> {
                            if (hasMicPermission) {
                                viewModel.startVoiceListening()
                            } else {
                                onRequestMicPermission()
                            }
                        }
                    }
                }
            )
            Text(
                text = when (orbMode) {
                    OrbMode.LISTENING -> if (partialText.isNotBlank()) partialText else stringResource(R.string.voice_listening)
                    OrbMode.THINKING -> stringResource(R.string.voice_thinking)
                    OrbMode.SPEAKING -> stringResource(R.string.voice_speaking)
                    OrbMode.IDLE -> stringResource(R.string.voice_tap_to_speak)
                },
                style = MaterialTheme.typography.labelLarge,
                color = when (orbMode) {
                    OrbMode.LISTENING -> MaterialTheme.colorScheme.primary
                    OrbMode.SPEAKING -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (voiceError != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = voiceError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Pending Confirmation Gate Card
        AnimatedVisibility(visible = pendingConfirmation != null) {
            pendingConfirmation?.let { pending ->
                ConfirmationGateCard(
                    pending = pending,
                    onConfirm = { viewModel.confirmPendingAction() },
                    onDismiss = { viewModel.dismissPendingAction() },
                    onSelectContact = { contact, isSms, body ->
                        viewModel.selectDisambiguatedContact(contact, isSms, body)
                    },
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        // Chat Stream
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 760.dp)
        ) {
            when (val state = messagesState) {
                StreamUiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                is StreamUiState.Error -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
                is StreamUiState.Success -> {
                    if (state.data.isEmpty() && streamingReply.isBlank()) {
                        EmptyChatWelcome(
                            onSuggestionClick = { suggestion -> viewModel.sendUserInput(suggestion) }
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(state.data, key = { it.id.ifBlank { "${it.role}_${it.text.hashCode()}" } }) { msg ->
                                MessageBubble(
                                    message = msg,
                                    isCurrentlySpeaking = isSpeaking && speakingMessageId == msg.id,
                                    onSpeak = { viewModel.speakText(msg.text, msg.id) },
                                    onStopSpeak = { viewModel.stopSpeaking() },
                                    onSourceClick = onOpenUrl
                                )
                            }
                            if (streamingReply.isNotBlank()) {
                                item(key = "streaming_assistant_bubble") {
                                    MessageBubble(
                                        message = ChatMessage(
                                            id = "streaming",
                                            role = MessageRole.ASSISTANT.name,
                                            text = streamingReply
                                        ),
                                        isCurrentlySpeaking = false,
                                        onSpeak = {},
                                        onStopSpeak = {},
                                        onSourceClick = onOpenUrl
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Attachment preview bar
        AnimatedVisibility(visible = selectedAttachment != null) {
            selectedAttachment?.let { att ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp)
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (att.type == "IMAGE") {
                            AsyncImage(
                                model = Uri.parse(att.uriString),
                                contentDescription = att.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = att.name,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${att.type} • ${(att.sizeBytes / 1024).coerceAtLeast(1)} KB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewModel.clearAttachment() }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.attachment_clear_cd)
                            )
                        }
                    }
                }
            }
        }

        // Input Composer Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.testTag("attach_photo_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = stringResource(R.string.attach_photo),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = {
                        documentPicker.launch(arrayOf("application/pdf", "text/plain"))
                    },
                    modifier = Modifier.testTag("attach_file_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AttachFile,
                        contentDescription = stringResource(R.string.attach_file),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.input_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    maxLines = 3,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_input_field")
                )

                Spacer(modifier = Modifier.width(6.dp))

                if (inputText.isBlank() && selectedAttachment == null) {
                    IconButton(
                        onClick = {
                            if (isListening) viewModel.stopVoiceListening()
                            else if (hasMicPermission) viewModel.startVoiceListening()
                            else onRequestMicPermission()
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            contentColor = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("composer_mic_button")
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = "Voice input"
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            val toSend = inputText
                            inputText = ""
                            viewModel.sendUserInput(toSend)
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("composer_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.action_send)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyChatWelcome(onSuggestionClick: (String) -> Unit) {
    val suggestions = listOf(
        "YouTube kholo",
        "Aaj ka mausam batao",
        "Torch on karo",
        "7 baje alarm lagao",
        "Mera naam Yaad rakho"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(24.dp))
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_rj_hero_1797999421754),
                contentDescription = "RJ Assistant studio banner",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(18.dp)
            ) {
                Text(
                    text = "Namaste! Main RJ hoon",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Apps kholna, web search, photo/PDF summary ya reminders — bas boliye.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.86f)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            suggestions.forEach { prompt ->
                AssistChip(
                    onClick = { onSuggestionClick(prompt) },
                    label = { Text(prompt) }
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    isCurrentlySpeaking: Boolean,
    onSpeak: () -> Unit,
    onStopSpeak: () -> Unit,
    onSourceClick: (String) -> Unit
) {
    val isUser = message.role == MessageRole.USER.name
    val bubbleColor = when {
        message.safetyFlag -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val textColor = when {
        message.safetyFlag -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 20.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 20.dp
            ),
            border = if (message.safetyFlag) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
            } else null,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (message.safetyFlag) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.safety_blocked_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                if (message.attachmentName.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        Icon(
                            imageVector = if (message.attachmentType == "IMAGE") Icons.Rounded.Image else Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = message.attachmentName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor
                )

                if (message.actionSummary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = message.actionSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (!isUser && message.id != "streaming") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        IconButton(
                            onClick = { if (isCurrentlySpeaking) onStopSpeak() else onSpeak() },
                            modifier = Modifier.testTag("message_speak_button")
                        ) {
                            Icon(
                                imageVector = if (isCurrentlySpeaking) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                                contentDescription = if (isCurrentlySpeaking) "Stop speaking" else "Speak reply",
                                tint = if (isCurrentlySpeaking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        if (message.webSources.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            WebSourceChipRow(
                sources = message.webSources,
                onSourceClick = onSourceClick
            )
        }
    }
}
