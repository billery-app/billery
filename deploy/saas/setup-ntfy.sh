#!/usr/bin/env bash
# Provision only the kit's ntfy. Keep credentials off command lines and replace .env atomically.
set -euo pipefail
cd "$(dirname "$0")"
umask 077
[[ -f .env ]] || { echo "Configure .env first" >&2; exit 1; }
exec 9< .
flock -n 9 || { echo "Another setup is running in this folder" >&2; exit 1; }
chmod 600 .env
value() { sed -n "s/^$1=//p" .env; }
url=$(value BILLERY_SAAS_FEEDBACK_NTFY)
token=$(value BILLERY_SAAS_FEEDBACK_NTFY_TOKEN)
password=$(value NTFY_READER_PASSWORD)
writer=$(value NTFY_WRITER_USER)
reader=$(value NTFY_READER_USER)
if [[ -z "$url$token$password$writer$reader" ]]; then
  suffix=$(openssl rand -hex 8)
  writer="writer-$suffix"
  reader="reader-$suffix"
  password=$(openssl rand -hex 24)
  url="http://ntfy/feedback-$suffix"
elif [[ ! "$url" =~ ^http://ntfy/feedback-[a-f0-9]+$ || -z "$password" || -z "$token" ||
        ! "$writer" =~ ^writer-[a-f0-9]+$ || ! "$reader" =~ ^reader-[a-f0-9]+$ ]]; then
  echo "Refusing to overwrite external or incomplete feedback credentials" >&2
  exit 1
fi

docker compose --profile ntfy up -d --wait --wait-timeout 30 ntfy
container=$(docker compose --profile ntfy ps -q ntfy)
ntfy() { docker exec "$container" ntfy "$@"; }
# Pass the password over stdin to the container, then through the CLI's environment.
add_user() {
  docker exec -i "$container" sh -ec '
    read -r NTFY_PASSWORD
    export NTFY_PASSWORD
    exec ntfy user add "$1"
  ' sh "$1"
}
if [[ -z "$token" ]]; then
  openssl rand -hex 24 | add_user "$writer"
  add_user "$reader" <<< "$password"
  token=$(ntfy token add "$writer" 2>&1 | awk '$1 == "token" {print $2}')
  [[ "$token" =~ ^tk_[a-zA-Z0-9_-]+$ ]] || exit 1
else
  users=$(ntfy user list 2>&1)
  for user in "$writer" "$reader"; do
    grep -Fq "user $user (role: user," <<< "$users" || { echo "Missing ntfy user or wrong role" >&2; exit 1; }
  done
fi
ntfy access "$writer" "${url##*/}" write-only
ntfy access "$reader" "${url##*/}" read-only

tmp=$(mktemp .env.XXXXXXXX)
trap 'rm -f "$tmp"' EXIT
{
  awk '!/^(BILLERY_SAAS_FEEDBACK_NTFY(_TOKEN|_INTERNAL_HOST)?|NTFY_(WRITER_USER|READER_USER|READER_PASSWORD))=/' .env
  printf 'BILLERY_SAAS_FEEDBACK_NTFY=%s\nBILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST=ntfy\n' "$url"
  printf 'BILLERY_SAAS_FEEDBACK_NTFY_TOKEN=%s\nNTFY_WRITER_USER=%s\n' "$token" "$writer"
  printf 'NTFY_READER_USER=%s\nNTFY_READER_PASSWORD=%s\n' "$reader" "$password"
} > "$tmp"
mv "$tmp" .env
