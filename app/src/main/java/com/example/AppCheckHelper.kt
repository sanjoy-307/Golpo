package com.example

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

data class FirebaseInitResult(
    val isInitialized: Boolean,
    val appName: String = "",
    val reason: String = ""
)

object FirebaseBootstrap {
    @Volatile
    private var lastFailureReason: String = ""

    fun ensureFirebaseApp(context: Context): FirebaseInitResult {
        val appCtx = context.applicationContext ?: context
        return try {
            val existing = FirebaseApp.getApps(appCtx)
            if (existing.isNotEmpty()) {
                lastFailureReason = ""
                return FirebaseInitResult(true, existing.first().name)
            }

            val defaultApp = runCatching { FirebaseApp.initializeApp(appCtx) }
                .onFailure { Log.e(TAG, "FirebaseApp.initializeApp(appCtx) threw", it) }
                .getOrNull()
            if (defaultApp != null) {
                lastFailureReason = ""
                Log.d(TAG, "FirebaseApp initialized via default resource config: ${defaultApp.name}")
                return FirebaseInitResult(true, defaultApp.name)
            }

            val resourceOptions = runCatching { FirebaseOptions.fromResource(appCtx) }
                .onFailure { Log.e(TAG, "FirebaseOptions.fromResource threw", it) }
                .getOrNull()
            if (resourceOptions != null) {
                val app = FirebaseApp.initializeApp(appCtx, resourceOptions)
                lastFailureReason = ""
                Log.d(TAG, "FirebaseApp initialized via FirebaseOptions.fromResource: ${app.name}")
                return FirebaseInitResult(true, app.name)
            }

            val manualOptions = buildOptionsFromResources(appCtx)
            if (manualOptions != null) {
                val app = FirebaseApp.initializeApp(appCtx, manualOptions)
                lastFailureReason = ""
                Log.d(TAG, "FirebaseApp initialized via explicit resource FirebaseOptions: ${app.name}")
                return FirebaseInitResult(true, app.name)
            }

            val msg = "Firebase কনফিগারেশন রিসোর্স (google_app_id / google_api_key / project_id) পাওয়া যায়নি।"
            lastFailureReason = msg
            Log.e(TAG, msg)
            FirebaseInitResult(false, reason = msg)
        } catch (e: Exception) {
            val msg = e.message ?: e::class.java.simpleName
            lastFailureReason = msg
            Log.e(TAG, "Unexpected failure initializing FirebaseApp", e)
            FirebaseInitResult(false, reason = msg)
        }
    }

    private fun readStringRes(context: Context, name: String): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        return if (id != 0) context.getString(id).trim() else ""
    }

    private fun buildOptionsFromResources(context: Context): FirebaseOptions? {
        val appId = readStringRes(context, "google_app_id")
        val apiKey = readStringRes(context, "google_api_key")
        val projectId = readStringRes(context, "project_id")
        val senderId = readStringRes(context, "gcm_defaultSenderId")
        val storageBucket = readStringRes(context, "google_storage_bucket")
        if (appId.isBlank() || apiKey.isBlank() || projectId.isBlank()) {
            Log.e(
                TAG,
                "Missing generated Firebase resources: appIdPresent=${appId.isNotBlank()}, " +
                    "apiKeyPresent=${apiKey.isNotBlank()}, projectIdPresent=${projectId.isNotBlank()}"
            )
            return null
        }
        return FirebaseOptions.Builder()
            .setApplicationId(appId)
            .setApiKey(apiKey)
            .setProjectId(projectId)
            .apply {
                if (senderId.isNotBlank()) setGcmSenderId(senderId)
                if (storageBucket.isNotBlank()) setStorageBucket(storageBucket)
            }
            .build()
    }

    fun lastError(): String = lastFailureReason
}

fun configureAppCheck(context: Context, intent: Intent?): FirebaseInitResult {
    val appCtx = context.applicationContext ?: context
    val initStatus = FirebaseBootstrap.ensureFirebaseApp(appCtx)
    if (!initStatus.isInitialized) {
        Log.e(TAG, "Skipping App Check setup because FirebaseApp is not initialized: ${initStatus.reason}")
        return initStatus
    }
    return try {
        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = appCtx.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() ensures the secret is written before provider init.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = appCtx.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                appCtx.packageName
            )
            if (resId != 0) {
                val siteKey = appCtx.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
        initStatus
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        initStatus
    }
}
