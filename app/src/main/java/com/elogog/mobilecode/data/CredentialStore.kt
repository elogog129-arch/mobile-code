package com.elogog.mobilecode.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

class CredentialStore(context: Context) {
    private val preferences = EncryptedSharedPreferences.create(
        "mobile_code_credentials",
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var apiKey: String
        get() = preferences.getString(KEY_API_KEY, "") ?: ""
        set(value) {
            preferences.edit().putString(KEY_API_KEY, value).apply()
        }

    private companion object {
        const val KEY_API_KEY = "provider_api_key"
    }
}
