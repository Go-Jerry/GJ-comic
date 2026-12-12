package com.gcomic.app.data.online

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 图源「网页登录」凭据存储
 *
 * 包子漫画 / 哔咔漫画 / G站漫画 / 知音漫客 / 漫画人 / 再漫画 / 哔哩哔哩漫画等图源
 * （其余为已接入的在线源）的站点自身都提供账号登录
 * 这里提供统一的登录入口配置与 Cookie 保管
 * - [specs] 登记每个图源的登录页地址与需要匹配的 Cookie 域名（均为联网实测结果，不凭猜测填写）；
 * - 用户在内WebView（见 `SourceLoginScreen`）里手动完成登录后，本类把该站点Cookie
 *   快照保存到本地偏好；
 * - [cookieHeaderFor] [SourceCookieJar] 使用，于是「登录一次，之后该图源的所有网络请
 *   自动携带 Cookie」；
 * - [logout] 清除保存Cookie（同时尽力清WebView 中该站点Cookie）
 *
 * 只保存站Cookie*不保存账号密*，也不做任何自动登录或验证码绕过
 */
object SourceLogin {

    private const val PREF = "online_source_login"
    private const val KEY_LOGINS = "logins"

    // ==================== PicaWeb（哔咔网页版）站内引导脚====================
    // 登录入口页（Spec.leadScript）与站内检索页（webChannelScript）共用同一份脚本，
    // 差别只在 __GJ_TARGET__：检索页填检索地址，登录完成后跳回去；登录入口页填空串不跳
    //
    // 为什么需要：PicaWeb 依赖站点先走完「选择访问方式 线路测速」并把线路写
    // localStorage（selectedDomain），否则接口域名算不出来，整页只显示「没有成功连接服务器」；
    // 登录态过期时还会压一层「会话已过期」弹窗，把检索结果整页盖住
    //
    // 两条硬约束（2026-11-10 真机实测）：
    // 1) 线路项不能每秒重复点 —每点一次站点就重新测速，会在「测速层 登录层」之间来回跳
    //    输入框刚出现就被刷掉。所以只在测速层可见、且距上次点 秒时点一次，最多两次；
    //    登录表单一出现就彻底停手
    // 2) 这版 WebView CSS vh 单位算出来是 0，站点登录卡min(85vh,700px) / 100vh 定高会塌0
    //    整张卡片被顶到可视区外（只露出顶部插图、输入框在屏幕下方点不到）。脚本按真实
    //    innerHeight / innerWidth 换算成写死像素重铺一遍
    //
    // 脚本只做点击与样式修正，**不填写、不提交任何表单**，不接触任何账号凭据
    private val PICA_WEB_JS_TEMPLATE = """
        (function(){
          try{
            if(window.__gjPicaChannelStarted) return;
            window.__gjPicaChannelStarted = 1;
            var target = __GJ_TARGET__;
            // 早前排查时手动写坏过 selectedDomain（写成主域会让接口域名算错），这里清掉让站点重
            try{
              if(localStorage.getItem('selectedDomain') === 'picawang.com') localStorage.removeItem('selectedDomain');
            }catch(e){}
            function text(){ return (document.body && document.body.innerText) || ''; }
            function visible(el){
              if(!el) return false;
              var r = el.getBoundingClientRect();
              if(r.width <= 1 || r.height <= 1) return false;
              var st = getComputedStyle(el);
              return st.display !== 'none' && st.visibility !== 'hidden' && st.opacity !== '0';
            }
            // 线路测速层：旧版是 div.speedtest-mobile-backdrop 遮罩，站点改版后换成
            // <dialog class="speedtest-native-dialog" open="">，两种结构都要认，否则找不到层就不点线路
            function backdrop(){
              var d = document.querySelector('dialog.speedtest-native-dialog[open]');
              if(visible(d)) return d;
              var b = document.querySelector('.speedtest-mobile-backdrop');
              if(visible(b)) return b;
              if(!hasLoginForm()){
                var items = document.querySelectorAll('.speedtest-domain-item');
                for(var i = 0; i < items.length; i++){
                  if(visible(items[i]) && items[i].parentNode) return items[i].parentNode;
                }
              }
              return null;
            }
            function hasLoginForm(){ return !!document.querySelector('input[type=password]'); }
            function byText(w, maxLen){
              var all = document.querySelectorAll('button,a,span,div');
              var best = null, area = 1e9;
              for(var i = 0; i < all.length; i++){
                var el = all[i];
                var t = (el.textContent || '').replace(/[ \t\r\n]/g, '');
                if(!t || t.length > maxLen || t.indexOf(w) < 0) continue;
                if(!visible(el)) continue;
                var r = el.getBoundingClientRect();
                var size = r.width * r.height;
                if(size < area){ area = size; best = el; }
              }
              return best;
            }
            function tap(el){ if(!el) return false; try{ el.click(); return true; }catch(e){ return false; } }
            // 这版 WebView CSS vh 单位算出来是 0，站点登录卡min(85vh,700px) / 100vh 定高会塌0
            // 整张卡片被顶到可视区外（现象是只露出顶部插图、输入框在屏幕下方点不到）
            // 按真innerHeight / innerWidth 换算成写死像素重铺一遍，软键盘弹/ 旋转时跟着刷新
            var fitH = -1, fitW = -1;
            function applyFit(){
              var h = window.innerHeight, w = window.innerWidth;
              if(!h || !w) return;
              if(h === fitH && w === fitW) return;
              fitH = h; fitW = w;
              var st = document.getElementById('gj-pica-fit');
              if(!st){
                st = document.createElement('style');
                st.id = 'gj-pica-fit';
                (document.head || document.documentElement).appendChild(st);
              }
              st.textContent = '' +
                'dialog.login-native-dialog[open]{position:fixed !important;top:0 !important;left:0 !important;' +
                'margin:0 !important;width:' + w + 'px !important;max-width:' + w + 'px !important;' +
                'height:' + h + 'px !important;max-height:' + h + 'px !important;' +
                'transform:none !important;border-radius:0 !important;overflow:hidden !important;}' +
                'div.login-dialog-content{height:' + h + 'px !important;max-height:' + h + 'px !important;overflow-y:auto !important;}' +
                'div.login-bottom-sheet{position:static !important;height:auto !important;max-height:none !important;overflow:visible !important;}' +
                'div.bottom-sheet-content{max-height:none !important;overflow:visible !important;height:auto !important;padding-bottom:40px !important;}';
            }
            if(!window.__gjPicaFitHook){
              window.__gjPicaFitHook = 1;
              window.addEventListener('resize', function(){ try{ applyFit(); }catch(e){} });
            }
            var n = 0, picked = 0, lastPick = 0, jumped = 0, relaunched = 0;
            var iv = setInterval(function(){
              n = n + 1;
              if(n > 600){ clearInterval(iv); return; }
              var body = text();
              // 0) 登录态：网页版把 token 存在 localStorage，有 token 说明已登录，不再走引
              var logged = false;
              try{ logged = !!localStorage.getItem('token'); }catch(e){}
              // 1) 会话过期弹窗压住整页，先点掉「确/ 知道了
              if(body.indexOf('会话已过期') >= 0 || body.indexOf('登录已过期') >= 0){
                if(tap(byText('确定', 4)) || tap(byText('知道了', 5))) return;
              }
              // 1.5) 登录卡已弹出时先修正高度，把输入框滚进可视区
              if(document.querySelector('dialog.login-native-dialog[open]')){
                applyFit();
                var pwEarly = document.querySelector('input[type=password]');
                if(pwEarly){
                  var er = pwEarly.getBoundingClientRect();
                  if(er.top < 8 || er.bottom > window.innerHeight - 8){
                    try{ pwEarly.scrollIntoView({block:'center'}); }catch(e){ try{ pwEarly.scrollIntoView(); }catch(e2){} }
                    return;
                  }
                }
              }
              // 2) 线路测速层可见时才点：每点一次站点会重测一次，所以限次 + 限频
              var bd = backdrop();
              if(bd){
                if(hasLoginForm()) return;
                var now = Date.now();
                if(picked < 2 && now - lastPick > 6000){
                  var items = [].slice.call(document.querySelectorAll('.speedtest-domain-item:not(.error)'));
                  if(!items.length){
                    items = [].slice.call(document.querySelectorAll('.speedtest-domain-item')).filter(function(el){
                      var s = (el.className || '') + ' ' + (el.textContent || '');
                      return !/error|失败/.test(s);
                    });
                  }
                  // 改版后点任意线路项都会直接把登录窗弹出来，优先点站点已标记的当前线路 / 最快线路
                  var pick = items.filter(function(el){
                    return /selected|fastest/.test(el.className || '');
                  })[0] || items[0];
                  if(pick){ tap(pick); picked = picked + 1; lastPick = now; }
                }
                return;
              }
              // 3) 首屏「选择访问方式」：点「网页版」，点了才会出线路测速层
              //    改版后按钮是 button.pc-cta-button.pc-platform-web（文本「网页版 即时体验」），
              //    原来只按文本匹配，文本变长后容易匹配不上，这里类名优先、文本兜底
              if(picked === 0 && !logged && !hasLoginForm()){
                if(n % 3 === 1){
                  var webBtn = document.querySelector('button.pc-platform-web, button.pc-cta-button.pc-platform-web');
                  if(webBtn && visible(webBtn) && tap(webBtn)) return;
                  if(tap(byText('网页版', 12))) return;
                }
              }
              // 4) 线路没落地时站点给的是「没有成功连接服务器」，重试有上
              if(body.indexOf('没有成功连接服务器') >= 0 || body.indexOf('页面加载失败') >= 0){
                if(tap(byText('重试', 6)) || tap(byText('刷新页面', 8))) return;
              }
              // 5) 检索页目标：已登录却不在检索页 直接改地址回到检索页（未登录不跳
              //    否则检索页会先压一层「会话已过期」弹窗）
              if(target && logged && jumped === 0 && !hasLoginForm() && location.href.indexOf('/comics/search') < 0){
                jumped = 1;
                try{ location.replace(target); return; }catch(e){}
              }
              // 6) 兜底：已经过了启动页（线路已写进 localStorage、页面停在首页）时站点不会再给登录入口，
              //    清掉线路记录重回启动页重走一遍引导；整段只做一次，避免反复刷新
              if(!logged && !hasLoginForm() && picked === 0 && relaunched === 0){
                var onHome = !!document.querySelector('button.header-profile-button') ||
                  body.indexOf('搜索漫画') >= 0 || body.indexOf('排行榜') >= 0;
                if(onHome){
                  relaunched = 1;
                  try{ localStorage.removeItem('selectedDomain'); }catch(e){}
                  try{ location.replace(location.protocol + '//' + location.host + '/'); return; }catch(e){}
                }
              }
            }, 1000);
          }catch(e){}
        })();
    """.trimIndent()

    /** 生成 PicaWeb 站内脚本：[url] 为检索页地址时登录后跳回该页；传 null 表示登录入口页不跳转 */
    fun picaWebScript(url: String?): String =
        PICA_WEB_JS_TEMPLATE.replace("__GJ_TARGET__", url?.let { jsString(it) } ?: "''")

    /**
     * 哔咔原生登录表单：把用户在本窗口输入的账号密码填进站点网页版的登录窗并提交。
     *
     * 只在本地 WebView 内填写，凭据不落盘、不出本机；站点自己的前端负责签名与提交，
     * 客户端不实现也不逆向站点私有鉴权。
     *
     * @return JS 表达式求值结果：`ok` 已填并提交、`noform` 站点登录窗还没出现、`nouser` 找不到账号输入框
     */
    fun picaFillSubmitJs(account: String, password: String): String {
        val acc = jsString(account)
        val pwd = jsString(password)
        return """
(function(){
  try{
    function vis(el){
      if(!el) return false;
      var r = el.getBoundingClientRect();
      var s = getComputedStyle(el);
      if(r.width < 2 || r.height < 2) return false;
      return s.visibility !== 'hidden' && s.display !== 'none' && s.opacity !== '0';
    }
    function setVal(el, v){
      try{
        var d = Object.getOwnPropertyDescriptor(el.constructor.prototype, 'value');
        if(d && d.set){ d.set.call(el, v); } else { el.value = v; }
      }catch(e){ el.value = v; }
      el.dispatchEvent(new Event('input', {bubbles:true}));
      el.dispatchEvent(new Event('change', {bubbles:true}));
      el.dispatchEvent(new Event('blur', {bubbles:true}));
    }
    var pws = document.querySelectorAll('input[type=password]');
    var pw = null;
    for(var i = 0; i < pws.length; i++){ if(vis(pws[i])){ pw = pws[i]; break; } }
    if(!pw) return 'noform';
    var scope = document;
    try{
      scope = pw.closest('form') || pw.closest('[role=dialog]') ||
        pw.closest('div[class*=modal]') || pw.closest('div[class*=dialog]') || document;
    }catch(e){}
    var user = null;
    var cands = scope.querySelectorAll('input');
    for(var j = 0; j < cands.length; j++){
      var el = cands[j];
      if(el.type === 'password' || el.type === 'hidden' || !vis(el)) continue;
      var tag = (el.getAttribute('placeholder') || '') + (el.getAttribute('name') || '') +
        (el.getAttribute('id') || '') + (el.type || '');
      if(/用户|邮箱|账号|帐号|email|user|name/i.test(tag)){ user = el; break; }
    }
    if(!user){
      for(var k = 0; k < cands.length; k++){
        var e2 = cands[k];
        if((e2.type === 'text' || e2.type === 'email' || !e2.type) && vis(e2)){ user = e2; break; }
      }
    }
    if(!user) return 'nouser';
    user.focus();
    setVal(user, $acc);
    pw.focus();
    setVal(pw, $pwd);
    var btn = null;
    var bs = scope.querySelectorAll('button,[role=button],input[type=submit],a,div[class*=btn]');
    for(var m = 0; m < bs.length; m++){
      var txt = ((bs[m].innerText || bs[m].value || '') + '').replace(/\s+/g, '');
      if((txt === '登录' || txt === '登陆' || txt === '立即登录') && vis(bs[m])){ btn = bs[m]; break; }
    }
    if(btn){ btn.click(); return 'ok'; }
    try{
      if(pw.form && pw.form.requestSubmit){ pw.form.requestSubmit(); return 'ok'; }
      if(pw.form && pw.form.submit){ pw.form.submit(); return 'ok'; }
    }catch(e){}
    pw.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter', keyCode:13, bubbles:true}));
    pw.dispatchEvent(new KeyboardEvent('keyup', {key:'Enter', keyCode:13, bubbles:true}));
    return 'ok';
  }catch(e){ return 'noform'; }
})();
"""
    }

    /**
     * 哔咔原生登录表单：读站点当前状态（登录票是否已落地、站点报的错误文案、登录窗是否还在）。
     *
     * @return `{"token":true/false,"err":"...","form":true/false}`
     */
    fun picaLoginStateJs(): String = """
(function(){
  try{
    var tk = false;
    try{ tk = !!(localStorage.getItem('token') || localStorage.getItem('refreshToken')); }catch(e){}
    var t = '';
    try{ t = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 1200) : ''; }catch(e){}
    var err = '';
    var m = t.match(/(用户名或密码错误|账号或密码错误|密码错误|用户名不存在|账号不存在|登录失败|网络错误|请求失败|尝试次数过多|验证码[^\n]{0,8})/);
    if(m) err = m[1];
    var form = false;
    try{ form = !!document.querySelector('input[type=password]'); }catch(e){}
    return JSON.stringify({token: tk, err: err, form: form});
  }catch(e){ return ''; }
})();
""".trimIndent()

    /** 登录入口配置 */
    data class Spec(
        val id: String,
        val name: String,
        /**
         * WebView 中打开的登录页026-11-09 实测可访问）
         * 有独立登录页的图源直接指向登录表单页；站点把登录做成首页弹窗的图源才指向首页
         */
        val loginUrl: String,
        /** 该站Cookie 归属域名（子域名一并匹配） */
        val cookieHosts: List<String>,
        /**
         * 该图源的登录方式（供登录窗口顶部的标签展示）
         * 取值按各站登录页实测到的表单字段归纳：页面上有 password 输入框记为账号密码
         * 有手机号 / 验证码字样记为验证码、有二维码记为扫码，不凭印象填写
         */
        val methodLabel: String,
        /** 登录页说明：展示在图源管理页的提示中（登录窗口内不再显示介绍文字*/
        val note: String,
        /**
         * 备用登录入口：当主入口打不开或没有登录入口时，登录窗口顶部「换入口」按此顺序切换
         * 全部为联网实测可访问的地址，不填猜测值
         */
        val altUrls: List<String> = emptyList(),
        /** 是否需要桌面版 User-Agent（站点在移动版页面里不提供登录入口时开启） */
        val desktopUa: Boolean = false,
        /**
         * 需要顺带唤起的本机 App（微/ QQ 授权登录用）
         * 包名 + 显示名，点击后交由系统启动已安装的客户端，不注入任何凭据
         */
        val appTargets: List<AppTarget> = emptyList(),
        /**
         * 登录入口藏在首页里（站点没有独立登录页，靠点右上角「登录」弹窗）时为 true
         * 登录窗口会在页面加载完成后自动在页面里找一次「登录」按钮并点开
         * 用户也可以随时点顶部「点开登录」重试
         */
        val autoOpenLogin: Boolean = false,
        /**
         * 分流（线路发现）接口：站点主域常被墙或超时，需要先请求这个接口
         * 由它 301 到一个当前可用的镜像域名，再在登录窗口里打开该域名
         * 目前只有哔咔漫画需要（与哔App 内「分1/2/3」是同一机制）
         */
        val divertUrl: String? = null,
        /**
         * 登录态存在网localStorage 而非 Cookie 的站点（如哔咔网页版token 存在
         * localStorage `token` 键）用这JS 探测：返回账号名表示已登录，返回空串表示未登录
         * 填了它的图源，登录窗口的「完成登录」改为以该探测结果为准，不再依赖 Cookie 是否变化
         */
        val loginProbe: String? = null,
        /**
         * 登录入口藏在引导/ 弹窗后面的站点（如哔咔网页版首屏是「选择访问方式」引导页
         * 要先点「网页版」并关掉线路测速弹窗才能看到登录表单）用这JS 自动引导
         * 每个页面加载完成后执行一次；脚本只做点击，不填写、不提交任何表单
         */
        val leadScript: String? = null,
        /**
         * 不把站点网页画面给用户看的图源（腾讯动漫微信扫码）：
         * WebView 隐到 1dp 后台照常加载授权页，登录窗口只把页面里的二维码图片取出来
         * 单独摆成一张原生卡片；扫码确认后自动检测登录票据并落库，全程不出现任何网页元素。
         */
        val qrOnly: Boolean = false,
        /**
         * 用 GJ comic 自己的原生账号密码表单登录（不给用户看站点网页）：
         * WebView 隐到 1dp 后台照常过站点引导、弹出站点登录窗，
         * 用户在原生输入框里填完点登录后，由 [picaFillSubmitJs] 把账号密码填进站点表单并提交，
         * 只在本地窗口内进行，不采集、不外传。
         * 目前只有哔咔网页版需要（站点把登录做成首页弹窗，网页画面又长又乱）。
         */
        val nativePassword: Boolean = false
    )

    /** 站外授权登录要唤起的本机 App */
    data class AppTarget(val label: String, val packageName: String)

    /** 11 个提供账号登录的图源（7 个原生 + 4 个 Venera 脚本源，2026-11-27 移除快看 / SF 残留后核对）*/
    val specs: List<Spec> = listOf(
        Spec(
            id = "copymanga",
            name = "拷贝漫画",
            loginUrl = "https://www.mangacopy.com/",
            cookieHosts = listOf(
                "mangacopy.com",
                "copymanga.com",
                "copy-manga.com",
                "manga2026.xyz",
                "copy202601.com",
                "copy5000.com",
                "copy4000.com"
            ),
            methodLabel = "App 内账号密码直连",
            note = "拷贝漫画从 2026-12 起对未登录请求收紧风控：分类 / 搜索列表还能看，但详情与章节接口返回 code=210、章节列表为空。" +
                "这里用拷贝漫画自己的账号接口（/api/v3/login，密码按站点规则做一次 base64(密码-1729) 编码）在 App 内直接登录，" +
                "不打开网页、不需要扫码；登录成功后拿到的 token 会自动加到该图源所有接口请求的 authorization 头，" +
                "退出登录时一并清除。账号需先在拷贝漫画官方 App 或官网注册。",
            altUrls = listOf(
                "https://www.mangacopy.com/",
                "https://mangacopy.com/"
            )
        ),
        Spec(
            id = "baozimh",
            name = "包子漫画",
            loginUrl = "https://cn.webmota.com/",
            cookieHosts = listOf("webmota.com", "baozimh.com"),
            methodLabel = "扫码 / 账号登录（站内弹窗）",
            note = "包子漫画没有独立登录页（cn.webmota.com/login、user、signin 实测均为站点 404 页），登录入口在站点首页——进入首页后自动点开一次右上角登录框，没弹出可点顶部「点开登录」。原主域 cn/www.baozimh.com 在本机被 403 或连接重置，故默认走可直连的同源镜像 cn.webmota.com，点「换入口」可切到其它镜像。",
            altUrls = listOf(
                "https://cn.webmota.com/",
                "https://www.baozimh.com/",
                "https://cn.baozimh.com/"
            ),
            desktopUa = true,
            autoOpenLogin = true
        ),
        Spec(
            id = "picacomic",
            name = "哔咔漫画",
            loginUrl = "https://picawang.com/",
            cookieHosts = listOf(
                "picawang.com",
                "picacomic.com",
                "picawang.top",
                "bikawebapp.com",
                "fanjugou17.top",
                "lbp2025.net"
            ),
            methodLabel = "账号密码（网页版）",
            note = "哔咔官方 App 接口带私有签名校验，本图源不逆向该签名，登录改用哔咔网页版（PicaWeb）。" +
                "2026-11-09 实测：官方主域 picacomic.com 与镜像 pica.fanjugou17.top（Cloudflare 520）均不可用，" +
                "picawang.com 可直连，故默认打开它；点「换入口」可按 分流接口 → 其它镜像 顺序切换，全部打不开时会明确提示。" +
                "网页版首屏是「选择访问方式」引导页：自动点「网页版」→ 线路测速弹窗自动选一条可用线路 →" +
                "站点随后弹出「用户名/邮箱 + 密码」登录窗，在那里输入哔咔账号即可（官方 App 用分身能登，网页版同样能登）。" +
                "没自动跳过去就手动点「网页版」再选线路。登录态存在网页版 localStorage（token），" +
                "点「完成登录」时以网页里的登录态为准，不看 Cookie。",
            altUrls = listOf(
                "https://301.lbp2025.net/app/maccms/domain/move?subdomain=pica&scheme=https",
                "https://bikawebapp.com/"
            ),
            // 登录态在 localStorage token 键（共享前端常量 L="token"），Cookie 里查不到
            loginProbe = """
                (function(){
                  try{
                    var t = localStorage.getItem('token');
                    if(!t) return '';
                    var name = '';
                    try{
                      var raw = localStorage.getItem('user_info') || localStorage.getItem('userInfo') || '';
                      var u = raw ? JSON.parse(raw) : null;
                      if(u) name = u.name || u.nickname || u.email || u.username || '';
                    }catch(e){}
                    return name ? String(name) : '已登录（网站账号）';
                  }catch(e){ return ''; }
                })();
            """.trimIndent(),
            // 2026-11-26 核对：picawang.com 已直接是 PicaWeb 站内应用（单页应用，无「选择访问方式」引导页、
            // 无线路测速弹窗），旧引导脚本还在找「网页版」按钮，点了没反应 → 表现为「哔咔无法登录」。
            // 现在改为：登录窗口打开即自动点右上角「登录 / 注册」，弹出账号密码框后由 App 内表单自动填写提交。
            autoOpenLogin = true,
            // 登录界面用 GJ comic 原生账号密码表单：站点网页只作为后台通道去提交与读结果
            nativePassword = true
        ),
        Spec(
            id = "gzhman",
            name = "G站漫画",
            loginUrl = "https://m.g-mh.org/login",
            cookieHosts = listOf("g-mh.org", "godamh.com", "godamanga.com"),
            methodLabel = "邮箱 / 密码",
            note = "已在 G站漫画的邮箱 / 密码登录页（m.g-mh.org/login）。该站域名会在 godamh.com、godamanga.com 之间切换，登录后 Cookie 一并保存。",
        ),
        Spec(
            id = "zymk",
            name = "知音漫客",
            loginUrl = "https://www.zymk.cn/",
            cookieHosts = listOf("zymk.cn"),
            methodLabel = "账号密码 / 手机验证码 / 扫码",
            note = "知音漫客的 /login.htm 在 WebView 里会按 UA 跳到移动版 m.zymk.cn 并落到站点 404 页（真机反馈的「登录页 404」就是这个原因），" +
                "因此登录窗口改为直接开桌面版首页，加载完成后自动点一次顶部「登录」，弹出登录框后在这里输入账号密码 / 扫码；" +
                "没弹出时点顶部「点开登录」重试，仍不行点「换入口」直达 /login.htm。",
            altUrls = listOf(
                "https://www.zymk.cn/",
                "https://www.zymk.cn/login.htm"
            ),
            desktopUa = true,
            autoOpenLogin = true
        ),
        Spec(
            id = "manhuaren",
            name = "漫画人",
            loginUrl = "https://www.manhuaren.com/login",
            cookieHosts = listOf("manhuaren.com"),
            methodLabel = "账号密码 / 手机验证码",
            note = "已在漫画人的用户登录页（www.manhuaren.com/login）。登录后可看账号书架与阅读记录。",
        ),
        Spec(
            id = "zaimanhua",
            name = "再漫画",
            loginUrl = "https://www.zaimanhua.com/",
            cookieHosts = listOf("zaimanhua.com"),
            methodLabel = "App 内账号密码直连",
            note = "再漫画改为 App 内直连登录：账号密码在 App 内提交到再漫画自己的账号接口（account-api.zaimanhua.com/v1/login/passwd），登录过程不打开任何网页；" +
                "表单填手机号/用户名 + 密码即可。需要扫码或手机验证码时，再点卡片上的「改用网页登录」。" +
                "网页兜底入口仍是站点首页右上角的登录框。",
            autoOpenLogin = true
        ),
        Spec(
            id = "bilibili",
            name = "哔哩哔哩漫画",
            loginUrl = "https://passport.bilibili.com/login",
            cookieHosts = listOf("bilibili.com", "bilivideo.com", "biliapi.net"),
            methodLabel = "账号密码 / 手机验证码 / 扫码",
            note = "哔哩哔哩漫画未登录只能看试读章节，登录后站点下发的 SESSDATA 用于取章节、评论与书架。" +
                "通行证登录页 passport.bilibili.com/login 于 2026-11-25 实测可访问（状态 200），" +
                "登录窗口固定用桌面版 User-Agent 打开，扫码与短信验证码都能用；" +
                "登录完成后 Cookie 落库，图源请求自动携带，点条目里的「已登录」可核对识别到的账号。",
            altUrls = listOf("https://passport.bilibili.com/login"),
            desktopUa = true
        ),
        Spec(
            id = "venera_baihehui",
            name = "百合会",
            loginUrl = "https://www.yamibo.com/user/login",
            cookieHosts = listOf("yamibo.com"),
            methodLabel = "账号密码",
            note = "百合会脚本按 www.yamibo.com 的登录 Cookie 判定登录态，登录页 2026-11-25 实测可访问（状态 200）。" +
                "在这里输入百合会账号密码登录后点右上角「完成」，Cookie 保存给脚本源使用；" +
                "论坛版登录页可点顶部「换入口」切换（bbs.yamibo.com 同样实测可访问）。",
            altUrls = listOf(
                "https://www.yamibo.com/user/login",
                "https://bbs.yamibo.com/member.php?mod=logging&action=login"
            )
        ),
        Spec(
            id = "venera_manhuagui",
            name = "漫画柜",
            loginUrl = "https://www.manhuagui.com/",
            cookieHosts = listOf("manhuagui.com", "myhuagui.com"),
            methodLabel = "站内账号登录",
            desktopUa = true,
            note = "漫画柜脚本的登录接口在 tools.myhuagui.com，登录态以 Cookie 形式生效。" +
                "2026-11-25 实测：桌面域 www.manhuagui.com 可打开，但移动域 m.manhuagui.com 连接超时——" +
                "过去点登录一直转圈，就是 WebView 用移动 UA 打开后被站点重定向到 m.manhuagui.com。" +
                "现在固定用桌面版 User-Agent 打开 www.manhuagui.com；www.myhuagui.com 本机连接被重置。" +
                "若仍打不开，说明需要能访问该站的网络环境（代理），也可点顶部「导入登录态」粘贴浏览器 Cookie。",
            altUrls = listOf("https://www.manhuagui.com/", "https://www.myhuagui.com/")
        ),
        Spec(
            id = "venera_mycomic",
            name = "MYCOMIC",
            loginUrl = "https://mycomic.com/cn",
            cookieHosts = listOf("mycomic.com"),
            methodLabel = "Cloudflare 验证 / 导入 Cookie",
            note = "MYCOMIC 没有账号注册与登录框，拦在前面的是 Cloudflare 的人机校验。" +
                "需要说明的是：打开网页不一定弹出「Verify you are human」勾选框——Cloudflare 放行时页面会直接正常显示，看不到任何验证控件，" +
                "这种情况说明校验已经过了，直接点「完成登录」把 Cookie 保存下来即可；" +
                "只有页面显示 403 / 空白 / 被拦截提示时才需要处理：先点顶部「换入口」重开一次，仍被拦就在 App 内粘贴电脑浏览器里的 Cookie（最稳）。" +
                "（2026-11-25 实测本机直连 mycomic.com 及 /api/* 曾被 403 拦截，故默认不自动弹网页。）",
            altUrls = listOf("https://mycomic.com/cn", "https://mycomic.com/")
        ),
        Spec(
            id = "venera_komiic",
            name = "KOMIIC",
            loginUrl = "https://komiic.com/",
            cookieHosts = listOf("komiic.com"),
            methodLabel = "App 内账号密码直连",
            note = "KOMIIC 改为 App 内直连登录：邮箱 + 密码在 App 内提交到 komiic.com/api/login 换 token，" +
                "token 直接写进脚本源存储，登录过程不打开网页。2026-11-25 实测本机访问 komiic.com:443 时 TLS 握手被重置" +
                "（该站被 Cloudflare 拦在国内网络外），直连失败会在卡片上明确提示需要代理；" +
                "仍想走网页时点卡片上的「改用网页登录」。",
            autoOpenLogin = true
        )
    )

    fun spec(id: String): Spec? = specs.firstOrNull { it.id == id }

    // ------------------------------------------------------- 脚本源登录兜底

    /**
     * 脚本源（assets/venera/sources 里的源）原本没有登录配置，登录窗口只能显示
     * 「该图源不需要登录」，导致百合会 / komiic / MYCOMIC 这类必须登录的源无法保存登录态。
     *
     * 这里给脚本源按站点地址补一份最小可用配置：登录页 = 站点首页（站点把登录做成弹窗时
     * 由登录窗口自动点开），Cookie 归属域名取站点主域，登录后由 [cookieHeaderFor] 一并注入。
     * 只补 Cookie，不注入任何凭据。
     */
    private val dynamicSpecs = LinkedHashMap<String, Spec>()
    private var loadingDynamic = false

    /** 动态配置是否已完整扫描过一遍（图源清单变化时由 [invalidateDynamic] 复位） */
    private var dynamicLoaded = false

    /** 由站点地址推导 Cookie 归属域名（含 www 变体）；域名不可信时返回空，避免生成打不开的登录入口 */
    private fun hostsOf(url: String): List<String> = runCatching {
        val host = java.net.URI(url).host.orEmpty().lowercase()
        if (host.isBlank()) emptyList()
        else if (!com.gcomic.app.data.online.script.VeneraSources.plausibleHost(host)) emptyList()
        else listOf(host, host.removePrefix("www.")).distinct().filter { it.isNotBlank() }
    }.getOrElse { emptyList() }

    /**
     * 站点根首页：脚本里的站点地址常是 api / cdn / static 这类资源子域，直接当登录页打开会得到
     * JSON、图片或 403。登录要落到站点主域首页，站内登录入口由登录窗口自动点开。
     */
    private fun siteRootOf(url: String): String = runCatching {
        val uri = java.net.URI(url)
        val host = uri.host.orEmpty().lowercase()
        if (!com.gcomic.app.data.online.script.VeneraSources.plausibleHost(host)) return ""
        val scheme = if (uri.scheme.equals("http", true)) "http" else "https"
        val parts = host.split(".")
        var i = 0
        while (parts.size - i > 2) {
            val head = parts[i]
            val resource = head in setOf(
                "api", "mapi", "cdn", "static", "assets", "asset", "img", "pic", "picacg",
                "file", "files", "upload", "download", "res", "media", "ws", "socket", "s3", "oss"
            ) || head.startsWith("cdn-") || head.startsWith("api-") ||
                head.matches(Regex("^(img|pic|file|res)\\d+$"))
            if (!resource) break
            i++
        }
        val root = parts.drop(i).joinToString(".")
        if (!com.gcomic.app.data.online.script.VeneraSources.plausibleHost(root)) "" else "$scheme://$root"
    }.getOrElse { "" }

    /** 脚本源按站点地址生成的登录配置 */
    private fun dynamicSpecOf(source: ComicSource): Spec? {
        val site = (source as? com.gcomic.app.data.online.script.VeneraComicSource)?.siteUrl.orEmpty()
        if (site.isBlank()) return null
        // 登录页统一用站点根首页：脚本声明的地址常常是接口/资源域，不能直接当登录页
        val root = siteRootOf(site).ifBlank { site }
        val hosts = hostsOf(root).ifEmpty { hostsOf(site) }
        if (hosts.isEmpty()) return null
        return Spec(
            id = source.id,
            name = source.name,
            loginUrl = root,
            cookieHosts = hosts,
            methodLabel = "站内网页登录",
            note = "该图源走站点网页登录：在登录窗口里用站点自己的账号登录一次，登录态（Cookie）保存后，" +
                "该图源的推荐页、分类页、搜索页与阅读都会自动带上；站点把登录做成弹窗时，登录窗口会自动点开一次登录入口。",
            autoOpenLogin = true
        )
    }

    /** 已登记的脚本源登录配置（进程内缓存，随图源清单一并刷新） */
    private fun ensureDynamic(context: Context?) {
        if (loadingDynamic) return
        val ctx = context ?: return
        if (dynamicLoaded) return
        loadingDynamic = true
        try {
            // 内置脚本源与用户自行导入的脚本源都要覆盖，否则自定义源在图源管理页没有登录入口
            val sources = runCatching {
                com.gcomic.app.data.online.script.VeneraSources.builtIn(ctx) +
                    com.gcomic.app.data.online.script.VeneraSources.custom(ctx)
            }.getOrElse { emptyList() }
            for (s in sources) {
                if (spec(s.id) != null) continue
                val d = dynamicSpecOf(s) ?: continue
                dynamicSpecs[d.id] = d
            }
            dynamicLoaded = true
            android.util.Log.d(
                "SourceLogin",
                "脚本源登录配置：" + dynamicSpecs.size + " 个可登录 / 共 " + sources.size + " 个脚本源"
            )
        } catch (_: Throwable) {
        } finally {
            loadingDynamic = false
        }
    }

    /** 图源清单变化（导入 / 删除自定义脚本）后作废动态登录配置，下次取用时重新登记 */
    fun invalidateDynamic() {
        if (loadingDynamic) return
        dynamicSpecs.clear()
        dynamicLoaded = false
    }

    /** 登录页取配置：原生图源走 [specs]，脚本源走按站点地址生成的兜底配置 */
    fun specFor(context: Context?, id: String): Spec? =
        spec(id) ?: run {
            ensureDynamic(context)
            dynamicSpecs[id]
        }

    /** 该图源是否有登录方式可走（失败页据此决定要不要给登录入口） */
    fun loginable(context: Context?, id: String): Boolean = specFor(context, id) != null

    /**
     * 网页通道脚本：给「只能在站内网页里检/ 阅读」的图源（目前只有哔咔漫画）用
     *
     * [url] 的域名判断是否注入，不认识返null。注入内容只做点击与关闭弹窗
     * （点「网页版」引导页、选一条可用线路、关掉「会话已过期」提示、点「重试」）
     * 不填写、不提交任何表单，也不碰任何账号凭据
     */
    fun webChannelScript(url: String): String? {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrNull().orEmpty().lowercase()
        return when {
            host.endsWith("picawang.com") ||
                host.endsWith("picawang.top") ||
                host.endsWith("bikawebapp.com") ||
                host.endsWith("fanjugou17.top") -> picaWebChannelJs(url)

            else -> null
        }
    }

    /**
     * 只有检索页才需要「登录完自动跳回检索页」；登录入口本身不做跳转
     * 否则用户登完会被立刻带离登录页，看不到登录结果
     */
    private fun picaWebChannelJs(url: String): String =
        picaWebScript(if (url.contains("/comics/search")) url else null)

    /** 生成可安全内联进 JS 的单引号字符串字面量 */
    private fun jsString(value: String): String {
        val sb = StringBuilder("'")
        for (c in value) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '\'' -> sb.append("\\'")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '<' -> sb.append("\\u003c")
                '>' -> sb.append("\\u003e")
                else -> sb.append(c)
            }
        }
        return sb.append("'").toString()
    }


    /**
     * 该图源可切换的全部登录入口：主入口在前，备用入口按序去重
     * 登录窗口的「换入口」按此列表循环，用于绕开某个入口 404 / 无登录按钮的情况
     */
    fun entries(spec: Spec): List<String> =
        (listOf(spec.loginUrl) + spec.altUrls).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * 分流解析：请求图源的分流接口，取301 跳转到的线路域名
     *
     * 哔咔漫画 App 内要先选「分流」（只有部分线路可访问）才能进登录页
     * 网页版把这个分流做成301 接口：返Location 就是当前可用线路
     * 这里按同样思路在打开登录页前先解析一次线路；解析失败返回 null
     * 由登录窗口退回已知可直连的默认线路
     */
    suspend fun resolveDivert(divertUrl: String): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val conn = (java.net.URL(divertUrl).openConnection() as java.net.HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 6000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("User-Agent", DIVERT_UA)
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (code !in 300..399 || location.isNullOrBlank()) return@runCatching null
            val normalized = when {
                location.startsWith("//") -> "https:$location"
                location.startsWith("http") -> location
                location.startsWith("/") -> java.net.URI(divertUrl).let { "${it.scheme}://${it.authority}$location" }
                else -> null
            } ?: return@runCatching null
            // 只保留「协+ 域名」作为登录入口，路径交给站点自身跳转
            val uri = java.net.URI(normalized)
            val origin = "${uri.scheme}://${uri.authority}/"
            origin.takeIf { uri.host.isNullOrBlank().not() }
        }.getOrNull()
    }

    /** 分流接口请求User-Agent（与网页版一致的普Chrome UA*/
    private const val DIVERT_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    /** 读取该图源在 WebView 中可能落 Cookie 的全部地址（登录态判断与退出登录用*/
    fun cookieUrls(spec: Spec): List<String> = buildList {
        addAll(entries(spec))
        spec.cookieHosts.forEach { host ->
            if (!host.endsWith("qq.com")) {
                add("https://$host/")
                add("https://www.$host/")
            } else {
                add("https://ac.qq.com/")
                add("https://xui.ptlogin2.qq.com/")
            }
        }
    }.distinct()

    /** 供界面观察的变更版本号（保存 / 退出登录后自增*/
    var revision by mutableIntStateOf(0)
        private set

    private var loaded = false
    private val saved: MutableMap<String, Saved> = mutableMapOf()

    private data class Saved(
        val cookie: String,
        val time: Long,
        val account: String = "",
        /** 登录态记在站点网页的 localStorage 里（如哔咔网页版 token），Cookie 可能为空 */
        val verified: Boolean = false
    )

    fun ensureLoaded(context: Context) {
        if (loaded) return
        saved.clear()
        val raw = prefs(context).getString(KEY_LOGINS, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                obj.keys().forEach { id ->
                    val item = obj.optJSONObject(id) ?: return@forEach
                    val cookie = item.optString("cookie", "")
                    val probed = item.optBoolean("verified", false)
                    if (cookie.isNotBlank() || probed) {
                        saved[id] = Saved(
                            cookie = cookie,
                            time = item.optLong("time", 0L),
                            account = item.optString("account", ""),
                            verified = probed
                        )
                    }
                }
            }
        }
        loaded = true
    }

    /** 是否已保存该图源的登Cookie */
    fun isLoggedIn(context: Context, id: String): Boolean {
        ensureLoaded(context)
        val record = saved[id] ?: return false
        return record.cookie.isNotBlank() || record.verified
    }

    /** 已登录图源的登录时间（毫秒）；未登录返回 null */
    fun loginTime(context: Context, id: String): Long? {
        ensureLoaded(context)
        return saved[id]?.time?.takeIf { it > 0L }
    }

    /** 已保存的 Cookie 原文；未登录返回 null */
    fun cookieFor(context: Context, id: String): String? {
        ensureLoaded(context)
        return saved[id]?.cookie
    }

    /**
     * 登录时从 Cookie 里识别出的账号标识（如腾uin、Buid）
     * 用于在图源管理页直接展示「登录的是哪个账号」，据此核对登录是否真的生效
     */
    fun accountFor(context: Context, id: String): String? {
        ensureLoaded(context)
        return saved[id]?.account?.takeIf { it.isNotBlank() }
    }

    /** 保存登录 Cookie（登录页点「完成」且检测到登录态时调用*/
    fun save(
        context: Context,
        id: String,
        cookie: String,
        account: String = "",
        verified: Boolean = false
    ) {
        ensureLoaded(context)
        val trimmed = cookie.trim()
        // verified=true 表示「站点网页里已拿到登录态」（如哔咔网页版 localStorage token），
        // 此时 Cookie 可能为空，仍需记成已登
        if (trimmed.isEmpty() && !verified) return
        // 账号识别不出时沿用上一次识别到的账号，避免第二次保存把它抹成空
        val name = account.trim().ifBlank { saved[id]?.account.orEmpty() }
        saved[id] = Saved(trimmed, System.currentTimeMillis(), name, verified)
        persist(context)
    }

    /**
     * 退出登录：清除保存Cookie，并尽力清掉 WebView 中该站点Cookie
     * 需在主线程调用（CookieManager WebView 体系）
     *
     * 无论此前是否存在登录记录都会写盘并自[revision]，保证图源管理页立刻还原
     * 「未登录 + 登录」按钮，不会残留「退出登录」按钮
     */
    fun logout(context: Context, id: String) {
        // 拷贝漫画的登录态是接口令牌（authorization: Token xxx），不在 Cookie 里，退出时单独清掉
        if (id == "copymanga") CopymangaAuth.clear(context)
        ensureLoaded(context)
        spec(id)?.let { clearWebViewCookies(it) }
        saved.remove(id)
        persist(context)
    }

    /**
     * 退出登录，并把站点网页里的登录态一起清掉（界面上的「退出登录」走这里）
     *
     * [logout] 只清本地记录与站Cookie，对哔咔这种把登录态放在网localStorage 的图源不够：
     * 网页里的 token 还在，下次打开检索页仍旧是登录状态，用户会以为「退出」没生效
     * 所以带 [Spec.loginProbe] 的图源额外用一个临WebView 打开站点首页，把 token 等键删掉再销毁
     * 清理失败（页面打不开 / 超时）不影响本地记录的清除
     */
    suspend fun logoutAndClearSite(context: Context, id: String) {
        val spec = spec(id)
        if (spec != null && spec.loginProbe != null) clearSiteStorage(context, spec)
        logout(context, id)
    }

    /** 用临WebView 打开站点首页，删除登录态相关的 localStorage */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun clearSiteStorage(context: Context, spec: Spec) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
                    val web = runCatching { WebView(context) }.getOrNull()
                    if (web == null) { cont.resume(Unit) {}; return@suspendCancellableCoroutine }
                    val cleanup = """
                        (function(){
                          try{
                            localStorage.removeItem('token');
                            localStorage.removeItem('user_info');
                            localStorage.removeItem('userInfo');
                            localStorage.removeItem('login_status');
                            return 'ok';
                          }catch(e){ return 'err'; }
                        })();
                    """.trimIndent()
                    web.settings.javaScriptEnabled = true
                    web.webViewClient = object : WebViewClient() {
                        /**
                         * 临时清理用 WebView 同样必须接管渲染进程崩溃回调：
                         * 只要有任何一个 WebView 没接管，Chromium 就会连宿主应用一起杀，
                         * 表现为「点退出登录后应用直接退出」。这里接管并直接结束清理流程。
                         */
                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: android.webkit.RenderProcessGoneDetail?
                        ): Boolean {
                            runCatching { web.destroy() }
                            if (cont.isActive) cont.resume(Unit) {}
                            return true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            runCatching {
                                view?.evaluateJavascript(cleanup) { _ ->
                                    runCatching { web.destroy() }
                                    if (cont.isActive) cont.resume(Unit) {}
                                }
                            }.onFailure {
                                runCatching { web.destroy() }
                                if (cont.isActive) cont.resume(Unit) {}
                            }
                        }
                    }
                    cont.invokeOnCancellation { runCatching { web.destroy() } }
                    runCatching { web.loadUrl(spec.loginUrl) }.onFailure {
                        runCatching { web.destroy() }
                        if (cont.isActive) cont.resume(Unit) {}
                    }
                }
            }
        }
    }

    /**
     * 按请求域名取要携带的 Cookie 头（[SourceCookieJar] 调用，不依赖 Context）
     * 域名后缀匹配：`api.picacomic.com` 命中 `picacomic.com`
     */
    fun cookieHeaderFor(host: String): String? {
        val target = host.lowercase()
        // 脚本源的登录配置是懒加载的，这里补一次，避免进程重启后登录态没有注入点
        if (dynamicSpecs.isEmpty()) runCatching { ensureDynamic(Http.appContextOrNull()) }
        val all = if (dynamicSpecs.isEmpty()) specs else specs + dynamicSpecs.values
        return all
            .filter { spec -> spec.cookieHosts.any { target == it || target.endsWith(".$it") } }
            .mapNotNull { saved[it.id]?.cookie }
            .filter { it.isNotBlank() }
            .joinToString("; ")
            .takeIf { it.isNotBlank() }
    }

    /** 登录时间展示文案（如 10-19 01:23），无中文格式串，避免编码问*/
    fun formatLoginTime(time: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(time))

    // ------------------------------------------------------------ 内部实现

    /** 尽力清除 WebView 中该站点Cookie（退出登录时调用，失败不影响本地登录态清除） */
    private fun clearWebViewCookies(spec: Spec) {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        runCatching {
            if (!manager.acceptCookie()) manager.setAcceptCookie(true)
            val urls = buildList {
                add(spec.loginUrl)
                spec.cookieHosts.forEach { host ->
                    add("https://$host/")
                    add("https://www.$host/")
                }
            }
            urls.distinct().forEach { url ->
                val raw = manager.getCookie(url) ?: return@forEach
                raw.split(";")
                    .map { it.substringBefore("=").trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { name -> manager.setCookie(url, "$name=; Max-Age=0; path=/") }
            }
            manager.flush()
        }
    }

    private fun persist(context: Context) {
        val obj = JSONObject()
        saved.forEach { (id, value) ->
            obj.put(
                id,
                JSONObject().apply {
                    put("cookie", value.cookie)
                    put("time", value.time)
                    if (value.account.isNotBlank()) put("account", value.account)
                    if (value.verified) put("verified", true)
                }
            )
        }
        prefs(context).edit().putString(KEY_LOGINS, obj.toString()).apply()
        revision++
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
