package cn.shipan.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ALIAS="shipan.deepseek.v1"
internal class AndroidVault(context:Context) {
    private val prefs=context.getSharedPreferences("deep",Context.MODE_PRIVATE)
    fun configured()=prefs.contains("sealed")
    private fun key():SecretKey {
        val vault=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (vault.getKey(ALIAS,null) as? SecretKey)?.let {return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(token:String) {
        val editor=prefs.edit()
        if(token.isBlank()) editor.clear()
        else {
            require(token.length in 8..512 && token.all {it.code in 33..126})
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE,key())
            editor.putString("sealed",Base64.encodeToString(cipher.iv+cipher.doFinal(token.toByteArray()),Base64.NO_WRAP))
        }
        check(editor.commit())
    }
    fun token():String {
        val bytes=Base64.decode(requireNotNull(prefs.getString("sealed",null)),Base64.NO_WRAP)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12))
        val secret=cipher.doFinal(bytes,12,bytes.size-12)
        return try { secret.decodeToString() } finally { secret.fill(0) }
    }
}
