package com.arizerner.seafox.trail

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/** [GrantStore] on this phone, and the key that answers "is this Ari's Seafox?": its own, never the one that signs the sync. */
object Grants {
    private const val SIGN_KEY = "seafox-site-sign"
    private const val STORE = "AndroidKeyStore"
    private var store: GrantStore? = null

    /** Told when the list changes (SeafoxExtension passes it to the extension). */
    @Volatile var changed: (() -> Unit)? = null

    @Synchronized
    private fun store(c: Context): GrantStore = store ?: run {
        c.deleteSharedPreferences("seafox-share-keys")   // where 2026-12-20's first version kept locked pages' keys
        val prefs = c.applicationContext.getSharedPreferences("seafox-grants", Context.MODE_PRIVATE)
        GrantStore({ prefs.getString("grants", null) }, { prefs.edit().putString("grants", it).commit() }).also { store = it }
    }

    fun take(c: Context, p: JSONObject): String = store(c).take(p).also { changed?.invoke() }

    fun digest(c: Context) = store(c).digest()

    /** For the extension: which sites to look at. Nothing while Seafox isn't connected to Keel, or the sync is switched off. */
    fun sites(c: Context): JSONObject {
        val on = Trail.get(c).active()
        fun list(type: String) = JSONArray(if (on) store(c).origins(type) else emptyList<String>())
        return JSONObject().put("op", "sites").put("key", list("key")).put("sign", list("sign"))
    }

    fun key(c: Context, url: String): JSONObject? = if (Trail.get(c).active()) store(c).key(url)?.let { JSONObject().put("k", it) } else null

    /** The answer to [challenge] from the page at [url] (the browser's word, not the page's), or null: no grant, no answer. */
    fun sign(c: Context, url: String, grant: String, challenge: String): JSONObject? {
        if (!Trail.get(c).active() || !GrantStore.goodChallenge(challenge) || !store(c).maySign(grant, url)) return null
        val origin = url.split('/').take(3).joinToString("/")
        val time = Trail.get(c).boxTime()
        val expires = time + GrantStore.SIGNED_FOR
        val signer = signerId(c)
        val key = KeyStore.getInstance(STORE).apply { load(null) }.getKey(SIGN_KEY, null) as? PrivateKey ?: return null
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(GrantStore.statement(origin, grant, challenge, time, expires, signer).toByteArray())
            sign()
        }
        return JSONObject().put("v", 1).put("grant", grant).put("challenge", challenge).put("time", time).put("expires", expires)
            .put("signer", signer).put("sig", Base64.encodeToString(sig, Base64.NO_WRAP))
    }

    /** The public half (SPKI, base64) the box lists for Ari's servers. Made in the phone's secure hardware on first use. */
    @Synchronized
    fun signer(@Suppress("UNUSED_PARAMETER") c: Context): String {
        val ks = KeyStore.getInstance(STORE).apply { load(null) }
        val pub = ks.getCertificate(SIGN_KEY)?.publicKey ?: KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply {
            initialize(
                KeyGenParameterSpec.Builder(SIGN_KEY, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
            )
        }.generateKeyPair().public
        return Base64.encodeToString(pub.encoded, Base64.NO_WRAP)
    }

    private fun signerId(c: Context) =
        MessageDigest.getInstance("SHA-256").digest(signer(c).toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
}
