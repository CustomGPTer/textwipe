# TextWipe

Author: Jonathan Jackson  
Version: 1.1.0 / versionCode 107  
Package: uk.jj.textwipe  
Native Kotlin, Jetpack Compose and Material 3  
Android 10+ (minSdk 29), compile/targetSdk 36

An offline, visible owner-controlled SMS recovery app. No INTERNET permission,
servers, analytics, hidden launcher icon or account service. SMS still needs
an active SIM and signal; messaging apps need their own connectivity.

## 1.1.0

A full audit of 1.0.4 found 43 faults, and this version repairs them. The main
change is that there are now two PINs. The command PIN is the one sent in texts.
The app PIN is private: it opens TextWipe, changes settings and cancels a warning.
Before this, the text that started a WIPE showed the PIN that cancels it to
whoever was holding the phone. CHANGELOG.md lists every repair.

## Upgrade safely

Install the signed release over an earlier one using Android's Update action. The
signer, settings, folders, trusted contact, theme and encrypted history are kept.
Coming from 1.0.4 or earlier, the one existing PIN becomes the command PIN and
live input carries on. The first time TextWipe is opened it asks for a new app
PIN; until one is chosen the old PIN still opens the app and cancels a warning.
RESET is always disarmed by an update. Finish or cancel active work first.

## Commands

Send exactly a command, a space and the command PIN. New command PINs have 6–12
digits; one of 4 or 5 digits from an earlier version still works. Matching is
case-insensitive. No sender allowlist is used: any sender with the correct PIN
can control the phone while live input is enabled. The app PIN is never texted.

Send commands as SMS. A chat message (RCS) does not arrive as SMS, so it reaches
TextWipe only through optional notification input.

| Command | Live behaviour |
| --- | --- |
| LOCK | Device Admin lockNow, then available GPS and SMS confirmation |
| RING | Bundled alarm at maximum alarm volume, up to five minutes from the request; the app PIN or a newer RING, WIPE or RESET stops it, and the prior volume is restored |
| LOCATE | Offline satellite GPS request, up to 30 seconds; SMS with the real map link or an honest unavailable result |
| WIPE | List the files in the chosen folders, full 15-second alarm, overwrite unchanged regular files once, flush/delete, encrypted outcome and available GPS/SMS reply |
| RESET | Separately armed, supported full-device reset, full 15-second alarm, usable GPS and a radio-acknowledged location SMS before an at-most-once Android reset request |

Test mode and in-app Preview buttons perform read-only previews. They do not
ring, change volume, request GPS, transmit SMS, lock, overwrite/delete or reset.
Wrong command PINs still lock out their sender for an hour, but trusted-contact
alerts are logged as would-send while test mode is on.

LOCK and LOCATE act at once, even while another command is running. RING, WIPE and
RESET share one slot. A newer one replaces a ring, or a request that never started,
but nothing replaces a WIPE or RESET that is running.

## Setup

1. Set a private app PIN and a different command PIN, and optionally enrol strong
   biometric access.
2. Add a trusted SMS contact in Settings. This number is not a command allowlist.
3. Grant Receive SMS. Optional notification input requires both Android notification
   access and the app toggle, which starts off. Supported apps: WhatsApp/Business,
   Google Messages, Samsung Messages and the default SMS app, when they expose a
   recent incoming MessagingStyle message. Hidden, historic, outgoing and summary
   notifications are ignored.
4. Review each access explanation. Live commands require visible notifications and
   Alarms & reminders. Commands add their own admin, location, sound or storage checks.
5. For replies grant Send SMS (LOCATE and RESET need it), precise/background
   location and enable the phone's Location switch. SMS charges may apply.
6. Select folders explicitly. Nothing is preselected. Folder changes pause input
   and turn test mode on. Only then consider granting broad shared-storage access.
7. Test from a second phone with test mode on. Inspect History and previews.
8. Grant battery exemption and manually add TextWipe to Samsung Never sleeping apps.
   Depending on One UI, use Settings → Battery → Background usage limits, or Battery
   and device care. In app info → Battery choose Unrestricted where available.
9. Enable live input with the app PIN. Commands shows when a command last reached
   this phone and by which route. Before a real WIPE use only disposable dummy files.
10. RESET stays separately disabled until supported management, storage, location and
    SMS checks pass and the owner approves permanent erasure with the app PIN.

Android 13 and later holds back some access for an app installed from a file, and
Android 15 adds SMS and Device Admin to that. If Android says Restricted setting,
open App info, the three-dot menu, Allow restricted settings, then try again.

## Reset capability and limits

On Android 14–16 this target-36 app uses wipeDevice only as Device Owner with an
active wipe-data administrator policy. Ordinary Device Admin alone is insufficient.
On Android 10–13 the supported legacy route requires the system/primary user and
an active wipe-capable administrator. A managed/secondary profile never silently
falls back to deleting only that profile. Unsupported configurations are blocked.

Device Owner normally needs initial managed-device provisioning. A normal APK
install cannot silently enrol an existing personal phone. FACTORY_RESET.md
gives the setup steps for a suitable phone with no accounts. The app
never executes provisioning commands itself, wipes a phone to obtain this role,
or bypasses Google Factory Reset Protection. Android settings can remove ordinary
Device Admin independently of the app PIN; in-app removal requires the app PIN.
In-app removal also gives up Device Owner, after asking.

RESET asks Android for WIPE_EXTERNAL_STORAGE, covering supported adopted storage.
It does not request WIPE_RESET_PROTECTION_DATA, WIPE_SILENTLY or eSIM erasure.
A removable, non-primary public/non-emulated storage volume blocks RESET, because
Android cannot guarantee its portable-card erasure. Separately erase/remove a
portable card. Adopted-storage erasure still needs OEM/device acceptance testing.

RESET requires an explicit sender phone number, a usable satellite fix and radio
acknowledgement of every pre-reset SMS part. Missing GPS, SIM/permission or a failed/
timed-out acknowledgement blocks the reset. Radio acknowledgement is not proof of
recipient delivery. After the warning, GPS can take another 30 seconds and SMS
acknowledgement another 20 seconds; the app PIN can cancel until Android commitment.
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
other shared folders use the in-app browser, including Downloads. Maximum 24 folders
and any number of files: more than 50,000 are listed and erased in batches.
A folder or file that is missing or unreadable is reported and passed over; it
never stops the others. Android 10 does not let apps change an SD card, so there
only the phone's own storage can be chosen.
Storage roots, private app data and protected Android folders are rejected.
Android/media package subfolders are supported. Directory containers remain.

Only the folder paths are saved with a pending WIPE. The files are listed afresh for
every warning, with their identity, size and modification time. Execution
requires secure directory streams, component-wise no-follow traversal, single-link
regular files and a durable flush. File numbers are not compared on an SD card,
because those numbers change each time it is mounted. Changed/new files, symlinks, hard links and
unsupported items are retained/reported. Each eligible file is overwritten once
with zeros, flushed, and deleted through its anchored parent handle. Cancellation
stops remaining work; a partially overwritten file may remain. Counts describe the
current pass, not proof that an interrupted previous pass changed nothing.

All Android file erasers face flash wear-levelling/filesystem limits. Overwriting
once is best effort, not forensic proof. Gallery/private caches, backups and cloud
copies are outside the chosen shared-storage scope.

## Interruptions and boot

The encrypted pending request survives process death and restart. Every resumed
WIPE/RESET starts another full 15-second warning; it never silently spends the
warning period while powered off. Credential-encrypted data and shared storage
normally require first phone unlock after reboot. An encrypted device-protected
boolean can show a generic pre-unlock reminder; it contains no PIN, phone number,
command body or path and cannot execute anything. Actual work waits for first
unlock, then starts at once and gives shared storage up to two minutes to appear.
Commands also start as soon as they arrive; an exact
alarm is used only to try again if Android refuses a start, and after two more
refusals the request ends so that it cannot block later ones. Before-unlock
execution is not claimed. Android can delay/block alarms or foreground starts; Force stop stops
receivers until reopening. No app can run while the phone is powered off.

## Security and source

PIN hashing uses salted PBKDF2-HMAC-SHA256 with 210,000 iterations. Android Keystore
AES-GCM protects settings, history, pending metadata, manifests and the minimal boot
marker using separate keys. Damaged settings keep the app locked. A damaged history or pending request is set
aside and never runs. A 3 MB reserve is given up if storage is full, and a command
that has been authenticated still runs if its record cannot be saved.
Delivery fingerprints use a non-exportable HMAC-SHA256 key, not a guessable PIN hash.
No raw message bodies or PINs are saved or passed in intents. History may contain
sender numbers, action results and GPS links, up to 300 entries / 1 MB.

Three wrong command PINs lock out that sender for one hour and attempt one
trusted-contact alert, at most hourly. Other senders are not affected. After ten
wrong PINs in an hour from any numbers, only the trusted contact and numbers that
have sent the right PIN before are accepted. Duplicate deliveries are bounded and
coalesced, including SMS/notification copies. Local app-unlock limiting is
separate. The cancel screen never locks the owner out, but each wrong PIN after
the second makes the next try wait up to 15 seconds.
Device wall-clock changes can affect remote/local lockout duration.

The app locks when backgrounded; sensitive control changes require the app PIN.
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
or ANDROID_HOME, then run sequentially. Without a signing.properties file the
release build is left unsigned:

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

No physical-phone/One UI, carrier, reboot, radio, audio or factory-reset testing is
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
