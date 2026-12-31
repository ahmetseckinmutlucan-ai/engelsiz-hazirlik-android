package com.engelsizhazirlik.app.ui.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.AutofillType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.AccessibleTextButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextField
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner

@Composable
fun OnboardingRoute(
    onFinished: () -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.navigateToLibrary) {
        if (state.navigateToLibrary) {
            viewModel.onNavigationConsumed()
            onFinished()
        }
    }

    OnboardingScreenContent(
        state = state,
        isCloudAvailable = viewModel.isCloudAvailable,
        onContinueAsGuest = viewModel::continueAsGuest,
        onGoogleSignIn = viewModel::signInWithGoogle,
        onAppleSignIn = viewModel::signInWithApple,
        onOpenEmailDialog = viewModel::openEmailDialog,
        onDismissEmailDialog = viewModel::dismissEmailDialog,
        onEmailChange = viewModel::onEmailChanged,
        onPasswordChange = viewModel::onPasswordChanged,
        onSubmitSignIn = { viewModel.submitEmailAuth(isRegister = false) },
        onSubmitRegister = { viewModel.submitEmailAuth(isRegister = true) }
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun OnboardingScreenContent(
    state: OnboardingUiState,
    isCloudAvailable: Boolean,
    onContinueAsGuest: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onAppleSignIn: () -> Unit,
    onOpenEmailDialog: () -> Unit,
    onDismissEmailDialog: () -> Unit,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmitSignIn: () -> Unit,
    onSubmitRegister: () -> Unit
) {
    AccessibleScreenScaffold(
        title = stringResource(R.string.app_name),
        screenPaneTitle = stringResource(R.string.pane_onboarding)
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.onboarding_subtitle),
                style = MaterialTheme.typography.bodyLarge
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_cloud_info),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.onboarding_offline_ai_info),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!isCloudAvailable) {
                        Text(
                            text = stringResource(R.string.auth_local_mode_notice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (!state.statusMessage.isNullOrBlank()) {
                LiveAnnouncementBanner(
                    message = state.statusMessage,
                    isAssertive = state.isError,
                    isError = state.isError
                )
            }

            AccessibleButton(
                onClick = onContinueAsGuest,
                onClickLabel = stringResource(R.string.auth_guest_click),
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_guest_continue))
            }

            AccessibleOutlinedButton(
                onClick = onGoogleSignIn,
                onClickLabel = stringResource(R.string.auth_google_click),
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_google_sign_in))
            }

            AccessibleOutlinedButton(
                onClick = onAppleSignIn,
                onClickLabel = stringResource(R.string.auth_apple_click),
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_apple_sign_in))
            }

            AccessibleOutlinedButton(
                onClick = onOpenEmailDialog,
                onClickLabel = stringResource(R.string.auth_email_click),
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_email_sign_in))
            }

            if (state.showEmailDialog) {
                val dialogTitle = stringResource(R.string.auth_email_dialog_title)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { paneTitle = dialogTitle },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = dialogTitle,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                        AccessibleTextField(
                            value = state.emailInput,
                            onValueChange = onEmailChange,
                            label = stringResource(R.string.auth_email_label),
                            errorText = state.emailError,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            autofillHint = com.engelsizhazirlik.app.ui.components.AccessibleAutofillHint.EMAIL
                        )
                        AccessibleTextField(
                            value = state.passwordInput,
                            onValueChange = onPasswordChange,
                            label = stringResource(R.string.auth_password_label),
                            errorText = state.passwordError,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                            autofillHint = com.engelsizhazirlik.app.ui.components.AccessibleAutofillHint.PASSWORD
                        )
                        AccessibleButton(
                            onClick = onSubmitSignIn,
                            onClickLabel = stringResource(R.string.auth_submit_sign_in),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.auth_submit_sign_in))
                        }
                        AccessibleOutlinedButton(
                            onClick = onSubmitRegister,
                            onClickLabel = stringResource(R.string.auth_submit_register),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.auth_submit_register))
                        }
                        AccessibleTextButton(
                            onClick = onDismissEmailDialog,
                            onClickLabel = stringResource(R.string.cancel_click_label),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }
    }
}
