package de.sonosmusiccontroller.app.data.api

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import de.sonosmusiccontroller.app.BuildConfig
import de.sonosmusiccontroller.app.data.security.SecureCredentialStore
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

class DynamicBaseUrlInterceptor(
    private val credentialStore: SecureCredentialStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.url.host != UrlUtils.PLACEHOLDER_HOST) {
            return chain.proceed(original)
        }
        val configuredUrl = UrlUtils.normalizeBackendUrl(credentialStore.current().backendUrl)
        val baseHttpUrl = configuredUrl.toHttpUrlOrNull()
            ?: throw IOException("Backend-URL ist ungültig oder nicht konfiguriert.")

        val newPathSegments = mutableListOf<String>()
        baseHttpUrl.pathSegments.filter { it.isNotEmpty() }.forEach { newPathSegments.add(it) }
        original.url.pathSegments.filter { it.isNotEmpty() }.forEach { newPathSegments.add(it) }

        val urlBuilder = baseHttpUrl.newBuilder()
            .encodedPath("/")
        newPathSegments.forEach { urlBuilder.addPathSegment(it) }
        urlBuilder.encodedQuery(original.url.encodedQuery)
        urlBuilder.fragment(original.url.fragment)

        val rewritten = original.newBuilder()
            .url(urlBuilder.build())
            .build()
        return chain.proceed(rewritten)
    }
}

class AuthInterceptor(
    private val credentialStore: SecureCredentialStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val prefs = credentialStore.current()
        val token = prefs.apiToken.trim()
        val path = original.url.encodedPath

        val shouldAttach = token.isNotEmpty() &&
            !path.endsWith("/api/v1/health") &&
            original.header("Authorization") == null &&
            UrlUtils.isSameOrigin(original.url.toString(), prefs.backendUrl)

        val request = if (shouldAttach) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }
        return chain.proceed(request)
    }
}

object NetworkClientFactory {

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        isLenient = true
    }

    fun createOkHttpClient(credentialStore: SecureCredentialStore): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor { message ->
            if (BuildConfig.DEBUG) {
                android.util.Log.d("SonosHTTP", UrlUtils.redactTokenInLog(message))
            }
        }.apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            redactHeader("Authorization")
            redactHeader("X-API-Key")
        }

        return OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .addInterceptor(DynamicBaseUrlInterceptor(credentialStore))
            .addInterceptor(AuthInterceptor(credentialStore))
            .addInterceptor(loggingInterceptor)
            .build()
    }

    fun createApiService(okHttpClient: OkHttpClient): SonosApiService {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl(UrlUtils.PLACEHOLDER_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(SonosApiService::class.java)
    }

    fun createImageLoader(context: Context, okHttpClient: OkHttpClient): ImageLoader {
        val imageClient = okHttpClient.newBuilder()
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        return ImageLoader.Builder(context.applicationContext)
            .okHttpClient(imageClient)
            .memoryCache {
                MemoryCache.Builder(context.applicationContext)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("artwork_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
