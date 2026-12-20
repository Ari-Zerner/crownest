package com.arizerner.seafox.trail

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.profileinstaller.ProfileVerifier
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.preference.PreferenceManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.feature.tabgroups.storage.data.TabGroup
import mozilla.components.support.base.log.logger.Logger
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.fenix.R
import org.mozilla.fenix.ext.components

/**
 * Tells Keel about open tabs and visited pages, and makes the tab changes Ari approved (hub/ in the crownest repo).
 * Nothing is kept or sent until a phone is paired, or while "Share tabs with Keel" is off. Private tabs are dropped by
 * [TrailRules.share], the only way an address gets in. All state is touched only on [scope]'s single lane.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Trail private constructor(private val context: Context) {
    private class Visit(val t: Long, val url: String, var title: String, val shared: Boolean = true)

    private val logger = Logger("KeelTrail")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val syncing = Mutex()
    private val prefs by lazy { context.getSharedPreferences("keel_trail", Context.MODE_PRIVATE) }
    private val file by lazy { File(context.filesDir, "keel-trail.json") }
    private val usageFile by lazy { File(context.filesDir, "keel-usage.jsonl") }   // Firefox's usage records waiting to go
    private val waiting = ArrayDeque<Visit>()   // not yet accepted by the box
    private val latest = HashMap<String, Visit>()   // each tab's current page
    private var loaded = false
    private var timer: Job? = null
    private var sentTabs = ""
    private var pagesOut = JSONArray()   // pages Ari asked Keel about, not yet sent (memory only)
    @Volatile private var foreground = false
    @Volatile private var fastUntil = 0L   // check for Keel's answers and changes often until then, while Seafox is open
    @Volatile var panelOpen = false   // the Keel panel is on screen: check for answers every few seconds
        set(v) { field = v; if (v) { fastUntil = maxOf(fastUntil, System.currentTimeMillis() + FAST_FOR); soon(0) } }
    private val saidFile by lazy { File(context.filesDir, "keel-panel-out.json") }   // Ari's panel messages not yet sent
    private val laterFile by lazy { File(context.filesDir, "keel-later-out.json") }   // tabs saved for later, not yet sent

    init {
        scope.launch(Dispatchers.Main) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) { foreground = true; soon(AFTER_OPEN) }   // out of the way of the first page load
                    override fun onStop(owner: LifecycleOwner) { foreground = false; soon(0) }
                }
            )
        }
    }

    private val paired get() = prefs.getBoolean("paired", false)
    private val on get() =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(context.getString(R.string.pref_key_keel_trail), true)

    /** This version, and whether Android compiled it ahead of time (from the profile installed with the update). */
    private fun app(): JSONObject? = try {
        val code = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        val st = ProfileVerifier.getCompilationStatusAsync().get()
        val compiled = when {
            st.isCompiledWithProfile -> "compiled"
            st.hasProfileEnqueuedForCompilation() -> "queued"
            else -> "not-compiled"
        }
        JSONObject().put("code", code).put("compiled", compiled)
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { null }

    // ---- what happened in the browser -------------------------------------------------------------------------------

    fun changed() { scope.launch { if (paired) soon(LAZY) } }

    fun visited(tab: String, url: String, private: Boolean, reloaded: Boolean) {
        val share = TrailRules.share(url, private) ?: return
        scope.launch {
            if (!paired || !on || latest[tab]?.url == share) return@launch
            val v = Visit(System.currentTimeMillis(), share, "", shared = !reloaded)
            latest[tab] = v
            if (latest.size > MAX_TABS) latest.clear()
            if (v.shared) keep(v)
            soon(LAZY)
        }
    }

    fun titled(tab: String, url: String, title: String, private: Boolean) {
        val share = TrailRules.share(url, private) ?: return
        scope.launch {
            val v = latest[tab]
            if (!paired || !on || v == null || v.url != share || v.title == title.take(MAX_TITLE)) return@launch
            v.title = title.take(MAX_TITLE)
            if (v.shared) keep(v)   // sent again if it already went: the box replaces it by time and address
            soon(LAZY)
        }
    }

    /**
     * Ari asked Keel about this tab ("Ask Keel about this page", or writing in the Keel panel): Keel gets the page as it is
     * now, may change it for a day ([PageCommand]), and Seafox checks for Keel's answers often for a while. Never for private or
     * off-history tabs.
     */
    fun asked(tab: String) { scope.launch { if (askNow(tab, force = true)) soon(0) } }

    /** Ari wrote [text] in the Keel panel about tab [tab]: it goes to the box with the page's address and title. */
    fun say(tab: String, text: String) {
        scope.launch {
            if (!askNow(tab, force = false)) return@launch
            val t = context.components.core.store.state.findTab(tab) ?: return@launch
            val out = runCatching { JSONArray(saidFile.readText()) }.getOrDefault(JSONArray())
            out.put(JSONObject().put("t", System.currentTimeMillis()).put("tab", tab).put("url", TrailRules.share(t.content.url, false) ?: return@launch)
                .put("title", t.content.title.take(MAX_TITLE)).put("text", text.take(MAX_SAY)))
            runCatching { saidFile.writeText(out.toString()) }
            soon(0)
        }
    }

    /** A private page Ari opened isn't on the phone yet: fetch now, and keep checking for a minute while Seafox is open. */
    fun fetchSoon() { fastUntil = maxOf(fastUntil, System.currentTimeMillis() + 60_000); soon(0) }

    /** Ari closed this page with "Save for later": Keel gets it with the next sync (never private or off-history tabs). */
    fun later(url: String, title: String, private: Boolean) {
        val shared = TrailRules.share(url, private) ?: return
        scope.launch {
            if (!paired || !on) return@launch
            synchronized(laterFile) {
                val out = runCatching { JSONArray(laterFile.readText()) }.getOrDefault(JSONArray())
                out.put(JSONObject().put("t", System.currentTimeMillis()).put("url", shared).put("title", title.take(MAX_TITLE)))
                runCatching { laterFile.writeText(out.toString()) }
            }
            soon(0)
        }
    }

    /** Record the ask; send the page unless this tab's page went in the last few minutes. False if Keel mustn't see the tab. */
    private suspend fun askNow(tab: String, force: Boolean): Boolean {
        val t = context.components.core.store.state.findTab(tab) ?: return false
        val url = TrailRules.share(t.content.url, t.content.private || QuietTabs.isQuiet(tab)) ?: return false
        if (!paired || !on) return false
        val now = System.currentTimeMillis()
        val asks = JSONObject(prefs.getString("asks", "{}")!!)
        asks.keys().asSequence().toList().forEach { if (now - asks.getLong(it) > PageCommand.MAX_AGE) asks.remove(it) }
        prefs.edit().putString("asks", asks.put(tab, now).toString()).commit()
        fastUntil = now + FAST_FOR
        val sent = JSONObject(prefs.getString("pages_sent", "{}")!!).optJSONObject(tab)
        if (!force && sent != null && sent.optString("url") == url && now - sent.optLong("t") < PAGE_AGAIN) return true
        val page = JSONObject().put("tab", tab).put("t", now).put("url", url).put("title", t.content.title.take(MAX_TITLE))
        t.engineState.engineSession?.let { s ->
            withContext(Dispatchers.Main) { SeafoxExtension.ask(s, JSONObject().put("op", "page"), PAGE_WAIT) }?.let { r ->
                val html = r.optString("html")
                page.put("html", html.take(MAX_HTML)).put("cut", r.optBoolean("cut") || html.length > MAX_HTML)
            }
        }
        pagesOut = JSONArray().put(page)   // only the newest ask: one page per sync keeps the body under the hub's 1 MB
        prefs.edit().putString("pages_sent", JSONObject().put(tab, JSONObject().put("url", url).put("t", now)).toString()).commit()
        return true
    }

    /** Connected to Keel, with the sync switched on. */
    fun active() = paired && on

    /** The time by the box's clock, as last compared. */
    fun boxTime() = System.currentTimeMillis() + prefs.getLong("skew", 0)

    /** Whether Firefox should keep usage records at all: only while "Share tabs with Keel" is on. Read once at start. */
    fun usageOn() = on

    /** One of Firefox's usage records (from [UsageUploader]): kept, one per line, until the box has it. */
    fun usage(path: String, text: String) {
        scope.launch {
            if (!paired || !on || text.length > MAX_USAGE_PING) return@launch
            val line = runCatching { JSONObject().put("path", path.take(MAX_PATH)).put("ping", JSONObject(text)).toString() }.getOrNull()
                ?: return@launch
            runCatching {
                usageFile.appendText(line + "\n")
                if (usageFile.length() > MAX_USAGE_FILE) usageFile.writeText(usageFile.readLines().takeLast(MAX_USAGE_LINES).joinToString("") { it + "\n" })
            }
            soon(LAZY)
        }
    }

    /** A tab was switched to off-history: drop its current page if not yet sent. */
    fun forget(tab: String) {
        scope.launch {
            val v = latest.remove(tab) ?: return@launch
            load()
            if (waiting.remove(v)) save()
        }
    }

    private fun keep(v: Visit) {
        load()
        if (v !in waiting) waiting.addLast(v)
        while (waiting.size > MAX_WAITING) waiting.removeFirst()
        save()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { waiting.addLast(Visit(it.getLong("t"), it.getString("url"), it.getString("title"))) }
        }
    }

    private fun save() {
        runCatching { file.writeText(visits(waiting).toString()) }.onFailure { logger.warn("could not save the queue") }
    }

    private fun visits(list: Collection<Visit>) =
        JSONArray().apply { list.forEach { put(JSONObject().put("t", it.t).put("url", it.url).put("title", it.title)) } }

    // ---- syncing ----------------------------------------------------------------------------------------------------

    /** Sync after [wait] ms; a sooner request replaces a later one. */
    private fun soon(wait: Long) {
        scope.launch {
            if (timer?.isActive == true && wait > 0) return@launch
            timer?.cancel()
            timer = scope.launch {
                delay(wait)
                // Past this point a newer request must not cancel a half-done sync.
                scope.launch { syncAll() }
            }
        }
    }

    private suspend fun syncAll() = syncing.withLock {
        if (!paired) return@withLock
        if (!on) {   // switched off: forget what's waiting
            waiting.clear(); latest.clear(); sentTabs = ""; file.delete(); usageFile.delete()
            return@withLock
        }
        try {
            // Until Firefox has restored the tabs, an empty list would look like "everything was closed".
            repeat(RESTORE_TRIES) { if (!context.components.core.store.state.restoreComplete) delay(1000) }
            if (!context.components.core.store.state.restoreComplete) return@withLock
            for (i in 1..MAX_ROUNDS) if (!round()) break
            SeafoxExtension.tellSites(context)   // after pairing, or the sync switch going on
            if (foreground && System.currentTimeMillis() < fastUntil) soon(if (panelOpen) PANEL_FAST else FAST)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            logger.warn("sync failed: ${e.javaClass.simpleName}")   // offline, usually: the queue waits for the next one
        }
    }

    /** One exchange. True if changes were made, so their results (and the new tabs) should go back at once. */
    private suspend fun round(): Boolean {
        load()
        val (tabs, groups) = snapshot()
        val now = tabs.toString() + groups.toString()
        var size = 0
        val pages = pagesOut
        pagesOut = JSONArray()
        val batch = if (pages.length() > 0) emptyList() else waiting.take(BATCH).takeWhile { size += it.url.length + it.title.length + 40; size < MAX_BATCH_CHARS }
        val titles = batch.map { it.title }
        val acks = JSONObject(prefs.getString("acks", "{}")!!)
        val body = JSONObject().put("v", 1).put("visits", visits(batch))
        body.put("acks", JSONArray().apply { acks.keys().forEach { put(acks.getJSONObject(it).put("id", it)) } })
        if (now != sentTabs) body.put("tabs", tabs).put("groups", groups)
        app()?.let { body.put("app", it) }
        body.put("can", JSONArray().put("doc").put("seafoxlink").put("seafoxscheme").put("signedtabs").put("grants"))   // private pages only to a Seafox that can show them; seafoxlink: it knows seafox.arizerner.com/p/ links; seafoxscheme: seafox://p/ links; signedtabs: wants tab changes signed; grants: which sites may recognise this Seafox
        body.put("grants", Grants.digest(context))
        runCatching { Grants.signer(context) }.onSuccess { body.put("signer", it) }
        if (pages.length() > 0) body.put("pages", pages)   // a page can be large: it goes alone, without visits or usage
        val said = runCatching { JSONArray(saidFile.readText()) }.getOrDefault(JSONArray())
        if (said.length() > 0) body.put("said", said)
        val diag = Diag.pending(context)
        if (diag.length() > 0) body.put("diag", diag)
        val later = runCatching { JSONArray(laterFile.readText()) }.getOrDefault(JSONArray())
        if (later.length() > 0) body.put("later", later)
        // What's still in Bookmarks > Later, so Keel's list drops what Ari has read and removed. Hashes only: the folder may
        // hold pages Keel was never given (off-history tabs, bookmarks Ari moved there), and a hash reveals none of them.
        val keep = LaterMenuItemProvider.saved(context)?.map { sha(TrailRules.share(it, false) ?: it) }?.sorted()   // as Keel got it
        val keepNow = keep?.joinToString(",")
        if (keep != null && keepNow != prefs.getString("later_keep", null)) body.put("later_keep", JSONArray(keep))
        // Address shortcuts go to the box when they change, so the Mac's Seafox expands the same ones (Ari, #browser 2026-12-18).
        val shortcuts = Shortcuts.text(context)
        if (shortcuts != prefs.getString("shortcuts_sent", null)) body.put("shortcuts", shortcuts)
        val pending = if (pages.length() > 0) emptyList() else runCatching { usageFile.readLines() }.getOrDefault(emptyList())
        var used = 0
        val usage = pending.takeWhile { used += it.length; used < MAX_USAGE_CHARS }
        if (usage.isNotEmpty()) body.put("usage", JSONArray().apply { usage.forEach { l -> runCatching { put(JSONObject(l)) } } })
        val reply = post(body.toString().toByteArray())
        if (reply != null && said.length() > 0) runCatching {
            // Messages written while this was in flight stay for the next one.
            val now = JSONArray(saidFile.readText())
            saidFile.writeText(JSONArray().apply { for (i in said.length() until now.length()) put(now.get(i)) }.toString())
        }
        if (reply != null && diag.length() > 0) Diag.sent(context, diag.length())
        if (reply != null && keep != null) prefs.edit().putString("later_keep", keepNow).apply()
        if (reply != null) prefs.edit().putString("shortcuts_sent", shortcuts).apply()
        if (reply != null && later.length() > 0) runCatching {
            synchronized(laterFile) {
                val now = JSONArray(laterFile.readText())
                laterFile.writeText(JSONArray().apply { for (i in later.length() until now.length()) put(now.get(i)) }.toString())
            }
        }
        if (reply == null) {
            if (pagesOut.length() == 0) pagesOut = pages   // try again next time, unless Ari has since asked about another
            return false
        }
        if (usage.isNotEmpty()) runCatching {
            // Records added while this was in flight are kept: only the lines that went are dropped.
            val now = usageFile.readLines()
            usageFile.writeText(now.drop(usage.size).joinToString("") { it + "\n" })
        }
        sentTabs = now
        batch.forEachIndexed { i, v -> if (v.title == titles[i]) waiting.remove(v) }
        save()
        prefs.edit().putString("acks", "{}").commit()
        val commands = reply.optJSONArray("commands") ?: return false
        for (i in 0 until commands.length()) perform(commands.getJSONObject(i))
        return commands.length() > 0 || waiting.size >= BATCH || usage.size < pending.size || pages.length() > 0
    }

    private suspend fun snapshot(): Pair<JSONArray, JSONArray> {
        val core = context.components.core
        val data = core.tabGroupRepository.tabGroupDataFlow.first()
        val tabs = JSONArray()
        for (tab in core.store.state.tabs) {
            val url = TrailRules.share(tab.content.url, tab.content.private || QuietTabs.isQuiet(tab.id)) ?: continue
            val o = JSONObject().put("id", tab.id).put("url", url).put("title", tab.content.title.take(MAX_TITLE))
            tabs.put(o.put("last", tab.lastAccess).put("created", tab.createdAt).put("group", data.tabGroupAssignments[tab.id]))
        }
        val groups = JSONArray()
        for (g in data.tabGroups) groups.put(JSONObject().put("id", g.id).put("title", g.title).put("theme", g.theme).put("closed", g.closed))
        return tabs to groups
    }

    // ---- changes Ari approved -----------------------------------------------------------------------------------------

    private suspend fun perform(c: JSONObject) {
        val id = c.getString("id")
        val done = prefs.getString("done", "")!!.split(' ').filter { it.isNotEmpty() }
        if (id in done) return ack(id, true, "already done")
        // Recorded first: if the app dies halfway, nothing is opened or closed twice.
        prefs.edit().putString("done", (done + id).takeLast(KEEP_DONE).joinToString(" ")).commit()
        val note =
            try {
                change(id, c)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                return ack(id, false, (if (e is IllegalStateException) e.message else null) ?: e.javaClass.simpleName)
            }
        ack(id, true, note)
    }

    private fun ack(id: String, ok: Boolean, note: String) {
        val acks = JSONObject(prefs.getString("acks", "{}")!!).put(id, JSONObject().put("ok", ok).put("note", note))
        prefs.edit().putString("acks", acks.toString()).commit()
    }

    private fun device() = prefs.getString("device", null)

    private suspend fun change(id: String, cmd: JSONObject): String {
        // Tab changes are signed by the box like everything else, so the hub's web side can't close or open tabs by itself.
        val c = if (cmd.getString("do") in TAB_CHANGES) PageCommand.open(id, cmd, System.currentTimeMillis(), cmd.getString("do"), device(), DOC_AGE) else cmd
        val core = context.components.core
        val store = core.store
        fun openTabs(): List<String> = strings(c.getJSONArray("tabs")).filter { store.state.findTab(it)?.content?.private == false }
        return when (c.getString("do")) {
            "group" -> {
                val tabs = openTabs()
                check(tabs.isNotEmpty())
                core.tabGroupRepository.createTabGroupWithTabs(
                    TabGroup(id = id, title = c.getString("title"), theme = c.getString("theme"), lastModified = System.currentTimeMillis(), tabIds = tabs)
                )
                "${tabs.size} tabs"
            }
            "ungroup" -> { core.tabGroupRepository.ungroupTabGroup(c.getString("group")); "" }
            "close" -> {
                val tabs = openTabs()
                if (tabs.isNotEmpty()) withContext(Dispatchers.Main) { store.dispatch(TabListAction.RemoveTabsAction(tabs)) }
                "${tabs.size} tabs"
            }
            "open" -> {
                val urls = strings(c.getJSONArray("urls")).filter { it.startsWith("https://") || it.startsWith("http://") }
                withContext(Dispatchers.Main) {
                    urls.forEach { context.components.useCases.tabsUseCases.addTab(url = it, selectTab = false, startLoading = false) }
                }
                "${urls.size} tabs"
            }
            "doc" -> PrivatePages.take(context, PageCommand.open(id, c, System.currentTimeMillis(), "doc", device(), DOC_AGE))   // a private page
            "grant" -> Grants.take(context, PageCommand.open(id, c, System.currentTimeMillis(), "grant", device(), DOC_AGE))
            "reply" -> {
                val p = PageCommand.open(id, c, System.currentTimeMillis(), "reply", device())
                PanelChat.heard(context, p.getString("text").take(MAX_SAY), p.optString("url"))
                "shown"
            }
            "page" -> {
                val now = System.currentTimeMillis()
                val ch = PageCommand.verify(id, c, now, device()).getOrThrow()
                val asked = JSONObject(prefs.getString("asks", "{}")!!).optLong(ch.tab, 0)
                check(now - asked < PageCommand.MAX_AGE) { "not asked" }
                val t = store.state.findTab(ch.tab) ?: error("tab closed")
                check(!t.content.private && !QuietTabs.isQuiet(ch.tab)) { "private" }
                check(PageCommand.origin(t.content.url) == ch.origin) { "navigated away" }
                val s = t.engineState.engineSession ?: error("tab not loaded")
                val change = JSONObject().put("id", id).put("css", ch.css).put("js", ch.js).put("note", ch.note).put("sticky", ch.sticky).put("forget", ch.forget).put("origin", ch.origin)
                val r = withContext(Dispatchers.Main) { SeafoxExtension.ask(s, JSONObject().put("op", "change").put("change", change), CHANGE_WAIT) }
                    ?: error("page did not answer")
                check(r.optBoolean("ok")) { r.optString("note").take(MAX_NOTE) }
                fastUntil = maxOf(fastUntil, now + FAST_FOR)
                "changed"
            }
            else -> error("unknown change")
        }
    }

    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

    // ---- pairing and signing ------------------------------------------------------------------------------------------

    fun askToPair(code: String) {
        scope.launch(Dispatchers.Main) {
            val i = Intent(context, PairActivity::class.java).putExtra(PairActivity.CODE, code).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(i) }
        }
    }

    /** True once the box accepts this phone. The box never says why not: the code may be used or older than 15 minutes. */
    suspend fun pair(code: String): Boolean = withContext(scope.coroutineContext) {
        syncing.withLock {
            try {
                // The link in use stays until the box accepts the new key: any page can raise the Connect question.
                val (pub, alias) = newKey()
                val link = Link(hex(pub.toByteArray()).take(DEVICE_CHARS), alias)
                val body = JSONObject().put("code", code).put("key", pub).put("name", "${Build.MANUFACTURER} ${Build.MODEL}")
                if (send("/v1/pair", body.toString().toByteArray(), emptyMap()).first != HTTP_ACCEPTED) return@withContext false.also { dropKey(alias) }
                repeat(PAIR_TRIES) {
                    delay(1500)
                    if (post("{}".toByteArray(), link) != null) {
                        sentTabs = ""
                        val old = prefs.getString("alias", KEY)!!
                        prefs.edit().putString("device", link.device).putString("alias", alias).putBoolean("paired", true).commit()
                        dropKey(old)
                        soon(0)
                        return@withContext true
                    }
                }
                dropKey(alias)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                logger.warn("pairing failed: ${e.javaClass.simpleName}")
            }
            false
        }
    }

    private class Link(val device: String, val alias: String)

    private fun dropKey(alias: String) { runCatching { KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(alias) } }

    /** A key made in the phone's secure hardware; only its public half ever leaves. Returns that half and the key's name here. */
    private fun newKey(): Pair<String, String> {
        val alias = "$KEY-${System.currentTimeMillis()}"
        val spec =
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
        val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply { initialize(spec) }.generateKeyPair()
        val pub = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)
        return pub to alias
    }

    private fun post(body: ByteArray, link: Link? = null, retry: Boolean = true): JSONObject? {
        val device = link?.device ?: device() ?: return null
        val key = KeyStore.getInstance(STORE).apply { load(null) }.getKey(link?.alias ?: prefs.getString("alias", KEY)!!, null) as? PrivateKey ?: return null
        val t = maxOf(System.currentTimeMillis() + prefs.getLong("skew", 0), prefs.getLong("stamp", 0) + 1)
        prefs.edit().putLong("stamp", t).commit()
        val signer = Signature.getInstance("SHA256withECDSA").apply { initSign(key) }
        signer.update("POST\n/v1/sync\n$device\n$t\n${hex(body)}".toByteArray())
        val sig = Base64.encodeToString(signer.sign(), Base64.NO_WRAP)
        val (code, text) = send("/v1/sync", body, mapOf("X-Device" to device, "X-Time" to "$t", "X-Sig" to sig))
        if (code == HttpURLConnection.HTTP_OK) return JSONObject(text)
        val boxTime = runCatching { JSONObject(text).optLong("now") }.getOrDefault(0)
        if (code == HttpURLConnection.HTTP_UNAUTHORIZED && boxTime > 0 && retry) {   // this phone's clock is off
            prefs.edit().putLong("skew", boxTime - System.currentTimeMillis()).putLong("stamp", 0).commit()
            return post(body, link, retry = false)
        }
        logger.warn("the box answered $code")
        return null
    }

    private fun send(path: String, body: ByteArray, headers: Map<String, String>): Pair<Int, String> {
        val c = URL("https://${TrailRules.HOST}$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = TIMEOUT
            c.readTimeout = TIMEOUT
            c.instanceFollowRedirects = false
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val stream = if (code < HttpURLConnection.HTTP_BAD_REQUEST) c.inputStream else c.errorStream
            return code to (stream?.use { it.readBytes().decodeToString() } ?: "")
        } finally {
            c.disconnect()
        }
    }

    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    companion object {
        private const val KEY = "keel-trail"
        private val TAB_CHANGES = setOf("group", "ungroup", "close", "open")
        private const val STORE = "AndroidKeyStore"
        private const val DEVICE_CHARS = 32
        private const val HTTP_ACCEPTED = 202
        private const val TIMEOUT = 15_000
        private const val LAZY = 60_000L
        private const val FAST = 10_000L
        private const val PANEL_FAST = 3_000L
        private const val DOC_AGE = 30 * 24 * 3600 * 1000L   // a private page still arrives if the phone was off for weeks
        private const val PAGE_AGAIN = 10 * 60_000L
        private const val MAX_SAY = 4000
        private const val FAST_FOR = 15 * 60_000L
        private const val PAGE_WAIT = 5_000L
        private const val CHANGE_WAIT = 10_000L
        private const val MAX_HTML = 300_000   // escaped, under the hub's 1 MB
        private const val MAX_NOTE = 200
        private const val AFTER_OPEN = 15_000L
        private const val BATCH = 500
        private const val MAX_TITLE = 500   // the hub keeps 500
        private const val MAX_BATCH_CHARS = 400_000   // the hub refuses bodies over 1 MB; tabs share the request
        private const val MAX_USAGE_CHARS = 250_000   // usage records per request (with visits and tabs, under the hub's 1 MB)
        private const val MAX_USAGE_PING = 200_000
        private const val MAX_USAGE_FILE = 5_000_000L   // offline for long: keep the newest
        private const val MAX_USAGE_LINES = 500
        private const val MAX_PATH = 300
        private const val MAX_WAITING = 5000
        private const val MAX_TABS = 2000
        private const val MAX_ROUNDS = 6
        private const val RESTORE_TRIES = 20
        private const val PAIR_TRIES = 10
        private const val KEEP_DONE = 200

        @Volatile private var instance: Trail? = null

        fun get(context: Context): Trail = instance ?: synchronized(this) { instance ?: Trail(context.applicationContext).also { instance = it } }
    }

private fun sha(s: String): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

}
