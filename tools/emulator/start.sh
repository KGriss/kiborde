#!/bin/bash
# Starts the headless emulator if no device is connected, and waits for it to boot.
. "$(dirname "$0")/env.sh"
if ! "$ADB" devices | tail -n +2 | grep -q "device$"; then
    # 3 GB: with the default 2 GB, SystemUI stops responding.
    nohup "$SDK/emulator/emulator" -avd "${AVD:-Pixel_4a}" -no-window -no-audio -no-boot-anim \
        -gpu swiftshader_indirect -no-snapshot -memory 3072 >"${TMPDIR:-/tmp}/kiborde-emulator.log" 2>&1 &
fi
"$ADB" wait-for-device
until [ "$("$ADB" shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done
"$ADB" devices
