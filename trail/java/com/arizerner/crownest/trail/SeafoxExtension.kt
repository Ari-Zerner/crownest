package com.arizerner.crownest.trail

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.concept.engine.webextension.WebExtensionRuntime
import mozilla.components.support.base.log.logger.Logger
import org.json.JSONObject

/**
 * Seafox's built-in extension (extension/ in the crownest repo): the PDF text view, and the page a tab shows to Keel and the
 * changes Keel makes to it. A tab talks to it only after Seafox registers a handler on that tab, which it does only when Ari
 * asks Keel about the tab or a signed change for it arrives.
 */
object SeafoxExtension {
    private const val ID = "seafox@arizerner.com"
    private const val URL = "resource://android/assets/extensions/seafox/"
    private const val APP = "seafox"
    private val logger = Logger("SeafoxExtension")

    @Volatile private var ext: WebExtension? = null
    private val ports = ConcurrentHashMap<EngineSession, Port>()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private var next = 0

    fun install(runtime: WebExtensionRuntime) {
        runtime.installBuiltInWebExtension(ID, URL, onSuccess = { ext = it }, onError = { logger.error("install failed", it) })
    }

    /** Where the extension's own pages are served (moz-extension://…/), once it's installed. */
    fun baseUrl(): String? = ext?.getMetadata()?.baseUrl

    /** Send [msg] to the page in [session] and wait up to [timeoutMs] for its answer. Null: no answer. */
    suspend fun ask(session: EngineSession, msg: JSONObject, timeoutMs: Long): JSONObject? {
        val e = ext ?: return null
        if (!e.hasContentMessageHandler(session, APP)) {
            e.registerContentMessageHandler(session, APP, object : MessageHandler {
                override fun onPortConnected(port: Port) { ports[session] = port }
                override fun onPortDisconnected(port: Port) { ports.remove(session, port) }
                override fun onPortMessage(message: Any, port: Port) {
                    val m = message as? JSONObject ?: return
                    waiting.remove(m.optString("id"))?.complete(m)
                }
            })
        }
        val id = synchronized(this) { "m${next++}" }
        val answer = CompletableDeferred<JSONObject>()
        waiting[id] = answer
        return try {
            withTimeoutOrNull(timeoutMs) {
                // The page's script connects as it loads; a page already loaded connected earlier and was queued.
                var port = ports[session]
                while (port == null) { kotlinx.coroutines.delay(100); port = ports[session] }
                port.postMessage(JSONObject(msg.toString()).put("id", id))
                answer.await()
            }
        } finally {
            waiting.remove(id)
        }
    }
}
