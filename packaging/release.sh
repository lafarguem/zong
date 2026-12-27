#!/bin/sh
# Releases Zong from this Mac: sh packaging/release.sh 0.25.0
# It builds both apps and runs what needs a Mac: the tests, the linters, the type checks. If all is well, it pushes the version's
# commit and its tag, with the apps in a draft release, whose page says what CHANGELOG.md does. GitHub then checks the rest, on Linux, before it publishes that draft and
# the formula (.github/workflows/release.yml).
set -eu
version=${1:?"Which version? sh packaging/release.sh 0.25.0"}
tag=v$version
cd "$(dirname "$0")/.."

say() { printf '\n\033[1m%s\033[0m\n' "$1"; }
no() { echo "$1" >&2; exit 1; }

echo "$version" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$' || no "“${version}” isn't a version, like 0.25.0."
[ "$(uname -sm)" = "Darwin arm64" ] || no "The app is built on an Apple Silicon Mac."
[ "$(git branch --show-current)" = main ] || no "Releases are made from main."
[ -z "$(git status --porcelain)" ] || no "There are changes that aren't committed."
git fetch -q origin main
git merge-base --is-ancestor origin/main HEAD || no "GitHub's main has commits this one doesn't: pull them first."
[ -z "$(git ls-remote origin "refs/tags/$tag")" ] && ! git rev-parse -q --verify "refs/tags/$tag" >/dev/null || no "$tag exists already."
gh auth status >/dev/null 2>&1 || no "Log in to GitHub first: gh auth login"
python3 packaging/notes.py "$version" >/dev/null
[ -f "$HOME/.android/zong.properties" ] && [ -f "$HOME/.android/zong.keystore" ] || no "The key the Android app is signed with isn't in ~/.android: phones would refuse one signed with another."
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
gradle=$(command -v gradle || ls "$HOME"/.gradle/wrapper/dists/gradle-9.9.4-bin/*/gradle-9.9.4/bin/gradle 2>/dev/null | head -1)
[ -n "$gradle" ] || no "Gradle builds the Android app: brew install gradle"

logs=$(mktemp -d)
committed=
finish() { [ -n "$committed" ] || git checkout -q -- pyproject.toml uv.lock; rm -rf "$logs"; }
trap finish EXIT
sed -i '' "s/^version = \".*\"/version = \"$version\"/" pyproject.toml
uv lock -q

say "Building the apps…"
export RUSTFLAGS="--remap-path-prefix=$HOME=~"  # what's compiled says where it was: not whose Mac it was on
rm -rf desktop/src-tauri/target/release/bundle android/app/build/outputs/apk/release
(cd android && "$gradle" -q :app:assembleRelease) >"$logs/android" 2>&1 & android=$!
(cd desktop && CI=true npx --yes @tauri-apps/cli@2 build --config "{\"version\": \"$version\"}") >"$logs/build" 2>&1 || { tail -30 "$logs/build"; wait $android; exit 1; }
wait $android || { tail -30 "$logs/android"; exit 1; }
app=desktop/src-tauri/target/release/bundle/macos/Zong.app
dmg=desktop/src-tauri/target/release/bundle/dmg/Zong_${version}_aarch64.dmg
[ -f "$dmg" ] || no "There's no $dmg."
codesign --verify --deep --strict "$app"
apk=$logs/Zong_$version.apk
cp android/app/build/outputs/apk/release/app-release.apk "$apk"
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
"$tools/apksigner" verify --print-certs "$apk" 2>/dev/null | grep -q "certificate DN: CN=Zong$" || no "The Android app isn't signed with Zong's key."
"$tools/aapt2" dump badging "$apk" | grep -q "versionName='$version'" || no "The Android app says it's another version."
if unzip -p "$apk" | grep -qaF "$HOME"; then no "The Android app says where it was built: it isn't released."; fi
if grep -rlaF "$HOME" "$app"; then no "These say where they were built: the app isn't released."; fi

say "Testing…"
uv sync -q --frozen  # first, as the core is built with it: the checks all use it
uv run -q --frozen pytest -q -n 4 >"$logs/tests" 2>&1 & tests=$!
{ uv run -q --frozen ruff check src tests && uv run -q --frozen pyright; } >"$logs/lint" 2>&1 & lint=$!
cargo clippy -q --release --manifest-path desktop/src-tauri/Cargo.toml -- -D warnings >"$logs/clippy" 2>&1 & clippy=$!
failed=
wait $tests || failed="$failed tests"
wait $lint || failed="$failed lint"
wait $clippy || failed="$failed clippy"
tail -1 "$logs/tests"
for one in $failed; do say "$one:"; tail -40 "$logs/$one"; done
[ -z "$failed" ] || no "Not released."

say "Sending it to GitHub…"
python3 packaging/notes.py "$version" "$dmg" "$apk" >"$logs/notes"
git commit -q -m "Release $tag" pyproject.toml uv.lock
committed=yes
git push -q origin main
gh release create "$tag" --draft --title "Zong $version" --notes-file "$logs/notes" --target "$(git rev-parse HEAD)" "$dmg" "$apk"
git tag "$tag"
git push -q origin "$tag"
say "$tag is published once its checks pass: gh run watch"
