#!/usr/bin/env bash
# cartel-audit.sh: evidence collector for the CartelTV Android TV / Media3 app. Run from the project root.
#
# Writes audit-evidence-<timestamp>.txt at the root: build files, the manifest, then one grep section per
# hazard class. The counts are a map of where to look, not findings — every hit still has to be read, and
# anything about a lifecycle, an export boundary or a trust decision has to be read in full.
set -u

OUT="audit-evidence-$(date +%Y%m%d-%H%M%S).txt"

# Vendored trees and build caches. .android-sdk holds the Android and library sources and third_party holds
# libdovi: a hit in either is never CartelTV's code, and unpruned they bury the app's own hits.
PRUNE=(
  --exclude-dir=.git --exclude-dir=build --exclude-dir=.gradle --exclude-dir=.gradle-buffy
  --exclude-dir=.kotlin --exclude-dir=.android-sdk --exclude-dir=third_party --exclude-dir=.serena
  --exclude-dir=.superpowers --exclude-dir=.smartroute --exclude-dir=.ruff_cache --exclude-dir=.idea
  --exclude-dir=.freebuff --exclude-dir=.agents --exclude-dir=.claude --exclude-dir=.vscode
  --exclude-dir=node_modules
)
SKIP_FIND=(-not -path './.android-sdk/*' -not -path './third_party/*' -not -path '*/.git/*' -not -path '*/build/*')

# A leading blank line keeps every header on a line of its own, even after a dumped file that ends without a
# trailing newline (AndroidManifest.xml does), which would otherwise glue the next header onto its last line.
sec() { printf '\n## %s\n' "$1" >>"$OUT"; }

hit() { # hit [-i] <title> <extended regex>...
  local flags=()
  if [ "$1" = "-i" ]; then
    flags=(-i)
    shift
  fi
  sec "$1"
  shift
  grep -rn "${flags[@]}" "${PRUNE[@]}" --include="$GLOB" -E "$@" . 2>/dev/null >>"$OUT" ||
    echo "(none)" >>"$OUT"
  echo >>"$OUT"
}

echo "# CartelTV audit evidence: $(pwd)" >"$OUT"

sec "Build config"
find . -name 'build.gradle*' "${SKIP_FIND[@]}" -exec sh -c 'echo "--- $1"; cat "$1"' _ {} \; >>"$OUT" 2>/dev/null
printf '\n' >>"$OUT"
cat gradle/libs.versions.toml >>"$OUT" 2>/dev/null
printf '\n' >>"$OUT"

sec "Manifests"
find . -name AndroidManifest.xml "${SKIP_FIND[@]}" -exec sh -c 'echo "--- $1"; cat "$1"' _ {} \; >>"$OUT" 2>/dev/null

GLOB='*.kt'
# Case-insensitive: the first pass matched only lowercase names and so missed P12_PASSWORD, API_KEY and
# OPEN_CLIENT_ID style constants, which is exactly the shape a real credential takes in this tree.
hit -i "Hardcoded secrets / keys (Kotlin)" '(api[_-]?key|secret|token|password|bearer|authorization)\s*[=:]\s*"[^"]{6,}"'
hit "Plain HTTP URLs" '"http://'
hit "Logging in code" '\b(Log\.[dviwe]|println|Timber\.)\('
hit "GlobalScope usage" 'GlobalScope\.'
hit "runBlocking (main-thread hazard)" 'runBlocking'
hit "Blocking calls on main thread candidates" 'Thread\.sleep|\.execute\(\)'
hit "Player creation" 'ExoPlayer\.Builder|Player\.Builder|MediaController'
hit "Player release sites" '\.release\(\)'
hit "WebView usage" 'WebView|setJavaScriptEnabled|addJavascriptInterface'
hit "Unsafe SSL / trust-all" 'TrustManager|X509TrustManager|HostnameVerifier|checkServerTrusted|allowAllHostnames'
hit "Runtime exec / reflection" 'Runtime\.getRuntime|ProcessBuilder|Class\.forName'
hit "Intent extras read unchecked" 'getStringExtra|getIntExtra|intent\.data|getQueryParameter'
hit "Empty catch blocks" 'catch\s*\([^)]*\)\s*\{\s*\}'
# `!!.` only matches a dereferenced unwrap; a bare `!!` passed as an argument or returned is the common shape.
hit "Force unwraps" '!![^=]|!!$'
hit "Deprecated / risky APIs" 'AsyncTask|onBackPressed\(\)|startActivityForResult|getExternalStorage|MODE_WORLD'
hit "Focus / D-pad handling" 'onKeyDown|onKeyUp|OnKeyListener|focusable|requestFocus|dispatchKeyEvent'

GLOB='*.xml'
hit "Cleartext / backup flags in XML" 'cleartextTrafficPermitted|allowBackup|debuggable'
# The export boundary itself: XML attributes are read by attribute, so grep cannot see which component they
# belong to. Read every hit against <application>/<activity>/<service>/<receiver>/<provider> in the manifest.
hit "Exported components and their guards" 'android:exported|android:permission|grantUriPermissions'

GLOB='*.gradle*'
hit "Release minify / shrink" 'minifyEnabled|isMinifyEnabled|shrinkResources|isDebuggable'
hit "Signing configs in source" 'storePassword|keyPassword'

GLOB='*.kt'
# Permissions that only adb can grant are the ones worth auditing: the app holds state no user consented to.
hit "adb-granted / privileged permissions in code" 'WRITE_SECURE_SETTINGS|PACKAGE_USAGE_STATS|QUERY_ALL_PACKAGES|KILL_BACKGROUND_PROCESSES|REQUEST_INSTALL_PACKAGES|RECORD_AUDIO'

echo
echo "Wrote $OUT"
