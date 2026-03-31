# CovertMode — Android Anti-Theft Silent Tracking System

CovertMode is an **owner-only** anti-theft system for Android that intercepts
forced device shutdowns at the OS level and continues silent GPS tracking even
when a thief presses the power button.

> **Legal notice** — CovertMode is intended exclusively for device owners to
> track their own stolen property.  Deploying it on a device you do not own is
> illegal.  See the [Legal Notice](#legal-notice) section.

---

## What problem does CovertMode solve?

The most common anti-theft bypass is to immediately power off a stolen phone.
This terminates conventional tracking apps before they can transmit a location.
CovertMode patches the Android OS so that the shutdown sequence is intercepted
and replaced with a simulated power-off: the screen goes black, audio is muted,
but the CPU stays alive and continues transmitting GPS coordinates to your
backend.

---

## Architecture

```
┌──────────────────────────────────────────────────────────────────────┐
│                        DEVICE (AOSP build)                           │
│                                                                      │
│  ┌─────────────────────────┐   PARTIAL_WAKE_LOCK                    │
│  │  PowerManagerService    │──────────────────────┐                 │
│  │  (patched)              │  intercept shutdown   │                 │
│  └─────────────────────────┘                       ▼                │
│            │                          ┌────────────────────────┐    │
│            │ ACTION_COVERT_ACTIVATED  │   TrackingService      │    │
│            └─────────────────────────▶│   (foreground, hidden) │    │
│                                       │                        │    │
│  ┌──────────────────────┐             │  FusedLocationProvider │    │
│  │  ShutdownThread       │            │  BleBeaconManager      │    │
│  │  (patched)            │            │  LocationTransmitter   │    │
│  └──────────────────────┘             │  BatteryAdaptiveCtrl   │    │
│                                       └────────────┬───────────┘    │
│                                                    │ HTTPS / SMS    │
└────────────────────────────────────────────────────┼───────────────┘
                                                     │
                                    ┌────────────────▼───────────────┐
                                    │   Backend (Node.js + MongoDB)   │
                                    │   POST /api/location            │
                                    │   GET  /api/latest/:deviceId    │
                                    │   GET  /api/locations/:deviceId │
                                    └────────────────┬───────────────┘
                                                     │
                                    ┌────────────────▼───────────────┐
                                    │   Dashboard (Leaflet.js)        │
                                    │   Dark-theme map + status card  │
                                    │   Alert button → alarm on phone │
                                    └────────────────────────────────┘
```

---

## Prerequisites

| Requirement | Details |
|---|---|
| Build machine | Ubuntu 20.04 LTS (22.04 also works) |
| Disk space | ≥ 200 GB free |
| RAM | 16 GB minimum, 32 GB recommended |
| Target device | Pixel 6 with **unlocked bootloader** |
| ADB / fastboot | Installed and on PATH |
| Node.js | v18+ |
| Docker | Engine 24+ with Compose V2 |
| Android Studio | Hedgehog (2023.1.1) or newer |

---

## Section A — AOSP Setup

### 1. Install the `repo` tool

```bash
mkdir -p ~/bin
curl https://storage.googleapis.com/git-repo-downloads/repo > ~/bin/repo
chmod a+x ~/bin/repo
echo 'export PATH="$HOME/bin:$PATH"' >> ~/.bashrc && source ~/.bashrc
```

### 2. Initialise and sync android-14.0.0_r1

```bash
mkdir -p ~/aosp && cd ~/aosp
repo init -u https://android.googlesource.com/platform/manifest \
           -b android-14.0.0_r1 --depth=1
repo sync -c -j$(nproc) --no-tags --no-clone-bundle
```

### 3. Apply CovertMode patches

```bash
PATCH_DIR="<path-to-this-repo>/CovertMode/aosp-patches"
cd ~/aosp/frameworks/base
git apply "$PATCH_DIR/PowerManagerService.patch"
git apply "$PATCH_DIR/ShutdownThread.patch"
```

### 4. Build

```bash
cd ~/aosp
source build/envsetup.sh
lunch aosp_pixel6-userdebug
make -j$(nproc)
```

### 5. Flash

```bash
adb reboot bootloader
cd ~/aosp/out/target/product/oriole
fastboot flashall -w
```

---

## Section B — Android App Build

1. Open `CovertMode/` in Android Studio.
2. In `app/build.gradle`, update the `buildConfigField` values:

```groovy
buildConfigField "String", "SERVER_URL",    "\"https://your-server.example.com\""
buildConfigField "String", "OWNER_PHONE",   "\"+1XXXXXXXXXX\""
buildConfigField "String", "DASHBOARD_URL", "\"https://your-server.example.com/dashboard\""
```

3. Create a release keystore and configure signing in `app/build.gradle`.
4. Build: **Build → Generate Signed Bundle / APK**.
5. Install: `adb install app/release/app-release.apk`

---

## Section C — Backend Deployment

```bash
cd CovertMode

# Generate a self-signed cert for development (use Let's Encrypt in production):
mkdir certs
openssl req -x509 -newkey rsa:4096 -keyout certs/key.pem \
  -out certs/cert.pem -days 365 -nodes -subj '/CN=localhost'

# Set a strong JWT secret:
export JWT_SECRET=$(openssl rand -hex 32)

# Edit docker-compose.yml to set JWT_SECRET, then:
docker compose up -d
```

The backend will be available at `https://localhost:3000`.

---

## Section D — Dashboard Deployment

Serve `CovertMode/dashboard/` with nginx:

```nginx
server {
    listen 443 ssl;
    server_name your-server.example.com;

    ssl_certificate     /path/to/cert.pem;
    ssl_certificate_key /path/to/key.pem;

    root /var/www/covertmode-dashboard;
    index index.html;

    location / {
        try_files $uri $uri/ /index.html;
    }
}
```

---

## Battery Life Table

| Tier | Battery range | GPS interval | Ping interval | BLE | Est. drain/hr |
|------|--------------|-------------|--------------|-----|--------------|
| Tier 1 | > 50 % | 30 s | 2 min | ✅ | ~4 % |
| Tier 2 | 20–50 % | 90 s | 5 min | ✅ | ~1.5 % |
| Tier 3 | 5–20 % | suspended | — | ✅ | ~0.6 % |
| Critical | < 5 % | one final snap | — | ❌ | → shutdown |

---

## Security Model

| Threat | Mitigation |
|---|---|
| Thief powers off device | AOSP patch intercepts `lowLevelShutdown()` |
| Thief disables app | Settings Activity requires biometric / PIN |
| Thief disables location permission | `ACCESS_BACKGROUND_LOCATION` + foreground service keeps it active |
| Device reboots | `BootReceiver` restarts `TrackingService` on `BOOT_COMPLETED` |
| Factory reset | Final GPS ping transmitted before reset completes |
| Network blocked | SMS fallback to owner's phone |
| Data interception | AES-256-GCM encryption via Android Keystore |
| Dashboard token theft | JWT stored in JS memory only, not localStorage |

---

## Legal Notice

CovertMode is designed exclusively for **device owners** to track their own
property in the event of theft.

- **India**: Use is compliant with the Information Technology Act, 2000 when the
  device owner is the sole beneficiary of tracking data.
- **General**: Tracking a device you do not own is illegal in most jurisdictions.
  The authors accept no liability for misuse.
- This software does not collect, share, or sell any data.  All location data
  is stored on the owner's own backend server.
