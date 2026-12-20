package com.arizerner.seafox.trail

import android.util.Base64
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import org.json.JSONObject

/**
 * A change to a page, or a reply in the Keel panel, from Keel. Replies are signed too, so nobody else can speak as Keel there.
 * A change to a page, from Keel. Unlike tab changes it runs code in a page where Ari may be signed in, so it must be signed by
 * the box's own key (root only, /root/.config/crownest/command-key.pem) rather than trusted because it came through the hub,
 * whose web side is only a mailbox. It must also name a tab Ari asked Keel about, within a day of asking, still on the site
 * Ari asked about. Each command id runs once (Trail's done list).
 */
object PageCommand {
    private const val BOX_KEY =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEQbIAF/s4bhw/HjnSaOmTSC934a6hg1Ugsj+p1MD0xiRNQvnOx3kEEDrIPuPbcbtGPADegdpBNROA4wqW6Wqbfw=="
    const val MAX_AGE = 24 * 3600 * 1000L
    private const val MAX_CODE = 200_000

    class Change(val tab: String, val origin: String, val css: String, val js: String, val note: String, val sticky: Boolean, val forget: Boolean)

    /** "https://host[:port]" of an address, as the box writes it (scheme and host lowercased). */
    fun origin(url: String): String = url.split('/').take(3).joinToString("/").lowercase()

    /** The signed payload of command [c] (id [id]) if signature, id, kind, age and device (this one) check out. */
    fun open(id: String, c: JSONObject, now: Long, kind: String, device: String?, maxAge: Long = MAX_AGE): JSONObject {
        val payload = c.getString("payload")
        val sig = Base64.decode(c.getString("sig"), Base64.DEFAULT)
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(BOX_KEY, Base64.DEFAULT)))
        val ok = Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(payload.toByteArray()); verify(sig) }
        check(ok) { "bad signature" }
        val p = JSONObject(payload)
        check(p.getString("id") == id) { "wrong id" }
        check(p.getString("do") == kind) { "wrong kind" }
        check(device != null && p.getString("device") == device) { "another device's" }
        check(now - p.getLong("made") in -300_000L..maxAge) { "too old" }
        return p
    }

    /** The change in command [c] (id [id]) if its signature, freshness and size check out; otherwise why not. */
    fun verify(id: String, c: JSONObject, now: Long, device: String?): Result<Change> = runCatching {
        val p = open(id, c, now, "page", device)
        val css = p.optString("css"); val js = p.optString("js")
        val forget = p.optBoolean("forget")   // drop the changes kept on this site
        check(forget || css.length + js.length in 1..MAX_CODE) { "size" }
        Change(p.getString("tab"), p.getString("origin"), css, js, p.optString("note").take(120), p.optBoolean("sticky"), forget)
    }
}
