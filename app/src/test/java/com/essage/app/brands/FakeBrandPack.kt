package com.essage.app.brands

import com.essage.app.update.FakeGitHub
import com.essage.app.update.FakeResponse
import java.io.ByteArrayOutputStream
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Made-up businesses, signed with a key made for the test, on a made-up GitHub. */
internal class FakeBrandPack {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val publicKey: String = Base64.getEncoder().encodeToString(keys.public.encoded)

    private val files = HashMap<String, ByteArray>()
    @Volatile var online = true

    val github = FakeGitHub { request ->
        when {
            !online -> throw java.net.UnknownHostException("offline")
            else -> files[request.url]?.let { FakeResponse(200, body = it) } ?: FakeResponse(404)
        }
    }

    fun publish(version: Int, zip: ByteArray = zip(LIST), signed: String? = null, sha256: String = sha256(zip)) {
        val text = JSONObject().put("format", 1).put("version", version).put("size", zip.size).put("sha256", sha256).toString()
        files[Brands.MANIFEST_URL] = envelope(signed ?: text, signature = sign(text)).toByteArray()
        files[Brands.zipUrl(version)] = zip
    }

    fun envelope(signed: String, signature: String = sign(signed)): String =
        JSONObject().put("signed", signed).put("signature", signature).toString()

    private fun sign(text: String): String = Signature.getInstance("SHA256withECDSA").run {
        initSign(keys.private)
        update(text.toByteArray())
        Base64.getEncoder().encodeToString(sign())
    }

    companion object {
        val LIST: String = list(
            brand("example-bank", "Example Bank", "بانک نمونه", logo = true, "700012", "example bank"),
            brand("sample-shop", "Sample Shop", "فروشگاه نمونه", logo = false, "4321"),
            brand("quiet-cafe", "Quiet Cafe", "کافه آرام", logo = false),
        )

        fun brand(id: String, en: String, fa: String, logo: Boolean, vararg senders: String): JSONObject = JSONObject()
            .put("id", id).put("en", en).put("fa", fa).put("senders", JSONArray(senders.toList()))
            .put("light", "#FFFFFF").put("dark", "#202124").put("logo", logo)

        fun list(vararg brands: JSONObject): String = JSONObject().put("format", 1).put("brands", JSONArray(brands.toList())).toString()

        fun zip(list: String, vararg more: Pair<String, ByteArray> = arrayOf("logos/example-bank.webp" to byteArrayOf(1, 2, 3))): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                (listOf(BrandPack.FILE to list.toByteArray()) + more).forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            return out.toByteArray()
        }

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
