# Security — Anti-Theft Emergency Activation System

A transparent, owner-authorized native Android anti-theft recovery application built with **Kotlin**, **Jetpack Compose (Material 3)**, **Hilt**, **Coroutines/Flow**, **WorkManager**, **Google Play Services Location**, and **Firebase (Spark Plan: Auth, Firestore, FCM)**.

---

## Architecture & Key Features

- **SMS Remote Command Engine (`SmsCommandReceiver` + `CommandDispatcher`)**
  - Case-insensitive triggers:
    - `STOLEN <PIN>` → Starts `EmergencyService` (foreground `location` service), full-screen lock activity, max-volume alarm siren, SOS flashlight strobe, and continuous GPS tracking.
    - `STOP <PIN>` → Stops siren/strobe/tracking, restores `PROTECTED` status, and replies via SMS.
    - `LOCATE <PIN>` → Runs `LocateWorker` to capture one GPS/network fix and reply via SMS with a Google Maps link (no siren or strobe).
  - **Local-Only Salted SHA-256 PIN Vault (`PinManager`)**: Stored in AES-256-GCM `EncryptedSharedPreferences`. Never transmitted or stored in Firestore.
  - **Brute-Force Protection**: 5 consecutive wrong PIN attempts trigger a 10-minute lockout and log `PIN_FAILED` / `PIN_LOCKOUT` events to Firestore.
- **Emergency Deterrence & Telemetry (`EmergencyService` + `EmergencyFallbackWorker`)**
  - **Connectivity & Offline Fallback**: Monitors network state, retries Wi-Fi where OS-permitted every 30s, queues Firestore writes offline automatically, and sends GPS coordinates via `SmsManager` when offline.
  - **SOS Flashlight (`TorchController`)**: Strobes `... --- ...` via `CameraManager.setTorchMode` with graceful fallback if no flash hardware exists.
  - **Battery-Aware GPS (`LocationTracker`)**: Streams high-accuracy fixes every 10s (or configured interval), slowing to 60s when battery drops below 15%, with `LocationManager.NETWORK_PROVIDER` fallback.
  - **Bypass-Silent Siren (`SirenController`)**: Synthesizes a piercing dual-tone alarm on `AudioAttributes.USAGE_ALARM` and continuously locks `STREAM_ALARM` to maximum volume.
  - **Over-Lock-Screen PIN Lock (`EmergencyLockActivity`)**: Uses `setShowWhenLocked(true)`, `setTurnScreenOn(true)`, `FLAG_KEEP_SCREEN_ON`, and a numeric PIN keypad.
- **Anti-Abuse & Ethics**
  - Launcher icon is always visible (no covert/hidden mode).
  - Displays a persistent `"Protection active"` foreground notification (`ProtectionService`).
  - Includes an in-app **Privacy & Anti-Abuse Policy** screen and full **Delete Account** data wipe.

---

## Build & Firebase Setup Steps

1. **Firebase Console (Spark Free Plan — No Cloud Functions or Storage required)**:
   - Open Firebase project `security-450e0` (`app/google-services.json` is already configured).
   - Enable **Authentication → Sign-in method → Email/Password**.
   - Create **Cloud Firestore** database and deploy `/firestore.rules`:
     ```bash
     firebase deploy --only firestore:rules
     ```
2. **Build & Run**:
   ```bash
   gradle :app:assembleDebug
   ```
3. **Run Unit & Robolectric Tests**:
   ```bash
   gradle :app:testDebugUnitTest
   ```

---

## Android 13 / 14 / 15 & OEM Battery Considerations

- **Android 13–15 Sideloaded APKs**: Enable *App Info → ⋮ → Allow restricted settings* if `RECEIVE_SMS` / `SEND_SMS` are restricted.
- **Android 12–15 Background FGS Limits**: `CommandDispatcher` wraps `startForegroundService()` and automatically falls back to expedited `EmergencyFallbackWorker` (`WorkManager`) if background launch is blocked.
- **Xiaomi (MIUI/HyperOS), Samsung (One UI), Oppo (ColorOS)**: Grant *Battery → Unrestricted*, *Autostart*, and *Display over other apps* using the in-app **OEM Battery Guide**.

---

## SMS Simulation & QA Test Checklist

1. **Onboarding & Permissions**:
   - Swipe through the 3 onboarding slides.
   - Grant SMS, Fine Location, Background Location (`Allow all the time`), Notifications, Camera, Battery Exemption, Display Over Apps, and DND Access until the checklist turns green.
2. **Auth & Setup**:
   - Create/sign in with Email & Password.
   - Set a 4–8 digit PIN (e.g., `1234`), owner phone number, trusted sender `5551234`, and custom lock message.
   - Verify `"Protection active"` persistent notification appears and `devices/{deviceId}` is created in Firestore.
3. **Simulate `LOCATE` via Emulator Console**:
   ```bash
   adb emu sms send 5551234 "LOCATE 1234"
   ```
   - Verify an SMS reply containing a `https://maps.google.com/?q=...` link is sent, a location doc is written to `devices/{deviceId}/locations`, and NO siren/strobe starts.
4. **Simulate `STOLEN` via Emulator Console**:
   ```bash
   adb emu sms send 5551234 "STOLEN 1234"
   ```
   - Verify:
     - Confirmation SMS `"Security activated. Tracking started."` is sent.
     - `EmergencyLockActivity` launches over the lock screen showing the red stolen warning and custom owner message.
     - Alarm siren plays at max `STREAM_ALARM` volume (lowering volume immediately snaps back to max).
     - Flashlight strobes SOS (`... --- ...`) on hardware devices.
     - `devices/{deviceId}.status == "EMERGENCY"` and GPS fixes stream to `devices/{deviceId}/locations`.
5. **PIN Lockout Test**:
   - Enter wrong PIN 5 times on the Emergency keypad or via SMS (`"STOP 9999"`).
   - Verify 10-minute lockout activates and `PIN_FAILED` / `PIN_LOCKOUT` events are logged in Firestore.
6. **Simulate `STOP` / Disarm**:
   ```bash
   adb emu sms send 5551234 "stop 1234"
   ```
   - Verify siren, strobe, and tracking stop, `devices/{deviceId}.status` returns to `"PROTECTED"`, and `EmergencyLockActivity` closes.
7. **Reboot Survival**:
   - Trigger `"STOLEN 1234"`, reboot emulator (`adb reboot`), and confirm `BootCompletedReceiver` restores emergency mode automatically after boot.
8. **Delete Account**:
   - Tap *Settings → Delete Account & Wipe All Cloud Data* and confirm `users/{uid}`, `devices/{deviceId}`, `locations`, and `events` are deleted from Firestore.
