#!/bin/bash
# open-sms.sh [number]: opens an SMS field with the keyboard shown. Drafts are kept per number:
# use a new number for an empty field.
. "$(dirname "$0")/env.sh"
"$ADB" shell am force-stop com.google.android.apps.messaging
"$ADB" shell am start -a android.intent.action.SENDTO -d "sms:${1:-5551234}" >/dev/null
sleep 3
for _ in 1 2 3; do
    "$ADB" shell input tap 400 2105
    sleep 1.5
    "$ADB" shell dumpsys input_method | grep -q "mInputShown=true" && exit 0
done
echo "keyboard not shown" >&2; exit 1
