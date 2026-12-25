"""Run the startup error formatter on a JVM, without an Android device."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SOURCE = Path(__file__).resolve().parents[1]
DEFAULT_TOOLS = Path(r'C:\Users\JY\AppData\Local\Temp\opencode\xhs\tools')
TOOLS = Path(os.environ.get('XHS_TOOLS', str(DEFAULT_TOOLS)))
JDK = Path(os.environ.get('XHS_JDK', str(TOOLS / 'jdk17' / 'jdk17.0.21_1')))
EXECUTABLE_SUFFIX = '.exe' if os.name == 'nt' else ''

HARNESS = r'''
package com.jy.xiaohongshutv;

public final class StartupFailureHarness {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static int occurrences(String value, String needle) {
        int count = 0;
        for (int at = 0; (at = value.indexOf(needle, at)) >= 0; at += needle.length()) count++;
        return count;
    }

    private static void nested() {
        Throwable failure = new IllegalStateException("outer", new IllegalArgumentException("inner"));
        String value = StartupFailure.describe("setup", failure);
        require(value.startsWith("階段：setup\n"), "Stage is missing");
        require(value.contains("java.lang.IllegalStateException: outer"), "Outer failure is missing");
        require(value.contains("java.lang.IllegalArgumentException: inner"), "Cause is missing");
        require(value.indexOf("outer") < value.indexOf("inner"), "Cause order changed");
    }

    private static void limit() {
        Throwable failure = null;
        for (int i = 6; i >= 1; i--) failure = new RuntimeException("level" + i, failure);
        String value = StartupFailure.describe("create", failure);
        require(occurrences(value, "java.lang.RuntimeException") == 4, "Cause count is not capped at four");
        require(value.contains("level4"), "Fourth cause was lost");
        require(!value.contains("level5"), "Fifth cause leaked into output");
    }

    private static void cycle() {
        Throwable first = new RuntimeException("first");
        Throwable second = new RuntimeException("second");
        first.initCause(second);
        second.initCause(first);
        String value = StartupFailure.describe("cycle", first);
        require(occurrences(value, "java.lang.RuntimeException") == 2, "Circular causes repeated");
        require(value.contains("循環"), "Cycle was not reported");
        Throwable self = new Throwable("self") {
            @Override public synchronized Throwable getCause() { return this; }
        };
        String selfValue = StartupFailure.describe("self", self);
        require(occurrences(selfValue, ": self") == 1, "Self cause repeated");
        require(selfValue.contains("循環"), "Self cycle was not reported");
    }

    private static void longMessage() {
        StringBuilder message = new StringBuilder();
        for (int i = 0; i < 1000; i++) message.append("\uD83D\uDE00");
        String value = StartupFailure.describe("long", new RuntimeException(message.toString()));
        String shown = value.substring(value.indexOf("java.lang.RuntimeException: ")
                + "java.lang.RuntimeException: ".length());
        require(shown.codePointCount(0, shown.length()) == 400, "Message cap must include ellipsis");
        require(shown.endsWith("…"), "Truncation is not marked");
        require(!Character.isHighSurrogate(shown.charAt(shown.length() - 2)), "Emoji was split");
        String multiline = StartupFailure.describe("lines", new RuntimeException("one\r\ntwo\tthree"));
        require(multiline.endsWith("one  two three"), "Message line breaks were not normalized");
    }

    private static void missing() {
        String value = StartupFailure.describe(null, null);
        require(value.startsWith("階段：未知"), "Null stage was not handled");
        require(value.contains("未取得錯誤資訊"), "Null failure was not handled");
    }

    public static void main(String[] args) {
        switch (args[0]) {
            case "nested": nested(); break;
            case "limit": limit(); break;
            case "cycle": cycle(); break;
            case "long": longMessage(); break;
            case "missing": missing(); break;
            default: throw new AssertionError("Unknown test");
        }
        System.out.print("ok");
    }
}
'''


class StartupFailureTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.javac = JDK / 'bin' / ('javac' + EXECUTABLE_SUFFIX)
        cls.java = JDK / 'bin' / ('java' + EXECUTABLE_SUFFIX)
        if not cls.javac.is_file() or not cls.java.is_file():
            raise unittest.SkipTest('JDK not found; set XHS_JDK to the project JDK')
        cls.output = tempfile.TemporaryDirectory(prefix='xhs-startup-test-')
        cls.addClassCleanup(cls.output.cleanup)
        harness = Path(cls.output.name) / 'StartupFailureHarness.java'
        harness.write_text(HARNESS, encoding='utf-8')
        result = subprocess.run([
            str(cls.javac), '-encoding', 'UTF-8', '-source', '8', '-target', '8',
            '-d', cls.output.name,
            str(SOURCE / 'src' / 'com' / 'jy' / 'xiaohongshutv' / 'StartupFailure.java'),
            str(harness),
        ], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=30)
        if result.returncode:
            raise AssertionError(result.stdout + result.stderr)

    def check_case(self, name):
        result = subprocess.run([
            str(self.java), '-cp', self.output.name,
            'com.jy.xiaohongshutv.StartupFailureHarness', name,
        ], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=10)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(result.stdout, 'ok')

    def test_nested_causes_include_stage_and_exception_classes(self):
        self.check_case('nested')

    def test_only_four_causes_are_shown(self):
        self.check_case('limit')

    def test_circular_and_self_causes_terminate(self):
        self.check_case('cycle')

    def test_long_unicode_messages_are_bounded_and_single_line(self):
        self.check_case('long')

    def test_missing_failure_and_stage_are_readable(self):
        self.check_case('missing')


if __name__ == '__main__':
    unittest.main()
