package ir.ava

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Card(val name: String, val number: String)

/**
 * شماره کارت‌ها، رمزگذاری‌شده با کلیدی که از گوشی بیرون نمی‌رود.
 * فقط شماره نگه داشته می‌شود؛ رمز و CVV2 را ذخیره نکنید.
 */
class Cards(context: Context) {
    private val file = File(context.filesDir, "cards.bin")

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
    }

    fun list(): List<Card> {
        if (!file.exists()) return emptyList()
        val data = file.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        return String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8)
            .lines().filter { '\t' in it }
            .map { Card(it.substringBefore('\t'), it.substringAfter('\t')) }
    }

    private fun save(cards: List<Card>) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val text = cards.joinToString("") { "${it.name}\t${it.number}\n" }
        file.writeBytes(cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    fun add(name: String, number: String) =
        save(list() + Card(name.replace('\t', ' ').replace('\n', ' '), number))

    fun delete(number: Int) = save(list().filterIndexed { i, _ -> i != number - 1 })

    companion object {
        private const val ALIAS = "ava-cards"

        /** ۱۶ رقم از متن، حتی با رقم فارسی، فاصله یا خط تیره؛ وگرنه null. */
        fun clean(input: String): String? {
            val digits = input.filter { !it.isWhitespace() && it != '-' }.map {
                when (it) {
                    in '۰'..'۹' -> '0' + (it - '۰')
                    in '٠'..'٩' -> '0' + (it - '٠')
                    else -> it
                }
            }.joinToString("")
            return digits.takeIf { d -> d.length == 16 && d.all { it in '0'..'9' } }
        }

        /** رقم کنترل کارت؛ برای فهمیدن اشتباه تایپی. */
        fun valid(number: String): Boolean = number.reversed().mapIndexed { i, c ->
            val d = (c - '0') * (if (i % 2 == 1) 2 else 1)
            if (d > 9) d - 9 else d
        }.sum() % 10 == 0

        /** دو رقم دو رقم خوانده می‌شود؛ بعد از هر چهار رقم مکث بلندتر است. */
        fun spoken(number: String): String = number.chunked(4).joinToString(". ") { group ->
            group.chunked(2).joinToString("، ") { pair ->
                if (pair.startsWith("0")) pair.map { AvaBrain.spell(it - '0') }.joinToString(" ")
                else AvaBrain.spell(pair.toInt())
            }
        } + "."
    }
}
