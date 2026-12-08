#!/usr/bin/env bash
# Generates a fresh Android signing keystore and prints the four values the CI workflows expect.
# Nothing here touches the repository: the keystore is written under .work/signing/ (git-ignored
# through *.keystore) and only its base64 form leaves the machine.
#
# Usage:
#   KEY_PASSWORD=... KEY_ALIAS=axonex VALIDITY=10000 bash scripts/init-signing-keys.sh
# Without KEY_PASSWORD a random one is generated. PKCS12 requires the key password to equal the
# store password, so a single password covers both secrets.
set -euo pipefail

OUTPUT_DIR="${OUTPUT_DIR:-.work/signing}"
ALIAS="${KEY_ALIAS:-axonex}"
VALIDITY="${VALIDITY:-10000}"
PASSWORD="${KEY_PASSWORD:-$(openssl rand -hex 16)}"
KEYSTORE="$OUTPUT_DIR/carrier-ims.keystore"

mkdir -p "$OUTPUT_DIR"
rm -f "$KEYSTORE" "$KEYSTORE.b64"

keytool -genkeypair \
  -keystore "$KEYSTORE" \
  -storetype PKCS12 \
  -alias "$ALIAS" \
  -keyalg RSA \
  -keysize 4096 \
  -validity "$VALIDITY" \
  -dname "CN=AxoNex, OU=Carrier IMS for Pixel, O=AxoNex, L=Unknown, ST=Unknown, C=CN" \
  -storepass "$PASSWORD" \
  -keypass "$PASSWORD"

echo "keystore: $KEYSTORE"
keytool -list -v -keystore "$KEYSTORE" -storepass "$PASSWORD" | sed -n '1,10p'
base64 -w0 "$KEYSTORE" > "$KEYSTORE.b64"
SHA="$(sha256sum "$KEYSTORE" | cut -d' ' -f1)"

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "## 签名密钥已生成"
    echo ""
    echo "在仓库 Settings → Secrets and variables → Actions 里新建下面四个 secret（整段复制，不要换行）："
    echo ""
    echo '```'
    echo "ANDROID_KEYSTORE_BASE64=$(cat "$KEYSTORE.b64")"
    echo "ANDROID_KEYSTORE_PASSWORD=$PASSWORD"
    echo "ANDROID_KEY_ALIAS=$ALIAS"
    echo "ANDROID_KEY_PASSWORD=$PASSWORD"
    echo '```'
    echo ""
    echo "| 项目 | 值 |"
    echo "| --- | --- |"
    echo "| 别名 | \`$ALIAS\` |"
    echo "| 有效期 | \`$VALIDITY\` 天 |"
    echo "| keystore SHA-256 | \`$SHA\` |"
    echo ""
    echo "> **本页包含明文密钥**：复制完立即删除本次运行记录（Actions → 该次运行 → Delete run），并确认仓库是私有的。"
    echo "> 密钥丢失 = 无法再给已安装的版本签名（升级需要换包名或卸载重装），请把 keystore 本身备份到密码管理器。"
  } >> "$GITHUB_STEP_SUMMARY"
else
  echo ""
  echo "ANDROID_KEYSTORE_BASE64=$(cat "$KEYSTORE.b64")"
  echo "ANDROID_KEYSTORE_PASSWORD=$PASSWORD"
  echo "ANDROID_KEY_ALIAS=$ALIAS"
  echo "ANDROID_KEY_PASSWORD=$PASSWORD"
  echo ""
  echo "keystore sha256: $SHA"
fi
