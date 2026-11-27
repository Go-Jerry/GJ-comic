package com.gcomic.app.ui.screens

/**
 * 登录窗口里「自动点开登录入口」用的页面脚本。
 *
 * 不少站点（包子、MYCOMIC、知音漫客等）没有独立登录页，登录是首页/弹窗式入口，
 * 因此登录窗口只能打开首页再看能不能把入口点开。旧脚本只扫主文档、只调 el.click()，
 * 在 SPA 站点上经常点不动（入口是带 pointer 事件的 div，或藏在同源 iframe 里），
 * 于是用户看到的就是「打开的网页不是登录页面」。
 *
 * 这里改进三点：
 * 1. 递归扫描同源 iframe，入口藏在框架页里也能找到；
 * 2. 只认「可点元素」（a / button / [role=button] / cursor:pointer），并排除
 *    「退出登录 / 注销 / 登出」这类反向入口，避免把已登录用户退出；
 * 3. 点击时补齐 pointer / mouse 事件序列再 click()，兼容 React / Vue 的合成事件。
 *
 * 返回 "true" 表示点到了入口，"false" 表示没找到（由界面提示用户点「点开登录」重试）。
 */
object LoginTapScript {

    const val JS: String = """
(function () {
  try {
    var KEYS = ['立即登录', '马上登录', '登录/注册', '登录', '登陆', '登入', '注册', 'sign in', 'log in', 'login', 'sign up'];
    var BAD = ['退出', '注销', '登出', 'logout', 'sign out'];
    function visible(el) {
      if (!el || !el.getBoundingClientRect) return false;
      var r = el.getBoundingClientRect();
      if (r.width < 6 || r.height < 6) return false;
      var st = window.getComputedStyle(el);
      if (!st || st.visibility === 'hidden' || st.display === 'none' || st.opacity === '0') return false;
      return true;
    }
    function clickable(el) {
      var tag = (el.tagName || '').toLowerCase();
      if (tag === 'a' || tag === 'button' || tag === 'input') return true;
      var role = (el.getAttribute && el.getAttribute('role') || '').toLowerCase();
      if (role === 'button' || role === 'link') return true;
      var st = window.getComputedStyle(el);
      return !!(st && st.cursor === 'pointer');
    }
    function fire(el) {
      try { el.scrollIntoView({ block: 'center' }); } catch (e) {}
      var r = el.getBoundingClientRect();
      var opt = { bubbles: true, cancelable: true, view: window,
                  clientX: r.left + r.width / 2, clientY: r.top + r.height / 2 };
      var names = ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'];
      for (var i = 0; i < names.length; i++) {
        var n = names[i];
        var ev = (n.indexOf('pointer') === 0 && window.PointerEvent)
          ? new PointerEvent(n, opt)
          : new MouseEvent(n, opt);
        el.dispatchEvent(ev);
      }
      try { if (el.click) el.click(); } catch (e) {}
    }
    function scan(doc) {
      var all = doc.querySelectorAll('a,button,[role="button"],[role="link"],div,span,li,i,img,p');
      var best = null, bestScore = -1;
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        var txt = ((el.innerText || el.textContent || '') + ' ' + (el.getAttribute && (el.getAttribute('title') || el.getAttribute('aria-label') || el.getAttribute('alt')) || '')).trim();
        if (!txt || txt.length > 24) continue;
        var low = txt.toLowerCase();
        var bad = false;
        for (var b = 0; b < BAD.length; b++) { if (low.indexOf(BAD[b]) >= 0) { bad = true; break; } }
        if (bad) continue;
        if (!visible(el) || !clickable(el)) continue;
        var score = -1;
        for (var k = 0; k < KEYS.length; k++) {
          if (low.indexOf(KEYS[k]) >= 0) { score = KEYS.length - k; break; }
        }
        if (score < 0) continue;
        // 文字越短越可能是入口按钮本身，避免点到包住整页的外层容器
        score += Math.max(0, 12 - txt.length);
        if (score > bestScore) { bestScore = score; best = el; }
      }
      return best;
    }
    var target = scan(document);
    if (!target) {
      var frames = document.querySelectorAll('iframe');
      for (var f = 0; f < frames.length; f++) {
        try {
          var d = frames[f].contentDocument;
          if (d) { target = scan(d); if (target) break; }
        } catch (e) {}
      }
    }
    if (!target) return 'false';
    fire(target);
    return 'true';
  } catch (e) {
    return 'false';
  }
})();
"""
}
