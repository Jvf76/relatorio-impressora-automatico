#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${DOTNET:=dotnet}"
: "${VERSION:=0.3.4}"
: "${WEBVIEW_DIR:?Diretório oficial extraído do WebView2 Fixed x64}"
: "${WEBVIEW_CAB:?CAB oficial correspondente}"
: "${ISCC:?Caminho do compilador Inno Setup}"
: "${WINEPREFIX:?Prefixo Wine do compilador Inno Setup}"
export WINEPREFIX
python3 - "$WEBVIEW_DIR" "$WEBVIEW_CAB" <<'PY'
import hashlib,json,pathlib,sys
proof=json.loads(pathlib.Path('deployment/webview2-provenance.json').read_text())
assert hashlib.sha256(pathlib.Path(sys.argv[2]).read_bytes()).hexdigest()==proof['cabSha256'],'CAB integrity failed'
assert hashlib.sha256((pathlib.Path(sys.argv[1])/'msedgewebview2.exe').read_bytes()).hexdigest()==proof['executableSha256'],'Runtime integrity failed'
PY
rm -rf artifacts/app
"$DOTNET" publish collector/PrinterCollector -c Release -r win-x64 --self-contained true -p:Version="$VERSION" -p:UpdatePublisher="${UPDATE_PUBLISHER_SHA256:-}" -o artifacts/app
mkdir -p artifacts/app/WebView2
cp -a "$WEBVIEW_DIR/." artifacts/app/WebView2/
mkdir -p artifacts/app/legal
cp -a legal/. artifacts/app/legal/
python3 - "$VERSION" <<'BUILDINFO'
import hashlib,json,pathlib,sys,datetime
files=list(pathlib.Path('collector/PrinterCollector').glob('*.cs'))+[pathlib.Path('collector/PrinterCollector/extract.js')]+list(pathlib.Path('collector/PrinterCollector/Assets').glob('*'))
info={'version':sys.argv[1],'builtAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'sources':{str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in files}}
pathlib.Path('artifacts/app/build-info.json').write_text(json.dumps(info,indent=2))
BUILDINFO
wine "$ISCC" "/DVersion=$VERSION" "/DPayload=$(winepath -w "$(pwd)/artifacts/app")" "$(winepath -w "$(pwd)/installer/PrinterCollector.iss")"
sha256sum "artifacts/UaiRelatorios-Setup-$VERSION-Lab.exe" > "artifacts/UaiRelatorios-Setup-$VERSION-Lab.exe.sha256"
