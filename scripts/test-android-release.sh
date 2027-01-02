#!/bin/bash
# Checks of android-release.sh in a throwaway repository, with stand-ins for
# Gradle, the Android tools, the Keychain and gh. Nothing here reaches GitHub,
# the real Keychain or a real key.
set -euo pipefail
source_script="$(cd "$(dirname "$0")" && pwd)/android-release.sh"
work=$(mktemp -d "${TMPDIR:-/tmp}/otm-test-android-release.XXXXXX")
trap 'rm -rf "$work"' EXIT
work=$(cd "$work" && pwd -P)

unset OTM_RELEASE_KEYSTORE OTM_RELEASE_KEYSTORE_PASSWORD OTM_RELEASE_KEY_ALIAS OTM_RELEASE_KEY_PASSWORD
unset ANDROID_HOME ANDROID_SDK_ROOT
# Past the launchers a Mac has in their place, which take as long to start as git does.
REAL_GIT=$(git --exec-path)/git
REAL_PYTHON=$(python3 -I -c 'import sys; print(sys.executable)')
FAKE=$work/fake
ORIGIN=$work/origin.git
export REAL_GIT REAL_PYTHON FAKE ORIGIN
export HOME=$work/home TMPDIR=$work/tmp GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME='Release test' GIT_AUTHOR_EMAIL=release-test@example.invalid
export GIT_COMMITTER_NAME='Release test' GIT_COMMITTER_EMAIL=release-test@example.invalid
mkdir -p "$HOME/.android" "$TMPDIR" "$work/bin" "$FAKE/manifests"
echo 'not a real keystore' > "$HOME/.android/opentaskmanager-release.jks"

repo=$work/repo
out=$repo/dist/android/0.2.0
gradle_file=$repo/android/app/build.gradle.kts
github=https://github.com/jtn0123/OpenTaskManager.git
pinned=$(printf 'ab%.0s' {1..32})
other_certificate=$(printf 'cd%.0s' {1..32})
# Kept in two halves on disk, so a file holding the whole password is a leak.
# shellcheck disable=SC2016 # The dollar sign is part of the password.
password_head='throw away $HOME'
password_tail='"7'
password=$password_head$password_tail

# --- Stand-ins ---

cat > "$FAKE/record" <<'EOF'
# Sourced by every stand-in: what it was called with, and whether it was given the key.
{ printf '%s' "${0##*/}"; printf ' %s' "$@"; echo; } >> "$FAKE/argv"
if [[ ${0##*/} != gradlew ]] && env | grep -q '^OTM_RELEASE_'; then echo "${0##*/}" >> "$FAKE/given-the-key"; fi
EOF
cat > "$work/bin/git" <<'EOF'
#!/bin/bash
source "$FAKE/record"
exec "$REAL_GIT" "$@"
EOF
cat > "$work/bin/python3" <<'EOF'
#!/bin/bash
source "$FAKE/record"
exec "$REAL_PYTHON" "$@"
EOF
cat > "$work/bin/security" <<'EOF'
#!/bin/bash
source "$FAKE/record"
if [[ -e $FAKE/no-keychain-item || $* != 'find-generic-password -s opentaskmanager-release-key -a opentaskmanager -w' ]]; then
  echo 'security: SecKeychainSearchCopyNext: The specified item could not be found in the keychain.' >&2
  exit 44
fi
cat "$FAKE/password-head" "$FAKE/password-tail"
echo
EOF
cat > "$work/bin/apksigner" <<'EOF'
#!/bin/bash
source "$FAKE/record"
if [[ -e $FAKE/unsigned ]]; then echo 'DOES NOT VERIFY' >&2; exit 1; fi
cat "$FAKE/signature"
EOF
cat > "$work/bin/aapt2" <<'EOF'
#!/bin/bash
source "$FAKE/record"
cat "$FAKE/badging"
EOF
cat > "$work/bin/gh" <<'EOF'
#!/bin/bash
set -euo pipefail
source "$FAKE/record"
case "$1 $2" in
  'release list') cat "$FAKE/releases.json" ;;
  'release download')
    cat "$FAKE/manifests/$3.json" 2> /dev/null || { echo 'no assets match the file pattern' >&2; exit 1; }
    ;;
  'release create')
    if [[ -e $FAKE/create-fails ]]; then echo 'HTTP 500' >&2; exit 1; fi
    printf '%s\n' "$@" > "$FAKE/created"
    "$REAL_PYTHON" -I - "$@" > "$FAKE/published.json" <<'PY'
import hashlib, json, os, pathlib, subprocess, sys
args, options, files = sys.argv[4:], {}, []
while args:
    arg = args.pop(0)
    if "=" in arg and arg.startswith("--"):
        options.update([arg.split("=", 1)])
    elif arg.startswith("--"):
        options[arg] = args.pop(0)
    else:
        files.append(pathlib.Path(arg))
fake = pathlib.Path(os.environ["FAKE"])
(fake / "body").write_bytes(pathlib.Path(options["--notes-file"]).read_bytes())
subprocess.run([os.environ["REAL_GIT"], "--git-dir", os.environ["ORIGIN"], "update-ref",
                "refs/tags/" + sys.argv[3], options["--target"]], check=True)
assets = []
for file in files:
    data = file.read_bytes()
    digest = "sha256:" + hashlib.sha256(data).hexdigest()
    if (fake / "wrong-digest").exists():
        digest = "sha256:" + "0" * 64
    if (fake / "no-digest").exists():
        digest = None
    assets.append({"name": file.name, "size": len(data), "digest": digest, "state": "uploaded"})
print(json.dumps({"tagName": sys.argv[3], "isDraft": False, "isPrerelease": False, "assets": assets}))
PY
    ;;
  'release view') cat "$FAKE/published.json" ;;
  'api repos/jtn0123/OpenTaskManager/releases/latest')
    if [[ ! -e $FAKE/latest ]]; then
      echo '{"message":"Not Found","status":"404"}'
      echo 'gh: Not Found (HTTP 404)' >&2
      exit 1
    fi
    cat "$FAKE/latest"
    ;;
  *) echo "unexpected gh call: $*" >&2; exit 1 ;;
esac
EOF

mkdir -p "$repo/scripts" "$repo/android/app"
cp "$source_script" "$repo/scripts/android-release.sh"
printf '/dist/\nandroid/app/build/\n' > "$repo/.gitignore"
echo "$pinned" > "$repo/android/release-cert.sha256"
cat > "$gradle_file" <<'EOF'
android {
    defaultConfig {
        applicationId = "com.jtn.opentaskmanager"
        minSdk = 29
        versionCode = 7 // one more for every release
        versionName = "0.2.0"
    }
}
EOF
cat > "$repo/android/gradlew" <<'EOF'
#!/bin/bash
set -euo pipefail
source "$FAKE/record"
if [[ $* != *assembleRelease* ]]; then
  if env | grep -q '^OTM_RELEASE_'; then
    echo 'gradlew tests' >> "$FAKE/given-the-key"
  else
    touch "$FAKE/tests-without-key"
  fi
  if [[ -e $FAKE/tests-fail ]]; then echo 'BUILD FAILED'; exit 1; fi
  exit 0
fi
password=$(cat "$FAKE/password-head" "$FAKE/password-tail")
passwords=wrong
if [[ $OTM_RELEASE_KEYSTORE_PASSWORD == "$password" && $OTM_RELEASE_KEY_PASSWORD == "$password" ]]; then passwords=right; fi
echo "$OTM_RELEASE_KEYSTORE $OTM_RELEASE_KEY_ALIAS $passwords" > "$FAKE/signed-with"
# What exists while the password is in use, before the script tidies up.
if grep -rqF "$password" "$TMPDIR" ..; then echo 'a file during the build' >> "$FAKE/leaks"; fi
if [[ -x $FAKE/during-build ]]; then "$FAKE/during-build"; fi
if [[ -e $FAKE/build-fails ]]; then echo 'BUILD FAILED'; exit 1; fi
if [[ -e $FAKE/build-makes-nothing ]]; then exit 0; fi
mkdir -p app/build/outputs/apk/release app/build/outputs/mapping/release
cp "$FAKE/app.apk" app/build/outputs/apk/release/app-release.apk
echo 'a -> b' > app/build/outputs/mapping/release/mapping.txt
EOF
chmod +x "$work"/bin/* "$repo/android/gradlew"

# Every one holds the user name inside a longer word, which must be let through.
make_apk() {
  "$REAL_PYTHON" -I -c '
import os, pwd, sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w") as apk:
    word = "un" + pwd.getpwuid(os.getuid()).pw_name + "ed"
    apk.writestr("classes.dex", word.encode() + b" " + word.encode("utf-16-le"))
    apk.writestr("resources.arsc", sys.argv[2].encode(sys.argv[3]))
' "$FAKE/app.apk" "$@"
}
printf '%s' "$password_head" > "$FAKE/password-head"
printf '%s' "$password_tail" > "$FAKE/password-tail"
make_apk 'nothing private' utf-8
cat > "$FAKE/signature" <<EOF
Verifies
Number of signers: 1
V2 Signer: certificate DN: CN=Test
V2 Signer: certificate SHA-256 digest: $pinned
V2 Signer: certificate SHA-1 digest: ${pinned:0:40}
V2 Signer: public key SHA-256 digest: $other_certificate
V3 Signer: certificate SHA-256 digest: $pinned
EOF
cat > "$FAKE/badging" <<'EOF'
package: name='com.jtn.opentaskmanager' versionCode='7' versionName='0.2.0' platformBuildVersionName='17'
minSdkVersion:'29'
targetSdkVersion:'36'
application: label='OpenTaskManager' icon='res/a.xml'
EOF
# A Mac release, two Android ones, and a draft whose versionCode doesn't count.
cat > "$FAKE/releases.json" <<'EOF'
[{"tagName": "android-v0.3.0", "isDraft": true}, {"tagName": "v9.0.0", "isDraft": false},
 {"tagName": "android-v0.1.1", "isDraft": false}, {"tagName": "android-v0.1.0", "isDraft": false}]
EOF
echo '{"versionCode": 99}' > "$FAKE/manifests/android-v0.3.0.json"
echo '{"versionCode": 5}' > "$FAKE/manifests/android-v0.1.1.json"
echo '{"versionCode": 6}' > "$FAKE/manifests/android-v0.1.0.json"
cp -R "$FAKE" "$work/fake.default"

g() { "$REAL_GIT" -C "$repo" "$@"; }
"$REAL_GIT" init -q --bare "$ORIGIN"
"$REAL_GIT" -c init.defaultBranch=main init -q "$repo"
g remote add origin "$github"
# The script sees GitHub's address, and git goes to the folder beside it.
g config "url.$ORIGIN.insteadOf" "$github"
g add .
g commit -q -m base
base=$(g rev-parse HEAD)
g push -q origin main
cp "$repo/.git/config" "$work/git-config"

notes=$work/notes.md
# shellcheck disable=SC2016 # Nothing in the notes may be expanded.
printf '  Fixes “quotes”, "these" and $(touch nothing) 📱\n\n- two\n\n' > "$notes"

# --- Running it ---

PATH=$work/bin:$PATH
export PATH
failures=0
status=0
output=
# NAME=value for the cases that need something in the environment.
case_env=()

reset() {
  case_env=()
  rm -rf "$FAKE" "$repo/dist" "$repo/android/app/build"
  cp -R "$work/fake.default" "$FAKE"
  cp "$work/git-config" "$repo/.git/config"
  g checkout -q -B main "$base"
  g reset -q --hard "$base"
  g clean -fdq
  g for-each-ref --format='delete %(refname)' refs/tags | g update-ref --stdin
  "$REAL_GIT" --git-dir "$ORIGIN" for-each-ref --format='delete %(refname)' refs/tags |
    "$REAL_GIT" --git-dir "$ORIGIN" update-ref --stdin
  "$REAL_GIT" --git-dir "$ORIGIN" update-ref refs/heads/main "$base"
}

bad() {
  echo "FAIL: $1" >&2
  failures=$((failures + 1))
}

run() {
  status=0
  output=$(/usr/bin/env ${case_env[@]+"${case_env[@]}"} /bin/bash "$@" 2>&1) || status=$?
  touch "$FAKE/argv"
  # Whatever the case was about, the password stays out of sight.
  if [[ $output == *"$password_head"* ]]; then bad "the password was printed by: $*"; fi
  if [[ -e $FAKE/leaks ]] || grep -rqF -e "$password" "$work"; then bad "the password was written to a file by: $*"; fi
  if [[ -e $FAKE/given-the-key ]]; then bad "$(sort -u "$FAKE/given-the-key") was given the key by: $*"; fi
  if [[ -n $(ls -A "$TMPDIR") ]]; then bad "temporary files were left by: $*"; fi
}
release() { run "$repo/scripts/android-release.sh" "$@"; }

# Every gh call that isn't one of the script's four reads.
gh_writes() {
  grep '^gh ' "$FAKE/argv" |
    grep -Ev '^gh (release (list|download|view) |api repos/jtn0123/OpenTaskManager/releases/latest --jq \.tag_name$)' || true
}

report() {
  if [[ $2 == ok ]]; then echo "ok: $1"; else bad "$1: $2 (exit $status)"$'\n'"$output"; fi
}

# The last run must have stopped with this message, sent nothing and kept nothing.
stopped() {
  local what=$1 message=$2 problem=ok
  if [[ $status -eq 0 ]]; then problem='it was accepted'; fi
  if [[ $output != *"$message"* ]]; then problem="it didn't say \"$message\""; fi
  if [[ -n $(gh_writes) ]]; then problem='it wrote to GitHub'; fi
  if [[ -e $out/release.json ]]; then problem='it kept the build'; fi
  if [[ -n $(find "$repo/dist/android" -name '.*' 2> /dev/null) ]]; then problem='it left a half-made folder'; fi
  report "$what" "$problem"
}
# Stopped before the build, which is where the slow part starts.
stopped_early() {
  stopped "$@"
  if [[ -e $FAKE/signed-with ]]; then bad "$1: only after building"; fi
}
passed() {
  local what=$1 problem=ok
  if [[ $status -ne 0 ]]; then problem='it was refused'; fi
  report "$what" "$problem"
}
says() {
  if [[ $output != *"$1"* ]]; then bad "the output lacks \"$1\""$'\n'"$output"; fi
}
same() {
  if [[ $2 != "$3" ]]; then bad "$1: expected \"$3\", got \"$2\""; fi
}

# Changes the Gradle file with a sed expression, on main here and on origin.
gradle_commit() {
  sed "$1" "$gradle_file" > "$work/gradle.new"
  cp "$work/gradle.new" "$gradle_file"
  g commit -q -am 'Change the Gradle file'
  g push -q origin main
}

# --- Before the build ---

reset
release --upload
same 'exit status for an unknown option' "$status" 2
release --notes-file
same 'exit status for a missing file name' "$status" 2
release --help
passed 'the help is printed'

echo '// edited' >> "$gradle_file"
release
stopped_early 'an uncommitted change is refused' 'Commit or set aside'
reset
echo new > "$repo/android/new.kt"
g config status.showUntrackedFiles no
release
stopped_early 'an untracked file is refused, even when git is told to hide it' 'Commit or set aside'

for name in '"0.2"' '"0.2.0-beta1"' '"v0.2.0"' '"0.02.0"' 'appVersion'; do
  reset
  gradle_commit "s/versionName = .*/versionName = $name/"
  release
  stopped_early "versionName $name is refused" 'must be "MAJOR.MINOR.PATCH"'
done
reset
gradle_commit 's/versionCode = .*/versionCode = 0/'
release
stopped_early 'versionCode 0 is refused' 'versionCode'
reset
echo "$pinned" | tr 'a-f' 'A-F' > "$repo/android/release-cert.sha256"
g commit -q -am 'Spoil the pinned certificate'
release
stopped_early 'a malformed certificate pin is refused' '64 lowercase hex'

reset
case_env=(OTM_RELEASE_KEY_ALIAS=env-alias OTM_RELEASE_KEY_PASSWORD='half-set secret' OTM_RELEASE_KEYSTORE=)
release
stopped_early 'some of the four signing values are refused' \
  'Missing: OTM_RELEASE_KEYSTORE OTM_RELEASE_KEYSTORE_PASSWORD.'
if [[ $output == *env-alias* || $output == *half-set* ]]; then bad 'a signing value was printed'; fi
reset
mv "$HOME/.android/opentaskmanager-release.jks" "$work/moved.jks"
release
stopped_early 'a missing keystore is named' "opentaskmanager-release.jks doesn't exist"
mv "$work/moved.jks" "$HOME/.android/opentaskmanager-release.jks"
touch "$FAKE/no-keychain-item"
release
stopped_early 'a missing Keychain item is named' "couldn't be read from the login Keychain"

# As on Linux: a PATH with everything the script needs except `security`.
mkdir "$work/no-keychain"
for tool in git python3 apksigner aapt2; do cp "$work/bin/$tool" "$work/no-keychain/$tool"; done
for tool in basename cat dirname env grep mktemp rm sed sort tail; do
  printf '#!/bin/bash\nexec "%s" "$@"\n' "$(PATH=/usr/bin:/bin; command -v "$tool")" > "$work/no-keychain/$tool"
  chmod +x "$work/no-keychain/$tool"
done
reset
case_env=(PATH="$work/no-keychain")
release
stopped_early 'without a Keychain the four variables are asked for' 'set the four OTM_RELEASE_* variables'

# --- Tests and lint ---

for mode in dry-run publish; do
  reset
  touch "$FAKE/tests-fail"
  if [[ $mode == publish ]]; then release --publish --notes-file "$notes"; else release; fi
  stopped_early "failed tests or lint stop the $mode" 'The tests or lint failed, so nothing was built.'
  same 'the tests and lint call' "$(grep '^gradlew ' "$FAKE/argv")" 'gradlew --no-daemon testDebugUnitTest lintDebug'
  if [[ -d $repo/android/app/build ]]; then bad 'failed tests or lint left build output'; fi
done

# --- Before the build, for --publish only ---

reset
release --publish
stopped_early '--publish without notes is refused' 'needs --notes-file'
release --publish --notes-file "$work/nowhere.md"
stopped_early 'a missing notes file is refused' "doesn't exist"
printf '\n  \n' > "$work/blank.md"
release --publish --notes-file "$work/blank.md"
stopped_early 'blank notes are refused' 'is empty'
printf 'caf\351\n' > "$work/latin1.md"
release --publish --notes-file "$work/latin1.md"
stopped_early 'notes that are not UTF-8 are refused' 'not UTF-8'
printf 'x%.0s' {1..16384} > "$work/long.md"
release --publish --notes-file "$work/long.md"
stopped_early 'notes of 16 KB are refused' 'under 16 KB'

for address in https://github.com/someone/OpenTaskManager.git https://example.invalid/jtn0123/OpenTaskManager.git; do
  g config remote.origin.url "$address"
  release --publish --notes-file "$notes"
  stopped_early "publishing with origin $address is refused" "origin isn't github.com/jtn0123/OpenTaskManager"
done
reset
g commit -q --allow-empty -m 'Not pushed'
release --publish --notes-file "$notes"
stopped_early 'a commit that is not on origin/main is refused' "isn't on origin's main"
reset
g tag -a -m tag android-v0.2.0
release --publish --notes-file "$notes"
stopped_early 'a local tag is refused' 'already exists here'
reset
"$REAL_GIT" --git-dir "$ORIGIN" update-ref refs/tags/android-v0.2.0 "$base"
release --publish --notes-file "$notes"
stopped_early 'a tag on origin is refused' 'already exists on origin'
reset
sed 's/android-v0.3.0/android-v0.2.0/' "$work/fake.default/releases.json" > "$FAKE/releases.json"
release --publish --notes-file "$notes"
stopped_early 'a draft release with the tag is refused' 'A release with the tag android-v0.2.0 already exists (draft)'

reset
echo '{"versionCode": 7}' > "$FAKE/manifests/android-v0.1.0.json"
release --publish --notes-file "$notes"
stopped_early 'the versionCode of any earlier release is refused' "versionCode 7 isn't above 7, which android-v0.1.0 has"
for other in 0.10.0 0.2.1 1.0.0; do
  reset
  sed "s/android-v0.1.1/android-v$other/" "$work/fake.default/releases.json" > "$FAKE/releases.json"
  echo '{"versionCode": 5}' > "$FAKE/manifests/android-v$other.json"
  release --publish --notes-file "$notes"
  stopped_early "a version below the published $other is refused" "0.2.0 isn't above android-v$other"
done
reset
rm "$FAKE/manifests/android-v0.1.0.json"
release --publish --notes-file "$notes"
stopped_early 'a release without a manifest stops the run' "Couldn't download release.json of android-v0.1.0"
for manifest in 'not JSON' '{}' '[]' '{"versionCode": "6"}' '{"versionCode": true}'; do
  reset
  echo "$manifest" > "$FAKE/manifests/android-v0.1.1.json"
  release --publish --notes-file "$notes"
  stopped_early "the manifest $manifest stops the run" "Couldn't read versionCode in release.json of android-v0.1.1"
done
reset
rm "$FAKE/releases.json"
release --publish --notes-file "$notes"
stopped_early 'an unreadable list of releases stops the run' "Couldn't list the releases"

# --- After the build ---

reset
touch "$FAKE/build-fails"
release
stopped 'a failed build is refused' "Gradle couldn't build the release"
reset
mkdir -p "$repo/android/app/build/outputs/apk/release" "$repo/android/app/build/outputs/mapping/release"
cp "$FAKE/app.apk" "$repo/android/app/build/outputs/apk/release/app-release.apk"
echo old > "$repo/android/app/build/outputs/mapping/release/mapping.txt"
touch "$FAKE/build-makes-nothing"
release
stopped 'an APK left by an earlier build is not taken' 'The build left no'

during_build() {
  reset
  printf '#!/bin/bash\nset -euo pipefail\ncd ..\n%s\n' "$1" > "$FAKE/during-build"
  chmod +x "$FAKE/during-build"
}
during_build 'echo "// edited" >> android/app/build.gradle.kts'
release
stopped 'an edit during the build is refused' 'The checkout changed'
during_build "\"\$REAL_GIT\" commit -q --allow-empty -m 'During the build'"
release
stopped 'a commit during the build is refused' 'The checkout changed'

reset
touch "$FAKE/unsigned"
release
stopped 'a signature that does not verify is refused' "doesn't accept the APK's signature"
reset
sed 's/^Number of signers: 1/Number of signers: 2/' "$work/fake.default/signature" > "$FAKE/signature"
release
stopped 'a second signer is refused' 'exactly one signer'
reset
sed "/certificate SHA-256/s/$pinned/$other_certificate/" "$work/fake.default/signature" > "$FAKE/signature"
release
stopped 'another certificate is refused' "$other_certificate, not $pinned"
reset
sed "/^V3 Signer/s/$pinned/$other_certificate/" "$work/fake.default/signature" > "$FAKE/signature"
release
stopped 'another certificate in one signature scheme is refused' "wasn't signed with the release key"

badging_case() {
  reset
  sed "$2" "$work/fake.default/badging" > "$FAKE/badging"
  release
  stopped "$1" "$3"
}
badging_case 'another package is refused' "s/opentaskmanager'/opentaskmanager.debug'/" "isn't com.jtn.opentaskmanager 0.2.0 (7)"
badging_case 'another versionCode is refused' "s/versionCode='7'/versionCode='70'/" "isn't com.jtn.opentaskmanager 0.2.0 (7)"
badging_case 'another versionName is refused' "s/versionName='0.2.0'/versionName='0.2.0-debug'/" "isn't com.jtn.opentaskmanager 0.2.0 (7)"
badging_case 'another minSdk is refused' "s/minSdkVersion:'29'/minSdkVersion:'30'/" "minSdk isn't 29"
badging_case 'a debuggable APK is refused' 's/^application: .*/&\
application-debuggable/' 'debuggable'

reset
make_apk "built in $HOME/src" utf-8
release
stopped 'the home folder in the APK is refused' 'home folder or user in: resources.arsc'
reset
make_apk "by $(id -un)." utf-16-le
release
stopped 'the user name as UTF-16 text in the APK is refused' 'home folder or user in: resources.arsc'

# --- The dry run ---

reset
release
passed 'the dry run with the key from the Keychain passes'
says 'Nothing was sent to GitHub'
same 'the key used' "$(cat "$FAKE/signed-with")" "$HOME/.android/opentaskmanager-release.jks opentaskmanager right"
same 'the files kept' "$(cd "$out" && echo *)" 'commit.txt mapping.txt opentaskmanager-0.2.0.apk release.json'
if grep -Eq '^gh |^git (fetch|ls-remote|push)' "$FAKE/argv"; then bad 'the dry run used the network'; fi
if ! grep -q '^gradlew --no-daemon --no-configuration-cache ' "$FAKE/argv"; then bad 'Gradle may keep the password'; fi
same 'tests and lint run before building' "$(grep '^gradlew ' "$FAKE/argv")" \
  $'gradlew --no-daemon testDebugUnitTest lintDebug\ngradlew --no-daemon --no-configuration-cache -Pkotlin.compiler.execution.strategy=in-process :app:assembleRelease'
if [[ ! -e $FAKE/tests-without-key ]]; then bad 'tests and lint were not run without the release key'; fi
"$REAL_PYTHON" -I -c '
import hashlib, json, pathlib, sys
folder = pathlib.Path(sys.argv[1])
digest = hashlib.sha256((folder / "opentaskmanager-0.2.0.apk").read_bytes()).hexdigest()
wanted = {"versionCode": 7, "versionName": "0.2.0", "minSdk": 29, "apk": "opentaskmanager-0.2.0.apk", "sha256": digest}
assert json.loads((folder / "release.json").read_bytes()) == wanted
' "$out" || bad 'release.json of the dry run'

# The folder is there now: the same commit may replace it, another may not.
touch "$out/stale"
release
passed 'building the same commit again replaces its folder'
if [[ -e $out/stale ]]; then bad 'the old folder was kept'; fi
g commit -q --allow-empty -m next
rm "$FAKE/signed-with"
release
if [[ $status -eq 0 || -e $FAKE/signed-with ]]; then bad 'a folder of another commit was replaced'; fi
says "already holds a build of $base"
says 'raise versionCode and versionName'
same 'the folder of the other commit' "$(cat "$out/commit.txt")" "$base"
echo 'ok: a folder of another commit is kept'

echo key > "$work/env.jks"
reset
four_values=(OTM_RELEASE_KEYSTORE="$work/env.jks" OTM_RELEASE_KEYSTORE_PASSWORD="$password"
  OTM_RELEASE_KEY_ALIAS=env-alias OTM_RELEASE_KEY_PASSWORD="$password")
case_env=("${four_values[@]}")
release
passed 'the dry run with the key from four variables passes'
same 'the key used' "$(cat "$FAKE/signed-with")" "$work/env.jks env-alias right"
if grep -q '^security ' "$FAKE/argv"; then bad 'the Keychain was read though the variables were set'; fi
reset
case_env=("${four_values[@]}")
run -x "$repo/scripts/android-release.sh"
passed 'tracing with the four variables prints no password'
reset
run -x "$repo/scripts/android-release.sh"
passed 'tracing with the Keychain prints no password'

# The newest build-tools by number, without previews; the others would fail.
reset
for version in 9.0.0 36.1.0 37.0.0 38.0.0-rc1; do
  mkdir -p "$work/sdk/build-tools/$version"
  for tool in apksigner aapt2; do printf '#!/bin/bash\nexit 1\n' > "$work/sdk/build-tools/$version/$tool"; done
done
cp "$work/bin/apksigner" "$work/bin/aapt2" "$work/sdk/build-tools/37.0.0/"
chmod +x "$work"/sdk/build-tools/*/*
case_env=(ANDROID_HOME="$work/sdk")
release
passed 'the newest build-tools are used'

# --- Publishing ---

reset
release --publish --notes-file "$notes"
passed 'publishing passes'
says 'Published and read back: https://github.com/jtn0123/OpenTaskManager/releases/tag/android-v0.2.0'
if [[ $output == *WARNING* ]]; then bad 'it warned though there is no latest release'; fi
# The notes argument is the script's own copy, so only its place is checked.
same 'the gh call' "$(sed '/^--notes-file$/{n;s/.*/NOTES/;}' "$FAKE/created" | tr '\n' '|')" \
  "release|create|android-v0.2.0|--repo|jtn0123/OpenTaskManager|--target|$base|--title|Android 0.2.0|--notes-file|NOTES|--latest=false|dist/android/0.2.0/opentaskmanager-0.2.0.apk|dist/android/0.2.0/release.json|"
same 'the number of writes to GitHub' "$(gh_writes | wc -l | tr -d ' ')" 1
"$REAL_PYTHON" -I -c '
import json, pathlib, sys
manifest, body, notes = (pathlib.Path(path).read_bytes().decode() for path in sys.argv[1:])
assert notes.endswith("\n\n") and body == notes[:-1]
assert json.loads(manifest)["notes"] == body
' "$out/release.json" "$FAKE/body" "$notes" || bad 'the notes were changed'

# That folder is the release's only copy of mapping.txt, so no later build may take its place.
kept_as_published() {
  local what=$1 problem=ok
  if [[ $status -eq 0 || -e $FAKE/signed-with ]]; then problem='it built again'; fi
  if [[ $output != *'holds the published 0.2.0'*'Raise versionCode and versionName'* ]]; then problem="it didn't say why"; fi
  if [[ $(folder_state) != "$published_state" ]]; then problem='the folder was changed'; fi
  report "$what" "$problem"
}
folder_state() { (cd "$out" && for file in *; do echo "$file $("$REAL_GIT" hash-object "$file")"; done); }
echo 'the published mapping' > "$out/mapping.txt"
published_state=$(folder_state)
rm "$FAKE/signed-with" "$FAKE/argv"
release
kept_as_published 'a dry run leaves the folder of a published release alone'
release --publish --notes-file "$notes"
kept_as_published 'publishing again leaves the folder of a published release alone'
same 'the writes to GitHub after publishing' "$(gh_writes)" ''
g commit -q --allow-empty -m next
release
kept_as_published 'a later commit leaves the folder of a published release alone'

reset
touch "$FAKE/no-digest"
echo android-v0.2.0 > "$FAKE/latest"
release --publish --notes-file "$notes"
passed 'publishing passes when GitHub gives no digests'
says 'WARNING: GitHub now gives android-v0.2.0 as the latest release.'
reset
echo v9.0.0 > "$FAKE/latest"
release --publish --notes-file "$notes"
passed 'publishing beside a Mac release passes'
if [[ $output == *WARNING* ]]; then bad 'it warned about a Mac release'; fi

reset
echo '[]' > "$FAKE/releases.json"
cd "$work"
release --publish --notes-file "${notes##*/}"
passed 'the first Android release passes, with notes named from another folder'
cd "$repo"

during_build "\"\$REAL_GIT\" --git-dir \"\$ORIGIN\" update-ref refs/tags/android-v0.2.0 $base"
release --publish --notes-file "$notes"
if [[ $status -eq 0 || -n $(gh_writes) ]]; then bad 'a tag pushed during the build was used'; fi
says 'already exists on origin'
echo 'ok: a tag pushed during the build is refused'
reset
touch "$FAKE/create-fails"
release --publish --notes-file "$notes"
if [[ $status -eq 0 ]]; then bad 'a failed gh call was ignored'; fi
says "gh couldn't create the release"
echo 'ok: a failed gh call is reported'
rm "$FAKE/create-fails"
release --publish --notes-file "$notes"
passed 'publishing again after a failed gh call passes'
reset
touch "$FAKE/wrong-digest"
release --publish --notes-file "$notes"
if [[ $status -eq 0 ]]; then bad 'a wrong digest was ignored'; fi
says 'opentaskmanager-0.2.0.apk has the wrong SHA-256; release.json has the wrong SHA-256'
echo 'ok: an asset that differs on GitHub is reported'
published_state=$(folder_state)
rm "$FAKE/signed-with"
release
kept_as_published 'a release that could not be confirmed keeps its folder too'

if [[ $failures -ne 0 ]]; then
  echo "$failures Android release check(s) failed" >&2
  exit 1
fi
echo 'All Android release checks passed.'
