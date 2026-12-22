# Emulator helpers

Scripts to try the keyboard on a headless emulator (AVD `Pixel_4a`, 1080×2340; another one with `AVD=name`).
They need `ANDROID_HOME` (default `~/Android/Sdk`), and `ffmpeg` for the screenshots.

```bash
./gradlew :app:assembleDebug
tools/emulator/start.sh                 # starts the emulator, unless a device is connected
tools/emulator/install.sh               # installs the x86_64 debug APK and selects Kiborde
tools/emulator/open-sms.sh 5551300      # empty SMS field (drafts are kept per number: change it)
python3 tools/emulator/type.py "il fais beau, des chose." 3    # taps with some noise; 3 is the seed
tools/emulator/shot.sh essai            # screenshot 432 px wide: device x = image x * 2.5
tools/emulator/pref.sh long_press_delay_ms i 300               # sets a preference of the debug app
```

- The views of the keyboard are not all visible to `uiautomator`: tap by coordinates read on a screenshot.
- `am start -S` on the debug app kills the keyboard, and Android falls back to its own: run `install.sh`
  again and check `default_input_method` before trusting a test.
- What the keyboard learned stays between tests, and changes its suggestions.
