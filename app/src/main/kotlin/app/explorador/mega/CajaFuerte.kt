package app.explorador.mega

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Guarda textos secretos cifrados con una clave que no puede salir del almacén seguro de Android. */
class CajaFuerte(contexto: Context) {
    private val datos = contexto.getSharedPreferences("caja-fuerte", Context.MODE_PRIVATE)

    fun guardar(nombre: String, secreto: String) {
        val cifrador = Cipher.getInstance(CIFRADO).apply { init(Cipher.ENCRYPT_MODE, clave()) }
        val cifrado = cifrador.iv + cifrador.doFinal(secreto.toByteArray())
        datos.edit().putString(nombre, Base64.encodeToString(cifrado, Base64.NO_WRAP)).apply()
    }

    /** Null si no hay nada guardado o si ya no se puede descifrar. */
    fun leer(nombre: String): String? = runCatching {
        val cifrado = Base64.decode(datos.getString(nombre, null) ?: return null, Base64.NO_WRAP)
        val cifrador = Cipher.getInstance(CIFRADO)
        cifrador.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, cifrado, 0, LARGO_IV))
        String(cifrador.doFinal(cifrado, LARGO_IV, cifrado.size - LARGO_IV))
    }.getOrNull()

    fun contiene(nombre: String) = datos.contains(nombre)

    fun borrar(nombre: String) = datos.edit().remove(nombre).apply()

    private fun clave(): SecretKey {
        val almacen = KeyStore.getInstance(ALMACEN).apply { load(null) }
        (almacen.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        val uso = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ALMACEN).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, uso)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val ALMACEN = "AndroidKeyStore"
        const val ALIAS = "explorador-secretos"
        const val CIFRADO = "AES/GCM/NoPadding"
        const val LARGO_IV = 12
    }
}
