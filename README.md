# Outline untuk Android (PWA Wrapper)

Rancangan aplikasi Android standalone untuk
[Outline](https://github.com/outline/outline) — knowledge base web (React +
Node.js) yang **belum punya aplikasi mobile native**. Outline sudah berupa
PWA yang bisa di-install dari Chrome; repo ini merancang cara
membungkusnya menjadi app Android ber-icon launcher tanpa browser.

📐 **Dokumen utama: [docs/RANCANGAN.md](docs/RANCANGAN.md)**
(membandingkan PWA saja vs TWA/Bubblewrap vs WebView Kotlin, rekomendasi,
keamanan, pengujian, roadmap.)

## Keputusan yang sudah diambil

- **Server target:** banyak server / URL bebas yang diinput user di dalam app
- **Distribusi:** Play Store publik
- **Jalur:** WebView Kotlin dengan manajer multi-server — TWA/Bubblewrap
  gugur karena satu APK TWA hanya bisa terikat ke satu origin terverifikasi
  (`assetlinks.json` di root domain), tidak bisa untuk URL bebas.
- **Risiko yang dibuktikan di Fase 0:** login Google/OIDC di dalam WebView
  (Google historis menolak embedded WebView), dan kebijakan Play Store
  *minimum functionality* — dimitigasi nilai tambah native (multi-server,
  halaman offline, shortcuts, kunci biometrik). Lihat
  `docs/RANCANGAN.md` §4 & §6.2.

## Langkah pertama (Fase 0)

```bash
scripts/cek-pwa.sh https://wiki.contoh-perusahaan.id
```

Validasi bahwa server Outline target lolos kriteria PWA (manifest, service
worker, ikon, `start_url` HTTP 200, dan provider login dari `auth.config`).
Diuji terhadap cloud Outline (`app.getoutline.com`, kriteria dasar **5/5 OK**)
dan terhadap server pengguna `https://outline.gbuilder.my.id`:

- **6/6 OK** — HTTPS/HSTS + sertifikat wildcard Let's Encrypt berlaku,
  manifest & service worker asli di `/static/`, ikon lengkap.
- **Provider login hanya Passkeys + Email (magic link)** — tidak ada
  Google/OIDC/Slack. Artinya login di WebView perlu penanganan khusus:
  uji passkey (WebAuthn) di perangkat nyata, dan alur tempel magic link
  dari email ke dalam app (link yang diklik akan membuka Chrome, bukan
  WebView). Detil hasil & solusinya di `docs/RANCANGAN.md` §5 dan §6.2.3.

## Status

- [x] Rancangan (`docs/RANCANGAN.md`)
- [x] Keputusan: multi-server + Play Store publik → WebView
- [x] Workflow GitHub Actions: tes compile per commit + rilis dari tag
      (`.github/workflows/`, aktif setelah `android-webview/` ada)
- [x] Fase 0: validasi PWA server milik Anda (`outline.gbuilder.my.id`, 6/6 OK)
- [ ] Gate login WebView: uji passkey + tempel magic link di perangkat nyata
- [x] Fase 1: scaffold shell WebView (`android-webview/`) — multi-server,
      probe `auth.config`, tempel magic link, WebAuthn passkey (Bitwarden/Google)
- [x] Terverifikasi: `testDebugUnitTest` + `lintDebug` (0 error) +
      `assembleDebug` + `bundleRelease`/`assembleRelease` ter-signing
      (keystore uji sekali pakai di luar repo, versi dari `-PAPP_VERSION_*`
      terverifikasi di artefak: `1.2.3`/`1020399`)
- [x] Fase 2A: native read-first (`0.2.0-alpha.1`) — koleksi/pohon/search/reader
      ProseMirror + cache offline via API key `ol_api_` (OAuth menyusul)
- [x] Alpha 2 (`0.2.0-alpha.2`): cek update dari GitHub Releases di layar utama
      (repo harus publik agar bisa dicek tanpa login), gambar in-line di reader,
      gaya native disamakan dengan tema web Outline (`OutlineStyle`)
- [ ] Fase 1P: paket Play Store (signing, listing, kebijakan privasi)

## Build: GitHub Actions saja, tanpa build lokal

| Aksi | Hasil |
| --- | --- |
| Commit biasa (push ke `main` / PR) | Workflow `android-ci.yml` hanya **mengetes apakah app bisa ter-compile** (compile + lint + unit test debug). Artefak debug 7 hari, bukan rilis, tidak di-upload ke mana pun |
| `git tag v1.2.3 && git push origin v1.2.3` | Workflow `android-release.yml` membangun AAB + APK **ter-signing**, melampirkannya ke GitHub Release, dan (bila variable `PLAY_PUBLISH_ENABLED=true`) meng-upload AAB ke track internal Play sebagai draft |

Versi app diambil dari tag: `v1.2.3` → versionName `1.2.3`, versionCode
`1020399`; tag alpha/beta/rc (`v0.1.0-alpha.1` → `0.1.0-alpha.1`/`10001`)
menjadi GitHub Release *prerelease*. Sebelum tag rilis pertama, set sekali secrets signing di
*Settings → Secrets and variables → Actions* (`ANDROID_KEYSTORE_BASE64`,
`ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`)
— detil dan peringatan keystore ada di `docs/RANCANGAN.md` §9.1.
Mesin developer tidak butuh Android SDK sama sekali.
