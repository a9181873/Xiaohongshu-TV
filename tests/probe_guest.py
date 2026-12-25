"""Optional live guest check. Uses a fresh Chrome context without saved login data."""
import json
from datetime import datetime, timezone
from pathlib import Path

from playwright.sync_api import sync_playwright


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / '驗證報告'
OUTPUT.mkdir(exist_ok=True)
SCRIPT = (ROOT / '原始碼' / 'assets' / 'tv.js').read_text(encoding='utf-8')
SNAPSHOT = """() => ({
    url: location.href,
    title: document.title,
    cards: document.querySelectorAll('section.note-item a.cover').length,
    noteVisible: [...document.querySelectorAll('.note-scroller,.note-detail-mask,.outer-link-container')]
        .some(e => e.getBoundingClientRect().width > 100 && e.getBoundingClientRect().height > 100),
    visibleLoginModals: [...document.querySelectorAll('.xhs-login-modal,.xhs-adaptive-login-modal,.login-modal')]
        .filter(e => { const r=e.getBoundingClientRect(), s=getComputedStyle(e);
            return r.width > 8 && r.height > 8 && s.visibility !== 'hidden' && s.display !== 'none'; }).length,
    videos: document.querySelectorAll('video').length,
    focusCount: document.querySelectorAll('.__tv-focus').length,
    textPreview: (document.body.innerText || '').replace(/\\s+/g, ' ').slice(0, 180)
})"""

report = {
    'checkedAtUtc': datetime.now(timezone.utc).isoformat(),
    'environment': 'Fresh desktop Chrome context, 1920x1080; not Android TV hardware',
    'savedLoginLoaded': False,
    'stages': [],
}
with sync_playwright() as p:
    browser = p.chromium.launch(channel='chrome', headless=True)
    report['browserVersion'] = browser.version
    major = browser.version.split('.')[0]
    context = browser.new_context(
        viewport={'width': 1920, 'height': 1080}, locale='zh-TW',
        user_agent=('Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 '
                    f'(KHTML, like Gecko) Chrome/{major}.0.0.0 Safari/537.36'),
    )
    page = context.new_page()
    try:
        response = page.goto('https://www.rednote.com/zh',
                             wait_until='domcontentloaded', timeout=30000)
        page.wait_for_timeout(5000)
        report['httpStatus'] = response.status if response else None
        report['stages'].append({'stage': 'guest_home_before_tv_script', **page.evaluate(SNAPSHOT)})
        page.screenshot(path=str(OUTPUT / 'guest-home.png'))
        page.evaluate(SCRIPT)
        page.wait_for_timeout(1800)
        report['stages'].append({'stage': 'guest_home_with_tv_script', **page.evaluate(SNAPSHOT)})
        note_target = page.locator('section.note-item:has(.play-icon) a.cover').first
        if not note_target.count():
            note_target = page.locator('section.note-item a.cover').first
        if note_target.count():
            note_target.click(timeout=5000)
            page.wait_for_timeout(3500)
            report['stages'].append({'stage': 'guest_first_note', **page.evaluate(SNAPSHOT)})
            if page.locator('video').count():
                report['videoPlayRequest'] = page.evaluate("""async () => {
                    const v = document.querySelector('video');
                    try { await v.play(); return 'accepted'; }
                    catch (e) { return e.name + ': ' + e.message; }
                }""")
                page.wait_for_timeout(1800)
                report['videoState'] = page.evaluate("""() => {
                    const v = document.querySelector('video');
                    const state = {paused:v.paused, currentTime:v.currentTime,
                        readyState:v.readyState, error:v.error ? v.error.code : null};
                    v.pause();
                    return state;
                }""")
            page.screenshot(path=str(OUTPUT / 'guest-note.png'))
            report['tvBackHandled'] = page.evaluate('() => window.__tvBack ? window.__tvBack() : false')
        else:
            report['noteCheck'] = 'No public note card available in this response; cannot verify note access.'
        # A public video note observed in the first successful guest run.
        # Navigation failures here are recorded without discarding earlier stages.
        try:
            page.goto('https://www.rednote.com/discovery/item/697429b3000000001a03403c',
                      wait_until='domcontentloaded', timeout=30000)
            page.wait_for_timeout(4000)
            page.evaluate(SCRIPT)
            report['stages'].append({'stage': 'guest_sample_video_note', **page.evaluate(SNAPSHOT)})
            if page.locator('video').count():
                report['sampleVideoPlayRequest'] = page.evaluate("""async () => {
                    const v = document.querySelector('video');
                    try {
                        return await Promise.race([
                            v.play().then(() => 'accepted'),
                            new Promise(resolve => setTimeout(() => resolve('timed out'), 5000))
                        ]);
                    } catch (e) { return e.name + ': ' + e.message; }
                }""")
                page.wait_for_timeout(1800)
                report['sampleVideoState'] = page.evaluate("""() => {
                    const v = document.querySelector('video');
                    const state = {paused:v.paused, currentTime:v.currentTime,
                        readyState:v.readyState, error:v.error ? v.error.code : null,
                        volume:v.volume, muted:v.muted};
                    v.pause(); return state;
                }""")
                page.screenshot(path=str(OUTPUT / 'guest-video.png'))
        except Exception as sample_exc:
            report['sampleNoteError'] = f'{type(sample_exc).__name__}: {str(sample_exc)[:200]}'
    except Exception as exc:
        report['error'] = f'{type(exc).__name__}: {str(exc)[:500]}'
    finally:
        context.close()
        browser.close()

report['limitation'] = ('Observed public content only. Availability varies by region, network, '
                        'post and site login requirements; no login or access controls bypassed.')
target = OUTPUT / '訪客瀏覽.json'
target.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
print(json.dumps(report, ensure_ascii=False, indent=2))
