#!/usr/bin/env bash
# Carrier IMS for Pixel (xposed) — release signing key bootstrap.
#
# The signing values only ever live in the GitHub secrets of this repository.
# Nothing sensitive is printed, summarised or uploaded:
#   * every value is masked with ::add-mask:: before it is used;
#   * the step summary receives certificate metadata only;
#   * the temporary keystore is shredded when the job ends.
#
# Modes (INPUT_MODE):
#   validate  decode the existing ANDROID_KEYSTORE_* secrets and print metadata
#   generate  create a keystore with random passwords, then store all four
#             values through `gh secret set` (needs INPUT_SECRETS_TOKEN with
#             secrets write access)
set -euo pipefail

MODE="${INPUT_MODE:-validate}"
ALIAS="${INPUT_ALIAS:-axonex}"
VALIDITY="${INPUT_VALIDITY:-10000}"
SECRETS_TOKEN="${INPUT_SECRETS_TOKEN:-}"

STORE_PASSWORD="${ANDROID_KEYSTORE_PASSWORD:-}"
KEYSTORE_BASE64="${ANDROID_KEYSTORE_BASE64:-}"
ALIAS_SECRET="${ANDROID_KEY_ALIAS:-}"
SECRETS_UPDATED="n/a"

WORK="$(mktemp -d)"
KEYSTORE="$WORK/release.keystore"
# shellcheck disable=SC2064
trap 'shred -u "$KEYSTORE" 2>/dev/null || rm -f "$KEYSTORE"; rm -rf "$WORK"' EXIT
umask 077

mask() {
  if [ -n "${1:-}" ]; then
    echo "::add-mask::$1"
  fi
}

random_password() {
  # 32 alphanumeric characters: keytool and PKCS12 both accept them, and the
  # value never needs shell escaping.
  LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c 32
}

case "$MODE" in
  generate)
    STORE_PASSWORD="$(random_password)"
    KEY_PASSWORD="$STORE_PASSWORD"
    mask "$STORE_PASSWORD"
    mask "$KEY_PASSWORD"
    # 通过环境变量把口令交给 keytool，避免出现在进程参数里
    export CARRIER_STORE_PASS="$STORE_PASSWORD"
    export CARRIER_KEY_PASS="$KEY_PASSWORD"

    keytool -genkeypair -noprompt \
      -keystore "$KEYSTORE" \
      -storetype PKCS12 \
      -alias "$ALIAS" \
      -keyalg RSA \
      -keysize 4096 \
      -validity "$VALIDITY" \
      -dname "CN=AxoNex, OU=Carrier IMS for Pixel, O=AxoNex, L=Unknown, ST=Unknown, C=CN" \
      -storepass:env CARRIER_STORE_PASS \
      -keypass:env CARRIER_KEY_PASS >/dev/null 2>&1

    KEYSTORE_BASE64="$(base64 -w0 "$KEYSTORE")"
    mask "$KEYSTORE_BASE64"

    if [ -n "$SECRETS_TOKEN" ]; then
      export GH_TOKEN="$SECRETS_TOKEN"
      repo_args=(--repo "${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is required}")
      printf '%s' "$KEYSTORE_BASE64" | gh secret set ANDROID_KEYSTORE_BASE64 "${repo_args[@]}" --body-file -
      printf '%s' "$STORE_PASSWORD" | gh secret set ANDROID_KEYSTORE_PASSWORD "${repo_args[@]}" --body-file -
      printf '%s' "$KEY_PASSWORD" | gh secret set ANDROID_KEY_PASSWORD "${repo_args[@]}" --body-file -
      printf '%s' "$ALIAS" | gh secret set ANDROID_KEY_ALIAS "${repo_args[@]}" --body-file -
      SECRETS_UPDATED="yes"
    else
      SECRETS_UPDATED="no (INPUT_SECRETS_TOKEN was empty)"
    fi
    ;;

  validate)
    if [ -z "$KEYSTORE_BASE64" ] || [ -z "$STORE_PASSWORD" ] || [ -z "$ALIAS_SECRET" ]; then
      echo "::error::ANDROID_KEYSTORE_BASE64 / ANDROID_KEYSTORE_PASSWORD / ANDROID_KEY_ALIAS are not all configured"
      exit 1
    fi
    mask "$KEYSTORE_BASE64"
    mask "$STORE_PASSWORD"
    printf '%s' "$KEYSTORE_BASE64" | base64 -d > "$KEYSTORE"
    ALIAS="$ALIAS_SECRET"
    export CARRIER_STORE_PASS="$STORE_PASSWORD"
    ;;

  *)
    echo "::error::unknown mode: ${MODE}"
    exit 1
    ;;
esac

chmod 600 "$KEYSTORE"

INFO="$(keytool -list -v -keystore "$KEYSTORE" -storepass:env CARRIER_STORE_PASS -alias "$ALIAS")"
FINGERPRINT="$(printf '%s\n' "$INFO" | sed -n 's/^[[:space:]]*SHA256: //p' | head -1)"
OWNER="$(printf '%s\n' "$INFO" | sed -n 's/^Owner: //p' | head -1)"
VALID="$(printf '%s\n' "$INFO" | sed -n 's/^Valid from: //p' | head -1)"
FILESHA="$(sha256sum "$KEYSTORE" | cut -d' ' -f1)"

{
  echo "### Release signing key"
  echo ""
  echo "| 项目 | 值 |"
  echo "| --- | --- |"
  echo "| 模式 | \`${MODE}\` |"
  echo "| 别名 | \`${ALIAS}\` |"
  echo "| 证书 SHA-256 | \`${FINGERPRINT:-unknown}\` |"
  echo "| keystore SHA-256 | \`${FILESHA}\` |"
  echo "| 主体 | ${OWNER:-unknown} |"
  echo "| 有效期 | ${VALID:-unknown} |"
  echo "| secrets 已更新 | ${SECRETS_UPDATED} |"
  echo ""
  echo "本页只包含证书元数据：没有任何口令或 keystore 内容。"
  echo "运行结束后可在 Actions 中删除本次运行记录（输入仍可能留在运行事件里）。"
} >> "${GITHUB_STEP_SUMMARY:-/dev/stdout}"
