#!/usr/bin/env bash
set -euo pipefail
umask 077
repo=TheOsmanYILDIRIM/forma-studio
dir="$HOME/.local/share/forma-signing"
mkdir -p "$dir"
key="$dir/forma.p12"
passfile="$dir/password"
for cmd in gh keytool openssl base64; do
  command -v "$cmd" >/dev/null || { echo "Missing required command: $cmd"; exit 1; }
done
gh auth status >/dev/null
remote_secrets="$(gh secret list -R "$repo" --json name --jq '.[].name')"
remote_fingerprint="$(gh variable list -R "$repo" --json name,value --jq '.[] | select(.name=="FORMA_CERT_SHA256") | .value')"
if [[ -e "$key" || -e "$passfile" ]]; then
  [[ -f "$key" && -f "$passfile" ]] || { echo "Incomplete key pair; restore backup first."; exit 1; }
elif [[ -n "$remote_fingerprint" ]] || grep -Eq '^FORMA_(KEYSTORE_B64|KEY_PASSWORD)$' <<<"$remote_secrets"; then
  echo "A signing identity already exists. Restore its local backup; refusing to generate a replacement."
  exit 1
else
  openssl rand -hex 24 > "$passfile"
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -storepass:file "$passfile" -keypass:file "$passfile" -alias forma -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Forma Studio"
fi
fingerprint="$(keytool -exportcert -keystore "$key" -storepass:file "$passfile" -alias forma | openssl dgst -sha256 -r | cut -d' ' -f1)"
[[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]] || { echo "Cannot verify signing certificate."; exit 1; }
if [[ -n "$remote_fingerprint" && "$remote_fingerprint" != "$fingerprint" ]]; then
  echo "Signing certificate does not match the pinned identity. Aborting."
  exit 1
fi
if [[ -z "$remote_fingerprint" ]] && grep -Eq '^FORMA_(KEYSTORE_B64|KEY_PASSWORD)$' <<<"$remote_secrets"; then
  echo "Remote signing secrets exist without a pinned fingerprint. Inspect and migrate manually; refusing overwrite."
  exit 1
fi
gh variable set FORMA_CERT_SHA256 -R "$repo" --body "$fingerprint"
base64 < "$key" | tr -d '\n' | gh secret set FORMA_KEYSTORE_B64 -R "$repo"
gh secret set FORMA_KEY_PASSWORD -R "$repo" < "$passfile"
echo "Certificate SHA-256: $fingerprint"
echo "Preserve a secure offline backup of $dir; do not regenerate the signing identity."
gh workflow run android.yml -R "$repo" --ref main
