package com.byd.splitpatcher

import android.content.Context
import com.android.apksig.ApkSigner
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Date

class LocalSigner(private val context: Context) {

    companion object {
        private const val KEYSTORE_FILE = "split_patcher_signer.p12"
        private const val KEYSTORE_PASS = "splitpatcher2026"
        private const val KEY_ALIAS = "byd_split_key"
        private const val BC_PROVIDER = "BC"
    }

    private fun ensureBouncyCastle() {
        val existing = Security.getProvider(BC_PROVIDER)
        if (existing == null || existing.javaClass.name != BouncyCastleProvider::class.java.name) {
            Security.removeProvider(BC_PROVIDER)
            Security.addProvider(BouncyCastleProvider())
        }
    }

    fun getOrCreateSignerConfig(): ApkSigner.SignerConfig {
        ensureBouncyCastle()
        val ksFile = File(context.filesDir, KEYSTORE_FILE)
        val ks = KeyStore.getInstance("PKCS12", BC_PROVIDER)
        val passChars = KEYSTORE_PASS.toCharArray()

        if (ksFile.exists()) {
            FileInputStream(ksFile).use { ks.load(it, passChars) }
            val privateKey = ks.getKey(KEY_ALIAS, passChars) as PrivateKey
            val cert = ks.getCertificate(KEY_ALIAS) as X509Certificate
            return ApkSigner.SignerConfig.Builder(KEY_ALIAS, privateKey, listOf(cert)).build()
        }

        val kpg = KeyPairGenerator.getInstance("RSA", BC_PROVIDER)
        kpg.initialize(2048, SecureRandom())
        val keyPair = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 30L * 365 * 24 * 60 * 60 * 1000)
        val serial = BigInteger(64, SecureRandom()).abs()
        val dn = X500Name("CN=SplitPatcher Local, OU=BYD, O=Local, C=CN")

        val certBuilder = JcaX509v3CertificateBuilder(
            dn,
            serial,
            notBefore,
            notAfter,
            dn,
            keyPair.public,
        )
        val contentSigner = JcaContentSignerBuilder("SHA256withRSA")
            .setProvider(BC_PROVIDER)
            .build(keyPair.private)
        val certHolder = certBuilder.build(contentSigner)
        val cert = JcaX509CertificateConverter()
            .setProvider(BC_PROVIDER)
            .getCertificate(certHolder)

        ks.load(null, passChars)
        ks.setKeyEntry(KEY_ALIAS, keyPair.private, passChars, arrayOf(cert))
        FileOutputStream(ksFile).use { ks.store(it, passChars) }

        return ApkSigner.SignerConfig.Builder(KEY_ALIAS, keyPair.private, listOf(cert)).build()
    }

    fun signApk(inputAlignedApk: File, outputSignedApk: File) {
        val signerConfig = getOrCreateSignerConfig()
        val signer = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputAlignedApk)
            .setOutputApk(outputSignedApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setMinSdkVersion(21)
            .build()
        signer.sign()
    }
}
