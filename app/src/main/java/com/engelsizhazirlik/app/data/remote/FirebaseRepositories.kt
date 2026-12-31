package com.engelsizhazirlik.app.data.remote

import android.content.Context
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.data.backup.JsonBackupManager
import com.engelsizhazirlik.app.data.local.BookDao
import com.engelsizhazirlik.app.data.local.EngelsizDatabase
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.AuthResult
import com.engelsizhazirlik.app.domain.model.AuthUser
import com.engelsizhazirlik.app.domain.model.SyncResult
import com.engelsizhazirlik.app.domain.repository.AuthRepository
import com.engelsizhazirlik.app.domain.repository.SyncRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Modular AuthRepository that runs cleanly in local guest mode when google-services.json
 * is absent, and activates Firebase Authentication automatically when configured.
 */
@Singleton
class FirebaseAwareAuthRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: EngelsizDatabase,
    private val preferencesRepository: UserPreferencesRepository,
    private val apiKeyStore: EncryptedApiKeyStore,
    private val syncRepository: FirebaseAwareSyncRepository
) : AuthRepository {

    private val guestUser: AuthUser
        get() = AuthUser(
            uid = "local_guest",
            email = null,
            displayName = context.getString(R.string.guest_display_name),
            isGuest = true
        )

    private val _currentUser = MutableStateFlow(resolveInitialUser())
    override val currentUser: Flow<AuthUser> = _currentUser.asStateFlow()

    override val isCloudAvailable: Boolean
        get() = FirebaseApp.getApps(context).isNotEmpty()

    private fun resolveInitialUser(): AuthUser {
        if (FirebaseApp.getApps(context).isNotEmpty()) {
            val fbUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
            if (fbUser != null) {
                return AuthUser(
                    uid = fbUser.uid,
                    email = fbUser.email,
                    displayName = fbUser.displayName ?: fbUser.email ?: context.getString(R.string.registered_user_display_name),
                    isGuest = false
                )
            }
        }
        return guestUser
    }

    override suspend fun continueAsGuest(): AuthResult {
        preferencesRepository.setOnboardingCompleted(true)
        val user = guestUser
        _currentUser.value = user
        return AuthResult(
            success = true,
            message = context.getString(R.string.auth_guest_started),
            user = user
        )
    }

    override suspend fun signInWithEmail(email: String, password: String): AuthResult {
        if (!isCloudAvailable) {
            return AuthResult(
                success = false,
                message = context.getString(R.string.auth_firebase_missing_email)
            )
        }
        return runCatching {
            val auth = FirebaseAuth.getInstance()
            val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
            val fbUser = result.user ?: throw IllegalStateException()
            val mapped = AuthUser(
                uid = fbUser.uid,
                email = fbUser.email,
                displayName = fbUser.displayName ?: fbUser.email ?: context.getString(R.string.registered_user_display_name),
                isGuest = false
            )
            preferencesRepository.setOnboardingCompleted(true)
            _currentUser.value = mapped
            AuthResult(true, context.getString(R.string.auth_sign_in_success), mapped)
        }.getOrElse {
            AuthResult(
                success = false,
                message = context.getString(R.string.auth_sign_in_failed)
            )
        }
    }

    override suspend fun registerWithEmail(email: String, password: String): AuthResult {
        if (!isCloudAvailable) {
            return AuthResult(
                success = false,
                message = context.getString(R.string.auth_firebase_missing_register)
            )
        }
        return runCatching {
            val auth = FirebaseAuth.getInstance()
            val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val fbUser = result.user ?: throw IllegalStateException()
            val mapped = AuthUser(
                uid = fbUser.uid,
                email = fbUser.email,
                displayName = fbUser.email ?: context.getString(R.string.registered_user_display_name),
                isGuest = false
            )
            preferencesRepository.setOnboardingCompleted(true)
            _currentUser.value = mapped
            AuthResult(true, context.getString(R.string.auth_register_success), mapped)
        }.getOrElse {
            AuthResult(
                success = false,
                message = context.getString(R.string.auth_register_failed)
            )
        }
    }

    override suspend fun signInWithGoogle(): AuthResult {
        return AuthResult(
            success = false,
            message = if (!isCloudAvailable) {
                context.getString(R.string.auth_google_requires_config)
            } else {
                context.getString(R.string.auth_google_token_notice)
            }
        )
    }

    override suspend fun signInWithApple(): AuthResult {
        return AuthResult(
            success = false,
            message = if (!isCloudAvailable) {
                context.getString(R.string.auth_apple_requires_config)
            } else {
                context.getString(R.string.auth_apple_provider_notice)
            }
        )
    }

    override suspend fun signOut(): AuthResult {
        if (isCloudAvailable) {
            runCatching { FirebaseAuth.getInstance().signOut() }
        }
        val user = guestUser
        _currentUser.value = user
        return AuthResult(true, context.getString(R.string.auth_signed_out_guest), user)
    }

    override suspend fun deleteAccountAndAllData(): AuthResult = withContext(Dispatchers.IO) {
        val current = _currentUser.value
        if (isCloudAvailable && !current.isGuest) {
            syncRepository.deleteCloudDataForUser(current.uid)
            runCatching { FirebaseAuth.getInstance().currentUser?.delete()?.await() }
        }
        database.clearAllUserData()
        apiKeyStore.clearAll()
        preferencesRepository.clearPreferencesForAccountDeletion()
        // Delete private cropped figures and temp imports
        File(context.filesDir, "figures").deleteRecursively()
        File(context.filesDir, "imports").deleteRecursively()
        val user = guestUser
        _currentUser.value = user
        AuthResult(
            success = true,
            message = context.getString(R.string.auth_account_deleted_done),
            user = user
        )
    }
}

/**
 * Lightweight Firestore sync storing only structured JSON book/question metadata, notes,
 * favorites, and test attempts (never raw large PDFs).
 */
@Singleton
class FirebaseAwareSyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backupManager: JsonBackupManager,
    private val bookDao: BookDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val json: Json
) : SyncRepository {

    override val isCloudAvailable: Boolean
        get() = FirebaseApp.getApps(context).isNotEmpty()

    override suspend fun syncNow(): SyncResult = withContext(Dispatchers.IO) {
        if (!isCloudAvailable) {
            return@withContext SyncResult(
                success = false,
                message = context.getString(R.string.sync_firebase_missing)
            )
        }
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank()) {
            return@withContext SyncResult(
                success = false,
                message = context.getString(R.string.sync_login_required)
            )
        }

        runCatching {
            val firestore = FirebaseFirestore.getInstance()
            val payload = backupManager.exportPayload()
            val encodedPayload = json.encodeToString(payload)
            val userDoc = firestore.collection("users").document(uid)

            userDoc.set(
                mapOf(
                    "updatedAt" to payload.exportedAt,
                    "bookCount" to bookDao.getAllBooksOnce().size,
                    "version" to payload.version
                ),
                SetOptions.merge()
            ).await()

            // Store lightweight chunks <= 700 KB to respect Firestore 1 MB document limits
            val maxChunkSize = 700_000
            val chunks = encodedPayload.chunked(maxChunkSize)
            val chunksCollection = userDoc.collection("snapshot_chunks")
            val existing = chunksCollection.get().await()
            val batch = firestore.batch()
            existing.documents.forEach { batch.delete(it.reference) }
            chunks.forEachIndexed { index, chunk ->
                batch.set(
                    chunksCollection.document("chunk_$index"),
                    mapOf("index" to index, "total" to chunks.size, "data" to chunk)
                )
            }
            batch.commit().await()

            val now = System.currentTimeMillis()
            preferencesRepository.setLastSyncTimestamp(now)
            SyncResult(true, context.getString(R.string.settings_sync_done), now)
        }.getOrElse {
            SyncResult(
                success = false,
                message = context.getString(R.string.sync_network_error)
            )
        }
    }

    override suspend fun deleteCloudDataForUser(uid: String): SyncResult = withContext(Dispatchers.IO) {
        if (!isCloudAvailable || uid.isBlank()) {
            return@withContext SyncResult(true, context.getString(R.string.sync_cloud_delete_none))
        }
        runCatching {
            val firestore = FirebaseFirestore.getInstance()
            val userDoc = firestore.collection("users").document(uid)
            val chunks = userDoc.collection("snapshot_chunks").get().await()
            val batch = firestore.batch()
            chunks.documents.forEach { batch.delete(it.reference) }
            batch.delete(userDoc)
            batch.commit().await()
            SyncResult(true, context.getString(R.string.sync_cloud_delete_done))
        }.getOrElse {
            SyncResult(false, context.getString(R.string.sync_cloud_delete_error))
        }
    }
}
