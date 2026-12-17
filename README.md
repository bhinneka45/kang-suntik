# Kang Suntik

Klien tunnel SSH + payload injection untuk Android - dibikin sebagai
pengganti HTTP Injector yang lebih ringan: tanpa iklan, dan nggak
nyalain wakelock/notifikasi yang nggak perlu.

Ini **bukan** tiruan tampilan HTTP Injector. Fungsinya setara (payload
injection sebelum handshake SSH, kompresi SSH, wakelock, auto-reconnect,
mode VPN penuh atau cuma proxy SOCKS5 lokal), tapi UI dan penamaannya
punya desain sendiri.

## Fitur yang sudah ada

- **Payload injection** - kirim request HTTP custom (`[host]`, `[crlf]`,
  `[split]`, dst) ke "front server" sebelum handshake SSH ke server asli
  dimulai. Lihat `core/PayloadTemplate.kt` dan `core/PayloadSocketFactory.kt`.
- **SSH client murni JVM** (pakai [SSHJ](https://github.com/hierynomus/sshj),
  bukan binary native) dengan opsi matikan kompresi.
- **Proxy SOCKS5 lokal** (`core/Socks5Server.kt`) yang jalan di atas SSH
  `direct-tcpip` channel - bisa dipakai langsung oleh app yang support
  SOCKS5, atau dipakai sebagai backend mode VPN.
- **Mode VPN** (`service/KangSuntikVpnService.kt` + `service/TunRelay.kt`)
  - membungkus semua trafik perangkat lewat `VpnService`, dengan relay
  TCP buatan sendiri (bukan binary tun2socks yang dibundel tanpa bisa
  diaudit) yang meneruskan tiap koneksi TCP ke proxy SOCKS5 di atas.
- **WakeLock** opsional supaya Doze nggak motong koneksi pas layar mati.
- **Auto Reconnect** dengan watchdog sederhana.
- Notifikasi foreground service minimal dengan tombol "Putuskan".

## Yang sengaja belum dibikin (belum dalam scope v0.1)

Supaya bisa cepat dapet versi yang jalan dan bisa diaudit, beberapa hal
dari HTTP Injector **belum** diimplementasikan:

- Fitur root: Data Ping, Auto IP Hunter, Tether/Hotspot sharing, Proxy
  Socket Server. Semua ini butuh akses root level sistem yang beda-beda
  tiap perangkat/ROM, jadi perlu dirancang terpisah.
- V2Ray, SlowDNS, Psiphon - masing-masing butuh integrasi SDK/engine
  tersendiri (v2ray-core, dnstt, psiphon-tunnel-core). Bisa ditambah
  belakangan sebagai modul opsional.
- UDP lewat tunnel: SSH `direct-tcpip` cuma TCP. Di mode VPN, paket UDP
  (termasuk DNS) saat ini diteruskan langsung dari perangkat, nggak lewat
  SSH. Kalau butuh DNS lewat tunnel, salah satu jalan ke depan: resolver
  DoH/DoT yang jalan lewat SOCKS5 di atas.
- Multi-profile tersimpan (saat ini cuma 1 profil aktif, disimpan di
  DataStore).

## Soal keamanan penyimpanan password

Password SSH disimpan di Jetpack DataStore (sandbox per-app, bukan file
yang bisa dibaca app lain tanpa root) - levelnya kurang lebih sama dengan
HTTP Injector. Kalau mau lebih aman, langkah berikutnya yang wajar adalah
pindah ke `EncryptedSharedPreferences`/Android Keystore.

## Cara build

### Lewat GitHub Actions (paling gampang)

Push ke branch `main` (atau jalankan workflow secara manual dari tab
*Actions*) - workflow di `.github/workflows/build.yml` otomatis build APK
debug dan upload sebagai artifact yang bisa didownload dari halaman run.

### Lokal / Android Studio

Butuh JDK 17 dan Android SDK (compileSdk 34). Buka folder ini di Android
Studio lalu Run, atau lewat command line:

```bash
./gradlew :app:assembleDebug
```

APK hasil build ada di `app/build/outputs/apk/debug/`.

> Catatan: `gradle/wrapper/gradle-wrapper.jar` di repo ini di-generate
> dari instalasi Gradle lokal saat development (bukan didownload dari
> `services.gradle.org`, karena lingkungan buildnya nggak punya akses
> keluar ke situ). Kalau Android Studio komplain soal wrapper saat sync
> pertama, jalankan `gradle wrapper --gradle-version 8.7` sekali di
> mesin yang ada akses internet normal, atau biarkan Android Studio
> download Gradle 8.7 sendiri.

## Struktur kode

```
app/src/main/java/com/bhinneka/kangsuntik/
├── core/            # payload templating, SSH client, SOCKS5 server, parsing IP/TCP/UDP
│   └── ip/
├── data/            # model profil + penyimpanan (DataStore)
├── service/         # VpnService, relay TUN↔SOCKS5, boot receiver
└── ui/              # MainActivity (Jetpack Compose)
```

## Status pengujian

Kode ini ditulis di lingkungan tanpa akses Android SDK/emulator untuk
build & jalan langsung, jadi **belum pernah dicompile/dijalankan di
device sungguhan**. Build pertama lewat GitHub Actions (atau Android
Studio kamu) kemungkinan akan menemukan 1-2 typo/ketidakcocokan API yang
perlu diperbaiki - itu wajar untuk kode sebesar ini yang ditulis tanpa
compiler di tangan. Bagian yang paling perlu diverifikasi dulu saat
pertama kali nyoba:

1. `SshTunnelManager.connect()` - urutan API SSHJ (`newDirectConnection`,
   `compressionFactories`) sesuai versi 0.38.0 yang dipakai.
2. `TunRelay`/`TcpSession` - state machine TCP yang disederhanakan
   (asumsi tidak ada packet loss antara kernel dan TUN fd, yang biasanya
   valid untuk jalur lokal ini).
