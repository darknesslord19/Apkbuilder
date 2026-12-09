#!/usr/bin/env python3
"""Termux kaynağının üzerine Darknes Lord ekini uygular.

Kullanım: apply_overlay.py <termux-app dizini> [run_number]
Eşleşmeyen bir yama sessizce geçilmez; betik hata verir (derleme durur).
"""
import pathlib
import re
import shutil
import sys

root = pathlib.Path(sys.argv[1]).resolve()
run = int(sys.argv[2]) if len(sys.argv) > 2 else 1
ov = pathlib.Path(__file__).resolve().parent.parent / "overlay"
main = root / "app" / "src" / "main"


def must(cond, msg):
    if not cond:
        sys.exit("YAMA HATASI: " + msg)


# 1) Ek dosyaları kopyala (java, res, assets)
for sub in ("java", "res", "assets"):
    shutil.copytree(ov / sub, main / sub, dirs_exist_ok=True)

# 2) AndroidManifest: Darknes Lord açılış etkinliği, Termux'un kendi simgesini kaldır, http'ye izin ver
mf = main / "AndroidManifest.xml"
s = mf.read_text(encoding="utf-8")

launcher = '<category android:name="android.intent.category.LAUNCHER" />'
must(s.count(launcher) == 1, "LAUNCHER kategorisi tam bir kez bulunmalıydı")
s = s.replace(launcher, "")  # TermuxActivity artık simge olarak görünmez (arayüzden açılır)

activity = '''<activity
            android:name=".app.DarknesActivity"
            android:configChanges="orientation|screenSize|smallestScreenSize|density|screenLayout|uiMode|keyboard|keyboardHidden|navigation"
            android:exported="true"
            android:label="Darknes Lord"
            android:launchMode="singleTask"
            android:screenOrientation="portrait"
            android:theme="@style/Theme.DarknesLord"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />

                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        '''
anchor = re.search(r'<activity\s+android:name="\.app\.TermuxActivity"', s)
must(anchor, "TermuxActivity bulunamadı")
s = s[:anchor.start()] + activity + s[anchor.start():]

must(re.search(r"<application\b", s), "<application> bulunamadı")
s = re.sub(r"<application\b", '<application android:usesCleartextTraffic="true"', s, count=1)
mf.write_text(s, encoding="utf-8")

# 3) Uygulama adı
st = main / "res" / "values" / "strings.xml"
t = st.read_text(encoding="utf-8")
old = '<!ENTITY TERMUX_APP_NAME "Termux">'
must(old in t, "TERMUX_APP_NAME girdisi bulunamadı")
st.write_text(t.replace(old, '<!ENTITY TERMUX_APP_NAME "Darknes Lord">'), encoding="utf-8")

# 4) build.gradle: sürüm kodu (güncellemeler için artan) ve uygulama adı
bg = root / "app" / "build.gradle"
g = bg.read_text(encoding="utf-8")
must(re.search(r"versionCode \d+", g), "versionCode bulunamadı")
g = re.sub(r"versionCode \d+", "versionCode %d" % (10000 + run), g, count=1)
ph = 'manifestPlaceholders.TERMUX_APP_NAME = "Termux"'
must(ph in g, "TERMUX_APP_NAME yer tutucusu bulunamadı")
g = g.replace(ph, 'manifestPlaceholders.TERMUX_APP_NAME = "Darknes Lord"')
bg.write_text(g, encoding="utf-8")

print("Darknes Lord eki uygulandı (versionCode %d)" % (10000 + run))
