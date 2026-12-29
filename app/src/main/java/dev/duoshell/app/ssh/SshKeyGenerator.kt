/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import java.io.StringWriter
import java.security.SecureRandom
import java.security.Security
import java.util.Base64
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter

data class GeneratedSshKeyPair(
    val privateKeyPem: String,
    val publicKeyAuthorizedLine: String
)

object SshKeyGenerator : SshKeyPairGenerator {

    /**
     * Registers the full BouncyCastle JCA provider at fallback priority (replacing Android's
     * stripped system `"BC"` provider without jumping ahead of `AndroidOpenSSL` or
     * `AndroidKeyStoreBCWorkaround` for hardware-backed Keystore keys).
     */
    @Synchronized
    fun ensureCryptoProvider() {
        val existing = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (existing?.javaClass == BouncyCastleProvider::class.java) {
            val providers = Security.getProviders()
            if (providers.size > 1 && providers.first() === existing) {
                Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
                Security.addProvider(BouncyCastleProvider())
            }
            return
        }
        if (existing != null) {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        }
        Security.addProvider(BouncyCastleProvider())
    }

    /**
     * Generates a standard OpenSSH Ed25519 keypair (`OPENSSH PRIVATE KEY` + `ssh-ed25519` public line)
     * locally on device using BouncyCastle. Compatible with OpenSSH `sshd` and `mwiede:jsch`.
     */
    override fun generateKeyPair(comment: String): GeneratedSshKeyPair {
        ensureCryptoProvider()

        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val keyPair = generator.generateKeyPair()

        val privParams = keyPair.private as Ed25519PrivateKeyParameters
        val pubParams = keyPair.public as Ed25519PublicKeyParameters

        val openSshPrivBytes = OpenSSHPrivateKeyUtil.encodePrivateKey(privParams)
        val pemWriter = StringWriter()
        PemWriter(pemWriter).use { writer ->
            writer.writeObject(PemObject("OPENSSH PRIVATE KEY", openSshPrivBytes))
        }

        val openSshPubBytes = OpenSSHPublicKeyUtil.encodePublicKey(pubParams)
        val pubBase64 = Base64.getEncoder().encodeToString(openSshPubBytes)
        val authorizedLine = "ssh-ed25519 $pubBase64 $comment"

        return GeneratedSshKeyPair(
            privateKeyPem = pemWriter.toString().trim(),
            publicKeyAuthorizedLine = authorizedLine
        )
    }
}
