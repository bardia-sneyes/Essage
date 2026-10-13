package com.essage.core.agents.server

import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.SecureRandom
import java.security.Security
import java.util.Base64

/** Essage's own SSH key: made on the phone, the private half never leaves it. */
data class SshKeyPair(
    /** OpenSSH private key (PEM, `-----BEGIN OPENSSH PRIVATE KEY-----`). */
    val privateKey: String,
    /** One `authorized_keys` line: `ssh-ed25519 AAAA… essage`. */
    val publicLine: String,
)

object SshKeys {
    /** A fresh Ed25519 key pair, labelled [comment] in `authorized_keys`. */
    fun generate(comment: String = "essage"): SshKeyPair {
        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = generator.generateKeyPair()
        val private = pair.private as Ed25519PrivateKeyParameters
        val public = pair.public as Ed25519PublicKeyParameters
        val blob = OpenSSHPrivateKeyUtil.encodePrivateKey(private)
        val body = Base64.getEncoder().encodeToString(blob).chunked(70).joinToString("\n")
        val pem = "-----BEGIN OPENSSH PRIVATE KEY-----\n$body\n-----END OPENSSH PRIVATE KEY-----\n"
        val line = "ssh-ed25519 " + Base64.getEncoder().encodeToString(OpenSSHPublicKeyUtil.encodePublicKey(public)) +
            " " + comment.filter { it.isLetterOrDigit() || it in "-_.@" }.ifEmpty { "essage" }
        return SshKeyPair(pem, line)
    }

    /**
     * The shell command that adds [publicLine] to the account's `authorized_keys` once, with the
     * permissions sshd insists on.
     */
    fun installCommand(publicLine: String): String {
        val line = Shell.quote(publicLine)
        return "umask 077; mkdir -p ~/.ssh && touch ~/.ssh/authorized_keys && " +
            "(grep -qxF $line ~/.ssh/authorized_keys || echo $line >> ~/.ssh/authorized_keys) && " +
            "chmod 700 ~/.ssh && chmod 600 ~/.ssh/authorized_keys"
    }
}

/**
 * Puts the full Bouncy Castle provider where sshj looks for it. Android ships a cut-down provider
 * under the same name, without the curves SSH needs; ours takes its place at the same position so
 * nothing else changes order.
 */
internal object SshCrypto {
    @Volatile private var installed = false

    fun install() {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val existing = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
            if (existing !is BouncyCastleProvider) {
                val position = Security.getProviders().indexOfFirst { it.name == BouncyCastleProvider.PROVIDER_NAME }
                if (existing != null) Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
                if (position >= 0) {
                    Security.insertProviderAt(BouncyCastleProvider(), position + 1)
                } else {
                    Security.addProvider(BouncyCastleProvider())
                }
            }
            // sshj would otherwise register and pin its own idea of the "BC" provider.
            net.schmizz.sshj.common.SecurityUtils.setRegisterBouncyCastle(false)
            net.schmizz.sshj.common.SecurityUtils.setSecurityProvider(null)
            installed = true
        }
    }
}
