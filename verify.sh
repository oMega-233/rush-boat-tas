#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
theory=tools/world-observer/examples/rush-boat/theory
export THEORY_WORK="$PWD/tmp/world-observer/rush-boat-theory"
python3 "$theory/run.py" check
python3 "$theory/run.py" replay record seed=11 ships=3 until=490
awk -F '\t' '
    $1 == "finish" && $3 == "southeast-t4" { t4 = $2 }
    $1 == "sei" { ships = ships " " $2 }
    END {
        if (t4 != 21679 || ships != " 23161 24290 25419") {
            print "Expected T4 21679 and Sei 23161 24290 25419. See tmp/world-observer/rush-boat-theory/r_record_11/."
            exit 1
        }
    }
' "$THEORY_WORK/r_record_11/events.tsv"
