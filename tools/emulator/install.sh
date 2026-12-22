#!/bin/bash
# Installs the x86_64 debug APK (built with ./gradlew :app:assembleDebug) and selects Kiborde.
. "$(dirname "$0")/env.sh"
set -eo pipefail
"$ADB" install -r "$(dirname "$0")/../../app/build/outputs/apk/debug/app-x86_64-debug.apk" | tail -1
"$ADB" shell ime enable $IME
"$ADB" shell ime set $IME
"$ADB" shell settings get secure default_input_method
