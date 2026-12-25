"""Legacy xiaohongshu.com host rewrite and SSL handling checks (no Android device needed)."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SOURCE = Path(__file__).resolve().parents[1]
MAIN_ACTIVITY = (SOURCE / 'src' / 'com' / 'jy' / 'xiaohongshutv' / 'MainActivity.java').read_text(
    encoding='utf-8')
DEFAULT_TOOLS = Path(r'C:\Users\JY\AppData\Local\Temp\opencode\xhs\tools')
TOOLS = Path(os.environ.get('XHS_TOOLS', str(DEFAULT_TOOLS)))
JDK = Path(os.environ.get('XHS_JDK', str(TOOLS / 'jdk17' / 'jdk17.0.21_1')))
EXECUTABLE_SUFFIX = '.exe' if os.name == 'nt' else ''

HARNESS = r'''
package com.jy.xiaohongshutv;

public final class SiteUrlsHarness {
    private static void eq(String input, String expected) {
        String actual = SiteUrls.preferRednote(input);
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("input=" + input + " expected=" + expected + " actual=" + actual);
        }
    }

    public static void main(String[] args) {
        switch (args[0]) {
            case "rewrites":
                eq("https://www.xiaohongshu.com/explore", "https://www.rednote.com/explore");
                eq("https://xiaohongshu.com/zh/login", "https://www.rednote.com/zh/login");
                eq("https://www.xiaohongshu.com/en?source=official", "https://www.rednote.com/en?source=official");
                eq("https://www.xiaohongshu.com/discovery/item/697429b3000000001a03403c?xsec_token=AB1aa%3D%3D&xsec_source=pc_feed#comments",
                        "https://www.rednote.com/discovery/item/697429b3000000001a03403c?xsec_token=AB1aa%3D%3D&xsec_source=pc_feed#comments");
                eq("http://www.xiaohongshu.com/explore", "https://www.rednote.com/explore");
                eq("HTTPS://WWW.XIAOHONGSHU.COM/Path", "https://www.rednote.com/Path");
                eq("https://www.xiaohongshu.com", "https://www.rednote.com");
                eq("https://www.xiaohongshu.com?from=old", "https://www.rednote.com/?from=old");
                eq("https://www.xiaohongshu.com#top", "https://www.rednote.com/#top");
                eq("https://user:pass@www.xiaohongshu.com:8443/x?y=1", "https://www.rednote.com/x?y=1");
                eq("http://xiaohongshu.com:80/a", "https://www.rednote.com/a");
                break;
            case "preserves":
                eq("https://www.rednote.com/zh", "https://www.rednote.com/zh");
                eq("https://www.rednote.com/en?source=official", "https://www.rednote.com/en?source=official");
                eq("https://pages.xiaohongshu.com/data/sem_sdk", "https://pages.xiaohongshu.com/data/sem_sdk");
                eq("https://picasso-static.xiaohongshu.com/fe-platform/a.png", "https://picasso-static.xiaohongshu.com/fe-platform/a.png");
                eq("https://edith.xiaohongshu.com/api/x", "https://edith.xiaohongshu.com/api/x");
                eq("http://example.com/x", "http://example.com/x");
                eq("https://rednote.onelink.me/YzT8", "https://rednote.onelink.me/YzT8");
                break;
            case "rejects":
                eq("https://www.xiaohongshu.com.evil.example/x", "https://www.xiaohongshu.com.evil.example/x");
                eq("https://xiaohongshu.com.evil.example/x", "https://xiaohongshu.com.evil.example/x");
                eq("https://evil.example/www.xiaohongshu.com", "https://evil.example/www.xiaohongshu.com");
                eq("https://notxiaohongshu.com/x", "https://notxiaohongshu.com/x");
                eq("https://www.xiaohongshu.com.cn/x", "https://www.xiaohongshu.com.cn/x");
                eq("https://www.xiaohongshu.com@evil.example/x", "https://www.xiaohongshu.com@evil.example/x");
                eq("ftp://www.xiaohongshu.com/x", "ftp://www.xiaohongshu.com/x");
                eq("javascript:alert('https://www.xiaohongshu.com/')", "javascript:alert('https://www.xiaohongshu.com/')");
                eq("about:blank", "about:blank");
                eq("", "");
                eq(null, null);
                break;
            default:
                throw new AssertionError("Unknown test");
        }
        System.out.print("ok");
    }
}
'''


class SiteUrlTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.javac = JDK / 'bin' / ('javac' + EXECUTABLE_SUFFIX)
        cls.java = JDK / 'bin' / ('java' + EXECUTABLE_SUFFIX)
        if not cls.javac.is_file() or not cls.java.is_file():
            raise unittest.SkipTest('JDK not found; set XHS_JDK to the project JDK')
        cls.output = tempfile.TemporaryDirectory(prefix='xhs-siteurl-test-')
        cls.addClassCleanup(cls.output.cleanup)
        harness = Path(cls.output.name) / 'SiteUrlsHarness.java'
        harness.write_text(HARNESS, encoding='utf-8')
        result = subprocess.run([
            str(cls.javac), '-encoding', 'UTF-8', '-source', '8', '-target', '8',
            '-d', cls.output.name,
            str(SOURCE / 'src' / 'com' / 'jy' / 'xiaohongshutv' / 'SiteUrls.java'),
            str(harness),
        ], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=30)
        if result.returncode:
            raise AssertionError(result.stdout + result.stderr)

    def check_case(self, name):
        result = subprocess.run([
            str(self.java), '-cp', self.output.name,
            'com.jy.xiaohongshutv.SiteUrlsHarness', name,
        ], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=10)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(result.stdout, 'ok')

    def test_legacy_main_host_rewrites_to_rednote_https(self):
        self.check_case('rewrites')

    def test_other_hosts_and_subdomains_are_unchanged(self):
        self.check_case('preserves')

    def test_lookalike_and_non_http_urls_are_not_rewritten(self):
        self.check_case('rejects')


class SslHandlingWiringTests(unittest.TestCase):
    def test_navigation_and_intent_urls_use_site_rewrite(self):
        self.assertIn('return SiteUrls.preferRednote(data.toString());', MAIN_ACTIVITY)
        self.assertIn('String rewritten = SiteUrls.preferRednote(uri.toString());', MAIN_ACTIVITY)
        self.assertIn('webView.loadUrl(SiteUrls.preferRednote(toHttps(uri)));', MAIN_ACTIVITY)
        self.assertIn('if (mainFrame && webView != null) {\n                    webView.loadUrl(rewritten);', MAIN_ACTIVITY)

    def test_ssl_failures_are_still_cancelled_and_report_certificate_names(self):
        self.assertIn('handler.cancel();', MAIN_ACTIVITY)
        self.assertNotIn('handler.proceed()', MAIN_ACTIVITY)
        self.assertIn('String subject = displayName(certificate.getIssuedTo());', MAIN_ACTIVITY)
        self.assertIn('message.append("\\n憑證主體：").append(subject);', MAIN_ACTIVITY)
        self.assertIn('String issuer = displayName(certificate.getIssuedBy());', MAIN_ACTIVITY)


if __name__ == '__main__':
    unittest.main()
