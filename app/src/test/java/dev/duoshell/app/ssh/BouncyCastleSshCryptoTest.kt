/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.StringReader
import java.io.StringWriter
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Security
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.PKCS8Generator
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8DecryptorProviderBuilder
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo
import org.bouncycastle.pkcs.PKCSException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class BouncyCastleSshCryptoTest {

    private data class JSchKeySpec(
        val label: String,
        val keyType: Int,
        val keySize: Int,
        val expectedSshType: String,
        val supportsJschPemExport: Boolean,
        val signatureAlgorithms: List<String>
    )

    private data class JcaSignSpec(
        val keyAlgorithm: String,
        val expectedSshType: String,
        val signatureAlgorithm: String,
        val keySize: Int? = null,
        val ecCurveName: String? = null
    )

    @Before
    fun setUp() {
        SshKeyGenerator.ensureCryptoProvider()
    }

    @Test
    fun `ensureCryptoProvider registers BouncyCastleProvider at fallback priority without shadowing platform providers`() {
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.insertProviderAt(BouncyCastleProvider(), 1)
        SshKeyGenerator.ensureCryptoProvider()
        val provider = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        assertNotNull("BouncyCastle provider must be registered", provider)
        assertEquals(BouncyCastleProvider::class.java, provider.javaClass)
        val providers = Security.getProviders()
        if (providers.size > 1) {
            assertNotEquals(
                "BouncyCastle provider must stay at fallback priority so hardware Keystore ciphers never hit BC",
                provider,
                providers.firstOrNull()
            )
            assertEquals(provider, providers.lastOrNull())
        }
    }

    @Test
    fun `generated Ed25519 keypair encodes host key fingerprint and signs payloads via JSch`() {
        val generated = SshKeyGenerator.generateKeyPair("duoshell-ed25519")
        assertTrue(generated.privateKeyPem.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertTrue(generated.publicKeyAuthorizedLine.startsWith("ssh-ed25519 "))

        val jsch = JSch()
        val privBytes = generated.privateKeyPem.toByteArray(Charsets.UTF_8)
        jsch.addIdentity("generated-ed25519", privBytes, null, null)
        assertEquals(listOf("generated-ed25519"), jsch.identityNames.toList())

        val loaded = KeyPair.load(jsch, privBytes, null)
        try {
            assertEquals(KeyPair.ED25519, loaded.keyType)
            assertEquals("ssh-ed25519", loaded.keyTypeString)
            assertHostKeyAndFingerprint(jsch, loaded.publicKeyBlob, "ssh-ed25519")
            assertSignAndVerify(loaded, "ssh-ed25519")
        } finally {
            loaded.dispose()
        }
    }

    @Test
    fun `JSch keypair generation host key encoding and sign-verify work for Ed25519 ECDSA and RSA`() {
        val specs = listOf(
            JSchKeySpec("Ed25519", KeyPair.ED25519, 256, "ssh-ed25519", false, listOf("ssh-ed25519")),
            JSchKeySpec("ECDSA-P256", KeyPair.ECDSA, 256, "ecdsa-sha2-nistp256", true, listOf("ecdsa-sha2-nistp256")),
            JSchKeySpec("RSA-2048", KeyPair.RSA, 2048, "ssh-rsa", true, listOf("rsa-sha2-256", "rsa-sha2-512"))
        )

        for (spec in specs) {
            val jsch = JSch()
            val generated = KeyPair.genKeyPair(jsch, spec.keyType, spec.keySize)
            val pubOut = ByteArrayOutputStream()
            val privOut = ByteArrayOutputStream()
            try {
                assertEquals("${spec.label} keyType", spec.keyType, generated.keyType)
                assertEquals("${spec.label} keyTypeString", spec.expectedSshType, generated.keyTypeString)
                assertHostKeyAndFingerprint(jsch, generated.publicKeyBlob, spec.expectedSshType)
                generated.writePublicKey(pubOut, "duoshell-${spec.label}")
                assertTrue(
                    "${spec.label} public key line must start with ${spec.expectedSshType}",
                    pubOut.toString(Charsets.UTF_8).startsWith("${spec.expectedSshType} ")
                )
                for (alg in spec.signatureAlgorithms) {
                    assertSignAndVerify(generated, alg)
                }
                if (spec.supportsJschPemExport) {
                    generated.writePrivateKey(privOut)
                }
            } finally {
                generated.dispose()
            }

            if (spec.supportsJschPemExport) {
                val privBytes = privOut.toByteArray()
                val pubBytes = pubOut.toByteArray()
                val reloaded = KeyPair.load(jsch, privBytes, pubBytes)
                try {
                    assertFalse("${spec.label} plaintext key should not report encrypted", reloaded.isEncrypted)
                    for (alg in spec.signatureAlgorithms) {
                        assertSignAndVerify(reloaded, alg)
                    }
                    jsch.addIdentity("id-${spec.label}", privBytes, pubBytes, null)
                    assertTrue(jsch.identityNames.contains("id-${spec.label}"))
                } finally {
                    reloaded.dispose()
                }
            }
        }
    }

    @Test
    fun `BouncyCastle JCA Ed25519 ECDSA and RSA sign and verify work without PQC resources`() {
        val specs = listOf(
            JcaSignSpec(
                keyAlgorithm = "Ed25519",
                expectedSshType = "ssh-ed25519",
                signatureAlgorithm = "Ed25519"
            ),
            JcaSignSpec(
                keyAlgorithm = "EC",
                expectedSshType = "ecdsa-sha2-nistp256",
                signatureAlgorithm = "SHA256withECDSA",
                ecCurveName = "secp256r1"
            ),
            JcaSignSpec(
                keyAlgorithm = "RSA",
                expectedSshType = "ssh-rsa",
                signatureAlgorithm = "SHA256withRSA",
                keySize = 2048
            )
        )

        for (spec in specs) {
            val kp = generateBouncyCastleKeyPair(spec)
            assertJcaRoundTrip(kp.private, kp.public, spec.signatureAlgorithm)
        }
    }

    @Test
    fun `JSch BouncyCastle Ed25519 backend generates keys and signs without JCE EdDSA`() {
        val gen = com.jcraft.jsch.bc.KeyPairGenEdDSA()
        gen.init("Ed25519", 256)
        assertEquals(32, gen.pub.size)
        assertEquals(32, gen.prv.size)

        val payload = "duoshell-bc-ed25519-payload".toByteArray(Charsets.UTF_8)
        val tampered = "duoshell-bc-ed25519-tampered".toByteArray(Charsets.UTF_8)

        val signer = com.jcraft.jsch.bc.SignatureEd25519()
        signer.init()
        signer.setPrvKey(gen.prv)
        signer.update(payload)
        val signature = signer.sign()
        assertEquals(64, signature.size)
        val wireSignature = encodeSshSignatureBlob("ssh-ed25519", signature)

        val verifier = com.jcraft.jsch.bc.SignatureEd25519()
        verifier.init()
        verifier.setPubKey(gen.pub)
        verifier.update(payload)
        assertTrue("BC Ed25519 backend must verify valid signature", verifier.verify(wireSignature))

        val tamperedVerifier = com.jcraft.jsch.bc.SignatureEd25519()
        tamperedVerifier.init()
        tamperedVerifier.setPubKey(gen.pub)
        tamperedVerifier.update(tampered)
        assertFalse("BC Ed25519 backend must reject tampered payload", tamperedVerifier.verify(wireSignature))
    }

    @Test
    fun `encrypted private key KDF and cipher round-trips succeed for JSch and BouncyCastle PKCS8`() {
        val passphrase = "duoshell-passphrase-#65!"
        val passphraseBytes = passphrase.toByteArray(Charsets.UTF_8)
        val wrongPassphrase = "wrong-passphrase"

        for ((label, keyType, keySize) in listOf(
            Pair("ECDSA-P256", KeyPair.ECDSA) to 256,
            Pair("RSA-2048", KeyPair.RSA) to 2048
        ).map { Triple(it.first.first, it.first.second, it.second) }) {
            val jsch = JSch()
            val kp = KeyPair.genKeyPair(jsch, keyType, keySize)
            val encPrivOut = ByteArrayOutputStream()
            val pubOut = ByteArrayOutputStream()
            val expectedType: String
            try {
                expectedType = kp.keyTypeString
                kp.writePrivateKey(encPrivOut, passphraseBytes)
                kp.writePublicKey(pubOut, "enc-$label")
            } finally {
                kp.dispose()
            }

            val encPrivBytes = encPrivOut.toByteArray()
            val pubBytes = pubOut.toByteArray()
            assertEncryptedJschRoundTrip(
                jsch = jsch,
                name = "enc-$label",
                encryptedPrivateBytes = encPrivBytes,
                publicBytes = pubBytes,
                passphrase = passphrase,
                wrongPassphrase = wrongPassphrase,
                expectedSshType = expectedType
            )
        }

        // Verify BouncyCastle PKCS#8 PBKDF2-HMAC-SHA256 + AES-256-CBC round-trip across Ed25519, ECDSA, and RSA,
        // and confirm JSch loads/decrypts/signs with those encrypted PKCS#8 keys as well.
        for (spec in listOf(
            JcaSignSpec("Ed25519", "ssh-ed25519", "Ed25519"),
            JcaSignSpec("EC", "ecdsa-sha2-nistp256", "SHA256withECDSA", ecCurveName = "secp256r1"),
            JcaSignSpec("RSA", "ssh-rsa", "SHA256withRSA", keySize = 2048)
        )) {
            val original = generateBouncyCastleKeyPair(spec)

            val encryptor = JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC)
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .setPRF(PKCS8Generator.PRF_HMACSHA256)
                .setIterationCount(2048)
                .setPassword(passphrase.toCharArray())
                .build()

            // Normalize to PKCS#8 v1 (version=0, matching OpenSSL/JSch KeyPairPKCS8) for cross-compatibility
            val rawInfo = PrivateKeyInfo.getInstance(original.private.encoded)
            val v1Info = PrivateKeyInfo(rawInfo.privateKeyAlgorithm, rawInfo.parsePrivateKey())

            val pemWriter = StringWriter()
            JcaPEMWriter(pemWriter).use { writer ->
                writer.writeObject(PKCS8Generator(v1Info, encryptor))
            }
            val encryptedPem = pemWriter.toString()
            assertTrue(encryptedPem.contains("BEGIN ENCRYPTED PRIVATE KEY"))

            val parsed = PEMParser(StringReader(encryptedPem)).use { parser ->
                parser.readObject() as PKCS8EncryptedPrivateKeyInfo
            }

            val wrongDecryptor = JceOpenSSLPKCS8DecryptorProviderBuilder()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .build(wrongPassphrase.toCharArray())
            try {
                parsed.decryptPrivateKeyInfo(wrongDecryptor)
                fail("Expected PKCSException for wrong passphrase on ${spec.keyAlgorithm}")
            } catch (_: PKCSException) {
                // Expected decryption failure for wrong passphrase
            }

            val validDecryptor = JceOpenSSLPKCS8DecryptorProviderBuilder()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .build(passphrase.toCharArray())
            val privateKeyInfo = parsed.decryptPrivateKeyInfo(validDecryptor)
            val recoveredPrivate = JcaPEMKeyConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .getPrivateKey(privateKeyInfo)

            assertJcaRoundTrip(recoveredPrivate, original.public, spec.signatureAlgorithm)

            assertEncryptedJschRoundTrip(
                jsch = JSch(),
                name = "pkcs8-${spec.keyAlgorithm}",
                encryptedPrivateBytes = encryptedPem.toByteArray(Charsets.UTF_8),
                publicBytes = null,
                passphrase = passphrase,
                wrongPassphrase = wrongPassphrase,
                expectedSshType = spec.expectedSshType
            )
        }
    }

    @Test
    fun `app packaging config excludes org bouncycastle pqc resources`() {
        val buildGradle = resolveRepoFile("app/build.gradle.kts")
        val content = buildGradle.readText(Charsets.UTF_8)
        assertTrue(
            "Expected app/build.gradle.kts packaging.resources to exclude org/bouncycastle/pqc/**",
            content.contains("""excludes += "org/bouncycastle/pqc/**"""")
        )
    }

    private fun generateBouncyCastleKeyPair(spec: JcaSignSpec): java.security.KeyPair {
        val kpg = KeyPairGenerator.getInstance(spec.keyAlgorithm, BouncyCastleProvider.PROVIDER_NAME)
        when {
            spec.ecCurveName != null -> kpg.initialize(ECGenParameterSpec(spec.ecCurveName))
            spec.keySize != null -> kpg.initialize(spec.keySize)
        }
        return kpg.generateKeyPair()
    }

    private fun assertEncryptedJschRoundTrip(
        jsch: JSch,
        name: String,
        encryptedPrivateBytes: ByteArray,
        publicBytes: ByteArray?,
        passphrase: String,
        wrongPassphrase: String,
        expectedSshType: String
    ) {
        val reloaded = KeyPair.load(jsch, encryptedPrivateBytes, publicBytes)
        try {
            assertTrue("$name encrypted key must report isEncrypted=true", reloaded.isEncrypted)
            assertFalse("$name wrong passphrase must fail decrypt", reloaded.decrypt(wrongPassphrase))
            assertTrue("$name valid passphrase must decrypt", reloaded.decrypt(passphrase))
            assertEquals(expectedSshType, reloaded.keyTypeString)
            assertHostKeyAndFingerprint(jsch, reloaded.publicKeyBlob, expectedSshType)
            assertSignAndVerify(reloaded, expectedSshType)
        } finally {
            reloaded.dispose()
        }

        val passphraseBytes = passphrase.toByteArray(Charsets.UTF_8)
        jsch.addIdentity(name, encryptedPrivateBytes, publicBytes, passphraseBytes)
        assertTrue(jsch.identityNames.contains(name))
    }

    private fun assertHostKeyAndFingerprint(jsch: JSch, publicKeyBlob: ByteArray, expectedType: String) {
        val hostKey = HostKey("duoshell.example.org", publicKeyBlob)
        assertEquals(expectedType, hostKey.type)
        assertTrue("HostKey base64 payload must not be blank", hostKey.key.isNotBlank())
        val fingerprint = hostKey.getFingerPrint(jsch)
        assertTrue(
            "Expected SHA256 host key fingerprint, got '$fingerprint'",
            fingerprint.startsWith("SHA256:") && fingerprint.length > "SHA256:".length
        )
    }

    private fun assertSignAndVerify(keyPair: KeyPair, signatureAlgorithm: String) {
        val payload = "duoshell-ssh-auth-challenge:$signatureAlgorithm".toByteArray(Charsets.UTF_8)
        val tampered = "duoshell-ssh-auth-tampered:$signatureAlgorithm".toByteArray(Charsets.UTF_8)
        val signature = keyPair.getSignature(payload, signatureAlgorithm)
        assertNotNull("Signature bytes must not be null for $signatureAlgorithm", signature)
        assertTrue("Signature bytes must not be empty for $signatureAlgorithm", signature.isNotEmpty())

        // KeyPair.getVerifier(...) returns an already-initialized verifier bound to the public key.
        val verifier = keyPair.getVerifier(signatureAlgorithm)
        assertNotNull("Verifier must not be null for $signatureAlgorithm", verifier)
        verifier.update(payload)
        assertTrue("Valid signature must verify for $signatureAlgorithm", verifier.verify(signature))

        val tamperedVerifier = keyPair.getVerifier(signatureAlgorithm)
        assertNotNull("Tampered verifier must not be null for $signatureAlgorithm", tamperedVerifier)
        tamperedVerifier.update(tampered)
        assertFalse(
            "Tampered payload must fail verification for $signatureAlgorithm",
            tamperedVerifier.verify(signature)
        )
    }

    private fun assertJcaRoundTrip(privateKey: PrivateKey, publicKey: PublicKey, signatureAlgorithm: String) {
        val payload = "duoshell-jca-payload:$signatureAlgorithm".toByteArray(Charsets.UTF_8)
        val tampered = "duoshell-jca-tampered:$signatureAlgorithm".toByteArray(Charsets.UTF_8)

        val signer = Signature.getInstance(signatureAlgorithm, BouncyCastleProvider.PROVIDER_NAME)
        signer.initSign(privateKey)
        signer.update(payload)
        val sigBytes = signer.sign()

        val verifier = Signature.getInstance(signatureAlgorithm, BouncyCastleProvider.PROVIDER_NAME)
        verifier.initVerify(publicKey)
        verifier.update(payload)
        assertTrue("JCA verify must succeed for $signatureAlgorithm", verifier.verify(sigBytes))

        val tamperedVerifier = Signature.getInstance(signatureAlgorithm, BouncyCastleProvider.PROVIDER_NAME)
        tamperedVerifier.initVerify(publicKey)
        tamperedVerifier.update(tampered)
        assertFalse(
            "JCA verify must reject tampered payload for $signatureAlgorithm",
            tamperedVerifier.verify(sigBytes)
        )
    }

    private fun encodeSshSignatureBlob(algorithm: String, rawSignature: ByteArray): ByteArray {
        val algBytes = algorithm.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(8 + algBytes.size + rawSignature.size)
        DataOutputStream(out).use { dos ->
            dos.writeInt(algBytes.size)
            dos.write(algBytes)
            dos.writeInt(rawSignature.size)
            dos.write(rawSignature)
        }
        return out.toByteArray()
    }

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(File("."), File(".."), File("../.."))
            .map { it.canonicalFile }
            .distinct()
        return candidates
            .map { File(it, relativePath) }
            .firstOrNull { it.isFile }
            ?: throw IllegalStateException(
                "Could not locate '$relativePath' from working directory '${File(".").canonicalPath}' " +
                    "(searched: ${candidates.joinToString { File(it, relativePath).path }})"
            )
    }
}
