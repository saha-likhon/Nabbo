package com.sahalikhon.yoink.feature

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sahalikhon.yoink.R
import kotlinx.coroutines.delay
import org.json.JSONTokener

private data class BrowserSite(val label: String, val url: String)

private val SITES = listOf(
    BrowserSite("YouTube", "https://m.youtube.com"),
    BrowserSite("Facebook", "https://m.facebook.com"),
    BrowserSite("TikTok", "https://www.tiktok.com"),
    BrowserSite("Instagram", "https://www.instagram.com")
)

/**
 * True for pages that point at one downloadable video, so the download
 * button only lights up where it makes sense.
 */
internal fun isVideoPage(rawUrl: String?): Boolean {
    val uri = runCatching { android.net.Uri.parse(rawUrl ?: return false) }.getOrNull()
        ?: return false
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return false
    val path = uri.path?.lowercase() ?: return false
    return when {
        host == "youtu.be" -> path.length > 1
        host == "youtube.com" || host == "m.youtube.com" || host == "music.youtube.com" ->
            path == "/watch" || path.startsWith("/shorts/") ||
                path.startsWith("/live/") || path.startsWith("/embed/")
        host == "facebook.com" || host == "m.facebook.com" ->
            path.startsWith("/watch") || path.startsWith("/reel/") ||
                path.startsWith("/share/v/") || "/videos/" in path
        host == "fb.watch" -> path.length > 1
        host == "tiktok.com" || host == "m.tiktok.com" -> "/video/" in path || "/photo/" in path
        host == "vm.tiktok.com" || host == "vt.tiktok.com" -> path.length > 1
        host == "instagram.com" ->
            path.startsWith("/reel/") || path.startsWith("/reels/") ||
                path.startsWith("/p/") || path.startsWith("/tv/")
        else -> false
    }
}


/** Hosts whose feed plays videos without changing the page URL. */
private fun isFeedHost(rawUrl: String?): Boolean {
    val host = runCatching { android.net.Uri.parse(rawUrl ?: return false).host }
        .getOrNull()?.lowercase()?.removePrefix("www.") ?: return false
    return host == "tiktok.com" || host == "m.tiktok.com" ||
        host == "instagram.com" ||
        host == "facebook.com" || host == "m.facebook.com"
}

/**
 * Feed pages (TikTok especially) keep the URL at the site root while videos
 * play, so the real video URL has to come out of the page itself: the
 * playing <video> is usually wrapped in / near an anchor to the video page.
 * Returns "url|present|playing" via the callback; url may be empty.
 */
private val FEED_EXTRACT_JS = """
(function(){
  var host = location.hostname;
  function abs(h){ try { return new URL(h, location.href).href; } catch(e){ return null; } }
  function match(u){
    if(!u) return null; u = abs(u); if(!u) return null;
    if(/tiktok\.com\/@[^\/]+\/(video|photo)\/\d+/.test(u)) return u.split('?')[0];
    if(/tiktok\.com\/(video|photo)\/\d+/.test(u)) return u.split('?')[0];
    if(/instagram\.com\/(reel|reels|p|tv)\/[A-Za-z0-9_-]+/.test(u)) return u.split('?')[0];
    if(/facebook\.com\/(watch|reel\/|share\/v\/)/.test(u)) return u;
    if(/facebook\.com\/[^\/]+\/videos\/\d+/.test(u)) return u;
    if(/fb\.watch\/[^\/]+/.test(u)) return u;
    return null;
  }
  // TikTok's For You feed (/foryou, and the root feed) often has NO anchor
  // to the video page in the card at all: the id only exists in the page's
  // embedded JSON (__UNIVERSAL_DATA_FOR_REHYDRATION__ / SIGI_STATE) for the
  // first batch and in /api/recommend/item_list responses after scrolling.
  // Collect {id, author, duration, desc} from both, then match the playing
  // card by author + duration + caption. The hook is installed on the first
  // poll and only reads responses TikTok itself requested.
  function collectItems(obj, out, depth){
    if(!obj || depth > 14 || out.length > 600) return;
    if(Array.isArray(obj)){
      for(var i = 0; i < obj.length; i++) collectItems(obj[i], out, depth + 1);
      return;
    }
    if(typeof obj === 'object'){
      // Shapes seen in the wild: {id, author:{uniqueId,nickname}, video, desc},
      // {aweme_id, author:{unique_id,nickname}, ...}, {itemId, author:"name"}.
      var iid = obj.id || obj.aweme_id || obj.itemId || obj.videoId;
      var auObj = (obj.author && typeof obj.author === 'object') ? obj.author : null;
      var au = auObj ? (auObj.uniqueId || auObj.unique_id || auObj.nickname)
                     : (typeof obj.author === 'string' ? obj.author : null);
      var desc = obj.desc || obj.title || obj.caption || '';
      if(iid && au && (obj.video || desc)){
        out.push({ id: String(iid), author: String(au),
                   nick: auObj ? String(auObj.nickname || '') : '',
                   dur: (obj.video && obj.video.duration) || obj.duration || 0,
                   desc: String(desc) });
      }
      for(var k in obj){
        if(k === 'video' || k === 'author' || k === 'stats' || k === 'music') continue;
        collectItems(obj[k], out, depth + 1);
      }
    }
  }
  function mergeItems(list){
    window.__yoinkItems = window.__yoinkItems || [];
    var seen = {};
    window.__yoinkItems.forEach(function(it){ seen[it.id] = 1; });
    list.forEach(function(it){
      if(/^\d{6,}$/.test(it.id) && !seen[it.id]){
        seen[it.id] = 1; window.__yoinkItems.push(it);
      }
    });
    if(window.__yoinkItems.length > 300)
      window.__yoinkItems = window.__yoinkItems.slice(-300);
  }
  try {
    if(/tiktok/.test(host) && !window.__yoinkHook){
      window.__yoinkHook = 1;
      var cap = function(t){
        try { var out = []; collectItems(JSON.parse(t), out, 0); mergeItems(out); }
        catch(e){}
      };
      if(window.fetch){
        var origFetch = window.fetch;
        window.fetch = function(){
          var p = origFetch.apply(this, arguments);
          try {
            var u = String((arguments[0] && arguments[0].url) || arguments[0] || '');
            if(/item_list|recommend|\/feed|discover/.test(u))
              p.then(function(r){ try { r.clone().text().then(cap); } catch(e){} });
          } catch(e){}
          return p;
        };
      }
      if(window.XMLHttpRequest){
        var origOpen = XMLHttpRequest.prototype.open;
        var origSend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function(m, u){
          this.__yoinkUrl = String(u || '');
          return origOpen.apply(this, arguments);
        };
        XMLHttpRequest.prototype.send = function(){
          try {
            if(/item_list|recommend|\/feed|discover/.test(this.__yoinkUrl || '')){
              var xhr = this;
              xhr.addEventListener('load', function(){
                try { cap(xhr.responseText); } catch(e){}
              });
            }
          } catch(e){}
          return origSend.apply(this, arguments);
        };
      }
    }
  } catch(e){}
  function scriptItems(){
    var key = location.pathname;
    if(window.__yoinkScriptKey === key && window.__yoinkScriptItems)
      return window.__yoinkScriptItems;
    var out = [];
    ['__UNIVERSAL_DATA_FOR_REHYDRATION__', 'SIGI_STATE'].forEach(function(id){
      try {
        var el = document.getElementById(id);
        if(el && el.textContent) collectItems(JSON.parse(el.textContent), out, 0);
      } catch(e){}
    });
    try {
      var scripts = document.querySelectorAll('script[type="application/json"]');
      for(var si = 0; si < scripts.length && out.length < 600; si++){
        var tx = scripts[si].textContent || '';
        if(tx.length > 200 && tx.length < 3000000 &&
           (tx.indexOf('uniqueId') >= 0 || tx.indexOf('aweme') >= 0)){
          try { collectItems(JSON.parse(tx), out, 0); } catch(e){}
        }
      }
    } catch(e){}
    window.__yoinkScriptKey = key;
    window.__yoinkScriptItems = out;
    return out;
  }
  function visibleArea(r){
    var w = Math.max(0, Math.min(r.right, innerWidth) - Math.max(r.left, 0));
    var h = Math.max(0, Math.min(r.bottom, innerHeight) - Math.max(r.top, 0));
    return w * h;
  }
  var vids = Array.prototype.slice.call(document.querySelectorAll('video'));
  var best = null, bestScore = -1, present = false, playing = false;
  vids.forEach(function(v){
    var a = visibleArea(v.getBoundingClientRect());
    if(a > 2000){
      present = true;
      if(!v.paused && !v.ended) playing = true;
      var score = a + ((!v.paused && !v.ended) ? 1e12 : 0);
      if(score > bestScore){ bestScore = score; best = v; }
    }
  });
  var url = null;
  if(best){
    var br = best.getBoundingClientRect();
    var bcy = (br.top + br.bottom) / 2;
    // 1) The feed card containing the playing video: any video anchor or
    //    id-bearing attribute inside the card, no distance guessing.
    var card = null;
    try {
      card = best.closest('article[data-e2e="recommend-list-item-container"],' +
        '[data-e2e="recommend-list-item-container"],' +
        '[data-e2e="recommend-list-item"],section[id^="media-card-"]');
    } catch(e){}
    if(card && /tiktok/.test(host)){
      var cas = card.querySelectorAll('a[href]');
      for(var ci = 0; ci < cas.length && !url; ci++) url = match(cas[ci].href);
      if(!url){
        var els = [card].concat(Array.prototype.slice.call(
          card.querySelectorAll('[id],[data-video-id],[data-id]')));
        for(var ei = 0; ei < els.length && !url; ei++){
          var cand = [els[ei].id, els[ei].getAttribute('data-video-id'),
                      els[ei].getAttribute('data-id')];
          for(var cj = 0; cj < cand.length && !url; cj++){
            var cm = cand[cj] && String(cand[cj]).match(/(\d{15,})/);
            if(cm) url = 'https://www.tiktok.com/video/' + cm[1];
          }
        }
      }
    }
    // 2) Ancestor walk (root feed / other sites): nearest matching anchor.
    var node = best;
    for(var i = 0; i < 14 && node && !url; i++){
      if(node.tagName === 'A') url = match(node.href);
      if(!url && node.querySelectorAll && node.getBoundingClientRect &&
         node.getBoundingClientRect().height < innerHeight * 2.2){
        var as = node.querySelectorAll('a[href]');
        var bd = 1e18;
        for(var j = 0; j < as.length; j++){
          var u = match(as[j].href); if(!u) continue;
          var r = as[j].getBoundingClientRect();
          var d = Math.abs((r.top + r.bottom) / 2 - bcy);
          if(d < innerHeight * 1.2 && d < bd){ bd = d; url = u; }
        }
      }
      if(!url && node.attributes){
        for(var k = 0; k < node.attributes.length && !url; k++){
          var val = node.attributes[k].value;
          var m = val && val.match(/\/(?:video|photo)\/(\d{6,})/);
          if(m && /tiktok/.test(host)) url = 'https://www.tiktok.com/video/' + m[1];
        }
      }
      node = node.parentElement;
    }
    // 3) TikTok JSON match. The card shows the author NICKNAME
    //    ("Duranto Official"), not the @uniqueId, and the caption is
    //    truncated with hashtags/emoji -- so match loosely: uniqueId,
    //    nickname, caption token overlap and duration, scored.
    if(!url && /tiktok/.test(host)){
      // Scope: widest ancestor still about one card tall that carries text.
      var scope = card, node2 = best.parentElement;
      for(var up = 0; up < 9 && node2; up++){
        var nr = node2.getBoundingClientRect ? node2.getBoundingClientRect() : null;
        var nt = node2.innerText || node2.textContent || '';
        if(nr && nr.height < innerHeight * 2.2 && nt.replace(/\s+/g,' ').trim().length > 20)
          scope = node2;
        node2 = node2.parentElement;
      }
      var author = null, cardText = '';
      if(scope){
        cardText = scope.innerText || scope.textContent || '';
        var aas = scope.querySelectorAll ? scope.querySelectorAll('a[href]') : [];
        for(var ai = 0; ai < aas.length && !author; ai++){
          var am = (aas[ai].getAttribute('href') || '')
            .match(/\/@([A-Za-z0-9._]+)(?:[/?#]|$)/);
          if(am) author = am[1];
        }
        if(!author){
          var tm = cardText.match(/@([A-Za-z0-9._]{2,})/);
          if(tm) author = tm[1];
        }
      }
      var norm = function(s){
        return String(s || '').toLowerCase()
          .replace(/[^a-z0-9\u0980-\u09ff ]+/g, ' ')
          .replace(/\s+/g, ' ').trim();
      };
      var cardNorm = norm(cardText);
      var items = scriptItems().concat(window.__yoinkItems || []);
      var dur = best.duration || 0;
      var scored = [];
      items.forEach(function(it){
        var s = 0;
        if(author && it.author.toLowerCase() === author.toLowerCase()) s += 3;
        var nick = norm(it.nick);
        if(nick.length >= 3 && cardNorm.indexOf(nick) >= 0) s += 3;
        if(dur > 0 && it.dur > 0){
          var dd = Math.abs(it.dur - dur);
          if(dd <= 2.5) s += 2; else if(dd <= 5) s += 1;
        }
        var toks = norm(it.desc).split(' ').filter(function(w){
          return w.length >= 3 && w.charAt(0) !== '#';
        });
        if(toks.length){
          var hit = 0;
          toks.forEach(function(w){ if(cardNorm.indexOf(w) >= 0) hit++; });
          if(hit >= 3 && hit / toks.length >= 0.5) s += 4;
          else if(hit >= 2) s += 2;
          else if(hit === 1 && toks.length <= 2) s += 1;
        }
        if(s > 0) scored.push({ it: it, s: s });
      });
      scored.sort(function(x, y){ return y.s - x.s; });
      if(scored.length){
        var top = scored[0];
        var margin = scored.length === 1 ? 99 : top.s - scored[1].s;
        // Accept a clear winner; never guess between near-ties.
        if(top.s >= 6 && margin >= 2 || top.s >= 4 && margin >= 3 ||
           top.s === 3 && margin >= 3)
          url = 'https://www.tiktok.com/@' + top.it.author + '/video/' + top.it.id;
      }
    }
    // 4) Playing video's own src sometimes carries the id.
    if(!url && /tiktok/.test(host)){
      var src = best.currentSrc || best.src || '';
      var sm = String(src).match(/\/(?:video|aweme)\/(\d{15,})/);
      if(sm) url = 'https://www.tiktok.com/video/' + sm[1];
    }
  }
  if(!url){
    var anchors = Array.prototype.slice.call(document.querySelectorAll('a[href]'));
    var bd2 = 1e18;
    anchors.forEach(function(a){
      var u = match(a.href); if(!u) return;
      var r = a.getBoundingClientRect();
      if(visibleArea(r) <= 0) return;
      var d = Math.abs((r.top + r.bottom) / 2 - innerHeight / 2);
      if(d < bd2){ bd2 = d; url = u; }
    });
  }
  if(!url){
    var c = document.querySelector('link[rel="canonical"]');
    url = c ? match(c.href) : null;
  }
  if(!url){
    var o = document.querySelector('meta[property="og:url"]');
    url = o ? match(o.getAttribute('content')) : null;
  }
  return (url || '') + '|' + (present ? '1' : '0') + '|' + (playing ? '1' : '0');
})()
""".trimIndent()

private fun extractFeedVideo(view: WebView, onResult: (String?, Boolean) -> Unit) {
    runCatching {
        view.evaluateJavascript(FEED_EXTRACT_JS) { raw ->
            val text = runCatching {
                JSONTokener(raw ?: "null").nextValue() as? String
            }.getOrNull().orEmpty()
            val parts = text.split("|")
            val url = parts.getOrNull(0)?.takeIf { it.isNotBlank() && isVideoPage(it) }
            val present = parts.getOrNull(1) == "1" || parts.getOrNull(2) == "1"
            onResult(url, present)
        }
    }.onFailure { onResult(null, false) }
}

/**
 * In-app browser (beta.11): browse YouTube/Facebook/TikTok/Instagram inside
 * Yoink; on a video page the Download button sends the current URL into the
 * normal configure-first download sheet.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    onBack: () -> Unit,
    onDownloadUrl: (String) -> Unit
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(SITES[0].url) }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var feedVideoUrl by remember { mutableStateOf<String?>(null) }
    var feedVideoPresent by remember { mutableStateOf(false) }
    var feedExtractFailed by remember { mutableStateOf(false) }
    val latestUrl by rememberUpdatedState(currentUrl)

    // Feed pages keep the URL at the root while videos play (TikTok), so
    // poll the page lightly for the visible video's real URL; this also
    // follows scrolling to the next video.
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        while (true) {
            val url = latestUrl
            if (!isVideoPage(url) && isFeedHost(url)) {
                extractFeedVideo(view) { found, present ->
                    if (latestUrl == url) {
                        feedVideoUrl = found
                        feedVideoPresent = present
                        if (found != null) feedExtractFailed = false
                    }
                }
            } else {
                feedVideoUrl = null
                feedVideoPresent = false
            }
            delay(1200)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
        }
    }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(R.string.b11_browser_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            currentUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            val view = webView
                            if (view != null && view.canGoBack()) view.goBack() else onBack()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { webView?.loadUrl(SITES[0].url) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Home,
                            contentDescription = stringResource(R.string.nav_home)
                        )
                    }
                    IconButton(
                        onClick = { webView?.reload() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.b11_reload)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SITES.forEach { site ->
                    FilterChip(
                        selected = currentUrl.contains(
                            site.url.substringAfter("://").substringBefore(".")
                                .removePrefix("m").ifBlank { "youtube" },
                            ignoreCase = true
                        ) || currentUrl.startsWith(site.url),
                        onClick = { webView?.loadUrl(site.url) },
                        label = { Text(site.label) }
                    )
                }
            }
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val url = request?.url?.toString() ?: return false
                                    // Keep web pages inside Yoink; let other
                                    // schemes (intent:, market:) fall through.
                                    return !(url.startsWith("http://") || url.startsWith("https://"))
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: Bitmap?
                                ) {
                                    if (url != null && url != currentUrl) {
                                        currentUrl = url
                                        feedVideoUrl = null
                                        feedVideoPresent = false
                                        feedExtractFailed = false
                                    }
                                    canGoBack = view?.canGoBack() == true
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean
                                ) {
                                    if (url != null) currentUrl = url
                                    canGoBack = view?.canGoBack() == true
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            loadUrl(SITES[0].url)
                            webView = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            val videoPage = isVideoPage(currentUrl)
            val downloadEnabled = videoPage || feedVideoUrl != null || feedVideoPresent
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (feedExtractFailed && !videoPage && feedVideoUrl == null) {
                    Text(
                        stringResource(R.string.b11_browser_feed_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(8.dp))
                } else if (!downloadEnabled) {
                    Text(
                        stringResource(R.string.b11_browser_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = {
                        when {
                            videoPage -> onDownloadUrl(currentUrl)
                            feedVideoUrl != null -> onDownloadUrl(feedVideoUrl!!)
                            else -> {
                                // A video is on screen but its URL was not
                                // found yet: try once more right now.
                                val view = webView
                                if (view == null) {
                                    feedExtractFailed = true
                                } else {
                                    extractFeedVideo(view) { found, _ ->
                                        if (found != null) {
                                            feedVideoUrl = found
                                            feedExtractFailed = false
                                            onDownloadUrl(found)
                                        } else {
                                            feedExtractFailed = true
                                        }
                                    }
                                }
                            }
                        }
                    },
                    enabled = downloadEnabled,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.b11_browser_download))
                }
            }
        }
    }
}
