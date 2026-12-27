#!/usr/bin/env bash
# Run from any directory in a Linux checkout.
set -euo pipefail
cd "$(dirname "$0")"
if [[ ! -f fixtures/fish-rushboat.msav ]]; then
    echo 'Missing Fish practice save. See fixtures/README.md.' >&2
    exit 1
fi
jar=dependencies/mindustry-runtime/160.8/server-release.jar
save=tmp/world-observer/rush-boat-practice/fish-rushboat.msav
classes=tmp/mlog-simulator/game-runtime/classes
mkdir -p "$(dirname "$jar")" "$(dirname "$save")" "$classes"
if [[ ! -f "$jar" ]]; then
    curl -fLSs --retry 2 https://github.com/Anuken/Mindustry/releases/download/v160.8/server-release.jar -o "$jar.part"
    mv "$jar.part" "$jar"
fi
sha256sum --check <<SUM
faeaf247a8b622de940181a96cb21cb20692d3c3da4e8ac3f79cb4af5059aa6c  $jar
ceb7f687618a1e7a2e3cb3c26744f379465d624a651046ea49cfb9aff92d0116  fixtures/fish-rushboat.msav
SUM
cp fixtures/fish-rushboat.msav "$save"
javac -cp "$jar" -d "$classes" tools/mlog-simulator/game-runtime/src/io/github/mindustrysim/game/*.java
python3 tools/world-observer/examples/rush-boat/theory/run.py build
if [[ ${1:-} == --with-bound ]]; then
    python3 -m venv .venv
    .venv/bin/python -m pip install numpy 'scipy>=1.9'
fi
