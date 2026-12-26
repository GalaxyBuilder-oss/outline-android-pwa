#!/usr/bin/env bash
# Fase 0 — validasi kesiapan PWA server Outline sebelum wrapping Android.
# Pakai: scripts/cek-pwa.sh https://wiki.contoh.id
# Memeriksa: HTTPS, <link rel="manifest">, isi manifest (standalone, start_url,
# ikon 192/512), service worker, dan status HTTP start_url.
set -u

BASE="${1:?Pakai: $0 <url-server-outline>}"
BASE="${BASE%/}"
UA="Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130 Mobile Safari/537.36"
ok=0 bad=0
lapor() { if [ "$1" = OK ]; then ok=$((ok+1)); echo "  [OK]  $2"; else bad=$((bad+1)); echo "  [FAIL] $2"; fi; }

echo "== Target: $BASE"

# 1. Origin balas halaman (dan HTTPS bila URL-nya https)
code=$(curl -s -o /dev/null -w '%{http_code}' -A "$UA" "$BASE/" || echo 000)
[ "$code" = 200 ] || code=$(curl -s -o /dev/null -w '%{http_code}' -A "$UA" "$BASE/" || echo 000)
[ "$code" = 200 ] && lapor OK "GET / -> 200" || lapor FAIL "GET / -> $code (start_url harus 200)"

# 2. <link rel="manifest">
html=$(curl -s -A "$UA" "$BASE/" || true)
manifest_href=$(printf '%s' "$html" | grep -oE '<link[^>]+rel="manifest"[^>]*>' | grep -oE 'href="[^"]+"' | head -1 | sed 's/href="//; s/"$//')
if [ -n "${manifest_href:-}" ]; then
  lapor OK "<link rel=manifest>: $manifest_href"
  case "$manifest_href" in
    http://*|https://*) manifest_url="$manifest_href" ;;
    /*) manifest_url="$BASE$manifest_href" ;;
    *)  manifest_url="$BASE/$manifest_href" ;;
  esac
else
  lapor FAIL "tidak ditemukan <link rel=\"manifest\"> di halaman /"
  manifest_url=""
fi

# 3. Isi manifest
if [ -n "$manifest_url" ]; then
  mcode=$(curl -s -o /tmp/opencode-outline-manifest.json -w '%{http_code}' -A "$UA" "$manifest_url" || echo 000)
  [ "$mcode" = 200 ] && lapor OK "manifest bisa diambil tanpa login ($mcode)" \
                     || lapor FAIL "manifest -> $mcode di $manifest_url"
  if python3 -c 'import json,sys; d=json.load(open("/tmp/opencode-outline-manifest.json"))' 2>/dev/null; then
    python3 - "$BASE" <<'PY' && lapor OK "manifest: display/name/start_url/ikon lengkap" \
      || lapor FAIL "manifest: kurang display:standalone, start_url, atau ikon 192/512 (detil di atas)"
import json, sys
d = json.load(open("/tmp/opencode-outline-manifest.json"))
base = sys.argv[1]
errs = []
if d.get("display") != "standalone": errs.append(f"display={d.get('display')!r} (harus 'standalone')")
if not (d.get("name") or d.get("short_name")): errs.append("name/short_name kosong")
if not d.get("start_url"): errs.append("start_url kosong")
sizes = " ".join(i.get("sizes","") for i in d.get("icons",[]))
for need in ("192x192", "512x512"):
    # ikon maskable 512x512 juga memenuhi kebutuhan ukuran untuk TWA
    if need not in sizes: errs.append(f"ikon {need} tidak ada")
for e in errs: print("       !", e)
sys.exit(1 if errs else 0)
PY
  else
    lapor FAIL "manifest bukan JSON valid"
  fi
fi

# 4. Service worker (pada build Outline: /static/sw.js, registerSW inline;
#    HTML awal dari server belum tentu memuatnya terbaca — jadi HTTP 200
#    pada file sw.js juga dihitung lolos)
sw_ditemukan=""
for sw in "/static/sw.js" "/sw.js"; do
  sc=$(curl -s -o /dev/null -w '%{http_code}' -A "$UA" "$BASE$sw" || echo 000)
  if [ "$sc" = 200 ]; then [ -z "$sw_ditemukan" ] && sw_ditemukan="$sw"; echo "       · $sw -> 200"; fi
done
if printf '%s' "$html" | grep -qiE 'serviceWorker|registerSW|sw\.js'; then
  lapor OK "registrasi service worker tampak di halaman"
elif [ -n "$sw_ditemukan" ]; then
  lapor OK "file service worker ada di $sw_ditemukan (registrasi inline tidak terbaca dari HTML awal)"
else
  lapor FAIL "service worker tidak ditemukan (cek DevTools > Application)"
fi

# 5. Provider login (auth.config) — penentu alur login di WebView nanti.
#    Endpoint-nya POST /api/auth.config; klien web mengambil cookie csrfToken
#    dari GET / dulu, lalu mengirimnya sebagai header x-csrf-token.
if python3 - "$BASE" <<'PY'
import json, sys, urllib.request, http.cookiejar
base = sys.argv[1]
cj = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
op.addheaders = [("User-Agent", "Mozilla/5.0 (Linux; Android 14) Chrome/130 Mobile")]
try:
    op.open(base + "/", timeout=20).read()
    csrf = next((c.value for c in cj if c.name == "csrfToken"), "")
    if not csrf:
        print("       ! cookie csrfToken tidak ditemukan"); sys.exit(1)
    req = urllib.request.Request(
        base + "/api/auth.config", data=b"{}",
        headers={"Content-Type": "application/json", "x-csrf-token": csrf},
        method="POST")
    data = json.loads(op.open(req, timeout=20).read()).get("data", {})
    providers = data.get("providers") or []
    if not providers:
        print("       ! providers kosong pada auth.config"); sys.exit(1)
    for p in providers:
        print(f"       · provider: id={p.get('id')} name={p.get('name')!r} authUrl={p.get('authUrl')}")
except Exception as e:
    print("       ! auth.config gagal:", e); sys.exit(1)
PY
then
  lapor OK "auth.config terbaca: provider login terdeteksi di atas"
else
  lapor FAIL "auth.config tidak terbaca (provider login tidak diketahui — wajib dicek manual di browser)"
fi

echo "== Hasil: $ok OK, $bad FAIL"
echo "   Catatan: dibuka offline, Outline saat ini belum memuat sidebar/daftar"
echo "   dokumen (known-issue sisi web) — bukan kegagalan script ini."
[ "$bad" = 0 ]
