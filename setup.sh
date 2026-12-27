#!/usr/bin/env bash
# Run from any directory in a Linux checkout.
set -euo pipefail
cd "$(dirname "$0")"
# Verify cached files too. A failed download must never become a cache entry.
fetch_verified() (
    local path=$1 digest=$2 url=$3 part
    mkdir -p "$(dirname "$path")"
    if [[ -e "$path" ]]; then
        printf '%s  %s\n' "$digest" "$path" | sha256sum --check || {
            echo "Checksum mismatch. Move $path aside and rerun setup." >&2
            exit 1
        }
        exit 0
    fi
    part=$(mktemp "$path.part.XXXXXXXX")
    trap 'rm -f -- "$part"' EXIT
    echo "Downloading $url"
    curl --proto '=https' -fLSs --retry 2 --connect-timeout 20 "$url" -o "$part"
    printf '%s  %s\n' "$digest" "$part" | sha256sum --check --status || {
        echo "Checksum mismatch for $url" >&2
        exit 1
    }
    mv -- "$part" "$path"
    echo "$path: OK"
)

fixture=fixtures/fish-rushboat.msav
jar=dependencies/mindustry-runtime/160.8/server-release.jar
save=tmp/world-observer/rush-boat-practice/fish-rushboat.msav
classes=tmp/mlog-simulator/game-runtime/classes
fetch_verified "$fixture" \
    ceb7f687618a1e7a2e3cb3c26744f379465d624a651046ea49cfb9aff92d0116 \
    https://raw.githubusercontent.com/Fish-Community/fish-maps/e07bfeaf3543a9ad80b66d87a8aaa43a64e2755a/pvp/rushboat.msav
fetch_verified "$jar" \
    faeaf247a8b622de940181a96cb21cb20692d3c3da4e8ac3f79cb4af5059aa6c \
    https://github.com/Anuken/Mindustry/releases/download/v160.8/server-release.jar
mkdir -p "$(dirname "$save")" "$classes"
cp "$fixture" "$save"
javac -cp "$jar" -d "$classes" tools/mlog-simulator/game-runtime/src/io/github/mindustrysim/game/*.java
python3 tools/world-observer/examples/rush-boat/theory/run.py build
if [[ ${1:-} == --with-bound ]]; then
    python3 -m venv .venv
    .venv/bin/python -m pip install numpy 'scipy>=1.9'
fi
