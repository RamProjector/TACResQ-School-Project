package com.tacresq.app.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tacresq.app.data.model.User
import com.tacresq.app.ui.profile.AccountInputRules.normalizeFullName
import com.tacresq.app.ui.profile.AccountInputRules.normalizeSmsCode
import com.tacresq.app.ui.profile.AccountInputRules.isValidSmsCode
import com.tacresq.app.ui.profile.AccountInputRules.normalizePhilippineMobile
import com.tacresq.app.ui.profile.AccountInputRules.validateFullName
import com.tacresq.app.data.repo.TacRepository
import com.tacresq.app.data.remote.AccountDeletionRequest
import com.tacresq.app.ui.common.StatusPill
import com.tacresq.app.ui.theme.ThemeMode
import kotlinx.coroutines.launch

private data class ProfilePage(
    val key: String,
    val description: String,
    val icon: ImageVector,
)

private val profilePages = listOf(
    ProfilePage("Account", "Personal details and sign-in session", Icons.Outlined.AccountCircle),
    ProfilePage("Security", "Password and authenticator protection", Icons.Outlined.Security),
    ProfilePage("App settings", "Appearance and notifications", Icons.Outlined.Tune),
    ProfilePage("Privacy & account", "Privacy notice and account information", Icons.Outlined.PrivacyTip),
    ProfilePage("Safety & guidance", "Emergency, location, and app guidance", Icons.Outlined.HelpOutline),
)

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    user: User,
    repository: TacRepository,
    themeMode: ThemeMode,
    onThemeModeChanged: (ThemeMode) -> Unit,
    notificationsEnabled: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onSignOut: () -> Unit,
) {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val windowSizeClass = adaptiveInfo.windowSizeClass
    val compactHeight = windowSizeClass.minHeightDp < 480
    val paneDirective = calculatePaneScaffoldDirective(adaptiveInfo).let { directive ->
        if (compactHeight) directive.copy(maxHorizontalPartitions = 1) else directive
    }
    val wideWindow = windowSizeClass.minWidthDp >= 840 && !compactHeight
    val navigator = rememberListDetailPaneScaffoldNavigator<String>(scaffoldDirective = paneDirective)
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val selectedPage = navigator.currentDestination?.contentKey

    var showSignOutConfirmation by rememberSaveable(user.id) { mutableStateOf(false) }
    var showPrivacyPolicyDialog by rememberSaveable(user.id) { mutableStateOf(false) }
    var showAccountDeletionDialog by rememberSaveable(user.id) { mutableStateOf(false) }
    var showHelpGuideDialog by rememberSaveable(user.id) { mutableStateOf(false) }
    var deletionConfirmation by rememberSaveable(user.id) { mutableStateOf("") }
    var deletionReason by remember(user.id) { mutableStateOf("") }
    var deletionBusy by remember(user.id) { mutableStateOf(false) }
    var deletionFeedback by rememberSaveable(user.id) { mutableStateOf<String?>(null) }
    var deletionFeedbackIsSuccess by rememberSaveable(user.id) { mutableStateOf(false) }
    var deletionRequest by remember(user.id) { mutableStateOf<AccountDeletionRequest?>(null) }
    var deletionStatusLoading by remember(user.id) { mutableStateOf(false) }
    var deletionStatusLoaded by remember(user.id) { mutableStateOf(false) }
    var deletionStatusError by remember(user.id) { mutableStateOf<String?>(null) }
    var accountEditMode by rememberSaveable(user.id) { mutableStateOf(false) }
    var accountName by rememberSaveable(user.id) { mutableStateOf(user.name) }
    var accountPhone by rememberSaveable(user.id) { mutableStateOf(user.phone.orEmpty()) }
    var accountEmail by rememberSaveable(user.id) { mutableStateOf(user.email) }
    var accountBusy by remember(user.id) { mutableStateOf(false) }
    var accountFeedback by rememberSaveable(user.id) { mutableStateOf<String?>(null) }
    var pendingEmail by rememberSaveable(user.id) { mutableStateOf<String?>(null) }
    var verifiedPhone by rememberSaveable(user.id) { mutableStateOf<String?>(null) }
    var pendingPhone by rememberSaveable(user.id) { mutableStateOf<String?>(null) }
    var phoneOtpCode by rememberSaveable(user.id) { mutableStateOf("") }
    var phoneFeedback by rememberSaveable(user.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(user.id, repository.supportsAccountEditing) {
        if (repository.supportsAccountEditing) {
            repository.accountPhoneState().onSuccess { state ->
                verifiedPhone = state.phone.takeIf { !state.phoneConfirmedAt.isNullOrBlank() }
                pendingPhone = state.pendingPhone
                accountPhone = state.pendingPhone ?: state.phone ?: user.phone.orEmpty()
            }.onFailure {
                phoneFeedback = it.message ?: "Phone verification status could not be loaded."
            }
        }
    }
    val normalizedName = normalizeFullName(accountName)
    val nameError = validateFullName(accountName)
    val normalizedPhone = normalizePhilippineMobile(accountPhone)
    val phoneError = if (accountPhone.isBlank()) "Mobile number is required." else if (normalizedPhone == null) "Enter a valid Philippine mobile number (08/09XXXXXXXXX or +63 format)." else null
    val emailError = if (accountEmail.isBlank()) "Email address is required." else if (!android.util.Patterns.EMAIL_ADDRESS.matcher(accountEmail.trim()).matches()) "Enter a valid email address." else if (accountEmail.trim().equals(user.email, ignoreCase = true)) "Enter an email different from your current address." else null

    val initials = remember(user.name) {
        user.name.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").ifBlank { "TR" }
    }

    LaunchedEffect(selectedPage, user.id, repository.supportsAccountDeletionRequests) {
        if (selectedPage == "Privacy & account" && repository.supportsAccountDeletionRequests) {
            deletionStatusLoading = true
            deletionStatusLoaded = false
            deletionStatusError = null
            repository.myAccountDeletionRequest().fold(
                onSuccess = {
                    deletionRequest = it
                    deletionStatusLoaded = true
                },
                onFailure = {
                    deletionStatusError = it.message ?: "Deletion request status could not be loaded."
                },
            )
            deletionStatusLoading = false
        }
    }

    LaunchedEffect(selectedPage, user.id, repository) {
        if (selectedPage == "Account" && repository.supportsAccountEditing) {
            repository.pendingAccountEmailChange().onSuccess { pendingEmail = it }
        }
    }

    NavigableListDetailPaneScaffold(
        navigator = navigator,
        modifier = modifier,
        defaultBackBehavior = BackNavigationBehavior.PopUntilContentChange,
        listPane = {
            AnimatedPane {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 440.dp).fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(52.dp),
                                    shape = androidx.compose.foundation.shape.CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(initials, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(user.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    StatusPill(user.role.label, MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        Text("PROFILE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                        profilePages.forEach { page ->
                            NavigationDrawerItem(
                                label = {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(page.key, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(page.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                selected = selectedPage == page.key,
                                onClick = {
                                    scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, page.key) }
                                },
                                icon = { androidx.compose.material3.Icon(page.icon, contentDescription = null) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                            )
                        }
                        if (wideWindow) {
                            Text(
                                "Choose a section to view its settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        detailPane = {
            AnimatedPane {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (!wideWindow) {
                            TextButton(
                                onClick = { scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.List, null) } },
                            ) { Text("Back to Profile") }
                        }
                        if (selectedPage == null) {
                            Text("Profile overview", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Choose a section from the Profile navigation to view its details.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(selectedPage, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            when (selectedPage) {
                                "Account" -> {
                                    ProfileInfoCard {
                                        Text("Personal details", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        if (!repository.supportsAccountEditing) {
                                            Text(
                                                "Account editing is unavailable with the configured demo backend.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (accountEditMode) {
                                            OutlinedTextField(
                                                value = accountName,
                                                onValueChange = { accountName = it },
                                                label = { Text("Full name") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                                singleLine = true,
                                                isError = nameError != null,
                                                supportingText = { nameError?.let { Text(it) } },
                                                enabled = !accountBusy,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        scope.launch {
                                                            accountBusy = true
                                                            val result = repository.updateAccountProfile(normalizedName, user.phone.orEmpty())
                                                            result.onSuccess {
                                                                accountEditMode = false
                                                                accountFeedback = "Account details saved and recorded in the account audit log."
                                                            }.onFailure {
                                                                accountFeedback = it.message ?: "Account details could not be saved."
                                                            }
                                                            accountBusy = false
                                                        }
                                                    },
                                                    enabled = !accountBusy &&
                                                        nameError == null && normalizedName != user.name,
                                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                                ) { Text(if (accountBusy) "Saving…" else "Save changes") }
                                                OutlinedButton(
                                                    onClick = {
                                                        accountName = user.name
                                                        accountEditMode = false
                                                        accountFeedback = null
                                                    },
                                                    enabled = !accountBusy,
                                                    modifier = Modifier.heightIn(min = 48.dp),
                                                ) { Text("Cancel") }
                                            }
                                        } else {
                                            ProfileDetail("Name", user.name)
                                            OutlinedButton(
                                                onClick = {
                                                    accountName = user.name
                                                    accountEditMode = true
                                                    accountFeedback = null
                                                },
                                                enabled = repository.supportsAccountEditing,
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            ) { Text("Edit name") }
                                        }
                                        androidx.compose.material3.HorizontalDivider()
                                        Text("Mobile verification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        ProfileDetail("Verified mobile", verifiedPhone ?: "Not verified")
                                        if (pendingPhone != null) {
                                            Text(
                                                "SMS code sent to ••••${pendingPhone?.takeLast(4).orEmpty()}. Enter it within the code validity period.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                            )
                                            OutlinedTextField(
                                                value = phoneOtpCode,
                                                onValueChange = { phoneOtpCode = normalizeSmsCode(it) },
                                                label = { Text("Six-digit SMS code") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                                singleLine = true,
                                                enabled = !accountBusy,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        accountBusy = true
                                                        repository.verifyAccountPhoneChange(pendingPhone.orEmpty(), phoneOtpCode).onSuccess { state ->
                                                            verifiedPhone = state.phone
                                                            pendingPhone = state.pendingPhone
                                                            accountPhone = state.phone.orEmpty()
                                                            phoneOtpCode = ""
                                                            phoneFeedback = "Mobile number verified and saved to your account."
                                                        }.onFailure {
                                                            phoneFeedback = it.message ?: "The SMS code could not be verified."
                                                        }
                                                        accountBusy = false
                                                    }
                                                },
                                                enabled = !accountBusy && isValidSmsCode(phoneOtpCode),
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            ) { Text(if (accountBusy) "Verifying…" else "Verify mobile number") }
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        accountBusy = true
                                                        repository.resendAccountPhoneChange(pendingPhone.orEmpty()).onSuccess {
                                                            phoneFeedback = "A new SMS code was requested."
                                                        }.onFailure {
                                                            phoneFeedback = it.message ?: "A new SMS code could not be sent."
                                                        }
                                                        accountBusy = false
                                                    }
                                                },
                                                enabled = !accountBusy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("Resend SMS code") }
                                        } else {
                                            OutlinedTextField(
                                                value = accountPhone,
                                                onValueChange = { accountPhone = it.filter { character -> character.isDigit() || character in "+ ()-." }.take(20) },
                                                label = { Text("Philippine mobile number") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                                                singleLine = true,
                                                isError = phoneError != null,
                                                supportingText = { Text(phoneError ?: "A six-digit SMS code will be sent to this number.") },
                                                enabled = !accountBusy && repository.supportsAccountEditing,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        accountBusy = true
                                                        repository.requestAccountPhoneChange(normalizedPhone.orEmpty()).onSuccess { requested ->
                                                            pendingPhone = requested ?: normalizedPhone
                                                            phoneOtpCode = ""
                                                            phoneFeedback = "SMS verification code requested. Check your messages."
                                                        }.onFailure {
                                                            phoneFeedback = it.message ?: "The verification code could not be sent."
                                                        }
                                                        accountBusy = false
                                                    }
                                                },
                                                enabled = repository.supportsAccountEditing && !accountBusy &&
                                                    normalizedPhone != null && normalizedPhone != verifiedPhone,
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            ) { Text(if (accountBusy) "Sending…" else "Send SMS verification code") }
                                        }
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    accountBusy = true
                                                    repository.accountPhoneState().onSuccess { state ->
                                                        verifiedPhone = state.phone.takeIf { !state.phoneConfirmedAt.isNullOrBlank() }
                                                        pendingPhone = state.pendingPhone
                                                        accountPhone = state.pendingPhone ?: state.phone ?: user.phone.orEmpty()
                                                        phoneFeedback = "Phone verification status refreshed."
                                                    }.onFailure {
                                                        phoneFeedback = it.message ?: "Phone verification status could not be refreshed."
                                                    }
                                                    accountBusy = false
                                                }
                                            },
                                            enabled = repository.supportsAccountEditing && !accountBusy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("Refresh phone status") }
                                        phoneFeedback?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        androidx.compose.material3.HorizontalDivider()
                                        Text("Sign-in email", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        ProfileDetail("Current email", user.email)
                                        OutlinedTextField(
                                            value = accountEmail,
                                            onValueChange = { accountEmail = it.trimStart() },
                                            label = { Text("New email address") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                                            singleLine = true,
                                            isError = emailError != null,
                                            supportingText = { emailError?.let { Text(it) } },
                                            enabled = repository.supportsAccountEditing && !accountBusy,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    accountBusy = true
                                                    val result = repository.requestAccountEmailChange(accountEmail.trim())
                                                    result.onSuccess { returnedPendingEmail ->
                                                        pendingEmail = returnedPendingEmail ?: accountEmail.trim()
                                                        accountFeedback = "Email change requested. Follow the confirmation instructions in the email(s) sent by Supabase. Your current address remains active until the change is confirmed."
                                                    }.onFailure {
                                                        accountFeedback = it.message ?: "Email change could not be requested."
                                                    }
                                                    accountBusy = false
                                                }
                                            },
                                            enabled = repository.supportsAccountEditing && !accountBusy && emailError == null,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) { Text("Request email change") }
                                        pendingEmail?.let {
                                            Text("Awaiting confirmation for $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                                        }
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    accountBusy = true
                                                    val result = repository.refreshAccountProfile()
                                                    result.onSuccess { refreshedUser ->
                                                        accountEmail = refreshedUser.email
                                                        repository.pendingAccountEmailChange().onSuccess { pending ->
                                                            pendingEmail = pending
                                                            accountFeedback = if (pending == null) {
                                                                "Account details refreshed. No email confirmation is pending."
                                                            } else {
                                                                "The new address is still awaiting email confirmation."
                                                            }
                                                        }.onFailure {
                                                            accountFeedback = it.message ?: "Email verification status could not be refreshed."
                                                        }
                                                    }.onFailure {
                                                        accountFeedback = it.message ?: "Account details could not be refreshed."
                                                    }
                                                    accountBusy = false
                                                }
                                            },
                                            enabled = repository.supportsAccountEditing && !accountBusy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("Refresh after email verification") }
                                        accountFeedback?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        ProfileDetail("Role", user.role.label)
                                    }
                                    OutlinedButton(
                                        onClick = { showSignOutConfirmation = true },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                    ) { Text("Sign out") }
                                }
                                "Security" -> {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            "Secure your account",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            "Manage the password and authenticator used to sign in to TACResQ.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    Text(
                                        "SIGN-IN METHODS",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    ProfileInfoCard {
                                        SecurityCapabilityRow(
                                            title = "Password",
                                            description = "Change your TACResQ sign-in password.",
                                            available = repository.supportsPasswordChange,
                                        )
                                        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        SecurityCapabilityRow(
                                            title = "Authenticator",
                                            description = "Add or manage an authenticator app for two-step verification.",
                                            available = repository.supportsTotp,
                                        )
                                    }

                                    if (repository.supportsPasswordChange) {
                                        Text(
                                            "PASSWORD",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        PasswordSettingsSection(repository = repository, accountId = user.id)
                                    }
                                    if (repository.supportsTotp) {
                                        Text(
                                            "TWO-STEP VERIFICATION",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        TotpSettingsSection(repository = repository, accountId = user.id)
                                    }
                                    if (!repository.supportsPasswordChange && !repository.supportsTotp) {
                                        ProfileInfoCard {
                                            Text("Security controls unavailable", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "The connected backend does not expose password or authenticator management in this build.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                "App settings" -> {
                                    ProfileInfoCard {
                                        Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Choose how TACResQ looks on this device.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            ThemeMode.entries.forEach { mode ->
                                                androidx.compose.material3.FilterChip(
                                                    selected = themeMode == mode,
                                                    onClick = { onThemeModeChanged(mode) },
                                                    label = { Text(mode.label) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = MaterialTheme.shapes.medium,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ) {
                                            Text(
                                                when (themeMode) {
                                                    ThemeMode.SYSTEM -> "Follows your Android display theme."
                                                    ThemeMode.LIGHT -> "Keeps the app in light appearance."
                                                    ThemeMode.DARK -> "Keeps the app in dark appearance."
                                                },
                                                modifier = Modifier.padding(12.dp),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    ProfileInfoCard {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text("Notifications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    "Emergency and account updates",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Surface(
                                                shape = MaterialTheme.shapes.large,
                                                color = if (notificationsEnabled) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                                contentColor = if (notificationsEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            ) {
                                                Text(
                                                    if (notificationsEnabled) "Allowed" else "Blocked",
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                        Text(
                                            if (notificationsEnabled) {
                                                "TACResQ can show notifications on this device. You can review or change the permission in Android settings."
                                            } else {
                                                "Notifications are currently unavailable. Allow them to receive response and account updates."
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        androidx.compose.material3.Button(
                                            onClick = {
                                                if (notificationsEnabled) onOpenNotificationSettings() else onRequestNotificationPermission()
                                            },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Text(if (notificationsEnabled) "Manage notification permission" else "Enable notifications")
                                        }
                                        Text(
                                            "Notification access is controlled by Android. TACResQ cannot override a permission denied in system settings.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                "Privacy & account" -> {
                                    Text(
                                        "A clear view of the information used during emergency response, plus the account options currently available in the app.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.extraLarge,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                androidx.compose.material3.Icon(
                                                    Icons.Outlined.PrivacyTip,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                )
                                                Text(
                                                    "PRIVACY OVERVIEW",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                            Text(
                                                "Your information in TACResQ",
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                "TACResQ handles contact details, device location fixes, emergency request notes, and incident chat to support emergency response and field coordination.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                            Surface(
                                                shape = MaterialTheme.shapes.medium,
                                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
                                                contentColor = MaterialTheme.colorScheme.onSurface,
                                            ) {
                                                Text(
                                                    "Philippine Data Privacy Act · RA 10173",
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                            }
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            "Information covered",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "These are the categories described by the current in-app notice.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        PrivacySummaryRow(
                                            "Contact details",
                                            "Account and contact information",
                                            Icons.Outlined.AccountCircle,
                                        )
                                        PrivacySummaryRow(
                                            "Location",
                                            "Device GPS location fixes",
                                            Icons.Outlined.LocationOn,
                                        )
                                        PrivacySummaryRow(
                                            "Emergency activity",
                                            "Request notes and incident chat",
                                            Icons.Outlined.ChatBubbleOutline,
                                        )
                                    }
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.extraLarge,
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                Surface(
                                                    modifier = Modifier.size(44.dp),
                                                    shape = MaterialTheme.shapes.large,
                                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        androidx.compose.material3.Icon(
                                                            Icons.Outlined.PrivacyTip,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(22.dp),
                                                        )
                                                    }
                                                }
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        "Read the full privacy notice",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                    Text(
                                                        "Purposes, location, rights, and policy details",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Button(
                                                onClick = { showPrivacyPolicyDialog = true },
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            ) { Text("View full privacy notice") }
                                        }
                                    }
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.extraLarge,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                Surface(
                                                    modifier = Modifier.size(44.dp),
                                                    shape = MaterialTheme.shapes.large,
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        androidx.compose.material3.Icon(
                                                            Icons.Outlined.DeleteOutline,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(22.dp),
                                                        )
                                                    }
                                                }
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        "Account deletion",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                    Text(
                                                        "Review required before deletion",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Text(
                                                "Your account stays active while the request is reviewed; approval does not immediately delete it. Sign-in identity and emergency-response records are not immediately erased, and some records may need to be retained for response accountability or legal obligations.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (!repository.supportsAccountDeletionRequests) {
                                                Text(
                                                    "Requests are unavailable with the currently configured backend.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            } else {
                                                if (deletionStatusLoading) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    ) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(18.dp),
                                                            strokeWidth = 2.dp,
                                                        )
                                                        Text(
                                                            "Checking your current request…",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                                deletionStatusError?.let { message ->
                                                    Text(
                                                        message,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                    TextButton(
                                                        onClick = {
                                                            scope.launch {
                                                                deletionStatusLoading = true
                                                                deletionStatusError = null
                                                                repository.myAccountDeletionRequest().fold(
                                                                    onSuccess = {
                                                                        deletionRequest = it
                                                                        deletionStatusLoaded = true
                                                                    },
                                                                    onFailure = {
                                                                        deletionStatusError = it.message
                                                                            ?: "Deletion request status could not be loaded."
                                                                    },
                                                                )
                                                                deletionStatusLoading = false
                                                            }
                                                        },
                                                        enabled = !deletionStatusLoading && !deletionBusy,
                                                    ) { Text("Retry status check") }
                                                }
                                                deletionRequest?.let { request ->
                                                    Text(
                                                        "Current request: ${request.status.replace('_', ' ').replaceFirstChar { it.uppercase() }} · ${request.requestedAt}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                    if (request.status == "requested") {
                                                        TextButton(
                                                            onClick = {
                                                                scope.launch {
                                                                    deletionBusy = true
                                                                    repository.withdrawAccountDeletionRequest().fold(
                                                                        onSuccess = { withdrawn ->
                                                                            if (withdrawn) {
                                                                                deletionRequest = request.copy(status = "withdrawn")
                                                                                deletionFeedback = "Your request was withdrawn."
                                                                                deletionFeedbackIsSuccess = true
                                                                            } else {
                                                                                deletionFeedback = "The request is no longer available to withdraw. Refresh its status."
                                                                                deletionFeedbackIsSuccess = false
                                                                                deletionRequest = null
                                                                                deletionStatusLoaded = false
                                                                                deletionStatusError = "The request status changed. Check the latest status before submitting another request."
                                                                            }
                                                                        },
                                                                        onFailure = {
                                                                            deletionFeedback = it.message ?: "The request could not be withdrawn."
                                                                            deletionFeedbackIsSuccess = false
                                                                        },
                                                                    )
                                                                    deletionBusy = false
                                                                }
                                                            },
                                                            enabled = !deletionBusy && !deletionStatusLoading,
                                                        ) { Text("Withdraw request") }
                                                    }
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        deletionConfirmation = ""
                                                        deletionReason = ""
                                                        deletionFeedback = null
                                                        deletionFeedbackIsSuccess = false
                                                        showAccountDeletionDialog = true
                                                    },
                                                    enabled = deletionStatusLoaded &&
                                                        deletionRequest?.status !in setOf("requested", "in_review", "approved") &&
                                                        !deletionBusy && !deletionStatusLoading,
                                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                                ) {
                                                    Text(
                                                        when {
                                                            !deletionStatusLoaded -> "Check request status first"
                                                            deletionRequest?.status in setOf("requested", "in_review", "approved") -> "Request already submitted"
                                                            else -> "Request account deletion"
                                                        },
                                                    )
                                                }
                                            }
                                            deletionFeedback?.let {
                                                Text(
                                                    it,
                                                    modifier = Modifier.semantics {
                                                        liveRegion = if (deletionFeedbackIsSuccess) LiveRegionMode.Polite else LiveRegionMode.Assertive
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (deletionFeedbackIsSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    }
                                }
                                "Safety & guidance" -> {
                                    ProfileInfoCard {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Surface(
                                                modifier = Modifier.size(44.dp),
                                                shape = MaterialTheme.shapes.large,
                                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    androidx.compose.material3.Icon(
                                                        Icons.Outlined.HelpOutline,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(23.dp),
                                                    )
                                                }
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Text("Emergency and app guidance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    "Practical instructions for emergency requests, location, and account privacy",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    ProfileInfoCard {
                                        Text("Emergency response", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        GuidanceItem("Immediate danger", "For immediate danger, contact local emergency services. Do not wait for an app update.")
                                    }
                                    ProfileInfoCard {
                                        Text("Location awareness", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        GuidanceItem("Confirm your location", "Check the map pin against a landmark. GPS can drift indoors or near tall buildings.")
                                        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        GuidanceItem("Location sharing", "When an en-route response has location sharing enabled, approximate location may continue to be sent while TACResQ is in the background. Stop sharing when it is no longer needed.")
                                    }
                                    ProfileInfoCard {
                                        Text("Protect personal information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        GuidanceItem("Personal information", "Share only details needed for the response. Keep medical and contact details private.")
                                        OutlinedButton(
                                            onClick = { showHelpGuideDialog = true },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) { Text("Open emergency operation guide") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )

    if (showPrivacyPolicyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyPolicyDialog = false },
            title = { Text("TACResQ Privacy Notice (RA 10173)") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "This notice summarizes the information TACResQ handles for emergency response and field coordination. It is an in-app summary, not a complete retention schedule or a substitute for TACRU's official privacy policy.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text("Information TACResQ handles", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("• Account and contact details: information associated with your account and ways to contact you.", style = MaterialTheme.typography.bodySmall)
                    Text("• Device location: GPS location fixes, which can help identify an incident location and coordinate a response.", style = MaterialTheme.typography.bodySmall)
                    Text("• Emergency activity: request notes and incident chat used to communicate response details.", style = MaterialTheme.typography.bodySmall)
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Why this information is used", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "The app uses these categories to support emergency request handling, dispatch, and field-unit coordination. The applicable lawful basis and any additional uses must be explained in TACRU's official privacy policy.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Location awareness", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Location sharing may continue while an en-route response has location sharing enabled, including when the app is in the background. Location-sharing behavior depends on the active response flow and Android permission state. Contact TACRU through its official support channel if you need clarification about when sharing applies.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Your privacy rights", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "The Philippine Data Privacy Act of 2012 (RA 10173) provides data-subject rights, which may include being informed, access, objection, and requesting erasure or blocking, subject to applicable conditions and exceptions. You can start an account-deletion request from Privacy & account; submission starts a review and does not immediately delete your sign-in identity or emergency-response records.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Retention, service providers, and requests", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "This in-app notice does not publish a specific retention period, a complete list of service providers, or a named privacy contact. You can also submit and track a request on TACResQ's external account-deletion webpage. A deletion request is reviewed before any account data is removed; emergency-response and audit records may be subject to retention obligations. Ask TACRU through its official support channel for the current policy and applicable procedures. Reading this notice does not submit a request.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        uriHandler.openUri("https://tacresq-school-project.onrender.com/admin/?account-deletion=1")
                    }) { Text("Open deletion webpage") }
                    TextButton(onClick = { showPrivacyPolicyDialog = false }) { Text("Close") }
                }
            },
        )
    }
    if (showAccountDeletionDialog) {
        AlertDialog(
            onDismissRequest = { if (!deletionBusy) showAccountDeletionDialog = false },
            title = { Text("Request account deletion") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "This sends a request for review. It does not immediately delete your account. An authorized administrator must review active incidents, response records, and applicable retention obligations before processing deletion.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = deletionReason,
                        onValueChange = { deletionReason = it.take(500) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Reason (optional)") },
                        supportingText = {
                            Text("Optional · ${deletionReason.length}/500. Do not include passwords, medical details, or emergency information.")
                        },
                        minLines = 2,
                        maxLines = 4,
                        enabled = !deletionBusy,
                    )
                    OutlinedTextField(
                        value = deletionConfirmation,
                        onValueChange = { deletionConfirmation = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Type DELETE to confirm") },
                        singleLine = true,
                        enabled = !deletionBusy,
                    )
                    Text(
                        "Your account stays active until the request is reviewed. You can withdraw it while its status is still Requested.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = deletionConfirmation == "DELETE" && !deletionBusy,
                    onClick = {
                        scope.launch {
                            deletionBusy = true
                            repository.requestAccountDeletion(deletionReason.takeIf(String::isNotBlank)).fold(
                                onSuccess = {
                                    deletionRequest = it
                                    deletionFeedback = "Your account-deletion request was submitted for review."
                                    deletionFeedbackIsSuccess = true
                                    showAccountDeletionDialog = false
                                },
                                onFailure = {
                                    deletionFeedback = it.message ?: "The request could not be submitted."
                                    deletionFeedbackIsSuccess = false
                                },
                            )
                            deletionBusy = false
                        }
                    },
                ) { Text(if (deletionBusy) "Submitting…" else "Submit request") }
            },
            dismissButton = {
                TextButton(onClick = { showAccountDeletionDialog = false }, enabled = !deletionBusy) { Text("Cancel") }
            },
        )
    }
    if (showHelpGuideDialog) {
        AlertDialog(
            onDismissRequest = { showHelpGuideDialog = false },
            title = { Text("Emergency & Operations Guide") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Using emergency requests", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Open the SOS/request flow, choose the closest incident type, add only relevant details, review the location pin, then confirm. Do not submit another request just because the first screen is still loading; check Requests for its current status.", style = MaterialTheme.typography.bodySmall)
                    Text("After submitting", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Keep your phone reachable and check Requests for status changes and Messages for dispatch instructions. If the request is still pending, refresh its status instead of submitting a duplicate. If your situation changes, use the request's available update or cancellation controls and give dispatch the corrected details.", style = MaterialTheme.typography.bodySmall)
                    Text("Location accuracy and sharing", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Enable the location permission requested by TACResQ and check the map marker against a nearby landmark. GPS may drift indoors, under roofs, or near tall buildings. Move to an open area when safe. Background updates may continue during an en-route response when location sharing is enabled; this depends on Android permission and the active response workflow.", style = MaterialTheme.typography.bodySmall)
                    Text("Notifications and connection", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("If updates do not arrive, check your internet connection, Android notification permission, and the app's notification settings. Open Requests or Messages to check the current server-backed state; push notifications are alerts and should not be your only source of emergency instructions.", style = MaterialTheme.typography.bodySmall)
                    Text("Responder and driver use", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Keep duty availability accurate, review assignment details before proceeding, and follow the status prompts shown by the app. Confirm the incident location before travel. Report assignment or status mismatches through your organization's verified dispatch channel; do not share another person's location or incident details outside the response team.", style = MaterialTheme.typography.bodySmall)
                    Text("Account safety", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Never share your password, authenticator setup key, one-time code, or recovery link. Sign out on shared devices. If you suspect someone else has access, change your password and review authenticator settings from Security. Use Privacy & account to submit or track an account-deletion request.", style = MaterialTheme.typography.bodySmall)
                    Text("Emergency help", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("For immediate life-threatening danger, contact local emergency services directly. Do not wait solely for an app notification, GPS update, or in-app message.", style = MaterialTheme.typography.bodySmall)
                    Text("Getting assistance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("For app problems, note the screen, approximate time, and what you were doing, then report it through TACRU's verified organizational support channel. Do not include passwords, one-time codes, or unnecessary medical details. The app does not currently publish a verified TACRU phone number, privacy contact, or support email; use contact details confirmed by your organization.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showHelpGuideDialog = false }) { Text("Got it") } },
        )
    }
    if (showSignOutConfirmation) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirmation = false },
            title = { Text("Sign out of TACResQ?") },
            text = { Text("Your emergency requests will remain active. Signing out only ends this account session.") },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutConfirmation = false
                    onSignOut()
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { showSignOutConfirmation = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SecurityCapabilityRow(
    title: String,
    description: String,
    available: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(
            shape = MaterialTheme.shapes.large,
            color = if (available) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (available) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Text(
                if (available) "Supported" else "Unavailable",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ProfileInfoCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun ProfileDetail(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PrivacySummaryRow(title: String, description: String, icon: ImageVector) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(
                        icon,
                        contentDescription = null,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GuidanceItem(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
