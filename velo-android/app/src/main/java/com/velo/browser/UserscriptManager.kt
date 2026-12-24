package com.velo.browser

import java.util.regex.Pattern

data class Userscript(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val matches: List<String>,
    val excludes: List<String>,
    val code: String,
    val sourceUrl: String,
    var enabled: Boolean = true
)

/**
 * Lightweight Android WebView Userscript (.user.js) Extension Engine.
 * Supports standard Greasemonkey / Tampermonkey / GreasyFork metadata headers:
 * @name, @version, @description, @match, @include, @exclude
 */
object UserscriptManager {
    private val headerRe = Pattern.compile("//\\s*==UserScript==([\\s\\S]*?)//\\s*==/UserScript==")
    private val metaLineRe = Pattern.compile("//\\s*@(\\S+)\\s+(.+)")

    fun parse(code: String, sourceUrl: String = "", id: String = "us_${System.currentTimeMillis()}"): Userscript {
        var name = "Userscript"
        var version = "1.0"
        var desc = ""
        val matches = mutableListOf<String>()
        val excludes = mutableListOf<String>()

        val hm = headerRe.matcher(code)
        if (hm.find()) {
            val block = hm.group(1) ?: ""
            val lm = metaLineRe.matcher(block)
            while (lm.find()) {
                val key = (lm.group(1) ?: "").lowercase()
                val valStr = (lm.group(2) ?: "").trim()
                when (key) {
                    "name" -> if (name == "Userscript") name = valStr
                    "version" -> version = valStr
                    "description" -> if (desc.isEmpty()) desc = valStr
                    "match", "include" -> matches.add(valStr)
                    "exclude" -> excludes.add(valStr)
                }
            }
        }
        if (matches.isEmpty()) matches.add("*://*/*")
        return Userscript(id, name, version, desc, matches, excludes, code, sourceUrl, true)
    }

    fun matchesUrl(script: Userscript, url: String): Boolean {
        if (!script.enabled) return false
        if (url.isBlank() || url.startsWith("velo://")) return false
        for (ex in script.excludes) {
            if (globMatches(ex, url)) return false
        }
        return script.matches.any { globMatches(it, url) }
    }

    private fun globMatches(pattern: String, url: String): Boolean {
        if (pattern == "<all_urls>" || pattern == "*" || pattern == "*://*/*") return true
        return try {
            val escaped = StringBuilder("^")
            for (ch in pattern) {
                when (ch) {
                    '*' -> escaped.append(".*")
                    '?' -> escaped.append('.')
                    '.', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|', '\\' -> escaped.append('\\').append(ch)
                    else -> escaped.append(ch)
                }
            }
            escaped.append('$')
            Pattern.compile(escaped.toString(), Pattern.CASE_INSENSITIVE).matcher(url).matches()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Wraps a userscript with lightweight GM_* shims so GreasyFork/Tampermonkey scripts run safely in WebView.
     */
    fun wrapForInjection(script: Userscript): String {
        return """
            (function(){
              try {
                if (typeof GM_addStyle === 'undefined') {
                  window.GM_addStyle = function(css){
                    var s = document.createElement('style');
                    s.textContent = css;
                    (document.head || document.documentElement).appendChild(s);
                    return s;
                  };
                }
                if (typeof GM_getValue === 'undefined') {
                  window.GM_getValue = function(k, def){
                    try { var v = localStorage.getItem('__velo_gm_' + k); return v !== null ? JSON.parse(v) : def; } catch(e){ return def; }
                  };
                  window.GM_setValue = function(k, v){
                    try { localStorage.setItem('__velo_gm_' + k, JSON.stringify(v)); } catch(e){}
                  };
                }
                ${script.code}
              } catch(e) { console.log('[Velo Userscript]', e); }
            })();
        """.trimIndent()
    }
}
