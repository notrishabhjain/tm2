package com.taskmind.data.settings

import android.content.Context

/**
 * Spec 2: API keys live in encrypted storage ([SecretBox]), never in DataStore
 * and never in the activity log.
 */
class SecretStore(context: Context) {

    private val box = SecretBox(context, "taskmind_secrets", "taskmind_secrets_plain")

    /** True when this phone cannot keep keys securely, so they last only until the app closes. */
    val memoryOnly: Boolean get() = box.memoryOnly

    var llmApiKey: String
        get() = box["llm_api_key"]
        set(value) = box.put("llm_api_key", value)

    /** The backup provider's key (OpenRouter by default). Blank means no backup. */
    var backupLlmApiKey: String
        get() = box["backup_llm_api_key"]
        set(value) = box.put("backup_llm_api_key", value)

    var asrApiKey: String
        get() = box["asr_api_key"]
        set(value) = box.put("asr_api_key", value)

    /** The mailbox's app password. Never the account password, and never logged. */
    var emailPassword: String
        get() = box["email_app_password"]
        set(value) = box.put("email_app_password", value)

    /**
     * The 64-digit key of the user's WhatsApp backup, kept once it has opened
     * one, so a later refresh does not ask for it again. Never logged.
     */
    var waBackupKey: String
        get() = box["wa_backup_key"]
        set(value) = box.put("wa_backup_key", value)

    /** Either provider can do the work, so either key counts. */
    fun hasLlmKey(): Boolean = llmApiKey.isNotBlank() || backupLlmApiKey.isNotBlank()
    fun hasAsrKey(): Boolean = asrApiKey.isNotBlank()

    fun clear() = box.clear()

    /** For display only. Never log a full key. */
    fun mask(key: String): String = when {
        key.isBlank() -> "not set"
        key.length <= 8 -> "set"
        else -> key.take(4) + "..." + key.takeLast(4)
    }
}
