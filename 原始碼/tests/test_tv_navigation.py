"""DOM regressions for TV navigation and media controls.

Requires the Python playwright package and installed Google Chrome.
Run: python -X utf8 -m unittest discover -s 原始碼/tests -v
"""

from pathlib import Path
import unittest

from playwright.sync_api import sync_playwright


SCRIPT = (Path(__file__).resolve().parents[1] / "assets" / "tv.js").read_text(
    encoding="utf-8"
)


class TvNavigationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.playwright = sync_playwright().start()
        cls.browser = cls.playwright.chromium.launch(channel="chrome", headless=True)

    @classmethod
    def tearDownClass(cls):
        cls.browser.close()
        cls.playwright.stop()

    def setUp(self):
        self.page = self.browser.new_page(viewport={"width": 1280, "height": 720})

    def tearDown(self):
        self.page.close()

    def install(self, markup):
        self.page.set_content(markup)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")

    def focused(self):
        return self.page.locator(".__tv-focus").get_attribute("id")

    def move(self, direction):
        self.page.evaluate("direction => window.__tvMove(direction)", direction)

    def test_custom_controls_can_be_revisited(self):
        self.install("""
            <style>.control{position:absolute;top:100px;width:100px;height:60px}</style>
            <div id="a" class="control like-wrapper" style="left:100px">Like</div>
            <div id="b" class="control collect-wrapper" style="left:250px">Collect</div>
            <div id="c" class="control" role="button" style="left:400px">Share</div>
        """)
        self.assertEqual(self.focused(), "a")
        self.assertEqual(self.page.locator("#a").get_attribute("tabindex"), "0")
        for direction, expected in [("right", "b"), ("right", "c"),
                                    ("left", "b"), ("left", "a")]:
            self.move(direction)
            self.assertEqual(self.focused(), expected)

    def test_site_negative_tabindex_stays_excluded(self):
        self.install("""
            <style>.control{position:absolute;top:100px;width:100px;height:60px}</style>
            <div id="a" class="control" role="button" style="left:100px">A</div>
            <div id="excluded" class="control" role="button" tabindex="-1"
                 style="left:250px">Excluded</div>
            <button id="b" class="control" style="left:400px">B</button>
        """)
        self.assertEqual(self.focused(), "a")
        self.move("right")
        self.assertEqual(self.focused(), "b")
        self.assertEqual(self.page.locator("#excluded").get_attribute("tabindex"), "-1")

    def test_remote_skips_app_store_links_and_keeps_web_video_links(self):
        self.install("""
            <style>a{position:absolute;top:100px;width:100px;height:60px}</style>
            <a id="first" href="#first" style="left:100px">First</a>
            <a id="store" href="https://rednote.onelink.me/YzT8" style="left:230px">Open app</a>
            <a id="download" href="https://www.rednote.com/zh/download" style="left:360px">Download</a>
            <a id="watch" href="https://www.rednote.com/zh/discovery/item/video" style="left:490px">Watch</a>
        """)
        self.assertEqual(self.focused(), "first")
        self.move("right")
        self.assertEqual(self.focused(), "watch")

    def test_mobile_cards_have_initial_focus_and_remote_ok_opens_once(self):
        self.install("""
            <style>a{position:absolute;width:160px;height:100px;top:150px}</style>
            <a id="nav" href="#nav" style="left:20px;top:10px">Navigation</a>
            <a id="first" class="reds-note-trigger" href="/zh/discovery/item/first"
               style="left:100px">First note</a>
            <a id="second" class="reds-note-trigger" href="/zh/discovery/item/second"
               style="left:350px">Second note</a>
            <script>
                window.opened = [];
                document.addEventListener('click', function(event) {
                    event.preventDefault();
                    window.opened.push(event.target.id);
                });
            </script>
        """)
        self.assertEqual(self.focused(), "first")
        self.move("right")
        self.assertEqual(self.focused(), "second")
        self.move("left")
        self.assertEqual(self.focused(), "first")
        self.page.evaluate("() => window.__tvClick()")
        self.assertEqual(self.page.evaluate("() => window.opened"), ["first"])

    def install_mobile_note(self, extra_markup=""):
        markup = """
            <button id="follow" style="position:absolute;left:100px;top:20px;
                    width:160px;height:50px">Follow</button>
            <video id="note-video" style="position:absolute;left:100px;top:100px;
                    width:700px;height:400px"></video>
            <a id="related" class="reds-note-trigger" href="/zh/discovery/item/related"
               style="position:absolute;left:850px;top:120px;width:200px;height:200px">
                Related note
            </a>
        """ + extra_markup
        # Local fixture response; no external site or certificate validation is used.
        url = "http://tv-fixture.test/zh/discovery/item/current"
        self.page.route(url, lambda route: route.fulfill(body=markup, content_type="text/html; charset=utf-8"))
        self.page.goto(url)
        self.page.evaluate("""() => {
            const video = document.getElementById('note-video');
            let paused = true;
            Object.defineProperty(video, 'paused', {get: () => paused});
            window.mediaCalls = [];
            video.play = () => {paused = false; window.mediaCalls.push('play');};
            video.pause = () => {paused = true; window.mediaCalls.push('pause');};
        }""")
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")

    def test_mobile_note_focuses_video_and_ok_controls_it(self):
        self.install_mobile_note()
        self.assertEqual(self.focused(), "note-video")
        self.page.evaluate("() => window.__tvClick()")
        self.page.evaluate("() => window.__tvClick()")
        self.assertEqual(self.page.evaluate("() => window.mediaCalls"), ["play", "pause"])

    def test_auto_login_and_feedback_popups_are_blocked_on_browsing_pages(self):
        self.install_mobile_note("""
            <div id="login-pop" class="xhs-login-modal" style="position:fixed;inset:0;background:white">
                <button id="scan" style="position:absolute;left:200px;top:150px;
                        width:240px;height:100px">扫码登录</button>
            </div>
            <div id="feedback-pop" class="xhs-feedback-notice" style="position:fixed;inset:0">
                <button id="fb-btn" style="width:160px;height:48px">用户反馈</button>
            </div>
        """)
        self.assertEqual(self.focused(), "note-video")
        self.assertEqual(
            self.page.locator("#login-pop").evaluate("el => getComputedStyle(el).visibility"),
            "hidden",
        )
        self.assertEqual(
            self.page.locator("#feedback-pop").evaluate("el => getComputedStyle(el).visibility"),
            "hidden",
        )

    def test_dedicated_login_page_focuses_qr_scan_option(self):
        markup = """
            <div class="reds-modal reds-modal-open xhs-third-party-modal xhs-login-modal xhs-login-full-page"
                 style="position:fixed;inset:0;background:white">
                <button id="google" style="position:absolute;left:200px;top:100px;width:240px;height:60px">Google</button>
                <button id="scan" style="position:absolute;left:200px;top:180px;width:240px;height:60px">扫码登录</button>
            </div>
        """
        url = "http://tv-fixture.test/zh/login"
        self.page.route(url, lambda route: route.fulfill(body=markup, content_type="text/html; charset=utf-8"))
        self.page.goto(url)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")
        self.assertEqual(self.focused(), "scan")

    def install_video_fixture(self):
        self.page.set_content("""
            <video id="video" style="position:absolute;left:100px;top:100px;
                   width:700px;height:400px"></video>
        """)
        self.page.evaluate("""() => {
            const video = document.getElementById('video');
            let paused = true;
            Object.defineProperty(video, 'paused', {get: () => paused});
            window.mediaCalls = [];
            video.play = () => {paused = false; window.mediaCalls.push('play');};
            video.pause = () => {paused = true; window.mediaCalls.push('pause');};
        }""")
        self.page.evaluate(SCRIPT)

    def test_explicit_media_keys_are_idempotent_and_toggle_still_works(self):
        self.install_video_fixture()
        for mode in ["play", "play", "pause", "pause"]:
            self.page.evaluate("mode => window.__tvPlayPause(mode)", mode)
            paused = self.page.evaluate("() => document.getElementById('video').paused")
            self.assertEqual(paused, mode == "pause")
        self.page.evaluate("() => window.__tvPlayPause()")
        self.assertFalse(self.page.evaluate("() => document.getElementById('video').paused"))
        self.page.evaluate("() => window.__tvPlayPause()")
        self.assertTrue(self.page.evaluate("() => document.getElementById('video').paused"))

    def test_media_key_does_not_play_video_behind_modal(self):
        self.install_video_fixture()
        self.page.evaluate("""() => {
            const modal = document.createElement('div');
            modal.className = 'reds-modal reds-modal-open';
            modal.style.cssText = 'position:fixed;inset:0;background:white';
            modal.innerHTML = '<button style="width:200px;height:100px">Confirm</button>';
            document.body.appendChild(modal);
            window.__tvPlayPause();
        }""")
        self.assertEqual(self.page.evaluate("() => window.mediaCalls"), [])

    def test_remote_play_reports_decode_failure(self):
        self.install_video_fixture()
        self.page.evaluate("""() => {
            const video = document.getElementById('video');
            video.play = () => {
                Object.defineProperty(video, 'error', {get: () => ({code: 3})});
                return Promise.reject(new Error('decode failed'));
            };
            window.__tvPlayPause('play');
        }""")
        self.assertIn('媒體錯誤 3', self.page.locator('#__tv_toast').inner_text())

    def test_remote_play_restores_site_zero_volume(self):
        # 小紅書 xgplayer 以 volume=0 自動播放；按下播放時必須把音量調回。
        self.install_video_fixture()
        self.page.evaluate("""() => {
            document.getElementById('video').volume = 0;
            window.__tvPlayPause('play');
        }""")
        self.assertEqual(self.page.evaluate("() => document.getElementById('video').volume"), 1)

    def test_autoplay_event_restores_zero_volume_only_for_large_video(self):
        self.page.set_content("""
            <video id="big" style="position:absolute;left:100px;top:100px;
                   width:700px;height:400px"></video>
            <video id="small" style="position:absolute;left:10px;top:10px;
                   width:80px;height:100px"></video>
        """)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("""() => {
            for (const id of ['big', 'small']) {
                const v = document.getElementById(id);
                v.volume = 0;
                v.dispatchEvent(new Event('play'));
            }
        }""")
        self.assertEqual(self.page.evaluate("() => document.getElementById('big').volume"), 1)
        self.assertEqual(self.page.evaluate("() => document.getElementById('small').volume"), 0)

    def test_toggle_mute_respects_user_choice(self):
        self.install_video_fixture()
        self.page.evaluate("() => window.__tvToggleMute()")
        self.assertTrue(self.page.evaluate("() => document.getElementById('video').muted"))
        self.page.evaluate("() => window.__tvPlayPause('play')")
        self.assertTrue(self.page.evaluate("() => document.getElementById('video').muted"))
        self.page.evaluate("() => window.__tvToggleMute()")
        state = self.page.evaluate("""() => { const v = document.getElementById('video');
            return {muted: v.muted, volume: v.volume}; }""")
        self.assertEqual(state, {"muted": False, "volume": 1})

    def test_image_note_focuses_carousel_arrow_before_follow_button(self):
        self.install("""
            <div class="note-detail-mask" style="position:fixed;inset:0;width:1280px;height:720px">
                <div class="note-scroller" style="position:absolute;left:760px;top:40px;width:420px;height:620px;overflow:auto">
                    <button id="follow" class="follow-button" style="position:absolute;left:20px;top:20px;width:120px;height:44px">關注</button>
                </div>
                <div id="arrow-left" class="arrow-controller left forbidden" style="position:absolute;left:40px;top:320px;width:60px;height:60px;opacity:0.5"></div>
                <div id="arrow-right" class="arrow-controller right" style="position:absolute;left:640px;top:320px;width:60px;height:60px"></div>
                <div id="close" class="close-circle" style="position:absolute;left:1200px;top:20px;width:40px;height:40px"></div>
            </div>
        """)
        self.assertEqual(self.focused(), "arrow-right")
        self.move("right")
        self.assertEqual(self.focused(), "follow")
        self.move("right")
        self.assertEqual(self.focused(), "close")

    def test_focused_note_card_toggles_fallback_focus_card_class(self):
        self.install("""
            <div id="exploreFeeds">
                <section id="card1" class="note-item" style="position:absolute;left:40px;top:100px;width:220px;height:280px">
                    <a id="cover1" class="cover" href="/zh/discovery/item/1" style="display:block;width:220px;height:240px">1</a>
                </section>
                <section id="card2" class="note-item" style="position:absolute;left:320px;top:100px;width:220px;height:280px">
                    <a id="cover2" class="cover" href="/zh/discovery/item/2" style="display:block;width:220px;height:240px">2</a>
                </section>
            </div>
        """)
        self.assertEqual(self.focused(), "cover1")
        self.assertTrue(self.page.locator("#card1").evaluate("el => el.classList.contains('__tv-focus-card')"))
        self.assertFalse(self.page.locator("#card2").evaluate("el => el.classList.contains('__tv-focus-card')"))
        self.move("right")
        self.assertEqual(self.focused(), "cover2")
        self.assertFalse(self.page.locator("#card1").evaluate("el => el.classList.contains('__tv-focus-card')"))
        self.assertTrue(self.page.locator("#card2").evaluate("el => el.classList.contains('__tv-focus-card')"))

    def test_moving_out_of_text_input_blurs_and_clears_editing_state(self):
        self.page.set_content("""
            <input id="field" type="text" style="position:absolute;left:100px;top:100px;width:260px;height:48px" />
            <button id="below" style="position:absolute;left:100px;top:220px;width:160px;height:48px">Next</button>
        """)
        self.page.evaluate("""() => {
            window.__tvNative = {
                editingStates: [],
                setEditing(v) { this.editingStates.push(v); }
            };
        }""")
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => { document.getElementById('field').focus(); }")
        self.assertEqual(self.page.evaluate("() => window.__tvNative.editingStates.slice(-1)[0]"), True)
        self.move("down")
        self.assertEqual(self.focused(), "below")
        self.assertNotEqual(self.page.evaluate("() => document.activeElement && document.activeElement.id"), "field")
        self.assertEqual(self.page.evaluate("() => window.__tvNative.editingStates.slice(-1)[0]"), False)

    def test_initial_sound_preference_and_set_sound_sync(self):
        self.page.set_content("""
            <video id="video" style="position:absolute;left:100px;top:100px;width:700px;height:400px"></video>
        """)
        self.page.evaluate("""() => {
            window.__tvSoundEnabled = false;
            const video = document.getElementById('video');
            let paused = true;
            Object.defineProperty(video, 'paused', {get: () => paused});
            video.volume = 0;
            video.muted = true;
            video.play = () => { paused = false; };
            video.pause = () => { paused = true; };
        }""")
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvPlayPause('play')")
        muted_state = self.page.evaluate("""() => {
            const v = document.getElementById('video');
            return { muted: v.muted, volume: v.volume };
        }""")
        self.assertEqual(muted_state, {"muted": True, "volume": 0})
        self.page.evaluate("() => { window.__tvSetSound(true, true); window.__tvPlayPause('play'); }")
        unmuted_state = self.page.evaluate("""() => {
            const v = document.getElementById('video');
            return { muted: v.muted, volume: v.volume };
        }""")
        self.assertEqual(unmuted_state, {"muted": False, "volume": 1})

    def test_app_open_and_download_buttons_are_hidden_and_skipped(self):
        self.install("""
            <style>button{position:absolute;top:100px;width:140px;height:48px}</style>
            <button id="cta" class="explore-bottom-cta" style="left:40px">打开 rednote</button>
            <button id="dl" class="xhs-download-attribution-trigger" style="left:200px">下载小红书 A p p</button>
            <button id="open-app" style="left:360px">打開 rednote App</button>
            <button id="apple-login" style="left:520px">使用 Apple 账号登录</button>
            <button id="next" style="left:700px">下一頁</button>
        """)
        for btn_id in ("#cta", "#dl", "#open-app"):
            display = self.page.locator(btn_id).evaluate("el => getComputedStyle(el).display")
            self.assertEqual(display, "none", f"{btn_id} should be hidden")
        apple_display = self.page.locator("#apple-login").evaluate("el => getComputedStyle(el).display")
        self.assertNotEqual(apple_display, "none")
        self.assertEqual(self.focused(), "apple-login")
        self.move("right")
        self.assertEqual(self.focused(), "next")

    def test_tv_fullscreen_css_expands_feed_and_note_and_hides_sidebar(self):
        css = (Path(__file__).resolve().parents[1] / "assets" / "tv.css").read_text(encoding="utf-8")
        self.page.set_content("""
            <style>body{margin:0}</style>
            <div id="global" class="layout limit">
                <div class="main-container">
                    <div class="side-bar" style="width:240px;height:720px">Sidebar</div>
                    <div class="with-side-bar main-content" style="padding-left:251px">
                        <div id="mfContainer" class="feeds-page">
                            <div id="exploreFeeds" class="feeds-container" style="width:980px;height:900px">
                                <section class="note-item" style="position:absolute;transform:translate(20px,20px);width:220px">
                                    <a id="c1" class="cover" href="/zh/discovery/item/1" style="display:block;height:200px">1</a>
                                </section>
                                <section class="note-item" style="position:absolute;transform:translate(260px,20px);width:220px">
                                    <a id="c2" class="cover" href="/zh/discovery/item/2" style="display:block;height:200px">2</a>
                                </section>
                            </div>
                        </div>
                    </div>
                </div>
                <button class="explore-bottom-cta">打开 rednote</button>
                <div class="note-detail-mask">
                    <div class="note-container" style="width:856px;height:656px;margin:32px auto">
                        <div class="media-container" style="width:456px;height:656px">Media</div>
                        <div class="interaction-container" style="width:400px;height:656px">Comments</div>
                    </div>
                </div>
            </div>
        """)
        self.page.evaluate("() => { document.documentElement.classList.add('__tv-desktop-layout', '__tv-fullscreen-layout'); }")
        self.page.add_style_tag(content=css)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")
        stats = self.page.evaluate("""() => {
            const ef = document.querySelector('#exploreFeeds').getBoundingClientRect();
            const nc = document.querySelector('.note-detail-mask .note-container').getBoundingClientRect();
            return {
                sidebarDisplay: getComputedStyle(document.querySelector('.side-bar')).display,
                ctaDisplay: getComputedStyle(document.querySelector('.explore-bottom-cta')).display,
                efWidth: Math.round(ef.width),
                ncLeft: Math.round(nc.left),
                ncTop: Math.round(nc.top),
                ncWidth: Math.round(nc.width),
                ncHeight: Math.round(nc.height),
            };
        }""")
        self.assertEqual(stats["sidebarDisplay"], "none")
        self.assertEqual(stats["ctaDisplay"], "none")
        self.assertEqual(stats["efWidth"], 1232)
        self.assertEqual((stats["ncLeft"], stats["ncTop"], stats["ncWidth"], stats["ncHeight"]), (0, 0, 1280, 720))

    def test_category_chips_wrap_without_clipping_and_header_login_button_works(self):
        css = (Path(__file__).resolve().parents[1] / "assets" / "tv.css").read_text(encoding="utf-8")
        self.page.set_content("""
            <style>body{margin:0}</style>
            <div class="header-container"><header class="mask-paper"></header></div>
            <div id="mfContainer" class="feeds-page">
                <div class="channel-container" style="height:72px">
                    <div id="channel-container" class="channel-scroll-container" style="height:72px;overflow:hidden;white-space:nowrap">
                        <div class="content-container" style="display:flex;flex-wrap:nowrap;overflow:hidden;height:40px">
                            <a class="channel active" href="#1" style="padding:0 30px">推薦</a>
                            <a class="channel" href="#2" style="padding:0 30px">穿搭</a>
                            <a class="channel" href="#3" style="padding:0 30px">美食</a>
                            <a class="channel" href="#4" style="padding:0 30px">彩妝</a>
                            <a class="channel" href="#5" style="padding:0 30px">影視</a>
                            <a class="channel" href="#6" style="padding:0 30px">KPOP</a>
                            <a class="channel" href="#7" style="padding:0 30px">職場</a>
                            <a class="channel" href="#8" style="padding:0 30px">情感</a>
                            <a class="channel" href="#9" style="padding:0 30px">家居</a>
                            <a class="channel" href="#10" style="padding:0 30px">遊戲</a>
                            <a class="channel" href="#11" style="padding:0 30px">旅行</a>
                            <a id="last-chip" class="channel" href="#12" style="padding:0 30px">影片</a>
                        </div>
                    </div>
                </div>
            </div>
        """)
        self.page.evaluate("""() => {
            window.__tvNative = { loginClicks: 0, openLogin() { this.loginClicks++; } };
            document.documentElement.classList.add('__tv-desktop-layout', '__tv-fullscreen-layout');
        }""")
        self.page.add_style_tag(content=css)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")
        chip_style = self.page.evaluate("""() => {
            const cc = document.querySelector('.channel-container .content-container');
            const last = document.getElementById('last-chip').getBoundingClientRect();
            const cs = getComputedStyle(cc);
            return { wrap: cs.flexWrap, overflowX: cs.overflowX, lastRight: Math.round(last.right) };
        }""")
        self.assertEqual(chip_style["wrap"], "wrap")
        self.assertEqual(chip_style["overflowX"], "visible")
        self.assertLessEqual(chip_style["lastRight"], 1280)
        self.page.locator("#__tv_login_btn").click()
        self.assertEqual(self.page.evaluate("() => window.__tvNative.loginClicks"), 1)

    def test_note_comments_default_closed_toggle_and_down_up_steps_notes(self):
        css = (Path(__file__).resolve().parents[1] / "assets" / "tv.css").read_text(encoding="utf-8")
        self.page.set_content("""
            <style>body{margin:0}</style>
            <div id="exploreFeeds" class="feeds-container">
                <section class="note-item"><a id="card0" class="cover" href="/zh/discovery/item/note0">0</a></section>
                <section class="note-item"><a id="card1" class="cover" href="/zh/discovery/item/note1">1</a></section>
                <section class="note-item"><a id="card2" class="cover" href="/zh/discovery/item/note2">2</a></section>
            </div>
            <div class="note-detail-mask">
                <div class="note-container">
                    <div class="media-container">
                        <video id="vid" style="width:100%;height:100%"></video>
                    </div>
                    <div class="interaction-container">
                        <div class="author-container"><span class="username">作者A</span></div>
                        <div class="note-scroller"><div class="title">標題測試</div></div>
                    </div>
                </div>
                <div id="close" class="close-circle" style="width:40px;height:40px">X</div>
            </div>
        """)
        self.page.evaluate("""() => {
            window.clickedCards = [];
            for (const id of ['card0', 'card1', 'card2']) {
                document.getElementById(id).addEventListener('click', ev => {
                    ev.preventDefault();
                    window.clickedCards.push(id);
                });
            }
            document.documentElement.classList.add('__tv-desktop-layout', '__tv-fullscreen-layout');
        }""")
        self.page.add_style_tag(content=css)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")

        # 預設評論關閉，媒體區佔滿 1280x720
        initial = self.page.evaluate("""() => ({
            icDisplay: getComputedStyle(document.querySelector('.interaction-container')).display,
            mediaW: Math.round(document.querySelector('.media-container').getBoundingClientRect().width),
            hasCommentsBtn: !!document.getElementById('__tv_comments_btn'),
        })""")
        self.assertEqual(initial["icDisplay"], "none")
        self.assertEqual(initial["mediaW"], 1280)
        self.assertTrue(initial["hasCommentsBtn"])

        # 評論關閉時按「下」直接切換下一篇卡片，按「上」切換回上一篇
        self.move("down")
        self.move("down")
        self.move("up")
        self.assertEqual(self.page.evaluate("() => window.clickedCards"), ["card0", "card1", "card0"])

        # 點擊評論鈕展開評論，按返回先收起評論而非關閉筆記
        self.page.locator("#__tv_comments_btn").click()
        self.assertNotEqual(
            self.page.locator(".interaction-container").evaluate("el => getComputedStyle(el).display"),
            "none",
        )
        self.assertTrue(self.page.evaluate("() => window.__tvBack()"))
        self.assertEqual(
            self.page.locator(".interaction-container").evaluate("el => getComputedStyle(el).display"),
            "none",
        )

    def test_video_note_autoplays_with_sound_and_respects_manual_pause(self):
        css = (Path(__file__).resolve().parents[1] / "assets" / "tv.css").read_text(encoding="utf-8")
        self.page.set_content("""
            <style>body{margin:0}</style>
            <div class="note-detail-mask">
                <div class="note-container">
                    <div class="media-container">
                        <video id="vid" src="https://example.invalid/demo.mp4" loop style="width:100%;height:100%"></video>
                    </div>
                    <div class="interaction-container"></div>
                </div>
            </div>
        """)
        self.page.evaluate("""() => {
            const v = document.getElementById('vid');
            let paused = true;
            Object.defineProperty(v, 'paused', { get: () => paused });
            v.volume = 0;
            v.muted = true;
            window.playCalls = 0;
            window.pauseCalls = 0;
            v.play = () => { paused = false; window.playCalls++; return Promise.resolve(); };
            v.pause = () => { paused = true; window.pauseCalls++; };
            document.documentElement.classList.add('__tv-desktop-layout', '__tv-fullscreen-layout');
        }""")
        self.page.add_style_tag(content=css)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")

        state = self.page.evaluate("""() => {
            const v = document.getElementById('vid');
            return { playCalls: window.playCalls, paused: v.paused, muted: v.muted, volume: v.volume, loop: v.loop };
        }""")
        self.assertEqual(state, {"playCalls": 1, "paused": False, "muted": False, "volume": 1, "loop": False})

        # 按 OK 手動暫停後，即使重跑 __tvInit 或觸發 canplay 也不強行續播
        self.page.evaluate("() => window.__tvClick()")
        self.page.evaluate("""() => {
            window.__tvInit(true);
            document.getElementById('vid').dispatchEvent(new Event('canplay'));
        }""")
        after_pause = self.page.evaluate("""() => ({
            playCalls: window.playCalls,
            pauseCalls: window.pauseCalls,
            paused: document.getElementById('vid').paused,
        })""")
        self.assertEqual(after_pause, {"playCalls": 1, "pauseCalls": 1, "paused": True})

    def test_video_ended_auto_advances_to_next_note_and_toggle_disables_it(self):
        css = (Path(__file__).resolve().parents[1] / "assets" / "tv.css").read_text(encoding="utf-8")
        self.page.set_content("""
            <style>body{margin:0}</style>
            <div id="mfContainer">
                <div id="exploreFeeds" class="feeds-container">
                    <section class="note-item"><a id="card0" class="cover" href="/zh/discovery/item/note0">0</a></section>
                    <section class="note-item"><a id="card1" class="cover" href="/zh/discovery/item/note1">1</a></section>
                    <section class="note-item"><a id="card2" class="cover" href="/zh/discovery/item/note2">2</a></section>
                </div>
            </div>
            <div class="note-detail-mask">
                <div class="note-container">
                    <div class="media-container">
                        <video id="vid" src="https://example.invalid/demo.mp4" loop style="width:100%;height:100%"></video>
                    </div>
                    <div class="interaction-container"></div>
                </div>
            </div>
        """)
        self.page.evaluate("""() => {
            window.clickedCards = [];
            for (const id of ['card0', 'card1', 'card2']) {
                document.getElementById(id).addEventListener('click', ev => {
                    ev.preventDefault();
                    window.clickedCards.push(id);
                });
            }
            const v = document.getElementById('vid');
            let paused = false;
            Object.defineProperty(v, 'paused', { get: () => paused });
            v.play = () => { paused = false; return Promise.resolve(); };
            v.pause = () => { paused = true; };
            document.documentElement.classList.add('__tv-desktop-layout', '__tv-fullscreen-layout');
        }""")
        self.page.add_style_tag(content=css)
        self.page.evaluate(SCRIPT)
        self.page.evaluate("() => window.__tvInit(true)")

        # 筆記開啟時底層 #mfContainer 隱藏繪製（節省電視 GPU），但播完仍可觸發下一篇點擊
        bg_vis = self.page.locator("#mfContainer").evaluate("el => getComputedStyle(el).visibility")
        self.assertEqual(bg_vis, "hidden")

        self.page.evaluate("() => document.getElementById('vid').dispatchEvent(new Event('ended'))")
        self.assertEqual(self.page.evaluate("() => window.clickedCards"), ["card0"])
        self.page.evaluate("() => document.getElementById('vid').dispatchEvent(new Event('ended'))")
        self.assertEqual(self.page.evaluate("() => window.clickedCards"), ["card0", "card1"])

        # 切換為單篇循環後，video.loop 變為 True 且 ended 不再自動換篇
        self.page.evaluate("() => window.__tvSetAutoNext(false, true)")
        self.assertTrue(self.page.evaluate("() => document.getElementById('vid').loop"))
        self.page.evaluate("() => document.getElementById('vid').dispatchEvent(new Event('ended'))")
        self.assertEqual(self.page.evaluate("() => window.clickedCards"), ["card0", "card1"])


if __name__ == "__main__":
    unittest.main()
