package com.travelogue.app.data.sync

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.travelogue.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest
import java.util.UUID

/** Who is signed in. Null while signed out. */
data class Account(val id: String, val email: String, val name: String, val avatarUrl: String?)

class SignInCancelled : Exception("Sign-in cancelled")

/**
 * Google sign-in through Android's Credential Manager, exchanged for a Supabase session (no browser,
 * no backend of our own). Supabase checks the Google ID token against the web client id and the nonce.
 */
class AccountRepository(private val supabase: SupabaseClient, scope: CoroutineScope) {

    val account: StateFlow<Account?> = supabase.auth.sessionStatus
        .map { (it as? SessionStatus.Authenticated)?.session?.user?.toAccount() }
        .stateIn(scope, SharingStarted.Eagerly, supabase.auth.currentUserOrNull()?.toAccount())

    /** True until the stored session has been loaded at start-up. */
    val loading: StateFlow<Boolean> = supabase.auth.sessionStatus
        .map { it is SessionStatus.Initializing }
        .stateIn(scope, SharingStarted.Eagerly, true)

    val currentUserId: String? get() = supabase.auth.currentUserOrNull()?.id

    suspend fun signInWithGoogle(activity: Activity) {
        val rawNonce = UUID.randomUUID().toString()
        val hashedNonce = MessageDigest.getInstance("SHA-256").digest(rawNonce.toByteArray()).joinToString("") { "%02x".format(it) }
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).setNonce(hashedNonce).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = try {
            CredentialManager.create(activity).getCredential(activity, request)
        } catch (e: GetCredentialCancellationException) {
            throw SignInCancelled()
        } catch (e: NoCredentialException) {
            throw IllegalStateException("No Google account on this phone. Add one in Android settings, then try again.")
        }
        val credential = result.credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw IllegalStateException("Google did not return an account")
        }
        val google = GoogleIdTokenCredential.createFrom(credential.data)
        supabase.auth.signInWith(IDToken) {
            idToken = google.idToken
            provider = Google
            nonce = rawNonce
        }
    }

    suspend fun signOut() {
        runCatching { supabase.auth.signOut() }
        // A revoked or expired session cannot be signed out on the server; forget it here anyway.
        runCatching { supabase.auth.clearSession() }
    }

    private fun UserInfo.toAccount(): Account {
        val meta = userMetadata
        fun field(vararg names: String) = names.firstNotNullOfOrNull { n -> meta?.get(n)?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } }
        return Account(
            id = id,
            email = email.orEmpty(),
            name = field("full_name", "name") ?: email.orEmpty().substringBefore('@'),
            avatarUrl = field("avatar_url", "picture"),
        )
    }
}
