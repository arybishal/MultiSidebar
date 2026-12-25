package com.arybishal.multisidebar

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Account(val slot: Int, var name: String, var color: Int, val gen: Int, var pinned: Boolean = false, var category: String = "Personal", var lastActive: Long = 0, var opens: Int = 0, var catId: String = "muse")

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

    @Synchronized
    private fun readRoot(ctx: Context): JSONObject {
        val f = file(ctx)
        if (!f.exists()) return defaultRoot()
        val stamp = "${f.lastModified()}:${f.length()}"
        cachedRoot?.let { if (stamp == cachedStamp) return it }
        val parsed = try {
            JSONObject(f.readText())
        } catch (e: Exception) {
            defaultRoot()
        }
        cachedRoot = parsed; cachedStamp = stamp
        return parsed
    }

    private fun defaultRoot(): JSONObject {
        val arr = JSONArray()
        val gens = JSONObject()
        // Fresh install (Boss 2026-12-25): ONE Demo category with
        // 5 demo spaces, all deletable. Existing users never see
        // this: their accounts.json already exists and migrates.
        for (i in 1..5) {
            arr.put(JSONObject().apply {
                put("slot", i); put("name", "Demo Account $i")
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
    private fun writeRoot(ctx: Context, root: JSONObject) {
        cachedRoot = root; cachedStamp = "" // force stamp refresh
        val tmp = File(ctx.filesDir, "accounts.json.tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(file(ctx))) {
            file(ctx).writeText(root.toString()); tmp.delete()
        }
    }

    fun accounts(ctx: Context): MutableList<Account> {
        val arr = readRoot(ctx).optJSONArray("accounts") ?: JSONArray()
        val list = mutableListOf<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                Account(
                    o.getInt("slot"), o.optString("name", "Account"),
                    o.optInt("color", PALETTE[0]), o.optInt("gen", 1),
                    o.optBoolean("pinned", false),
                    o.optString("category", "Personal"),
                    o.optLong("lastActive", 0), o.optInt("opens", 0),
                    o.optString("catId", "muse").ifBlank { "muse" }
                )
            )
        }
        return list.sortedWith(compareByDescending<Account> { it.pinned }.thenBy { it.slot }).toMutableList()
    }

    private fun saveAccounts(ctx: Context, root: JSONObject, list: List<Account>) {
        val arr = JSONArray()
        for (a in list.sortedBy { it.slot }) {
            arr.put(JSONObject().apply {
                put("slot", a.slot); put("name", a.name)
                put("color", a.color); put("gen", a.gen); put("pinned", a.pinned); put("category", a.category); put("lastActive", a.lastActive); put("opens", a.opens); put("catId", a.catId)
            })
        }
        root.put("accounts", arr)
        writeRoot(ctx, root)
    }

    fun account(ctx: Context, slot: Int): Account? =
        accounts(ctx).firstOrNull { it.slot == slot }

    /** Generation for a slot's WebView data dir; bumped on every re-add. */
    fun genForSlot(ctx: Context, slot: Int): Int {
        account(ctx, slot)?.let { return it.gen }
        return readRoot(ctx).optJSONObject("gens")?.optInt(slot.toString(), 1) ?: 1
    }

    fun add(ctx: Context, name: String, catId: String = "muse"): Account? {
        val root = readRoot(ctx)
        val list = accounts(ctx)
        if (list.size >= MAX_ACCOUNTS) return null
        val used = list.map { it.slot }.toSet()
        val slot = (1..PHYSICAL_SLOTS).firstOrNull { it !in used } ?: return null
        val gens = root.optJSONObject("gens") ?: JSONObject().also { root.put("gens", it) }
        val gen = gens.optInt(slot.toString(), 0) + 1
        gens.put(slot.toString(), gen)
        val acc = Account(slot, name.ifBlank { "Space $slot" }, SPACE_COLORS[(slot - 1) % SPACE_COLORS.size], gen, catId = catId)
        list.add(acc)
        saveAccounts(ctx, root, list)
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
            list.add(Category(o.optString("id"), o.optString("name", "Category"),
                o.optString("url", HOME_URL), o.optInt("color", SPACE_COLORS[0]),
                o.optString("policy", "Login-friendly")))
        }
        if (list.none { it.id == "muse" } &&
            accounts(ctx).any { it.catId == "muse" }) list.add(0, defaultCategory())
        if (list.isEmpty() && accounts(ctx).isEmpty()) list.add(defaultCategory())
        return list
    }

    fun category(ctx: Context, id: String): Category =
        categories(ctx).firstOrNull { it.id == id } ?: defaultCategory()

    fun categoryFor(ctx: Context, acc: Account): Category = category(ctx, acc.catId)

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
        if (u.isBlank()) return null
        if (!u.contains("://")) u = "https://$u"
        val host = UrlPolicy.hostOf(u) ?: return null
        if (!host.contains(".")) return null
        return u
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
        cat.name = name.ifBlank { cat.name }; cat.url = norm; cat.policy = policy
        saveCategories(ctx, list); return true
    }

    /** Delete only an empty category; spaces/sessions are never deleted here. */
    @Synchronized
    fun deleteCategory(ctx: Context, id: String): Boolean {
        if (accounts(ctx).any { it.catId == id }) return false
        val list = categories(ctx)
        if (!list.removeAll { it.id == id }) return false
        saveCategories(ctx, list); return true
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
        list.removeAll { it.slot == slot }
        root.optJSONObject("lastUrls")?.remove(slot.toString())
        saveAccounts(ctx, root, list)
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
        val domain = acc?.let { UrlPolicy.domainOf(categoryFor(ctx, it).url) }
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
        list.firstOrNull { it.slot == slot }?.let { it.lastActive = System.currentTimeMillis(); it.opens++ }
        saveAccounts(ctx, root, list)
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

    /** Backup: account names/categories + settings + prompts + quick
     *  messages ONLY. Never cookies, sessions or passwords. */
    fun exportJson(ctx: Context): String {
        val r = readRoot(ctx); val out = JSONObject()
        out.put("app", "MultiSidebar"); out.put("backupVersion", 1)
        out.put("accounts", r.optJSONArray("accounts") ?: JSONArray())
        out.put("categories", r.optJSONArray("categories") ?: JSONArray())
        for (k in listOf("textZoom","toolbarBottom","theme","bgWatch","fastPreload","notif","sounds","prompts","quickMessages","ownPrompts","libFavs","libRecent"))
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
                    it.name = o.optString("name", it.name); it.category = o.optString("category", it.category)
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
            writeRoot(ctx, r2); true
        } catch (e: Exception) { false }
    }
    fun welcomeSeen(ctx: Context): Boolean = readRoot(ctx).optBoolean("welcomeSeen", false)

    @Synchronized
    fun setWelcomeSeen(ctx: Context) {
        val root = readRoot(ctx); root.put("welcomeSeen", true); writeRoot(ctx, root)
    }
}
