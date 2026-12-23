package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.CommandRouter
import com.example.ai.GeminiAssistantEngine
import com.example.ai.LocalIntent
import com.example.core.LocalWakeSettings
import com.example.core.PreferencesStore
import com.example.core.SafetyGuard
import com.example.data.AssistantLanguage
import com.example.data.AttachmentPayload
import com.example.data.ChatMessage
import com.example.data.ContactMatch
import com.example.data.MemoryCategory
import com.example.data.MemoryItem
import com.example.data.MemorySource
import com.example.data.MessageRole
import com.example.data.PendingConfirmation
import com.example.data.RJRepository
import com.example.data.ReminderItem
import com.example.data.StreamUiState
import com.example.data.UserProfile
import com.example.phone.PhoneActionExecutor
import com.example.ui.theme.AppThemeMode
import com.example.voice.VoiceEngine
import com.example.voice.WakeWordEventBus
import com.example.voice.WakeWordService
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RJViewModel(
    private val appContext: Context,
    private val repository: RJRepository,
    private val preferencesStore: PreferencesStore,
    private val userDisplayName: String
) : ViewModel() {

    companion object {
        private const val TAG = "RJViewModel"
    }

    private val aiEngine = GeminiAssistantEngine()
    val phoneExecutor = PhoneActionExecutor(appContext)
    val voiceEngine = VoiceEngine(appContext)

    private val _themeMode = MutableStateFlow(AppThemeMode.DARK)
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _preferredLanguage = MutableStateFlow(AssistantLanguage.AUTO)
    val preferredLanguage: StateFlow<AssistantLanguage> = _preferredLanguage.asStateFlow()

    private val _voiceEnabled = MutableStateFlow(true)
    val voiceEnabled: StateFlow<Boolean> = _voiceEnabled.asStateFlow()

    private val _wakeSettings = MutableStateFlow(LocalWakeSettings())
    val wakeSettings: StateFlow<LocalWakeSettings> = _wakeSettings.asStateFlow()

    private val _torchEnabled = MutableStateFlow(false)
    val torchEnabled: StateFlow<Boolean> = _torchEnabled.asStateFlow()

    private val _mediaVolume = MutableStateFlow(phoneExecutor.getMediaVolumeFraction())
    val mediaVolume: StateFlow<Float> = _mediaVolume.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply.asStateFlow()

    private val _selectedAttachment = MutableStateFlow<AttachmentPayload?>(null)
    val selectedAttachment: StateFlow<AttachmentPayload?> = _selectedAttachment.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _contactPermissionRequestName = MutableStateFlow<Pair<String, String?>?>(null)
    val contactPermissionRequestName: StateFlow<Pair<String, String?>?> =
        _contactPermissionRequestName.asStateFlow()

    private fun Throwable.unwrapFirestore(): FirebaseFirestoreException? =
        generateSequence(this) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    val profileState: StateFlow<StreamUiState<UserProfile?>> = repository.observeProfile()
        .map<UserProfile?, StreamUiState<UserProfile?>> { profile ->
            if (profile != null) {
                val lang = AssistantLanguage.fromRaw(profile.preferredLanguage)
                val theme = AppThemeMode.fromRaw(profile.themeMode)
                _preferredLanguage.value = lang
                _voiceEnabled.value = profile.voiceEnabled
                _themeMode.value = theme
            }
            StreamUiState.Success(profile)
        }
        .catch { error ->
            val fs = error.unwrapFirestore()
            if (fs == null && error is CancellationException) throw error
            emit(StreamUiState.Error((fs ?: error).message ?: "Profile sync failed"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    val memoriesState: StateFlow<StreamUiState<List<MemoryItem>>> = repository.observeMemories()
        .map<List<MemoryItem>, StreamUiState<List<MemoryItem>>> { StreamUiState.Success(it) }
        .catch { error ->
            val fs = error.unwrapFirestore()
            if (fs == null && error is CancellationException) throw error
            emit(StreamUiState.Error((fs ?: error).message ?: "Memories sync failed"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    val remindersState: StateFlow<StreamUiState<List<ReminderItem>>> = repository.observeReminders()
        .map<List<ReminderItem>, StreamUiState<List<ReminderItem>>> { StreamUiState.Success(it) }
        .catch { error ->
            val fs = error.unwrapFirestore()
            if (fs == null && error is CancellationException) throw error
            emit(StreamUiState.Error((fs ?: error).message ?: "Reminders sync failed"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    val messagesState: StateFlow<StreamUiState<List<ChatMessage>>> = repository.observeMessages()
        .map<List<ChatMessage>, StreamUiState<List<ChatMessage>>> { StreamUiState.Success(it) }
        .catch { error ->
            val fs = error.unwrapFirestore()
            if (fs == null && error is CancellationException) throw error
            emit(StreamUiState.Error((fs ?: error).message ?: "Chat sync failed"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    val wakeServiceRunning: StateFlow<Boolean> = WakeWordEventBus.serviceRunning
    val wakePausedForAudio: StateFlow<Boolean> = WakeWordEventBus.pausedForInAppAudio
    val wakeLastHeardLive: StateFlow<String> = WakeWordEventBus.lastHeard

    init {
        observeLocalPrefs()
        observeWakeTriggers()
        initializeProfile()
    }

    private fun observeLocalPrefs() {
        viewModelScope.launch {
            preferencesStore.themeModeFlow.collect { _themeMode.value = it }
        }
        viewModelScope.launch {
            preferencesStore.preferredLanguageFlow.collect { _preferredLanguage.value = it }
        }
        viewModelScope.launch {
            preferencesStore.voiceEnabledFlow.collect { _voiceEnabled.value = it }
        }
        viewModelScope.launch {
            preferencesStore.wakeSettingsFlow.collect { _wakeSettings.value = it }
        }
    }

    private fun observeWakeTriggers() {
        viewModelScope.launch {
            WakeWordEventBus.triggers.collect { event ->
                preferencesStore.setWakeLastHeard(event.heardPhrase)
                if (event.trailingCommand.isNotBlank()) {
                    sendUserInput(event.trailingCommand)
                } else {
                    startVoiceListening()
                }
            }
        }
    }

    private fun initializeProfile() {
        viewModelScope.launch {
            repository.ensureUserProfile(
                displayName = userDisplayName,
                preferredLanguage = _preferredLanguage.value,
                voiceEnabled = _voiceEnabled.value,
                themeMode = _themeMode.value
            )
        }
    }

    fun handleIncomingWakeCommand(command: String?) {
        val clean = command?.trim().orEmpty()
        if (clean.isNotBlank()) {
            sendUserInput(clean)
        } else {
            showToast("Ji boliye, main sun raha hoon!")
            startVoiceListening()
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showToast(msg: String) {
        _snackbarMessage.value = msg
    }

    fun toggleTheme() {
        val next = when (_themeMode.value) {
            AppThemeMode.DARK -> AppThemeMode.LIGHT
            AppThemeMode.LIGHT -> AppThemeMode.DARK
            AppThemeMode.SYSTEM -> AppThemeMode.DARK
        }
        setThemeMode(next)
    }

    fun setThemeMode(mode: AppThemeMode) {
        _themeMode.value = mode
        viewModelScope.launch {
            preferencesStore.setThemeMode(mode)
            repository.updateProfilePreferences(themeMode = mode)
        }
    }

    fun setPreferredLanguage(language: AssistantLanguage) {
        _preferredLanguage.value = language
        viewModelScope.launch {
            preferencesStore.setPreferredLanguage(language)
            repository.updateProfilePreferences(preferredLanguage = language)
        }
    }

    fun setVoiceEnabled(enabled: Boolean) {
        _voiceEnabled.value = enabled
        if (!enabled) voiceEngine.stopSpeaking()
        viewModelScope.launch {
            preferencesStore.setVoiceEnabled(enabled)
            repository.updateProfilePreferences(voiceEnabled = enabled)
        }
    }

    fun saveWakePhrase(phrase: String) {
        viewModelScope.launch {
            val cleaned = phrase.trim().take(40).ifBlank { "Hey RJ" }
            preferencesStore.setWakePhrase(cleaned)
            if (WakeWordEventBus.serviceRunning.value) {
                WakeWordService.start(appContext, cleaned, _wakeSettings.value.flexibleMatch)
            }
            showToast("Wake phrase save ho gaya: \"$cleaned\"")
        }
    }

    fun setWakeFlexible(flexible: Boolean) {
        viewModelScope.launch {
            preferencesStore.setWakeFlexible(flexible)
            if (WakeWordEventBus.serviceRunning.value) {
                WakeWordService.start(appContext, _wakeSettings.value.phrase, flexible)
            }
        }
    }

    fun setWakeServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setWakeEnabled(enabled)
            if (enabled) {
                WakeWordService.start(
                    appContext,
                    _wakeSettings.value.phrase,
                    _wakeSettings.value.flexibleMatch
                )
                showToast("Hands-free wake word on: \"${_wakeSettings.value.phrase}\"")
            } else {
                WakeWordService.stop(appContext)
                showToast("Hands-free wake word band kar diya.")
            }
        }
    }

    fun startVoiceListening() {
        voiceEngine.startListening(_preferredLanguage.value) { transcript ->
            sendUserInput(transcript)
        }
    }

    fun stopVoiceListening() {
        voiceEngine.stopListening()
    }

    fun speakText(text: String, messageId: String? = null) {
        voiceEngine.speak(text, _preferredLanguage.value, messageId)
    }

    fun stopSpeaking() {
        voiceEngine.stopSpeaking()
    }

    fun toggleTorch(enable: Boolean? = null) {
        val target = enable ?: !_torchEnabled.value
        val result = phoneExecutor.setTorch(target)
        result.onSuccess { msg ->
            _torchEnabled.value = target
            showToast(msg)
        }.onFailure { err ->
            showToast(err.message ?: "Torch fail ho gaya.")
        }
    }

    fun setMediaVolume(fraction: Float) {
        val applied = phoneExecutor.setMediaVolumeFraction(fraction)
        _mediaVolume.value = applied
    }

    fun refreshVolume() {
        _mediaVolume.value = phoneExecutor.getMediaVolumeFraction()
    }

    fun openWifiPanel() {
        phoneExecutor.openWifiPanel().onFailure { showToast(it.message ?: "Wi-Fi panel error") }
    }

    fun openBluetoothSettings() {
        phoneExecutor.openBluetoothSettings().onFailure { showToast(it.message ?: "Bluetooth error") }
    }

    fun attachUri(uri: Uri, forcedType: String? = null) {
        viewModelScope.launch {
            val result = phoneExecutor.inspectAttachment(uri, forcedType)
            result.onSuccess { payload ->
                _selectedAttachment.value = payload
                if (payload.injectionDetected) {
                    showToast("Suraksha: File mein suspicious instructions mile — ignore kiye jayenge.")
                }
            }.onFailure { err ->
                showToast(err.message ?: "File attach nahi ho paayi.")
            }
        }
    }

    fun clearAttachment() {
        _selectedAttachment.value = null
    }

    fun sendUserInput(rawInput: String) {
        val trimmed = rawInput.trim()
        val activeAttachment = _selectedAttachment.value
        if (trimmed.isBlank() && activeAttachment == null) return

        val promptToUse = trimmed.ifBlank { "Is attached file/photo ka chhota summary do." }
        val lang = _preferredLanguage.value

        // 1. Mandatory local SafetyGuard check BEFORE saving or calling AI
        val safety = SafetyGuard.inspectUserInput(promptToUse, lang)
        if (safety.blocked) {
            _selectedAttachment.value = null
            viewModelScope.launch {
                repository.addMessage(
                    role = MessageRole.USER,
                    text = safety.redactedText,
                    language = lang.name,
                    safetyFlag = true,
                    safetyReason = safety.reason
                )
                repository.addMessage(
                    role = MessageRole.ASSISTANT,
                    text = safety.userWarning,
                    language = lang.name,
                    safetyFlag = true,
                    safetyReason = safety.reason
                )
                if (_voiceEnabled.value) voiceEngine.speak(safety.userWarning, lang)
            }
            return
        }

        // 2. Auto-memory extraction (only when no attachment & safe)
        if (activeAttachment == null) {
            CommandRouter.extractAutoMemory(promptToUse)?.let { candidate ->
                viewModelScope.launch {
                    repository.addMemory(
                        category = candidate.category,
                        title = candidate.title,
                        content = candidate.content,
                        source = MemorySource.AUTO
                    )
                }
            }
        }

        // Clear attachment chip immediately after capturing payload
        _selectedAttachment.value = null

        viewModelScope.launch {
            repository.addMessage(
                role = MessageRole.USER,
                text = promptToUse,
                language = lang.name,
                attachmentName = activeAttachment?.name.orEmpty(),
                attachmentType = activeAttachment?.type.orEmpty(),
                safetyFlag = activeAttachment?.injectionDetected == true,
                safetyReason = if (activeAttachment?.injectionDetected == true) {
                    "Suspicious instructions inside file ignored"
                } else ""
            )

            // 3. Fast local intent routing (when no attachment is being queried)
            if (activeAttachment == null) {
                val intent = CommandRouter.parseIntent(promptToUse)
                if (intent != LocalIntent.None) {
                    handleLocalIntent(intent, lang)
                    return@launch
                }
            }

            // 4. Gemini AI Logic with Google Search grounding / Multimodal analysis
            runGeminiQuery(promptToUse, lang, activeAttachment)
        }
    }

    private suspend fun handleLocalIntent(intent: LocalIntent, lang: AssistantLanguage) {
        when (intent) {
            is LocalIntent.OpenApp -> {
                val res = phoneExecutor.openApp(intent.app.packageName, intent.app.displayName)
                val reply = res.getOrElse { it.message ?: "${intent.app.displayName} open nahi ho paaya." }
                postAssistantReply(reply, lang, actionSummary = if (res.isSuccess) "Opened ${intent.app.displayName}" else "App not found")
            }

            is LocalIntent.OpenPaymentApp -> {
                _pendingConfirmation.value = PendingConfirmation.PaymentConfirm(
                    appName = intent.app.displayName,
                    packageName = intent.app.packageName
                )
                postAssistantReply(
                    "${intent.app.displayName} open karne se pehle neeche confirm karein. Amount aur PIN aap khud daalein.",
                    lang,
                    actionSummary = "Confirmation needed: ${intent.app.displayName}"
                )
            }

            is LocalIntent.CallContact -> {
                resolveContactAction(intent.targetNameOrNumber, isSms = false, smsBody = "", lang = lang)
            }

            is LocalIntent.SendSms -> {
                resolveContactAction(intent.targetNameOrNumber, isSms = true, smsBody = intent.messageBody, lang = lang)
            }

            LocalIntent.ReadMessagesPrivacyNotice -> {
                val reply = "Privacy ke liye main seedha SMS inbox nahi padhta. Aap chahein to Messages app khol sakta hoon ya naya reply draft kar sakta hoon."
                postAssistantReply(reply, lang, actionSummary = "Privacy guard: inbox read skipped")
                phoneExecutor.openApp("com.google.android.apps.messaging", "Messages")
            }

            is LocalIntent.SetAlarm -> {
                val res = phoneExecutor.setAlarm(intent.hour, intent.minute, intent.label)
                val reply = res.getOrElse { it.message ?: "Alarm set nahi ho paaya." }
                postAssistantReply(reply, lang, actionSummary = "Alarm intent opened")
            }

            is LocalIntent.SetTimer -> {
                val res = phoneExecutor.setTimer(intent.seconds, intent.label)
                val reply = res.getOrElse { it.message ?: "Timer set nahi ho paaya." }
                postAssistantReply(reply, lang, actionSummary = "Timer intent opened")
            }

            is LocalIntent.ToggleTorch -> {
                val res = phoneExecutor.setTorch(intent.enable)
                if (res.isSuccess) _torchEnabled.value = intent.enable
                val reply = res.getOrElse { it.message ?: "Torch fail ho gaya." }
                postAssistantReply(reply, lang, actionSummary = "Torch ${if (intent.enable) "ON" else "OFF"}")
            }

            is LocalIntent.SetVolumePercent -> {
                val applied = phoneExecutor.setMediaVolumeFraction(intent.percent / 100f)
                _mediaVolume.value = applied
                val appliedPct = (applied * 100).toInt()
                postAssistantReply("Media volume $appliedPct% kar diya.", lang, actionSummary = "Volume $appliedPct%")
            }

            LocalIntent.OpenWifiPanel -> {
                val res = phoneExecutor.openWifiPanel()
                postAssistantReply(res.getOrElse { it.message ?: "Wi-Fi panel error." }, lang, actionSummary = "Wi-Fi panel")
            }

            LocalIntent.OpenBluetoothSettings -> {
                val res = phoneExecutor.openBluetoothSettings()
                postAssistantReply(res.getOrElse { it.message ?: "Bluetooth error." }, lang, actionSummary = "Bluetooth settings")
            }

            is LocalIntent.ShareContent -> {
                _pendingConfirmation.value = PendingConfirmation.ShareConfirm(intent.text)
                postAssistantReply("Share karne se pehle neeche confirm karein.", lang, actionSummary = "Share confirmation pending")
            }

            is LocalIntent.AddReminder -> {
                val res = repository.addReminder(intent.title, dueText = intent.dueText)
                val reply = if (res.isSuccess) {
                    "Reminder save kar diya: ${intent.title}."
                } else {
                    "Reminder save nahi ho paaya."
                }
                postAssistantReply(reply, lang, actionSummary = "Reminder saved")
            }

            LocalIntent.None -> Unit
        }
    }

    private suspend fun resolveContactAction(
        target: String,
        isSms: Boolean,
        smsBody: String,
        lang: AssistantLanguage
    ) {
        val digitsOnly = target.filter { it.isDigit() }
        if (digitsOnly.length >= 7) {
            _pendingConfirmation.value = if (isSms) {
                PendingConfirmation.SmsConfirm(target, target, smsBody)
            } else {
                PendingConfirmation.CallConfirm(target, target)
            }
            postAssistantReply(
                if (isSms) "$target ko \"$smsBody\" SMS karne se pehle confirm karein."
                else "$target ko call dialer mein kholne se pehle confirm karein.",
                lang,
                actionSummary = "Confirmation gate active"
            )
            return
        }

        val hasContacts = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasContacts) {
            _contactPermissionRequestName.value = target to if (isSms) smsBody else null
            postAssistantReply(
                "Contact \"$target\" dhoondhne ke liye Contacts permission dein, ya seedha number bolein.",
                lang,
                actionSummary = "Contacts permission needed"
            )
            return
        }

        val matches = phoneExecutor.lookupContactsByName(target)
        when {
            matches.isEmpty() -> {
                postAssistantReply(
                    "\"$target\" naam ka contact nahi mila. Poora number ya sahi naam bataiye.",
                    lang,
                    actionSummary = "Contact not found"
                )
            }
            matches.size == 1 -> {
                val contact = matches.first()
                _pendingConfirmation.value = if (isSms) {
                    PendingConfirmation.SmsConfirm(contact.name, contact.phoneNumber, smsBody)
                } else {
                    PendingConfirmation.CallConfirm(contact.name, contact.phoneNumber)
                }
                postAssistantReply(
                    if (isSms) "${contact.name} ko \"$smsBody\" SMS karne se pehle confirm karein."
                    else "${contact.name} (${contact.phoneNumber}) ko call karne se pehle confirm karein.",
                    lang,
                    actionSummary = "Confirmation gate active"
                )
            }
            else -> {
                _pendingConfirmation.value = PendingConfirmation.DisambiguateContact(
                    queryName = target,
                    isSms = isSms,
                    smsBody = smsBody,
                    matches = matches
                )
                postAssistantReply(
                    "Kaun sa $target? Neeche list mein se sahi contact chunein.",
                    lang,
                    actionSummary = "${matches.size} contacts found"
                )
            }
        }
    }

    fun onContactsPermissionGranted() {
        val pending = _contactPermissionRequestName.value ?: return
        _contactPermissionRequestName.value = null
        val (name, smsBody) = pending
        viewModelScope.launch {
            resolveContactAction(name, isSms = smsBody != null, smsBody = smsBody.orEmpty(), lang = _preferredLanguage.value)
        }
    }

    fun dismissContactsPermissionPrompt() {
        _contactPermissionRequestName.value = null
    }

    fun selectDisambiguatedContact(contact: ContactMatch, isSms: Boolean, smsBody: String) {
        _pendingConfirmation.value = if (isSms) {
            PendingConfirmation.SmsConfirm(contact.name, contact.phoneNumber, smsBody)
        } else {
            PendingConfirmation.CallConfirm(contact.name, contact.phoneNumber)
        }
    }

    fun confirmPendingAction() {
        val action = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        viewModelScope.launch {
            val lang = _preferredLanguage.value
            when (action) {
                is PendingConfirmation.CallConfirm -> {
                    val res = phoneExecutor.openDialer(action.phoneNumber)
                    postAssistantReply(res.getOrElse { it.message ?: "Dialer error." }, lang, "Dialer opened")
                }
                is PendingConfirmation.SmsConfirm -> {
                    val res = phoneExecutor.openSmsComposer(action.phoneNumber, action.messageBody)
                    postAssistantReply(res.getOrElse { it.message ?: "SMS error." }, lang, "SMS composer opened")
                }
                is PendingConfirmation.PaymentConfirm -> {
                    val res = phoneExecutor.openApp(action.packageName, action.appName)
                    postAssistantReply(
                        res.getOrElse { it.message ?: "${action.appName} open nahi ho paaya." },
                        lang,
                        "UPI app opened (manual PIN)"
                    )
                }
                is PendingConfirmation.ShareConfirm -> {
                    val res = phoneExecutor.shareText(action.textToShare)
                    postAssistantReply(res.getOrElse { it.message ?: "Share error." }, lang, "Share sheet opened")
                }
                is PendingConfirmation.DeleteReminderConfirm -> {
                    repository.deleteReminder(action.reminderId)
                        .onSuccess { showToast("Reminder delete ho gaya.") }
                        .onFailure { showToast("Delete fail ho gaya.") }
                }
                is PendingConfirmation.DeleteMemoryConfirm -> {
                    repository.deleteMemory(action.memoryId)
                        .onSuccess { showToast("Memory delete ho gayi.") }
                        .onFailure { showToast("Delete fail ho gaya.") }
                }
                PendingConfirmation.ClearChatConfirm -> {
                    repository.clearChatHistory()
                        .onSuccess { showToast("Chat history clear ho gayi.") }
                        .onFailure { showToast("Clear fail ho gaya.") }
                }
                is PendingConfirmation.DisambiguateContact -> Unit
            }
        }
    }

    fun dismissPendingAction() {
        _pendingConfirmation.value = null
    }

    fun requestDeleteReminder(reminder: ReminderItem) {
        _pendingConfirmation.value = PendingConfirmation.DeleteReminderConfirm(reminder.id, reminder.title)
    }

    fun requestDeleteMemory(memory: MemoryItem) {
        _pendingConfirmation.value = PendingConfirmation.DeleteMemoryConfirm(memory.id, memory.title)
    }

    fun requestClearChat() {
        _pendingConfirmation.value = PendingConfirmation.ClearChatConfirm
    }

    fun addReminder(title: String, details: String, dueText: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.addReminder(title, details, dueText)
                .onSuccess { showToast("Reminder save ho gaya.") }
                .onFailure { showToast("Reminder save nahi ho paaya.") }
        }
    }

    fun toggleReminder(reminder: ReminderItem) {
        viewModelScope.launch {
            repository.toggleReminder(reminder.id, !reminder.completed)
                .onFailure { showToast("Update fail ho gaya.") }
        }
    }

    fun saveMemory(
        existingId: String?,
        category: MemoryCategory,
        title: String,
        content: String
    ) {
        if (!SafetyGuard.isSafeForMemory("$title $content")) {
            showToast("Suraksha: Password, OTP, PIN ya bank detail memory mein save nahi ki jati.")
            return
        }
        viewModelScope.launch {
            val res = if (existingId.isNullOrBlank()) {
                repository.addMemory(category, title, content, MemorySource.MANUAL)
            } else {
                repository.updateMemory(existingId, category, title, content)
            }
            res.onSuccess { showToast("Yaaddasht save ho gayi.") }
                .onFailure { showToast("Save fail ho gaya.") }
        }
    }

    private suspend fun runGeminiQuery(
        prompt: String,
        lang: AssistantLanguage,
        attachment: AttachmentPayload?
    ) {
        _isGenerating.value = true
        _streamingReply.value = ""
        try {
            val bitmap = if (attachment?.type == "IMAGE") {
                phoneExecutor.loadDownsampledBitmap(attachment.uriString)
            } else null
            val bytes = if (attachment?.type == "PDF") {
                phoneExecutor.readAttachmentBytes(attachment.uriString)
            } else null

            val memories = (memoriesState.value as? StreamUiState.Success)?.data.orEmpty()
            val recent = (messagesState.value as? StreamUiState.Success)?.data.orEmpty()

            val reply = aiEngine.generateReply(
                userPrompt = prompt,
                preferredLanguage = lang,
                memories = memories,
                recentMessages = recent,
                attachment = attachment,
                attachmentBitmap = bitmap,
                attachmentBytes = bytes,
                onStreamingText = { partial ->
                    _streamingReply.value = partial
                }
            )
            _streamingReply.value = ""
            _isGenerating.value = false

            val savedMsg = repository.addMessage(
                role = MessageRole.ASSISTANT,
                text = reply.text,
                language = reply.detectedLanguage,
                actionSummary = when {
                    attachment != null -> "Analyzed ${attachment.name}"
                    reply.sources.isNotEmpty() -> "Web search (${reply.sources.size} sources)"
                    else -> ""
                },
                webSources = reply.sources
            )
            if (_voiceEnabled.value) {
                voiceEngine.speak(reply.text, lang, savedMsg.getOrNull())
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI timed out", e)
            _streamingReply.value = ""
            _isGenerating.value = false
            postAssistantReply("Jawab mein zyada waqt lag gaya. Kripya dobara try karein.", lang, "Timeout")
        } catch (e: CancellationException) {
            _streamingReply.value = ""
            _isGenerating.value = false
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI generation failed", e)
            _streamingReply.value = ""
            _isGenerating.value = false
            val friendly = e.localizedMessage ?: "AI reply fail ho gaya. Network ya App Check check karein."
            postAssistantReply(friendly, lang, "Error")
        }
    }

    private suspend fun postAssistantReply(
        text: String,
        lang: AssistantLanguage,
        actionSummary: String = ""
    ) {
        val safeText = SafetyGuard.redact(text)
        val saved = repository.addMessage(
            role = MessageRole.ASSISTANT,
            text = safeText,
            language = lang.name,
            actionSummary = actionSummary
        )
        if (_voiceEnabled.value) {
            voiceEngine.speak(safeText, lang, saved.getOrNull())
        }
    }

    override fun onCleared() {
        voiceEngine.release()
        super.onCleared()
    }
}
