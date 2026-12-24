package com.arizerner.seafox.trail

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import mozilla.components.browser.state.selector.selectedTab
import org.mozilla.fenix.ext.components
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
    @Volatile private var background: Port? = null
    private var told: Pair<Port, String>? = null
    private val ports = ConcurrentHashMap<EngineSession, Port>()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private var next = 0

    fun install(runtime: WebExtensionRuntime, context: Context) {
        val app = context.applicationContext
        runtime.installBuiltInWebExtension(
            ID, URL,
            onSuccess = {
                ext = it
                Grants.changed = { tellSites(app) }
                it.registerBackgroundMessageHandler("seafox_bg", object : MessageHandler {
                    // The background script keeps one port open, to hear which sites have a grant.
                    override fun onPortConnected(port: Port) { background = port; Diag.add(app, "port"); tellSites(app) }
                    override fun onPortDisconnected(port: Port) { background = null }

                    // Answers go back as JSON text: GeckoView can't pass a JSONObject back, it drops it and the extension never hears.
                    override fun onMessage(message: Any, source: EngineSession?): Any? = (message as? JSONObject)?.let(::answer)?.toString()

                    private fun answer(m: JSONObject): JSONObject? {
                        return when (m.optString("op")) {
                            "panel" -> { openPanel(app, m.optString("url")); null }
                            "grant-key" -> Grants.key(app, m.optString("url")).also { Diag.add(app, "key-asked", "n" to (if (it == null) 0 else 1)) }
                                ?: run { Trail.get(app).fetchSoon(); null }   // not here (yet): a reload can have it
                            "diag" -> { Diag.add(app, m); null }
                            "grant-sign" -> Grants.sign(app, m.optString("url"), m.optString("grant"), m.optString("challenge"))
                            "doc" -> PrivatePages.get(app, m.optString("id")) ?: JSONObject().put("missing", true).also { Trail.get(app).fetchSoon() }
                            else -> null
                        }
                    }
                })
            },
            onError = { logger.error("install failed", it) },
        )
    }

    /** Tell the extension which sites have a grant: when it starts, and whenever the list or the sync switch changes. */
    fun tellSites(context: Context) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            val port = background ?: return@post
            val sites = runCatching { Grants.sites(app) }.getOrNull() ?: return@post
            if (told == port to sites.toString()) return@post
            runCatching { port.postMessage(sites) }.onSuccess {
                told = port to sites.toString()
                Diag.add(app, "told", "n" to sites.getJSONArray("key").length())
            }
        }
    }

    /** The Keel button on one of Ari's apps was tapped: open the panel over the selected tab, if it's that page. */
    private fun openPanel(app: Context, url: String) {
        val tab = app.components.core.store.state.selectedTab ?: return
        if (tab.content.private || tab.content.url != url) return
        Trail.get(app).asked(tab.id)
        app.startActivity(Intent(app, PanelActivity::class.java).putExtra(PanelActivity.EXTRA_TAB, tab.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
