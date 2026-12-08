package com.tacresq.app.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.tacresq.app.data.repo.TacRepository
import kotlinx.coroutines.launch

/**
 * Signed-in password update. Password values are kept only in composition memory,
 * never persisted or logged. Supabase remains responsible for session assurance.
 */
@Composable
internal fun PasswordSettingsSection(repository: TacRepository, accountId: Long) {
    if (!repository.supportsPasswordChange) return

    val scope = rememberCoroutineScope()
    var password by remember(accountId) { mutableStateOf("") }
    var confirmation by remember(accountId) { mutableStateOf("") }
    var passwordVisible by remember(accountId) { mutableStateOf(false) }
    var confirmationVisible by remember(accountId) { mutableStateOf(false) }
    var busy by remember(accountId) { mutableStateOf(false) }
    var feedback by remember(accountId) { mutableStateOf<String?>(null) }
    var succeeded by remember(accountId) { mutableStateOf(false) }

    val passwordError = when {
        password.isBlank() -> null
        password.length < 8 -> "Use at least 8 characters."
        else -> null
    }
    val confirmationError = when {
        confirmation.isBlank() -> null
        confirmation != password -> "Passwords do not match."
        else -> null
    }
    val canSubmit = !busy && password.length >= 8 &&
        confirmation.isNotBlank() && confirmation == password

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    Text("Change password", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text(
                    "Set a new password for this signed-in account. It is sent only to the authentication provider.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; feedback = null; succeeded = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("New password") },
                singleLine = true,
                enabled = !busy,
                isError = passwordError != null,
                supportingText = { Text(passwordError ?: "Use at least 8 characters.") },
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                trailingIcon = {
                    IconButton(
                        onClick = { passwordVisible = !passwordVisible },
                        enabled = !busy,
                    ) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (passwordVisible) "Hide new password" else "Show new password",
                        )
                    }
                },
            )
            OutlinedTextField(
                value = confirmation,
                onValueChange = { confirmation = it; feedback = null; succeeded = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Confirm new password") },
                singleLine = true,
                enabled = !busy,
                isError = confirmationError != null,
                supportingText = { Text(confirmationError ?: "Re-enter the new password to confirm.") },
                visualTransformation = if (confirmationVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                trailingIcon = {
                    IconButton(
                        onClick = { confirmationVisible = !confirmationVisible },
                        enabled = !busy,
                    ) {
                        Icon(
                            imageVector = if (confirmationVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (confirmationVisible) "Hide password confirmation" else "Show password confirmation",
                        )
                    }
                },
            )
            if (feedback != null) {
                Text(
                    feedback.orEmpty(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (succeeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            feedback = null
                            repository.updateSignedInPassword(password).fold(
                                onSuccess = {
                                    password = ""
                                    confirmation = ""
                                    passwordVisible = false
                                    confirmationVisible = false
                                    succeeded = true
                                    feedback = "Password updated successfully."
                                },
                                onFailure = { failure ->
                                    succeeded = false
                                    feedback = failure.message ?: "Password could not be updated. Try again."
                                },
                            )
                            busy = false
                        }
                    },
                    enabled = canSubmit,
                ) {
                    Text(if (busy) "Updating…" else "Update password")
                }
            }
        }
    }
}
