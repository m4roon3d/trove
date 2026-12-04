#!/usr/bin/env bash
# Run inside the emulator runner. Old build -> seed a card -> new build -> check.
set -u
PKG=com.keepsakeai.app.debug
DB=databases/keepsake_ai.db
mkdir -p out
fail() { echo "FAIL: $*"; adb logcat -d > out/logcat.txt; exit 1; }
launch() { adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep "${1:-25}"; }
pull_db() { # copies the live database (with its WAL) to $1 and folds the WAL in
  rm -f "$1" "$1-wal" "$1-shm"
  adb exec-out run-as $PKG cat $DB > "$1"
  adb exec-out run-as $PKG cat $DB-wal > "$1-wal" 2>/dev/null || true
  [ -s "$1-wal" ] || rm -f "$1-wal"
  python3 -c "import sqlite3,sys; c=sqlite3.connect(sys.argv[1]); c.execute('PRAGMA wal_checkpoint(TRUNCATE)'); c.execute('PRAGMA journal_mode=DELETE'); c.close()" "$1"
}

adb install -r old.apk || fail "old install"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
launch 30
adb shell am force-stop $PKG; sleep 2
pull_db out/old.db
python3 - out/old.db <<'PY' || fail "seed"
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
v = c.execute("PRAGMA user_version").fetchone()[0]
print("old database version", v)
cols = c.execute("PRAGMA table_info(memories)").fetchall()  # cid,name,type,notnull,dflt,pk
vals = {}
for _, name, typ, notnull, dflt, pk in cols:
    if pk: continue
    if name == "title": vals[name] = "UPGRADE CANARY"
    elif notnull and dflt is None: vals[name] = "" if "TEXT" in typ.upper() else 0
for n in ("createdAt", "updatedAt", "timestamp"):
    if n in vals: vals[n] = 1764800000000
c.execute(f"INSERT INTO memories ({','.join(vals)}) VALUES ({','.join('?'*len(vals))})", list(vals.values()))
c.commit()
print("memories before", c.execute("SELECT COUNT(*) FROM memories").fetchone()[0])
PY
adb push out/old.db /data/local/tmp/seed.db >/dev/null && adb shell chmod 644 /data/local/tmp/seed.db
adb shell "run-as $PKG sh -c 'cat /data/local/tmp/seed.db > $DB; rm -f $DB-wal $DB-shm'" || fail "push seeded db"

adb logcat -c
adb install -r new.apk || fail "new install (signature mismatch?)"
launch 40
adb logcat -d > out/logcat.txt
if grep -E "FATAL EXCEPTION|Migration didn't properly handle|IllegalStateException: A migration" out/logcat.txt; then fail "crash after upgrade"; fi
adb shell pidof $PKG >/dev/null || echo "note: app not running after launch (may be fine if it finished)"
adb shell am force-stop $PKG; sleep 2
pull_db out/new.db
python3 - out/new.db <<'PY' || fail "checks"
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
v = c.execute("PRAGMA user_version").fetchone()[0]
tables = {r[0] for r in c.execute("SELECT name FROM sqlite_master WHERE type='table'")}
canary = c.execute("SELECT COUNT(*) FROM memories WHERE title='UPGRADE CANARY'").fetchone()[0]
total = c.execute("SELECT COUNT(*) FROM memories").fetchone()[0]
intents = c.execute("SELECT COUNT(*) FROM intents").fetchone()[0] if "intents" in tables else None
print(f"new database version {v}; memories {total}; canary kept {canary == 1}; intents table {'intents' in tables}, rows {intents}; events table {'intent_events' in tables}")
assert v == 11, "version should be 11"
assert canary == 1, "the card from the old build is gone"
assert {"intents", "intent_events"} <= tables
PY
echo "PASS: upgrade kept the data"
