#!/usr/bin/env bash
# Arma contraluz.ipa sin firma. Quien la instala la firma con su propia cuenta gratuita de Apple; ver ios/README.md.
set -euo pipefail
cd "$(dirname "$0")/.."
xcodebuild build -project ios/Contraluz.xcodeproj -scheme Contraluz -configuration Release -destination "generic/platform=iOS" \
  -derivedDataPath ios/build/xcode CODE_SIGNING_ALLOWED=NO > ios-ipa.txt 2>&1 || { grep -E "error:|^e: |ld: |Undefined symbol" -A3 ios-ipa.txt | head -40; exit 1; }
rm -f ios-ipa.txt
tmp=$(mktemp -d)
mkdir "$tmp/Payload"
cp -R ios/build/xcode/Build/Products/Release-iphoneos/Contraluz.app "$tmp/Payload/"
rm -f contraluz.ipa
(cd "$tmp" && zip -qry - Payload) > contraluz.ipa
rm -rf "$tmp"
ls -lh contraluz.ipa
