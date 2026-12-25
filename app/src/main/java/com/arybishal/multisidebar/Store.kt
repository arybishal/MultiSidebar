package com.arybishal.multisidebar

import android.content.Context
import android.content.Intent
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

data class Account(val slot: Int, var name: String, var color: Int, val gen: Int, var pinned: Boolean = false, var category: String = "Personal", var lastActive: Long = 0, var opens: Int = 0, var catId: String = "muse", var url: String = "", var viewMode: String = "Mobile", var closed: Boolean = false)

/** Universal category: a website (name + URL) holding isolated spaces. */
data class Category(var id: String, var name: String, var url: String,
                    var color: Int, var policy: String = "Login-friendly")

/**
 * Account list shared by every profile process. Stored as one small JSON
 * file in the app's private files dir. Only the display name/colour the
 * user typed here is stored — never any credential or session data.
 * Writes are atomic (temp file + rename) and rare (add/rename/remove).
 */
object Store {
    // v3.0.0 Universal: spaces are capped at 12 because each space is a
    // physical profile process (:profile1..12) with its own WebView data
    // directory. That is the honest isolation limit on this architecture;
    // categories themselves are unlimited.
    const val MAX_ACCOUNTS = 12
    const val PHYSICAL_SLOTS = 12
    const val HOME_URL = "https://muse.ai"
    const val ACTION_CLEAR_PROFILE = "com.arybishal.multisidebar.CLEAR_PROFILE"
    /** v3.3.0: tell non-warm/closed profile processes to release their
     *  WebView+process WITHOUT clearing cookies/storage/login/slot/gen. */
    const val ACTION_RELEASE_PROFILE = "com.arybishal.multisidebar.RELEASE_PROFILE"

    // Black / white / gray only (approved v2.1 design). Stored colour values
    // from older versions are ignored by the UI, which is monochrome now.
    val PALETTE = intArrayOf(
        Color.BLACK, Color.parseColor("#262626"), Color.parseColor("#404040"),
        Color.parseColor("#595959"), Color.parseColor("#737373"),
        Color.parseColor("#111111"), Color.parseColor("#333333"),
        Color.parseColor("#4D4D4D"), Color.parseColor("#666666"),
        Color.parseColor("#1A1A1A"), Color.parseColor("#2B2B2B"),
        Color.parseColor("#555555")
    )
    val SPACE_COLORS = intArrayOf(
        Color.parseColor("#0E7C86"), Color.parseColor("#7C5CD6"),
        Color.parseColor("#2F6BFF"), Color.parseColor("#E8590C"),
        Color.parseColor("#0E9F6E"), Color.parseColor("#D64570"),
        Color.parseColor("#202A2E"), Color.parseColor("#B97A0B"),
        Color.parseColor("#1B9AAA"), Color.parseColor("#5F3DC4"),
        Color.parseColor("#C2255C"), Color.parseColor("#2B8A3E")
    )
    val PALETTE_NAMES = arrayOf(
        "Black", "Charcoal", "Graphite", "Gray", "Silver", "Ink",
        "Slate gray", "Stone", "Ash", "Near black", "Dark gray", "Mid gray"
    )

    private fun file(ctx: Context) = File(ctx.filesDir, "accounts.json")

    // Perf (v2.2.7): cache parsed root; re-read only when the file
    // changed on disk (mtime+length), so profile-process writes are
    // still seen. Previously every flag/account lookup re-read and
    // re-parsed the JSON on the main thread — a lag source.
    private var cachedRoot: JSONObject? = null
    private var cachedStamp: String = ""
    // QA fix v3.3.0: exact text of accounts.json as last read/written by
    // THIS process. Before any write we compare the disk text against it;
    // a mismatch means another profile process wrote meanwhile, so a
    // stale async (non-critical) write must abort instead of resurrecting
    // old state over that process's critical close/remove/library change.
    private var lastKnownText: String? = null
    // v3.3.0: writes are serialized+written on a single background
    // thread with coalescing (accounts.json also holds the Library, so
    // serializing it on the UI thread was a lag source). cachedRoot is
    // authoritative while a write is pending; critical writes flush
    // synchronously via flushWrites().
    private val writer = Executors.newSingleThreadExecutor()
    private var pendingRoot: JSONObject? = null
    private var pendingCtx: Context? = null
    private var writeScheduled = false
    private var dirty = false

    @Synchronized
    private fun readRoot(ctx: Context): JSONObject {
        // While our async write is pending, cachedRoot is newer than
        // the file — never re-read stale disk state over it.
        if (dirty) cachedRoot?.let { return it }
        val f = file(ctx)
        if (!f.exists()) return defaultRoot()
        val stamp = "${f.lastModified()}:${f.length()}"
        cachedRoot?.let { if (stamp == cachedStamp) return it }
        val text = try { f.readText() } catch (e: Exception) { null }
        val parsed = try {
            if (text != null) JSONObject(text) else defaultRoot()
        } catch (e: Exception) {
            defaultRoot()
        }
        cachedRoot = parsed; cachedStamp = stamp; lastKnownText = text
        return parsed
    }

    private fun defaultRoot(): JSONObject {
        val arr = JSONArray()
        val gens = JSONObject()
        // Fresh install (Boss 2026-12-25): ONE Demo category with
        // ONE Demo 1 space (Boss clarify). Existing users never see
        // this: their accounts.json already exists and migrates.
        for (i in 1..1) {
            arr.put(JSONObject().apply {
                put("slot", i); put("name", "Demo $i")
                put("color", SPACE_COLORS[i - 1]); put("gen", 1)
                put("catId", "demo")
            })
            gens.put(i.toString(), 1)
        }
        val cats = JSONArray().put(JSONObject().apply {
            put("id", "demo"); put("name", "Demo")
            put("url", HOME_URL); put("color", Color.parseColor("#0E7C86"))
            put("policy", "Login-friendly")
        })
        return JSONObject().apply {
            put("accounts", arr); put("gens", gens); put("lastSlot", 1)
            put("categories", cats)
        }
    }

    @Synchronized
    private fun writeRoot(ctx: Context, root: JSONObject, critical: Boolean = false) {
        cachedRoot = root; dirty = true
        if (critical) { pendingRoot = null; writeFileLocked(ctx, root, critical = true); return }
        pendingRoot = root; pendingCtx = ctx.applicationContext
        if (!writeScheduled) {
            writeScheduled = true
            writer.execute {
                synchronized(this@Store) {
                    writeScheduled = false
                    val r = pendingRoot; val c = pendingCtx
                    pendingRoot = null
                    if (r != null && c != null && dirty) writeFileLocked(c, r)
                }
            }
        }
    }

    /** Caller must hold the Store lock. Atomic temp+rename; temp name is
     *  per-process so profile processes never collide on the temp file.
     *  Cross-process guard: if the disk text differs from what this
     *  process last read/wrote, another process changed accounts.json.
     *  Non-critical (async) writes then ABORT and adopt the disk state
     *  (losing only this stale non-critical change, e.g. a lastUrl/touch,
     *  never overwriting a critical close/remove/library change).
     *  Critical writes merge conservatively: disk-only top-level keys are
     *  preserved and generation counters never go backwards. */
    private fun writeFileLocked(ctx: Context, root: JSONObject,
                                critical: Boolean = false) {
        try {
            val diskFile = file(ctx)
            val diskText = if (diskFile.exists())
                try { diskFile.readText() } catch (e: Exception) { null }
                else null
            var effective = root
            if (diskText != null && diskText != lastKnownText) {
                val diskRoot = try { JSONObject(diskText) }
                    catch (e: Exception) { null }
                if (diskRoot != null) {
                    if (!critical) {
                        // Abort stale write; adopt newer disk state.
                        cachedRoot = diskRoot
                        cachedStamp = "${diskFile.lastModified()}:${diskFile.length()}"
                        lastKnownText = diskText
                        dirty = false; pendingRoot = null
                        return
                    }
                    // Critical: keep our change, but never drop disk-only
                    // keys and never lower a slot generation.
                    val merged = JSONObject(diskText)
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val k = keys.next(); merged.put(k, root.get(k))
                    }
                    val diskGens = diskRoot.optJSONObject("gens")
                    val ourGens = merged.optJSONObject("gens")
                        ?: JSONObject().also { merged.put("gens", it) }
                    if (diskGens != null) {
                        val gk = diskGens.keys()
                        while (gk.hasNext()) {
                            val k = gk.next()
                            ourGens.put(k, maxOf(ourGens.optInt(k, 0),
                                diskGens.optInt(k, 0)))
                        }
                    }
                    effective = merged; cachedRoot = merged
                }
            }
            val text = effective.toString()
            val tmp = File(ctx.filesDir,
                "accounts.json.tmp." + android.os.Process.myPid())
            tmp.writeText(text)
            if (!tmp.renameTo(file(ctx))) {
                file(ctx).writeText(text); tmp.delete()
            }
            val f = file(ctx)
            cachedStamp = "${f.lastModified()}:${f.length()}"
            lastKnownText = text
            dirty = false
        } catch (e: Exception) { /* keep dirty; next write/flush retries */ }
    }

    /** Synchronously persist any pending write. Call before process
     *  kill, budget broadcast, backup export and onPause. */
    @Synchronized
    fun flushWrites(ctx: Context) {
        pendingRoot = null
        if (dirty) cachedRoot?.let { writeFileLocked(ctx, it) }
    }

    fun accounts(ctx: Context): MutableList<Account> {
        val arr = readRoot(ctx).optJSONArray("accounts") ?: JSONArray()
        val list = mutableListOf<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("slot", -1) !in 1..PHYSICAL_SLOTS) continue
            list.add(
                Account(
                    o.optInt("slot", 1), o.optString("name", "Account"),
                    o.optInt("color", PALETTE[0]), o.optInt("gen", 1),
                    o.optBoolean("pinned", false),
                    o.optString("category", "Personal"),
                    o.optLong("lastActive", 0), o.optInt("opens", 0),
                    o.optString("catId", "muse").ifBlank { "muse" },
                    o.optString("url", ""),
                    if (o.optString("viewMode", "Mobile") == "PC") "PC" else "Mobile",
                    o.optBoolean("closed", false)
                )
            )
        }
        return list.sortedWith(compareByDescending<Account> { it.pinned }.thenBy { it.slot }).toMutableList()
    }

    private fun saveAccounts(ctx: Context, root: JSONObject, list: List<Account>, critical: Boolean = false) {
        val arr = JSONArray()
        for (a in list.sortedBy { it.slot }) {
            arr.put(JSONObject().apply {
                put("slot", a.slot); put("name", a.name)
                put("color", a.color); put("gen", a.gen); put("pinned", a.pinned); put("category", a.category); put("lastActive", a.lastActive); put("opens", a.opens); put("catId", a.catId); put("url", a.url); put("viewMode", a.viewMode); put("closed", a.closed)
            })
        }
        root.put("accounts", arr)
        writeRoot(ctx, root, critical)
    }

    fun account(ctx: Context, slot: Int): Account? =
        accounts(ctx).firstOrNull { it.slot == slot }

    /** Generation for a slot's WebView data dir; bumped on every re-add. */
    fun genForSlot(ctx: Context, slot: Int): Int {
        account(ctx, slot)?.let { return it.gen }
        return readRoot(ctx).optJSONObject("gens")?.optInt(slot.toString(), 1) ?: 1
    }

    fun add(ctx: Context, name: String, catId: String, url: String = "", viewMode: String = "Mobile"): Account? {
        val root = readRoot(ctx)
        val list = accounts(ctx)
        if (list.size >= MAX_ACCOUNTS) return null
        val used = list.map { it.slot }.toSet()
        val slot = (1..PHYSICAL_SLOTS).firstOrNull { it !in used } ?: return null
        val gens = root.optJSONObject("gens") ?: JSONObject().also { root.put("gens", it) }
        val gen = gens.optInt(slot.toString(), 0) + 1
        gens.put(slot.toString(), gen)
        val acc = Account(slot, name.ifBlank { "Space $slot" }, SPACE_COLORS[(slot - 1) % SPACE_COLORS.size], gen, catId = catId, url = url, viewMode = if (viewMode == "PC") "PC" else "Mobile")
        list.add(acc)
        saveAccounts(ctx, root, list, critical = true) // gen bump must persist
        return acc
    }


    // ---- Universal categories (v3.0.0) ----
    // Migration: a v2.2.7 accounts.json has no "categories" array and its
    // accounts have no catId. categories() then synthesizes the Muse
    // category and accounts default to catId "muse" — slot and gen are
    // never touched, so every existing login/session is preserved.
    fun defaultCategory() = Category("muse", "Muse", HOME_URL,
        Color.parseColor("#7C5CD6"), "Login-friendly")

    fun categories(ctx: Context): MutableList<Category> {
        val arr = readRoot(ctx).optJSONArray("categories")
        val list = mutableListOf<Category>()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id").isBlank()) continue
            list.add(Category(o.optString("id"), o.optString("name", "Category"),
                o.optString("url", HOME_URL), o.optInt("color", SPACE_COLORS[0]),
                o.optString("policy", "Login-friendly")))
        }
        // v3.2.2: Demo is a tour, not a real category. Once its space
        // is removed the Demo label/chip must disappear everywhere,
        // even if an older build left the empty category stored.
        if (accounts(ctx).none { it.catId == "demo" })
            list.removeAll { it.id == "demo" }
        if (list.none { it.id == "muse" } &&
            accounts(ctx).any { it.catId == "muse" }) list.add(0, defaultCategory())
        if (list.isEmpty() && accounts(ctx).isEmpty()) list.add(defaultCategory())
        return list
    }

    fun category(ctx: Context, id: String): Category =
        categories(ctx).firstOrNull { it.id == id } ?: defaultCategory()

    fun categoryFor(ctx: Context, acc: Account): Category =
        categories(ctx).firstOrNull { it.id == acc.catId }
            ?: if (acc.url.isNotBlank()) Category(acc.catId,
                UrlPolicy.hostOf(acc.url) ?: "Website", acc.url,
                SPACE_COLORS[0], "Login-friendly")
               else defaultCategory()

    @Synchronized
    private fun saveCategories(ctx: Context, list: List<Category>) {
        val root = readRoot(ctx); val arr = JSONArray()
        for (c in list) arr.put(JSONObject().apply {
            put("id", c.id); put("name", c.name); put("url", c.url)
            put("color", c.color); put("policy", c.policy)
        })
        root.put("categories", arr); writeRoot(ctx, root)
    }

    fun normalizeUrl(raw: String): String? {
        var u = raw.trim()
        if (u.isBlank() || u.any { it.isWhitespace() }) return null
        if (!u.contains("://")) u = "https://$u"
        val scheme = u.substringBefore("://").lowercase()
        if (scheme != "https" && scheme != "http") return null
        val host = UrlPolicy.hostOf(u) ?: return null
        if (host != "localhost" && !host.contains(".")) return null
        return u
    }

    /** Category for an entered URL: preferred/existing category whose
     *  domain matches the URL host, else a new category for that host.
     *  Never silently falls back to Muse. */
    @Synchronized
    fun resolveCategoryForUrl(ctx: Context, url: String,
                              preferredCatId: String? = null): Category? {
        val norm = normalizeUrl(url) ?: return null
        val host = UrlPolicy.hostOf(norm) ?: return null
        fun matches(c: Category): Boolean {
            val d = UrlPolicy.domainOf(c.url) ?: return false
            return host == d || host.endsWith(".$d")
        }
        val cats = categories(ctx)
        cats.firstOrNull { it.id == preferredCatId && matches(it) }?.let { return it }
        cats.firstOrNull { matches(it) }?.let { return it }
        val origin = norm.substringBefore("/", norm)
            .let { if (it.contains("://")) it else norm }
        val base = try {
            val uri = java.net.URI(norm)
            uri.scheme + "://" + uri.authority
        } catch (e: Exception) { origin }
        return addCategory(ctx, host, base, "Login-friendly")
    }

    /** Assign account to a real category + its own URL + view mode.
     *  Session/slot/gen untouched; stale last page cleared on host change. */
    @Synchronized
    fun setAccountSite(ctx: Context, slot: Int, cat: Category,
                       url: String, viewMode: String) {
        val root = readRoot(ctx); val list = accounts(ctx)
        val acc = list.firstOrNull { it.slot == slot } ?: return
        val oldHost = UrlPolicy.hostOf(acc.url.ifBlank {
            categoryFor(ctx, acc).url })
        acc.catId = cat.id; acc.category = cat.name; acc.url = url
        acc.viewMode = if (viewMode == "PC") "PC" else "Mobile"
        if (oldHost != UrlPolicy.hostOf(url))
            root.optJSONObject("lastUrls")?.remove(slot.toString())
        saveAccounts(ctx, root, list)
    }

    @Synchronized
    fun setViewMode(ctx: Context, slot: Int, viewMode: String) {
        val root = readRoot(ctx); val list = accounts(ctx)
        list.firstOrNull { it.slot == slot }?.viewMode =
            if (viewMode == "PC") "PC" else "Mobile"
        saveAccounts(ctx, root, list)
    }

    @Synchronized
    fun addCategory(ctx: Context, name: String, url: String, policy: String): Category? {
        val norm = normalizeUrl(url) ?: return null
        val list = categories(ctx)
        val id = "cat" + System.currentTimeMillis().toString(36)
        val cat = Category(id, name.ifBlank { UrlPolicy.hostOf(norm) ?: "Category" },
            norm, SPACE_COLORS[list.size % SPACE_COLORS.size], policy)
        list.add(cat); saveCategories(ctx, list); return cat
    }

    @Synchronized
    fun editCategory(ctx: Context, id: String, name: String, url: String,
                     policy: String): Boolean {
        val norm = normalizeUrl(url) ?: return false
        val list = categories(ctx)
        val cat = list.firstOrNull { it.id == id } ?: return false
        val oldUrl = cat.url
        cat.name = name.ifBlank { cat.name }; cat.url = norm; cat.policy = policy
        // Category URL is the single source: tabs created from it
        // (stored URL == old category URL, or blank legacy) follow
        // the edit; a legacy tab with its own different URL keeps it.
        // Logins/slots/gens untouched; stale last page cleared only
        // when the host actually changes.
        val root = readRoot(ctx); val accs = accounts(ctx)
        var dirty = false
        for (a in accs) if (a.catId == id) {
            if (a.category != cat.name) { a.category = cat.name; dirty = true }
            if (a.url.isBlank() || a.url == oldUrl) {
                if (a.url != norm) { a.url = norm; dirty = true }
                if (UrlPolicy.hostOf(oldUrl) != UrlPolicy.hostOf(norm))
                    root.optJSONObject("lastUrls")?.remove(a.slot.toString())
            }
        }
        if (dirty) saveAccounts(ctx, root, accs)
        saveCategories(ctx, list); return true
    }

    /** Delete only an empty category; spaces/sessions are never deleted here. */
    @Synchronized
    fun deleteCategory(ctx: Context, id: String): Boolean {
        // Boss spec: delete category removes its spaces too (UI confirms).
        accounts(ctx).filter { it.catId == id }.forEach { remove(ctx, it.slot) }
        // Raw stored list: categories() already hides an orphan Demo,
        // so deleting it must still purge it from storage.
        val root = readRoot(ctx)
        val arr = root.optJSONArray("categories") ?: JSONArray()
        val kept = JSONArray(); var removed = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) removed = true else kept.put(o)
        }
        if (!removed) return id == "demo" // already gone = success
        root.put("categories", kept); writeRoot(ctx, root); return true
    }

    fun spacesIn(ctx: Context, catId: String): List<Account> =
        accounts(ctx).filter { it.catId == catId }

    fun rename(ctx: Context, slot: Int, name: String) {
        val root = readRoot(ctx); val list = accounts(ctx)
        list.firstOrNull { it.slot == slot }?.name = name.ifBlank { "Account $slot" }
        saveAccounts(ctx, root, list)
    }

    fun setPinned(ctx: Context, slot: Int, pinned: Boolean) {
        val root = readRoot(ctx); val list = accounts(ctx)
        list.firstOrNull { it.slot == slot }?.pinned = pinned
        saveAccounts(ctx, root, list)
    }

    fun recolor(ctx: Context, slot: Int, color: Int) {
        val root = readRoot(ctx); val list = accounts(ctx)
        list.firstOrNull { it.slot == slot }?.color = color
        saveAccounts(ctx, root, list)
    }

    fun remove(ctx: Context, slot: Int) {
        val root = readRoot(ctx); val list = accounts(ctx)
        val wasDemo = list.any { it.slot == slot && it.catId == "demo" }
        list.removeAll { it.slot == slot }
        root.optJSONObject("lastUrls")?.remove(slot.toString())
        if (wasDemo && list.none { it.catId == "demo" }) {
            // Removing Demo 1 removes the Demo category/label too.
            val arr = root.optJSONArray("categories")
            if (arr != null) {
                val kept = JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optString("id") != "demo") kept.put(o)
                }
                root.put("categories", kept)
            }
        }
        saveAccounts(ctx, root, list, critical = true)
        removeFromWarm(ctx, slot)
    }

    fun lastSlot(ctx: Context): Int = readRoot(ctx).optInt("lastSlot", 1)

    fun setLastSlot(ctx: Context, slot: Int) {
        val root = readRoot(ctx); root.put("lastSlot", slot); writeRoot(ctx, root)
    }

    /** Last muse.ai page per slot, so reopening a tab returns where it was.
     *  Only https URLs are stored (see UrlPolicy). */
    @Synchronized
    fun lastUrl(ctx: Context, slot: Int): String? {
        val url = readRoot(ctx).optJSONObject("lastUrls")
            ?.optString(slot.toString(), "") ?: ""
        return url.ifBlank { null }
    }

    @Synchronized
    fun setLastUrl(ctx: Context, slot: Int, url: String) {
        val acc = account(ctx, slot)
        val domain = acc?.let { UrlPolicy.domainOf(it.url.ifBlank { categoryFor(ctx, it).url }) }
        if (!UrlPolicy.isRestorableFor(url, domain) &&
            !UrlPolicy.isRestorable(url)) return
        // Never store another category's page as this space's last page.
        if (domain != null && !UrlPolicy.isRestorableFor(url, domain)) return
        val root = readRoot(ctx)
        val urls = root.optJSONObject("lastUrls")
            ?: JSONObject().also { root.put("lastUrls", it) }
        if (urls.optString(slot.toString()) == url) return
        urls.put(slot.toString(), url)
        writeRoot(ctx, root)
    }

    @Synchronized
    fun clearLastUrl(ctx: Context, slot: Int) {
        val root = readRoot(ctx)
        root.optJSONObject("lastUrls")?.remove(slot.toString())
        writeRoot(ctx, root)
    }

    /** Browser text size (WebSettings.textZoom), app-wide. */
    fun textZoom(ctx: Context): Int =
        readRoot(ctx).optInt("textZoom", 100).coerceIn(70, 160)

    @Synchronized
    fun setTextZoom(ctx: Context, zoom: Int) {
        val root = readRoot(ctx)
        root.put("textZoom", zoom.coerceIn(70, 160)); writeRoot(ctx, root)
    }

    /** Browser toolbar position: true = bottom (one-thumb, default). */
    fun toolbarBottom(ctx: Context): Boolean = readRoot(ctx).optBoolean("toolbarBottom", true)

    @Synchronized
    fun setToolbarBottom(ctx: Context, bottom: Boolean) {
        val root = readRoot(ctx); root.put("toolbarBottom", bottom); writeRoot(ctx, root)
    }


    fun setCategory(ctx: Context, slot: Int, cat: String) {
        val root = readRoot(ctx); val list = accounts(ctx)
        list.firstOrNull { it.slot == slot }?.category = cat
        saveAccounts(ctx, root, list)
    }
    @Synchronized fun touch(ctx: Context, slot: Int) {
        val root = readRoot(ctx); val list = accounts(ctx)
        // Opening a space reopens its tab (closed = X was tapped;
        // the login/session was never touched).
        list.firstOrNull { it.slot == slot }?.let { it.lastActive = System.currentTimeMillis(); it.opens++; it.closed = false }
        saveAccounts(ctx, root, list)
    }

    /** Close/reopen a space's tab only. Never clears cookies, session,
     *  last page, slot or generation — closing is NOT logging out.
     *  The space stays saved and reopens from Home/Spaces/overview. */
    @Synchronized fun setClosed(ctx: Context, slot: Int, closed: Boolean) {
        val root = readRoot(ctx); val list = accounts(ctx)
        list.firstOrNull { it.slot == slot }?.closed = closed
        // Critical: the release broadcast / process kill that follows a
        // close must never race an unpersisted closed flag.
        saveAccounts(ctx, root, list, critical = true)
        if (closed) removeFromWarm(ctx, slot)
    }
    // Settings flags
    fun flag(ctx: Context, key: String, def: Boolean = false): Boolean = readRoot(ctx).optBoolean(key, def)
    @Synchronized fun setFlag(ctx: Context, key: String, v: Boolean) { val r = readRoot(ctx); r.put(key, v); writeRoot(ctx, r) }
    fun theme(ctx: Context): String = readRoot(ctx).optString("theme", "White")
    @Synchronized fun setTheme(ctx: Context, t: String) { val r = readRoot(ctx); r.put("theme", t); writeRoot(ctx, r) }
    // Saved text lists (prompts / quick messages)
    fun textList(ctx: Context, key: String): MutableList<String> {
        val arr = readRoot(ctx).optJSONArray(key) ?: JSONArray()
        return MutableList(arr.length()) { arr.optString(it) }
    }
    @Synchronized fun saveTextList(ctx: Context, key: String, list: List<String>) {
        val r = readRoot(ctx); val arr = JSONArray(); list.forEach { arr.put(it) }; r.put(key, arr); writeRoot(ctx, r)
    }
    // Library (v2.2.6): own prompts as JSON objects, favourite/recent ids.
    data class OwnPrompt(val id: String, val title: String, val template: String)
    fun ownPrompts(ctx: Context): MutableList<OwnPrompt> {
        val arr = readRoot(ctx).optJSONArray("ownPrompts") ?: JSONArray()
        val list = mutableListOf<OwnPrompt>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(OwnPrompt(o.optString("id"), o.optString("title"),
                o.optString("template")))
        }
        return list
    }
    @Synchronized fun saveOwnPrompts(ctx: Context, list: List<OwnPrompt>) {
        val r = readRoot(ctx); val arr = JSONArray()
        for (p in list) arr.put(JSONObject().apply {
            put("id", p.id); put("title", p.title); put("template", p.template)
        })
        r.put("ownPrompts", arr); writeRoot(ctx, r)
    }


    // ---- Library folders (v3.1.0): folder -> prompt/item ----
    data class LibFolder(var id: String, var name: String, var icon: String,
                         var color: Int, var pinned: Boolean = false,
                         var archived: Boolean = false, var sort: Int = 0,
                         var createdAt: Long = 0, var updatedAt: Long = 0)
    data class LibItem(var id: String, var folderId: String, var title: String,
                       var body: String, var type: String = "prompt",
                       var tags: MutableList<String> = mutableListOf(),
                       var targetTool: String = "", var notes: String = "",
                       var favourite: Boolean = false, var useCount: Int = 0,
                       var lastUsedAt: Long = 0, var createdAt: Long = 0,
                       var updatedAt: Long = 0, var archivedAt: Long = 0)

    val LIB_DEFAULT_FOLDERS = listOf(
        Triple("Image Prompts", "EYE", "#C2437E"), Triple("Video Prompts", "PLAY", "#7C5CD6"),
        Triple("Writing", "EDIT", "#0E7C86"), Triple("Coding", "BOLT", "#2F6BFF"),
        Triple("Marketing", "STAR", "#E8590C"), Triple("Social Media", "CHAT", "#D64570"),
        Triple("Business", "GRID", "#0E9F6E"), Triple("Research", "SEARCH", "#5F3DC4"),
        Triple("Personal", "HEART", "#B97A0B"), Triple("Uncategorized", "FOLDER", "#69787D"))

    private fun folderJson(f: LibFolder) = JSONObject().apply {
        put("id", f.id); put("name", f.name); put("icon", f.icon); put("color", f.color)
        put("pinned", f.pinned); put("archived", f.archived); put("sort", f.sort)
        put("createdAt", f.createdAt); put("updatedAt", f.updatedAt)
    }
    private fun itemJson(it: LibItem) = JSONObject().apply {
        put("id", it.id); put("folderId", it.folderId); put("title", it.title)
        put("body", it.body); put("type", it.type)
        put("tags", JSONArray(it.tags)); put("targetTool", it.targetTool)
        put("notes", it.notes); put("favourite", it.favourite)
        put("useCount", it.useCount); put("lastUsedAt", it.lastUsedAt)
        put("createdAt", it.createdAt); put("updatedAt", it.updatedAt)
        put("archivedAt", it.archivedAt)
    }
    private fun parseFolder(o: JSONObject) = LibFolder(
        o.optString("id"), o.optString("name", "Folder"), o.optString("icon", "FOLDER"),
        o.optInt("color", SPACE_COLORS[0]), o.optBoolean("pinned"), o.optBoolean("archived"),
        o.optInt("sort"), o.optLong("createdAt"), o.optLong("updatedAt"))
    private fun parseItem(o: JSONObject): LibItem {
        val tags = mutableListOf<String>()
        val ta = o.optJSONArray("tags")
        if (ta != null) for (i in 0 until ta.length()) tags.add(ta.optString(i))
        return LibItem(o.optString("id"), o.optString("folderId", "uncategorized"),
            o.optString("title", "Untitled"), o.optString("body"),
            o.optString("type", "prompt"), tags, o.optString("targetTool"),
            o.optString("notes"), o.optBoolean("favourite"), o.optInt("useCount"),
            o.optLong("lastUsedAt"), o.optLong("createdAt"), o.optLong("updatedAt"),
            o.optLong("archivedAt"))
    }

    /** One-time migration: default folders (seed only) + each existing
     *  Library category becomes a folder holding its 120 built-in
     *  prompts; own/saved prompts go to Uncategorized. IDs, favourites
     *  and recent order preserved. Flag set only if counts match. */
    @Synchronized
    fun ensureLibrary(ctx: Context) {
        val root = readRoot(ctx)
        if (root.optBoolean("libFoldersV1") && root.has("libFolders") && root.has("libItems")) return
        val now = System.currentTimeMillis()
        val folders = mutableListOf<LibFolder>()
        LIB_DEFAULT_FOLDERS.forEachIndexed { i, (name, icon, color) ->
            folders.add(LibFolder(name.lowercase().replace(" ", "-"), name, icon,
                Color.parseColor(color), sort = i, createdAt = now, updatedAt = now))
        }
        LibraryData.CATEGORIES.forEachIndexed { i, cat ->
            folders.add(LibFolder("legacy-" + cat.lowercase(), cat, "FOLDER",
                SPACE_COLORS[i % SPACE_COLORS.size], sort = 100 + i,
                createdAt = now, updatedAt = now))
        }
        val favs = textList(ctx, "libFavs").toSet()
        val recent = textList(ctx, "libRecent")
        val items = mutableListOf<LibItem>()
        for (pr in LibraryData.PROMPTS) {
            val ri = recent.indexOf(pr.id)
            items.add(LibItem(pr.id, "legacy-" + pr.category.lowercase(), pr.title,
                pr.template, "prompt", mutableListOf(pr.category), "Muse", pr.use,
                pr.id in favs, if (ri >= 0) 1 else 0,
                if (ri >= 0) now - ri * 60000L else 0, now, now))
        }
        val own = ownPrompts(ctx)
        for (o in own) items.add(LibItem(o.id.ifBlank { "own" + o.hashCode() },
            "uncategorized", o.title, o.template, "prompt",
            mutableListOf("Mine"), "", "My saved prompt", o.id in favs,
            0, 0, now, now))
        val saved = textList(ctx, "prompts")
        saved.forEachIndexed { i, t -> items.add(LibItem("saved-$i-${t.hashCode()}",
            "uncategorized", t.take(42), t, "note", mutableListOf("Saved"),
            "", "", false, 0, 0, now, now)) }
        val quick = textList(ctx, "quickMessages")
        quick.forEachIndexed { i, t -> items.add(LibItem("quick-$i-${t.hashCode()}",
            "uncategorized", t.take(42), t, "note", mutableListOf("Quick"),
            "", "", false, 0, 0, now, now)) }
        val expected = LibraryData.PROMPTS.size + own.size + saved.size + quick.size
        if (items.size != expected || items.map { it.id }.toSet().size != items.size) return
        saveLibrary(ctx, folders, items)
    }

    fun libFolders(ctx: Context): MutableList<LibFolder> {
        ensureLibrary(ctx)
        val arr = readRoot(ctx).optJSONArray("libFolders") ?: JSONArray()
        val list = mutableListOf<LibFolder>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(parseFolder(it)) }
        return list.sortedWith(compareByDescending<LibFolder> { it.pinned }
            .thenBy { it.sort }.thenBy { it.name.lowercase() }).toMutableList()
    }
    fun libItems(ctx: Context): MutableList<LibItem> {
        ensureLibrary(ctx)
        val arr = readRoot(ctx).optJSONArray("libItems") ?: JSONArray()
        val list = mutableListOf<LibItem>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(parseItem(it)) }
        return list
    }
    @Synchronized
    fun saveLibrary(ctx: Context, folders: List<LibFolder>, items: List<LibItem>) {
        val r = readRoot(ctx)
        r.put("libFolders", JSONArray().apply { folders.forEach { put(folderJson(it)) } })
        r.put("libItems", JSONArray().apply { items.forEach { put(itemJson(it)) } })
        r.put("libFoldersV1", true)
        writeRoot(ctx, r)
    }
    fun uncategorizedFolder(ctx: Context, folders: MutableList<LibFolder>): LibFolder =
        folders.firstOrNull { it.id == "uncategorized" } ?: LibFolder(
            "uncategorized", "Uncategorized", "FOLDER", Color.parseColor("#69787D"),
            sort = 999, createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()).also { folders.add(it) }

    fun exportLibraryJson(ctx: Context): String = JSONObject().apply {
        put("app", "MultiSidebar Library"); put("libraryVersion", 1)
        put("folders", JSONArray().apply { libFolders(ctx).forEach { put(folderJson(it)) } })
        put("items", JSONArray().apply { libItems(ctx).forEach { put(itemJson(it)) } })
    }.toString(2)

    fun exportLibraryMarkdown(ctx: Context): String {
        val folders = libFolders(ctx); val items = libItems(ctx)
        val sb = StringBuilder("# MultiSidebar Library\n")
        for (f in folders) {
            val inside = items.filter { it.folderId == f.id && it.archivedAt == 0L }
            if (inside.isEmpty()) continue
            sb.append("\n## ").append(f.name).append("\n")
            for (it in inside) sb.append("\n### ").append(it.title)
                .append(if (it.favourite) " ★" else "").append("\n\n")
                .append(it.body).append("\n")
        }
        return sb.toString()
    }

    /** Merge import: never overwrites. Duplicate item IDs are skipped;
     *  duplicate folder names with new IDs get an "(imported)" suffix. */
    @Synchronized
    fun importLibraryJson(ctx: Context, text: String): Int {
        val incoming = JSONObject(text)
        val incF = incoming.optJSONArray("folders") ?: incoming.optJSONArray("libFolders")
            ?: return -1
        val incI = incoming.optJSONArray("items") ?: incoming.optJSONArray("libItems")
            ?: return -1
        val folders = libFolders(ctx); val items = libItems(ctx)
        val idMap = mutableMapOf<String, String>()
        for (i in 0 until incF.length()) {
            val f = parseFolder(incF.optJSONObject(i) ?: continue)
            if (f.id.isBlank()) continue
            val existing = folders.firstOrNull { it.id == f.id }
            if (existing != null) { idMap[f.id] = existing.id; continue }
            if (folders.any { it.name.equals(f.name, true) }) f.name += " (imported)"
            folders.add(f); idMap[f.id] = f.id
        }
        var added = 0
        for (i in 0 until incI.length()) {
            val it = parseItem(incI.optJSONObject(i) ?: continue)
            if (it.id.isBlank() || items.any { x -> x.id == it.id }) continue
            it.folderId = idMap[it.folderId]
                ?: uncategorizedFolder(ctx, folders).id
            items.add(it); added++
        }
        saveLibrary(ctx, folders, items)
        return added
    }

    /** Backup: account names/categories + settings + prompts + quick
     *  messages ONLY. Never cookies, sessions or passwords. */
    fun exportJson(ctx: Context): String {
        val r = readRoot(ctx); val out = JSONObject()
        out.put("app", "MultiSidebar"); out.put("backupVersion", 1)
        out.put("accounts", r.optJSONArray("accounts") ?: JSONArray())
        out.put("categories", r.optJSONArray("categories") ?: JSONArray())
        ensureLibrary(ctx)
        out.put("memoryMode", memoryMode(ctx))
        for (k in listOf("textZoom","toolbarBottom","theme","bgWatch","fastPreload","notif","sounds","prompts","quickMessages","ownPrompts","libFavs","libRecent","libFolders","libItems","libFoldersV1"))
            if (r.has(k)) out.put(k, r.get(k))
        return out.toString(2)
    }
    @Synchronized fun importJson(ctx: Context, text: String): Boolean {
        return try {
            val incoming = JSONObject(text)
            if (incoming.optString("app") != "MultiSidebar") return false
            val r = readRoot(ctx)
            // Merge names/categories for slots that exist; never touch sessions/gens.
            val list = accounts(ctx)
            val inc = incoming.optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until inc.length()) {
                val o = inc.getJSONObject(i)
                list.firstOrNull { it.slot == o.optInt("slot") }?.let {
                    it.name = o.optString("name", it.name); it.category = o.optString("category", it.category); it.url = o.optString("url", it.url); it.viewMode = if (o.optString("viewMode", it.viewMode) == "PC") "PC" else "Mobile"
                }
            }
            // Merge categories by id (metadata only, never sessions).
            val cats = categories(ctx)
            val incCats = incoming.optJSONArray("categories") ?: JSONArray()
            for (i in 0 until incCats.length()) {
                val o = incCats.optJSONObject(i) ?: continue
                val id = o.optString("id"); if (id.isBlank()) continue
                if (cats.none { it.id == id }) cats.add(Category(id,
                    o.optString("name", "Category"), o.optString("url", HOME_URL),
                    o.optInt("color", SPACE_COLORS[0]),
                    o.optString("policy", "Login-friendly")))
            }
            saveCategories(ctx, cats)
            // Spaces keep their catId only if that category now exists.
            val inc2 = incoming.optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until inc2.length()) {
                val o = inc2.optJSONObject(i) ?: continue
                val cid = o.optString("catId", "muse")
                list.firstOrNull { it.slot == o.optInt("slot") }?.let {
                    if (cats.any { c -> c.id == cid }) it.catId = cid
                }
            }
            saveAccounts(ctx, readRoot(ctx), list)
            val r2 = readRoot(ctx)
            for (k in listOf("textZoom","toolbarBottom","theme","bgWatch","fastPreload","notif","sounds","prompts","quickMessages","ownPrompts","libFavs","libRecent"))
                if (incoming.has(k)) r2.put(k, incoming.get(k))
            writeRoot(ctx, r2)
            // Library merges (dedupe), never silently overwrites prompts.
            if (incoming.has("libItems")) importLibraryJson(ctx, incoming.toString())
            true
        } catch (e: Exception) { false }
    }

    // ---- Performance: memory mode + live WebView budget (v3.3.0) ----
    // Kept in a tiny separate perf.json (additive; accounts.json schema
    // and migration untouched) so budget state can be written
    // synchronously before a broadcast without serializing the Library.
    // Budget: Low = active only, Balanced (default) = active + 1 warm,
    // Performance = active + 2 warm. Closed spaces always release.
    // Releasing NEVER clears cookies, storage, login, slot or generation.
    private fun perfFile(ctx: Context) = File(ctx.filesDir, "perf.json")
    private var perfCache: JSONObject? = null
    private var perfStamp: String = ""

    @Synchronized
    private fun readPerf(ctx: Context): JSONObject {
        val f = perfFile(ctx)
        if (!f.exists()) return perfCache ?: JSONObject().also { perfCache = it }
        val stamp = "${f.lastModified()}:${f.length()}"
        perfCache?.let { if (stamp == perfStamp) return it }
        val parsed = try { JSONObject(f.readText()) } catch (e: Exception) { JSONObject() }
        perfCache = parsed; perfStamp = stamp
        return parsed
    }

    @Synchronized
    private fun writePerf(ctx: Context, perf: JSONObject) {
        perfCache = perf
        try {
            val tmp = File(ctx.filesDir, "perf.json.tmp." + android.os.Process.myPid())
            tmp.writeText(perf.toString())
            if (!tmp.renameTo(perfFile(ctx))) {
                perfFile(ctx).writeText(perf.toString()); tmp.delete()
            }
            val f = perfFile(ctx)
            perfStamp = "${f.lastModified()}:${f.length()}"
        } catch (e: Exception) {}
    }

    fun memoryMode(ctx: Context): String =
        readPerf(ctx).optString("memoryMode", "Balanced")
            .takeIf { it in listOf("Low", "Balanced", "Performance") } ?: "Balanced"

    /** Warm (non-active) spaces allowed to stay alive. */
    fun warmBudget(ctx: Context): Int = when (memoryMode(ctx)) {
        "Low" -> 0; "Performance" -> 2; else -> 1
    }

    @Synchronized
    fun setMemoryMode(ctx: Context, mode: String, foregroundSlot: Int? = null) {
        val perf = readPerf(ctx)
        perf.put("memoryMode",
            if (mode in listOf("Low", "Balanced", "Performance")) mode else "Balanced")
        writePerf(ctx, perf)
        enforceWarmBudget(ctx, foregroundSlot)
    }

    fun warmOrder(ctx: Context): List<Int> {
        val arr = readPerf(ctx).optJSONArray("warmOrder") ?: return emptyList()
        return (0 until arr.length()).map { arr.optInt(it) }
            .filter { it in 1..PHYSICAL_SLOTS }.distinct()
    }

    @Synchronized
    fun removeFromWarm(ctx: Context, slot: Int) {
        val perf = readPerf(ctx)
        val kept = warmOrder(ctx).filter { it != slot }
        perf.put("warmOrder", JSONArray(kept))
        writePerf(ctx, perf)
    }

    /** Exact kept set written by the last enforceWarmBudget call.
     *  QA fix: isKeptWarm must use this exact set — the old
     *  "index 0..warmBudget" check kept the foreground slot alive at
     *  Home in Balanced and defeated Low-mode enforcement entirely. */
    fun keptSlots(ctx: Context): List<Int>? {
        val arr = readPerf(ctx).optJSONArray("keptSlots") ?: return null
        return (0 until arr.length()).map { arr.optInt(it) }
            .filter { it in 1..PHYSICAL_SLOTS }.distinct()
    }

    /** True if [slot] is inside the exact kept set from the last
     *  enforcement (at Home Balanced keeps 1, Low keeps none). Falls
     *  back to warmOrder position only before the first enforcement
     *  of this version has written keptSlots. */
    fun isKeptWarm(ctx: Context, slot: Int): Boolean {
        val acc = account(ctx, slot) ?: return false
        if (acc.closed) return false
        keptSlots(ctx)?.let { return slot in it }
        val idx = warmOrder(ctx).indexOf(slot)
        return idx in 0..warmBudget(ctx)
    }

    /**
     * Enforce the live WebView budget. [foregroundSlot] is the space now
     * in front (null = Home, where only warm spaces may stay). Moves the
     * foreground space to the front of warmOrder, trims to budget, and
     * broadcasts ACTION_RELEASE_PROFILE for every excess or closed slot.
     * Receivers re-check resumed/kept state after a delay, so a space
     * being opened can never be killed by a stale enforcement.
     * Returns the slots told to release.
     */
    @Synchronized
    fun enforceWarmBudget(ctx: Context, foregroundSlot: Int?,
                          budgetOverride: Int? = null): List<Int> {
        val budget = budgetOverride ?: warmBudget(ctx)
        val accs = accounts(ctx)
        val open = accs.filter { !it.closed }.map { it.slot }.toSet()
        var order = warmOrder(ctx).filter { it in open }
        if (foregroundSlot != null && foregroundSlot in open)
            order = listOf(foregroundSlot) + order.filter { it != foregroundSlot }
        val keptCount = if (foregroundSlot != null) 1 + budget else budget
        val kept = order.take(keptCount)
        val closedSlots = accs.filter { it.closed }.map { it.slot }
        // QA fix: broadcast release for ALL non-kept open slots, not
        // only those present in warmOrder — a live profile missing from
        // warmOrder (missing/corrupt perf.json) must not escape budget.
        val release = ((open - kept.toSet()) + closedSlots)
            .distinct().filter { it != foregroundSlot }
        val perf = readPerf(ctx)
        perf.put("warmOrder", JSONArray(kept))
        perf.put("keptSlots", JSONArray(kept))
        val token = perf.optLong("warmToken", 0) + 1
        perf.put("warmToken", token)
        writePerf(ctx, perf)
        if (release.isNotEmpty()) {
            try {
                ctx.sendBroadcast(Intent(ACTION_RELEASE_PROFILE).apply {
                    setPackage(ctx.packageName)
                    putExtra("slots", release.toIntArray())
                    putExtra("token", token)
                    putExtra("foreground", foregroundSlot ?: -1)
                })
            } catch (e: Exception) {}
        }
        return release
    }

    fun welcomeSeen(ctx: Context): Boolean = readRoot(ctx).optBoolean("welcomeSeen", false)

    @Synchronized
    fun setWelcomeSeen(ctx: Context) {
        val root = readRoot(ctx); root.put("welcomeSeen", true); writeRoot(ctx, root)
    }
}
