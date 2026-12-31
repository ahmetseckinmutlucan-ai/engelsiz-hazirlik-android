package com.engelsizhazirlik.app.domain.repository

import com.engelsizhazirlik.app.domain.model.AuthResult
import com.engelsizhazirlik.app.domain.model.AuthUser
import com.engelsizhazirlik.app.domain.model.SyncResult
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    val currentUser: Flow<AuthUser>
    val isCloudAvailable: Boolean

    suspend fun continueAsGuest(): AuthResult
    suspend fun signInWithEmail(email: String, password: String): AuthResult
    suspend fun registerWithEmail(email: String, password: String): AuthResult
    suspend fun signInWithGoogle(): AuthResult
    suspend fun signInWithApple(): AuthResult
    suspend fun signOut(): AuthResult
    suspend fun deleteAccountAndAllData(): AuthResult
}

interface SyncRepository {
    val isCloudAvailable: Boolean
    suspend fun syncNow(): SyncResult
    suspend fun deleteCloudDataForUser(uid: String): SyncResult
}
