package com.hurleywong.liverecord

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal enum class VisionProvider(
    val label: String,
    val defaultEndpoint: String,
    val defaultModel: String,
    val hint: String
) {
    GEMINI(
        "Gemini",
        "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
        "gemini-2.5-flash",
        "Google AI Studio 免费额度支持图片识别，需保持网络可达。"
    ),
    QWEN(
        "通义千问",
        "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
        "qwen-vl-max",
        "阿里云百炼国内直连，对中文演唱会订单与票夹截图准确率高。"
    ),
    GLM(
        "智谱 GLM",
        "https://open.bigmodel.cn/api/paas/v4/chat/completions",
        "glm-4v-flash",
        "智谱开放平台国内直连，glm-4v-flash 提供免费视觉额度。"
    ),
    DOUBAO(
        "豆包视觉",
        "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
        "",
        "火山方舟国内直连，模型栏请填写你在方舟创建的视觉推理接入点 ID（ep-…）或模型名。"
    ),
    OPENAI(
        "OpenAI",
        "https://api.openai.com/v1/chat/completions",
        "gpt-4o-mini",
        "OpenAI 官方视觉接口。"
    ),
    CUSTOM(
        "自定义",
        "",
        "",
        "支持任意 OpenAI 兼容的 HTTPS 视觉模型接口（/chat/completions）。"
    )
}

internal data class VisionConfig(
    val enabled: Boolean = false,
    val provider: VisionProvider = VisionProvider.QWEN,
    val endpoint: String = VisionProvider.QWEN.defaultEndpoint,
    val model: String = VisionProvider.QWEN.defaultModel,
    val hasKey: Boolean = false
) {
    val active: Boolean get() = enabled && hasKey && validEndpoint(endpoint) && model.isNotBlank()

    val summary: String get() = when {
        active -> "已启用 · ${provider.label}"
        hasKey -> "已配置（未开启）"
        else -> "未设置（离线 OCR）"
    }

    companion object {
        fun validEndpoint(url: String): Boolean = runCatching {
            val trimmed = url.trim()
            val u = URI(trimmed)
            u.scheme == "https" && !u.host.isNullOrBlank() && u.userInfo == null &&
                u.port in listOf(-1, 443) && trimmed.length <= 512
        }.getOrDefault(false)
    }
}

/** Encrypts the user's own vision API key in Android Keystore. Excluded from SQLite backups. */
internal class VisionAccess(context: Context, private val alias: String = "vision-api-key") {
    private val keyPrefs = context.getSharedPreferences(alias, Context.MODE_PRIVATE)
    private val cfgPrefs = context.getSharedPreferences("vision-config", Context.MODE_PRIVATE)

    val saved get() = keyPrefs.contains("key")

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun config(): VisionConfig {
        val provider = runCatching {
            VisionProvider.valueOf(cfgPrefs.getString("provider", VisionProvider.QWEN.name).orEmpty())
        }.getOrDefault(VisionProvider.QWEN)
        val endpoint = cfgPrefs.getString("endpoint", provider.defaultEndpoint).orEmpty()
        val model = cfgPrefs.getString("model", provider.defaultModel).orEmpty()
        val enabled = cfgPrefs.getBoolean("enabled", false)
        return VisionConfig(enabled, provider, endpoint, model, saved)
    }

    fun saveConfig(enabled: Boolean, provider: VisionProvider, endpoint: String, model: String, newKey: String? = null) {
        if (!newKey.isNullOrBlank()) saveKey(newKey.trim())
        cfgPrefs.edit {
            putBoolean("enabled", enabled)
            putString("provider", provider.name)
            putString("endpoint", endpoint.trim())
            putString("model", model.trim())
        }
    }

    fun readKey(): String? {
        val value = keyPrefs.getString("key", null) ?: return null
        val key = store().getKey(alias, null) as? SecretKey ?: error("Missing keystore key")
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8)
    }

    fun saveKey(value: String) {
        val key = store().getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256).build()
                )
                generateKey()
            }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
        keyPrefs.edit { putString("key", encoded) }
    }

    fun clearKey() {
        keyPrefs.edit { clear() }
        cfgPrefs.edit { putBoolean("enabled", false) }
        runCatching { store().deleteEntry(alias) }
    }
}
