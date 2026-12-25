import os, sys, shutil, subprocess, zipfile, glob, re

# 原始碼：本腳本所在的資料夾；輸出：上一層（交付資料夾）
V = os.path.dirname(os.path.abspath(__file__))
DESK = os.path.dirname(V)
BUILD = os.path.join(V, 'build')

# 工具路徑可用環境變數 XHS_TOOLS 覆寫
TOOLS = os.environ.get('XHS_TOOLS', r'C:\Users\JY\AppData\Local\Temp\opencode\xhs\tools')
JDK = os.environ.get('XHS_JDK', os.path.join(TOOLS, 'jdk17', 'jdk17.0.21_1'))
BT = os.path.join(TOOLS, 'build-tools', 'android-14')
ANDROID_JAR = os.path.join(TOOLS, 'platform-34', 'android-34', 'android.jar')
for p in (JDK, BT, ANDROID_JAR):
    if not os.path.exists(p):
        raise SystemExit('找不到編譯工具：%s\n請設定環境變數 XHS_TOOLS 指向工具資料夾。' % p)

# 版本號從 AndroidManifest.xml 讀取，輸出檔名跟著變
with open(os.path.join(V, 'AndroidManifest.xml'), encoding='utf-8') as _f:
    VERSION = re.search(r'android:versionName="([^"]+)"', _f.read()).group(1)
OUTAPK = os.path.join(DESK, 'Xiaohongshu-TV-v%s.apk' % VERSION)
DEFAULT_PASS_FILE = os.path.join(V, 'keystore', 'xhs-tv-v12.pass')
_local_pass = ''
if os.path.exists(DEFAULT_PASS_FILE):
    with open(DEFAULT_PASS_FILE, encoding='utf-8') as _pf:
        _local_pass = _pf.read().strip()
KS = os.environ.get('XHS_KS', os.path.join(V, 'keystore', 'xhs-tv-v12.jks'))
KS_PASS = os.environ.get('XHS_KS_PASS', _local_pass)
KS_ALIAS = os.environ.get('XHS_KS_ALIAS', 'xhstv')
if not KS_PASS:
    raise SystemExit('找不到簽章金鑰密碼：請設定環境變數 XHS_KS_PASS，或於本機建立 %s。' % DEFAULT_PASS_FILE)

ENV = dict(os.environ)
ENV['JAVA_HOME'] = JDK
ENV['PATH'] = os.path.join(JDK, 'bin') + os.pathsep + ENV.get('PATH', '')

def run(args, cwd=None, check=True):
    display_args = ' '.join('pass:***' if arg.startswith('pass:') else arg for arg in args)
    print('>>', display_args)
    r = subprocess.run(args, cwd=cwd or V, env=ENV, capture_output=True, text=True, encoding='utf-8', errors='replace')
    out = (r.stdout or '') + (r.stderr or '')
    if out.strip():
        print(out.strip()[:4000])
    if check and (r.returncode != 0 or 'An exception has occurred in the compiler' in out):
        raise SystemExit('FAILED (%d): %s' % (r.returncode, display_args))
    return r

def jdk(tool):
    return os.path.join(JDK, 'bin', tool + '.exe')

if os.path.isdir(BUILD):
    shutil.rmtree(BUILD)
os.makedirs(os.path.join(BUILD, 'gen'))
os.makedirs(os.path.join(BUILD, 'classes'))
os.makedirs(os.path.join(BUILD, 'dex'))
if not os.path.exists(KS):
    # 不自動產生新金鑰：簽章不同會導致無法覆蓋安裝
    raise SystemExit('找不到簽章金鑰：%s' % KS)

aapt2 = os.path.join(BT, 'aapt2.exe')
d8 = os.path.join(BT, 'd8.bat')
zipalign = os.path.join(BT, 'zipalign.exe')
apksigner = os.path.join(BT, 'apksigner.bat')

# 1. compile resources
res_zip = os.path.join(BUILD, 'res.zip')
run([aapt2, 'compile', '--dir', 'res', '-o', res_zip])

# 2. link
unsigned = os.path.join(BUILD, 'unsigned.apk')
run([aapt2, 'link', '-o', unsigned, '-I', ANDROID_JAR,
     '--manifest', 'AndroidManifest.xml',
     '--java', os.path.join(BUILD, 'gen'),
     '-A', 'assets', '--min-sdk-version', '21', '--target-sdk-version', '34',
     res_zip])

# 3. javac
rjava = os.path.join(BUILD, 'gen', 'com', 'jy', 'xiaohongshutv', 'R.java')
sources = sorted(glob.glob(os.path.join(V, 'src', 'com', 'jy', 'xiaohongshutv', '*.java')))
run([jdk('javac'), '-encoding', 'UTF-8', '-source', '8', '-target', '8',
     '-bootclasspath', ANDROID_JAR, '-classpath', ANDROID_JAR,
     '-d', os.path.join(BUILD, 'classes'), rjava] + sources)

# 4. jar + d8
classes_jar = os.path.join(BUILD, 'classes.jar')
run([jdk('jar'), 'cf', classes_jar, '-C', os.path.join(BUILD, 'classes'), '.'])
run([d8, '--release', '--lib', ANDROID_JAR, '--min-api', '21',
     '--output', os.path.join(BUILD, 'dex'), classes_jar])
dex = os.path.join(BUILD, 'dex', 'classes.dex')
print('classes.dex size:', os.path.getsize(dex))

# 5. add classes.dex to apk
withdex = os.path.join(BUILD, 'withdex.apk')
with zipfile.ZipFile(unsigned, 'r') as zin, zipfile.ZipFile(withdex, 'w') as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
        # Android 11+ requires an uncompressed, 4-byte-aligned resource table.
        zi.compress_type = (zipfile.ZIP_STORED if item.filename == 'resources.arsc'
                            else item.compress_type)
        zi.external_attr = item.external_attr
        zout.writestr(zi, data)
    zi = zipfile.ZipInfo('classes.dex', date_time=(2026, 12, 20, 0, 0, 0))
    zi.compress_type = zipfile.ZIP_DEFLATED
    with open(dex, 'rb') as f:
        zout.writestr(zi, f.read())

# 6. zipalign
aligned = os.path.join(BUILD, 'aligned.apk')
run([zipalign, '-f', '-p', '4', withdex, aligned])

# 7. sign
if os.path.exists(OUTAPK):
    os.remove(OUTAPK)
run([apksigner, 'sign', '--ks', KS, '--ks-key-alias', KS_ALIAS,
     '--ks-pass', 'pass:' + KS_PASS, '--key-pass', 'pass:' + KS_PASS,
     '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'true', '--v3-signing-enabled', 'true',
     '--out', OUTAPK, aligned])
if os.path.exists(OUTAPK + '.idsig'):
    os.remove(OUTAPK + '.idsig')

# 8. verify
with zipfile.ZipFile(OUTAPK) as z:
    if z.getinfo('resources.arsc').compress_type != zipfile.ZIP_STORED:
        raise SystemExit('APK 封裝錯誤：resources.arsc 必須未壓縮。')
run([zipalign, '-c', '-v', '4', OUTAPK], cwd=BT)
run([apksigner, 'verify', '--verbose', '--print-certs', OUTAPK], cwd=BT)
run([aapt2, 'dump', 'badging', OUTAPK], cwd=BT)
print('OUTPUT:', OUTAPK, os.path.getsize(OUTAPK), 'bytes')
with zipfile.ZipFile(OUTAPK) as z:
    for i in z.infolist():
        print('  ', i.filename, i.file_size)
shutil.rmtree(BUILD, ignore_errors=True)
