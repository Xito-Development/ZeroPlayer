package dev.xito.player.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra los datos delicados que se guardan en el móvil (sesión de YouTube Music, de Discord, tokens y claves) con
 * una clave AES-256 que vive en el almacén seguro de Android (Keystore) y nunca sale de él. Así, aunque alguien
 * copiara los archivos de la app, no podría leerlos.
 */
object SecureStore {
    private const val ALIAS = "zp_secrets_v1"
    const val PREFIX = "enc1:"

    @Synchronized
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return kg.generateKey()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    /** Texto cifrado listo para guardar ("" se queda vacío). Si el almacén seguro fallara, se guarda tal cual. */
    fun enc(plain: String): String {
        if (plain.isEmpty()) return ""
        return runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            PREFIX + b64(c.iv) + ":" + b64(c.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }.getOrElse {
            // Sin el almacén seguro de Android (muy raro: móviles con el Keystore roto) se guarda tal cual dentro de la
            // app, que no se copia a la nube; queda apuntado en el diagnóstico.
            dev.xito.player.features.Diag.e("securestore", "no se pudo cifrar", it); plain
        }
    }

    /** Descifra lo guardado. Lo que no está cifrado (de versiones anteriores) se devuelve tal cual. */
    fun dec(stored: String?): String? {
        if (stored == null || !stored.startsWith(PREFIX)) return stored
        return runCatching {
            val (iv, ct) = stored.removePrefix(PREFIX).split(':', limit = 2)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(iv)))
            String(c.doFinal(unb64(ct)), Charsets.UTF_8)
        }.getOrNull()
    }
}
