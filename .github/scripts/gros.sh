#!/usr/bin/env bash
# Gros catalogue (8 199 chaînes, 26 662 films, 5 342 séries + guide) sur émulateur Android TV : ce n'est PAS une Mi Box.
set -uo pipefail
APP=ma.laplateforme.benditv
RUNNER=ma.laplateforme.benditv.upgradetest/androidx.test.runner.AndroidJUnitRunner
echo "Android $(adb shell getprop ro.build.version.release | tr -d '\r'), RAM : $(adb shell cat /proc/meminfo | head -1 | tr -d '\r'), tas : $(adb shell getprop dalvik.vm.heapgrowthlimit | tr -d '\r')/$(adb shell getprop dalvik.vm.heapsize | tr -d '\r')"
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb logcat -G 16M || true
adb install out/cur.apk >/dev/null && echo "appli installée" || echo "ECHEC installation"
adb install out/test-cur.apk >/dev/null || echo "ECHEC installation des tests"
adb shell mkdir -p /data/local/tmp/shots; adb shell chmod 777 /data/local/tmp/shots
r="$(adb shell am instrument -w -e class "$APP.RessourcesTest" "$RUNNER" | tr -d '\r')"
adb logcat -d | grep -o "BENDITV-RESSOURCES.*" | head -40
echo "$r" | grep -q "OK (1 test)" && echo "RESULTAT OK : toutes les ressources se chargent" || { echo "RESULTAT ECHEC : ressources"; echo "$r" | head -20; }
adb logcat -c; adb logcat -b crash -c || true
adb logcat -v time > out/logcat.txt 2>&1 &
LC=$!
out="$(timeout 2400 adb shell am instrument -w -e class "$APP.GrosCatalogueTest" "$RUNNER" | tr -d '\r')"
sleep 3
kill $LC 2>/dev/null
echo "===== RÉSULTAT DU TEST ====="
echo "$out" | grep -v "^\s*at androidx\|^\s*at org.junit\|^\s*at java.lang.reflect" | head -60
echo "===== DÉROULÉ ====="
grep -o "BENDITV-GROS.*" out/logcat.txt
echo "===== PLANTAGE (tampon crash) ====="
adb logcat -b crash -d | tr -d '\r' | head -120
echo "===== ERREURS ET ARRÊTS ====="
grep -E "FATAL EXCEPTION|AndroidRuntime|OutOfMemory|lowmemorykiller|lmkd|has died|Process $APP|Killing .*$APP|ANR in|SQLiteException|SQLiteFull|CursorWindow|Window is full|BenditvCrash|ZapTV|BendiTV" out/logcat.txt | grep -v BENDITV-GROS | head -150
echo "===== MÉMOIRE APRÈS ====="
adb shell dumpsys meminfo $APP | head -40 | tr -d '\r'
adb shell du -sh /data/data/$APP 2>/dev/null | tr -d '\r' || true
adb pull /data/local/tmp/shots out/shots >/dev/null 2>&1 || true
