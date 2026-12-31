#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT="$SCRIPT_DIR/ArcFlow.xcodeproj"
SCHEME="ArcFlow"
DERIVED_DATA="$SCRIPT_DIR/build/DerivedData"
ARCHIVE_APP="$DERIVED_DATA/Build/Products/Release-iphoneos/ArcFlow.app"
OUT_IPA="$SCRIPT_DIR/build/ArcFlow-unsigned.ipa"

echo "==> Building Release-iphoneos unsigned ArcFlow.app..."
rm -rf "$SCRIPT_DIR/build/Payload" "$OUT_IPA"

xcodebuild \
  -project "$PROJECT" \
  -scheme "$SCHEME" \
  -configuration Release \
  -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  -derivedDataPath "$DERIVED_DATA" \
  CODE_SIGNING_ALLOWED=NO \
  CODE_SIGNING_REQUIRED=NO \
  CODE_SIGN_IDENTITY="" \
  CODE_SIGNING_ENTITLEMENTS="" \
  AD_HOC_CODE_SIGNING_ALLOWED=NO \
  build

if [[ ! -d "$ARCHIVE_APP" ]]; then
  echo "ERROR: Expected built app at $ARCHIVE_APP" >&2
  exit 1
fi

echo "==> Packaging Payload/ArcFlow.app -> $OUT_IPA..."
mkdir -p "$SCRIPT_DIR/build/Payload"
cp -R "$ARCHIVE_APP" "$SCRIPT_DIR/build/Payload/ArcFlow.app"
# Strip any leftover _CodeSignature if present so the IPA is strictly unsigned
rm -rf "$SCRIPT_DIR/build/Payload/ArcFlow.app/_CodeSignature"

(
  cd "$SCRIPT_DIR/build"
  zip -qry "$OUT_IPA" Payload
)
rm -rf "$SCRIPT_DIR/build/Payload"

echo "==> Done! Unsigned IPA created at:"
ls -lh "$OUT_IPA"
