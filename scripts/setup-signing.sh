#!/usr/bin/env bash
set -euo pipefail
umask 077
repo=TheOsmanYILDIRIM/forma-studio
dir="$HOME/.local/share/forma-signing"
mkdir -p "$dir"
key="$dir/forma.p12"
passfile="$dir/password"
if [[ -e "$key" || -e "$passfile" ]]; then
  [[ -f "$key" && -f "$passfile" ]] || { echo "Incomplete key pair; restore backup first."; exit 1; }
else
  openssl rand -hex 24 > "$passfile"
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -storepass:file "$passfile" -keypass:file "$passfile" -alias forma -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Forma Studio"
fi
base64 < "$key" | tr -d '\n' | gh secret set FORMA_KEYSTORE_B64 -R "$repo"
gh secret set FORMA_KEY_PASSWORD -R "$repo" < "$passfile"
echo "Preserve a secure offline backup of $dir; do not regenerate the signing identity."
