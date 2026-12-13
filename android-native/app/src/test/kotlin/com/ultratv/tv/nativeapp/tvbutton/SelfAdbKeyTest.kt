package com.ultratv.tv.nativeapp.tvbutton

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.File
import java.security.interfaces.RSAPublicKey

/** La clé publique au format ADB est identique à celle que produit dadb lui-même (sur la JVM, où java.util.Base64 existe). */
class SelfAdbKeyTest {
    @Test fun formatAdb_identiqueADadb() {
        val dir = kotlin.io.path.createTempDirectory("adbk").toFile()
        val priv = File(dir, "k"); val pub = File(dir, "k.pub")
        dadb.AdbKeyPair.generate(priv, pub)
        val expected = java.util.Base64.getDecoder().decode(pub.readText().substringBefore(' '))
        val pem = priv.readText().lines().filter { !it.startsWith("-----") }.joinToString("")
        val kf = java.security.KeyFactory.getInstance("RSA")
        val pk = kf.generatePrivate(java.security.spec.PKCS8EncodedKeySpec(java.util.Base64.getDecoder().decode(pem))) as java.security.interfaces.RSAPrivateCrtKey
        val pubKey = kf.generatePublic(java.security.spec.RSAPublicKeySpec(pk.modulus, pk.publicExponent)) as RSAPublicKey
        assertArrayEquals(expected, SelfAdb.adbPublicKey(pubKey))
        dir.deleteRecursively()
    }
}
