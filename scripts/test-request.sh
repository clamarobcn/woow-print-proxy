#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
# SPDX-License-Identifier: Apache-2.0
# Reproduce la petición que hace Odoo POS al proxy ePOS.
#
# Uso:
#   scripts/test-request.sh [host:puerto] [fixture]
#     host:puerto  por defecto 127.0.0.1:8080 (o $EPOS_PROXY)
#     fixture      receipt (defecto) | cashdrawer | text | ruta a un .xml
#
# Ejemplos:
#   scripts/test-request.sh                       # ticket de Odoo contra el proxy local
#   scripts/test-request.sh 192.168.1.23:8080 cashdrawer
set -euo pipefail

HOST="${1:-${EPOS_PROXY:-127.0.0.1:8080}}"
FIXTURE="${2:-receipt}"
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../testdata/fixtures" && pwd)"

case "$FIXTURE" in
  receipt)    FILE="$DIR/odoo-receipt.xml" ;;
  cashdrawer) FILE="$DIR/odoo-cashdrawer.xml" ;;
  text)       FILE="$DIR/text-receipt.xml" ;;
  *)          FILE="$FIXTURE" ;;
esac

URL="http://${HOST}/cgi-bin/epos/service.cgi?devid=local_printer&timeout=15000"
echo "POST ${URL}"
echo "Body: ${FILE} ($(wc -c < "$FILE") bytes)"

# Cabeceras equivalentes a las de Chrome desde https://<db>.odoo.com
RESPONSE="$(curl -sS --max-time 20 -X POST "$URL" \
  -H "Origin: https://example.odoo.com" \
  -H "Content-Type: text/plain;charset=UTF-8" \
  -w '\nHTTP %{http_code} in %{time_total}s' \
  --data-binary @"$FILE")"
echo "$RESPONSE"

if grep -q 'success="true"' <<<"$RESPONSE"; then
  echo "RESULT: OK"
else
  echo "RESULT: FAILED (ver code= en la respuesta: SchemaError, EX_BADPORT, TooManyRequests)" >&2
  exit 1
fi
