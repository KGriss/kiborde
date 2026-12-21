#!/bin/bash
# pref.sh key s|b|i value: sets a preference of the debug app (see DebugPrefsReceiver).
. "$(dirname "$0")/env.sh"
case $2 in s) f=--es;; b) f=--ez;; i) f=--ei;; *) echo "type: s, b or i" >&2; exit 1;; esac
"$ADB" shell am broadcast -a dev.kiborde.debug.SET_PREF -p $PKG --es key "$1" $f value "$3" >/dev/null
