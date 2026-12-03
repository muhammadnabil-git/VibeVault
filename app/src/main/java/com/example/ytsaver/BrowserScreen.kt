package com.example.ytsaver

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Environment
import android.os.Message
import android.os.SystemClock
import android.webkit.JavascriptInterface
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.rememberCoroutineScope
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

private const val SEARCH_URL = "https://www.google.com/search?q="
private const val MINI_VIDEO_MODE_JS = """(function(){
    var videos=Array.from(document.querySelectorAll('video'));
    var active=videos.find(function(v){return v.dataset.vvMini;})||videos.find(function(v){return !v.paused&&!v.ended;})||videos.find(function(v){return !v.ended&&v.readyState>0;});
    var player=document.querySelector('.html5-video-player');
    var frame=Array.from(document.querySelectorAll('iframe')).find(function(f){return /youtube(-nocookie)?\.com\/embed/.test(f.src);});
    if(!active&&!player&&!frame)return;
    videos.forEach(function(v){delete v.dataset.vvMini;});
    if(active)active.dataset.vvMini='1';
    var s=document.getElementById('__vv_mini_video_style');
    if(!s){s=document.createElement('style');s.id='__vv_mini_video_style';document.head.appendChild(s);}
    s.textContent='html,body{width:100%!important;height:100%!important;margin:0!important;overflow:hidden!important;background:#000!important}body *{visibility:hidden!important}.html5-video-player{display:block!important;visibility:visible!important;position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;background:#000!important;z-index:2147483647!important}.html5-video-player *,video[data-vv-mini="1"]{visibility:visible!important}.html5-video-player video{position:absolute!important;inset:0!important;width:100%!important;height:100%!important;object-fit:contain!important}.html5-video-player iframe,iframe[src*="youtube.com/embed"],iframe[src*="youtube-nocookie.com/embed"]{display:block!important;visibility:visible!important;position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;object-fit:contain!important;background:#000!important;z-index:2147483647!important}video[data-vv-mini="1"]{display:block!important;visibility:visible!important;position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;object-fit:contain!important;background:#000!important;z-index:2147483647!important}';
})()"""
/**
 * The page must not think it was hidden when the app moves into the PiP window (YouTube pauses itself then).
 * Installed before the page's own scripts run, so these listeners fire first and can stop the page's own ones.
 */
private const val PIP_GUARD_JS = """(function(){
    if(window.__vvPipGuard)return;
    var g=window.__vvPipGuard={on:true,userPause:false};
    function spoof(name,val){
        try{
            var d=Object.getOwnPropertyDescriptor(Document.prototype,name);
            Object.defineProperty(document,name,{get:function(){return g.on?val:(d&&d.get?d.get.call(document):val);},configurable:true});
        }catch(e){}
    }
    spoof('hidden',false);spoof('visibilityState','visible');spoof('webkitHidden',false);spoof('webkitVisibilityState','visible');
    try{var hf=document.hasFocus;document.hasFocus=function(){return g.on?true:hf.call(document);};}catch(e){}
    ['visibilitychange','webkitvisibilitychange','pagehide','freeze','blur'].forEach(function(t){
        document.addEventListener(t,function(e){if(g.on)e.stopImmediatePropagation();},true);
        window.addEventListener(t,function(e){if(g.on)e.stopImmediatePropagation();},true);
    });
})()"""
private const val SOFT_PAUSE_BROWSER_JS = """(function(){
    if(window.__vvPipGuard)window.__vvPipGuard.userPause=true;
    var p=document.querySelector('.html5-video-player');
    try{if(p&&typeof p.pauseVideo==='function')p.pauseVideo();}catch(e){}
    document.querySelectorAll('video').forEach(function(v){try{v.pause();}catch(e){}});
})()"""
private const val RESTORE_VIDEO_MODE_JS = """(function(){
    var s=document.getElementById('__vv_mini_video_style');
    if(s)s.remove();
    document.querySelectorAll('video[data-vv-mini]').forEach(function(v){delete v.dataset.vvMini;});
})()"""
private const val BROWSER_PLAYBACK_STATE_JS = """(function(){
    var player=document.querySelector('.html5-video-player');
    try{if(player&&typeof player.getPlayerState==='function'&&player.getPlayerState()===1)return true;}catch(e){}
    var videos=Array.from(document.querySelectorAll('video'));
    var video=videos.find(function(v){return !v.paused&&!v.ended;})||document.querySelector('video[data-vv-mini]')||videos.find(function(v){return !v.ended;});
    return !!(video&&!video.paused&&!video.ended);
})()"""
private const val BROWSER_POSITION_JS = """(function(){
    var player=document.querySelector('.html5-video-player');
    var video=document.querySelector('video[data-vv-mini]')||Array.from(document.querySelectorAll('video')).find(function(v){return !v.ended;});
    var position=0,duration=0;
    try{if(player&&typeof player.getCurrentTime==='function')position=player.getCurrentTime();}catch(e){}
    try{if(player&&typeof player.getDuration==='function')duration=player.getDuration();}catch(e){}
    if(video){if(!position)position=video.currentTime||0;if(!duration&&isFinite(video.duration))duration=video.duration;}
    return Math.floor(position*1000)+','+Math.floor(duration*1000);
})()"""
private const val ENSURE_YOUTUBE_AUDIO_JS = """(function(){
    var host=location.hostname.toLowerCase();
    if(host!=='youtube.com'&&!host.endsWith('.youtube.com')&&host!=='youtu.be')return;
    var player=document.querySelector('.html5-video-player');
    try{if(player&&typeof player.unMute==='function')player.unMute();if(player&&typeof player.setVolume==='function')player.setVolume(100);}catch(e){}
    document.querySelectorAll('video').forEach(function(v){try{v.muted=false;if(v.volume===0)v.volume=1;}catch(e){}});
})()"""
private const val RESUME_BROWSER_VIDEO_JS = """(function(){
    var player=document.querySelector('.html5-video-player');
    var host=location.hostname.toLowerCase();
    if(host==='youtube.com'||host.endsWith('.youtube.com')||host==='youtu.be'){
        try{if(player&&typeof player.unMute==='function')player.unMute();if(player&&typeof player.setVolume==='function')player.setVolume(100);}catch(e){}
        document.querySelectorAll('video').forEach(function(v){try{v.muted=false;if(v.volume===0)v.volume=1;}catch(e){}});
    }
    try{if(player&&typeof player.playVideo==='function'){player.playVideo();return;}}catch(e){}
    var video=document.querySelector('video[data-vv-mini]')||Array.from(document.querySelectorAll('video')).find(function(v){return !v.ended;});
    if(video&&video.paused){var result=video.play();if(result&&result.catch)result.catch(function(){});return;}
    var frame=document.querySelector('iframe[src*="youtube.com/embed"],iframe[src*="youtube-nocookie.com/embed"]');
    if(frame)frame.contentWindow.postMessage(JSON.stringify({event:'command',func:'playVideo',args:''}),'*');
})()"""
private const val AUTO_PLAY_HTML5_VIDEO_JS = """(function(){
    var videos=Array.from(document.querySelectorAll('video')).filter(function(v){
        var r=v.getBoundingClientRect();
        return r.width>0&&r.height>0&&v.readyState>=2&&!v.ended;
    });
    var video=videos.find(function(v){return !v.paused;})||videos[0];
    if(video&&video.paused){
        var result=video.play();
        if(result&&result.catch)result.catch(function(){});
    }
    var frame=document.querySelector('iframe[src*="youtube.com/embed"],iframe[src*="youtube-nocookie.com/embed"]');
    if(frame)frame.contentWindow.postMessage(JSON.stringify({event:'command',func:'playVideo',args:''}),'*');
})()"""

internal fun isYouTubeVideoPage(url: String): Boolean {
    if (!FeedLoader.isYouTubeSource(url)) return false
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val path = uri.path.orEmpty()
    val hasVideoId = uri.rawQuery.orEmpty().split('&').any {
        it.substringBefore('=') == "v" && it.substringAfter('=', "").isNotBlank()
    }
    return (path == "/watch" && hasVideoId) ||
        path.startsWith("/shorts/") ||
        path.startsWith("/live/") ||
        path.startsWith("/embed/") ||
        (uri.host.orEmpty().endsWith("youtu.be") && path.length > 1)
}

private fun ensureYouTubeAudio(web: WebView, pageUrl: String?) {
    if (!FeedLoader.isYouTubeSource(pageUrl.orEmpty())) return
    web.evaluateJavascript(ENSURE_YOUTUBE_AUDIO_JS, null)
    web.postDelayed({
        if (FeedLoader.isYouTubeSource(web.url.orEmpty())) {
            web.evaluateJavascript(ENSURE_YOUTUBE_AUDIO_JS, null)
        }
    }, 500L)
}
private const val ACTIVE_BROWSER_VIDEO_JS = """(function(){
    var videos=Array.from(document.querySelectorAll('video'));
    var active=videos.find(function(v){return !v.paused&&!v.ended;});
    if(active){videos.forEach(function(v){delete v.dataset.vvMini;});active.dataset.vvMini='1';return true;}
    return (function(){var p=document.querySelector('.html5-video-player');try{if(p&&typeof p.getPlayerState==='function')return p.getPlayerState()===1;}catch(e){}return !!document.querySelector('.html5-video-player .ytp-play-button[title^="Pause"],.html5-video-player .ytp-play-button[aria-label^="Pause"]');})();
})()"""
private const val PAUSE_BROWSER_MEDIA_JS = """(function(){
    document.querySelectorAll('video,audio').forEach(function(media){
        try{media.pause();media.removeAttribute('src');media.querySelectorAll('source').forEach(function(source){source.remove();});media.load();}catch(e){}
    });
    document.querySelectorAll('iframe').forEach(function(frame){
        try{frame.contentWindow.postMessage(JSON.stringify({event:'command',func:'stopVideo',args:''}),'*');}catch(e){}
        try{frame.contentWindow.postMessage(JSON.stringify({method:'pause'}),'*');}catch(e){}
        frame.src='about:blank';
    });
    window.stop();
})()"""

internal enum class BrowserPipAction { PREVIOUS, TOGGLE, NEXT, SEEK_BACK, SEEK_FORWARD, STOP }

internal fun browserVideoPlayingAfterPoll(
    reportedPlaying: Boolean,
    miniMode: Boolean,
    wasPlaying: Boolean,
    transitionGraceActive: Boolean,
): Boolean = reportedPlaying || (miniMode && transitionGraceActive && wasPlaying)

internal fun shouldHandoffBrowserVideo(videoPlaying: Boolean, miniMode: Boolean, userPaused: Boolean): Boolean =
    !userPaused && (videoPlaying || miniMode)

internal fun interface BrowserPipActionHandler {
    fun perform(action: BrowserPipAction)
}

internal object BrowserPipActionBridge {
    @Volatile private var handler: BrowserPipActionHandler? = null
    @Volatile private var pipEntered: ((Boolean) -> Unit)? = null
    @Volatile private var silence: (() -> Unit)? = null
    @Volatile private var softPause: (() -> Unit)? = null
    @Volatile private var restore: ((Long) -> Unit)? = null

    fun register(
        actionHandler: BrowserPipActionHandler,
        onPipEntered: (Boolean) -> Unit,
        onSilence: (() -> Unit)? = null,
        onSoftPause: (() -> Unit)? = null,
        onRestore: ((Long) -> Unit)? = null,
    ) {
        handler = actionHandler
        pipEntered = onPipEntered
        silence = onSilence
        softPause = onSoftPause
        restore = onRestore
    }

    /** The page's own video must not start/stop in the PiP window while the internal player is being prepared. */
    fun softPauseBrowserForPip() {
        softPause?.invoke()
    }

    /** The video now plays in the internal player: the page must stop its own copy, or the two fight over audio focus. */
    fun silenceBrowserMedia() {
        silence?.invoke()
    }

    fun restoreBrowserMedia(positionMs: Long) {
        restore?.invoke(positionMs.coerceAtLeast(0L))
    }

    fun unregister(actionHandler: BrowserPipActionHandler) {
        if (handler === actionHandler) {
            handler = null
            pipEntered = null
            silence = null
            softPause = null
            restore = null
        }
    }

    fun dispatch(action: BrowserPipAction) {
        handler?.perform(action)
    }

    fun onPictureInPictureEntered(wasPlaying: Boolean) {
        pipEntered?.invoke(wasPlaying)
    }
}

// ---------------------------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------------------------

/** Whatever was typed in the address bar becomes a page: a full link, a bare domain, or a web search. */
internal fun addressToUrl(input: String): String {
    val t = input.trim()
    if (t.isEmpty()) return ""
    if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(t)) return t
    val looksLikeSite = !t.contains(' ') && !t.endsWith('.') && (t.contains('.') || t.startsWith("localhost"))
    return if (looksLikeSite) "https://$t" else SEARCH_URL + URLEncoder.encode(t, "UTF-8")
}

/** Sent with every page load, like a normal browser does. */
private fun pageHeaders(): Map<String, String> =
    mapOf("Accept-Language" to (java.util.Locale.getDefault().toLanguageTag() + ",en;q=0.8"))

private fun normalizedPageUrl(url: String): String? {
    val uri = try {
        URI(url)
    } catch (_: java.net.URISyntaxException) {
        return null
    }
    val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT) ?: return null
    val host = uri.host?.lowercase(java.util.Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val port = when {
        uri.port < 0 -> ""
        scheme == "https" && uri.port == 443 -> ""
        scheme == "http" && uri.port == 80 -> ""
        else -> ":${uri.port}"
    }
    val path = uri.rawPath.orEmpty().trimEnd('/').ifEmpty { "/" }
    val query = uri.rawQuery?.let { "?$it" }.orEmpty()
    return "$scheme://$host$port$path$query"
}

internal fun isSameMainFrameUrl(pageUrl: String, failedUrl: String): Boolean {
    val page = normalizedPageUrl(pageUrl) ?: return false
    return page == normalizedPageUrl(failedUrl)
}

private val GOOGLE_REDIRECT_HOST = Regex("""^google\.[a-z]{2,3}(?:\.[a-z]{2})?$""")

internal fun googleRedirectTarget(url: String): String? {
    val wrapper = runCatching { URI(url) }.getOrNull() ?: return null
    val host = wrapper.host?.lowercase(java.util.Locale.ROOT)?.removePrefix("www.") ?: return null
    if (wrapper.rawUserInfo != null || !GOOGLE_REDIRECT_HOST.matches(host)) return null
    if (wrapper.rawPath != "/url" && wrapper.rawPath != "/url/") return null

    val params = wrapper.rawQuery.orEmpty().split('&').mapNotNull { part ->
        val pair = part.split('=', limit = 2)
        val name = runCatching { URLDecoder.decode(pair[0], "UTF-8") }.getOrNull() ?: return@mapNotNull null
        val value = pair.getOrNull(1)?.let {
            runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull()
        }
        name to value
    }
    return listOf("q", "url", "u").firstNotNullOfOrNull { key ->
        val target = params.firstOrNull { it.first == key }?.second ?: return@firstNotNullOfOrNull null
        val destination = runCatching { URI(target) }.getOrNull() ?: return@firstNotNullOfOrNull null
        target.takeIf {
            (destination.scheme.equals("https", ignoreCase = true) ||
                destination.scheme.equals("http", ignoreCase = true)) &&
                !destination.host.isNullOrBlank() &&
                destination.rawUserInfo == null
        }
    }
}

private const val MOBILE_VIEWPORT_JS =
    "(function(){var m=document.querySelector('meta[name=viewport]');" +
        "if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}" +
        "m.setAttribute('content','width=device-width,initial-scale=1,viewport-fit=cover');})();"

/** Sites whose pages are mainly a video player: these are pinned to the screen width (no zoom-out, no side gaps). */
internal fun isVideoSite(url: String): Boolean {
    val h = hostOf(url).substringBefore(':').removePrefix("www.").removePrefix("m.")
    return h == "youtube.com" || h.endsWith(".youtube.com") || h == "youtu.be" ||
        h == "youtube-nocookie.com" || h == "dailymotion.com" || h == "vimeo.com"
}

/**
 * Makes a video page fill the screen width edge to edge: the viewport is locked to the device width at scale 1,
 * nothing may overflow sideways (one element a pixel too wide makes WebView zoom the whole page out and leaves
 * gaps beside the player), and the page is told to re-measure its player.
 */
private const val VIDEO_FIT_JS =
    "(function(){var m=document.querySelector('meta[name=viewport]');" +
        "if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}" +
        "m.setAttribute('content','width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover');" +
        "if(!document.getElementById('vv-fit')){var s=document.createElement('style');s.id='vv-fit';" +
        "s.textContent='html,body{overflow-x:clip!important;max-width:100%!important}';" +
        "(document.head||document.documentElement).appendChild(s);}" +
        "window.dispatchEvent(new Event('resize'));})();"

/**
 * Keeps the video player of a video page full width and 16:9 in the normal page (description / comments panel
 * open, scrolled, after rotation), exactly like the phone's own browser.
 *
 *  - NORMAL PAGE: the real <video> and the boxes around it are pinned to screen width x 9/16. That can make the
 *    player taller than the space the page reserved for it, so the script finds where the page's real content
 *    (the title text) starts and pushes that content down so it begins just under the video: nothing is hidden and
 *    no extra empty space is added. It measures the real text, not the page's wrapper boxes, because a wrapper
 *    can contain its own invisible spacer.
 *  - STICKY BARS: a sticky bar (the "All / From channel / Related" chips) that ends up on top of the video when the
 *    page is scrolled is moved to stick right under the video instead.
 *  - FULLSCREEN: every pin is removed (they used to squeeze the fullscreen video into a small box), the page is
 *    told to re-measure, and the video is forced to the full screen.
 *
 * Kotlin sets window.__vvFsOn while the native fullscreen view is shown, so this also works when the page does
 * not report document.fullscreenElement. Safe to run many times.
 */
private val PLAYER_FIT_JS = """
;(function(){
if(window.__vvFit){window.__vvFit();return;}
var root=document.head||document.documentElement;
function mk(id){var s=document.createElement('style');s.id=id;root.appendChild(s);return s;}
var st=mk('vv-player-fit');
var st2=mk('vv-player-shift');
var st3=mk('vv-player-fs');
var st4=mk('vv-player-bars');
var marked=[];
var shiftEl=null;
var bars=[];
var wasFs=false;
var timer=null;
var heavyTimer=null;
var lastHeavy=0;
function isFs(){return !!(window.__vvFsOn||document.fullscreenElement||document.webkitFullscreenElement);}
function setCss(el,css){if(el.textContent!==css)el.textContent=css;}
function clearMarks(list,attr){for(var i=0;i<list.length;i++)list[i].removeAttribute(attr);list.length=0;}
function kick(){try{window.dispatchEvent(new Event('resize'));}catch(x){}}
function clearShift(){if(shiftEl){shiftEl.removeAttribute('data-vvs');shiftEl=null;}setCss(st2,'');}
function clearBars(){for(var i=0;i<bars.length;i++)bars[i].removeAttribute('data-vvb');bars.length=0;setCss(st4,'');}
function pinnedAncestor(el){
var a=el;
while(a&&a!==document.body&&a!==document.documentElement){
var p=getComputedStyle(a).position;
if(p==='fixed'||p==='sticky')return a;
a=a.parentElement;
}
return null;
}
function scrollerOf(el){
var a=el.parentElement;
while(a&&a!==document.body&&a!==document.documentElement){
var cs=getComputedStyle(a);
if((cs.overflowY==='auto'||cs.overflowY==='scroll')&&a.scrollHeight>a.clientHeight+1)return a;
a=a.parentElement;
}
return null;
}
function portTop(el){
var a=el.parentElement;
while(a&&a!==document.body&&a!==document.documentElement){
var o=getComputedStyle(a).overflowY;
if(o==='auto'||o==='scroll'||o==='hidden'||o==='clip'||o==='overlay')return a.getBoundingClientRect().top+a.clientTop;
a=a.parentElement;
}
return 0;
}
function firstContent(v,outer){
var tw=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,null);
tw.currentNode=v;
var vw=window.innerWidth||document.documentElement.clientWidth;
var n=0,node;
while((node=tw.nextNode())&&n<800){
n++;
var t=node.nodeValue;
if(!t||!t.trim())continue;
var el=node.parentElement;
if(!el||outer.contains(el))continue;
var tg=el.tagName;
if(tg==='SCRIPT'||tg==='STYLE'||tg==='NOSCRIPT'||tg==='TEMPLATE')continue;
var r=el.getBoundingClientRect();
if(r.width<=0||r.height<=0||r.right<=0||r.left>=vw)continue;
var cs=getComputedStyle(el);
if(cs.visibility==='hidden'||cs.opacity==='0'||cs.display==='none')continue;
if(pinnedAncestor(el))continue;
return el;
}
return null;
}
function shiftBelow(v,outer){
var el=firstContent(v,outer);
if(!el)return;
var A=outer.parentElement;
while(A&&!A.contains(el))A=A.parentElement;
if(!A)return;
var ch=el;
while(ch&&ch.parentElement!==A)ch=ch.parentElement;
if(!ch||ch===outer)return;
var sy=window.pageYOffset||(document.scrollingElement&&document.scrollingElement.scrollTop)||0;
if(sy>1)return;
var sc=scrollerOf(ch);
if(sc&&sc.scrollTop>1)return;
clearShift();
var bottom=v.getBoundingClientRect().bottom;
var top=el.getBoundingClientRect().top;
var need=Math.ceil(bottom+8-top);
if(need>1&&need<2000){
var mt=parseFloat(getComputedStyle(ch).marginTop)||0;
ch.setAttribute('data-vvs','1');shiftEl=ch;
setCss(st2,'[data-vvs]{margin-top:'+(mt+need)+'px!important}');
}
}
function fixBars(v,outer){
var vr=v.getBoundingClientRect();
if(vr.height<=0||!document.elementsFromPoint)return;
var x=Math.round(vr.left+vr.width/2);
var y=Math.round(vr.top+Math.min(10,vr.height/4));
var list=document.elementsFromPoint(x,y);
var ih=window.innerHeight||0;
for(var i=0;i<list.length;i++){
var el=list[i];
if(el===v||outer.contains(el)||el.contains(v))continue;
var a=pinnedAncestor(el);
if(!a||outer.contains(a)||a.contains(v))continue;
if(getComputedStyle(a).position!=='sticky')continue;
if(ih&&a.getBoundingClientRect().height>ih*0.35)continue;
if(bars.indexOf(a)<0){a.setAttribute('data-vvb',String(bars.length));bars.push(a);}
break;
}
}
function applyBars(vr){
var css='';
if(vr.bottom>0){
for(var i=0;i<bars.length;i++){
var b=bars[i];
if(!b.isConnected)continue;
var top=Math.max(0,Math.round(vr.bottom-portTop(b)));
css+='[data-vvb="'+i+'"]{top:'+top+'px!important}';
}
}
setCss(st4,css);
}
function heavy(v,outer){
var t=Date.now();
if(t-lastHeavy<250){
if(!heavyTimer)heavyTimer=setTimeout(function(){heavyTimer=null;fit();},260);
return;
}
lastHeavy=t;
try{shiftBelow(v,outer);}catch(x){}
try{fixBars(v,outer);}catch(x){}
}
function fit(){try{
if(isFs()){
if(!wasFs){
wasFs=true;
clearMarks(marked,'data-vvp');clearShift();clearBars();
setCss(st,'');
setTimeout(kick,80);setTimeout(kick,400);
}
setCss(st3,'video{left:0!important;top:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;transform:none!important;object-fit:contain!important}');
return;
}
if(wasFs){wasFs=false;setCss(st3,'');setTimeout(kick,80);}
var v=document.querySelector('video');
if(!v){clearShift();clearBars();return;}
var w=document.documentElement.clientWidth||window.innerWidth;if(!w)return;
var ih=window.innerHeight||0;var h=Math.round(w*9/16);if(ih&&h>ih)h=ih;
clearMarks(marked,'data-vvp');
var e=v,n=0;
while(e&&e!==document.body&&e!==document.documentElement&&n<12){
e.setAttribute('data-vvp','1');marked.push(e);n++;
var p=e.parentElement;
if(!p||p===document.body||p===document.documentElement)break;
if(ih&&p.getBoundingClientRect().height>ih*0.7)break;
e=p;
}
var css='[data-vvp]{width:100vw!important;max-width:100vw!important;min-width:0!important;height:'+h+'px!important;min-height:'+h+'px!important;max-height:'+h+'px!important;margin-left:0!important;margin-right:0!important;padding-top:0!important;padding-bottom:0!important;left:0!important;right:auto!important;box-sizing:border-box!important}video[data-vvp]{object-fit:contain!important;top:0!important;transform:none!important}';
setCss(st,css);
heavy(v,marked[marked.length-1]);
applyBars(v.getBoundingClientRect());
}catch(x){}}
window.__vvFit=fit;
fit();
function later(){if(timer)return;timer=setTimeout(function(){timer=null;fit();},50);}
function now(){fit();later();}
new MutationObserver(function(ms){
for(var i=0;i<ms.length;i++){var t=ms[i].target;if(t!==st&&t!==st2&&t!==st3&&t!==st4){later();return;}}
}).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['class','style','hidden','engagement-panel-open']});
window.addEventListener('resize',later);
window.addEventListener('orientationchange',later);
window.addEventListener('scroll',later,true);
document.addEventListener('fullscreenchange',now);
document.addEventListener('webkitfullscreenchange',now);
document.addEventListener('loadedmetadata',later,true);
document.addEventListener('playing',later,true);
setInterval(fit,1000);
})();
""".trimIndent()

private const val RESIZE_JS = "window.dispatchEvent(new Event('resize'));"

private fun viewportJs(url: String?): String =
    if (url != null && isVideoSite(url)) VIDEO_FIT_JS + PLAYER_FIT_JS else MOBILE_VIEWPORT_JS

private fun applyPageAppearance(web: WebView, url: String) {
    val video = isVideoSite(url)
    with(web.settings) {
        // "overview" zooms the page out to fit its widest element, which is what leaves gaps beside a video
        loadWithOverviewMode = !video
        setSupportZoom(!video)
    }
    val darken = hostOf(url).removePrefix("www.") == "kalimat.anghami.com"
    when {
        WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) ->
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(web.settings, darken)
        WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK) ->
            WebSettingsCompat.setForceDark(
                web.settings,
                if (darken) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF,
            )
    }
}

private fun chromeVersion(ctx: Context): String =
    Regex("Chrome/([\\d.]+)").find(WebSettings.getDefaultUserAgent(ctx))?.groupValues?.get(1) ?: "124.0.0.0"

// A plain Chrome identity, without the "; wv" / "Version/x.x" marks that identify an embedded WebView.
// Many sign-in pages refuse (or break for) anything that looks like a WebView.
private fun mobileUa(v: String) =
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$v Mobile Safari/537.36"

@SuppressLint("SetJavaScriptEnabled")
private fun configureWebView(web: WebView, userAgent: String) {
    with(web.settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        javaScriptCanOpenWindowsAutomatically = true     // sign-in buttons open their form in a new window
        setSupportMultipleWindows(true)
        mediaPlaybackRequiresUserGesture = true
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW        // an https page never pulls in insecure resources
        allowContentAccess = false
        allowFileAccessFromFileURLs = false
        allowUniversalAccessFromFileURLs = false
        useWideViewPort = true
        loadWithOverviewMode = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        allowFileAccess = false
        userAgentString = userAgent
        cacheMode = WebSettings.LOAD_DEFAULT              // pages and images are cached on the phone like in a normal browser
        databaseEnabled = true
        setGeolocationEnabled(false)
        safeBrowsingEnabled = true
        setSupportMultipleWindows(true)
    }
    // lets the phone's password manager (Google, Bitwarden…) offer to fill sign-in forms too
    web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
    // sign-in needs cookies, including the ones set by the identity provider's own domain
    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(web, true)
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        WebViewCompat.addDocumentStartJavaScript(web, PIP_GUARD_JS, setOf("*"))
    }
    // don't announce "this request comes from an app" (X-Requested-With): some sign-in pages reject it
    if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
        WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
    }
}

/** @return true when the link was handled here and the WebView must not load it. */
private fun overrideUrl(ctx: Context, view: WebView?, uri: Uri?): Boolean {
    val targetUri = uri ?: return true
    val scheme = targetUri.scheme?.lowercase() ?: return true
    return when (scheme) {
        "http", "https" -> {
            val target = googleRedirectTarget(targetUri.toString())
            if (target == null) false else {
                view?.loadUrl(target)
                true
            }
        }
        "about", "data", "blob", "javascript" -> false
        "intent" -> {
            // "open in the app" link: use the website version the page offers instead
            val fallback = runCatching {
                Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url")
            }.getOrNull()
            if (fallback != null) view?.loadUrl(fallback)
            true
        }
        "tel", "mailto", "sms", "geo" -> {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
            }
            true
        }
        else -> true   // fb://, instagram://, snssdk…:// and the like: stay in the browser
    }
}

private fun startFileDownload(ctx: Context, url: String, userAgent: String?, disposition: String?, mime: String?) {
    if (url.startsWith("blob:") || url.startsWith("data:")) {
        toast(ctx, L.t("This file can't be downloaded from here.", "لا يمكن تنزيل هذا الملف من هنا."))
        return
    }
    try {
        val name = URLUtil.guessFileName(url, disposition, mime)
        val req = DownloadManager.Request(Uri.parse(url))
            .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
            .addRequestHeader("User-Agent", userAgent ?: "")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        if (!mime.isNullOrBlank()) req.setMimeType(mime)
        ctx.getSystemService(DownloadManager::class.java).enqueue(req)
        toast(ctx, L.t("Downloading $name", "جارٍ تنزيل $name"))
    } catch (e: Exception) {
        toast(ctx, L.t("Couldn't download this file.", "تعذّر تنزيل هذا الملف."))
    }
}

// ---------------------------------------------------------------------------------------------
// The browser
// ---------------------------------------------------------------------------------------------

/**
 * The in-app browser (opened from the Search tab). A complete browser: editable address bar, back / forward,
 * refresh / stop, sign-in popups, file upload, downloads, fullscreen video.
 * Find a video, then tap Download: the current page link goes to the Download tab.
 */
@Composable
fun BrowserScreen(
    vm: DownloaderViewModel,
    startUrl: String,
    onClose: () -> Unit,
    resumeVideoOnOpen: Boolean = false,
    onResumeVideoHandled: () -> Unit = {},
    miniMode: Boolean = false,
    systemPictureInPicture: Boolean = false,
    onHome: (Boolean) -> Unit = { onClose() },
    onExpand: () -> Unit = {},
    onVideoPlayingChanged: (Boolean) -> Unit = {},
    onNativePipHandoffPrepared: (BrowserNativePipHandoff?) -> Unit = {},
    onBrowserVideoPositionChanged: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current
    val chromeVer = remember { chromeVersion(ctx) }

    var current by remember { mutableStateOf(startUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var popup by remember { mutableStateOf<WebView?>(null) }
    var customView by remember { mutableStateOf<View?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var addr by remember { mutableStateOf(TextFieldValue(startUrl)) }
    var addrFocused by remember { mutableStateOf(false) }
    var pageTitle by remember { mutableStateOf("") }
    var pendingLogin by remember { mutableStateOf<SavedLogin?>(null) }       // "Save this password?"
    var passwordsOpen by remember { mutableStateOf(false) }
    var bookmarksOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var clearOpen by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var findCount by remember { mutableStateOf("") }
    var bookmarked by remember { mutableStateOf(false) }
    var songBusy by remember { mutableStateOf(false) }
    var songChoice by remember { mutableStateOf<SongPage?>(null) }
    var videoPlaying by remember { mutableStateOf(false) }
    var browserVideoPausedByUser by remember(current) { mutableStateOf(false) }
    var miniControlsVisible by remember { mutableStateOf(false) }
    var miniControlsInteraction by remember { mutableIntStateOf(0) }
    var miniControlsLocked by remember { mutableStateOf(false) }
    var miniDragOffset by remember { mutableStateOf(Offset.Zero) }
    var miniWindowWidth by remember { mutableStateOf(232.dp) }
    var miniTransitionGraceUntil by remember { mutableLongStateOf(0L) }
    var browserVideoPositionMs by remember { mutableLongStateOf(0L) }
    var browserVideoDurationMs by remember { mutableLongStateOf(0L) }
    var browserClosing by remember { mutableStateOf(false) }
    var handedOffToNative by remember { mutableStateOf(false) }
    var pipSoftPaused by remember { mutableStateOf(false) }
    val latestCurrent by rememberUpdatedState(current)
    val reportVideoPlaying by rememberUpdatedState(onVideoPlayingChanged)
    val reportNativePipHandoff by rememberUpdatedState(onNativePipHandoffPrepared)
    val reportBrowserVideoPosition by rememberUpdatedState(onBrowserVideoPositionChanged)
    val resumeVideoAfterPip by rememberUpdatedState(resumeVideoOnOpen)
    val onResumeVideoHandledNow by rememberUpdatedState(onResumeVideoHandled)
    val miniModeNow by rememberUpdatedState(miniMode)
    val videoPlayingNow by rememberUpdatedState(videoPlaying)
    val onCloseNow by rememberUpdatedState(onClose)
    val onExpandNow by rememberUpdatedState(onExpand)
    val miniWindowHeight = miniWindowWidth * (184f / 232f)
    val miniMinX = with(density) { -(configuration.screenWidthDp.dp - miniWindowWidth - 24.dp).toPx() }
    val miniMinY = with(density) { -(configuration.screenHeightDp.dp - miniWindowHeight - 48.dp).toPx() }
    val miniDismissThreshold = with(density) { 120.dp.toPx() }
    val miniMinWidthPx = with(density) { 180.dp.toPx() }
    val miniMaxWidthPx = with(density) { (configuration.screenWidthDp.dp - 24.dp).toPx() }
    val miniMaxHeightPx = with(density) { (configuration.screenHeightDp.dp - 48.dp).toPx() }

    val customCb = remember { arrayOfNulls<WebChromeClient.CustomViewCallback>(1) }
    val blankPoster = remember { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
    val chooserCb = remember { arrayOfNulls<ValueCallback<Array<Uri>>>(1) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        chooserCb[0]?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        chooserCb[0] = null
    }

    fun userAgent() = mobileUa(chromeVer)

    // ---- saved passwords: the page script reports a sign-in, we offer to keep it ----
    val bridge = remember {
        BrowserBridge(currentUrl = { current }) { host, user, pass ->
            if (PasswordStore.enabled(ctx)) {
                val h = host.removePrefix("www.")
                val same = PasswordStore.forHost(ctx, h).firstOrNull { it.user == user }
                if (same?.pass != pass) pendingLogin = SavedLogin(h, user, pass)
            }
        }
    }

    // ---- the window opened by "Continue with…" / sign-in buttons ----
    val popupClient = remember {
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                overrideUrl(ctx, view, request?.url)

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val target = url?.let(::googleRedirectTarget) ?: return
                if (target != url) {
                    view?.stopLoading()
                    view?.loadUrl(target, pageHeaders())
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                CookieManager.getInstance().flush()
            }
        }
    }
    val popupChrome = remember {
        object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                if (window === popup) popup = null
            }
        }
    }

    // ---- the main page ----
    val client = remember {
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                overrideUrl(ctx, view, request?.url)

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val target = url?.let(::googleRedirectTarget)
                if (target != null && target != url) {
                    view?.stopLoading()
                    view?.loadUrl(target, pageHeaders())
                    return
                }
                loading = true
                loadError = null
                if (url != null) {
                    current = url
                    view?.let { applyPageAppearance(it, url) }
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                view?.evaluateJavascript(viewportJs(url ?: view?.url), null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                loading = false
                view?.evaluateJavascript(viewportJs(url ?: view?.url), null)
                if (miniModeNow) view?.evaluateJavascript(MINI_VIDEO_MODE_JS, null)
                if (url != null) current = url
                if (view != null) ensureYouTubeAudio(view, url)
                if (view != null && isYouTubeVideoPage(url.orEmpty())) {
                    view.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                    for (wait in longArrayOf(500L, 1_000L)) {
                        view.postDelayed({
                            if (view.url == url) view.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                        }, wait)
                    }
                } else if (view != null) {
                    view.evaluateJavascript(AUTO_PLAY_HTML5_VIDEO_JS, null)
                    for (wait in longArrayOf(500L, 1_000L)) {
                        view.postDelayed({
                            if (view.url == url) view.evaluateJavascript(AUTO_PLAY_HTML5_VIDEO_JS, null)
                        }, wait)
                    }
                }
                if (view != null && resumeVideoAfterPip) {
                    if (FeedLoader.isYouTubeSource(url.orEmpty())) {
                        view.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                        view.postDelayed({
                            if (FeedLoader.isYouTubeSource(view.url.orEmpty())) {
                                view.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                            }
                        }, 500L)
                    }
                    onResumeVideoHandledNow()
                }
                canBack = view?.canGoBack() == true
                canForward = view?.canGoForward() == true
                CookieManager.getInstance().flush()
                if (url != null && url.startsWith("http") && view != null) {
                    BrowserData.addHistory(ctx, view.title.orEmpty(), url)
                    bookmarked = BrowserData.isBookmarked(ctx, url)
                    // watch sign-in forms, and fill a saved login (again a moment later for pages that build the form late)
                    if (PasswordStore.enabled(ctx) && url.startsWith("https://")) {
                        view.evaluateJavascript(CAPTURE_LOGIN_JS, null)
                        val saved = PasswordStore.forHost(ctx, hostOf(url).removePrefix("www.").substringBefore(':')).firstOrNull()
                        if (saved != null) {
                            val js = fillLoginJs(saved.user, saved.pass)
                            view.evaluateJavascript(js, null)
                            view.postDelayed({ view.evaluateJavascript(js, null) }, 1200)
                        }
                    }
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (url != null) {
                    current = url
                    // YouTube moves between videos without loading a new page: keep the player fitted and the page settings right
                    view?.let {
                        applyPageAppearance(it, url)
                        it.evaluateJavascript(viewportJs(url), null)
                        ensureYouTubeAudio(it, url)
                    }
                }
                canBack = view?.canGoBack() == true
                canForward = view?.canGoForward() == true
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame != true) return
                val msg = error?.description?.toString().orEmpty()
                if (msg.contains("ERR_ABORTED")) return          // we stopped it ourselves
                loadError = msg.ifBlank { L.t("The page could not be loaded.", "تعذّر تحميل الصفحة.") }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                val failedUrl = error?.url ?: return
                if (listOfNotNull(view?.url, current).any { isSameMainFrameUrl(it, failedUrl) }) {
                    loading = false
                    loadError = L.t(
                        "This page's security certificate could not be verified.",
                        "تعذّر التحقق من شهادة أمان هذه الصفحة.",
                    )
                }
            }
        }
    }
    val chromeClient = remember {
        object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                pageTitle = title.orEmpty()
            }

            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                val msg = resultMsg ?: return false
                val child = WebView(ctx)
                configureWebView(child, userAgent())
                child.webViewClient = popupClient
                child.webChromeClient = popupChrome
                (msg.obj as WebView.WebViewTransport).webView = child
                msg.sendToTarget()
                popup = child
                return true
            }

            // WebView's own poster is a grey play icon that flashes when a video goes fullscreen: use an empty one
            override fun getDefaultVideoPoster(): Bitmap? = blankPoster

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) { callback?.onCustomViewHidden(); return }
                // a second request replaces the first one; the old one is released without closing the new one
                if (customView != null && customView !== view) customCb[0]?.onCustomViewHidden()
                view.setBackgroundColor(android.graphics.Color.BLACK)
                customView = view
                customCb[0] = callback
            }

            override fun onHideCustomView() {
                customView = null
                customCb[0]?.onCustomViewHidden()
                customCb[0] = null
            }

            override fun onShowFileChooser(
                webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: FileChooserParams?,
            ): Boolean {
                chooserCb[0]?.onReceiveValue(null)
                chooserCb[0] = filePathCallback
                return try {
                    chooser.launch((fileChooserParams ?: return false).createIntent())
                    true
                } catch (_: Exception) {
                    chooserCb[0]?.onReceiveValue(null)
                    chooserCb[0] = null
                    false
                }
            }
        }
    }

    val web = remember {
        WebView(ctx).also { w ->
            configureWebView(w, userAgent())
            w.settings.mediaPlaybackRequiresUserGesture = false
            w.webViewClient = client
            w.webChromeClient = chromeClient
            w.addJavascriptInterface(bridge, "MSBridge")
            w.setFindListener { active, total, done ->
                if (done) findCount = if (total == 0) "0" else "${active + 1}/$total"
            }
            w.setDownloadListener { url, ua, disposition, mime, _ -> startFileDownload(ctx, url, ua, disposition, mime) }
        }
    }

    LaunchedEffect(web) {
        while (isActive) {
            web.evaluateJavascript(ACTIVE_BROWSER_VIDEO_JS) { result ->
                val reportedPlaying = result == "true"
                if (browserVideoPausedByUser && reportedPlaying && !videoPlayingNow) {
                    browserVideoPausedByUser = false
                }
                val playing = browserVideoPlayingAfterPoll(
                    reportedPlaying = reportedPlaying,
                    miniMode = miniModeNow,
                    wasPlaying = videoPlayingNow,
                    transitionGraceActive = SystemClock.elapsedRealtime() < miniTransitionGraceUntil,
                )
                videoPlaying = playing
                web.keepScreenOn = playing
                reportVideoPlaying(playing)
            }
            web.evaluateJavascript(BROWSER_POSITION_JS) { result ->
                val values = result?.removeSurrounding("\"")?.split(',')
                if (values?.size == 2) {
                    values[0].toLongOrNull()?.let { position ->
                        browserVideoPositionMs = position.coerceAtLeast(0L)
                        reportBrowserVideoPosition(browserVideoPositionMs)
                    }
                    values[1].toLongOrNull()?.let { duration ->
                        browserVideoDurationMs = duration.coerceAtLeast(0L)
                    }
                }
            }
            delay(700)
        }
    }

    LaunchedEffect(current) {
        var handoffPrepared = false
        var nextAttemptAt = 0L
        reportNativePipHandoff(null)      // a handoff made for the previous page must never play on this one
        // a YouTube video page gets its internal-player stream ready straight away, so leaving the app can switch at once
        val prefetch = FeedLoader.isYouTubeSource(current) &&
            (current.contains("v=") || current.contains("/shorts/") || current.contains("youtu.be/"))
        while (isActive) {
            if (!videoPlayingNow && !miniModeNow && !prefetch) {
                if (handoffPrepared) reportNativePipHandoff(null)
                handoffPrepared = false
                nextAttemptAt = 0L
            } else if (!browserVideoPausedByUser &&
                !handoffPrepared &&
                current.startsWith("http") &&
                SystemClock.elapsedRealtime() >= nextAttemptAt
            ) {
                nextAttemptAt = SystemClock.elapsedRealtime() + 1_500L
                val pageUrl = current
                val stream = try {
                    withContext(Dispatchers.IO) {
                        val app = ctx.applicationContext as? android.app.Application
                        if (app != null && DownloadEngine.ensureInit(app)) {
                            // this is the stream the PiP window waits for: don't let other background work slow it down
                            if (prefetch) FeedLoader.prioritizePlayableStream(pageUrl, audio = false)
                            FeedLoader.playableStream(pageUrl, audio = false)
                        } else {
                            null
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("BrowserScreen", "Unable to prepare browser video for native PiP", e)
                    null
                }
                val videoUrl = stream?.urls?.firstOrNull()
                if (stream != null && stream.hasVideo && !videoUrl.isNullOrBlank() &&
                    (prefetch || shouldHandoffBrowserVideo(videoPlayingNow, miniModeNow, browserVideoPausedByUser))
                ) {
                    stream.urls.forEach { PlayerHolder.registerHeaders(it, stream.headers) }
                    val safeTitle = pageTitle.ifBlank { hostOf(pageUrl) }.replace('/', ' ').trim().ifBlank { "Video" }
                    val item = HistoryItem(
                        name = "$safeTitle.mp4",
                        format = "MP4",
                        quality = stream.quality ?: 0,
                        sizeBytes = 0L,
                        timeMillis = System.currentTimeMillis(),
                        location = "Online",
                        uri = videoUrl,
                        sourceUrl = pageUrl,
                        streamUrls = stream.urls,
                        availableVideoQualities = stream.availableQualities,
                    )
                    handoffPrepared = true
                    reportNativePipHandoff(BrowserNativePipHandoff(item, browserVideoPositionMs, stream.headers))
                } else if (stream == null || !stream.hasVideo || videoUrl.isNullOrBlank()) {
                    android.util.Log.w("BrowserScreen", "No native video stream is available for $pageUrl")
                }
            }
            delay(300)
        }
    }

    LaunchedEffect(miniMode, systemPictureInPicture) {
        miniControlsVisible = false
        if (miniMode || systemPictureInPicture) {
            miniTransitionGraceUntil = SystemClock.elapsedRealtime() + 1800L
        }
    }

    LaunchedEffect(miniMode, miniControlsVisible, miniControlsInteraction) {
        if (miniMode && miniControlsVisible) {
            delay(4000)
            miniControlsVisible = false
        }
    }

    fun revealMiniControls() {
        miniControlsVisible = true
        miniControlsInteraction++
    }

    fun toggleMiniControls() {
        miniControlsVisible = !miniControlsVisible
        miniControlsInteraction++
    }

    fun stopBrowserPlayback() {
        if (browserClosing) return
        browserClosing = true
        var closeFinished = false
        fun finishClose() {
            if (closeFinished) return
            closeFinished = true
            web.keepScreenOn = false
            web.stopLoading()
            web.loadUrl("about:blank")
            web.onPause()
            videoPlaying = false
            reportVideoPlaying(false)
            onCloseNow()
        }
        web.evaluateJavascript(PAUSE_BROWSER_MEDIA_JS) {
            web.postDelayed({ finishClose() }, 100)
        }
        web.postDelayed({ finishClose() }, 500)
    }

    val pipActionHandler = remember(web) {
        BrowserPipActionHandler { action ->
            if (action == BrowserPipAction.STOP) {
                stopBrowserPlayback()
            } else {
                val script = when (action) {
                    BrowserPipAction.TOGGLE -> {
                        val shouldPlay = !videoPlayingNow
                        browserVideoPausedByUser = !shouldPlay
                        "(function(){if(window.__vvPipGuard)window.__vvPipGuard.userPause=${!shouldPlay};var p=document.querySelector('.html5-video-player');try{if(p&&typeof p.getPlayerState==='function'){if(p.getPlayerState()===1)p.pauseVideo();else p.playVideo();return true;}}catch(e){}var v=document.querySelector('video[data-vv-mini]')||document.querySelector('video');if(v){if(v.paused){var r=v.play();if(r&&r.catch)r.catch(function(){});}else v.pause();return true;}var f=document.querySelector('iframe[src*=\"youtube.com/embed\"],iframe[src*=\"youtube-nocookie.com/embed\"]');if(f){f.contentWindow.postMessage(JSON.stringify({event:'command',func:'${if (shouldPlay) "playVideo" else "pauseVideo"}',args:''}),'*');return true;}return false;})()"
                    }
                    BrowserPipAction.PREVIOUS ->
                        "(function(){var b=document.querySelector('.ytp-prev-button:not([disabled]),[aria-label*=Previous]:not([disabled]),[title*=Previous]:not([disabled])');if(b){b.click();return true;}var p=document.querySelector('.html5-video-player');try{if(p&&typeof p.previousVideo==='function'){p.previousVideo();return true;}}catch(e){}var f=document.querySelector('iframe[src*=\"youtube.com/embed\"],iframe[src*=\"youtube-nocookie.com/embed\"]');if(f){f.contentWindow.postMessage(JSON.stringify({event:'command',func:'previousVideo',args:''}),'*');return true;}return false;})()"
                    BrowserPipAction.NEXT ->
                        "(function(){var b=document.querySelector('.ytp-next-button:not([disabled]),[aria-label*=Next]:not([disabled]),[title*=Next]:not([disabled])');if(b){b.click();return true;}var p=document.querySelector('.html5-video-player');try{if(p&&typeof p.nextVideo==='function'){p.nextVideo();return true;}}catch(e){}var f=document.querySelector('iframe[src*=\"youtube.com/embed\"],iframe[src*=\"youtube-nocookie.com/embed\"]');if(f){f.contentWindow.postMessage(JSON.stringify({event:'command',func:'nextVideo',args:''}),'*');return true;}return false;})()"
                    BrowserPipAction.SEEK_BACK ->
                        "(function(){var v=document.querySelector('video[data-vv-mini]')||document.querySelector('.html5-video-player video')||document.querySelector('video');if(v)v.currentTime=Math.max(0,v.currentTime-10);return !!v&&!v.paused&&!v.ended;})()"
                    BrowserPipAction.SEEK_FORWARD ->
                        "(function(){var v=document.querySelector('video[data-vv-mini]')||document.querySelector('.html5-video-player video')||document.querySelector('video');if(v)v.currentTime=Math.min(v.duration||Infinity,v.currentTime+10);return !!v&&!v.paused&&!v.ended;})()"
                    BrowserPipAction.STOP -> ""
                }
                if (script.isNotEmpty()) {
                    web.evaluateJavascript(script) {
                        web.postDelayed({
                            web.evaluateJavascript(BROWSER_PLAYBACK_STATE_JS) { result ->
                                val playing = result == "true"
                                videoPlaying = playing
                                web.keepScreenOn = playing
                                reportVideoPlaying(playing)
                            }
                        }, 300)
                    }
                }
            }
        }
    }
    DisposableEffect(pipActionHandler, web) {
        BrowserPipActionBridge.register(pipActionHandler, { wasPlaying ->
            web.onResume()
            web.resumeTimers()
            web.requestLayout()
            if (wasPlaying && !handedOffToNative) {
                web.postDelayed({
                    if (!handedOffToNative) web.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                }, 250)
            }
        }, {
            handedOffToNative = true
            pipSoftPaused = false
            web.keepScreenOn = false
            web.evaluateJavascript("if(window.__vvPipGuard)window.__vvPipGuard.userPause=true;", null)
            web.evaluateJavascript(PAUSE_BROWSER_MEDIA_JS, null)
        }, {
            // YouTube plays through the internal player in PiP: keep the page quiet meanwhile (it would start/pause erratically)
            if (FeedLoader.isYouTubeSource(latestCurrent) && !handedOffToNative) {
                pipSoftPaused = true
                handedOffToNative = true
                web.keepScreenOn = false
                web.evaluateJavascript(SOFT_PAUSE_BROWSER_JS, null)
            }
        }, { positionMs ->
            handedOffToNative = false
            pipSoftPaused = false
            browserVideoPausedByUser = false
            web.keepScreenOn = true
            web.onResume()
            web.resumeTimers()
            web.evaluateJavascript("if(window.__vvPipGuard)window.__vvPipGuard.userPause=false;", null)
            val seconds = positionMs / 1000.0
            web.evaluateJavascript(
                """(function(target){
                    var p=document.querySelector('.html5-video-player');
                    try{if(p&&typeof p.seekTo==='function'){p.seekTo(target,true);return true;}}catch(e){}
                    var v=document.querySelector('video[data-vv-mini]')||Array.from(document.querySelectorAll('video')).find(function(x){return !x.ended;});
                    if(v){try{v.currentTime=Math.max(0,Math.min(v.duration||target,target));}catch(e){}return true;}
                    var f=document.querySelector('iframe[src*="youtube.com/embed"],iframe[src*="youtube-nocookie.com/embed"]');
                    if(f){f.contentWindow.postMessage(JSON.stringify({event:'command',func:'seekTo',args:[target,true]}),'*');return true;}
                    return false;
                })($seconds)""",
                null,
            )
            web.postDelayed({ web.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null) }, 180)
        })
        onDispose { BrowserPipActionBridge.unregister(pipActionHandler) }
    }

    fun toggleBrowserPlayback() {
        pipActionHandler.perform(BrowserPipAction.TOGGLE)
    }

    fun seekBrowserVideo(action: BrowserPipAction) {
        pipActionHandler.perform(action)
    }

    fun seekBrowserVideoTo(positionMs: Long) {
        browserVideoPositionMs = positionMs.coerceIn(0L, browserVideoDurationMs.coerceAtLeast(0L))
        val seconds = positionMs.coerceAtLeast(0L) / 1000.0
        web.evaluateJavascript(
            """(function(target){
                var player=document.querySelector('.html5-video-player');
                try{if(player&&typeof player.seekTo==='function'){player.seekTo(target,true);return true;}}catch(e){}
                var video=document.querySelector('video[data-vv-mini]')||Array.from(document.querySelectorAll('video')).find(function(v){return !v.ended;});
                if(video){video.currentTime=Math.max(0,Math.min(video.duration||target,target));return true;}
                return false;
            })($seconds)""",
            null,
        )
    }

    fun expandBrowserVideo() {
        web.evaluateJavascript(
            "(function(){var a=Array.from(document.querySelectorAll('video'));var v=a.find(function(x){return x.dataset.vvMini;})||a.find(function(x){return !x.paused&&!x.ended;})||a.find(function(x){return !x.ended&&x.readyState>0;});if(v&&v.requestFullscreen)v.requestFullscreen().catch(function(){});})()",
            null,
        )
        (web.parent as? ViewGroup)?.removeView(web)
        onExpandNow()
    }

    LaunchedEffect(web, current, miniMode, systemPictureInPicture) {
        val wasPlayingBeforeMiniTransition = videoPlayingNow
        web.settings.mediaPlaybackRequiresUserGesture = false
        if (miniMode) {
            web.onResume()
            web.resumeTimers()
            web.keepScreenOn = videoPlayingNow
        }
        if (!systemPictureInPicture && pipSoftPaused) {
            // back in the app without a handoff: the page plays again by itself
            pipSoftPaused = false
            handedOffToNative = false
            web.evaluateJavascript("if(window.__vvPipGuard)window.__vvPipGuard.userPause=false;", null)
            web.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
        }
        if (systemPictureInPicture) {
            // a fullscreen video would be torn down when the browser switches to mini mode, which stops it:
            // leave fullscreen properly first so the page keeps its player
            if (customView != null) chromeClient.onHideCustomView()
            web.onResume()
            web.resumeTimers()
            web.requestLayout()
            web.evaluateJavascript(PIP_GUARD_JS, null)
            web.evaluateJavascript(MINI_VIDEO_MODE_JS, null)
            if (wasPlayingBeforeMiniTransition && !browserVideoPausedByUser && !handedOffToNative) {
                // the page may pause the video while the window changes size: keep resuming it during the transition
                for (wait in longArrayOf(250L, 350L, 400L, 500L, 500L, 500L, 500L, 500L, 500L, 500L, 500L)) {
                    delay(wait)
                    if (browserVideoPausedByUser || handedOffToNative) break
                    web.onResume()
                    web.resumeTimers()
                    web.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                }
            }
            if (pipSoftPaused) {
                // the internal player never became ready (stream not available): let the page play after all
                delay(15_000L)
                if (pipSoftPaused) {
                    pipSoftPaused = false
                    handedOffToNative = false
                    web.evaluateJavascript("if(window.__vvPipGuard)window.__vvPipGuard.userPause=false;", null)
                    web.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                }
            }
            return@LaunchedEffect
        }
        delay(100)
        web.evaluateJavascript(if (miniMode) MINI_VIDEO_MODE_JS else RESTORE_VIDEO_MODE_JS) {
            if (miniMode && wasPlayingBeforeMiniTransition && !handedOffToNative) {
                web.postDelayed({
                    if (!handedOffToNative) web.evaluateJavascript(RESUME_BROWSER_VIDEO_JS, null)
                }, 200)
            }
        }
    }

    LaunchedEffect(startUrl) {
        current = startUrl
        web.settings.userAgentString = userAgent()
        applyPageAppearance(web, startUrl)
        // wait until the WebView has its real size: a video page that is first laid out at width 0 sizes its player wrongly
        var waited = 0
        while (web.width == 0 && waited < 40) { delay(25); waited++ }
        web.loadUrl(startUrl, pageHeaders())
    }

    // rotation, split screen, keyboard…: tell the page its size changed so the player is re-measured
    DisposableEffect(web) {
        var lastW = 0
        var lastH = 0
        val l = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w > 0 && (w != lastW || h != lastH)) {
                val firstLayout = lastW == 0
                lastW = w; lastH = h
                if (!firstLayout) {
                    web.postDelayed({ web.evaluateJavascript(RESIZE_JS, null) }, 200)
                }
            }
        }
        web.addOnLayoutChangeListener(l)
        onDispose { web.removeOnLayoutChangeListener(l) }
    }

    // back from a fullscreen video: the page was measured while the screen was the other way round, so re-measure it
    var wasFullscreen by remember { mutableStateOf(false) }
    LaunchedEffect(customView != null) {
        if (customView != null) {
            wasFullscreen = true
            // drop every size pin on the player so the fullscreen video can fill the whole screen
            web.evaluateJavascript("window.__vvFsOn=true;window.__vvFit&&window.__vvFit();", null)
        } else if (wasFullscreen) {
            wasFullscreen = false
            web.evaluateJavascript("window.__vvFsOn=false;window.__vvFit&&window.__vvFit();", null)
            delay(350)
            web.requestLayout()
            web.evaluateJavascript(viewportJs(web.url), null)
            delay(700)
            web.evaluateJavascript(RESIZE_JS, null)
        }
    }

    fun load(raw: String) {
        val url = addressToUrl(raw)
        if (url.isBlank()) return
        loadError = null
        applyPageAppearance(web, url)
        web.loadUrl(url, pageHeaders())
    }

    // the address bar follows the page, unless the user is typing in it
    LaunchedEffect(current, addrFocused) { if (!addrFocused) addr = TextFieldValue(current) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { CookieManager.getInstance().flush() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { web.onResume() }
    DisposableEffect(Unit) {
        onDispose {
            reportNativePipHandoff(null)
            reportVideoPlaying(false)
            web.keepScreenOn = false
            CookieManager.getInstance().flush()     // keeps the logins for next time
            web.stopLoading()
            web.loadUrl("about:blank")
            web.onPause()
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
    }
    BackHandler(enabled = !systemPictureInPicture) {
        fun handleBackForInactivePage() {
            when {
                miniMode -> stopBrowserPlayback()
                customView != null -> chromeClient.onHideCustomView()
                popup != null -> popup = null
                web.canGoBack() -> web.goBack()
                else -> onClose()
            }
        }

        fun routeActiveVideoBack() {
            videoPlaying = true
            web.keepScreenOn = true
            reportVideoPlaying(true)
            if (miniModeNow) {
                if ((ctx as? MainActivity)?.enterPictureInPictureForActiveVideo() != true) onHome(true)
            } else {
                onHome(true)
            }
        }

        if (videoPlayingNow) {
            routeActiveVideoBack()
        } else {
            web.evaluateJavascript(ACTIVE_BROWSER_VIDEO_JS) { result ->
                if (result == "true" || videoPlayingNow) {
                    routeActiveVideoBack()
                } else {
                    handleBackForInactivePage()
                }
            }
        }
    }

    val inSystemPip = (ctx as? android.app.Activity)?.isInPictureInPictureMode == true
    LaunchedEffect(miniMinX, miniMinY) {
        miniDragOffset = miniVideoOffsetAfterDrag(miniDragOffset, 0f, 0f, miniMinX, miniMinY)
    }
    Box(
        modifier
            .then(if (miniMode && !inSystemPip) Modifier.offset { IntOffset(miniDragOffset.x.roundToInt(), miniDragOffset.y.roundToInt()) } else Modifier)
            .then(if (miniMode && !inSystemPip) Modifier.width(miniWindowWidth).height(miniWindowHeight) else Modifier)
            .then(if (miniMode && !inSystemPip) Modifier.clip(RoundedCornerShape(16.dp)) else Modifier)
            .then(
                if (miniMode && !inSystemPip) Modifier.dragMiniVideoWindow(
                    onDrag = { x, y ->
                        if (!miniControlsLocked) {
                            miniDragOffset = miniVideoOffsetAfterDrag(miniDragOffset, x, y, miniMinX, miniMinY)
                        }
                    },
                    onDismiss = ::stopBrowserPlayback,
                    dismissThreshold = miniDismissThreshold,
                    onResize = if (miniControlsLocked) null else { x, y ->
                        val (width, _) = miniVideoSizeAfterResize(
                            with(density) { miniWindowWidth.toPx() },
                            with(density) { miniWindowHeight.toPx() },
                            x,
                            y,
                            miniMinWidthPx,
                            miniMaxWidthPx,
                            miniMaxHeightPx,
                        )
                        miniWindowWidth = with(density) { width.toDp() }
                    },
                ) else Modifier,
            ),
    ) {
        Column(Modifier.fillMaxSize()) {
            if (!miniMode) {
            // ---- top: close, address bar, refresh / stop ----
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = ::stopBrowserPlayback) {
                    Icon(Icons.Filled.Close, contentDescription = tr("Close browser", "إغلاق المتصفح"))
                }
                IconButton(onClick = {
                    web.evaluateJavascript(ACTIVE_BROWSER_VIDEO_JS) { result ->
                        videoPlaying = result == "true" || videoPlayingNow
                        web.keepScreenOn = videoPlaying
                        reportVideoPlaying(videoPlaying)
                        onHome(videoPlaying)
                    }
                }) {
                    Icon(Icons.Filled.Home, contentDescription = tr("Home", "الرئيسية"))
                }
                BasicTextField(
                    value = addr,
                    onValueChange = { addr = it },
                    singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { load(addr.text); focus.clearFocus() }),
                    modifier = Modifier.weight(1f).height(40.dp).onFocusChanged { st ->
                        addrFocused = st.isFocused
                        if (st.isFocused) addr = addr.copy(selection = TextRange(0, addr.text.length))   // select all
                    },
                    decorationBox = { inner ->
                        Row(
                            Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (current.startsWith("https://")) {
                                Sym(R.drawable.ic_lock, 14.dp, tint = Muted)
                                Spacer(Modifier.width(6.dp))
                            }
                            Box(Modifier.weight(1f)) { inner() }
                        }
                    },
                )
                IconButton(onClick = {
                    if (loading) { web.stopLoading(); loading = false } else web.reload()
                }) {
                    Sym(if (loading) R.drawable.ic_stop else R.drawable.ic_refresh, 22.dp)
                }
            }
            Box(Modifier.fillMaxWidth().height(3.dp)) {
                if (loading && progress in 1..99) {
                    LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxSize())
                }
            }

            // ---- find in page ----
            if (findOpen) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = findText,
                        onValueChange = { findText = it; if (it.isBlank()) { web.clearMatches(); findCount = "" } else web.findAllAsync(it) },
                        singleLine = true, modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        placeholder = { Text(tr("Find in page", "بحث في الصفحة")) },
                    )
                    Text(findCount, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
                    TextButton(onClick = { web.findNext(false) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("▲") }
                    TextButton(onClick = { web.findNext(true) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("▼") }
                    TextButton(onClick = { findOpen = false; findText = ""; findCount = ""; web.clearMatches() }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("✕") }
                }
            }
            }

            // ---- the page ----
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = {
                        val touchSlop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
                        var touchDownX = 0f
                        var touchDownY = 0f
                        web.setOnTouchListener { _, event ->
                            when (event.action) {
                                android.view.MotionEvent.ACTION_DOWN -> {
                                    touchDownX = event.x
                                    touchDownY = event.y
                                }
                                android.view.MotionEvent.ACTION_UP -> {
                                    val movedX = kotlin.math.abs(event.x - touchDownX)
                                    val movedY = kotlin.math.abs(event.y - touchDownY)
                                    if (miniModeNow && movedX < touchSlop && movedY < touchSlop) {
                                        toggleMiniControls()
                                    }
                                }
                            }
                            false
                        }
                        web
                    },
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                )
                if (!miniMode) {
                    loadError?.let { BrowserError(it) { loadError = null; web.reload() } }
                }
            }

            // ---- bottom: back, forward, Download, menu ----
            if (!miniMode) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = { web.goBack() }, enabled = canBack) {
                    Sym(R.drawable.ic_arrow_back, 24.dp)
                }
                IconButton(onClick = { web.goForward() }, enabled = canForward) {
                    Sym(R.drawable.ic_arrow_forward, 24.dp)
                }
                val songPage = SongPages.isSongPage(current)
                Button(
                    onClick = {
                        if (songPage) {
                            // Spotify and Shazam don't give out their audio files: read the song's name and find it on the open web
                            songBusy = true
                            web.evaluateJavascript(SongPages.READ_JS) { res ->
                                songBusy = false
                                val sp = SongPages.parse(current, res)
                                if (sp == null) toast(ctx, L.t("Couldn't read this song's name. Wait for the page to finish loading.", "تعذّرت قراءة اسم الأغنية. انتظر اكتمال تحميل الصفحة."))
                                else if (sp.previewUrl != null && hostOf(current).contains("shazam.")) songChoice = sp
                                else { vm.sendSongToDownload(sp.query); onClose() }
                            }
                        } else {
                            val downloadUrl = LinkResolver.youtubeVideoUrlFromMusic(current) ?: current
                            vm.sendToDownload(downloadUrl)
                            onClose()
                        }
                    },
                    enabled = current.startsWith("http") && !songBusy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.weight(1f).height(40.dp),
                ) {
                    Sym(R.drawable.ic_download, 18.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(if (songPage) tr("Download song", "تنزيل الأغنية") else tr("Download", "تنزيل"), fontSize = 14.sp, maxLines = 1)
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Sym(R.drawable.ic_more, 24.dp) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(tr("Home page of this site", "الصفحة الرئيسية للموقع")) },
                            onClick = { menuOpen = false; web.loadUrl(startUrl, pageHeaders()) },
                        )
                        DropdownMenuItem(
                            text = { Text(tr("Copy link", "نسخ الرابط")) },
                            onClick = {
                                menuOpen = false
                                clipboard.setText(AnnotatedString(current))
                                toast(ctx, L.t("Link copied", "تم نسخ الرابط"))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(tr("Open in another browser", "فتح في متصفح آخر")) },
                            onClick = {
                                menuOpen = false
                                try {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(current)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) {
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text((if (bookmarked) "★  " else "☆  ") + (if (bookmarked) tr("Remove bookmark", "إزالة الإشارة") else tr("Add bookmark", "إضافة إشارة مرجعية"))) },
                            onClick = {
                                menuOpen = false
                                bookmarked = BrowserData.toggleBookmark(ctx, pageTitle.ifBlank { web.title.orEmpty() }, current)
                                toast(ctx, if (bookmarked) L.t("Bookmark added", "تمت إضافة الإشارة") else L.t("Bookmark removed", "تمت إزالة الإشارة"))
                            },
                        )
                        DropdownMenuItem(text = { Text(tr("Bookmarks", "الإشارات المرجعية")) }, onClick = { menuOpen = false; bookmarksOpen = true })
                        DropdownMenuItem(text = { Text(tr("History", "السجل")) }, onClick = { menuOpen = false; historyOpen = true })
                        DropdownMenuItem(text = { Text(tr("Find in page", "بحث في الصفحة")) }, onClick = { menuOpen = false; findOpen = true })
                        DropdownMenuItem(
                            text = { Text(tr("Share page", "مشاركة الصفحة")) },
                            onClick = {
                                menuOpen = false
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current)
                                runCatching { ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            },
                        )
                        DropdownMenuItem(text = { Text(tr("Saved passwords", "كلمات المرور المحفوظة")) }, onClick = { menuOpen = false; passwordsOpen = true })
                        DropdownMenuItem(text = { Text(tr("Clear browsing data", "مسح بيانات التصفح")) }, onClick = { menuOpen = false; clearOpen = true })
                    }
                }
            }
            }
        }

        if (miniMode) {
            val isPictureInPicture = inSystemPip
            if (isPictureInPicture && pipSoftPaused) {
                // the internal player is being prepared: say so instead of showing a frozen page
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = Color.White,
                            strokeWidth = 3.dp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            L.t("Preparing video…", "جارٍ تحضير الفيديو…"),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (!isPictureInPicture && miniControlsVisible) {
                BrowserMiniVideoControls(
                    title = pageTitle.ifBlank { hostOf(current) },
                    playing = videoPlaying,
                    locked = miniControlsLocked,
                    positionMs = browserVideoPositionMs,
                    durationMs = browserVideoDurationMs,
                    onPrevious = { revealMiniControls(); seekBrowserVideo(BrowserPipAction.PREVIOUS) },
                    onToggle = { revealMiniControls(); toggleBrowserPlayback() },
                    onNext = { revealMiniControls(); seekBrowserVideo(BrowserPipAction.NEXT) },
                    onSeekTo = ::seekBrowserVideoTo,
                    onToggleLock = { miniControlsLocked = !miniControlsLocked },
                    onFullscreen = { revealMiniControls(); expandBrowserVideo() },
                    onDismiss = ::stopBrowserPlayback,
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                )
            }
            if (isPictureInPicture && miniControlsVisible) {
                BrowserMiniVideoControls(
                    title = pageTitle.ifBlank { hostOf(current) },
                    playing = videoPlaying,
                    locked = true,
                    positionMs = browserVideoPositionMs,
                    durationMs = browserVideoDurationMs,
                    onPrevious = { seekBrowserVideo(BrowserPipAction.PREVIOUS) },
                    onToggle = ::toggleBrowserPlayback,
                    onNext = { seekBrowserVideo(BrowserPipAction.NEXT) },
                    onSeekTo = ::seekBrowserVideoTo,
                    onToggleLock = {},
                    onFullscreen = ::expandBrowserVideo,
                    onDismiss = ::stopBrowserPlayback,
                    progressOnly = true,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                )
            }
        }

        if (!miniMode) {
        // a sign-in (or other "new window") page on top of the browser
        popup?.let { pv -> key(pv) { BrowserPopup(pv) { popup = null } } }
        // a video shown full screen
        customView?.let { cv ->
            key(cv) {
                FullscreenVideo(cv) {
                    customView = null
                    val callback = customCb[0]
                    customCb[0] = null
                    callback?.onCustomViewHidden()
                }
            }
        }
        }
    }

    // ---- dialogs ----
    pendingLogin?.let { l ->
        AlertDialog(
            onDismissRequest = { pendingLogin = null },
            title = { Text(tr("Save password?", "حفظ كلمة المرور؟")) },
            text = {
                Text(
                    tr("${l.user.ifBlank { "(no user name)" }} on ${l.host}. It stays on this phone, encrypted, and is filled in next time.",
                        "${l.user.ifBlank { "(بدون اسم مستخدم)" }} على ${l.host}. تبقى على هذا الهاتف مشفرة وتُملأ تلقائيًا في المرة القادمة."),
                )
            },
            confirmButton = { TextButton(onClick = { PasswordStore.save(ctx, l.host, l.user, l.pass); pendingLogin = null }) { Text(tr("Save", "حفظ")) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { pendingLogin = null }) { Text(tr("Not now", "ليس الآن")) }
                    TextButton(onClick = { PasswordStore.setEnabled(ctx, false); pendingLogin = null }) { Text(tr("Never", "أبدًا"), color = Muted) }
                }
            },
        )
    }
    if (passwordsOpen) SavedPasswordsDialog(ctx) { passwordsOpen = false }
    if (bookmarksOpen) BrowserListDialog(ctx, history = false, onOpen = { load(it) }) { bookmarksOpen = false }
    if (historyOpen) BrowserListDialog(ctx, history = true, onOpen = { load(it) }) { historyOpen = false }
    if (clearOpen) ClearBrowsingDataDialog(
        onClear = { cookies, cache, hist, pw ->
            if (cookies) {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
            if (cache) web.clearCache(true)
            if (hist) { BrowserData.clearHistory(ctx); web.clearHistory() }
            if (pw) PasswordStore.clear(ctx)
            toast(ctx, L.t("Cleared", "تم المسح"))
            if (cookies || cache) web.reload()
        },
        onDismiss = { clearOpen = false },
    )
    songChoice?.let { sp ->
        AlertDialog(
            onDismissRequest = { songChoice = null },
            title = { Text(sp.title, maxLines = 2) },
            text = {
                Text(
                    tr("Shazam's own file is only a 30-second preview. The full song can be found on the open web (matched by name) and downloaded as MP3.",
                        "ملف Shazam نفسه مقطع معاينة مدته 30 ثانية فقط. يمكن إيجاد الأغنية كاملة على الويب المفتوح (بالاسم) وتنزيلها بصيغة MP3."),
                )
            },
            confirmButton = {
                TextButton(onClick = { songChoice = null; vm.sendSongToDownload(sp.query); onClose() }) { Text(tr("Full song", "الأغنية كاملة")) }
            },
            dismissButton = {
                TextButton(onClick = { val u = sp.previewUrl; songChoice = null; if (u != null) { vm.sendToDownload(u, asMp3 = true); onClose() } }) {
                    Text(tr("30-second preview", "معاينة 30 ثانية"))
                }
            },
        )
    }
}

@Composable
private fun BrowserMiniVideoControls(
    title: String,
    playing: Boolean,
    locked: Boolean,
    positionMs: Long,
    durationMs: Long,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLock: () -> Unit,
    onFullscreen: () -> Unit,
    onDismiss: () -> Unit,
    progressOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val progress = if (durationMs > 0) {
        (positionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    var seekFraction by remember { mutableFloatStateOf(progress) }
    var seeking by remember { mutableStateOf(false) }
    LaunchedEffect(positionMs, durationMs, seeking) {
        if (!seeking) seekFraction = progress
    }
    Column(
        modifier.background(Color.Black.copy(alpha = if (progressOnly) 0.6f else 0.72f))
            .padding(horizontal = 8.dp, vertical = if (progressOnly) 0.dp else 4.dp),
    ) {
        if (durationMs > 0) {
            Slider(
                value = seekFraction,
                onValueChange = {
                    seeking = true
                    seekFraction = it
                },
                onValueChangeFinished = {
                    onSeekTo((seekFraction * durationMs).toLong().coerceIn(0L, durationMs))
                    seeking = false
                },
                modifier = Modifier.fillMaxWidth().height(if (progressOnly) 24.dp else 32.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                ),
            )
        }
        if (!progressOnly) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
            )
            IconButton(onClick = onToggleLock, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = if (locked) tr("Unlock mini player", "إلغاء قفل المشغل المصغّر") else tr("Lock mini player", "قفل المشغل المصغّر"),
                    tint = if (locked) Color.White else Color.White.copy(alpha = 0.65f),
                )
            }
            TextButton(onClick = onFullscreen, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(tr("Fullscreen", "ملء الشاشة"), color = Color.White, fontSize = 11.sp)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Close, contentDescription = tr("Stop and close video", "إيقاف الفيديو وإغلاقه"), tint = Color.White)
            }
        }
        if (!locked && !progressOnly) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPrevious) {
                    Icon(painterResource(R.drawable.ic_skip_previous), contentDescription = tr("Previous video", "الفيديو السابق"), tint = Color.White)
                }
                IconButton(onClick = onToggle) {
                    if (playing) {
                        Icon(painterResource(R.drawable.ic_pause), contentDescription = tr("Pause video", "إيقاف الفيديو مؤقتًا"), tint = Color.White)
                    } else {
                        Icon(Icons.Filled.PlayArrow, contentDescription = tr("Play video", "تشغيل الفيديو"), tint = Color.White)
                    }
                }
                IconButton(onClick = onNext) {
                    Icon(painterResource(R.drawable.ic_skip_next), contentDescription = tr("Next video", "الفيديو التالي"), tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun BrowserError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(tr("This page can't be opened", "تعذّر فتح هذه الصفحة"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text(message, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        Button(onClick = onRetry, shape = RoundedCornerShape(10.dp)) { Text(tr("Try again", "حاول مرة أخرى")) }
    }
}

@Composable
private fun BrowserPopup(web: WebView, onClose: () -> Unit) {
    DisposableEffect(web) {
        onDispose {
            CookieManager.getInstance().flush()
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = tr("Close window", "إغلاق النافذة"))
            }
            Text(tr("Sign in / new window", "تسجيل الدخول / نافذة جديدة"), color = Muted, fontSize = 13.sp)
        }
        AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun FullscreenVideo(view: View, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val holder = remember(view) { arrayOfNulls<FrameLayout>(1) }
    val orientation = remember(view) { FullscreenOrientation(ctx.findActivity()) }
    DisposableEffect(view) {
        orientation.enter()
        onDispose {
            holder[0]?.removeAllViews()
            orientation.exit()
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            if (window != null) {
                window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                // draw under the status / navigation bars and the camera cut-out so the video reaches every edge
                window.addFlags(
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                )
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                WindowCompat.setDecorFitsSystemWindows(window, false)
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode =
                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
            onDispose {
                if (window != null) {
                    WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
                    WindowCompat.setDecorFitsSystemWindows(window, true)
                    window.clearFlags(
                        android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    )
                    if (android.os.Build.VERSION.SDK_INT >= 28) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode =
                                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { c ->
                    FrameLayout(c).also { f ->
                        f.setBackgroundColor(android.graphics.Color.BLACK)
                        (view.parent as? ViewGroup)?.removeView(view)
                        f.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        holder[0] = f
                    }
                },
                update = { frame ->
                    view.layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    frame.requestLayout()
                },
                modifier = Modifier.fillMaxSize().background(Color.Black),
            )
        }
    }
}
