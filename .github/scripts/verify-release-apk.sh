#!/usr/bin/env bash
set -euo pipefail

# Mandatory release APK cryptographic, signing certificate, and manifest verification script.
# Used by .github/workflows/android-release.yml and .github/workflows/android-build.yml.
#
# Never confuses the APK file SHA-256 checksum with the X.509 signing certificate SHA-256 fingerprint.

APK_PATH="${1:-dist/RetroGrade.apk}"
OUT_DIR="${2:-dist}"
GRADLE_FILE="${GRADLE_FILE:-app/build.gradle.kts}"
CERT_PIN_FILE="${CERT_PIN_FILE:-signing/expected-release-cert-sha256.txt}"
EXPECTED_RELEASE_TAG="${EXPECTED_RELEASE_TAG:-}"
EXPECTED_SIGNING_CERT_SHA256="${EXPECTED_SIGNING_CERT_SHA256:-}"
KEYSTORE_CERT_SHA256="${KEYSTORE_CERT_SHA256:-}"

if [ ! -s "$APK_PATH" ]; then
  echo "::error::Signed release APK is missing or empty at $APK_PATH" >&2
  exit 1
fi

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_ROOT" ] || [ ! -d "$SDK_ROOT/build-tools" ]; then
  echo "::error::ANDROID_HOME / ANDROID_SDK_ROOT build-tools directory not found." >&2
  exit 1
fi

APKSIGNER="$(find "$SDK_ROOT/build-tools" -maxdepth 2 -name apksigner -type f | sort -V | tail -n 1)"
AAPT2="$(find "$SDK_ROOT/build-tools" -maxdepth 2 -name aapt2 -type f | sort -V | tail -n 1)"

if [ -z "$APKSIGNER" ] || [ ! -x "$APKSIGNER" ]; then
  echo "::error::Android apksigner binary not found under $SDK_ROOT/build-tools" >&2
  exit 1
fi
if [ -z "$AAPT2" ] || [ ! -x "$AAPT2" ]; then
  echo "::error::Android aapt2 binary not found under $SDK_ROOT/build-tools" >&2
  exit 1
fi

echo "Using apksigner: $APKSIGNER"
echo "Using aapt2:     $AAPT2"

normalize_sha256() {
  printf '%s' "$1" | tr -d '[:space:]:' | tr '[:upper:]' '[:lower:]'
}

# 1. Resolve optional external pinned certificate SHA-256 and keystore-derived SHA-256
if [ -z "$EXPECTED_SIGNING_CERT_SHA256" ] && [ -f "$CERT_PIN_FILE" ]; then
  EXPECTED_SIGNING_CERT_SHA256="$(grep -Ev '^\s*(#|$)' "$CERT_PIN_FILE" | head -n 1 || true)"
fi
EXPECTED_SIGNING_CERT_SHA256="$(normalize_sha256 "$EXPECTED_SIGNING_CERT_SHA256")"
KEYSTORE_CERT_SHA256="$(normalize_sha256 "$KEYSTORE_CERT_SHA256")"

if [ -n "$EXPECTED_SIGNING_CERT_SHA256" ] && ! printf '%s' "$EXPECTED_SIGNING_CERT_SHA256" | grep -Eq '^[a-f0-9]{64}$'; then
  echo "::error::Invalid EXPECTED_SIGNING_CERT_SHA256 format (must be a 64-character hex SHA-256 certificate fingerprint)." >&2
  exit 1
fi

if [ -n "$KEYSTORE_CERT_SHA256" ] && ! printf '%s' "$KEYSTORE_CERT_SHA256" | grep -Eq '^[a-f0-9]{64}$'; then
  echo "::error::Invalid KEYSTORE_CERT_SHA256 format extracted from release keystore." >&2
  exit 1
fi

if [ -z "$EXPECTED_SIGNING_CERT_SHA256" ] && [ -z "$KEYSTORE_CERT_SHA256" ]; then
  echo "::error::No reference signing certificate SHA-256 provided (set KEYSTORE_CERT_SHA256 or EXPECTED_SIGNING_CERT_SHA256)." >&2
  exit 1
fi

# 2. Cryptographically verify APK signature with apksigner and extract certificate identity
APKSIGNER_OUT="$("$APKSIGNER" verify --verbose --print-certs "$APK_PATH" 2>&1)" || {
  echo "::error::apksigner verification failed for $APK_PATH" >&2
  printf '%s\n' "$APKSIGNER_OUT" >&2
  exit 1
}

SIGNING_CERT_SHA256="$(printf '%s\n' "$APKSIGNER_OUT" | sed -n 's/^.*certificate SHA-256 digest:[[:space:]]*\([0-9a-fA-F:]*\).*/\1/p' | head -n 1 | tr -d ':' | tr '[:upper:]' '[:lower:]')"
SIGNING_CERT_DN="$(printf '%s\n' "$APKSIGNER_OUT" | sed -n 's/^.*certificate DN:[[:space:]]*\(.*\)/\1/p' | head -n 1)"

if ! printf '%s' "$SIGNING_CERT_SHA256" | grep -Eq '^[a-f0-9]{64}$'; then
  echo "::error::Could not extract valid SHA-256 certificate fingerprint from apksigner output." >&2
  printf '%s\n' "$APKSIGNER_OUT" >&2
  exit 1
fi

# Strictly reject Android Debug certificates from ever being published as stable releases
if printf '%s' "$SIGNING_CERT_DN" | grep -qi 'CN=Android Debug'; then
  echo "::error::Release rejected: APK is signed with an Android Debug certificate ($SIGNING_CERT_DN). Debug-signed APKs must never be published as official releases." >&2
  exit 1
fi

# Verify APK certificate matches the decoded permanent release keystore alias ('retrograde')
if [ -n "$KEYSTORE_CERT_SHA256" ] && [ "$SIGNING_CERT_SHA256" != "$KEYSTORE_CERT_SHA256" ]; then
  echo "::error::Release rejected: APK signing certificate SHA-256 ($SIGNING_CERT_SHA256) does NOT match retrograde-release.jks alias 'retrograde' ($KEYSTORE_CERT_SHA256)." >&2
  exit 1
fi

# Verify APK certificate matches optional pinned reference fingerprint when configured
if [ -n "$EXPECTED_SIGNING_CERT_SHA256" ]; then
  if [ "$SIGNING_CERT_SHA256" != "$EXPECTED_SIGNING_CERT_SHA256" ]; then
    echo "::error::Release rejected: APK signing certificate SHA-256 ($SIGNING_CERT_SHA256) does NOT match pinned permanent release certificate ($EXPECTED_SIGNING_CERT_SHA256)." >&2
    exit 1
  fi
  echo "Certificate pin check PASSED against EXPECTED_SIGNING_CERT_SHA256."
else
  echo "::notice::Verified permanent release certificate SHA-256: $SIGNING_CERT_SHA256 — optionally pin this public fingerprint in GitHub Actions variable EXPECTED_SIGNING_CERT_SHA256 or $CERT_PIN_FILE to lock future releases against accidental key rotation."
fi

echo "Verified APK signing certificate DN:      $SIGNING_CERT_DN"
echo "Verified APK signing certificate SHA-256: $SIGNING_CERT_SHA256"

# 3. Verify APK manifest metadata (applicationId, versionName, versionCode, minSdk) via aapt2
BADGING="$("$AAPT2" dump badging "$APK_PATH")"

# 4. Compute APK file SHA-256 checksum (distinct from signing certificate SHA-256!)
APK_FILE_SHA256="$(sha256sum "$APK_PATH" | awk '{print $1}' | tr '[:upper:]' '[:lower:]')"
APK_SIZE_BYTES="$(stat -c%s "$APK_PATH")"
APK_SIZE_HR="$(du -h "$APK_PATH" | awk '{print $1}')"
PUBLISHED_AT="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"

if [ "$APK_FILE_SHA256" = "$SIGNING_CERT_SHA256" ]; then
  echo "::error::Sanity check failed: APK file hash unexpectedly equals signing certificate fingerprint." >&2
  exit 1
fi

mkdir -p "$OUT_DIR"
printf '%s  RetroGrade.apk\n' "$APK_FILE_SHA256" > "$OUT_DIR/RetroGrade.apk.sha256"

python3 - "$GRADLE_FILE" "$BADGING" "$APK_FILE_SHA256" "$SIGNING_CERT_SHA256" "$APK_SIZE_BYTES" "$PUBLISHED_AT" "$OUT_DIR/update.json" "$EXPECTED_RELEASE_TAG" <<'PYEOF'
import json, re, sys

gradle_file, badging, file_sha256, cert_sha256, size_bytes_str, published_at, out_json, expected_tag = sys.argv[1:9]
size_bytes = int(size_bytes_str)

with open(gradle_file, "r", encoding="utf-8") as f:
    gradle_text = f.read()

def extract_gradle(pattern, label):
    m = re.search(pattern, gradle_text)
    if not m:
        raise SystemExit(f"::error::Failed to parse {label} from {gradle_file}")
    return m.group(1)

expected_app_id = extract_gradle(r'applicationId\s*=\s*"([^"]+)"', "applicationId")
expected_version_code = int(extract_gradle(r'versionCode\s*=\s*(\d+)', "versionCode"))
expected_version_name = extract_gradle(r'versionName\s*=\s*"([^"]+)"', "versionName")
expected_min_sdk = int(extract_gradle(r'minSdk\s*=\s*(\d+)', "minSdk"))

if expected_app_id != "com.aistudio.snapora.vxkrmp":
    raise SystemExit(f"::error::Unexpected applicationId '{expected_app_id}' (expected com.aistudio.snapora.vxkrmp)")

pkg_match = re.search(r"package:\s+name='([^']+)'\s+versionCode='(\d+)'\s+versionName='([^']+)'", badging)
if not pkg_match:
    raise SystemExit("::error::Failed to parse package metadata from aapt2 dump badging output")

apk_app_id, apk_version_code_str, apk_version_name = pkg_match.groups()
apk_version_code = int(apk_version_code_str)

sdk_match = re.search(r"(?:minSdkVersion|sdkVersion):'(\d+)'", badging)
if not sdk_match:
    raise SystemExit("::error::Failed to parse minSdkVersion/sdkVersion from aapt2 dump badging output")
apk_min_sdk = int(sdk_match.group(1))

if apk_app_id != expected_app_id:
    raise SystemExit(f"::error::APK applicationId '{apk_app_id}' != build.gradle.kts '{expected_app_id}'")
if apk_version_code != expected_version_code:
    raise SystemExit(f"::error::APK versionCode '{apk_version_code}' != build.gradle.kts '{expected_version_code}'")
if apk_version_name != expected_version_name:
    raise SystemExit(f"::error::APK versionName '{apk_version_name}' != build.gradle.kts '{expected_version_name}'")
if apk_min_sdk != expected_min_sdk:
    raise SystemExit(f"::error::APK minSdk '{apk_min_sdk}' != build.gradle.kts '{expected_min_sdk}'")

if expected_tag:
    normalized_tag = expected_tag.lstrip("vV")
    if normalized_tag != apk_version_name:
        raise SystemExit(
            f"::error::Release tag '{expected_tag}' does not match APK versionName '{apk_version_name}'."
        )

metadata = {
    "versionName": apk_version_name,
    "versionCode": apk_version_code,
    "applicationId": apk_app_id,
    "minSdk": apk_min_sdk,
    "apkFileName": "RetroGrade.apk",
    "apkSizeBytes": size_bytes,
    "sha256": file_sha256,
    "signingCertSha256": cert_sha256,
    "buildType": "release",
    "publishedAt": published_at,
}

with open(out_json, "w", encoding="utf-8") as out:
    json.dump(metadata, out, indent=2)
    out.write("\n")

print("Verified APK manifest & generated update.json:")
print(json.dumps(metadata, indent=2))
PYEOF

if [ -n "${GITHUB_OUTPUT:-}" ]; then
  {
    echo "sha256=$APK_FILE_SHA256"
    echo "signing_cert_sha256=$SIGNING_CERT_SHA256"
    echo "size=$APK_SIZE_HR"
    echo "size_bytes=$APK_SIZE_BYTES"
  } >> "$GITHUB_OUTPUT"
fi

echo "Release verification PASSED ($APK_SIZE_HR / $APK_SIZE_BYTES bytes)"
