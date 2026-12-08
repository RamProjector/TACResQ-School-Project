package com.tacresq.app.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tacresq.app.data.remote.TotpEnrollment
import com.tacresq.app.data.remote.TotpFactor
import com.tacresq.app.data.repo.TacRepository
import kotlinx.coroutines.launch

/**
 * TOTP setup is unavailable in the in-memory demo backend.
 * The setup secret is held only in composition memory and is never persisted or logged.
 */
@Composable
internal fun TotpSettingsSection(repository: TacRepository, accountId: Long) {
    if (!repository.supportsTotp) return

    val scope = rememberCoroutineScope()
    var factors by remember(accountId) { mutableStateOf(emptyList<TotpFactor>()) }
    var loading by remember(accountId) { mutableStateOf(true) }
    var loadFailed by remember(accountId) { mutableStateOf(false) }
    var busy by remember(accountId) { mutableStateOf(false) }
    var enrollment by remember(accountId) { mutableStateOf<TotpEnrollment?>(null) }
    var code by remember(accountId) { mutableStateOf("") }
    var error by remember(accountId) { mutableStateOf<String?>(null) }
    var info by remember(accountId) { mutableStateOf<String?>(null) }
    var selectedVerifiedFactorId by remember(accountId) { mutableStateOf<String?>(null) }

    fun refreshFactors() {
        scope.launch {
            loading = true
            repository.totpFactors().fold(
                onSuccess = { factors = it; error = null; loadFailed = false },
                onFailure = { loadFailed = true; error = it.message ?: "Security settings could not be loaded." },
            )
            loading = false
        }
    }

    LaunchedEffect(repository, accountId) { refreshFactors() }

    val verifiedFactors = factors.filter { it.factorType.equals("totp", ignoreCase = true) && it.status.equals("verified", ignoreCase = true) }
    val verified = selectedVerifiedTotpFactor(factors, selectedVerifiedFactorId)
    val pending = factors.firstOrNull { it.factorType.equals("totp", ignoreCase = true) && it.status.equals("unverified", ignoreCase = true) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                androidx.compose.material3.Surface(
                    modifier = Modifier.size(42.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Outlined.Security,
                        contentDescription = null,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Authenticator verification", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text(
                    "Add a second sign-in check using a rotating code.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (loading) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Checking authenticator status…")
                }
            } else if (loadFailed) {
                Text("Authenticator status unavailable", color = MaterialTheme.colorScheme.error)
                Text("The app could not confirm whether two-step verification is enabled. Retry before changing this setting.")
                TextButton(onClick = { refreshFactors() }, enabled = !busy) { Text("Retry") }
            } else if (verified != null && enrollment == null) {
                TotpStatusChip("Enabled", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                Text("A verified authenticator app is linked to this account.")
                if (verifiedFactors.size > 1) {
                    Text(
                        "Authenticator to remove",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "Select one authenticator. Only the selected factor will be removed after code verification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    verifiedFactors.forEachIndexed { index, factor ->
                        val factorLabel = factor.friendlyName?.trim()?.takeIf(String::isNotEmpty)
                            ?: "Authenticator ${index + 1}"
                        val selected = factor.id == verified.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected,
                                    enabled = !busy,
                                    role = Role.RadioButton,
                                    onClick = {
                                        selectedVerifiedFactorId = factor.id
                                        code = ""
                                        error = null
                                        info = null
                                    },
                                )
                                .padding(vertical = 6.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                enabled = !busy,
                            )
                            Text(
                                factorLabel,
                                modifier = Modifier.padding(start = 8.dp),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { digit -> digit in '0'..'9' }.take(6); error = null; info = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Current six-digit code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                )
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            repository.disableTotp(verified.id, code).fold(
                                onSuccess = {
                                    code = ""
                                    selectedVerifiedFactorId = null
                                    info = "The selected authenticator was removed."
                                    refreshFactors()
                                },
                                onFailure = { error = it.message ?: "The authenticator could not be disabled." },
                            )
                            busy = false
                        }
                    },
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            busy -> "Verifying…"
                            verifiedFactors.size > 1 -> "Remove selected authenticator"
                            else -> "Disable two-step verification"
                        },
                    )
                }
            } else if (verifiedFactors.isNotEmpty() && enrollment == null) {
                TotpStatusChip("Enabled", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                Text(
                    if (selectedVerifiedFactorId == null) {
                        "Choose which authenticator to manage. No authenticator is preselected when multiple are linked."
                    } else {
                        "The previously selected authenticator is no longer available. Choose an active authenticator again before removing it."
                    },
                )
                Text(
                    "Choose an active authenticator to manage:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                verifiedFactors.forEachIndexed { index, factor ->
                    val factorLabel = factor.friendlyName?.trim()?.takeIf(String::isNotEmpty)
                        ?: "Authenticator ${index + 1}"
                    val selected = factor.id == selectedVerifiedFactorId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                enabled = !busy,
                                role = Role.RadioButton,
                                onClick = {
                                    selectedVerifiedFactorId = factor.id
                                    code = ""
                                    error = null
                                    info = null
                                },
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null, enabled = !busy)
                        Text(
                            factorLabel,
                            modifier = Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            } else if (enrollment != null) {
                Text("Add TACResQ to your authenticator app", style = MaterialTheme.typography.titleSmall)
                Text("In your authenticator app, choose to add an account manually and enter this setup key:")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Text(
                        enrollment!!.secret,
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Text(
                    "Keep this key private. It is shown only during setup. Enter the current six-digit code below to finish enabling verification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { digit -> digit in '0'..'9' }.take(6); error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Authenticator code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                )
                Button(
                    onClick = {
                        val factorId = enrollment!!.factorId
                        busy = true
                        error = null
                        scope.launch {
                            repository.verifyTotpEnrollment(factorId, code).fold(
                                onSuccess = {
                                    enrollment = null
                                    code = ""
                                    info = "Two-step verification is now enabled."
                                    refreshFactors()
                                },
                                onFailure = { error = it.message ?: "The code could not be verified." },
                            )
                            busy = false
                        }
                    },
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "Verifying…" else "Verify and enable") }
                TextButton(
                    onClick = {
                        val factorId = enrollment!!.factorId
                        busy = true
                        scope.launch {
                            repository.cancelPendingTotp(factorId).fold(
                                onSuccess = {
                                    enrollment = null
                                    code = ""
                                    info = "Setup cancelled."
                                    refreshFactors()
                                },
                                onFailure = { error = it.message ?: "The pending setup could not be cancelled." },
                            )
                            busy = false
                        }
                    },
                    enabled = !busy,
                ) { Text("Cancel setup") }
            } else if (pending != null) {
                TotpStatusChip("Setup incomplete", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                Text("A previous setup was not verified. Cancel it before starting again.")
                TextButton(
                    onClick = {
                        val factorToCancel = pendingTotpFactorToCancel(factors, pending.id)
                        if (factorToCancel == null) {
                            error = "This setup is no longer pending. Refresh authenticator status before retrying."
                        } else {
                            busy = true
                            scope.launch {
                                repository.cancelPendingTotp(factorToCancel.id).fold(
                                    onSuccess = { info = "Incomplete setup cancelled."; refreshFactors() },
                                    onFailure = { error = it.message ?: "The pending setup could not be cancelled." },
                                )
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                ) { Text("Cancel incomplete setup") }
            } else {
                TotpStatusChip("Disabled", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            repository.enrollTotp().fold(
                                onSuccess = { enrollment = it; code = ""; info = null },
                                onFailure = { error = it.message ?: "Authenticator setup could not be started." },
                            )
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "Starting…" else "Enable two-step verification") }
            }

            if (verifiedFactors.isNotEmpty() && pending != null) {
                Text("An incomplete authenticator setup is also present.")
                TextButton(
                    onClick = {
                        val factorToCancel = pendingTotpFactorToCancel(factors, pending.id)
                        if (factorToCancel == null) {
                            error = "This setup is no longer pending. Refresh authenticator status before retrying."
                        } else {
                            busy = true
                            scope.launch {
                                repository.cancelPendingTotp(factorToCancel.id).fold(
                                    onSuccess = { info = "Incomplete setup cancelled."; refreshFactors() },
                                    onFailure = { error = it.message ?: "The pending setup could not be cancelled." },
                                )
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                ) { Text("Cancel incomplete setup") }
            }

            error?.let {
                Text(
                    it,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            info?.let {
                Text(
                    it,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}


@Composable
private fun TotpStatusChip(
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** Returns only the exact unverified TOTP factor eligible for explicit cancellation. */
internal fun pendingTotpFactorToCancel(
    factors: List<TotpFactor>,
    pendingFactorId: String,
): TotpFactor? = factors.firstOrNull {
    it.id == pendingFactorId &&
        it.factorType.equals("totp", ignoreCase = true) &&
        it.status.equals("unverified", ignoreCase = true)
}

/** Selects only the requested verified factor; pending factors are never removable through this path. */
internal fun selectedVerifiedTotpFactor(
    factors: List<TotpFactor>,
    selectedFactorId: String?,
): TotpFactor? {
    val verified = factors.filter {
        it.factorType.equals("totp", ignoreCase = true) && it.status.equals("verified", ignoreCase = true)
    }
    return when {
        selectedFactorId != null -> verified.firstOrNull { it.id == selectedFactorId }
        verified.size == 1 -> verified.single()
        else -> null
    }
}
