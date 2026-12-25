"""Optional public-site check for the TV mobile web mode. Keeps default TLS checks."""
import json
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlsplit, urlunsplit

from playwright.sync_api import sync_playwright


ROOT = Path(__file__).resolve().parents[1]
SCRIPT = (ROOT / '原始碼' / 'assets' / 'tv.js').read_text(encoding='utf-8')
REPORT = ROOT / '驗證報告' / '1.2.5-手機網頁實測.json'


def clean_url(value):
    parsed = urlsplit(value)
    return urlunsplit((parsed.scheme, parsed.netloc, parsed.path, '', ''))


SNAPSHOT = """() => ({
    url: location.origin + location.pathname,
    title: document.title,
    cards: document.querySelectorAll('a.reds-note-trigger[href*="/discovery/item/"]').length,
    tvInstalled: !!window.__tvInstalled,
    focus: Array.from(document.querySelectorAll('.__tv-focus')).map(el => ({
        tag: el.tagName, className: el.className,
        href: el.href ? new URL(el.href, location.href).pathname : null
    })),
    verificationPage: /website-login\\/error|captcha|security-verification/.test(location.pathname)
        || /完成验证|安全验证|安全驗證|访问频繁|访问异常|访问受限|访问過於頻繁/.test(document.title),
    videos: Array.from(document.querySelectorAll('video')).map(v => ({
        paused: v.paused, currentTime: v.currentTime, readyState: v.readyState,
        error: v.error ? v.error.code : null
    }))
})"""


report = {
    'checkedAtUtc': datetime.now(timezone.utc).isoformat(),
    'environment': 'Fresh desktop Chrome context; mobile UA; 1920x1080 TV viewport; not Android TV hardware',
    'tlsVerification': 'Default; ignore_https_errors not enabled',
    'scope': 'Public website only; no login, authentication or verification challenge interaction',
    'stages': [], 'pagesRequests': [], 'networkFailures': [],
}
with sync_playwright() as playwright:
    browser = playwright.chromium.launch(channel='chrome', headless=True)
    major = browser.version.split('.')[0]
    report['browserVersion'] = browser.version
    ua = ('Mozilla/5.0 (Linux; Android 13; SmartTV) AppleWebKit/537.36 '
          f'(KHTML, like Gecko) Chrome/{major}.0.0.0 Mobile Safari/537.36')
    report['userAgent'] = ua
    context = browser.new_context(viewport={'width': 1920, 'height': 1080},
                                  locale='zh-TW', user_agent=ua)
    page = context.new_page()
    page.on('request', lambda request: report['pagesRequests'].append(clean_url(request.url))
            if urlsplit(request.url).hostname == 'pages.xiaohongshu.com' else None)
    page.on('requestfailed', lambda request: report['networkFailures'].append({
        'url': clean_url(request.url), 'failure': request.failure,
    }) if request.url.startswith('https://') else None)

    def snapshot(stage):
        result = page.evaluate(SNAPSHOT)
        report['stages'].append({'stage': stage, **result})
        if result['verificationPage']:
            raise RuntimeError('Website verification page observed; check stopped without interaction')
        return result

    def install():
        page.evaluate(SCRIPT)
        page.evaluate('() => window.__tvInit(true)')

    try:
        response = page.goto('https://www.rednote.com/zh', wait_until='domcontentloaded', timeout=30000)
        report['homeHttpStatus'] = response.status if response else None
        page.wait_for_timeout(3000)
        snapshot('home_before_script')
        install()
        home = snapshot('home_with_tv_script')
        if not home['cards']:
            raise RuntimeError('No mobile public note card available; no note was opened')
        page.evaluate("() => window.__tvMove('right')")
        snapshot('remote_right')
        page.evaluate("() => window.__tvMove('left')")
        snapshot('remote_left')
        page.evaluate('() => window.__tvClick()')
        page.wait_for_timeout(3500)
        note = snapshot('note_before_reinjection')
        install()
        note = snapshot('note_after_reinjection')
        if note['focus'] and note['focus'][0]['tag'] == 'VIDEO':
            page.evaluate('() => window.__tvClick()')
            page.wait_for_timeout(1500)
            snapshot('note_after_remote_ok')
            page.evaluate('() => window.__tvPlayPause("pause")')
        report['jsBackHandled'] = page.evaluate('() => window.__tvBack()')
        if not report['jsBackHandled']:
            page.go_back(wait_until='domcontentloaded', timeout=30000)
        page.wait_for_timeout(1200)
        install()
        snapshot('back_to_home')
        response = page.goto('https://www.rednote.com/zh/login', wait_until='domcontentloaded', timeout=30000)
        report['loginHttpStatus'] = response.status if response else None
        page.wait_for_timeout(2000)
        install()
        snapshot('login_page_no_interaction')
    except Exception as failure:
        report['error'] = type(failure).__name__ + ': ' + str(failure).split('\n')[0][:300]
    finally:
        context.close()
        browser.close()

report['limitation'] = 'Observed public website only; not an iOS or Android native App test; not a TV SSL reproduction'
REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
print(json.dumps({'report': str(REPORT), 'stages': len(report['stages']),
                  'pagesRequests': len(report['pagesRequests']), 'error': report.get('error')}, ensure_ascii=False))
