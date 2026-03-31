# OS-FLASH

## What is CovertMode

Modern smartphones can be silenced and powered off by a thief in seconds, cutting all tracking and communication before the owner can act. CovertMode defeats this attack by intercepting the shutdown call inside the Android OS itself — when the power button is held and "Power off" is tapped, the AOSP patch in `PowerManagerService` silently suppresses the shutdown, dims the screen to zero, mutes all audio streams, and acquires a CPU wake-lock so the device continues tracking in the background. From the thief's perspective the phone is off; in reality it is broadcasting its location every 10–90 seconds over LTE and falling back to SMS when data is unavailable. The device owner watches all of this in real time through an encrypted Node.js backend and a Leaflet-powered web dashboard.

---

## Architecture Diagram

```
┌──────────────────────────────────┐
│  Device (AOSP Patched)           │
│  ┌────────────────────────────┐  │
│  │ PowerManagerService.patch  │  │
│  │  └─ CovertModeManager      │  │
│  │      (AOSP server layer)   │  │
│  └────────────┬───────────────┘  │
│               │ intercepts       │
│               ▼                  │
│  ┌────────────────────────────┐  │
│  │  TrackingService           │  │
│  │  (FusedLocationProvider)   │  │
│  └────────────┬───────────────┘  │
│               │ Location fixes   │
│               ▼                  │
│  ┌────────────────────────────┐  │
│  │  LocationTransmitter       │  │
│  │  (OkHttp + SMS fallback)   │  │
│  └────────────┬───────────────┘  │
└───────────────┼──────────────────┘
                │ HTTPS POST /api/location
                ▼
┌──────────────────────────────────┐
│  Backend  (Node.js / Express)    │
│  ┌──────────────┐                │
│  │  server.js   │                │
│  │  helmet      │                │
│  │  rate-limit  │                │
│  │  JWT auth    │                │
│  └──────┬───────┘                │
│         │ Mongoose               │
│  ┌──────▼───────┐                │
│  │  MongoDB     │                │
│  │  (TTL 30d)   │                │
│  └──────────────┘                │
└──────────────────────────────────┘
                │ GET /api/locations
                ▼
┌──────────────────────────────────┐
│  Dashboard  (Owner Browser)      │
│  index.html + app.js             │
│  Leaflet map, CartoDB tiles      │
│  JWT in-memory only              │
└──────────────────────────────────┘
```

---

## Prerequisites

- [ ] Ubuntu 20.04 (host OS for AOSP build)
- [ ] 200 GB free disk space
- [ ] 16 GB RAM (32 GB recommended for parallel AOSP compilation)
- [ ] Pixel device with unlocked bootloader
- [ ] Android Studio (Flamingo or newer)
- [ ] Node.js 18+ and npm
- [ ] Docker and Docker Compose v2

---

## AOSP Setup

```bash
# 1. Install repo tool
mkdir -p ~/.local/bin
curl https://storage.googleapis.com/git-repo-downloads/repo > ~/.local/bin/repo
chmod a+x ~/.local/bin/repo
export PATH="$HOME/.local/bin:$PATH"

# 2. Initialise the AOSP tree (Android 13 / tag android-13.0.0_r1 shown)
mkdir ~/aosp && cd ~/aosp
repo init -u https://android.googlesource.com/platform/manifest \
          -b android-13.0.0_r1 --depth=1

# 3. Sync sources (this downloads ~80 GB; use -j4 on 16 GB RAM)
repo sync -c -j$(nproc) --no-clone-bundle

# 4. Apply the CovertMode patch
cp /path/to/OS-FLASH/aosp-patches/CovertModeManagerBridge.java \
   frameworks/base/services/core/java/com/android/server/covert/CovertModeManager.java

git -C frameworks/base apply /path/to/OS-FLASH/aosp-patches/PowerManagerService.patch

# 5. Set up the build environment
source build/envsetup.sh
lunch aosp_pixel6-userdebug       # replace with your target device codename

# 6. Build (this takes 1–3 hours on a modern desktop)
make -j$(nproc)

# 7. Flash to device (device must be in fastboot mode)
adb reboot bootloader
fastboot flashall -w
```

---

## App Build

1. Open Android Studio and select **Open an Existing Project**, then choose the `OS-FLASH` repository root.
2. Edit `app/src/main/java/com/covertmode/LocationTransmitter.java` and replace `ENDPOINT_URL` and `SMS_FALLBACK_NUMBER` with your real server URL and recovery phone number.
3. In the same file, confirm the backend URL matches the one you will deploy in the **Backend Deployment** step.
4. Let Gradle sync complete (Android Studio will download dependencies automatically).
5. Build the debug APK:

```bash
./gradlew assembleDebug
```

6. Install on the patched device:

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

7. Grant the following permissions manually if prompted: `ACCESS_FINE_LOCATION`, `SEND_SMS`, `FOREGROUND_SERVICE`.

---

## Backend Deployment

```bash
cd OS-FLASH/backend

# 1. Copy the example environment file and edit it
cp .env.example .env
nano .env
# Set: JWT_SECRET, ADMIN_USERNAME, ADMIN_PASSWORD_HASH, MONGODB_URI (optional)
# Generate a bcrypt hash for your password:
#   node -e "const b=require('bcryptjs'); console.log(b.hashSync('YOUR_PASSWORD',12));"

# 2. Start the backend and MongoDB
docker-compose up -d

# 3. Verify the health endpoint
curl http://localhost:3000/health
# Expected: {"status":"ok","timestamp":1234567890123}
```

The MongoDB container is **not** exposed to the host network — it is only reachable from the backend container via the internal Docker bridge.

---

## Dashboard Setup

1. Open `dashboard/config.js` in a text editor and replace `https://YOUR_SERVER:3000` with the actual URL of your backend:

```js
const SERVER_URL = "https://192.168.1.100:3000";
```

2. Serve the dashboard files over HTTP (a local file:// URL will be blocked by CORS):

```bash
# Using Python's built-in HTTP server
cd OS-FLASH/dashboard
python3 -m http.server 8080
```

3. Open `http://localhost:8080` in your browser and log in with the credentials you configured in `.env`.
4. The map will display the device's last known position with a pulsing blue marker. Click **Load last 50 fixes** to draw the route as a cyan polyline.

---

## Battery Life Table

| Tier     | Battery Level | GPS Interval | BLE Active | Est. Tracking Hours (4000 mAh) |
|----------|--------------|--------------|------------|-------------------------------|
| TIER_1   | > 50%        | 30 seconds   | Yes        | ~18 hours                     |
| TIER_2   | 21–50%       | 90 seconds   | Yes        | ~30 hours                     |
| TIER_3   | 6–20%        | Paused       | Yes        | ~48 hours (BLE only)          |
| CRITICAL | ≤ 5%         | Paused       | No         | ~72 hours (passive only)      |

*Estimates assume LTE data active, screen off, typical Snapdragon 8-series SoC. Actual results vary by device, network conditions, and ambient temperature.*

---

## Security Model

- **Shutdown is intercepted at the OS level** — the `PowerManagerService` patch runs before any user-space process can react, so there is no app or setting the thief can use to abort tracking.
- **The APK is not visible in the app drawer** — `LauncherActivity` can be omitted; the service starts at boot via a `BOOT_COMPLETED` broadcast receiver.
- **AES-256-GCM encryption** — all stored credentials (PIN) and sensitive data are encrypted via the Android Keystore, which is hardware-backed on supported devices. The encryption key never leaves the Keystore.
- **In-memory JWT only** — the dashboard never writes the authentication token to `localStorage` or `sessionStorage`, so it cannot be stolen by an XSS attack that reads Web Storage.
- **MongoDB is network-isolated** — the database port is not exposed to the host; only the Node.js container on the internal Docker bridge can connect.
- **Rate limiting and security headers** — `express-rate-limit` (100 req/15 min/IP) and `helmet` are applied globally to prevent brute-force and common HTTP attacks.
- **Factory-reset detection** — a `ContentObserver` on `Settings.Global.device_provisioned` fires a final synchronous location ping before the device wipes, giving the owner a last-known position even after a reset.

---

## Legal Notice

OS-FLASH is designed exclusively for use by the **legal owner** of the tracked device on hardware they own. Installing this software on a device you do not own, or using it to track a person without their knowledge and consent, is illegal in most jurisdictions and may constitute an offence under the Information Technology Act, 2000 (India), the Computer Fraud and Abuse Act (USA), and equivalent legislation worldwide. The authors of OS-FLASH accept no liability for misuse. By building or deploying this software you confirm that you are the sole legal owner of the target device and that your use complies with all applicable laws in your jurisdiction.
