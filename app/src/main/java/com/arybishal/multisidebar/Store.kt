package com.arybishal.multisidebar

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Account(val slot: Int, var name: String, var color: Int, val gen: Int, var pinned: Boolean = false, var category: String = "Personal", var lastActive: Long = 0, var opens: Int = 0)

/**
 * Account list shared by every profile process. Stored as one small JSON
 * file in the app's private files dir. Only the display name/colour the
 * user typed here is stored — never any credential or session data.
 * Writes are atomic (temp file + rename) and rare (add/rename/remove).
 */
object Store {
    // User direction 2026-12-23: up to 8 Muse accounts. Existing accounts
    // beyond 8 (from older versions) are kept, never deleted; adding is
    // capped at 8. Physical profile processes stay 12 so old slots work.
    const val MAX_ACCOUNTS = 8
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
        for (i in 1..6) {
            arr.put(JSONObject().apply {
                put("slot", i); put("name", "Account $i")
                put("color", PALETTE[i - 1]); put("gen", 1)
            })
            gens.put(i.toString(), 1)
        }
        return JSONObject().apply {
            put("accounts", arr); put("gens", gens); put("lastSlot", 1)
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
                    o.optLong("lastActive", 0), o.optInt("opens", 0)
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
                put("color", a.color); put("gen", a.gen); put("pinned", a.pinned); put("category", a.category); put("lastActive", a.lastActive); put("opens", a.opens)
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

    fun add(ctx: Context, name: String): Account? {
        val root = readRoot(ctx)
        val list = accounts(ctx)
        if (list.size >= MAX_ACCOUNTS) return null
        val used = list.map { it.slot }.toSet()
        val slot = (1..PHYSICAL_SLOTS).firstOrNull { it !in used } ?: return null
        val gens = root.optJSONObject("gens") ?: JSONObject().also { root.put("gens", it) }
        val gen = gens.optInt(slot.toString(), 0) + 1
        gens.put(slot.toString(), gen)
        val acc = Account(slot, name.ifBlank { "Account $slot" }, PALETTE[(slot - 1) % PALETTE.size], gen)
        list.add(acc)
        saveAccounts(ctx, root, list)
        return acc
    }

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
     *  Only restorable muse.ai URLs are ever stored (see UrlPolicy). */
    @Synchronized
    fun lastUrl(ctx: Context, slot: Int): String? {
        val url = readRoot(ctx).optJSONObject("lastUrls")
            ?.optString(slot.toString(), "") ?: ""
        return url.ifBlank { null }
    }

    @Synchronized
    fun setLastUrl(ctx: Context, slot: Int, url: String) {
        if (!UrlPolicy.isRestorable(url)) return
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
            saveAccounts(ctx, r, list)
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
