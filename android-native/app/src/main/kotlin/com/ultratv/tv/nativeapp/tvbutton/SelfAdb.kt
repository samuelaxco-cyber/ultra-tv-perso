package com.ultratv.tv.nativeapp.tvbutton

import android.content.ComponentName
import android.content.Context
import com.ultratv.tv.nativeapp.RemoteLog
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec

/**
 * Active le service « bouton Direct » SANS ordinateur (1.5.43) : Fire OS ne liste pas, dans Accessibilité, les services des
 * applis installées hors Appstore, et le Mac ne joignait pas le Fire Stick (bandes Wi-Fi isolées par le routeur). Avec le
 * Débogage ADB activé, l'appli se connecte à l'ADB de l'appareil lui-même (127.0.0.1:5555) ; la télé demande une fois
 * « Autoriser le débogage ? ». Deux réglages seulement : la liste des services d'accessibilité (les autres gardés) et
 * l'accessibilité activée.
 * Clé : créée ici avec les outils d'Android (la création de dadb passe par java.util.Base64, absent de Fire OS 6 / API 25).
 */
object SelfAdb {
    sealed interface Result {
        data object Done : Result
        data class Failed(val why: String) : Result
    }

    fun enableTvButton(ctx: Context): Result = runCatching {
        val me = ComponentName(ctx, TvButtonService::class.java).flattenToString()
        dadb.Dadb.create("127.0.0.1", 5555, keyPair(ctx), 15_000, 15_000).use { adb ->
            val cur = adb.shell("settings get secure enabled_accessibility_services").output.trim()
            val list = cur.split(':').map { it.trim() }.filter { it.isNotEmpty() && it != "null" }
            val next = if (me in list) list else list + me
            adb.shell("settings put secure enabled_accessibility_services ${next.joinToString(":")}")
            adb.shell("settings put secure accessibility_enabled 1")
        }
        RemoteLog.info("keys", "tv service enabled by self adb")
        Result.Done as Result
    }.getOrElse { e ->
        RemoteLog.warn("keys", "self adb failed: ${e.javaClass.simpleName} ${e.message?.take(80)}")
        Result.Failed(e.javaClass.simpleName)
    }

    private fun keyPair(ctx: Context): dadb.AdbKeyPair {
        val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
        val priv = File(dir, "key.pk8"); val pub = File(dir, "key.pub")
        if (!priv.exists() || !pub.exists()) {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
            priv.writeBytes(kp.private.encoded)
            val b64 = android.util.Base64.encodeToString(adbPublicKey(kp.public as RSAPublicKey), android.util.Base64.NO_WRAP)
            pub.writeBytes("$b64 ultratv@firetv".toByteArray(Charsets.UTF_8))
        }
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(priv.readBytes()))
        // Comme dadb (readAdbPublicKey) : la clé publique se termine par un octet nul.
        return dadb.AdbKeyPair(key, pub.readBytes() + 0)
    }

    /** Clé publique RSA au format d'ADB (structure RSAPublicKey d'Android, petit-boutiste). */
    internal fun adbPublicKey(k: RSAPublicKey): ByteArray {
        val words = 64
        val r32 = BigInteger.ZERO.setBit(32)
        var n = k.modulus
        var rr = BigInteger.ZERO.setBit(2048).modPow(BigInteger.valueOf(2), n)
        val n0inv = r32.subtract(n.remainder(r32).modInverse(r32))
        val b = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(words)
        b.putInt(n0inv.toInt())
        repeat(words) { val q = n.divideAndRemainder(r32); n = q[0]; b.putInt(q[1].toInt()) }
        repeat(words) { val q = rr.divideAndRemainder(r32); rr = q[0]; b.putInt(q[1].toInt()) }
        b.putInt(k.publicExponent.toInt())
        return b.array()
    }
}
