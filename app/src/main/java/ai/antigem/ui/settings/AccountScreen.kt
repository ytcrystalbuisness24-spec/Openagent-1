package ai.antigem.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.auth.FirebaseAccountManager
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.i18n.L
import ai.antigem.ui.settings.connections.ConnectionCard
import ai.antigem.ui.settings.connections.ConnectionColumn
import ai.antigem.ui.settings.search.SearchableSetting
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.launch

/**
 * Full Firebase Authentication screen (`openagent-41ac9` / `ai.openagt`):
 * - Google Sign-In
 * - Email / Password sign-in & account creation + Email verification + Password reset
 * - Phone OTP sign-in (`PhoneAuthProvider`)
 * - Guest Mode, Sign Out & Delete Account
 * - Genuine CLI binary & Keystore credential status for all 7 Primary CLIs
 */
@Composable
fun AccountScreen(onOpenBrowser: (String) -> Unit = {}) {
    val context = LocalContext.current
    val activity = remember(context) { context.findAccountActivity() }
    val scope = rememberCoroutineScope()
    val authState by FirebaseAccountManager.state.collectAsState()
    val vaultRev by OpenagentKeyVault.revision.collectAsState()

    var authTab by rememberSaveable { mutableStateOf("email") } // "email" or "phone"
    var isSignUp by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var phoneNumber by rememberSaveable { mutableStateOf("+91") }
    var verificationId by rememberSaveable { mutableStateOf<String?>(null) }
    var resendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    var otpCode by rememberSaveable { mutableStateOf("") }

    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deletePasswordPrompt by remember { mutableStateOf(false) }
    var deletePassword by remember { mutableStateOf("") }

    val user = authState.user
    val signedInNonAnon = user != null && !user.isAnonymous
    val termuxInstalled = remember { LocalEnvironmentManager.isTermuxInstalled(context) }

    ConnectionColumn {
        SearchableSetting(SettingsSection.ACCOUNT, L.account.title) {
            ConnectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.AccountCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L.account.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(L.account.firebaseCardHint, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (user != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                when {
                                    user.isAnonymous -> L.account.guestActive
                                    !user.displayName.isNullOrBlank() -> "${user.displayName} (${user.email ?: user.phoneNumber ?: user.uid.take(8)})"
                                    !user.email.isNullOrBlank() -> user.email!!
                                    !user.phoneNumber.isNullOrBlank() -> user.phoneNumber!!
                                    else -> L.account.signedIn
                                },
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            )
                            Text("UID: ${user.uid}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            if (signedInNonAnon && !user.email.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(
                                        if (user.isEmailVerified) Icons.Outlined.VerifiedUser else Icons.Outlined.Email,
                                        null,
                                        modifier = Modifier.size(16.dp),
                                        tint = if (user.isEmailVerified) Color(0xFF10B981) else MaterialTheme.colorScheme.tertiary
                                    )
                                    Text(
                                        if (user.isEmailVerified) L.account.emailVerified else L.account.emailNotVerified,
                                        fontSize = 12.sp,
                                        color = if (user.isEmailVerified) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!user.isEmailVerified) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                                        OutlinedButton(
                                            enabled = !busy,
                                            onClick = {
                                                scope.launch {
                                                    busy = true
                                                    runCatching { FirebaseAccountManager.sendEmailVerification() }
                                                        .onSuccess { statusMessage = L.account.verificationSent }
                                                        .onFailure { statusMessage = it.message }
                                                    busy = false
                                                }
                                            }
                                        ) { Text(L.account.verifyEmail, fontSize = 11.5.sp) }
                                        TextButton(
                                            enabled = !busy,
                                            onClick = {
                                                scope.launch {
                                                    busy = true
                                                    runCatching { FirebaseAccountManager.reloadCurrentUser() }
                                                        .onSuccess { verified ->
                                                            statusMessage = if (verified) L.account.emailVerified else L.account.emailNotVerified
                                                        }
                                                        .onFailure { statusMessage = it.message }
                                                    busy = false
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Outlined.Refresh, null, Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(L.account.checkVerification, fontSize = 11.5.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (authState.isGuest) {
                    Text(L.account.guestActive, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }

                if (!statusMessage.isNullOrBlank()) {
                    Text(statusMessage!!, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                authState.error?.let { err ->
                    Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }

                if (!signedInNonAnon) {
                    Button(
                        enabled = !busy && activity != null,
                        onClick = {
                            val act = activity ?: return@Button
                            scope.launch {
                                busy = true
                                statusMessage = null
                                runCatching { FirebaseAccountManager.signInGoogle(act) }
                                    .onSuccess { statusMessage = L.account.signedIn }
                                    .onFailure { statusMessage = it.message ?: L.account.googleSetupRequired }
                                busy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Text(L.account.googleSignIn)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = authTab == "email",
                            onClick = { authTab = "email" },
                            leadingIcon = { Icon(Icons.Outlined.Email, null, Modifier.size(16.dp)) },
                            label = { Text(L.account.emailTab) }
                        )
                        FilterChip(
                            selected = authTab == "phone",
                            onClick = { authTab = "phone" },
                            leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, null, Modifier.size(16.dp)) },
                            label = { Text(L.account.phoneTab) }
                        )
                    }

                    if (authTab == "email") {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(L.account.email) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (isSignUp) {
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text(L.account.displayName) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(L.account.password) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        statusMessage = null
                                        runCatching {
                                            if (isSignUp) FirebaseAccountManager.createEmailAccount(email, password, displayName)
                                            else FirebaseAccountManager.signInEmail(email, password)
                                        }.onSuccess {
                                            statusMessage = if (isSignUp) L.account.verificationSent else L.account.signedIn
                                        }.onFailure {
                                            statusMessage = it.message
                                        }
                                        busy = false
                                    }
                                }
                            ) { Text(if (isSignUp) L.account.createAccount else L.account.signIn) }
                        }
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { isSignUp = !isSignUp }) {
                                Text(if (isSignUp) L.account.switchToSignIn else L.account.switchToSignUp, fontSize = 12.sp)
                            }
                            if (!isSignUp) {
                                TextButton(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        runCatching { FirebaseAccountManager.sendPasswordReset(email) }
                                            .onSuccess { statusMessage = L.account.passwordResetSent }
                                            .onFailure { statusMessage = it.message }
                                        busy = false
                                    }
                                }) { Text(L.account.forgotPassword, fontSize = 12.sp) }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = phoneNumber,
                            onValueChange = { phoneNumber = it },
                            label = { Text(L.account.phoneNumber) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (verificationId != null) {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it },
                                label = { Text(L.account.otpCode) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                enabled = !busy && activity != null,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val act = activity ?: return@OutlinedButton
                                    busy = true
                                    statusMessage = null
                                    FirebaseAccountManager.startPhoneVerification(
                                        activity = act,
                                        phoneNumberE164 = phoneNumber,
                                        resendToken = resendToken,
                                        onCodeSent = { vid, token ->
                                            verificationId = vid
                                            resendToken = token
                                            statusMessage = L.account.otpSent
                                            busy = false
                                        },
                                        onAutoVerified = {
                                            statusMessage = L.account.signedIn
                                            busy = false
                                        },
                                        onFailed = { err ->
                                            statusMessage = err
                                            busy = false
                                        }
                                    )
                                }
                            ) { Text(L.account.sendOtp, fontSize = 12.sp) }

                            if (verificationId != null) {
                                Button(
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val vid = verificationId ?: return@Button
                                        scope.launch {
                                            busy = true
                                            runCatching { FirebaseAccountManager.verifyPhoneOtp(vid, otpCode) }
                                                .onSuccess { statusMessage = L.account.signedIn }
                                                .onFailure { statusMessage = it.message }
                                            busy = false
                                        }
                                    }
                                ) { Text(L.account.verifyOtp, fontSize = 12.sp) }
                            }
                        }
                    }

                    if (user == null && !authState.isGuest) {
                        OutlinedButton(
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    busy = true
                                    FirebaseAccountManager.continueAsGuest()
                                    busy = false
                                }
                            }
                        ) { Text(L.account.continueGuest) }
                    }
                }

                if (user != null || authState.isGuest) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                FirebaseAccountManager.signOut()
                                statusMessage = null
                            }
                        ) {
                            Icon(Icons.Outlined.Logout, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(L.account.signOut)
                        }
                        if (signedInNonAnon) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                onClick = { showDeleteConfirm = true }
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(L.account.deleteAccount)
                            }
                        }
                    }
                }
            }
        }

        SearchableSetting(SettingsSection.ACCOUNT, L.account.cliStatusTitle) {
            ConnectionCard {
                Text(L.account.cliStatusTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    "Sequential status of your 5 core coding CLIs on this device:",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                OpenagentFreeCliCatalog.PRIMARY_CLIS.filter {
                    it.id in setOf("antigravity", "codex", "claude", "opencode", "deepseek")
                }.forEach { spec ->
                    val installed = termuxInstalled && OpenagentFreeCliCatalog.isBinaryInstalledInTermux(context, spec.commandName)
                    val hasKey = remember(vaultRev, spec.envKeyName) { OpenagentKeyVault.hasKey(context, spec.envKeyName) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (installed || hasKey) Icons.Outlined.CheckCircle else Icons.Outlined.Key,
                            null,
                            modifier = Modifier.size(16.dp),
                            tint = if (installed || hasKey) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${spec.displayName} (${spec.commandName})", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                buildString {
                                    append(if (installed) "CLI Ready" else "CLI Not Installed")
                                    append(" · ")
                                    append(if (hasKey) "Keystore Saved" else "OAuth / No Key")
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onOpenBrowser(spec.loginUrl) }) {
                            Text("Account", fontSize = 11.5.sp)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(
                    "All AI services are accessed directly via users' own official third-party free accounts & quotas (BYOK / OAuth), with zero unauthorized reverse-proxying.",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { onOpenBrowser(OpenagentFreeCliCatalog.PRIVACY_URL) }) {
                        Text("Privacy Policy", fontSize = 11.5.sp)
                    }
                    TextButton(onClick = { onOpenBrowser(OpenagentFreeCliCatalog.TERMS_URL) }) {
                        Text("Terms of Service", fontSize = 11.5.sp)
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(L.account.deleteAccountTitle) },
            text = { Text(L.account.deleteAccountMessage) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDeleteConfirm = false
                        val act = activity ?: return@Button
                        scope.launch {
                            busy = true
                            runCatching { FirebaseAccountManager.deleteAccount(act, null) }
                                .onSuccess { Toast.makeText(context, L.account.deleted, Toast.LENGTH_LONG).show() }
                                .onFailure { err ->
                                    if (err is FirebaseAccountManager.RecentLoginRequired && err.requiresPassword) {
                                        deletePasswordPrompt = true
                                    } else {
                                        statusMessage = err.message ?: L.account.deletionNeedsLogin
                                    }
                                }
                            busy = false
                        }
                    }
                ) { Text(L.account.confirmDelete) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(L.account.cancel) }
            }
        )
    }

    if (deletePasswordPrompt) {
        AlertDialog(
            onDismissRequest = { deletePasswordPrompt = false },
            title = { Text(L.account.deleteAccountTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(L.account.deletionNeedsLogin, fontSize = 12.5.sp)
                    OutlinedTextField(
                        value = deletePassword,
                        onValueChange = { deletePassword = it },
                        label = { Text(L.account.password) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val act = activity ?: return@Button
                    deletePasswordPrompt = false
                    scope.launch {
                        busy = true
                        runCatching { FirebaseAccountManager.deleteAccount(act, deletePassword) }
                            .onSuccess { Toast.makeText(context, L.account.deleted, Toast.LENGTH_LONG).show() }
                            .onFailure { statusMessage = it.message }
                        deletePassword = ""
                        busy = false
                    }
                }) { Text(L.account.confirmDelete) }
            },
            dismissButton = {
                TextButton(onClick = { deletePasswordPrompt = false; deletePassword = "" }) { Text(L.account.cancel) }
            }
        )
    }
}

internal tailrec fun Context.findAccountActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findAccountActivity()
    else -> null
}
