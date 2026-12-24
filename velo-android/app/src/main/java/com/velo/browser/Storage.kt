package com.velo.browser

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.webkit.WebView

data class Bookmark(val id: Long, val title: String, val url: String)
data class HistoryEntry(val id: Long, val title: String, val url: String, val visitedAt: Long)
data class DownloadEntry(val id: Long, val fileName: String, val url: String, val path: String, val startedAt: Long)

class TabItem(
    val id: String = "t_${System.nanoTime()}",
    var url: String = "velo://newtab",
    var title: String = "New Tab",
    var webView: WebView? = null,
    var sleeping: Boolean = false,
    var blockedCount: Int = 0,
    var lastActiveAt: Long = System.currentTimeMillis()
)

class Storage(context: Context) : SQLiteOpenHelper(context, "velo.db", null, 1) {
    val prefs = context.getSharedPreferences("velo_prefs", Context.MODE_PRIVATE)

    var hasCompletedOnboarding: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    var language: String
        get() = prefs.getString("lang", "ar") ?: "ar"
        set(v) = prefs.edit().putString("lang", v).apply()

    var themeId: String
        get() = prefs.getString("theme", "Graphite") ?: "Graphite"
        set(v) = prefs.edit().putString("theme", v).apply()

    var searchEngine: String
        get() = prefs.getString("engine", "Brave") ?: "Brave"
        set(v) = prefs.edit().putString("engine", v).apply()

    var adBlockEnabled: Boolean
        get() = prefs.getBoolean("adblock", true)
        set(v) = prefs.edit().putBoolean("adblock", v).apply()

    var blockTrackers: Boolean
        get() = prefs.getBoolean("trackers", true)
        set(v) = prefs.edit().putBoolean("trackers", v).apply()

    var forceDarkSites: Boolean
        get() = prefs.getBoolean("dark_sites", false)
        set(v) = prefs.edit().putBoolean("dark_sites", v).apply()

    var autoSleepTabs: Boolean
        get() = prefs.getBoolean("auto_sleep", true)
        set(v) = prefs.edit().putBoolean("auto_sleep", v).apply()

    var totalAdsBlocked: Long
        get() = prefs.getLong("ads_blocked", 0L)
        set(v) = prefs.edit().putLong("ads_blocked", v).apply()

    var allowlist: MutableSet<String>
        get() = (prefs.getStringSet("allowlist", emptySet()) ?: emptySet()).toMutableSet()
        set(v) = prefs.edit().putStringSet("allowlist", v).apply()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE bookmarks (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, url TEXT)")
        db.execSQL("CREATE TABLE history (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, url TEXT, visited_at INTEGER)")
        db.execSQL("CREATE TABLE downloads (id INTEGER PRIMARY KEY AUTOINCREMENT, file_name TEXT, url TEXT, path TEXT, started_at INTEGER)")
        db.execSQL("CREATE TABLE userscripts (id TEXT PRIMARY KEY, name TEXT, version TEXT, description TEXT, matches TEXT, excludes TEXT, code TEXT, source_url TEXT, enabled INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldV: Int, newV: Int) {}

    // Bookmarks
    fun getBookmarks(): List<Bookmark> {
        val list = mutableListOf<Bookmark>()
        readableDatabase.rawQuery("SELECT id, title, url FROM bookmarks ORDER BY id ASC", null).use { c ->
            while (c.moveToNext()) list.add(Bookmark(c.getLong(0), c.getString(1), c.getString(2)))
        }
        return list
    }

    fun addBookmark(title: String, url: String) {
        val cv = ContentValues().apply { put("title", title); put("url", url) }
        writableDatabase.insert("bookmarks", null, cv)
    }

    fun removeBookmark(id: Long) {
        writableDatabase.delete("bookmarks", "id=?", arrayOf(id.toString()))
    }

    // History
    fun addHistory(title: String, url: String) {
        if (url.isBlank() || url.startsWith("velo://") || url.startsWith("about:")) return
        val cv = ContentValues().apply {
            put("title", title.ifBlank { url })
            put("url", url)
            put("visited_at", System.currentTimeMillis())
        }
        writableDatabase.insert("history", null, cv)
        writableDatabase.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY visited_at DESC LIMIT 1500)")
    }

    fun getHistory(query: String = ""): List<HistoryEntry> {
        val list = mutableListOf<HistoryEntry>()
        val sql = if (query.isBlank()) "SELECT id, title, url, visited_at FROM history ORDER BY visited_at DESC LIMIT 200"
        else "SELECT id, title, url, visited_at FROM history WHERE title LIKE ? OR url LIKE ? ORDER BY visited_at DESC LIMIT 200"
        val args = if (query.isBlank()) null else arrayOf("%$query%", "%$query%")
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) list.add(HistoryEntry(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
        }
        return list
    }

    fun clearHistory() = writableDatabase.delete("history", null, null)

    // Downloads
    fun addDownload(fileName: String, url: String, path: String) {
        val cv = ContentValues().apply {
            put("file_name", fileName); put("url", url); put("path", path); put("started_at", System.currentTimeMillis())
        }
        writableDatabase.insert("downloads", null, cv)
    }

    fun getDownloads(): List<DownloadEntry> {
        val list = mutableListOf<DownloadEntry>()
        readableDatabase.rawQuery("SELECT id, file_name, url, path, started_at FROM downloads ORDER BY started_at DESC LIMIT 200", null).use { c ->
            while (c.moveToNext()) list.add(DownloadEntry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4)))
        }
        return list
    }

    fun clearDownloads() = writableDatabase.delete("downloads", null, null)

    // Userscripts (.user.js extensions)
    fun saveUserscript(s: Userscript) {
        val cv = ContentValues().apply {
            put("id", s.id)
            put("name", s.name)
            put("version", s.version)
            put("description", s.description)
            put("matches", s.matches.joinToString("\n"))
            put("excludes", s.excludes.joinToString("\n"))
            put("code", s.code)
            put("source_url", s.sourceUrl)
            put("enabled", if (s.enabled) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("userscripts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getUserscripts(): List<Userscript> {
        val list = mutableListOf<Userscript>()
        readableDatabase.rawQuery("SELECT id,name,version,description,matches,excludes,code,source_url,enabled FROM userscripts ORDER BY rowid DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    Userscript(
                        c.getString(0), c.getString(1), c.getString(2), c.getString(3),
                        c.getString(4).split("\n").filter { it.isNotBlank() },
                        c.getString(5).split("\n").filter { it.isNotBlank() },
                        c.getString(6), c.getString(7), c.getInt(8) == 1
                    )
                )
            }
        }
        return list
    }

    fun deleteUserscript(id: String) = writableDatabase.delete("userscripts", "id=?", arrayOf(id))
}
