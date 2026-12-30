package com.glassmail.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glassmail.core.model.MailSyncResult
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.glass.glassPress
import com.glassmail.domain.mail.SyncAccountUseCase
import com.glassmail.domain.mail.validateAddresses
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class SetupStep { ADDRESS, PASSWORD }

fun setupStepLabel(step: SetupStep): String = when (step) {
    SetupStep.ADDRESS -> "Step 1 of 2"
    SetupStep.PASSWORD -> "Step 2 of 2"
}

fun validateSetupEmail(email: String): String? {
    val trimmed = email.trim()
    if (trimmed.isEmpty()) return "Enter your Gmail address."
    if (!validateAddresses(listOf(trimmed))) return "Enter a valid email address."
    return null
}

fun sanitizeAppPasswordInput(raw: String): String = raw.filterNot(Char::isWhitespace)

fun setupPrimaryButtonLabel(
    step: SetupStep,
    isWorking: Boolean,
    canRetrySync: Boolean,
    hasPassword: Boolean,
): String = when (step) {
    SetupStep.ADDRESS -> "Continue"
    SetupStep.PASSWORD -> when {
        isWorking -> "Checking…"
        canRetrySync && !hasPassword -> "Retry sync"
        else -> "Connect"
    }
}

fun setupInlineError(state: AccountSetupUiState): String? =
    state.message.takeIf { state.isError && it.isNotBlank() }

@Composable
fun AccountSetupRoute(graph: AppGraph, onConnected: () -> Unit = {}) {
    val viewModel: AccountSetupViewModel = viewModel(factory = AccountSetupViewModel.factory(graph))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(SetupStep.ADDRESS) }
    var email by rememberSaveable { mutableStateOf("") }
    var addressError by remember { mutableStateOf<String?>(null) }
    // Never save appPassword in rememberSaveable.
    var appPassword by remember { mutableStateOf("") }

    LaunchedEffect(state.connected) {
        if (state.connected) onConnected()
    }

    BackHandler(enabled = step == SetupStep.PASSWORD && !state.isWorking) {
        appPassword = ""
        step = SetupStep.ADDRESS
    }

    val continueInteraction = remember { MutableInteractionSource() }
    val backInteraction = remember { MutableInteractionSource() }
    val linkInteraction = remember { MutableInteractionSource() }
    val debugInteraction = remember { MutableInteractionSource() }

    fun submitAddress() {
        val error = validateSetupEmail(email)
        if (error == null) {
            addressError = null
            step = SetupStep.PASSWORD
        } else {
            addressError = error
        }
    }

    fun submitPassword() {
        if (appPassword.isEmpty() && state.canRetrySync) {
            viewModel.retrySync(email)
            return
        }
        val credential = appPassword.toCharArray()
        appPassword = ""
        viewModel.connect(email, credential)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GlassSpacing.lg, vertical = GlassSpacing.base),
            verticalArrangement = Arrangement.spacedBy(GlassSpacing.md),
        ) {
            Spacer(Modifier.height(GlassSpacing.xs))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GlassSpacing.md),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.glerio_logo),
                    contentDescription = "glerio logo",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(52.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "glerio",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    FlatMetadata("Local-first Gmail setup", color = MaterialTheme.colorScheme.primary)
                }
            }

            Text(
                setupStepLabel(step),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            when (step) {
                SetupStep.ADDRESS -> {
                    Text(
                        "Connect one Gmail account securely. Mail stays cached on your device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    SetupField(
                        label = "Gmail address",
                        value = email,
                        onValueChange = {
                            email = it
                            addressError = null
                        },
                        placeholder = "you@gmail.com",
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                        onImeAction = ::submitAddress,
                        errorText = addressError,
                    )

                    Button(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .glassPress(continueInteraction),
                        interactionSource = continueInteraction,
                        shape = RoundedCornerShape(GlassRadius.innerLens),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        onClick = ::submitAddress,
                    ) {
                        Text(
                            setupPrimaryButtonLabel(step, state.isWorking, state.canRetrySync, hasPassword = false),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                SetupStep.PASSWORD -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                    ) {
                        IconButton(
                            enabled = !state.isWorking,
                            onClick = {
                                appPassword = ""
                                step = SetupStep.ADDRESS
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .glassPress(backInteraction),
                            interactionSource = backInteraction,
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to email")
                        }
                        Text(
                            email.trim(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    SetupField(
                        label = "Google App Password",
                        value = appPassword,
                        onValueChange = { raw -> appPassword = sanitizeAppPasswordInput(raw) },
                        placeholder = "16-character App Password",
                        keyboardType = KeyboardType.Password,
                        password = true,
                        imeAction = ImeAction.Done,
                        onImeAction = {
                            if (!state.isWorking && (appPassword.isNotEmpty() || state.canRetrySync)) {
                                submitPassword()
                            }
                        },
                        errorText = setupInlineError(state),
                    )

                    Text(
                        "Google requires an App Password when 2-Step Verification is on so glerio can sync without your main password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    val uriHandler = LocalUriHandler.current
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(GlassRadius.sm))
                            .glassPress(linkInteraction)
                            .clickable(
                                interactionSource = linkInteraction,
                                indication = null,
                                role = Role.Button,
                            ) {
                                uriHandler.openUri(GOOGLE_APP_PASSWORDS_URL)
                            }
                            .padding(horizontal = 2.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = "Open Google App Passwords",
                            style = MaterialTheme.typography.labelLarge.merge(
                                TextStyle(textDecoration = TextDecoration.Underline),
                            ),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Button(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .glassPress(continueInteraction),
                        interactionSource = continueInteraction,
                        enabled = !state.isWorking && (appPassword.isNotEmpty() || state.canRetrySync),
                        shape = RoundedCornerShape(GlassRadius.innerLens),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                        ),
                        onClick = ::submitPassword,
                    ) {
                        if (state.isWorking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                            )
                            Spacer(Modifier.width(GlassSpacing.sm))
                        }
                        Text(
                            setupPrimaryButtonLabel(
                                step = step,
                                isWorking = state.isWorking,
                                canRetrySync = state.canRetrySync,
                                hasPassword = appPassword.isNotEmpty(),
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            if (!state.isError && state.message.isNotBlank() && (step == SetupStep.PASSWORD || state.connected)) {
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (BuildConfig.DEBUG) {
                Button(
                    enabled = !state.isWorking,
                    shape = RoundedCornerShape(GlassRadius.innerLens),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .glassPress(debugInteraction),
                    interactionSource = debugInteraction,
                    onClick = { viewModel.seedDebugMailbox() },
                ) {
                    Text("Use 100-message debug mailbox", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

private const val GOOGLE_APP_PASSWORDS_URL = "https://myaccount.google.com/apppasswords"

@Composable
private fun SetupField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
    password: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: () -> Unit = {},
    errorText: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(GlassRadius.md))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .border(
                    1.dp,
                    if (errorText != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    RoundedCornerShape(GlassRadius.md),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardType,
                    imeAction = imeAction,
                ),
                keyboardActions = KeyboardActions(onAny = { onImeAction() }),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                decorationBox = { inner ->
                    if (value.isBlank()) Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                },
            )
        }
        errorText?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = GlassSpacing.xs),
            )
        }
    }
}

data class AccountSetupUiState(
    val isWorking: Boolean = false,
    val isError: Boolean = false,
    val message: String = "Enter a Gmail address and Google App Password.",
    val messageCount: Int? = null,
    val gmailExtensionsEnabled: Boolean? = null,
    val canRetrySync: Boolean = false,
    val connected: Boolean = false,
)

class AccountSetupViewModel(
    private val graph: AppGraph,
    private val syncAccount: SyncAccountUseCase,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AccountSetupUiState())
    val state: StateFlow<AccountSetupUiState> = mutableState.asStateFlow()
    private var pendingAccountId: String? = null
    private var pendingEmail: String? = null
    private var createdByAttempt = false

    fun connect(email: String, credential: CharArray) {
        viewModelScope.launch {
            val normalizedEmail = email.trim()
            val currentAccounts = graph.mailRepository.observeAccounts().first().filterNot { it.accountId == "debug-fixture" }
            val existingAccount = currentAccounts.firstOrNull { it.email.equals(normalizedEmail, ignoreCase = true) }
            if (existingAccount == null && currentAccounts.size >= 2) {
                credential.fill('\u0000')
                mutableState.value = AccountSetupUiState(message = "The free version supports up to two accounts.")
                return@launch
            }
            val ownsAttemptAccount = existingAccount == null || (existingAccount.accountId == pendingAccountId && createdByAttempt)
            val previousPendingId = pendingAccountId
            if (previousPendingId != null && !pendingEmail.equals(normalizedEmail, ignoreCase = true)) {
                if (createdByAttempt) graph.mailRepository.removeAccount(previousPendingId)
                pendingAccountId = null
                pendingEmail = null
            }
            val accountId = existingAccount?.accountId ?: pendingAccountId?.takeIf { pendingEmail.equals(normalizedEmail, ignoreCase = true) }
                ?: UUID.randomUUID().toString().also {
                    pendingAccountId = it
                    pendingEmail = normalizedEmail
                }
            createdByAttempt = ownsAttemptAccount
            pendingAccountId = accountId
            pendingEmail = normalizedEmail
            mutableState.value = AccountSetupUiState(isWorking = true, message = "Connecting securely…")
            try {
                if (existingAccount == null) graph.mailRepository.createAccount(accountId, normalizedEmail, syncState = "CONNECTING")
                graph.credentialStore.store(accountId, credential)
                completeConnection(accountId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = AccountSetupUiState(
                    message = "Secure setup could not complete. Check your connection and try again.",
                    canRetrySync = true,
                    isError = true,
                )
            } finally {
                credential.fill('\u0000')
            }
        }
    }

    fun retrySync(email: String) {
        val accountId = pendingAccountId ?: return
        if (!pendingEmail.equals(email.trim(), ignoreCase = true)) {
            mutableState.value = AccountSetupUiState(message = "The email changed. Enter its App Password to connect it.")
            return
        }
        viewModelScope.launch {
            mutableState.value = AccountSetupUiState(isWorking = true, message = "Retrying mailbox sync…")
            completeConnection(accountId)
        }
    }

    private suspend fun completeConnection(accountId: String) {
        when (val result = syncAccount(accountId)) {
            is MailSyncResult.Success -> {
                com.glassmail.sync.IdleRuntime.allowAccount(accountId)
                graph.syncScheduler.schedulePeriodic(accountId)
                runCatching { com.glassmail.sync.IdleServiceController.start(graph.context) }
                mutableState.value = AccountSetupUiState(
                    message = "Your inbox is ready.",
                    messageCount = result.messageCount,
                    gmailExtensionsEnabled = result.gmailExtensionsEnabled,
                    connected = true,
                )
                pendingAccountId = null
                pendingEmail = null
            }
            is MailSyncResult.Failure -> {
                if (result.error == com.glassmail.core.model.MailSyncError.Authentication) {
                    if (createdByAttempt) graph.mailRepository.removeAccount(accountId)
                    pendingAccountId = null
                    pendingEmail = null
                    mutableState.value = AccountSetupUiState(message = result.error.toUserMessage(), isError = true)
                } else {
                    mutableState.value = AccountSetupUiState(
                        message = result.error.toUserMessage(),
                        canRetrySync = true,
                        isError = true,
                    )
                }
            }
        }
    }

    fun seedDebugMailbox() {
        viewModelScope.launch {
            mutableState.value = AccountSetupUiState(isWorking = true, message = "Seeding deterministic local mailbox…")
            graph.mailRepository.seedDebugMailbox(100)
            mutableState.value = AccountSetupUiState(message = "Debug mailbox ready.", messageCount = 100, connected = true)
        }
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AccountSetupViewModel(graph, graph.syncAccountUseCase) as T
        }
    }
}

private fun com.glassmail.core.model.MailSyncError.toUserMessage(): String = when (this) {
    com.glassmail.core.model.MailSyncError.Authentication -> "Gmail rejected the account or App Password."
    com.glassmail.core.model.MailSyncError.Network -> "Could not reach Gmail securely. Check network access and try again."
    com.glassmail.core.model.MailSyncError.Storage -> "Could not update the local mail cache. Check available device storage and try again."
    com.glassmail.core.model.MailSyncError.Protocol -> "Gmail returned an unexpected IMAP response."
    com.glassmail.core.model.MailSyncError.MissingCredential -> "No credential is stored for this account."
    com.glassmail.core.model.MailSyncError.Cancelled -> "Connection cancelled."
}
