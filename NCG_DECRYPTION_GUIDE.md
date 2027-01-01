# NCG / AppDrm Decryption

This app can decrypt NCG-protected `.ipk` packages after download using a local CEK cache and, when a CEK is missing, a live Right Object (RO) exchange with the user's own imported TV session.

No device headers, device IDs, MAC addresses, CEKs or serial numbers are bundled with the app. Everything device-specific comes from files the user imports from their own TV.

## Components

Package: `app/src/main/java/com/webos/app/discovery/data/drm/`

| File | Purpose |
|---|---|
| `NcgV2.kt` | NCG v2 payload parser/decryptor (scatter table, AES-128-CTR, CID-derived seed), with streaming support |
| `CekStore.kt` | Persists cached CEKs (`CID -> 32-byte key||iv`) in app SharedPreferences |
| `NcgIpkDecryptor.kt` | Streaming IPK reader/repacker: reads `ar` members with `RandomAccessFile`, streams `data.tar.gz` through `GZIPInputStream`, decrypts NCG entries and writes via temp files |
| `DrmManager.kt` | Coordinates CEK cache, IPK decryption and `/proc/cmdline` device-ID parsing |
| `RoClient.kt` | Pure-Kotlin RO exchange: applicense lookup, DH key exchange, HMAC verification and license XML decryption |

## Flow

1. After an `.ipk` finishes downloading, `SdpRepository.downloadIpk()` runs the streaming decryptor.
2. If the IPK contains NCG files and every required CID exists in the CEK cache, the decrypted package is published as the final installable file in `Download/ContentStore`.
3. If a CID is missing:
   - The app reads `Package` and `Version` from the IPK's `control.tar.gz`.
   - It performs an RO exchange using the imported `device.json` headers and the `ethaddr` device identifier from `/proc/cmdline`.
   - Returned CEKs are cached locally and decryption is retried.
   - If RO fails, the download reports the error.
4. Header-only NCG entries (0-byte payload) require no key.

## Importing TV files

On the TV:

```sh
# SDP device headers
luna-send -n 1 -f luna://com.webos.service.sdx/getHttpHeaderForServiceRequest '{}' > /tmp/device.json

# Kernel command line (contains ethaddr=<device id>)
cat /proc/cmdline > /tmp/cmdline
```

In the app:

1. **Import device.json** — reads `/tmp/device.json`
2. **Import cmdline** — extracts the `ethaddr` value from `/proc/cmdline`

## RO request details

1. Applicense lookup using the current `device.json` headers:
   - older firmware: `/rest/appstore/v6.0/applicense/applicenseurl?app_id=<id>&dev_usb_flag=N`
   - newer fallback: `/apps/10.0.0/applicense/applicenseurl?app_id=<id>&dev_usb_flag=0&version=<v>`
   - session is refreshed once on HTTP 400/401
2. Form-urlencoded RO request (`mode=issuelicense4pre&sid=...`) with:
   - `deviceid = base64(SHA1(cmdline device id bytes))`
   - 128-bit DH parameters (`p`, `g = 5`)
   - AES-CTR request HMAC using the protocol constants
3. POST to the returned `RightObjectURL`, verify the response HMAC, derive the shared key, decrypt the license XML and extract `<cid>` / `<cek>`.
4. Cache the CEK and retry IPK decryption.

Requirements:

- `device.json` must be imported and able to refresh a session
- the matching `/proc/cmdline` must be imported for RO requests

Keep RO requests rare: each new app build may need one request, after which the CEK is cached for offline decryption.
