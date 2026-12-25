(function () {
    if (window.__tvInstalled) {
        if (window.__tvInit) window.__tvInit(true);
        return;
    }
    window.__tvInstalled = true;

    var SCROLLBAR_STYLE = '.__tv-focus{outline:4px solid #ff2442 !important;outline-offset:2px !important;box-shadow:0 0 0 7px rgba(255,36,66,.35) !important;border-radius:10px !important;}' +
        '::-webkit-scrollbar{width:10px;height:10px}::-webkit-scrollbar-thumb{background:#ff2442;border-radius:5px}' +
        '.__tv-toast{position:fixed;left:50%;bottom:44px;transform:translateX(-50%);z-index:2147483647;background:rgba(24,24,24,.94);color:#fff;font:600 20px/1.4 sans-serif;padding:12px 26px;border-radius:14px;pointer-events:none;max-width:82%;text-align:center;box-shadow:0 6px 24px rgba(0,0,0,.35);}';
    var CANDIDATE_SELECTOR = 'a[href],button,input,textarea,select,video,[role="button"],[tabindex],[contenteditable="true"],.like-wrapper,.collect-wrapper,.chat-wrapper,.share-wrapper,.close-circle,.arrow-controller';
    var APP_PROMO_SELECTOR = '.explore-bottom-cta,.xhs-home-download,.xhs-mobile-download,.xhs-download-attribution-qr,.xhs-download-attribution-trigger,.xhs-download-attribution-popover,[class*="open-app"],[class*="launch-app"],[class*="download-app"],[class*="app-banner"],[class*="smart-banner"]';
    var smoothSupported = false;
    try {
        smoothSupported = 'scrollBehavior' in document.documentElement.style;
    } catch (e) {}

    var lastHref = location.href;
    var lastScope = null;
    var lastAutoDismiss = 0;
    var lastInit = 0;
    var keepLogin = false;
    var keepLoginAt = 0;
    var userNavigated = false;
    var scopeChangedAt = 0;
    var requestedVideo = null;
    var lastPlaybackWarningAt = 0;
    var soundEnabled = typeof window.__tvSoundEnabled === 'boolean' ? window.__tvSoundEnabled : true;
    var autoNextEnabled = typeof window.__tvAutoNext === 'boolean' ? window.__tvAutoNext : true;
    var ddgWarnedHref = '';
    var commentsOpen = false;
    var lastFeedIndex = -1;
    var hudDimTimer = null;
    var mutationTimer = null;

    function nowMs() {
        return new Date().getTime();
    }

    function matches(el, sel) {
        if (!el || el.nodeType !== 1) return false;
        var fn = el.matches || el.webkitMatchesSelector || el.msMatchesSelector || el.mozMatchesSelector;
        if (!fn) return false;
        try {
            return fn.call(el, sel);
        } catch (e) {
            return false;
        }
    }

    function closestEl(el, sel) {
        while (el && el.nodeType === 1) {
            if (matches(el, sel)) return el;
            el = el.parentElement;
        }
        return null;
    }

    function hasClass(el, cls) {
        if (!el || typeof el.className !== 'string') return false;
        return (' ' + el.className + ' ').indexOf(' ' + cls + ' ') >= 0;
    }

    function textOf(el) {
        if (!el) return '';
        return String(el.textContent || '').replace(/\s+/g, ' ').trim();
    }

    function visible(el, rectOpt) {
        if (!el || el.nodeType !== 1 || el.hidden) return false;
        var r = rectOpt;
        if (!r) {
            try {
                r = el.getBoundingClientRect();
            } catch (e) {
                return false;
            }
        }
        if (r.width < 8 || r.height < 8) return false;
        var s;
        try {
            s = getComputedStyle(el);
        } catch (e2) {
            return false;
        }
        if (s.display === 'none' || s.visibility === 'hidden' || parseFloat(s.opacity) === 0) return false;
        var p = el.parentElement;
        if (p && p !== document.documentElement) {
            try {
                if (parseFloat(getComputedStyle(p).opacity) === 0) return false;
            } catch (e3) {}
        }
        return true;
    }

    function inViewport(el) {
        if (!el) return false;
        var r = el.getBoundingClientRect();
        return r.bottom > 2 && r.top < innerHeight - 2 && r.right > 2 && r.left < innerWidth - 2;
    }

    function injectStyle() {
        if (document.getElementById('__tv_style')) return;
        var style = document.createElement('style');
        style.id = '__tv_style';
        style.textContent = SCROLLBAR_STYLE;
        (document.head || document.documentElement).appendChild(style);
    }

    function toast(msg) {
        try {
            var old = document.getElementById('__tv_toast');
            if (old && old.parentNode) old.parentNode.removeChild(old);
            var d = document.createElement('div');
            d.id = '__tv_toast';
            d.className = '__tv-toast';
            d.textContent = msg;
            (document.body || document.documentElement).appendChild(d);
            window.setTimeout(function () {
                if (d && d.parentNode) d.parentNode.removeChild(d);
            }, 2400);
        } catch (e) {}
    }

    function isDdgPage() {
        return (location.hostname || '').indexOf('duckduckgo.com') >= 0;
    }

    function isLoginPage() {
        var p = location.pathname || '';
        return /^\/(?:[a-zA-Z-]+\/)?login(?:\/|$)/.test(p) || p.indexOf('/web-login/') >= 0;
    }

    function isNoAutoPath() {
        var p = (location.pathname || '') + (location.search || '');
        return isLoginPage() || p.indexOf('/search_result') >= 0;
    }

    function isBlockedPopupModal(m) {
        if (!m || m.nodeType !== 1) return false;
        var cls = typeof m.className === 'string' ? m.className : '';
        if (cls.indexOf('xhs-login-full-page') >= 0) return false;
        if (/login|feedback|nps|survey/i.test(cls)) return true;
        var t = textOf(m).slice(0, 280);
        return /登入|登录|掃碼|扫码|反饋|反馈|意見|意见|調查|调查|滿意度|满意度|NPS/i.test(t);
    }

    function findLoginModal() {
        var list = document.querySelectorAll('.xhs-login-modal,.xhs-adaptive-login-modal,.reds-modal.reds-modal-open,.login-modal');
        for (var i = 0; i < list.length; i++) {
            var m = list[i];
            if (!visible(m) || !inViewport(m)) continue;
            var cls = typeof m.className === 'string' ? m.className : '';
            var t = textOf(m).slice(0, 280);
            if (cls.indexOf('login') >= 0 || /登入|登录|掃碼|扫码/.test(t)) return m;
        }
        return null;
    }

    function findOpenModal() {
        if (isLoginPage()) {
            var login = findLoginModal();
            if (login) return login;
        }
        var list = document.querySelectorAll('.reds-modal.reds-modal-open');
        for (var i = 0; i < list.length; i++) {
            var m = list[i];
            if (!visible(m) || !inViewport(m)) continue;
            if (!isLoginPage() && isBlockedPopupModal(m)) continue;
            return m;
        }
        return null;
    }

    function findNoteMask() {
        var direct = document.querySelectorAll('.note-detail-mask,.outer-link-container');
        for (var d = 0; d < direct.length; d++) {
            var dm = direct[d];
            if (!visible(dm) || !inViewport(dm)) continue;
            var dr = dm.getBoundingClientRect();
            if (dr.width >= innerWidth * 0.6 && dr.height >= innerHeight * 0.6) return dm;
        }
        var scs = document.querySelectorAll('.note-scroller');
        for (var i = 0; i < scs.length; i++) {
            var sc = scs[i];
            if (!visible(sc) || !inViewport(sc)) continue;
            var p = sc.parentElement;
            while (p && p !== document.body && p !== document.documentElement) {
                if (p.querySelector && p.querySelector('.close-circle')) {
                    var r = p.getBoundingClientRect();
                    if (r.width >= innerWidth * 0.8 && r.height >= innerHeight * 0.8) return p;
                }
                p = p.parentElement;
            }
            var outer = closestEl(sc, '.outer-link-container');
            if (outer) return outer;
        }
        return null;
    }

    function resolveScopeState() {
        if (isLoginPage()) {
            var loginModal = findLoginModal();
            if (loginModal) {
                return { loginModal: loginModal, openModal: loginModal, noteMask: null, scope: loginModal };
            }
        }
        var openModal = null;
        var list = document.querySelectorAll('.reds-modal.reds-modal-open');
        for (var i = 0; i < list.length; i++) {
            var m = list[i];
            if (!visible(m) || !inViewport(m)) continue;
            if (!isLoginPage() && isBlockedPopupModal(m)) continue;
            openModal = m;
            break;
        }
        if (openModal) {
            return { loginModal: null, openModal: openModal, noteMask: null, scope: openModal };
        }
        var noteMask = findNoteMask();
        return { loginModal: null, openModal: null, noteMask: noteMask, scope: noteMask || document };
    }

    function activeScope() {
        return resolveScopeState().scope;
    }

    function closeButtonFor(modal, allowHidden) {
        if (!modal) return null;
        var sels = ['.xhs-third-party-close', '.xhs-adaptive-login-close', '.reds-modal-close', '[class*="close-icon"]', 'button[class*="close"]', '[class*="close-btn"]', '[role="button"][aria-label*="關閉"]', '[role="button"][aria-label*="关闭"]', '[role="button"][aria-label*="Close"]'];
        for (var s = 0; s < sels.length; s++) {
            var list = modal.querySelectorAll(sels[s]);
            for (var i = 0; i < list.length; i++) {
                if (allowHidden || visible(list[i])) return list[i];
            }
        }
        var all = modal.querySelectorAll('[class*="close"]');
        for (var j = 0; j < all.length; j++) {
            var el = all[j];
            if (!allowHidden && !visible(el)) continue;
            if (allowHidden) return el;
            var r = el.getBoundingClientRect();
            if (r.width <= 90 && r.height <= 90) return el;
        }
        return null;
    }

    function isCloseControl(el) {
        if (!el) return false;
        var cls = typeof el.className === 'string' ? el.className : '';
        if (/close|dismiss/i.test(cls)) return true;
        var aria = el.getAttribute ? (el.getAttribute('aria-label') || '') : '';
        return /關閉|关闭|close/i.test(aria);
    }

    function isSiteSearch(el) {
        if (!el) return false;
        if (el.id === 'search-input') return true;
        return !!closestEl(el, '.xhs-feed-centered-search');
    }

    function isAppPromoText(rawText) {
        if (!rawText) return false;
        var t = String(rawText).replace(/\s+/g, ' ').replace(/\bA\s+p\s+p\b/gi, 'App').trim();
        if (!t || t.length > 32) return false;
        return /^(打開|打开|下載|下载|開啟|开启|安裝|安装)\s*(rednote|小紅書|小红书)(\s*app)?$/i.test(t)
            || /^(打開|打开|下載|下载|開啟|开启)\s*app$/i.test(t)
            || /^(在\s*)?(rednote|小紅書|小红书|\bapp\b)\s*(內|内)\s*(打開|打开|觀看|观看|查看)$/i.test(t)
            || /^(open|download|get)\s+(in\s+)?(rednote|\bapp\b)$/i.test(t);
    }

    function isAppHandoff(el) {
        if (!el || el.nodeType !== 1) return false;
        if (el.tagName === 'A') {
            var curHref = el.getAttribute('href') || '';
            if (el.__tvPromoHref === curHref && typeof el.__tvPromo === 'boolean') return el.__tvPromo;
            var resA = false;
            if (matches(el, APP_PROMO_SELECTOR) || closestEl(el, '.xhs-download-attribution-qr,.explore-bottom-cta')) {
                resA = true;
            } else if (el.hasAttribute('href')) {
                var host = (el.hostname || '').toLowerCase();
                if (/^(xhsdiscover|intent|market):$/.test(el.protocol)) resA = true;
                else if (/^(rednote\.onelink\.me|apps\.apple\.com|itunes\.apple\.com|play\.google\.com)$/.test(host)) resA = true;
                else if (/^(www\.)?(rednote|xiaohongshu)\.com$/.test(host)
                    && (/^\/(?:[a-z-]+\/)?download(?:\/|$)/i.test(el.pathname) || /\.apk$/i.test(el.pathname))) {
                    resA = true;
                }
            }
            if (!resA && el.children.length <= 4 && isAppPromoText(textOf(el))) resA = true;
            el.__tvPromoHref = curHref;
            el.__tvPromo = resA;
            return resA;
        }
        if (typeof el.__tvPromo === 'boolean') return el.__tvPromo;
        var res = false;
        if (matches(el, APP_PROMO_SELECTOR) || closestEl(el, '.xhs-download-attribution-qr,.explore-bottom-cta')) {
            res = true;
        } else if (el.children.length <= 4 && isAppPromoText(textOf(el))) {
            res = true;
        }
        el.__tvPromo = res;
        return res;
    }

    function hideAppPromos() {
        try {
            var nodes = document.querySelectorAll(APP_PROMO_SELECTOR);
            for (var i = 0; i < nodes.length; i++) {
                if (nodes[i].style.display !== 'none') {
                    nodes[i].style.setProperty('display', 'none', 'important');
                }
            }
            var controls = document.querySelectorAll('button,a,[role="button"]');
            for (var j = 0; j < controls.length; j++) {
                var el = controls[j];
                if (el.__tvPromoChecked === 1) continue;
                if (el.style && el.style.display === 'none') {
                    el.__tvPromoChecked = 1;
                    continue;
                }
                var isPromo = (el.children.length <= 4 && isAppPromoText(textOf(el)))
                    || (el.tagName === 'A' && isAppHandoff(el));
                if (!isPromo) {
                    el.__tvPromoChecked = 1;
                    continue;
                }
                var qrWrap = closestEl(el, '.xhs-download-attribution-qr');
                var target = qrWrap || el;
                target.style.setProperty('display', 'none', 'important');
                el.__tvPromoChecked = 1;
            }
        } catch (e) {}
    }

    function needsLogin(el) {
        if (!el || isCloseControl(el) || isSiteSearch(el)) return false;
        var tag = el.tagName;
        var href = el.getAttribute ? (el.getAttribute('href') || '') : '';
        var aria = el.getAttribute ? (el.getAttribute('aria-label') || '') : '';
        if (tag === 'A') {
            if (/\/login\b|login/i.test(href)) return true;
            if (href && href.indexOf('/search_result') < 0) return false;
        }
        var cls = typeof el.className === 'string' ? el.className : '';
        if (/like-wrapper|collect-wrapper|chat-wrapper|follow-button/i.test(cls)) return true;
        if (closestEl(el, '.login-btn,.xhs-sidebar-login-link,.follow-button,.like-wrapper,.collect-wrapper,.chat-wrapper')) return true;
        var label = (textOf(el) + ' ' + aria).trim();
        if (label.length > 24) label = label.slice(0, 24);
        return /^(登入|登录|追蹤|追踪|关注|關注|按讚|點讚|点赞|收藏|留言|評論|评论|回覆|回复|發布|发布|通知|訊息|消息)/.test(label);
    }

    function candidates(scopeHint, nearViewport) {
        var scope = scopeHint || activeScope();
        if (scope === document && isDdgPage()) {
            var ddg = [];
            var picks = document.querySelectorAll('.result__a,.nav-link,.result__more,.btn--share');
            for (var d = 0; d < picks.length; d++) {
                var dp = picks[d];
                var dr = dp.getBoundingClientRect();
                if (visible(dp, dr) && (dp.getAttribute('target') || '') !== '_blank') {
                    dp.__tvRect = dr;
                    ddg.push(dp);
                }
            }
            if (ddg.length) return ddg;
        }
        var els = scope.querySelectorAll(CANDIDATE_SELECTOR);
        var out = [];
        var minTop = nearViewport && scope === document ? -innerHeight * 0.75 : -1e9;
        var maxTop = nearViewport && scope === document ? innerHeight * 1.75 : 1e9;
        for (var i = 0; i < els.length; i++) {
            var el = els[i];
            if (el.disabled || el.hidden) continue;
            var tag = el.tagName;
            if (tag === 'A' && el.getAttribute('target') === '_blank') continue;
            var ti = el.getAttribute('tabindex');
            if (ti !== null && parseInt(ti, 10) < 0 && !/^(A|BUTTON|INPUT|TEXTAREA|SELECT|VIDEO)$/.test(tag)) continue;
            var card = closestEl(el, 'section.note-item');
            if (card && !hasClass(el, 'cover')) continue;
            if (tag !== 'A') {
                var insideA = closestEl(el, 'a[href]');
                if (insideA && !hasClass(el, 'like-wrapper') && !hasClass(el, 'collect-wrapper') && !hasClass(el, 'chat-wrapper') && !hasClass(el, 'share-wrapper')) continue;
            }
            if (isAppHandoff(el)) continue;
            var r;
            try {
                r = el.getBoundingClientRect();
            } catch (eR) {
                continue;
            }
            if (r.width < 8 || r.height < 8) continue;
            if (r.bottom < minTop || r.top > maxTop) continue;
            if (r.width > innerWidth * 1.08 && r.height > innerHeight * 1.08) continue;
            if (!visible(el, r)) continue;
            el.__tvRect = r;
            out.push(el);
        }
        return out;
    }

    function current(scopeHint) {
        var scope = scopeHint || activeScope();
        var marked = document.querySelectorAll('.__tv-focus');
        for (var i = 0; i < marked.length; i++) {
            var m = marked[i];
            if (document.contains(m) && visible(m) && (scope === document || scope.contains(m))) return m;
        }
        var a = document.activeElement;
        if (a && a !== document.body && a !== document.documentElement && visible(a) && (scope === document || scope.contains(a))) return a;
        return null;
    }

    function focusEl(el) {
        if (!el) return;
        var old = document.querySelectorAll('.__tv-focus');
        for (var i = 0; i < old.length; i++) {
            if (old[i] !== el) old[i].classList.remove('__tv-focus');
        }
        var oldCards = document.querySelectorAll('.__tv-focus-card');
        for (var oc = 0; oc < oldCards.length; oc++) {
            oldCards[oc].classList.remove('__tv-focus-card');
        }
        el.classList.add('__tv-focus');
        var parentCard = closestEl(el, '.note-item');
        if (parentCard) {
            parentCard.classList.add('__tv-focus-card');
        }
        if (!el.hasAttribute('tabindex') && !/^(A|BUTTON|INPUT|TEXTAREA|SELECT|VIDEO)$/.test(el.tagName)) {
            // Keep TV-added controls eligible for later directional navigation.
            el.setAttribute('tabindex', '0');
        }
        if (document.activeElement && document.activeElement !== el && isTextEditable(document.activeElement)) {
            try {
                document.activeElement.blur();
            } catch (e0) {}
        }
        try {
            el.focus({
                preventScroll: true
            });
        } catch (e) {
            try {
                el.focus();
            } catch (e2) {}
        }
        reportEditing();
        ensureVisible(el);
    }

    function ensureVisible(el) {
        if (!el) return;
        var r = el.getBoundingClientRect();
        if (r.top < 56 || r.bottom > innerHeight - 16 || r.left < 6 || r.right > innerWidth - 6) {
            try {
                el.scrollIntoView({
                    block: 'center',
                    inline: 'center',
                    behavior: 'auto'
                });
            } catch (e) {
                try {
                    el.scrollIntoView();
                } catch (e2) {}
            }
        }
    }

    function canScrollY(el, dir) {
        if (!el || el.scrollHeight <= el.clientHeight + 16) return false;
        var s = getComputedStyle(el);
        if (s.overflowY !== 'auto' && s.overflowY !== 'scroll' && s.overflowY !== 'overlay') return false;
        if (dir > 0) return el.scrollTop + el.clientHeight < el.scrollHeight - 4;
        return el.scrollTop > 4;
    }

    function scrollableAncestor(el, dir) {
        var p = el;
        while (p && p !== document.body && p !== document.documentElement) {
            if (canScrollY(p, dir)) return p;
            p = p.parentElement;
        }
        return null;
    }

    function findNoteScroller(mask) {
        if (!mask) return null;
        var list = mask.querySelectorAll('.note-scroller');
        for (var i = 0; i < list.length; i++) {
            if (!visible(list[i])) continue;
            var s = getComputedStyle(list[i]);
            if ((s.overflowY === 'auto' || s.overflowY === 'scroll' || s.overflowY === 'overlay') && list[i].scrollHeight > list[i].clientHeight + 16) return list[i];
        }
        return null;
    }

    function scrollTarget(dir) {
        var cur = current();
        if (cur) {
            var anc = scrollableAncestor(cur, dir);
            if (anc) return anc;
        }
        if (findOpenModal()) return null;
        var mask = findNoteMask();
        if (mask) return findNoteScroller(mask);
        var doc = document.scrollingElement || document.documentElement;
        var pageScrollable = doc.scrollHeight > innerHeight + 100;
        var els = document.querySelectorAll('div,section,main');
        var best = null;
        var bestArea = 0;
        for (var i = 0; i < els.length; i++) {
            var el = els[i];
            if (el.scrollHeight <= el.clientHeight + 100 || el.clientHeight < innerHeight * 0.45 || el.clientWidth < innerWidth * 0.5) continue;
            var s = getComputedStyle(el);
            if (s.overflowY !== 'auto' && s.overflowY !== 'scroll' && s.overflowY !== 'overlay') continue;
            if (pageScrollable && s.position !== 'fixed' && s.position !== 'sticky') continue;
            var r = el.getBoundingClientRect();
            if (r.width < innerWidth * 0.5 || r.height < innerHeight * 0.45) continue;
            var area = r.width * r.height;
            if (area > bestArea) {
                bestArea = area;
                best = el;
            }
        }
        if (best) return best;
        return window;
    }

    function scrollByEl(el, dy, dx) {
        if (!el) return;
        if (el === window || el === document.documentElement || el === document.body) {
            var x = window.pageXOffset || (document.documentElement ? document.documentElement.scrollLeft : 0) || 0;
            var y = window.pageYOffset || (document.documentElement ? document.documentElement.scrollTop : 0) || 0;
            window.scrollTo(x + (dx || 0), y + (dy || 0));
            return;
        }
        if (dx) el.scrollLeft = (el.scrollLeft || 0) + dx;
        if (dy) el.scrollTop = (el.scrollTop || 0) + dy;
    }

    function refocusAfterScroll(preferX) {
        var cur = current();
        if (cur && inViewport(cur)) {
            var cr = cur.getBoundingClientRect();
            if (cr.top >= 0 && cr.bottom <= innerHeight) return;
        }
        var cs = candidates();
        var best = null;
        var bestScore = 1e18;
        for (var i = 0; i < cs.length; i++) {
            var el = cs[i];
            if (!inViewport(el)) continue;
            var r = el.getBoundingClientRect();
            var cx = r.left + r.width / 2;
            var cy = r.top + r.height / 2;
            var score = Math.abs(cx - preferX) * 0.9 + Math.abs(cy - innerHeight * 0.45) * 0.35 + Math.max(0, r.top - 140) * 0.4;
            if (score < bestScore) {
                bestScore = score;
                best = el;
            }
        }
        if (best) focusEl(best);
    }

    function firstCandidateInViewport() {
        var cs = candidates();
        var best = null;
        var bestScore = 1e18;
        for (var i = 0; i < cs.length; i++) {
            var el = cs[i];
            if (!inViewport(el)) continue;
            var r = el.getBoundingClientRect();
            var score = r.top * 0.8 + r.left * 0.07 - Math.min(r.width, 600) * 0.06;
            if (hasClass(el, 'close-circle')) score += 5000;
            if (score < bestScore) {
                bestScore = score;
                best = el;
            }
        }
        return best;
    }

    function focusFirst(scopeHint) {
        var state = scopeHint ? null : resolveScopeState();
        var scope = scopeHint || state.scope;
        var loginModal = state ? state.loginModal : (scope !== document ? findLoginModal() : null);
        if (scope !== document) {
            if (loginModal) {
                var btns = scope.querySelectorAll('button,[role="button"],input,a[href]');
                var preferred = null;
                var phonePreferred = null;
                var firstBtn = null;
                for (var i = 0; i < btns.length; i++) {
                    var b = btns[i];
                    if (!visible(b) || !inViewport(b) || isCloseControl(b)) continue;
                    var t = textOf(b);
                    if (!preferred && /QR|掃碼|扫码/i.test(t)) preferred = b;
                    if (!phonePreferred && /手機|手机/.test(t)) phonePreferred = b;
                    if (!firstBtn && (b.tagName === 'BUTTON' || b.tagName === 'INPUT')) firstBtn = b;
                }
                if (preferred) {
                    focusEl(preferred);
                    return;
                }
                if (phonePreferred) {
                    focusEl(phonePreferred);
                    return;
                }
                if (firstBtn) {
                    focusEl(firstBtn);
                    return;
                }
                var fc = firstCandidateInViewport();
                if (fc) focusEl(fc);
                return;
            }
            var vids = scope.querySelectorAll('video');
            for (var v = 0; v < vids.length; v++) {
                if (visible(vids[v]) && inViewport(vids[v])) {
                    focusEl(vids[v]);
                    return;
                }
            }
            var nextArrow = scope.querySelector('.arrow-controller.right:not(.forbidden)')
                || scope.querySelector('.arrow-controller.left:not(.forbidden)')
                || scope.querySelector('.arrow-controller');
            if (nextArrow && visible(nextArrow) && inViewport(nextArrow)) {
                focusEl(nextArrow);
                return;
            }
            var follow = scope.querySelector('.follow-button');
            if (follow && visible(follow) && inViewport(follow)) {
                focusEl(follow);
                return;
            }
            var fc2 = firstCandidateInViewport();
            if (fc2) focusEl(fc2);
            return;
        }
        if (isDdgPage()) {
            var links = document.querySelectorAll('.result__a');
            for (var k = 0; k < links.length; k++) {
                if (visible(links[k])) {
                    focusEl(links[k]);
                    return;
                }
            }
            if (document.readyState === 'complete' && ddgWarnedHref !== location.href) {
                ddgWarnedHref = location.href;
                toast('公開索引目前無搜尋結果，可按返回或改用站內搜尋');
            }
        }
        // 手機筆記是獨立頁，沒有桌面版的 note-scroller 彈層。
        // 先選可見影片，避免 OK 落到作者／推薦卡片而離開目前筆記。
        if (/\/(?:discovery\/item|explore)\/[^/]+/.test(location.pathname || '')) {
            var noteVideos = document.querySelectorAll('video');
            for (var nv = 0; nv < noteVideos.length; nv++) {
                if (visible(noteVideos[nv]) && inViewport(noteVideos[nv])) {
                    focusEl(noteVideos[nv]);
                    return;
                }
            }
        }
        var covers = document.querySelectorAll('section.note-item a.cover,a.reds-note-trigger[href*="/discovery/item/"]');
        var best = null;
        var bestScore = 1e18;
        for (var c = 0; c < covers.length; c++) {
            var cover = covers[c];
            if (!visible(cover)) continue;
            var r = cover.getBoundingClientRect();
            var score = r.top * 2.5 + r.left * 0.25 + (r.top < 0 ? 3000 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = cover;
            }
        }
        if (best) {
            focusEl(best);
            return;
        }
        var bigLinks = document.querySelectorAll('a[href*="/explore/"],a[href*="/discovery/item"]');
        for (var j = 0; j < bigLinks.length; j++) {
            var link = bigLinks[j];
            if (!visible(link) || !inViewport(link)) continue;
            var lr = link.getBoundingClientRect();
            if (lr.width > 90 && lr.height > 90) {
                focusEl(link);
                return;
            }
        }
        var fallback = firstCandidateInViewport();
        if (fallback) {
            focusEl(fallback);
            return;
        }
        var any = candidates();
        if (any.length) focusEl(any[0]);
    }

    function largestVisibleVideo() {
        var fullscreen = fullscreenVideo();
        if (fullscreen) return fullscreen;
        var vs = activeScope().querySelectorAll('video');
        var best = null;
        var bestArea = 0;
        for (var i = 0; i < vs.length; i++) {
            var v = vs[i];
            if (!visible(v) || !inViewport(v)) continue;
            var r = v.getBoundingClientRect();
            var a = r.width * r.height;
            if (a > bestArea) {
                bestArea = a;
                best = v;
            }
        }
        return best;
    }

    // 小紅書播放器（xgplayer）為了自動播放會把 volume 設成 0（畫面顯示靜音圖示），
    // 電視上沒有滑鼠手勢，播放器不會自己恢復音量，所以由 TV 腳本調回。
    function ensureSound(v) {
        if (!v || !soundEnabled) return false;
        var changed = false;
        try {
            if (v.muted) {
                v.muted = false;
                changed = true;
            }
            if (!(v.volume > 0.01)) {
                v.volume = 1;
                changed = true;
            }
        } catch (e) {}
        return changed;
    }

    function hasPlayableSource(v) {
        if (!v) return false;
        try {
            if (v.currentSrc) return true;
            if (v.getAttribute && v.getAttribute('src')) return true;
            if (v.querySelector && v.querySelector('source')) return true;
            if (v.readyState > 0) return true;
        } catch (e) {}
        return false;
    }

    function isNotePath() {
        return /\/(?:discovery\/item|explore)\/[^/]+/.test(location.pathname || '');
    }

    function syncVideoLoop(v) {
        if (!v) return;
        try {
            var desiredLoop = !autoNextEnabled;
            if (v.loop !== desiredLoop) {
                v.loop = desiredLoop;
            }
        } catch (e) {}
    }

    function tryPlay(v, isAuto) {
        if (!v) return;
        if (!isAuto) {
            v.__tvUserPaused = false;
        }
        requestedVideo = v;
        syncVideoLoop(v);
        ensureSound(v);
        try {
            var p = v.play();
            if (p && typeof p.catch === 'function') {
                p.catch(function (error) {
                    if (isAuto && error && error.name === 'NotAllowedError') {
                        try {
                            v.muted = true;
                            var p2 = v.play();
                            if (p2 && typeof p2.catch === 'function') p2.catch(function () {});
                        } catch (eMuted) {}
                        return;
                    }
                    showPlaybackFailure(v, error);
                });
            }
        } catch (error) {
            showPlaybackFailure(v, error);
        }
    }

    function autoPlayNoteVideo(scopeState) {
        if (document.hidden) return false;
        var state = scopeState || resolveScopeState();
        if (state.openModal) return false;
        var mask = state.noteMask;
        var container = mask || (isNotePath() ? document : null);
        if (!container) return false;
        var vs = container.querySelectorAll('video');
        var best = null;
        var bestArea = 0;
        for (var i = 0; i < vs.length; i++) {
            var cand = vs[i];
            var r = cand.getBoundingClientRect();
            if (r.width < 160 || r.height < 160) continue;
            if (!visible(cand, r)) continue;
            var area = r.width * r.height;
            if (area > bestArea) {
                bestArea = area;
                best = cand;
            }
        }
        if (!best || !hasPlayableSource(best)) return false;
        syncVideoLoop(best);
        if (best.__tvUserPaused) return false;
        if (!best.paused && !best.ended) {
            ensureSound(best);
            return true;
        }
        var key = (location.pathname || '') + '|' + (best.currentSrc || (best.getAttribute && best.getAttribute('src')) || 'ready');
        if (best.__tvAutoPlayedKey === key) return false;
        best.__tvAutoPlayedKey = key;
        tryPlay(best, true);
        return true;
    }

    function showPlaybackFailure(video, error) {
        if (video !== requestedVideo || document.hidden || !document.contains(video)) return;
        if (error && error.name === 'AbortError') return;
        var code = video.error ? video.error.code : 0;
        if (code === 1 || nowMs() - lastPlaybackWarningAt < 2400) return;
        var message = '影片無法開始播放';
        if (code === 2) message = '影片連線中斷';
        if (code === 3) message = '電視無法解碼這段影片';
        if (code === 4 || (error && error.name === 'NotSupportedError')) message = '影片來源無法在此電視播放';
        lastPlaybackWarningAt = nowMs();
        toast(message + (code ? '（媒體錯誤 ' + code + '）' : '') + '。可按返回回上一頁。');
    }

    document.addEventListener('error', function (event) {
        if (event.target === requestedVideo) showPlaybackFailure(requestedVideo);
    }, true);

    document.addEventListener('play', function (event) {
        var v = event.target;
        if (!v || v.tagName !== 'VIDEO') return;
        var r = v.getBoundingClientRect();
        if (r.width < 160 || r.height < 160) return;
        v.__tvUserPaused = false;
        syncVideoLoop(v);
        ensureSound(v);
    }, true);

    function onVideoReady(event) {
        var v = event.target;
        if (!v || v.tagName !== 'VIDEO') return;
        autoPlayNoteVideo();
    }
    document.addEventListener('loadedmetadata', onVideoReady, true);
    document.addEventListener('canplay', onVideoReady, true);

    document.addEventListener('ended', function (event) {
        var v = event.target;
        if (!v || v.tagName !== 'VIDEO') return;
        if (!autoNextEnabled || commentsOpen || document.hidden) return;
        var r = v.getBoundingClientRect();
        if (r.width < 160 || r.height < 160) return;
        var state = resolveScopeState();
        if (state.openModal || !state.noteMask) return;
        stepNote(1, true);
    }, true);

    function toggleVideo(v) {
        if (!v) return;
        try {
            if (v.paused) {
                v.__tvUserPaused = false;
                tryPlay(v, false);
            } else {
                v.__tvUserPaused = true;
                v.pause();
            }
        } catch (e) {}
    }

    function fullscreenVideo() {
        var fs = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement;
        if (!fs) return null;
        if (fs.tagName === 'VIDEO') return fs;
        var v = fs.querySelector ? fs.querySelector('video') : null;
        return v || null;
    }

    function syncPageFlags(hasNoteMask) {
        var root = document.documentElement;
        if (!root) return;
        if (isLoginPage()) root.classList.add('__tv-login-page');
        else root.classList.remove('__tv-login-page');
        if (commentsOpen) root.classList.add('__tv-comments-open');
        else root.classList.remove('__tv-comments-open');
        if (typeof hasNoteMask === 'boolean') {
            if (hasNoteMask) root.classList.add('__tv-note-open');
            else root.classList.remove('__tv-note-open');
        }
    }

    function isSiteHost() {
        var h = (location.hostname || '').toLowerCase();
        return h === 'www.rednote.com' || h === 'rednote.com'
            || h === 'www.xiaohongshu.com' || h === 'xiaohongshu.com';
    }

    function isUserLoggedOut() {
        return !!document.querySelector('#login-btn,.xhs-sidebar-login-link');
    }

    function findProfileLink() {
        if (isUserLoggedOut()) return null;
        var links = document.querySelectorAll('.side-bar a[href*="/user/profile/"],header a[href*="/user/profile/"]');
        return links.length ? links[0] : null;
    }

    function triggerLoginPage() {
        if (window.__tvNative && typeof window.__tvNative.openLogin === 'function') {
            try {
                window.__tvNative.openLogin();
                return;
            } catch (e) {}
        }
        location.href = 'https://www.rednote.com/zh/login';
    }

    function triggerNativeMenu() {
        if (window.__tvNative && typeof window.__tvNative.openMenu === 'function') {
            try {
                window.__tvNative.openMenu();
                return;
            } catch (e) {}
        }
        toast('長按遙控器 OK 鍵可開啟選單');
    }

    function ensureHeaderActions(hasNoteMask) {
        var existing = document.getElementById('__tv_header_actions');
        var hasHeader = !!document.querySelector('header.mask-paper,.header-container');
        var shouldShow = !hasNoteMask && !isLoginPage() && !isDdgPage() && (isSiteHost() || hasHeader);
        if (!shouldShow) {
            if (existing) existing.style.display = 'none';
            return;
        }
        if (!existing) {
            existing = document.createElement('div');
            existing.id = '__tv_header_actions';

            var loginBtn = document.createElement('button');
            loginBtn.id = '__tv_login_btn';
            loginBtn.type = 'button';
            loginBtn.className = 'tv-pill-btn tv-pill-btn-primary';
            loginBtn.addEventListener('click', function (ev) {
                ev.preventDefault();
                ev.stopPropagation();
                var profile = findProfileLink();
                if (profile && profile.href) {
                    location.href = profile.href;
                } else {
                    triggerLoginPage();
                }
            });

            var menuBtn = document.createElement('button');
            menuBtn.id = '__tv_menu_btn';
            menuBtn.type = 'button';
            menuBtn.className = 'tv-pill-btn';
            menuBtn.textContent = '選單';
            menuBtn.addEventListener('click', function (ev) {
                ev.preventDefault();
                ev.stopPropagation();
                triggerNativeMenu();
            });

            existing.appendChild(loginBtn);
            existing.appendChild(menuBtn);
            (document.body || document.documentElement).appendChild(existing);
        }
        existing.style.display = 'flex';
        var lb = document.getElementById('__tv_login_btn');
        if (lb) {
            lb.textContent = findProfileLink() ? '帳號' : '登入';
        }
    }

    function getFeedCovers() {
        var list = document.querySelectorAll('#exploreFeeds section.note-item a.cover,.feeds-container section.note-item a.cover');
        var out = [];
        for (var i = 0; i < list.length; i++) {
            out.push(list[i]);
        }
        return out;
    }

    function extractNoteId(str) {
        if (!str) return '';
        var m = String(str).match(/(?:discovery\/item|explore)\/([0-9a-zA-Z]+)/);
        return m ? m[1] : '';
    }

    function syncFeedIndexFromUrl() {
        var curId = extractNoteId(location.pathname || '');
        if (!curId) return lastFeedIndex;
        var covers = getFeedCovers();
        for (var i = 0; i < covers.length; i++) {
            var href = covers[i].getAttribute('href') || '';
            if (extractNoteId(href) === curId) {
                lastFeedIndex = i;
                return i;
            }
        }
        return lastFeedIndex;
    }

    function wakeNoteHud() {
        var meta = document.getElementById('__tv_note_meta');
        if (meta) meta.classList.remove('__tv-hud-dim');
        if (hudDimTimer) window.clearTimeout(hudDimTimer);
        hudDimTimer = window.setTimeout(function () {
            var m = document.getElementById('__tv_note_meta');
            if (m) m.classList.add('__tv-hud-dim');
        }, 4500);
    }

    function updateCommentsBtnText(mask) {
        var btn = document.getElementById('__tv_comments_btn');
        if (!btn) return;
        if (commentsOpen) {
            btn.textContent = '收起評論';
            return;
        }
        var countText = '';
        if (mask) {
            var countEl = mask.querySelector('.chat-wrapper .count,.total');
            if (countEl) {
                var raw = String(countEl.textContent || '').replace(/[^\d萬万千kK.+]/g, '').trim();
                if (raw) countText = ' ' + raw;
            }
        }
        btn.textContent = '評論' + countText;
    }

    function setCommentsOpen(open) {
        commentsOpen = !!open;
        syncPageFlags();
        var mask = findNoteMask();
        updateCommentsBtnText(mask);
        if (!mask) return;
        if (commentsOpen) {
            var sc = mask.querySelector('.note-scroller');
            var firstInComments = sc ? sc.querySelector('button,a[href]') : null;
            if (firstInComments && visible(firstInComments)) {
                focusEl(firstInComments);
            } else {
                var cbtn = document.getElementById('__tv_comments_btn');
                if (cbtn) focusEl(cbtn);
            }
        } else {
            wakeNoteHud();
            var vid = mask.querySelector('video');
            if (vid && visible(vid) && inViewport(vid)) {
                focusEl(vid);
                return;
            }
            var arrow = mask.querySelector('.arrow-controller.right:not(.forbidden)')
                || mask.querySelector('.arrow-controller.left:not(.forbidden)')
                || mask.querySelector('.arrow-controller');
            if (arrow && visible(arrow) && inViewport(arrow)) {
                focusEl(arrow);
                return;
            }
            var cb = document.getElementById('__tv_comments_btn');
            if (cb && visible(cb)) focusEl(cb);
        }
    }

    function ensureNoteHud(mask) {
        var old = document.getElementById('__tv_note_hud');
        if (!mask) {
            if (old && old.parentNode) old.parentNode.removeChild(old);
            if (commentsOpen) {
                commentsOpen = false;
                syncPageFlags();
            }
            return;
        }
        if (old && !mask.contains(old)) {
            if (old.parentNode) old.parentNode.removeChild(old);
            old = null;
        }
        if (!old) {
            old = document.createElement('div');
            old.id = '__tv_note_hud';

            var cbtn = document.createElement('button');
            cbtn.id = '__tv_comments_btn';
            cbtn.type = 'button';
            cbtn.addEventListener('click', function (ev) {
                ev.preventDefault();
                ev.stopPropagation();
                setCommentsOpen(!commentsOpen);
            });

            var meta = document.createElement('div');
            meta.id = '__tv_note_meta';
            meta.innerHTML = '<div class="__tv-meta-author"></div><div class="__tv-meta-title"></div><div class="__tv-meta-hint"></div>';

            old.appendChild(cbtn);
            old.appendChild(meta);
            mask.appendChild(old);
            wakeNoteHud();
        }
        updateCommentsBtnText(mask);
        var authorEl = mask.querySelector('.author-container .username,.author-wrapper .name');
        var titleEl = mask.querySelector('.note-scroller .title,#detail-title');
        var descEl = mask.querySelector('.note-scroller .desc,#detail-desc');
        var authorText = authorEl ? String(authorEl.textContent || '').replace(/\s+/g, ' ').trim() : '';
        var titleText = titleEl ? String(titleEl.textContent || '').replace(/\s+/g, ' ').trim() : '';
        if (!titleText && descEl) {
            titleText = String(descEl.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 72);
        }
        var covers = getFeedCovers();
        var idx = syncFeedIndexFromUrl();
        var posHint = covers.length > 1 && idx >= 0 ? ('（' + (idx + 1) + '/' + covers.length + '）') : '';
        var hudKey = (commentsOpen ? '1|' : '0|') + authorText + '|' + titleText + '|' + posHint + '|' + (autoNextEnabled ? '1' : '0');
        if (old.__tvHudKey === hudKey) return;
        old.__tvHudKey = hudKey;
        var mAuthor = old.querySelector('.__tv-meta-author');
        var mTitle = old.querySelector('.__tv-meta-title');
        var mHint = old.querySelector('.__tv-meta-hint');
        if (mAuthor) mAuthor.textContent = authorText ? ('@' + authorText) : '';
        if (mTitle) mTitle.textContent = titleText;
        if (mHint) {
            mHint.textContent = covers.length > 1
                ? ('▼ 下一篇 • ▲ 上一篇 • 右鍵 評論 • OK 播放／暫停 ' + posHint)
                : '右鍵 開啟評論 • OK 播放／暫停 • 返回 離開';
        }
    }

    function stepNote(delta, fromAutoNext) {
        var covers = getFeedCovers();
        if (!covers.length) return false;
        var idx = syncFeedIndexFromUrl();
        var targetIdx = idx < 0 ? 0 : idx + delta;
        if (targetIdx < 0) {
            toast('已經是第一篇筆記');
            return true;
        }
        if (targetIdx >= covers.length) {
            try {
                window.scrollBy(0, innerHeight * 0.9);
            } catch (e) {}
            if (fromAutoNext) {
                window.setTimeout(function () {
                    var fresh = getFeedCovers();
                    if (targetIdx < fresh.length && findNoteMask() && !commentsOpen) {
                        stepNote(1, false);
                    } else {
                        toast('已播完目前列表最後一篇');
                    }
                }, 900);
                return true;
            }
            toast('已到目前列表最後一篇，可按返回切換其他分類');
            return true;
        }
        var nextCover = covers[targetIdx];
        lastFeedIndex = targetIdx;
        commentsOpen = false;
        syncPageFlags(true);
        userNavigated = false;
        scopeChangedAt = nowMs();
        wakeNoteHud();
        try {
            nextCover.click();
        } catch (e2) {}
        toast((fromAutoNext ? '自動連播下一篇' : (delta > 0 ? '下一篇' : '上一篇')) + '（' + (targetIdx + 1) + '/' + covers.length + '）');
        scheduleInit(280);
        scheduleInit(950);
        window.setTimeout(function () {
            autoPlayNoteVideo();
        }, 250);
        window.setTimeout(function () {
            autoPlayNoteVideo();
        }, 700);
        window.setTimeout(function () {
            autoPlayNoteVideo();
        }, 1400);
        return true;
    }

    function dismissPopups(hasNoteMask) {
        if (isLoginPage()) return;
        var t = nowMs();
        var list = document.querySelectorAll('.xhs-login-modal:not(.xhs-login-full-page),.xhs-adaptive-login-modal,.login-modal,.reds-modal.reds-modal-open,.xhs-feedback-notice');
        for (var i = 0; i < list.length; i++) {
            var m = list[i];
            if (!isBlockedPopupModal(m)) continue;
            if (m.style) {
                m.style.setProperty('opacity', '0', 'important');
                m.style.setProperty('visibility', 'hidden', 'important');
                m.style.setProperty('pointer-events', 'none', 'important');
            }
            if (t - lastAutoDismiss >= 800) {
                var c = closeButtonFor(m, true);
                if (c) {
                    lastAutoDismiss = t;
                    try {
                        c.click();
                    } catch (e) {}
                }
            }
        }
        if (!hasNoteMask && document.body && document.body.style && document.body.style.overflow === 'hidden') {
            document.body.style.overflow = '';
        }
    }

    window.__tvScroll = function (dir, frac) {
        userNavigated = true;
        var d = Number(dir);
        if (d === 0 || isNaN(d)) d = 1;
        d = d < 0 ? -1 : 1;
        var mask = findNoteMask();
        if (mask && !commentsOpen) {
            wakeNoteHud();
            if (stepNote(d)) return;
        }
        var cur = current();
        var preX = innerWidth / 2;
        if (cur) {
            var cr = cur.getBoundingClientRect();
            preX = cr.left + cr.width / 2;
        }
        var target = scrollTarget(d);
        if (!target) return;
        scrollByEl(target, d * innerHeight * (Number(frac) || 0.85));
        window.setTimeout(function () {
            refocusAfterScroll(preX);
        }, 90);
    };

    window.__tvMove = function (dir) {
        userNavigated = true;
        var fsVideo = fullscreenVideo();
        if (fsVideo) {
            try {
                if (dir === 'left') {
                    fsVideo.currentTime = Math.max(0, fsVideo.currentTime - 10);
                } else if (dir === 'right') {
                    fsVideo.currentTime = Math.min(fsVideo.duration || 1e9, fsVideo.currentTime + 10);
                }
            } catch (e) {}
            return;
        }
        var mask = findNoteMask();
        if (mask) {
            wakeNoteHud();
            if (!commentsOpen) {
                if (dir === 'down') {
                    if (stepNote(1)) return;
                } else if (dir === 'up') {
                    if (stepNote(-1)) return;
                }
            }
        }
        var cur = current();
        if (!cur) {
            focusFirst();
            return;
        }
        if (!inViewport(cur)) {
            focusFirst();
            return;
        }
        var cr = cur.getBoundingClientRect();
        var cx = cr.left + cr.width / 2;
        var cy = cr.top + cr.height / 2;
        var cs = candidates(null, true);
        var best = null;
        var bestScore = 1e18;
        for (var i = 0; i < cs.length; i++) {
            var el = cs[i];
            if (el === cur) continue;
            if (cur.contains && cur.contains(el)) continue;
            if (el.contains && el.contains(cur)) continue;
            var r = el.__tvRect || el.getBoundingClientRect();
            var ex = r.left + r.width / 2;
            var ey = r.top + r.height / 2;
            var dx = ex - cx;
            var dy = ey - cy;
            var primary;
            var cross;
            if (dir === 'right') {
                if (dx < 4) continue;
                primary = dx;
                cross = Math.abs(dy);
            } else if (dir === 'left') {
                if (dx > -4) continue;
                primary = -dx;
                cross = Math.abs(dy);
            } else if (dir === 'down') {
                if (dy < 4) continue;
                primary = dy;
                cross = Math.abs(dx);
            } else {
                if (dy > -4) continue;
                primary = -dy;
                cross = Math.abs(dx);
            }
            var horizontal = dir === 'right' || dir === 'left';
            if (cross > primary * (horizontal ? 1.5 : 2.5) + (horizontal ? 60 : 200)) continue;
            var score = primary + cross * 2.0 + (cross > Math.max(cr.width, cr.height) ? 250 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = el;
            }
        }
        if (best) {
            focusEl(best);
            return;
        }
        if (mask && !commentsOpen) {
            if (dir === 'right') {
                var cbtn = document.getElementById('__tv_comments_btn');
                if (cbtn && visible(cbtn)) {
                    focusEl(cbtn);
                    return;
                }
            } else if (dir === 'left') {
                var cc = mask.querySelector('.close-circle');
                if (cc && visible(cc)) {
                    focusEl(cc);
                    return;
                }
            }
        }
        if (mask && commentsOpen && dir === 'left') {
            setCommentsOpen(false);
            return;
        }
        if (dir === 'down' || dir === 'up') {
            var d = dir === 'down' ? 1 : -1;
            var target = scrollTarget(d);
            if (target) {
                scrollByEl(target, d * innerHeight * 0.72);
                window.setTimeout(function () {
                    refocusAfterScroll(cx);
                }, 90);
            }
        } else {
            var targetX = scrollTarget(1);
            if (targetX) scrollByEl(targetX, 0, (dir === 'right' ? 1 : -1) * innerWidth * 0.55);
        }
    };

    window.__tvClick = function () {
        userNavigated = true;
        var fsVideo = fullscreenVideo();
        if (fsVideo) {
            toggleVideo(fsVideo);
            return;
        }
        var el = current();
        if (!el) {
            focusFirst();
            return;
        }
        if (el.id === '__tv_login_btn' || el.id === '__tv_menu_btn' || el.id === '__tv_comments_btn') {
            el.click();
            return;
        }
        if (isAppHandoff(el)) {
            toast('這個連結會開啟 App 下載頁，請選其他內容。');
            focusFirst();
            return;
        }
        if (isSiteSearch(el) && window.__tvNative && typeof window.__tvNative.openSearch === 'function') {
            try {
                window.__tvNative.openSearch();
                return;
            } catch (e) {}
        }
        if (el.tagName === 'VIDEO') {
            ensureSound(el);
            toggleVideo(el);
            return;
        }
        if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.isContentEditable) {
            focusEl(el);
            try {
                el.click();
            } catch (e2) {}
            if (isTextEditable(el) && window.__tvNative && typeof window.__tvNative.requestKeyboard === 'function') {
                try {
                    window.__tvNative.requestKeyboard();
                } catch (eKb) {}
            }
            return;
        }
        if (!isLoginPage() && needsLogin(el) && isUserLoggedOut()) {
            toast('此功能需登入，可點右上角「登入」或開啟選單進入登入頁');
            return;
        }
        if (hasClass(el, 'cover') && closestEl(el, 'section.note-item')) {
            var covers = getFeedCovers();
            for (var ci = 0; ci < covers.length; ci++) {
                if (covers[ci] === el) {
                    lastFeedIndex = ci;
                    break;
                }
            }
            commentsOpen = false;
            syncPageFlags();
        }
        focusEl(el);
        try {
            el.click();
        } catch (e3) {
            try {
                el.dispatchEvent(new MouseEvent('click', {
                    bubbles: true,
                    cancelable: true,
                    view: window
                }));
            } catch (e4) {}
        }
        scheduleInit(350);
        scheduleInit(1100);
        // 開啟筆記後自動起播並恢復音量（涵蓋影片來源延遲掛載的情況）
        window.setTimeout(function () {
            autoPlayNoteVideo();
        }, 300);
        window.setTimeout(function () {
            autoPlayNoteVideo();
        }, 800);
        window.setTimeout(function () {
            autoPlayNoteVideo();
        }, 1500);
    };

    window.__tvPlayPause = function (mode) {
        var v = largestVisibleVideo();
        if (!v) return;
        if (mode === 'play') {
            v.__tvUserPaused = false;
            tryPlay(v, false);
        } else if (mode === 'pause') {
            v.__tvUserPaused = true;
            try {
                v.pause();
            } catch (e) {}
        } else {
            toggleVideo(v);
        }
    };

    window.__tvSeek = function (sec) {
        var v = largestVisibleVideo();
        if (!v) return;
        try {
            var dur = v.duration;
            if (!dur || !isFinite(dur) || dur <= 0) dur = 1e9;
            v.currentTime = Math.max(0, Math.min(dur, (v.currentTime || 0) + Number(sec || 0)));
        } catch (e) {}
    };

    window.__tvSetSound = function (enabled, silent) {
        soundEnabled = !!enabled;
        var v = largestVisibleVideo();
        if (v) {
            try {
                if (soundEnabled) {
                    v.muted = false;
                    if (!(v.volume > 0.01)) v.volume = 1;
                } else {
                    v.muted = true;
                }
            } catch (e) {}
        }
        if (!silent) {
            toast(soundEnabled ? '聲音已開啟' : '聲音已關閉');
        }
    };

    window.__tvToggleMute = function () {
        soundEnabled = !soundEnabled;
        window.__tvSetSound(soundEnabled, false);
        try {
            if (window.__tvNative && typeof window.__tvNative.onSoundChanged === 'function') {
                window.__tvNative.onSoundChanged(soundEnabled);
            }
        } catch (e) {}
    };

    window.__tvSetAutoNext = function (enabled, silent) {
        autoNextEnabled = !!enabled;
        var v = largestVisibleVideo();
        if (v) syncVideoLoop(v);
        if (!silent) {
            toast(autoNextEnabled ? '連播：自動下一篇' : '連播：單篇循環');
        }
    };

    window.__tvToggleAutoNext = function () {
        autoNextEnabled = !autoNextEnabled;
        window.__tvSetAutoNext(autoNextEnabled, false);
        try {
            if (window.__tvNative && typeof window.__tvNative.onAutoNextChanged === 'function') {
                window.__tvNative.onAutoNextChanged(autoNextEnabled);
            }
        } catch (e) {}
    };

    window.__tvBack = function () {
        try {
            if (isNoAutoPath()) return false;
            var modal = findOpenModal();
            if (modal) {
                var c = closeButtonFor(modal);
                keepLogin = false;
                if (c) {
                    c.click();
                } else {
                    try {
                        document.dispatchEvent(new KeyboardEvent('keydown', {
                            key: 'Escape',
                            code: 'Escape',
                            keyCode: 27,
                            which: 27,
                            bubbles: true
                        }));
                    } catch (e) {}
                }
                scheduleInit(500);
                return true;
            }
            var mask = findNoteMask();
            if (mask) {
                if (commentsOpen) {
                    setCommentsOpen(false);
                    return true;
                }
                var cc = mask.querySelector('.close-circle') || document.querySelector('.close-circle');
                if (cc && visible(cc)) {
                    var returnIdx = syncFeedIndexFromUrl();
                    syncPageFlags(false);
                    cc.click();
                    window.setTimeout(function () {
                        if (!findNoteMask() && returnIdx >= 0) {
                            var covers = getFeedCovers();
                            if (covers[returnIdx] && visible(covers[returnIdx])) {
                                focusEl(covers[returnIdx]);
                                return;
                            }
                        }
                        if (window.__tvInit) window.__tvInit(true);
                    }, 350);
                    return true;
                }
            }
        } catch (e2) {}
        return false;
    };

    function autoDismissLogin(hasNoteMask) {
        dismissPopups(!!hasNoteMask);
    }

    function maybeFocusNoteVideo(scopeState) {
        if (userNavigated) return;
        if (nowMs() - scopeChangedAt > 8000) return;
        var state = scopeState || resolveScopeState();
        if (state.openModal) return;
        var mask = state.noteMask;
        if (!mask) return;
        var cur = current(state.scope);
        if (cur && !hasClass(cur, 'follow-button') && !hasClass(cur, 'close-circle')) return;
        var vids = mask.querySelectorAll('video');
        for (var i = 0; i < vids.length; i++) {
            if (visible(vids[i]) && inViewport(vids[i])) {
                focusEl(vids[i]);
                return;
            }
        }
    }

    function scheduleInit(ms) {
        window.setTimeout(function () {
            if (window.__tvInit) window.__tvInit(true);
        }, ms);
    }

    function ensureFocus() {
        var cur = current();
        if (cur && hasClass(cur, '__tv-focus')) return;
        var fallback = cur;
        if (fallback && activeScope() === document && (fallback.tagName === 'INPUT' || fallback.tagName === 'TEXTAREA')) {
            focusEl(fallback);
            return;
        }
        focusFirst();
        var now = current();
        if (fallback && (!now || !hasClass(now, '__tv-focus'))) {
            focusEl(fallback);
        }
    }

    window.__tvInit = function (force) {
        var t = nowMs();
        if (!force && lastInit && t - lastInit < 600) return;
        lastInit = t;
        injectStyle();
        if (document.getElementById('__tv_desktop_style') && document.documentElement) {
            document.documentElement.classList.add('__tv-desktop-layout');
            if (window.__tvFullMode !== false) {
                document.documentElement.classList.add('__tv-fullscreen-layout');
            } else {
                document.documentElement.classList.remove('__tv-fullscreen-layout');
            }
        }
        var state = resolveScopeState();
        syncPageFlags(!!state.noteMask);
        if (!state.noteMask) hideAppPromos();
        dismissPopups(!!state.noteMask);
        ensureHeaderActions(!!state.noteMask);
        ensureNoteHud(state.noteMask);
        autoPlayNoteVideo(state);
        ensureFocus();
    };

    // 回報文字輸入框焦點狀態給 Java，讓 Enter／左右鍵在輸入框內交給原生處理
    var TEXT_INPUT_TYPES = /^(|text|search|email|tel|url|password|number)$/i;
    var lastEditing = null;

    function isTextEditable(el) {
        if (!el || el.nodeType !== 1 || isSiteSearch(el)) return false;
        if (el.isContentEditable) return true;
        if (el.tagName === 'TEXTAREA') return !el.readOnly && !el.disabled;
        if (el.tagName === 'INPUT') {
            return TEXT_INPUT_TYPES.test(el.getAttribute('type') || '') && !el.readOnly && !el.disabled;
        }
        return false;
    }

    function reportEditing() {
        var editing = isTextEditable(document.activeElement);
        if (editing === lastEditing) return;
        lastEditing = editing;
        try {
            if (window.__tvNative && typeof window.__tvNative.setEditing === 'function') {
                window.__tvNative.setEditing(editing);
            }
        } catch (e) {}
    }

    document.addEventListener('focusin', reportEditing, true);
    document.addEventListener('focusout', function () {
        window.setTimeout(reportEditing, 0);
    }, true);
    reportEditing();

    injectStyle();
    var initState = resolveScopeState();
    syncPageFlags(!!initState.noteMask);
    if (!initState.noteMask) hideAppPromos();
    dismissPopups(!!initState.noteMask);
    ensureHeaderActions(!!initState.noteMask);
    ensureNoteHud(initState.noteMask);
    lastScope = initState.scope;
    scopeChangedAt = nowMs();

    function lightTick(fromMutation) {
        if (document.hidden) return;
        var state = resolveScopeState();
        syncPageFlags(!!state.noteMask);
        var hrefChanged = location.href !== lastHref;
        if (hrefChanged) {
            lastHref = location.href;
            userNavigated = false;
            scopeChangedAt = nowMs();
            scheduleInit(300);
            scheduleInit(1100);
        }
        var sc = state.scope;
        var scopeChanged = sc !== lastScope;
        if (scopeChanged) {
            lastScope = sc;
            userNavigated = false;
            scopeChangedAt = nowMs();
            scheduleInit(220);
        }
        dismissPopups(!!state.noteMask);
        ensureHeaderActions(!!state.noteMask);
        ensureNoteHud(state.noteMask);
        autoPlayNoteVideo(state);
        var playingInNote = !!(state.noteMask && !hrefChanged && !scopeChanged && (function () {
            var v = state.noteMask.querySelector('video');
            return v && !v.paused && !v.ended;
        })());
        if (!playingInNote && !state.noteMask) {
            hideAppPromos();
        }
        if (!playingInNote && !current(sc)) {
            scheduleInit(150);
        }
        if (!playingInNote) {
            maybeFocusNoteVideo(state);
        }
    }

    if (typeof MutationObserver === 'function' && document.body) {
        try {
            var observer = new MutationObserver(function () {
                if (mutationTimer || document.hidden) return;
                mutationTimer = window.setTimeout(function () {
                    mutationTimer = null;
                    lightTick(true);
                }, 350);
            });
            observer.observe(document.body, { childList: true, subtree: true });
        } catch (eObs) {}
    }

    window.setInterval(function () {
        lightTick(false);
    }, 1500);
    window.setTimeout(function () {
        injectStyle();
        if (window.__tvInit) window.__tvInit(true);
    }, 450);
    window.setTimeout(function () {
        if (window.__tvInit) window.__tvInit(true);
    }, 1500);
})();
