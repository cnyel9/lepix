package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.idlix.IdlixAuth
import com.nuvio.app.features.idlix.IdlixSession
import nuvio.composeapp.generated.resources.settings_idlix_login_cookies_dropped_label
import nuvio.composeapp.generated.resources.settings_idlix_login_cookies_label
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.compose_settings_page_account
import nuvio.composeapp.generated.resources.auth_account_deletion_failed
import nuvio.composeapp.generated.resources.settings_account_delete_account
import nuvio.composeapp.generated.resources.settings_account_delete_account_description
import nuvio.composeapp.generated.resources.settings_account_delete_confirm_message
import nuvio.composeapp.generated.resources.settings_account_delete_confirm_title
import nuvio.composeapp.generated.resources.settings_account_email
import nuvio.composeapp.generated.resources.settings_account_not_signed_in
import nuvio.composeapp.generated.resources.settings_account_status
import nuvio.composeapp.generated.resources.settings_account_status_anonymous
import nuvio.composeapp.generated.resources.settings_account_status_signed_in
import nuvio.composeapp.generated.resources.settings_idlix_account_description
import nuvio.composeapp.generated.resources.settings_idlix_account_identifier_label
import nuvio.composeapp.generated.resources.settings_idlix_account_password_label
import nuvio.composeapp.generated.resources.settings_idlix_account_sign_in
import nuvio.composeapp.generated.resources.settings_idlix_account_sign_out
import nuvio.composeapp.generated.resources.settings_idlix_account_signing_in
import nuvio.composeapp.generated.resources.settings_idlix_account_status_guest
import nuvio.composeapp.generated.resources.settings_idlix_account_status_signed_in
import nuvio.composeapp.generated.resources.settings_idlix_account_title
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.accountSettingsContent(
    isTablet: Boolean,
) {
    item {
        AccountSettingsBody(isTablet = isTablet)
    }
}

@Composable
private fun AccountSettingsBody(
    isTablet: Boolean,
) {
    val authState by AuthRepository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }
    val deleteAccountFallbackMessage = stringResource(Res.string.auth_account_deletion_failed)
    val canDeleteAccount = AppFeaturePolicy.accountDeletionEnabled && authState is AuthState.Authenticated

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NuvioSurfaceCard {
            Text(
                text = stringResource(Res.string.compose_settings_page_account),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(14.dp))

            when (val state = authState) {
                is AuthState.Authenticated -> {
                    AccountInfoRow(
                        label = stringResource(Res.string.settings_account_status),
                        value = if (state.isAnonymous) {
                            stringResource(Res.string.settings_account_status_anonymous)
                        } else {
                            stringResource(Res.string.settings_account_status_signed_in)
                        },
                        valueColor = MaterialTheme.colorScheme.primary,
                    )
                    state.email?.takeUnless { state.isAnonymous }?.let { email ->
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountInfoRow(
                            label = stringResource(Res.string.settings_account_email),
                            value = email,
                        )
                    }
                }
                else -> {
                    Text(
                        text = stringResource(Res.string.settings_account_not_signed_in),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        IdlixAccountCard()

        // LePix lokal murni: tidak ada Sign Out, Switch Profile, atau Add Profile.

        if (canDeleteAccount) {
            DeleteAccountCard(
                errorMessage = deleteErrorMessage,
                onDeleteClick = {
                    deleteErrorMessage = null
                    showDeleteConfirm = true
                },
            )
        }
    }

    NuvioStatusModal(
        title = stringResource(Res.string.settings_account_delete_confirm_title),
        message = stringResource(Res.string.settings_account_delete_confirm_message),
        isVisible = showDeleteConfirm,
        isBusy = isDeletingAccount,
        destructive = true,
        confirmText = stringResource(Res.string.settings_account_delete_account),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            if (isDeletingAccount) return@NuvioStatusModal
            isDeletingAccount = true
            scope.launch {
                val result = AuthRepository.deleteAccount()
                isDeletingAccount = false
                showDeleteConfirm = false
                deleteErrorMessage = if (result.isSuccess) {
                    null
                } else {
                    AuthRepository.error.value
                        ?: result.exceptionOrNull()?.message
                        ?: deleteAccountFallbackMessage
                }
            }
        },
        onDismiss = {
            if (!isDeletingAccount) {
                showDeleteConfirm = false
            }
        },
    )
}

/**
 * Kartu akun IDLIX: login asli ke server IDLIX (POST auth/login) supaya
 * sesi login membawa Authorization dan cookie sesi pada claim putar.
 * Kata sandi hanya hidup di state form selama percobaan masuk dan
 * dikosongkan sesudahnya; tidak pernah dicatat atau disimpan.
 */
@Composable
private fun IdlixAccountCard() {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(IdlixSession.isLoggedIn) }
    var accountLabel by remember { mutableStateOf(IdlixSession.accountLabel) }
    var loginCookieNames by remember { mutableStateOf(IdlixSession.lastLoginSetCookieNames) }
    var loginDroppedNames by remember { mutableStateOf(IdlixSession.lastLoginDroppedCookieNames) }
    var showForm by remember { mutableStateOf(false) }
    var identifier by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    NuvioSurfaceCard {
        Text(
            text = stringResource(Res.string.settings_idlix_account_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.settings_idlix_account_description),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(14.dp))

        if (loggedIn) {
            AccountInfoRow(
                label = stringResource(Res.string.settings_idlix_account_status_signed_in),
                value = accountLabel ?: "-",
                valueColor = MaterialTheme.colorScheme.primary,
            )
            if (loginCookieNames.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(Res.string.settings_idlix_login_cookies_label) +
                        ": " + loginCookieNames.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            }
            if (loginDroppedNames.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(Res.string.settings_idlix_login_cookies_dropped_label) +
                        ": " + loginDroppedNames.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedButton(
                onClick = {
                    if (isBusy) return@OutlinedButton
                    isBusy = true
                    scope.launch {
                        IdlixAuth.logout()
                        loggedIn = false
                        accountLabel = null
                        loginCookieNames = emptyList()
                        loginDroppedNames = emptyList()
                        showForm = false
                        errorMessage = null
                        isBusy = false
                    }
                },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_account_sign_out))
            }
        } else if (!showForm) {
            AccountInfoRow(
                label = stringResource(Res.string.settings_account_status),
                value = stringResource(Res.string.settings_idlix_account_status_guest),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = {
                    errorMessage = null
                    showForm = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_account_sign_in))
            }
        } else {
            OutlinedTextField(
                value = identifier,
                onValueChange = { identifier = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy,
                singleLine = true,
                label = { Text(stringResource(Res.string.settings_idlix_account_identifier_label)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
            )
            Spacer(modifier = Modifier.height(10.dp))
            SettingsSecretTextField(
                value = password,
                onValueChange = { password = it },
                label = stringResource(Res.string.settings_idlix_account_password_label),
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy,
                imeAction = ImeAction.Done,
            )
            errorMessage?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.danger,
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = {
                    if (isBusy) return@Button
                    val idValue = identifier.trim()
                    val passwordValue = password
                    if (idValue.isEmpty() || passwordValue.isEmpty()) return@Button
                    isBusy = true
                    errorMessage = null
                    scope.launch {
                        when (val outcome = IdlixAuth.login(idValue, passwordValue)) {
                            is IdlixAuth.LoginOutcome.Success -> {
                                loggedIn = true
                                accountLabel = outcome.accountLabel
                                loginCookieNames = IdlixSession.lastLoginSetCookieNames
                                loginDroppedNames = IdlixSession.lastLoginDroppedCookieNames
                                showForm = false
                            }
                            is IdlixAuth.LoginOutcome.Failure -> {
                                errorMessage = outcome.message
                            }
                        }
                        password = ""
                        isBusy = false
                    }
                },
                enabled = !isBusy && identifier.isNotBlank() && password.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (isBusy) {
                        stringResource(Res.string.settings_idlix_account_signing_in)
                    } else {
                        stringResource(Res.string.settings_idlix_account_sign_in)
                    },
                )
            }
        }
    }
}

@Composable
private fun DeleteAccountCard(
    errorMessage: String?,
    onDeleteClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio

    NuvioSurfaceCard {
        Text(
            text = stringResource(Res.string.settings_account_delete_account),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.settings_account_delete_account_description),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textMuted,
        )
        errorMessage?.let { message ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = onDeleteClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(NuvioTokens.Space.s48 + NuvioTokens.Space.s4),
            shape = tokens.shapes.button,
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.colors.danger,
                contentColor = tokens.colors.textInverse,
            ),
        ) {
            Text(
                text = stringResource(Res.string.settings_account_delete_account),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AccountInfoRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = valueColor,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
