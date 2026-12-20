# TextWipe

Author: Jonathan Jackson  
Version: 1.0.2 / versionCode 104  
Package: uk.jj.textwipe  
Native Kotlin, Jetpack Compose and Material 3  
Android 10+ (minSdk 29), compile/targetSdk 36

An offline, visible owner-controlled SMS recovery app. No INTERNET permission,
servers, analytics, hidden launcher icon or account service. SMS still needs
an active SIM and signal; messaging apps need their own connectivity.

## 1.0.2

Fixes a Chosen folders crash, makes the status-bar icons follow the app theme,
stops needless once-a-second screen refreshes and keeps the session open when
returning from a permission screen TextWipe opened (two minutes at most). Adds
Settings › Check for updates and Settings › More apps; both open web pages in
the phone's browser, so TextWipe still has no INTERNET permission.

## 1.0.1 crash repair

Permission readiness now checks that Device Admin is active before querying its
reset policy, and handles admin revocation during that query. An unavailable
shared-storage volume also reports not ready instead of throwing into the UI.
Updating from 1.0.0 preserves the PIN, folders, encrypted history and command
settings. No new permission is granted or destructive feature armed by this fix.

## Upgrade safely

Install the signed release over Stage 1 or Stage 2 using Android's Update action.
The original signer, settings envelope, PIN hash and existing Keystore aliases
are preserved. New features never arm themselves: the first final-release launch
pauses input, enables test mode, disables notification input and reset consent,
and cancels any older pending command. The PIN, biometric preference, trusted
contact, chosen folders, theme and encrypted history remain. Finish/cancel active
work before updating. An interrupted overwrite cannot be undone by an update.

## Commands

Send exactly a command, a space and the owner-chosen 4–12 digit PIN. Matching is
case-insensitive. No sender allowlist is used: any sender with the correct PIN
can control the phone while live input is enabled. Keep the PIN private.

| Command | Live behaviour |
| --- | --- |
| LOCK | Device Admin lockNow, then available GPS and SMS confirmation |
| RING | Bundled alarm at maximum alarm volume, up to five minutes from the request; PIN stop and prior-volume restoration |
| LOCATE | Offline satellite GPS request, up to 30 seconds; SMS with the real map link or an honest unavailable result |
| WIPE | Freeze chosen-folder manifest, full 15-second alarm, overwrite unchanged regular files once, flush/delete, encrypted outcome and available GPS/SMS reply |
| RESET | Separately armed, supported full-device reset, full 15-second alarm, usable GPS and a radio-acknowledged location SMS before an at-most-once Android reset request |

Test mode and in-app Preview buttons perform read-only previews. They do not
ring, change volume, request GPS, transmit SMS, lock, overwrite/delete or reset.
Wrong remote PINs still exercise the separate one-hour lockout, but trusted-contact
alerts are logged as would-send while test mode is on.

## Setup

1. Set a long, non-obvious PIN and optionally enrol strong biometric access.
2. Add a trusted SMS contact in Settings. This number is not a command allowlist.
3. Grant Receive SMS. Optional notification input requires both Android notification
   access and the app toggle, which starts off. Supported apps: WhatsApp/Business,
   Google Messages, Samsung Messages and the default SMS app, when they expose a
   recent incoming MessagingStyle message. Hidden, historic, outgoing and summary
   notifications are ignored.
4. Review each access explanation. Live commands require visible notifications and
   Alarms & reminders. Commands add their own admin, location, sound or storage checks.
5. For replies choose an active default SMS SIM, grant Send SMS, precise/background
   location and enable the phone's Location switch. SMS charges may apply.
6. Select folders explicitly. Nothing is preselected. Folder changes pause input
   and turn test mode on. Only then consider granting broad shared-storage access.
7. Test from a second phone with test mode on. Inspect History and previews.
8. Grant battery exemption and manually add TextWipe to Samsung Never sleeping apps.
   Depending on One UI, use Settings → Battery → Background usage limits, or Battery
   and device care. In app info → Battery choose Unrestricted where available.
9. Enable live input with the PIN. Before a real WIPE use only disposable dummy files.
10. RESET stays separately disabled until supported management, storage, location and
    SMS checks pass and the owner approves permanent erasure with the PIN.

## Reset capability and limits

On Android 14–16 this target-36 app uses wipeDevice only as Device Owner with an
active wipe-data administrator policy. Ordinary Device Admin alone is insufficient.
On Android 10–13 the supported legacy route requires the system/primary user and
an active wipe-capable administrator. A managed/secondary profile never silently
falls back to deleting only that profile. Unsupported configurations are blocked.

Device Owner normally needs initial managed-device provisioning. A normal APK
install cannot silently enrol an existing personal phone. The private handover
includes the explicit ADB setup command for a suitable fresh test device. The app
never executes provisioning commands itself, wipes a phone to obtain this role,
or bypasses Google Factory Reset Protection. Android settings can remove ordinary
Device Admin independently of the TextWipe PIN; in-app removal requires the PIN.
A Device Owner may require managed-device release/reset to relinquish ownership.

RESET asks Android for WIPE_EXTERNAL_STORAGE, covering supported adopted storage.
It does not request WIPE_RESET_PROTECTION_DATA, WIPE_SILENTLY or eSIM erasure.
A removable, non-primary public/non-emulated storage volume blocks RESET, because
Android cannot guarantee its portable-card erasure. Separately erase/remove a
portable card. Adopted-storage erasure still needs OEM/device acceptance testing.

RESET requires an explicit sender phone number, a usable satellite fix and radio
acknowledgement of every pre-reset SMS part. Missing GPS, SIM/permission or a failed/
timed-out acknowledgement blocks the reset. Radio acknowledgement is not proof of
recipient delivery. After the warning, GPS can take another 30 seconds and SMS
acknowledgement another 20 seconds; the PIN can cancel until Android commitment.
The reset commitment is saved before calling Android so a crash cannot replay an
ambiguous reset. A crash at that boundary can prevent a reset; it cannot retry it.
The previously synced Google account may be required after reset.

## Sound and location

Alarm-stream usage works in ordinary silent ringer mode. Do Not Disturb must allow
alarms; Android 15+ does not let this app turn off global DND. The app blocks an
alarm-dependent command if it cannot establish that alarms are allowed. Full-screen
warnings depend on special access, channel importance and Android behaviour;
Android may show heads-up instead while the phone is in use. Home does not cancel.

RING has a monotonic per-session deadline capped at five minutes. A resumed ring
uses the remaining wall-clock request window, never a longer session. Prior alarm
volume is restored unless the owner changed it manually. Sound control, interruptions,
Bluetooth routing, calls, OEM behaviour and process death require phone tests.

Only GPS_PROVIDER is queried: no network-location provider, geocoder, cloud API or
internet request. A new fix is preferred. A cached GPS fix is accepted only if no
more than two minutes old, finite, within coordinate bounds, accuracy at most 2 km
and not marked mock. Reply text discloses accuracy and current age. No fix is invented.
LOCK/RING/WIPE still perform their core action if optional GPS is unavailable;
RESET is stricter. A messaging display name is never guessed to be a phone number.
Only an explicit tel: person URI permits a notification-trigger SMS destination.

## Wipe boundaries

Presets cover present DCIM/Pictures, Download, Documents and WhatsApp Media folders;
other shared folders use the in-app browser, including Downloads. Maximum 24 roots,
50,000 regular files and a 16 MiB encrypted manifest. Split larger collections.
Storage roots, private app data and protected Android folders are rejected.
Android/media package subfolders are supported. Directory containers remain.

The manifest freezes file identity, path, size and modification time. Execution
requires secure directory streams, component-wise no-follow traversal, single-link
regular files and a durable flush. Changed/new files, symlinks, hard links and
unsupported items are retained/reported. Each eligible file is overwritten once
with zeros, flushed, and deleted through its anchored parent handle. Cancellation
stops remaining work; a partially overwritten file may remain. Counts describe the
current pass, not proof that an interrupted previous pass changed nothing.

All Android file erasers face flash wear-levelling/filesystem limits. Overwriting
once is best effort, not forensic proof. Gallery/private caches, backups and cloud
copies are outside the chosen shared-storage scope.

## Interruptions and boot

Encrypted pending state/manifests survive process death and restart. Every resumed
WIPE/RESET starts another full 15-second warning; it never silently spends the
warning period while powered off. Credential-encrypted data and shared storage
normally require first phone unlock after reboot. An encrypted device-protected
boolean can show a generic pre-unlock reminder; it contains no PIN, phone number,
command body or path and cannot execute anything. Actual work waits for first
unlock, then schedules the pending owner exact alarm. Before-unlock execution is
not claimed. Android can delay/block alarms or foreground starts; Force stop stops
receivers until reopening. No app can run while the phone is powered off.

## Security and source

PIN hashing uses salted PBKDF2-HMAC-SHA256 with 210,000 iterations. Android Keystore
AES-GCM protects settings, history, pending metadata, manifests and the minimal boot
marker using separate keys. Atomic authenticated files fail closed on corruption.
Delivery fingerprints use a non-exportable HMAC-SHA256 key, not a guessable PIN hash.
No raw message bodies or PINs are saved or passed in intents. History may contain
sender numbers, action results and GPS links, up to 300 entries / 2 MiB.

Three distinct wrong remote deliveries lock input for one hour and attempt one
trusted-contact alert on entering the lockout. Duplicate deliveries are bounded
and coalesced, including SMS/notification copies. Local app-unlock limiting is
separate. The correct cancellation PIN is never blocked by those rate limits.
Device wall-clock changes can affect remote/local lockout duration.

The app locks when backgrounded; sensitive control changes require a fresh PIN.
Screenshots are protected. Backup/device transfer is disabled. The receiver,
notification listener, private services and callbacks use appropriate Android
permission/export boundaries. No persistent idle service runs.

See PRIVACY.md, DEVICE_CHECKLIST.md and THIRD_PARTY_NOTICES.md. Seventeen selected
Material icon sources retain original licence headers and appear in Settings
notices; the full unused extended icon library is excluded to reduce build memory.

## Build

Full JDK 17 or 21, Gradle wrapper 8.13, AGP 8.11.1, Kotlin 2.1.20, Compose BOM
2025.05.01, Android platform 36 / Build Tools 36.0.0. Initial builds require
dependency downloads. Android Studio is optional. Configure local.properties
or ANDROID_HOME, restore the original signing key and signing.properties from
the private handover, then run sequentially:

```sh
./gradlew compileDebugUnitTestKotlin
./gradlew testDebugUnitTest
./gradlew compileReleaseKotlin
./gradlew compileDebugAndroidTestKotlin
./gradlew lintRelease
./gradlew assembleRelease
```

Windows uses gradlew.bat. On constrained machines use --max-workers=1 and the
quoted argument "-Dorg.gradle.jvmargs=-Xmx1024m -XX:ActiveProcessorCount=2".
R8 shrinking/optimisation and Kotlin/lint warnings-as-errors remain enabled.
The release APK is app/build/outputs/apk/release/app-release.apk.

The private handover records actual checks and all signing credentials. No
physical-phone/One UI, carrier, reboot, radio, audio or factory-reset testing is
implied by a successful build or rendered UI test. DEVICE_CHECKLIST.md remains
manual acceptance work; destructive tests belong only on a disposable test device.

## Primary platform references

* https://developer.android.com/reference/android/app/admin/DevicePolicyManager
* https://developer.android.com/about/versions/15/behavior-changes-15#dnd-changes
* https://developer.android.com/develop/background-work/services/fgs/service-types
* https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
* https://developer.android.com/training/articles/direct-boot
* https://developer.android.com/training/data-storage/manage-all-files
* https://developer.android.com/reference/java/nio/file/SecureDirectoryStream
* https://developer.android.com/reference/android/telephony/SmsManager
