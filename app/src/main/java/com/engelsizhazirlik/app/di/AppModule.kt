package com.engelsizhazirlik.app.di

import android.content.Context
import androidx.room.Room
import com.engelsizhazirlik.app.data.local.AttemptDao
import com.engelsizhazirlik.app.data.local.BookDao
import com.engelsizhazirlik.app.data.local.DatabaseTransactionsDao
import com.engelsizhazirlik.app.data.local.EngelsizDatabase
import com.engelsizhazirlik.app.data.local.QuestionDao
import com.engelsizhazirlik.app.data.local.SectionDao
import com.engelsizhazirlik.app.data.remote.FirebaseAwareAuthRepository
import com.engelsizhazirlik.app.data.remote.FirebaseAwareSyncRepository
import com.engelsizhazirlik.app.domain.repository.AuthRepository
import com.engelsizhazirlik.app.domain.repository.SyncRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): EngelsizDatabase =
        Room.databaseBuilder(
            context,
            EngelsizDatabase::class.java,
            "engelsiz_hazirlik.db"
        ).addMigrations(*com.engelsizhazirlik.app.data.local.EngelsizDatabaseMigrations.ALL_MIGRATIONS).build()

    @Provides
    fun provideBookDao(db: EngelsizDatabase): BookDao = db.bookDao()

    @Provides
    fun provideSectionDao(db: EngelsizDatabase): SectionDao = db.sectionDao()

    @Provides
    fun provideQuestionDao(db: EngelsizDatabase): QuestionDao = db.questionDao()

    @Provides
    fun provideAttemptDao(db: EngelsizDatabase): AttemptDao = db.attemptDao()

    @Provides
    fun provideTransactionsDao(db: EngelsizDatabase): DatabaseTransactionsDao = db.transactionsDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingsModule {
    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: FirebaseAwareAuthRepository): AuthRepository

    @Binds
    @Singleton
    abstract fun bindSyncRepository(impl: FirebaseAwareSyncRepository): SyncRepository
}
