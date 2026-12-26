package ai.antigem.data.auth

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import ai.antigem.data.local.LocalQuotaRouter
import ai.antigem.data.local.OpenagentCustomProviders
import ai.antigem.data.local.OpenagentFreeQuotaRouter
import ai.antigem.data.local.OpenagentKeyVault
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Firebase Authentication coordinator for Openagent (`openagent-41ac9` / `ai.openagt`).
 * Supports Google Sign-In, Email/Password + verification, Phone OTP, Password Reset, Guest, and Account deletion.
 */
object FirebaseAccountManager {
    data class State(
        val configured: Boolean = false,
        val user: FirebaseUser? = null,
        val localGuest: Boolean = false,
        val error: String? = null
    ) {
        val isGuest: Boolean get() = localGuest || user?.isAnonymous == true
        val uid: String? get() = user?.uid
        val isEmailVerified: Boolean get() = user?.isEmailVerified == true
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var auth: FirebaseAuth? = null
    private var listener: FirebaseAuth.AuthStateListener? = null
    private lateinit var appContext: Context

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        val firebaseApp = runCatching { FirebaseApp.initializeApp(appContext) }.getOrNull()
        val firebaseAuth = firebaseApp?.let { runCatching { FirebaseAuth.getInstance(it) }.getOrNull() }
        auth = firebaseAuth
        if (firebaseAuth == null) {
            syncUserScope(null)
            _state.value = State(error = "Firebase is not configured. Guest mode remains available.")
            return
        }
        syncUserScope(firebaseAuth.currentUser)
        _state.value = State(configured = true, user = firebaseAuth.currentUser)
        listener = FirebaseAuth.AuthStateListener { current ->
            syncUserScope(current.currentUser)
            _state.value = State(configured = true, user = current.currentUser)
        }.also(firebaseAuth::addAuthStateListener)
    }

    private fun syncUserScope(user: FirebaseUser?) {
        val scopedUid = user?.takeUnless { it.isAnonymous }?.uid
        OpenagentKeyVault.setActiveUserScope(scopedUid)
        OpenagentCustomProviders.setActiveUserScope(scopedUid)
        if (::appContext.isInitialized) {
            runCatching {
                OpenagentFreeQuotaRouter.syncQuotaConfigs(appContext)
                LocalQuotaRouter.refresh(appContext)
            }
        }
    }

    suspend fun continueAsGuest() {
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            _state.value = _state.value.copy(localGuest = true, error = null)
            return
        }
        if (firebaseAuth.currentUser != null) return
        runCatching { firebaseAuth.signInAnonymously().await() }.onFailure {
            _state.value = _state.value.copy(localGuest = true, error = null)
        }
    }

    suspend fun signInEmail(email: String, password: String) {
        require(email.isNotBlank()) { "Enter your email address." }
        require(password.isNotEmpty()) { "Enter your password." }
        (auth ?: unavailable()).signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun createEmailAccount(email: String, password: String, displayName: String) {
        require(email.isNotBlank()) { "Enter your email address." }
        require(password.length >= 6) { "Use a password with at least 6 characters." }
        val result = (auth ?: unavailable()).createUserWithEmailAndPassword(email.trim(), password).await()
        val name = displayName.trim()
        if (name.isNotEmpty()) {
            result.user?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name).build())?.await()
        }
        runCatching { result.user?.sendEmailVerification()?.await() }
    }

    suspend fun sendEmailVerification() {
        val user = (auth ?: unavailable()).currentUser ?: error("Sign in with email first.")
        user.sendEmailVerification().await()
    }

    suspend fun reloadCurrentUser(): Boolean {
        val user = (auth ?: unavailable()).currentUser ?: return false
        user.reload().await()
        _state.value = _state.value.copy(user = auth?.currentUser)
        return auth?.currentUser?.isEmailVerified == true
    }

    suspend fun sendPasswordReset(email: String) {
        require(email.isNotBlank()) { "Enter your email address first." }
        (auth ?: unavailable()).sendPasswordResetEmail(email.trim()).await()
    }

    fun startPhoneVerification(
        activity: Activity,
        phoneNumberE164: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        onCodeSent: (String, PhoneAuthProvider.ForceResendingToken) -> Unit,
        onAutoVerified: () -> Unit,
        onFailed: (String) -> Unit
    ) {
        val firebaseAuth = auth ?: run {
            onFailed("Firebase Authentication is unavailable.")
            return
        }
        val clean = phoneNumberE164.trim()
        if (!clean.startsWith("+") || clean.length < 8) {
            onFailed("Enter a valid phone number in international format (e.g. +919876543210).")
            return
        }
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                firebaseAuth.signInWithCredential(credential)
                    .addOnSuccessListener { onAutoVerified() }
                    .addOnFailureListener { onFailed(it.message ?: "Phone sign-in failed.") }
            }

            override fun onVerificationFailed(e: FirebaseException) {
                onFailed(e.message ?: "Phone verification failed.")
            }

            override fun onCodeSent(verificationId: String, token: PhoneAuthProvider.ForceResendingToken) {
                onCodeSent(verificationId, token)
            }
        }
        val builder = PhoneAuthOptions.newBuilder(firebaseAuth)
            .setPhoneNumber(clean)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
        if (resendToken != null) {
            builder.setForceResendingToken(resendToken)
        }
        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    }

    suspend fun verifyPhoneOtp(verificationId: String, smsCode: String) {
        require(verificationId.isNotBlank()) { "Request an OTP code first." }
        require(smsCode.trim().length >= 4) { "Enter the verification OTP code." }
        val credential = PhoneAuthProvider.getCredential(verificationId, smsCode.trim())
        (auth ?: unavailable()).signInWithCredential(credential).await()
    }

    suspend fun signInGoogle(activity: Activity) {
        val credential = googleCredential(activity)
        (auth ?: unavailable()).signInWithCredential(credential).await()
    }

    fun googleWebClientId(context: Context): String {
        val generatedId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        val generated = if (generatedId != 0) {
            runCatching { context.getString(generatedId) }.getOrNull()
        } else {
            null
        }
        return generated?.trim()?.takeIf(String::isNotBlank)
            ?: runCatching { context.getString(ai.antigem.R.string.google_web_client_id).trim() }
                .getOrDefault("")
    }

    private suspend fun googleCredential(activity: Activity): com.google.firebase.auth.AuthCredential {
        val webClientId = googleWebClientId(appContext)
        require(webClientId.isNotBlank()) {
            "Google Sign-In is not configured. Add a Web OAuth client in Firebase Console and include its client ID in google-services.json."
        }
        val googleOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(googleOption).build()
        val result = CredentialManager.create(activity).getCredential(activity, request)
        val credential = result.credential as? CustomCredential
            ?: error("Google did not return a supported sign-in credential.")
        require(credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            "Google did not return an ID token. Try again."
        }
        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
        return GoogleAuthProvider.getCredential(token, null)
    }

    fun signOut() {
        runCatching { auth?.signOut() }
        syncUserScope(null)
        _state.value = _state.value.copy(user = null, localGuest = false, error = null)
    }

    suspend fun deleteAccount(activity: Activity, password: String?) {
        val firebaseAuth = auth ?: unavailable()
        val user = firebaseAuth.currentUser ?: error("There is no signed-in Firebase account to delete.")
        val app = activity.applicationContext
        try {
            user.delete().await()
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            val email = user.email.orEmpty()
            val providers = user.providerData.map { it.providerId }.toSet()
            val credential = when {
                "password" in providers -> {
                    if (password.isNullOrEmpty() || email.isBlank()) throw RecentLoginRequired(requiresPassword = true)
                    EmailAuthProvider.getCredential(email, password)
                }
                GoogleAuthProvider.PROVIDER_ID in providers -> googleCredential(activity)
                else -> throw RecentLoginRequired(requiresPassword = false)
            }
            user.reauthenticate(credential).await()
            user.delete().await()
        }
        OpenagentKeyVault.clearAll(app)
        OpenagentCustomProviders.clearAll(app)
        OpenagentFreeQuotaRouter.clearAllUserQuotaData(app)
        syncUserScope(null)
        _state.value = _state.value.copy(user = null, localGuest = false, error = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    private fun unavailable(): FirebaseAuth =
        throw IllegalStateException(_state.value.error ?: "Firebase Authentication is unavailable.")

    class RecentLoginRequired(
        val requiresPassword: Boolean = true
    ) : IllegalStateException(
        if (requiresPassword) "Enter your password to verify account deletion."
        else "Sign out and sign back in with your phone OTP before deleting this account."
    )
}

private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T =
    suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
            if (!continuation.isActive) return@addOnCompleteListener
            if (task.isSuccessful) continuation.resume(task.result)
            else continuation.resumeWithException(task.exception ?: IllegalStateException("Firebase request failed."))
        }
    }
