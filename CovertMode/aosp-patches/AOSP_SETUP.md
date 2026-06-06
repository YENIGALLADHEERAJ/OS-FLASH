# AOSP Setup Guide for CovertMode Patches

This guide explains how to checkout, patch, build, and flash an AOSP build with
CovertMode shutdown-interception support on a Pixel 6 device.

---

## Prerequisites

- Ubuntu 20.04 LTS (22.04 also works)
- At least 200 GB of free disk space
- 16 GB RAM recommended (32 GB preferred)
- A Pixel 6 device with an **unlocked bootloader**
- `fastboot` and `adb` installed and on PATH
- Python 3 and Git installed

---

## Section A – Fetch the AOSP Source

### 1. Install the `repo` tool

```bash
mkdir -p ~/bin
curl https://storage.googleapis.com/git-repo-downloads/repo > ~/bin/repo
chmod a+x ~/bin/repo
echo 'export PATH="$HOME/bin:$PATH"' >> ~/.bashrc
source ~/.bashrc
```

### 2. Initialise the repo with android-14.0.0_r1

```bash
mkdir -p ~/aosp && cd ~/aosp
repo init -u https://android.googlesource.com/platform/manifest \
           -b android-14.0.0_r1 \
           --depth=1
```

### 3. Sync the source tree (this downloads ~80 GB)

```bash
repo sync -c -j$(nproc) --no-tags --no-clone-bundle
```

---

## Section B – Apply the CovertMode Patches

The patches live in the `aosp-patches/` directory of this repository.
Copy them into a working location and apply with `git apply`.

```bash
# From the root of THIS repository
PATCH_DIR="$(pwd)/CovertMode/aosp-patches"
AOSP_ROOT=~/aosp

# Patch 1 – PowerManagerService
cd "$AOSP_ROOT/frameworks/base"
git apply "$PATCH_DIR/PowerManagerService.patch"

# Patch 2 – ShutdownThread
cd "$AOSP_ROOT/frameworks/base"
git apply "$PATCH_DIR/ShutdownThread.patch"
```

If `git apply` fails with a conflict, try:

```bash
git apply --3way "$PATCH_DIR/PowerManagerService.patch"
git apply --3way "$PATCH_DIR/ShutdownThread.patch"
```

---

## Section C – Build AOSP for Pixel 6

```bash
cd ~/aosp
source build/envsetup.sh
lunch aosp_pixel6-userdebug
make -j$(nproc)
```

A full build takes 2–4 hours on an 8-core machine.
Build artefacts are placed in `out/target/product/oriole/`.

---

## Section D – Flash to Device

Ensure the Pixel 6 is in fastboot mode (`adb reboot bootloader`).

```bash
cd ~/aosp/out/target/product/oriole
fastboot flashall -w
```

The `-w` flag wipes user data. Omit it if you want to preserve data during
re-flash after a build update.

---

## Section E – Verify the Patch Is Active

After flashing and booting:

```bash
adb shell getprop ro.build.version.release   # should be 14
adb logcat -s CovertModeManager               # watch for interception logs
```

Trigger a software shutdown from the Settings app while Covert Mode is enabled
in the CovertMode app. The screen should go black within ~500 ms but `adb` will
remain connected, confirming that the shutdown was intercepted.

```bash
# Confirm the device is still alive 10 s after simulated power-off:
sleep 10 && adb shell date
```

---

## Notes

- These patches target `android-14.0.0_r1` exactly.  Applying them to other
  branches may require manual conflict resolution.
- The `CovertModeManager` class referred to in the patches lives in the
  companion Android app (`app/src/main/java/com/covertmode/CovertModeManager.java`).
  For the AOSP build the class must be copied (or symlinked) into
  `frameworks/base/services/core/java/com/android/server/covert/` and added to
  the relevant `Android.bp` module before building.
