// Versi plugin dipusatkan di sini. Build dijalankan oleh GitHub Actions
// (lihat ../.github/workflows dan ../docs/RANCANGAN.md §9.1) — tidak ada
// build lokal. Versi app dibaca dari property -PAPP_VERSION_NAME /
// -PAPP_VERSION_CODE yang diisi workflow dari tag git (v1.2.3 -> 1.2.3/1020399).
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}
