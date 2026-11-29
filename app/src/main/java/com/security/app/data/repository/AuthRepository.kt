package com.security.app.data.repository

import android.util.Log
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.security.app.data.local.PreferencesManager
import com.security.app.data.security.PinManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val firebaseAuth: FirebaseAuth,
    private val securityRepository: SecurityRepository,
    private val preferencesManager: PreferencesManager,
    private val pinManager: PinManager
) {
    val currentUserFlow: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            trySend(auth.currentUser)
        }
        try {
            firebaseAuth.addAuthStateListener(listener)
            trySend(firebaseAuth.currentUser)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed attaching AuthStateListener: ${t.message}", t)
            trySend(null)
        }
        awaitClose {
            runCatching { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    val currentUser: FirebaseUser?
        get() = runCatching { firebaseAuth.currentUser }.getOrNull()

    val currentUid: String?
        get() = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()

    val currentEmail: String?
        get() = runCatching { firebaseAuth.currentUser?.email }.getOrNull()

    suspend fun signIn(email: String, password: String): Result<FirebaseUser> {
        return try {
            val result = firebaseAuth.signInWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: return Result.failure(IllegalStateException("Sign-in succeeded without user"))
            Result.success(user)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun signUp(email: String, password: String): Result<FirebaseUser> {
        return try {
            val result = firebaseAuth.createUserWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: return Result.failure(IllegalStateException("Account creation succeeded without user"))
            securityRepository.createUserProfile(uid = user.uid, email = user.email ?: email.trim(), phone = "")
            Result.success(user)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun verifyCurrentAccountPassword(password: String): Result<Unit> {
        val user = currentUser
            ?: return Result.failure(IllegalStateException("You must be signed in to reset your PIN."))
        val email = user.email?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Signed-in account has no email address."))
        if (password.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter your account password."))
        }
        return try {
            val credential = EmailAuthProvider.getCredential(email, password)
            user.reauthenticate(credential).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun signOut() {
        withContext(NonCancellable) {
            runCatching { firebaseAuth.signOut() }
        }
    }

    suspend fun deleteAccountAndAllData(): Result<Unit> {
        val user = currentUser
            ?: return Result.failure(IllegalStateException("No authenticated user"))

        return try {
            securityRepository.deleteAllUserData(user.uid).getOrThrow()
            user.delete().await()
            withContext(NonCancellable) {
                preferencesManager.clearAll()
                pinManager.clearAll()
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            Result.failure(
                IllegalStateException(
                    "For your security, please sign out and sign back in before deleting your account.",
                    e
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "AuthRepository"
    }
}
