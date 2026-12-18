package com.aliothmoon.maafw.vision

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class VisionSettings(val endpoint: String, val model: String, val hasKey: Boolean) {
    fun url(): HttpUrl {
        require(endpoint.length in 1..512 && endpoint.all { it in '!'..'~' })
        require(model.length in 1..128 && model.all { it in '!'..'~' })
        val url = endpoint.toHttpUrl()
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        require(url.query == null && url.fragment == null && '@' !in endpoint && '\\' !in endpoint)
        return url
    }
}

internal class VisionStore(context: Context) {
    private val aiStore = com.aliothmoon.maafw.ai.AiStore(context)

    fun consumeRequest() = aiStore.consumeRequest()

    private val prefs = context.getSharedPreferences("vision_api", Context.MODE_PRIVATE)

    fun read() = VisionSettings(
        prefs.getString("endpoint", null) ?: "https://api.openai.com/v1/chat/completions",
        prefs.getString("model", null) ?: "gpt-4o-mini",
        prefs.contains("encrypted"),
    )

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    fun save(settings: VisionSettings, token: String) {
        val url = settings.url()
        val edit = prefs.edit()
        if (token.isEmpty()) {
            // Never silently forward an existing provider's secret to a new endpoint.
            require(read().let { it.hasKey && it.url() == url })
        } else {
            require(token.length <= 2048 && token.all { it in '!'..'~' })
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, key(true))
            cipher.updateAAD(url.toString().toByteArray())
            check(cipher.iv.size == 12)
            val sealed = cipher.iv + cipher.doFinal(token.toByteArray())
            edit.putString("encrypted", Base64.encodeToString(sealed, Base64.NO_WRAP))
        }
        check(edit.putString("endpoint", settings.endpoint).putString("model", settings.model).commit())
    }

    fun token(settings: VisionSettings): String {
        val sealed = Base64.decode(checkNotNull(prefs.getString("encrypted", null)), Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, sealed, 0, 12))
        cipher.updateAAD(settings.url().toString().toByteArray())
        return cipher.doFinal(sealed, 12, sealed.size - 12).decodeToString()
    }

    fun clear() {
        check(prefs.edit().clear().commit())
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(ALIAS) }
    }

    private companion object {
        const val ALIAS = "appaxis.vision.api.v1"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
