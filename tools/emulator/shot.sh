#!/bin/bash
# shot.sh name: screenshot scaled to 432 px wide (device x = image x * 2.5), prints its path.
. "$(dirname "$0")/env.sh"
D="${SHOTS:-${TMPDIR:-/tmp}/kiborde-shots}"; mkdir -p "$D"
"$ADB" exec-out screencap -p >"$D/raw.png" &&
    ffmpeg -loglevel error -y -i "$D/raw.png" -vf scale=432:-1 "$D/$1.png" && echo "$D/$1.png"
