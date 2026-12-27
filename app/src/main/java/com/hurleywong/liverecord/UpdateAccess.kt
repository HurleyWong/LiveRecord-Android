package com.hurleywong.liverecord

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The device key stays in Android Keystore. Nothing is added to the library or its backups. */
internal class UpdateAccess(context:Context,private val alias:String="github-release-read") {
    private val prefs=context.getSharedPreferences(alias,Context.MODE_PRIVATE)
    val saved get()=prefs.contains("token")
    private fun store()=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun read():String? {
        val value=prefs.getString("token",null) ?: return null
        try {
            val key=store().getKey(alias,null) as SecretKey
            val bytes=Base64.decode(value,Base64.NO_WRAP)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
            return cipher.doFinal(bytes,12,bytes.size-12).toString(Charsets.UTF_8)
        } catch(_:Exception) {
            throw UpdateError("无法读取设备上的授权，请移除本机授权后重新设置。",true)
        }
    }

    fun save(value:String) {
        try {
            val key=store().getKey(alias,null) as? SecretKey ?: KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
                    generateKey()
                }
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE,key)
            check(cipher.iv.size==12)
            val encoded=Base64.encodeToString(cipher.iv+cipher.doFinal(value.toByteArray()),Base64.NO_WRAP)
            prefs.edit { putString("token",encoded) }
        } catch(_:Exception) {
            throw UpdateError("无法加密保存授权，请使用 GitHub 发布页。",true)
        }
    }

    fun clear() {
        prefs.edit { clear() }
        runCatching { store().deleteEntry(alias) }
    }
}
