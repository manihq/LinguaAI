package com.manihq.linguaai.di

import com.manihq.linguaai.BuildConfig
import com.manihq.linguaai.data.image.AndroidImageReader
import com.manihq.linguaai.data.image.ImageReader
import com.manihq.linguaai.data.network.ApiKeyInterceptor
import com.manihq.linguaai.data.network.ConnectivityNetworkMonitor
import com.manihq.linguaai.data.network.NetworkMonitor
import com.manihq.linguaai.data.network.RequestIdInterceptor
import com.manihq.linguaai.data.remote.TranslationApi
import com.manihq.linguaai.data.repository.DefaultTranslationRepository
import com.manihq.linguaai.data.repository.TranslationRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(BuildConfig.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(BuildConfig.READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(BuildConfig.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        // Retries are the backend's job (it knows which failures are transient); avoid duplicate translations.
        .retryOnConnectionFailure(false)
        .addInterceptor(RequestIdInterceptor())
        .addInterceptor(ApiKeyInterceptor(BuildConfig.API_KEY))
        .apply {
            if (BuildConfig.DEBUG) {
                // Headers only: bodies contain the user's text.
                addInterceptor(HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                    redactHeader("X-API-Key")
                })
            }
        }
        .build()

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    @Provides
    @Singleton
    fun provideTranslationApi(retrofit: Retrofit): TranslationApi = retrofit.create(TranslationApi::class.java)

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds
    abstract fun bindTranslationRepository(impl: DefaultTranslationRepository): TranslationRepository

    @Binds
    abstract fun bindNetworkMonitor(impl: ConnectivityNetworkMonitor): NetworkMonitor

    @Binds
    abstract fun bindImageReader(impl: AndroidImageReader): ImageReader
}
