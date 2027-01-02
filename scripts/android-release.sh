#!/bin/bash
# Build and check a signed Android release; publish it only with --publish.
# dist/android/VERSION/ gets the release's two assets (the APK and release.json)
# and files that stay here: R8's mapping.txt, the commit it was built from and,
# once it is published, published.txt, after which nothing replaces the folder.
# See "Publish a release" in android/README.md.
set -euo pipefail

usage() {
  cat <<'EOF'
Usage: scripts/android-release.sh [--notes-file FILE]
       scripts/android-release.sh --publish --notes-file FILE

Without --publish nothing is sent to GitHub.
EOF
}

fail() {
  echo "$1" >&2
  exit 1
}

publish=false
notes_file=
while [[ $# -gt 0 ]]; do
  case $1 in
    --publish) publish=true ;;
    --notes-file)
      if [[ $# -lt 2 ]]; then usage >&2; exit 2; fi
      notes_file=$2
      shift
      ;;
    -h | --help) usage; exit 0 ;;
    *) usage >&2; exit 2 ;;
  esac
  shift
done

# bash -x would print the password, so tracing stops wherever it is handled.
traced=false
hide_trace() { { case $- in *x*) traced=true ;; esac; set +x; } 2> /dev/null; }
restore_trace() { if $traced; then set -x; fi; }

# Out of the environment at once: git, gh and the other tools have no use for
# them, and only the Gradle process gets them back.
hide_trace
keystore=${OTM_RELEASE_KEYSTORE:-}
store_password=${OTM_RELEASE_KEYSTORE_PASSWORD:-}
key_alias=${OTM_RELEASE_KEY_ALIAS:-}
key_password=${OTM_RELEASE_KEY_PASSWORD:-}
missing=()
[[ -n $keystore ]] || missing+=(OTM_RELEASE_KEYSTORE)
[[ -n $store_password ]] || missing+=(OTM_RELEASE_KEYSTORE_PASSWORD)
[[ -n $key_alias ]] || missing+=(OTM_RELEASE_KEY_ALIAS)
[[ -n $key_password ]] || missing+=(OTM_RELEASE_KEY_PASSWORD)
unset OTM_RELEASE_KEYSTORE OTM_RELEASE_KEYSTORE_PASSWORD OTM_RELEASE_KEY_ALIAS OTM_RELEASE_KEY_PASSWORD
restore_trace
if [[ ${#missing[@]} -gt 0 && ${#missing[@]} -lt 4 ]]; then
  fail "Release signing needs all four OTM_RELEASE_* values or none. Missing: ${missing[*]}."
fi

# Both paths are the caller's, so settle them before changing folder.
if [[ -n $keystore && $keystore != /* ]]; then keystore=$PWD/$keystore; fi
if [[ -n $notes_file && $notes_file != /* ]]; then notes_file=$PWD/$notes_file; fi
cd "$(dirname "$0")/.."

repo=jtn0123/OpenTaskManager
application_id=com.jtn.opentaskmanager
gradle_file=android/app/build.gradle.kts
built_apk=android/app/build/outputs/apk/release/app-release.apk
built_mapping=android/app/build/outputs/mapping/release/mapping.txt

work=$(mktemp -d "${TMPDIR:-/tmp}/otm-android-release.XXXXXX")
stage=
cleanup() {
  rm -rf "$work"
  if [[ -n $stage ]]; then rm -rf "$stage"; fi
}
trap cleanup EXIT

command -v python3 > /dev/null 2>&1 || fail "python3 is needed (on a Mac, the Command Line Tools have it)."

# --- The release this checkout would make ---

tree_changes() { git status --porcelain --untracked-files=normal; }
changes=$(tree_changes)
[[ -z $changes ]] || fail "Commit or set aside working-tree changes, untracked files too, before building a release."
commit=$(git rev-parse --verify 'HEAD^{commit}')

# The right side of `NAME = value`, without a trailing comment. Two such lines
# give two lines, which none of the patterns below accept.
gradle_value() {
  sed -n -e 's|[[:space:]]*//.*$||' -e "s/^[[:space:]]*$1 = \(.*\)\$/\1/p" "$gradle_file"
}
version_name=$(gradle_value versionName)
version_code=$(gradle_value versionCode)
min_sdk=$(gradle_value minSdk)
number='(0|[1-9][0-9]*)'
[[ $version_name =~ ^\"$number\.$number\.$number\"$ ]] ||
  fail "versionName in $gradle_file must be \"MAJOR.MINOR.PATCH\"; it is ${version_name:-missing}."
version_name=${version_name//\"/}
# Android's largest versionCode is 2100000000.
[[ $version_code =~ ^[1-9][0-9]{0,9}$ && $version_code -le 2100000000 ]] ||
  fail "versionCode in $gradle_file must be a whole number above 0; it is ${version_code:-missing}."
[[ $min_sdk =~ ^[1-9][0-9]{0,2}$ ]] || fail "minSdk in $gradle_file must be a whole number; it is ${min_sdk:-missing}."
tag="android-v$version_name"
title="Android $version_name"
apk_name="opentaskmanager-$version_name.apk"

pinned_certificate=$(cat android/release-cert.sha256)
[[ $pinned_certificate =~ ^[0-9a-f]{64}$ ]] ||
  fail "android/release-cert.sha256 must hold 64 lowercase hex characters."

out="dist/android/$version_name"
# Another build of the same commit need not be the same bytes, so its
# mapping.txt might not decode the published APK's stack traces.
if [[ -e $out/published.txt ]]; then
  fail "$out holds the published $version_name and is never replaced. Raise versionCode and versionName for the next release. To build this one again anyway, move that folder somewhere else first."
fi
if [[ -e $out ]]; then
  previous=$(cat "$out/commit.txt" 2> /dev/null || echo 'an unknown commit')
  [[ $previous == "$commit" ]] ||
    fail "$out already holds a build of $previous, and this is $commit. If $version_name was published, raise versionCode and versionName. If it wasn't, delete that folder and run this again."
fi

notes=
if [[ -n $notes_file ]]; then
  [[ -f $notes_file ]] || fail "The notes file doesn't exist: $notes_file"
  # A copy, so the release page and release.json say the same whatever happens to the file.
  notes=$work/notes.md
  python3 -I -c '
import sys
source, target = sys.argv[1:]
try:
    with open(source, encoding="utf-8", newline="") as file:
        text = file.read()
except UnicodeDecodeError:
    sys.exit("The notes file is not UTF-8 text.")
if text.endswith("\n"):
    text = text[:-1]
if not text.strip():
    sys.exit("The notes file is empty.")
if len(text.encode()) >= 16 * 1024:
    sys.exit("The release notes must be under 16 KB.")
with open(target, "w", encoding="utf-8", newline="") as file:
    file.write(text)
' "$notes_file" "$notes"
elif $publish; then
  fail "--publish needs --notes-file FILE, the release notes."
fi

# --- What only a published release has to satisfy ---

refuse_tag_on_origin() {
  local found
  found=$(git ls-remote origin "refs/tags/$tag") || fail "Couldn't read the tags on origin."
  [[ -z $found ]] || fail "Tag $tag already exists on origin. Raise versionCode and versionName."
}

if $publish; then
  command -v gh > /dev/null 2>&1 || fail "gh is needed to publish (brew install gh)."
  origin=$(git config --get remote.origin.url || true)
  case ${origin%.git} in
    "https://github.com/$repo" | "git@github.com:$repo" | "ssh://git@github.com/$repo") ;;
    *) fail "origin isn't github.com/$repo, where releases are published." ;;
  esac
  git fetch --quiet --no-tags origin '+refs/heads/main:refs/remotes/origin/main' ||
    fail "Couldn't fetch main from origin."
  git merge-base --is-ancestor "$commit" refs/remotes/origin/main ||
    fail "$commit isn't on origin's main. Merge and push it first."
  if git rev-parse --verify --quiet "refs/tags/$tag" > /dev/null; then
    fail "Tag $tag already exists here. Raise versionCode and versionName."
  fi
  refuse_tag_on_origin

  releases=$(gh release list --repo "$repo" --limit 10000 --json tagName,isDraft) ||
    fail "Couldn't list the releases of $repo."
  # One line per Android release: its tag, and whether it is a draft.
  android_releases=$(python3 -I -c '
import json, sys
for release in json.load(sys.stdin):
    if release["tagName"].startswith("android-v"):
        print(release["tagName"], "draft" if release["isDraft"] else "published")
' <<< "$releases") || fail "Couldn't read the list of releases of $repo."
  while read -r other_tag state; do
    [[ $other_tag != "$tag" ]] || fail "A release with the tag $tag already exists ($state)."
    [[ $state == published ]] || continue
    # The app reads the releases from the highest version down and stops at one it already has.
    other_name=${other_tag#android-v}
    if [[ $other_name =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
      highest=$(printf '%s\n' "$other_name" "$version_name" | sort -t . -k 1,1n -k 2,2n -k 3,3n | tail -n 1)
      [[ $highest == "$version_name" ]] ||
        fail "$version_name isn't above $other_tag. Phones that have that one would never see it; raise versionName."
    fi
    manifest=$(gh release download "$other_tag" --repo "$repo" --pattern release.json --output - < /dev/null) ||
      fail "Couldn't download release.json of $other_tag, so its versionCode is unknown."
    other_code=$(python3 -I -c '
import json, sys
code = json.load(sys.stdin)["versionCode"]
if type(code) is not int or code < 1:
    sys.exit("versionCode is not a whole number above 0")
print(code)
' <<< "$manifest" 2> /dev/null) || fail "Couldn't read versionCode in release.json of $other_tag."
    [[ $version_code -gt $other_code ]] ||
      fail "versionCode $version_code isn't above $other_code, which $other_tag has. No phone would install it; raise versionCode."
  done <<< "$android_releases"
fi

# --- Tools that check the APK, found before the long build ---

# Numbers compare as numbers: 100.0.0 is newer than 37.0.0. Previews are left out.
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
build_tools=$(
  for folder in "$sdk"/build-tools/*/; do
    folder=$(basename "$folder")
    if [[ $folder =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then echo "$folder"; fi
  done | sort -t . -k 1,1n -k 2,2n -k 3,3n | tail -n 1
)
build_tool() {
  if [[ -n $build_tools && -x $sdk/build-tools/$build_tools/$1 ]]; then
    echo "$sdk/build-tools/$build_tools/$1"
  else
    command -v "$1"
  fi
}
apksigner=$(build_tool apksigner) || fail "Couldn't find apksigner. Install the Android SDK build-tools or set ANDROID_HOME."
aapt2=$(build_tool aapt2) || fail "Couldn't find aapt2. Install the Android SDK build-tools or set ANDROID_HOME."

# --- Build ---

hide_trace
if [[ ${#missing[@]} -eq 4 ]]; then
  command -v security > /dev/null 2>&1 ||
    fail "No release key: set the four OTM_RELEASE_* variables (see android/README.md)."
  keystore=$HOME/.android/opentaskmanager-release.jks
  key_alias=opentaskmanager
  [[ -f $keystore ]] ||
    fail "No release key: $keystore doesn't exist. Restore it from your backup (see android/README.md)."
  store_password=$(security find-generic-password -s opentaskmanager-release-key -a opentaskmanager -w 2> /dev/null) ||
    store_password=
  [[ -n $store_password ]] ||
    fail "No release key: its password couldn't be read from the login Keychain (opentaskmanager-release-key). Restore it from your backup (see android/README.md)."
  key_password=$store_password
fi
[[ -f $keystore ]] || fail "No release key: $keystore doesn't exist."

echo 'Running the tests and lint.'
(cd android && ./gradlew --no-daemon testDebugUnitTest lintDebug) || fail 'The tests or lint failed, so nothing was built.'

echo "Building Android $version_name (versionCode $version_code) from $commit."
# An APK left by an earlier build must not pass for this one.
rm -f "$built_apk" "$built_mapping"
(
  cd android
  export OTM_RELEASE_KEYSTORE=$keystore OTM_RELEASE_KEYSTORE_PASSWORD=$store_password
  export OTM_RELEASE_KEY_ALIAS=$key_alias OTM_RELEASE_KEY_PASSWORD=$key_password
  # No daemon, Gradle's or Kotlin's, may live on with the password in its
  # environment, and no configuration cache may store it.
  exec ./gradlew --no-daemon --no-configuration-cache -Pkotlin.compiler.execution.strategy=in-process \
    :app:assembleRelease
) || fail "Gradle couldn't build the release."
unset store_password key_password
restore_trace

[[ -s $built_apk && -s $built_mapping ]] || fail "The build left no $built_apk or no $built_mapping."
commit_after=$(git rev-parse --verify 'HEAD^{commit}')
changes=$(tree_changes)
[[ $commit_after == "$commit" && -z $changes ]] ||
  fail "The checkout changed while the release was built, so nothing was kept. Run this again."

# --- Check the copy that would be published ---

mkdir -p dist/android
stage=$(mktemp -d "dist/android/.$version_name.XXXXXX")
chmod 755 "$stage"
apk="$stage/$apk_name"
cp "$built_apk" "$apk"
cp "$built_mapping" "$stage/mapping.txt"
echo "$commit" > "$stage/commit.txt"

signature=$("$apksigner" verify --verbose --print-certs "$apk") || fail "apksigner doesn't accept the APK's signature."
# One line per signature scheme, and one value when all of them name the same certificate.
certificates=$(sed -n 's/^.* certificate SHA-256 digest: \([0-9a-fA-F]*\)$/\1/p' <<< "$signature" | sort -u)
grep -qx 'Number of signers: 1' <<< "$signature" || fail "The APK must have exactly one signer."
[[ $certificates == "$pinned_certificate" ]] ||
  fail "The APK's certificate is ${certificates:-unknown}, not $pinned_certificate from android/release-cert.sha256. It wasn't signed with the release key."

badging=$("$aapt2" dump badging "$apk") || fail "aapt2 couldn't read the APK."
package=$(grep '^package: ' <<< "$badging" || true)
[[ $package == "package: name='$application_id' versionCode='$version_code' versionName='$version_name' "* ]] ||
  fail "The APK isn't $application_id $version_name ($version_code). It says: $package"
grep -Eqx "(minSdkVersion|sdkVersion):'$min_sdk'" <<< "$badging" || fail "The APK's minSdk isn't $min_sdk."
if grep -q '^application-debuggable' <<< "$badging"; then fail "The APK is debuggable."; fi

# Android's compiled files hold text as UTF-8 or UTF-16. The user name counts
# only as a whole word, or a user called "sam" would be found in "sample".
python3 -I -c '
import os, pwd, re, sys, zipfile
account = pwd.getpwuid(os.getuid())
homes = {path.rstrip("/") for path in (os.environ["HOME"], account.pw_dir)} - {""}
patterns = []
for encoding, letter in (("utf-8", b"[A-Za-z]"), ("utf-16-le", b"[A-Za-z]\\0")):
    patterns += [re.escape(home.encode(encoding)) for home in homes]
    patterns.append(b"(?<!" + letter + b")" + re.escape(account.pw_name.encode(encoding)) + b"(?!" + letter + b")")
private = re.compile(b"|".join(patterns))
with zipfile.ZipFile(sys.argv[1]) as apk:
    found = [name for name in apk.namelist() if private.search(name.encode()) or private.search(apk.read(name))]
if found:
    sys.exit("The APK names this computer\u2019s home folder or user in: " + ", ".join(found))
' "$apk"

python3 -I -c '
import hashlib, json, pathlib, sys
apk, target, code, name, min_sdk, notes = sys.argv[1:]
apk = pathlib.Path(apk)
manifest = {
    "versionCode": int(code),
    "versionName": name,
    "minSdk": int(min_sdk),
    "apk": apk.name,
    "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
}
if notes:
    manifest["notes"] = pathlib.Path(notes).read_bytes().decode()
text = json.dumps(manifest, ensure_ascii=False, indent=2) + "\n"
pathlib.Path(target).write_bytes(text.encode())
' "$apk" "$stage/release.json" "$version_code" "$version_name" "$min_sdk" "$notes"

# The folder is replaced only now, and only by a build of the same commit that
# was not published.
rm -rf "$out"
mv "$stage" "$out"
stage=
apk="$out/$apk_name"

cat <<EOF
Checked $apk.
  Release  $title, not marked as the latest
  Tag      $tag
  Commit   $commit
  Assets   $apk_name, release.json
  Kept     $out/mapping.txt, which decodes this build's stack traces (not published)
release.json:
$(cat "$out/release.json")
EOF

if ! $publish; then
  echo 'Nothing was sent to GitHub. To publish: scripts/android-release.sh --publish --notes-file FILE'
  exit 0
fi

# --- Publish ---

# gh would attach the release to a tag pushed during the build and ignore --target.
refuse_tag_on_origin
# Without --latest=false the Mac app's update check, which reads releases/latest, would find this one.
gh release create "$tag" --repo "$repo" --target "$commit" --title "$title" --notes-file "$notes" \
  --latest=false "$apk" "$out/release.json" ||
  fail "gh couldn't create the release. Look for a leftover draft at https://github.com/$repo/releases before trying again."
# Before reading it back: whatever that finds, people can download it now.
echo "https://github.com/$repo/releases/tag/$tag" > "$out/published.txt"

published=$(gh release view "$tag" --repo "$repo" --json tagName,isDraft,isPrerelease,assets) ||
  fail "$tag was published, but it couldn't be read back. Check https://github.com/$repo/releases/tag/$tag."
python3 -I -c '
import hashlib, json, pathlib, sys
release = json.load(sys.stdin)
tag, files = sys.argv[1], [pathlib.Path(path) for path in sys.argv[2:]]
problems = []
if release["tagName"] != tag or release["isDraft"] or release["isPrerelease"]:
    problems.append("it is not a full release with this tag")
assets = {asset["name"]: asset for asset in release["assets"]}
if len(release["assets"]) != len(files) or set(assets) != {file.name for file in files}:
    problems.append("its assets are " + (", ".join(sorted(assets)) or "missing"))
for file in files:
    asset, data = assets.get(file.name, {}), file.read_bytes()
    if asset and asset["size"] != len(data):
        problems.append(f"{file.name} has the wrong size")
    digest = asset.get("digest")
    if digest and digest != "sha256:" + hashlib.sha256(data).hexdigest():
        problems.append(f"{file.name} has the wrong SHA-256")
if problems:
    sys.exit(f"{tag} was published, but something is wrong: " + "; ".join(problems) + ".")
' "$tag" "$apk" "$out/release.json" <<< "$published"
tagged=$(git ls-remote origin "refs/tags/$tag") || fail "$tag was published, but its tag couldn't be read back."
[[ ${tagged%%[[:space:]]*} == "$commit" ]] || fail "$tag was published, but its tag doesn't name $commit."

if latest=$(gh api "repos/$repo/releases/latest" --jq .tag_name 2> "$work/latest-error"); then
  if [[ $latest == android-* ]]; then
    cat >&2 <<EOF

WARNING: GitHub now gives $latest as the latest release.
The Mac app reads the latest release to look for its own updates and can't use this one.
Mark a Mac release as the latest: gh release edit vX.Y.Z --repo $repo --latest

EOF
  fi
elif ! grep -q 'HTTP 404' "$work/latest-error"; then
  echo "Couldn't check which release GitHub gives as the latest: $(cat "$work/latest-error")" >&2
fi
echo "Published and read back: https://github.com/$repo/releases/tag/$tag"
