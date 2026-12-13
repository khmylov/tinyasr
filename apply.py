#!/usr/bin/env python3
"""Apply the source overlay to upstream ampl0/tinyasr v2.1 (c1355e6)."""
from pathlib import Path
import shutil, sys, re
root = Path(sys.argv[1]).resolve()
base = Path(__file__).resolve().parent
manifest = root / 'app/src/main/AndroidManifest.xml'
s = manifest.read_text()
assert '.TinyAsrRecognitionService' in s
if '.TinyAsrVoiceIme' not in s:
    service = '''        <service android:name=".TinyAsrVoiceIme"
            android:label="TinyASR Voice Input"
            android:exported="true"
            android:permission="android.permission.BIND_INPUT_METHOD">
            <intent-filter><action android:name="android.view.InputMethod" /></intent-filter>
            <meta-data android:name="android.view.im" android:resource="@xml/voice_ime" />
        </service>
'''
    assert s.count('</application>') == 1
    s = s.replace('    </application>', service + '    </application>')
    # Needed on Android 11+ when querying/binding a recognition service.
    s = s.replace('    <application', '''    <queries>
        <intent><action android:name="android.speech.RecognitionService" /></intent>
    </queries>
    <application''', 1)
    manifest.write_text(s)
shutil.copytree(base / 'overlay', root, dirs_exist_ok=True)
gradle = root / 'app/build.gradle'
s = gradle.read_text()
# Separate install, no collision with official debug signature or app data.
if 'dev.tinyasr.app.voiceime' not in s:
    assert 'applicationId "dev.tinyasr.app"' in s
    s = s.replace('applicationId "dev.tinyasr.app"', 'applicationId "dev.tinyasr.app.voiceime"')
    s = s.replace('versionName "2.1"', 'versionName "2.1-voiceime.1"').replace('versionCode 4','versionCode 5')
    gradle.write_text(s)
# Prefer en-ru-uk rather than en-fa when full bundles use descriptive names.
service = root / 'app/src/main/java/dev/tinyasr/app/TinyAsrRecognitionService.java'
s = service.read_text()
old = 'return packs.isEmpty() ? null : packs.get(0);'
new = '''for (File p : packs) {
            if (p.getName().equalsIgnoreCase("en.tzf") || p.getName().equalsIgnoreCase("en-ru-uk.tzf")) return p;
        }
        return packs.isEmpty() ? null : packs.get(0);'''
if new not in s:
    assert s.count(old) == 1
    s = s.replace(old, new)
    service.write_text(s)
print('Voice IME overlay applied.')
