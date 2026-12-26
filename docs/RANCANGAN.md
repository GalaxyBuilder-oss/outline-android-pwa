# Rancangan: Outline untuk Android sebagai App Standalone

> Status: **Keputusan terkunci; Fase 0 server selesai (6/6 OK), scaffold
> Fase 1C dibuat & terverifikasi compile/lint/test/release-signing, gate
> login perangkat (passkey Bitwarden/Google + magic link) belum.**
> Keputusan (dipilih pemilik proyek): **banyak server / URL bebas**,
> distribusi **Play Store publik**, build **GitHub Actions dari tag**
> (commit biasa hanya tes compile, §9.1). Fase 0 terhadap
> `outline.gbuilder.my.id` lulus, dengan temuan kunci provider login
> Passkeys + Email saja (§5).
> Konsekuensinya jalur yang dipilih adalah **WebView Kotlin dengan pemilih
> server** (§6.2); jalur TWA (§6.1) gugur karena satu APK TWA hanya bisa
> terikat ke satu origin terverifikasi. Dokumen ini tetap menyimpan
> perbandingan opsi (§3) sebagai catatan alasan.

## 1. Konteks (terverifikasi)

| Fakta | Sumber |
| --- | --- |
| Outline belum menyediakan aplikasi mobile native (Android/iOS). Panduan resmi: install PWA dari Chrome via *Add to Homescreen*. | docs.getoutline.com → *Mobile* |
| Outline **sudah** PWA: `vite.config.mts` memakai `vite-plugin-pwa` (Workbox), manifest `display: standalone`, `start_url: "/"`, ikon 192/512 + maskable + monochrome, `registerType: autoUpdate`, `skipWaiting`/`clientsClaim`. Runtime cache: JS chunk `CacheFirst` 30 hari, gambar `files.get` `CacheFirst` 7 hari, unfurl `CacheOnly` 1 jam. | repo `outline/outline`, file `vite.config.mts` |
| Service worker saat ini **tidak** men-cache HTML shell (`navigateFallback: null`) dan store sidebar/daftar dokumen belum di-rehydrate dari IndexedDB — dibuka offline, sidebar & daftar dokumen kosong. Diskusi *offline-first* (#12582) masih terbuka; PR precache HTML shell (#13033) ditutup stale. Editor sendiri sudah menangani edit offline (kolaborasi Yjs/Hocuspocus), sisanya belum. | GitHub Discussions #12582, PR #13033 |
| Login Outline **tidak** memakai username/password internal — selalu dialihkan ke provider OAuth/OIDC eksternal (Google, Slack, OIDC kustom seperti Authelia/Authentik untuk self-hosted). | docs host Outline; praktik self-hosting |
| Self-hosted = Docker (Node port 3000) + PostgreSQL + Redis, HTTPS diterminasi reverse proxy. Desktop app Outline (sejak Jun 2026) sudah mendukung instance self-hosted lewat pemilih instalasi di layar login. | repo & changelog Outline |
| Ada preseden client native komunitas (Inkharbor, Android): OAuth2+PKCE sebagai *public client* via `/oauth/register`, perlu server ≥ 1.11.0 untuk redirect custom-scheme. Itu jalur **native via API**, bukan wrapping — biaya jauh lebih besar. | GitHub Discussion #13941 |

Implikasi: aplikasi "standalone tanpa browser" yang diinginkan pada dasarnya
adalah *shell Android tipis* di depan PWA yang sudah ada. Konten dan fitur
tidak perlu ditulis ulang; masalahnya murni pada cangkang, verifikasi domain,
dan autentikasi.

## 2. Tujuan & non-tujuan

**Tujuan**
- Icon di launcher, dibuka fullscreen tanpa address bar/tab browser ("app", bukan tab Chrome).
- Sesi login persisten antar buka aplikasi.
- Splash screen dari ikon/warna manifest (bukan layar putih kosong).
- Perilaku tombol Back wajar (navigasi mundur di dalam app, keluar hanya dari root).
- Link `https://<domain-outline>/doc/...` dari aplikasi lain membuka app.
- Update konten mengikuti deploy server Outline — tanpa perlu rilis ulang APK/AAB
  setiap Outline diperbarui.
- Bisa didistribusikan sebagai APK sideload untuk tim internal **dan/atau** AAB di Play Store.

**Non-tujuan (v1)**
- Menulis ulang UI/editor secara native.
- Memperbaiki keterbatasan offline di sisi web Outline (itu perlu perubahan di
  repo Outline/fork; wrapper tidak bisa menambalnya sendiri — lihat §8).
- iOS (di luar cakupan; PWA *Add to Homescreen* Safari tetap jadi jalur iOS).

**Kriteria "standalone" terpenuhi bila:** ikon launcher sendiri, tidak ada
UI browser yang terlihat, tidak ada interogasi "buka di browser?", sesi tidak
hilang saat app ditutup, dan lolos kriteria installability PWA (manifest +
service worker + HTTPS + `start_url` balas 200).

## 3. Opsi arsitektur

```mermaid
flowchart LR
    subgraph HP["HP Android"]
        L["Ikon launcher"]
    end
    L --> A{"Jalur wrapping"}
    A -->|"A. PWA saja"| PWA["Chrome: Add to Homescreen<br/>display: standalone"]
    A -->|"B. TWA (Bubblewrap)"| TWA["Android shell → Chrome Custom Tab<br/>terverifikasi Digital Asset Links"]
    A -->|"C. WebView (Kotlin)"| WV["Android shell → WebView<br/>cookie jar sendiri"]
    PWA --> SRV["Server Outline (HTTPS)<br/>React SPA + API + WebSocket kolaborasi"]
    TWA --> SRV
    WV --> SRV
```

### Opsi A — PWA saja (baseline, nol kode)
Sudah didukung resmi. User buka Chrome → *Install app / Add to Homescreen*.
Hasilnya di Android sudah terlihat seperti app standalone (tanpa address bar).
Kekurangan: tidak ada APK/AAB, tidak muncul di Play Store, langkah install
manual per user, nama/ikon mengikuti manifest server. **Wajib jadi baseline
pengujian** — kalau A gagal di server tertentu, B juga akan gagal (B berdiri
di atas A).

### Opsi B — TWA / Trusted Web Activity (Bubblewrap atau PWABuilder)
Android shell resmi dari Chrome/Google. Sama seperti A, tapi dibungkus
APK/AAB ter-signing yang membuka PWA fullscreen memakai mesin & profil Chrome
pengguna (cookie/localStorage berbagi dengan Chrome).

- Syarat: satu origin terverifikasi. App harus membuktikan kepemilikan domain
  lewat file `https://<domain>/.well-known/assetlinks.json` berisi SHA-256
  sertifikat signing APK/AAB (termasuk sidik jari *Play App Signing* bila rilis
  via Play). **Konsekuensi: satu APK = satu domain Outline.**
- Login OAuth/OIDC berjalan natural karena memakai Chrome yang sama; tidak ada
  masalah "embedded webview".
- Splash screen, theme color, dan ikon digenerate dari manifest oleh Bubblewrap.
- Update konten = update server; shell hampir tidak pernah perlu rilis ulang.
- Risiko Play Store paling rendah (pola yang direkomendasikan Google untuk PWA).
- Kekurangan: **tidak bisa**multi-server / URL bebas yang diinput user
  (mirip batasan TWA pada umumnya); verifikasi Asset Links gagal = fallback ke
  Custom Tab ber-toolbar atau crash-loop — harus diuji sebelum rilis.

### Opsi C — WebView (satu Activity Kotlin)
Shell WebView klasik: `WebView` fullscreen memuat URL server Outline.
Cookie jar, cache, dan storage terpisah dari Chrome.

- Fleksibel: URL server bisa dipilih/diubah user di layar onboarding
  (pemilih instance seperti desktop app Outline) → cocok untuk banyak
  instance self-hosted yang berbeda per tim/per user, termasuk domain internal.
- Tidak butuh `assetlinks.json` untuk berfungsi (tetap berguna untuk *App Links*).
- Kontrol penuh: halaman error offline, penanganan Back, file picker upload,
  DownloadManager, pemblokiran cleartext, dsb.
- Kekurangan: (1) login penyedia seperti Google berpotensi ditolak di embedded
  WebView (`disallowed_useragent`) — mitigasi lazimnya arahkan alur login ke
  Custom Tab lalu tangkap hasilnya, tapi itu kompleks dan harus dibuktikan per
  IdP; (2) tidak otomatis mewarisi fitur web mutakhir Chrome (Web Push notifikasi
  delegasi, dsb.) — push harus dirakit sendiri via FCM + jembatan JS;
  (3) keamanan & pembaruan WebView adalah tanggung jawab sendiri
  (lihat hardening §7); (4) risiko kebijakan Play Store "*minimum functionality*"
  bila app terasa hanya membungkus situs — perlu nilai tambah native
  (pemilih server, offline page, shortcut, dsb.).

### Opsi D — Capacitor / Cordova
Jembatan WebView + plugin. Untuk kasus ini tidak memberi nilai tambah di atas
C, dan mewarisi semua masalah WebView C. Tidak direkomendasikan.

### Opsi E — Native via API (bukan wrapping)
Tulis ulang client memakai API Outline (OAuth PKCE, `collections.documents`,
`documents.info`, dst.) seperti Inkharbor. Baca-saja dulu, editor/kolaborasi
belakangan. Usaha minggu–bulan, pemeliharaan ganda. Dicantumkan hanya sebagai
alternatif jangka panjang; di luar cakupan rancangan wrapping ini.

### Perbandingan ringkas

| Kriteria | A. PWA | B. TWA | C. WebView |
| --- | --- | --- | --- |
| Kode baru | — | Minimal (generator) | Kecil–sedang (1 Activity + onboarding) |
| APK/AAB untuk Play Store | ✗ | ✓ (disarankan) | ✓ (risiko minimum-functionality) |
| APK sideload tim | ✗ | ✓ | ✓ |
| Multi-server / URL bebas | ✓ (per domain) | ✗ satu domain | ✓ |
| Login Google/OIDC | ✓ natural | ✓ natural | ⚠ harus diuji / mitigasi Custom Tab |
| Storage/cookie | Chrome | Chrome (berbagi) | Sendiri (terisolasi) |
| Perlu akses root domain (`assetlinks.json`) | Tidak | **Ya** | Tidak |
| Offline | Batas Outline (§8) | Sama dengan A | Sama + bisa tambah halaman offline shell |
| Push notification | Web Push Chrome | Web Push Chrome | FCM rakitan + JS bridge |
| Ukuran APK | — | Kecil | Kecil |
| Update konten | Otomatis | Otomatis | Otomatis |

## 4. Keputusan arsitektur (terkunci)

Dipilih: **banyak server / URL bebas + Play Store publik → jalur C (WebView)**.

- TWA gugur: verifikasi Digital Asset Links mengikat satu APK ke satu domain;
  URL yang diinput user tidak bisa diverifikasi oleh app.
- Konsekuensi yang harus dibuktikan di Fase 0 / gate awal implementasi:
  1. **Login IdP di dalam WebView** — terutama Google yang historis menolak
     embedded WebView (`disallowed_useragent`). Umumnya OIDC generik
     (Authelia/Authentik/Keycloak/dll., pola khas self-hosted) berjalan normal
     karena prosedurnya redirect browser standar. Lihat mitigasi §6.2.3.
  2. **Kebijakan Play Store *minimum functionality*** — WebView polos yang
     hanya membungkus situs berisiko ditolak. Mitigasi: nilai tambah native
     yang nyata (§6.2.9), bukan sekadar `loadUrl`.
- Fase 0 (§5) tetap dilakukan di server nyata milik user (minimal satu
  instance representatif per jenis IdP), karena kegagalan di titik ini
  mengubah kelayakan jalur C itu sendiri, bukan sekadar detail implementasi.

## 5. Rancangan Fase 0 — Validasi PWA di server target (semua jalur)

Sebelum menulis shell apa pun, buktikan server Outline target lolos
installability. Skrip bantu: `scripts/cek-pwa.sh <url-server>`.

1. HTTPS valid (bukan self-signed, bukan HTTP) — syarat mutlak PWA & TWA;
   rantai sertifikat lengkap sampai reverse proxy.
2. Halaman memuat `<link rel="manifest">`; manifest berisi `name/short_name`,
   ikon 192 & 512 (maskable ada), `display: standalone`, `start_url` balas 200.
   Catatan Outline: di build saat ini ikon berada di `/images/icon-*.png` dan
   aset di bawah `/static/` (prefix CDN bila `CDN_URL` diset) — pastikan URL
   di manifest bisa diambil tanpa login. Terverifikasi di cloud Outline:
   manifest di `/static/manifest.webmanifest` dan service worker di
   `/static/sw.js`, keduanya balas 200 tanpa login (skrip Fase 0 lulus 5/5
   terhadap `https://app.getoutline.com`).
3. Service worker terdaftar dan aktif (DevTools → Application), `start_url`
   balas 200 **saat offline setelah kunjungan pertama** dicatat sebagai
   known-issue (§8), bukan blocker Fase 0.
4. Uji login dengan IdP yang benar-benar dipakai tim (Google/OIDC/Slack)
   sampai selesai dan sesi bertahan setelah Chrome ditutup paksa.
5. Uji di Chrome Android asli: menu ⋮ → *Install app* → buka dari launcher →
   tidak ada address bar, Back masuk akal, upload file berfungsi,
   kolaborasi real-time (WebSocket) berfungsi.
6. Lighthouse PWA audit lulus *installable*.

Hasil Fase 0: daftar masalah per server (mis. manifest di balik auth, ikon
404, SW scope salah, login IdP gagal di WebView) yang harus dibenahi di sisi
server/fork — dan khusus untuk login, keputusan provider mana yang didukung
v1 (§6.2.3). Karena targetnya multi-server, Fase 0 diulang per instance/jenis
IdP, bukan sekali untuk semua.

### Hasil Fase 0 — `outline.gbuilder.my.id` (26 Des 2026, **6/6 OK**)

| Pemeriksaan | Hasil |
| --- | --- |
| HTTPS & redirect | HTTP/2 via openresty; `http://` → 301 ke https; HSTS aktif; sertifikat wildcard `*.gbuilder.my.id` (Let's Encrypt, berlaku 21 Des 2026 – 21 Mar 2027) |
| `GET /` | 200, `x-served-by: outline.gbuilder.my.id`, cookie `csrfToken` Secure + SameSite=Lax |
| Manifest | `/static/manifest.webmanifest`, content-type benar `application/manifest+json`, `display: standalone`, ikon 192/512 + maskable 512 terverifikasi balas 200 `image/png` |
| Service worker | `/static/sw.js` 37.642 byte, `text/javascript`, `service-worker-allowed: /` — asli, bukan fallback HTML SPA |
| **Provider login** (`POST /api/auth.config`) | **Hanya dua: `passkeys` (`/auth/passkeys`) dan `email` (`/auth/email`)**. Tidak ada Google/OIDC/Slack/GitHub |
| Storage lampiran | CSP menunjuk `https://fs.gbuilder.my.id` (TLS valid; root menjawab 403 XML — perilaku normal S3/MinIO). App harus memperlakukan origin ini sebagai internal untuk berkas, bukan tautan eksternal |

**Kesimpulan Fase 0 server ini:** kriteria PWA lulus sempurna — tidak ada
yang perlu dibenahi di sisi server untuk kelayakan wrapping. Blokir
berpindah ke sisi klien: **login email memakai magic link**. Link yang
diklik dari aplikasi email akan membuka browser (Chrome/profilnya sendiri),
sehingga cookie sesi mendarat di Chrome — **bukan** di cookie jar WebView
app. Tanpa penanganan khusus, user terjebak loop "sudah login di browser,
di app tetap diminta login". Penanganan ini adalah persyaratan desain
§6.2.1 & §6.2.3, dan passkey adalah kandidat jalur login utama yang harus
dibuktikan di perangkat nyata (dukungan WebAuthn di dalam WebView
bervariasi per versi WebView/produsen).

## 6. Rancangan implementasi per jalur

### 6.1 Jalur B — TWA dengan Bubblewrap

Alur kerja:
1. Pasang tooling: Node ≥ 18, JDK 17+, Android SDK (untuk *build* lokal),
   atau pakai PWABuilder (generate AAB di cloud, tanpa SDK lokal).
   Di mesin ini saat rancangan ditulis: Node v26 & JDK 21 tersedia;
   Android SDK dan Bubblewrap belum terpasang.
2. Generate proyek: `npx @bubblewrap/cli init --manifest=<url manifest server>`.
   Output `twa-manifest.json` menentukan (contoh di `config/`):
   `packageId` (mis. `com.<org>.outline`), `host`, `startUrl`,
   `display: standalone`, `themeColor/backgroundColor` dari manifest Outline
   (`#fff`), ikon dari manifest (192/512/maskable), durasi splash.
   Jangan pakai packageId yang kelak disesalkan — itu identitas permanen di Play.
3. Signing: buat keystore rilis, **jaga baik-baik**; catat SHA-256 fingerprint.
   Bila rilis via Play App Signing, fingerprint yang didaftarkan adalah milik
   sertifikat Play, bukan keystore upload.
4. Terbitkan `/.well-known/assetlinks.json` di root domain Outline (contoh di
   `config/`, tanpa redirect, content-type JSON). Verifikasi dengan
   *Digital Asset Links API* / halaman tester Google, lalu uji di HP:
   app membuka **tanpa** toolbar; jika muncul toolbar Custom Tab berarti
   verifikasi gagal (cek fingerprint, cache verifikasi ± beberapa jam).
5. Build AAB → uji internal track Play / sideload APK debug-signed dulu di
   beberapa HP (termasuk Samsung Internet sebagai browser default — TWA
   fallback ke Custom Tab bila browser tidak mendukung; Chrome ≥ 72 disyaratkan).
6. Penanganan error hasil riset Chrome: kegagalan verifikasi Asset Links,
   request offline non-200, atau navigasi 5xx dianggap crash oleh TWA —
   pastikan `start_url` tidak error dan app tidak loop.
7. Rilis: ikon listing Play Store, screenshot dari HP asli, kebijakan privasi.

### 6.2 Jalur C — WebView Kotlin

Struktur minimal (satu modul app Gradle, bahasa Kotlin):

```
android-webview/
  app/src/main/java/<pkg>/
    MainActivity.kt        // host WebView fullscreen
    ServerPickerActivity.kt// onboarding: input & validasi URL server (simpan di DataStore)
    WebViewSetup.kt        // settings, hardening, file chooser, download, external links
  app/src/main/AndroidManifest.xml
  app/src/main/res/xml/network_security_config.xml
```

Perilaku yang dirancang:
1. **Onboarding server**: input URL `https://wiki.<tim>.…`; normalisasi
   (trim, tambah https bila hilang, buang path), validasi: HTTPS, host balas
   halaman Outline (cek `<link rel=manifest>`/endpoint tidak 5xx), tolak
   cleartext `http://` kecuali flag debug eksplisit. Setelah host valid,
   app mengambil daftar provider login persis seperti klien web:
   `GET /` untuk cookie `csrfToken`, lalu `POST /api/auth.config` dengan
   header `x-csrf-token` — daftar provider (`id`, `name`, `authUrl`)
   disimpan per server dan dipakai untuk menampilkan bantuan login yang
   sesuai (§6.2.3). Gagal membaca provider tidak memblokir server, hanya
   menurunkan bantuan menjadi generik. Menu "Ganti server" mengosongkan
   cookie & storage sebelum pindah origin.
2. **WebView**: `javaScriptEnabled`, `domStorageEnabled`,
   `databaseEnabled` (IndexedDB untuk editor), `allowFileAccess=false`,
   `allowContentAccess=false`, `mixedContentMode=NEVER`, safe browsing aktif,
   user-agent dibiarkan default+versi WebView (mereka-reka UA Chrome penuh
   justru memicu masalah login). Multi-window untuk popup OAuth bila perlu.
3. **Login**: titik risiko #1 — dan *gate* kelayakan jalur C (keputusan
   terkunci §4). Penanganan per jenis provider (provider diketahui dari
   `auth.config`, §6.2.1):
   - **OIDC generik / Slack / GitHub (redirect OAuth)**: login di dalam
     WebView; umumnya lolos karena redirect browser standar. **Google**
     historis menolak embedded WebView (`disallowed_useragent`) — bila
     terbukti gagal, nyatakan eksplisit di app/listing bahwa login Google
     tidak didukung, *sebelum* rilis. Login yang diselesaikan di Custom
     Tab/Chrome **tidak** memindahkan sesi ke WebView (cookie jar berbeda),
     jadi Custom Tab bukan solusi transfer sesi.
   - **Email (magic link)** — kasus server Fase 0 ini: link dari email
     membuka browser, sesi mendarat di Chrome, WebView tetap logged-out.
     Solusi yang dirancang: **lembar tempel magic link** di app. Setelah
     user submit email di WebView, app menampilkan panduan + tombol
     "Tempel link masuk": user menyalin URL lengkap dari aplikasi email,
     menempelkannya di kolom khusus (field bertipe sandi), lalu app memuat URL itu
     di WebView sehingga cookie sesi terpasang di WebView. Validasi ketat:
     skema https, host **persis sama** dengan host server terpilih, path
     `/auth/…`; URL tempelan adalah kredensial sekali jalan — **tidak
     pernah di-log/dikirim analitik**, dibersihkan dari field segera setelah
     dimuat. Deep-link `https://` generik untuk semua host ditolak sebagai
     desain (chooser untuk semua tautan web = pengalaman buruk & berisiko
     kebijakan Play).
   - **Passkeys (WebAuthn), termasuk provider Bitwarden** — kandidat jalur
     utama server Fase 0, dengan mekanisme yang terverifikasi dari source:
     plugin passkeys Outline (`plugins/passkeys/server/auth/passkeys.ts`)
     memverifikasi dengan *expected origin* **tunggal** `https://<host>`
     (dari hostname request) via SimpleWebAuthn, dan komentar di source yang
     sama menegaskan seremoni passkey memang tidak dijalankan di dalam
     client desktop — desktop app membuka system browser. Konsekuensi untuk
     WebView Android ada dua mode (`androidx.webkit` ≥ 1.12 +
     `androidx.credentials`, diaktifkan lewat
     `WebSettingsCompat.setWebAuthenticationSupport` setelah cek
     `WebViewFeature.WEB_AUTHENTICATION`):
     | Mode | Origin seremoni | Nasib di server Outline stock |
     | --- | --- | --- |
     | `WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER` | `https://<host>` | ✅ cocok dengan expected origin server — **dicoba pertama** |
     | `WEB_AUTHENTICATION_SUPPORT_FOR_APP` | `android:apk-key-hash:<base64url SHA-256 cert signing>` | ❌ ditolak expected origin tunggal; butuh `assetlinks.json` per domain **dan** patch server menambahkan origin android ke `expectedOrigin` (hanya masuk akal untuk self-hosted sendiri yang di-fork) |
     App mencoba FOR_BROWSER, membaca mode yang *benar-benar* aktif
     (`getWebAuthenticationSupport`), dan fallback ke FOR_APP; mode aktif
     ditampilkan di dialog bantuan login. **Gate perangkat:** hanya uji
     nyata (Pixel & Samsung) yang membuktikan mode mana yang dihormati
     WebView untuk aplikasi non-browser seperti ini.
     Provider passkey-nya sendiri dipilih user di sistem Android, bukan app:
     pada **Android 14+** Credential Manager meneruskan seremoni ke provider
     pilihan user — Google Password Manager **atau Bitwarden** (Bitwarden:
     Pengaturan > Autofill > Manajemen passkey, lalu tetapkan sebagai
     provider passkey; passkey yang dibuat/dipakai tersimpan di vault
     Bitwarden dan tersinkron ke perangkat lain) — sedangkan **Android < 14
     hanya Google Password Manager** yang tersedia sebagai provider
     passkey sistem, Bitwarden tidak bisa dipilih. Registrasi passkey
     pertama untuk RP `outline.gbuilder.my.id` dapat dilakukan dari Chrome
     (memilih Bitwarden/Google di lembar sistem) maupun dari app bila mode
     aktif mengizinkan.
   - Alternatif sisi-server (keputusan pemilik server, bukan app): menambal
     provider OIDC/Google di instance-nya sendiri mengubah kasus email-only
     ini menjadi redirect OAuth biasa. Ini opsi sah bila uji passkey +
     tempel-link dinilai terlalu merepotkan — dicatat sebagai keputusan
     pasca-Fase 0, bukan prasyarat mulai membangun app.
   Uji wajib per jenis provider yang didukung: login selesai **dan** sesi
   bertahan setelah app dibunuh dari Recents, di minimal dua produsen
   perangkat/WebView berbeda.
4. **Navigasi**: tautan eksternal (di luar origin terpilih) → `ACTION_VIEW`;
   Back → `webView.goBack()` bila bisa, else keluar. Inflate progress tipis
   (loading bar) atau splash sampai halaman pertama selesai. Origin
   penyimpanan berkas yang dideklarasikan server lewat header CSP
   (`object-src`, mis. `fs.gbuilder.my.id` pada server Fase 0) diperlakukan
   sebagai internal untuk navigasi berkas/unduhan, bukan dilempar ke browser.
5. **File**: `WebChromeClient.onShowFileChooser` untuk upload attachment;
   `DownloadListener` → DownloadManager/penyimpanan terkelola app dengan
   nama file dari header `Content-Disposition`. PDF terbuka di viewer sistem.
6. **Error offline**: `onReceivedError` untuk navigasi utama menampilkan
   halaman lokal "Tidak ada koneksi — Ketuk untuk coba lagi" (nilai tambah
   native untuk kebijakan Play). Jangan tampilkan error untuk sub-resource.
7. **Deep link**: intent `VIEW` untuk `https://<host-terpilih>/…` dimuat ke
   WebView yang sama; host lain dibiarkan ke browser.
8. **Push (fase 2)**: service worker WebView tidak menerima Web Push seperti
   Chrome. Bila notifikasi penting: FCM di shell + endpoint server khusus/
   polling, atau terima tanpa push di v1 dan tulis sebagai limitasi.
9. **Nilai tambah native untuk Play Store** (mitigasi *minimum functionality*,
   §4): fitur berikut adalah perilaku app sungguhan, bukan hiasan —
   (a) **manajer multi-server**: simpan beberapa instance, beralih dengan
   cookie/storage terisolasi per origin, hapus instance; ini fungsi yang
   memang tidak dimiliki PWA/browser dan sepadan dengan pemilih instalasi
   di desktop app Outline;
   (b) halaman offline + retry (§6.2.6) dan indikator koneksi;
   (c) *app shortcuts* launcher (tekan lama ikon: Cari / Terakhir dibuka /
   Dokumen baru — URL disesuaikan per hasil uji Fase 0);
   (d) kunci biometrik/PIN opsional untuk isi wiki internal di HP;
   (e) berbagi keluar: tombol bagikan dokumen memakai *share sheet* Android.
   Di listing Play, tulis nilai tambah ini secara eksplisit.

## 7. Keamanan (wajib untuk C, relevan sebagian untuk B)

- Hanya izinkan origin https eksplisit; `networkSecurityConfig` menolak
  cleartext; hormati pinning bila reverse proxy memakainya (uji sertifikat
  internal/VPN kantor & Tailscale secara khusus — keduanya skenario nyata
  self-hosted).
- JS bridge (`addJavascriptInterface`) sedapat mungkin **tidak dipakai**;
  bila terpaksa, hanya aktif untuk origin terpilih dan semua pesan divalidasi.
- Cookie pihak ketiga seperlunya (kebutuhan kolaborasi/embed); backup rules
  mengecualikan cookie/storage sensitif (`android:allowBackup=false` atau
  aturan backup eksplisit).
- Jangan aktifkan debugging WebView di build rilis.
- Keystore & fingerprint dicatat di dokumen privat tim, bukan di repo publik.
- Perbarui komponen WebView/Chrome bergantung pada perangkat; catat minimum:
  TWA butuh Chrome ≥ 72; WebView modern butuh Android ≥ 8 untuk fitur terkini
  (tentukan `minSdk` saat implementasi, saran awal 26).

## 8. Keterbatasan offline (jangan dijanjikan ke user)

Berdasarkan §1: editor tahan edit offline, tetapi app yang dibuka offline
belum memuat sidebar/daftar dokumen, dan aksi seperti rename/pindah dokumen
gagal. Wrapping (B/C) **tidak** menyelesaikan ini. Pilihan tindak lanjut
setelah wrapper jadi:
- Terima & komunikasikan di halaman bantuan app ("butuh koneksi untuk memuat").
- Bila self-hosted dan berani fork klien Outline: terapkan gagasan PR #13033
  (cache HTML shell *NetworkFirst*, kecualikan `/auth`, `/oauth`, `/s/`,
  `/embeds/`) + rehidrasi store ke IndexedDB — pekerjaan di repo Outline,
  bukan di wrapper. Di luar cakupan rancangan ini, dicatat sebagai Fase 3 opsional.

## 9. Rilis & distribusi

| | Sideload APK (tim internal) | Play Store (AAB) |
| --- | --- | --- |
| Signing | Keystore sendiri, fingerprint langsung ke `assetlinks.json` | Play App Signing — daftarkan fingerprint sertifikat Play di `assetlinks.json` |
| Review | Tidak ada | Kebijakan minimum-functionality (C berisiko; B lebih aman), kebijakan privasi & Data Safety wajib |
| Update shell | Distribusi manual | Otomatis; update konten server tetap instan tanpa rilis |

Pemeliharaan: shell hampir statis. Rilis ulang hanya bila (a) ganti domain/
package, (b) naikkan targetSdk tahunan Play, (c) ubah perilaku shell di C.
Versioning shell terpisah dari versi server Outline.

### 9.1 Strategi build: GitHub Actions saja, rilis dari push tag (diputuskan)

Tidak ada build lokal. Mesin developer hanya mengedit kode (`git` saja);
JDK, Android SDK, dan Gradle disediakan runner GitHub. Dua workflow
sudah disiapkan di `.github/workflows/`:

| Pemicu | Workflow | Hasil |
| --- | --- | --- |
| Push ke `main` / pull request (commit biasa) | `android-ci.yml` | **Tes saja**: memastikan app bisa ter-compile — compile + lint + unit test debug, APK debug sebagai artefak 7 hari. Bukan rilis, tidak memakai signing rilis, tidak ter-upload ke mana pun; gunanya menangkap error sebelum tag dibuat |
| Push tag `v*.*.*` | `android-release.yml` | AAB + APK **ter-signing** → artefak workflow + lampiran GitHub Release; bila variable `PLAY_PUBLISH_ENABLED=true`, AAB juga ter-upload ke track *internal* Play sebagai *draft* |

Alur rilis:
```bash
# pastikan CI di main hijau dulu, lalu:
git tag v1.2.3
git push origin v1.2.3
```
Catatan: workflow baru benar-benar berjalan setelah proyek Gradle ada di
`android-webview/` (Fase 1C). Push tag sebelum itu akan gagal di langkah
Gradle — itu gerbang yang memang diharapkan, bukan bug workflow.

**Versi dari tag (satu-satunya sumber kebenaran):**
`versionName` = tag tanpa `v` (`v1.2.3` → `1.2.3`;
`v0.1.0-alpha.1` → `0.1.0-alpha.1`), dan
`versionCode = MAJOR*1000000 + MINOR*10000 + PATCH*100 + STAGE` dengan
STAGE final=99, `alpha.N`=N (1–49), `beta.N`=50+N, `rc.N`=75+N — sehingga
urutan dalam satu triple selalu alpha < beta < rc < final
(`v0.1.0-alpha.1` → `10001`, `v0.1.0` → `10099`, `v1.2.3` → `1020399`).
Tag ber-suffix `-alpha/-beta/-rc` otomatis menjadi GitHub Release
*prerelease*. Workflow meneruskannya sebagai
`-PAPP_VERSION_NAME` / `-PAPP_VERSION_CODE`; kontrak di
`android-webview/app/build.gradle.kts`:
```kotlin
val appVersionName = (project.findProperty("APP_VERSION_NAME") as String?) ?: "0.0.0"
val appVersionCode = ((project.findProperty("APP_VERSION_CODE") as String?) ?: "1").toInt()
```
Signing rilis dibaca dari environment yang diisi workflow dari secrets:
`ANDROID_KEYSTORE_FILE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`,
`ANDROID_KEY_PASSWORD`.

**Secrets & variables yang harus diset sekali** (*Settings → Secrets and
variables → Actions*) sebelum tag rilis pertama:
| Nama | Jenis | Isi |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | secret | Hasil `base64 -w0 outline-release.keystore` (keystore rilis) |
| `ANDROID_KEY_ALIAS` / `ANDROID_KEYSTORE_PASSWORD` / `ANDROID_KEY_PASSWORD` | secret | Alias & password keystore |
| `PLAY_SERVICE_ACCOUNT_JSON` | secret | JSON service account Google Play (hanya bila upload Play diaktifkan) |
| `PLAY_PUBLISH_ENABLED` | variable | `true` untuk mengaktifkan langkah upload Play (`false`/kosong = hanya GitHub Release) |
| `ANDROID_PACKAGE_ID` | variable | packageId app (harus sama dengan `applicationId` di Gradle) |

Keystore digenerate **sekali** dan tidak butuh Android SDK, cukup JDK
(`keytool`): `keytool -genkeypair -v -keystore outline-release.keystore
-alias outline -keyalg RSA -keysize 2048 -validity 10000`. Peringatan keras:
file keystore + password-nya adalah kunci permanen app — simpan salinan
offline terpisah dari repo, jangan pernah commit ke git. Bila hilang,
app yang sudah terpasang di Play **tidak bisa diperbarui** dengan signing
baru. Langkah signing di workflow gagal lebih awal dengan pesan jelas bila
secret belum diset, bukan gagal di tengah build Gradle.

## 10. Rencana pengujian

1. **Fase 0** (§5) di Chrome asli, termasuk install PWA.
2. **Verifikasi Asset Links** (B): tester Google + buka app, pastikan tanpa toolbar.
3. **Matriks perangkat**: minimal 1 HP kelas-bawah Android 8–10, 1 kelas menengah
   Android 14/15, 1 Samsung (One UI/WebView-nya sendiri); browser default selain Chrome.
4. **Fungsional**: login semua IdP yang dipakai, buat/edit dokumen kolaboratif
   dua perangkat, upload gambar/lampiran, unduh PDF, buka link internal dari
   aplikasi lain, Back/exit, rotasi layar, mode gelap sistem, keyboard menutup editor.
   Khusus server email/passkey: uji end-to-end (a) login passkey di WebView
   minimal di Pixel & Samsung — **dengan dua provider**: Google Password
   Manager dan **Bitwarden sebagai provider passkey Android 14+** (catat
   mode WebAuthn aktif dari log/dialog bantuan; bila FOR_BROWSER tidak
   dihormati WebView perangkat, khusus server sendiri uji juga jalur
   FOR_APP + `assetlinks.json` + patch expectedOrigin di fork server),
   (b) alur tempel magic link dari aplikasi email
   sampai sesi terbentuk, (c) URL magic link **tidak** muncul di logcat/
   analytics/crash report, (d) sesi bertahan setelah app dibunuh.
5. **Jaringan**: offline di tengah sesi, jaringan berpindah Wi-Fi↔seluler,
   server down (500) → UI error wajar, bukan crash (penting untuk TWA, §6.1.6).
6. **Regresi server**: setiap major update Outline self-hosted, ulangi Fase 0
   (manifest/SW bisa berubah; cache HTML lama vs bundle baru adalah risiko
   yang sudah tercatat di PR #13033).

## 11. Keputusan

**Sudah diputuskan pemilik proyek:**
1. **Server target**: banyak server / URL bebas (diinput user di app).
2. **Distribusi**: Play Store publik.
3. **Langkah berikutnya**: Fase 0 validasi server milik user.
4. **Build**: tanpa build lokal — GitHub Actions saja. Commit biasa
   (push ke `main`/PR) hanya menjalankan CI penguji compile
   (`android-ci.yml`: compile+lint+unit test debug); build rilis
   ter-signing hanya dari push tag (§9.1).

**Sudah diketahui dari Fase 0 server user** (`outline.gbuilder.my.id`):
provider login hanya `passkeys` + `email` — lihat tabel hasil di §5.
Sisanya masih harus diketahui:
- URL minimal satu instance representatif per jenis provider lain yang ingin
  didukung (Google bila ada yang memakainya, OIDC generik, Slack bila dipakai).
- IdP utama yang wajib didukung v1 (menentukan gate §6.2.3 lolos/gagal
  untuk segmen user tersebut).

**Masih harus diputuskan sebelum rilis Play:**
- Identitas app: nama tampil, packageId (permanen), ikon (ikon Outline
  bawaan atau versi organisasi — perhatikan merek dagang Outline),
  akun Play Console, pemilik & penyimpanan keystore.
- Teks kebijakan privasi & formulir Data Safety (app memuat server pilihan
  user; nyatakan tidak ada data yang dikumpulkan ke server developer).

## 12. Roadmap & estimasi kasar

| Fase | Isi | Estimasi* |
| --- | --- | --- |
| 0 | Validasi PWA + uji login IdP di server target user (per jenis IdP), putuskan dukungan login per provider | 0,5–1 hari setelah URL diberikan |
| 1C | WebView MVP: manajer multi-server, onboarding+validasi URL, hardening, file upload/download, offline page, uji login IdP, nilai tambah native (§6.2.9) | 1–2 minggu |
| 1P | Paket Play Store: signing, listing, kebijakan privasi, Data Safety, rilis tertutup→produksi | 2–5 hari + waktu review Play |
| 2 | Push FCM, shortcut lanjutan, share target masuk, perbaikan UX | 1 minggu+ |
| 2A | Native read-first (§14): reader/search/koleksi native + cache offline (alpha 0.2.0-alpha.1); lanjut OAuth PKCE, gambar, komentar, sync | increment pertama selesai; lanjutan bertahap |
| 3 (opsional) | Fork klien Outline: offline shell + IndexedDB store | di luar wrapper, terpisah |

\* Estimasi untuk satu developer, belum termasuk review Play Store dan
perbaikan di sisi server. Semua build berjalan di GitHub Actions
(runner menyediakan JDK 17 + Android SDK) — tidak ada kebutuhan build
lokal; lihat §9.1.

## 13. Struktur repo yang diusulkan

```
outline-android-pwa/
  README.md                  ringkasan & cara memilih jalur
  docs/RANCANGAN.md          dokumen ini
  .github/workflows/
    android-ci.yml           commit biasa: tes compile saja (bukan rilis)
    android-release.yml      push tag v*.*.*: build rilis ter-signing (§9.1)
  scripts/cek-pwa.sh         Fase 0: cek manifest, SW, ikon, status start_url
  config/                    contoh twa-manifest.json & assetlinks.json (referensi jalur B yang tidak dipilih)
  android-webview/           (Fase 1C, sudah dibuat) shell Kotlin — jalur terpilih;
                             MainActivity, ServersActivity, ServerStore,
                             AuthConfigClient, UrlRules (+ unit test)
```

## 14. Dari wrapper ke integrasi penuh (native/hybrid) — studi kelayakan

Pertanyaan: bisakah semua fitur Outline diintegrasikan sebagai fitur app
sungguhan, bukan lagi wrapper WebView? **Bisa** — tapi itu berarti berpindah
dari "shell WebView" ke *native client* yang berbicara ke API Outline.
Rancangan ini tetap menjadikan wrapper (§6.2) sebagai fondasi dan jalur
fallback; bagian ini menilai tiga tingkat ambisi di atasnya.

### 14.1 Bukti kelayakan

- API Outline adalah RPC lengkap: semua endpoint `POST /api/<metode>`
  (JSON) dengan Bearer token — API key personal `ol_api_…` (bisa dibatasi
  *scope* & masa berlaku, bisa dicabut) atau OAuth2 (scope `read`/`write`,
  per-namespace, atau per-endpoint).
- Dokumen tersimpan sebagai Markdown: `documents.create`/`update` menerima
  `text` Markdown, `collectionId`/`parentDocumentId`, `publish`, dan
  `documents.update` mendukung *optimistic concurrency* lewat `lastRevision`
  (server balas 409 bila revision berubah) — fondasi edit native yang aman.
- Preseden nyata: app native komunitas **Inkharbor** (Android, dikembangkan
  satu orang) membuktikan pola ini jalan di server self-hosted: registrasi
  OAuth PKCE sebagai *public client* via `/oauth/register` (tanpa secret,
  dengan refresh token), `collections.documents` mengembalikan seluruh
  pohon dalam satu request, `documents.info` dengan header `x-api-version: 3`
  memberi JSON ProseMirror yang lebih mudah dirender native daripada
  Markdown, gambar via `attachments.redirect` dengan Bearer token. Rilis
  pertamanya read-only (browse, search, offline untuk starred/recent), lalu
  bertambah komentar dan edit kecil. Syaratnya: redirect custom-scheme untuk
  native client baru didukung server sejak **Outline 1.11.0** (PR #13945);
  server lebih lama menolaknya — API key adalah fallback yang selalu bisa.

### 14.2 Peta fitur × kesulitan

| Kelompok fitur | Jalur API | Kesulitan | Keterangan |
| --- | --- | --- | --- |
| Browse: collections, pohon dokumen, list, search, starred/recent | `collections.list`, `collections.documents`, `documents.search`, dll. | Sedang — terbukti (Inkharbor) | Fondasi semua layar native |
| Baca dokumen (t kaya: tabel, code, embed, math, gambar dari `fs.*`) | `documents.info` (ProseMirror JSON) | Sedang–berat | Renderer Compose harus menutup semua node ProseMirror incl. embed eksternal |
| Tulis non-editor: buat dokumen Markdown, rename/move/archive/trash, checklist | `documents.create/update/move/archive…` | Sedang | Konflik ditangani `lastRevision` (409) |
| Komentar & reaksi, inbox/notifikasi | endpoint comments/notifications (dibuktikan Inkharbor untuk komentar) | Sedang | Inbox native = nilai tambah Play Store yang kuat |
| Upload lampiran | `attachments.create` → upload → `attachments.complete` (pola resmi) | Sedang | |
| Revisi/history & restore, shares/permissions | endpoint revisions/shares ACL | Sedang–berat | Bergantung kelengkapan endpoint per versi server |
| **Editor kaya + kolaborasi real-time** (ProseMirror ↔ Yjs/Hocuspocus, presence/kursor, slash commands, paste HTML, mentions, embed dinamis) | WebSocket kolaborasi web | **Sangat berat** | Komponen termahal; parity bergerak terus mengikuti rilis web. Inilah alasan Inkharbor menundanya paling akhir |
| Admin: users/groups, invitations, API keys, integrasi, import/export tim | endpoint admin bervariasi | Berat, nilai rendah di mobile | Rekomendasi: tetap di web; app mobile adalah client konsumsi+karya ringan |

### 14.3 Tiga jalur

- **A. Hybrid (direkomendasikan).** Satu APK yang sama: layar native untuk
  beranda/pencarian/reader antrean offline/notifikasi + buat dokumen cepat
  (Markdown polos) + *share target* Android, sementara pengeditan kaya tetap
  "**Buka di editor**" membuka `MainActivity` WebView yang sudah ada.
  Masalah yang harus diselesaikan sadar: **sesi ganda** — token native
  (OAuth/API key) terpisah dari cookie sesi WebView, jadi user bisa diminta
  login dua kali dengan cara berbeda. Mitigasi ada di §14.4.
- **B. Native read-first.** Pola Inkharbor: reader penuh + offline,
  komentar, edit kecil; editor kaya menyusul bila pernah. Biaya pemeliharaan
  menengah, risiko parity terkendali.
- **C. Native full-parity (big-bang).** Termasuk editor Yjs real-time.
  Secara teknis bisa, secara ekonomi tidak masuk akal untuk satu developer:
  estimasi beberapa bulan penuh-waktu *dan* pemeliharaan berkelanjutan
  mengejar perubahan editor web tiap rilis. Tidak direkomendasikan.

### 14.4 Autentikasi untuk jalur native (penentu)

| Opsi | Cara | Syarat/risiko |
| --- | --- | --- |
| OAuth2 PKCE *public client* (direkomendasikan) | App mendaftar sendiri via `POST /oauth/register`, user menyetujui di tab browser/Auth Tab (`/oauth/authorize`), kode ditukar menjadi access+refresh token; redirect custom-scheme `my.app:/oauth2redirect` | Server ≥ 1.11.0 untuk custom scheme. Token refresh disimpan terenkripsi (Android Keystore). Bonus: halaman login provider (termasuk passkey di browser, origin https) berjalan dalam konteks browser — pemeriksaan origin server terpenuhi tanpa patch |
| API key personal | User menempel `ol_api_…` dari Settings → API & Apps (scoped + kadaluarsa) | Paling sederhana untuk spike/prototipe; perlakukan sebagai password, simpan terenkripsi, jangan log |
| Pakai ulang cookie WebView + CSRF | Ekstrak cookie sesi dari `CookieManager` WebView lalu panggil API dengan cookie + header `x-csrf-token` | Satu sesi untuk native+editor, tetapi mekanisme internal web yang tidak stabil antar versi — hanya layak sebagai spike terukur, bukan fondasi |

### 14.5 Offline: keunggulan struktural native

Kelemahan offline web Outline (§8) **tidak** menular ke native client seeded
dengan API: cache Room/SQLite lokal untuk pohon + isi dokumen starred/recent,
antrean tulis, dan resolusi konflik memakai `lastRevision` (acara 409 →
tampilkan dialog "dokumen berubah di server"). Ini keunggulan nyata yang
tidak bisa ditiru wrapper.

**Status implementasi (alpha `0.2.0-alpha.1`):** jalur native read-first
sudah dibuat di APK yang sama — `OutlineApiClient` (RPC: `auth.info`,
`collections.list` berhalaman, `collections.documents`,
`documents.search`, `documents.info` v3 ProseMirror), `TokenStore`
(AES-256-GCM Android Keystore), layar `NativeHomeActivity` (koleksi +
pencarian), `NativeTreeActivity` (pohon), `NativeReaderActivity`
(renderer ProseMirror: heading/paragraf/list/checkbox/code/quote/tabel
fallback/gambar via resolusi `attachments.redirect` ber-token + cache
offline per dokumen), tombol **Baca** di `ServersActivity`, dan tombol
"Buka di editor web" kembali ke WebView.
Alpha `0.2.0-alpha.2` menambahkan: (a) **pengecekan update dari GitHub
Releases** di layar utama (`GitHubUpdateClient` memakai daftar releases —
bukan `/releases/latest` yang mengecualikan prerelease — plus
`UpdateVersion` untuk membandingkan tag alpha/beta/rc/final; repo harus
**publik** agar bisa dicek tanpa login, repo private menjawab 404 dan
ditampilkan sebagai pesan jelas, token tidak pernah ditanamkan di app);
(b) **gambar in-line** di reader (resolver mengikuti redirect attachment
dengan Bearer hanya ke origin server, URL storage bertanda tangan dibuka
tanpa token); (c) **gaya visual disamakan dengan tema web resmi**
(`OutlineStyle`: token light/dark dari `shared/styles/theme.ts` —
background putih/almostBlack, teks `#111319`/`#E6E6E6`, divider `#DAE1E9`,
aksen `#0366D6`, tombol netral berborder tipis, titlebar WebView putih).
Belum termasuk: login OAuth PKCE (baru API key `ol_api_`), komentar,
sync Room & starred, dan editor native. Gate berikutnya: uji di perangkat
dengan API key scoped-read di server nyata + perilaku passkey.

### 14.6 Estimasi & urutan yang disarankan

| Langkah | Isi | Estimasi kasar (1 developer) |
| --- | --- | --- |
| Spike read-only | 1 layar: list/search/reader dari 1 server (API key tempel), validasi bentuk respons di versi server nyata user | 3–7 hari |
| Hybrid v1 (jalur A) | Beranda native + reader ProseMirror + inbox + buat dokumen Markdown + share target; editor tetap WebView | 3–6 minggu |
| Native read-first penuh (jalur B) | + offline sync, komentar, lampiran | + 1–3 bulan bertahap |
| Editor kaya real-time (jalur C) | Yjs/ProseMirror native | 3–6 bulan+ dan tidak pernah "selesai" — hanya bila ada kebutuhan bisnis eksplisit |

Kode yang sudah ada dapat dipakai ulang langsung: `ServerStore`,
`AuthConfigClient`, `UrlRules`, dan seluruh `MainActivity` menjadi layar
editor fallback pada jalur A; layar native baru tinggal menambah modul
`data` (API client + Room) dan `ui` di APK yang sama.

## Referensi
- Outline — Mobile (PWA di Android/iOS): docs.getoutline.com/s/guide/doc/mobile-app-Ez4bmY6VDD
- Outline `vite.config.mts` (manifest & Workbox): github.com/outline/outline
- Diskusi offline-first #12582 & PR precache shell #13033; preseden client native #13941: github.com/outline/outline/discussions
- Chrome — Trusted Web Activity & Bubblewrap: developer.chrome.com/docs/android/trusted-web-activity; web.dev/articles/using-a-pwa-in-your-android-app
- Android WebView hardening: developer.android.com/develop/ui/views/layout/webapps/webview
- Outline API (RPC, API key `ol_api_`, OAuth2, `documents.create/update` Markdown): getoutline.com/developers
- Preseden native client Inkharbor (OAuth PKCE, `collections.documents`, ProseMirror JSON): github.com/outline/outline/discussions/13941; custom-scheme redirect PR #13945 (_outline 1.11.0)
