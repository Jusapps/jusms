#!/usr/bin/env bash
# Build a signed release APK and the update file the app checks.
#
#   tools/release.sh <versionCode> <versionName>      e.g. tools/release.sh 5 1.0.4
#
# Needs the release key: keystore.properties, or JUSMS_STORE_FILE and friends (see README).
# Without it Gradle would sign with the debug key, which can't update an official
# install, so this stops instead.
#
# Writes into jusms/build/release/:
#   Jusms_<versionName>-arm64-v8a-release.apk   attach it to the GitHub release v<versionName>
#   org.jusapps.jusms.json                       attach it to the same release, every time
#
# The app reads https://libreda.cc/check-updates/org.jusapps.jusms.json first and, when that
# fails, releases/latest/download/org.jusapps.jusms.json on GitHub. So the release must be the
# latest one (not a draft or pre-release), and its JSON must be replaced whenever its APK is.
#
# The update file's APK links point at the GitHub release assets, unless UPDATE_APK_BASE
# names another folder holding the same files. UPDATE_NOTES sets the short text shown in
# the app's "Update available" dialog. "build" is the commit count, the same number the
# app is built with (BuildConfig.BUILD_NUMBER): commit before releasing.
set -euo pipefail
cd "$(dirname "$0")/.."

[ $# -eq 2 ] || { echo "Usage: $0 <versionCode> <versionName>" >&2; exit 1; }
code="$1"; version="${2#v}"
[[ "$code" =~ ^[0-9]+$ ]] || { echo "versionCode must be a number: $code" >&2; exit 1; }
[[ "$version" =~ ^[0-9]+(\.[0-9]+)*$ ]] || { echo "versionName must look like 1.0.4: $version" >&2; exit 1; }

if [ ! -f keystore.properties ] && [ -z "${JUSMS_STORE_FILE:-}" ]; then
    echo "No release key: create keystore.properties or set JUSMS_STORE_FILE and friends." >&2
    exit 1
fi
[ -z "$(git status --porcelain --untracked-files=no)" ] ||
    echo "Warning: uncommitted changes. They go into the APK, but its build number is the last commit's." >&2
grep -q "release-v$version-" README.md ||
    echo "Warning: the README's release badge doesn't say v$version." >&2

app_id="org.jusapps.jusms"
build="$(git rev-list --count HEAD)"

# Low memory: one worker, and the Gradle daemon stops afterwards.
./gradlew :jusms:assembleRelease --max-workers=1 -q \
    -Pjusms.versionCode="$code" -Pjusms.versionName="$version" -Pjusms.buildNumber="$build"
./gradlew --stop -q || true

out=jusms/build/release
mkdir -p "$out"
apk="Jusms_${version}-arm64-v8a-release.apk"
cp jusms/build/outputs/apk/release/jusms-release.apk "$out/$apk"

UPDATE_APK_BASE="${UPDATE_APK_BASE:-https://github.com/Jusapps/jusms/releases/download/v$version}" \
UPDATE_PAGE="${UPDATE_PAGE:-https://github.com/Jusapps/jusms/releases/tag/v$version}" \
VERSION="$version" BUILD="$build" python3 -I - "$out" > "$out/$app_id.json" <<'PY'
import datetime, glob, json, os, sys
out = sys.argv[1]; apks = {}
for f in sorted(glob.glob(out + "/*.apk")):
    name = os.path.basename(f)
    if not name.startswith("Jusms_" + os.environ["VERSION"] + "-"):
        continue
    abi = next((a for a in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86", "universal") if f"-{a}-" in name), None)
    if abi:
        apks[abi] = os.environ["UPDATE_APK_BASE"].rstrip("/") + "/" + name
print(json.dumps({"version": os.environ["VERSION"], "build": int(os.environ["BUILD"]),
                  "date": datetime.date.today().isoformat(), "notes": os.environ.get("UPDATE_NOTES", ""),
                  "page": os.environ["UPDATE_PAGE"], "apks": apks}, indent=2))
PY

sha256sum "$out/$apk"
echo "$out/$app_id.json"
