package com.velo.browser

import android.net.Uri
import java.util.Locale

object AdBlocker {
    private val adDomains = hashSetOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com", "googletagservices.com",
        "adservice.google.com", "pagead2.googlesyndication.com", "ads.youtube.com", "ad.youtube.com",
        "adnxs.com", "adsrvr.org", "advertising.com", "adform.net", "adroll.com", "adsafeprotected.com",
        "amazon-adsystem.com", "criteo.com", "criteo.net", "casalemedia.com", "rubiconproject.com",
        "pubmatic.com", "openx.net", "indexexchange.com", "smartadserver.com", "media.net",
        "yieldmo.com", "triplelift.com", "taboola.com", "outbrain.com", "revcontent.com", "mgid.com",
        "propellerads.com", "popads.net", "popcash.net", "exoclick.com", "exosrv.com",
        "adsterra.com", "highperformanceformat.com", "monetag.com", "2mdn.net", "moatads.com",
        "adcash.com", "hilltopads.net", "clickadu.com", "juicyads.com", "trafficjunky.com",
        "ezoic.net", "mediavine.com", "adthrive.com", "coinzilla.com", "coinhive.com",
        "an.yandex.ru", "ads-twitter.com", "ads.tiktok.com", "bat.bing.com", "pixel.facebook.com",
        "yieldlab.net", "bidswitch.net", "sharethrough.com", "sovrn.com", "gumgum.com", "teads.tv",
        "spotxchange.com", "serving-sys.com", "flashtalking.com", "celtra.com", "innovid.com",
        "doubleverify.com", "linkvertise.com", "shrinkme.io", "adf.ly", "ouo.io", "popunder.net",
        "realsrv.com", "a-ads.com", "primis.tech", "vdo.ai", "vidazoo.com", "aniview.com"
    )

    private val trackerDomains = hashSetOf(
        "google-analytics.com", "analytics.google.com", "googletagmanager.com",
        "hotjar.com", "clarity.ms", "mixpanel.com", "amplitude.com", "segment.io",
        "segment.com", "fullstory.com", "scorecardresearch.com", "quantserve.com",
        "mc.yandex.ru", "analytics.tiktok.com", "newrelic.com", "mouseflow.com",
        "crazyegg.com", "luckyorange.com", "statcounter.com", "histats.com"
    )

    private val pathPatterns = listOf(
        "/pagead/", "/adsbygoogle.js", "/adserver/", "/adservice/",
        "/youtubei/v1/player/ad_break", "/api/stats/ads", "/vast.xml", "/vmap.xml",
        "/popunder", "/banner_ad", "/prebid."
    )

    fun normalizeHost(urlOrHost: String?): String {
        if (urlOrHost.isNullOrBlank()) return ""
        return try {
            val u = if (urlOrHost.contains("://")) Uri.parse(urlOrHost) else Uri.parse("https://$urlOrHost")
            (u.host ?: "").removePrefix("www.").lowercase(Locale.ROOT)
        } catch (_: Exception) {
            urlOrHost.trim().removePrefix("www.").lowercase(Locale.ROOT)
        }
    }

    private fun matchesSet(host: String, set: Set<String>): Boolean {
        var cur = host
        while (cur.contains('.')) {
            if (set.contains(cur)) return true
            val dot = cur.indexOf('.')
            if (dot < 0) break
            cur = cur.substring(dot + 1)
        }
        return false
    }

    fun shouldBlock(requestUrl: String, pageUrl: String, enabled: Boolean, blockTrackers: Boolean, allowlist: Set<String>): Boolean {
        if (!enabled) return false
        if (!requestUrl.startsWith("http://") && !requestUrl.startsWith("https://")) return false
        if (pageUrl.isNotBlank() && allowlist.contains(normalizeHost(pageUrl))) return false

        return try {
            val uri = Uri.parse(requestUrl)
            val host = (uri.host ?: "").lowercase(Locale.ROOT)
            if (matchesSet(host, adDomains)) return true
            if (blockTrackers && matchesSet(host, trackerDomains)) return true
            val pq = ((uri.path ?: "") + "?" + (uri.query ?: "")).lowercase(Locale.ROOT)
            pathPatterns.any { pq.contains(it) }
        } catch (_: Exception) {
            false
        }
    }

    const val COSMETIC_AND_YT_JS = """
        (function(){
          if(window.__veloAdCss) return;
          window.__veloAdCss = true;
          try {
            var s = document.createElement('style');
            s.textContent = 'ins.adsbygoogle,iframe[src*="doubleclick.net"],iframe[src*="googlesyndication.com"],div[id^="google_ads_"],div[id^="div-gpt-ad"],.ad-container,.ad-banner,.ad-slot,.taboola-widget,.OUTBRAIN,ytd-ad-slot-renderer,ytd-banner-promo-renderer,ytd-display-ad-renderer,#player-ads,[data-ad-slot]{display:none!important;height:0!important;overflow:hidden!important;}';
            (document.head||document.documentElement).appendChild(s);
            if(location.hostname.indexOf('youtube.com')!==-1){
              setInterval(function(){
                var b=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern');
                if(b) b.click();
                var ad=document.querySelector('.ad-showing,.ad-interrupting');
                if(ad){var v=document.querySelector('video');if(v&&isFinite(v.duration)&&v.duration>0&&v.currentTime<v.duration-0.1){v.muted=true;v.currentTime=v.duration;}}
              }, 800);
            }
          } catch(e){}
        })();
    """

    const val FORCE_DARK_JS = """
        (function(){
          if(document.getElementById('velo-dark')) return;
          var s=document.createElement('style'); s.id='velo-dark';
          s.textContent='html{filter:invert(0.92) hue-rotate(180deg)!important;background:#111!important;}img,video,picture,canvas,iframe,svg image{filter:invert(1) hue-rotate(180deg)!important;}';
          (document.head||document.documentElement).appendChild(s);
        })();
    """
}
