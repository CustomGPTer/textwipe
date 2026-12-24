# Changes

## 1.1.0 (107) — 24 December 2026

Repairs all 43 faults found in a full audit of 1.0.4.

Two PINs

* The PIN sent in texts can no longer open TextWipe or cancel a warning. A separate app PIN does that. The first launch after updating asks for one; the existing PIN carries on as the command PIN.
* New command PINs need at least six digits.
* The cancel screen slows down after wrong PINs, up to 15 seconds a try. The owner is never locked out of it.
* Three wrong command PINs lock out only the sender, not everyone. Guessing from many numbers is slowed as well.

Commands

* WIPE no longer stops because one chosen folder is missing, or because a file vanished or could not be read. It erases the rest and reports what it passed over.
* WIPE has no 50,000-file limit, lists files afresh for every warning, and continues after a restart on SD cards that renumber their files.
* Commands start as soon as they arrive, without waiting for an alarm. LOCK and LOCATE run beside other commands.
* A newer command replaces a ring or a request that never started. An old request can no longer block every later one.
* A WIPE that continues after a restart waits for the phone's storage to appear, instead of failing because it looked too early.
* On a very slow phone, a visible service keeps TextWipe running until the PIN has been checked.
* If Android refuses to start a command it is tried twice more, then ended, reported and cleared.
* Full storage no longer stops a command, a cancel or an unlock.
* A damaged history or pending request is set aside instead of disabling the app.
* Replies use the SIM that received the command, so a dual-SIM phone with no default SMS SIM can answer.
* A notification of an SMS that has already been handled is never counted again.
* RESET is disarmed by every update and folder change, as the app already said.
* RING shows its PIN screen from the start, and the alarm volume is put back after an interrupted or expired ring.

Readiness and access

* Nothing is shown as ready or armed unless a text can actually arrive. LOCATE says that it needs Send SMS and a SIM.
* Commands shows when a command last reached the phone, and explains that chat messages (RCS) must be sent as SMS.
* New access item: stop Android removing permissions from an app that is rarely opened.
* Steps for Android's Restricted setting block, which from Android 15 covers SMS and Device Admin.
* Review buttons that did nothing now open the right Android screen. FACTORY_RESET.md gives the Device Owner setup.
* Remove Device Admin reports what really happened, and can also give up Device Owner.
* On Android 10 SD cards are not offered, because Android does not let apps change them.

Screens

* The cancel screen puts the time, PIN box and button above the keyboard, sideways as well, with the box ready to type in.
* Turning the phone no longer locks the app or loses what was typed. Back in setup goes back one step.
* Folders that have gone can be removed from the list, and browsing quickly no longer shows a false error.
* Fingerprint access can always be turned off. Message notifications shows on only when Android's access is on too.
* Every switch and tick box is labelled for screen readers and can be tapped anywhere on its row.
* Tab names and status labels stay on one line with large text, and the keyboard no longer covers the folder filter.
* The restart reminder goes once the phone is unlocked. Wrong or outdated wording is corrected.

Under the surface

* Storage reads and decryption moved off the main thread; services always show themselves before anything else.
* Unused network code removed. Lint passes, and the release check runs the tests and lint.

## 1.0.4 (106) — 20 December 2026

* Free software under GPL-3.0, with the source published and each release checked against it.
* Settings links to the source code and licence.

## 1.0.3 (105) — 28 November 2026

* Settings opens torusapps.com for updates, the website, more apps and privacy.
* Animated opening screen and Android 12+ splash; the in-app list of other apps is removed.

## 1.0.2 (104) — 26 November 2026

* Fix a crash in Chosen folders: opening a storage folder that held an already-chosen folder gave two list rows the same key.
* Status and navigation bar icons follow TextWipe's own Dark/Light theme instead of the phone's, so they stay readable.
* Stop the once-a-second recomposition of every screen; the clock now runs only during a remote PIN lockout.
* Returning within two minutes from an Android permission screen opened by TextWipe keeps the session unlocked; any other trip away still locks it.
* Add Settings › Check for updates (opens the releases page in the browser; still no INTERNET permission) and Settings › More apps.
* Settings shows "Developed by Jonathan Jackson ©"; the opening screen shows "Privacy by design" under the shield.
* Regression test for the folder-chooser crash; real-screen renders for the website (test-only in-memory Keystore).

## 1.0.1 (103) — 25 November 2026

* Fix permission-dashboard crashes when Device Admin is inactive or revoked during a reset-policy query.
* Treat unavailable shared-storage permission/volume queries as not ready in both the UI and command engine.
* Add regression coverage for inactive/revoked administrators and mounted/missing primary storage.
* Preserve the existing signing key, PIN, history, folder choices and command settings.

## 1.0.0 (102) — 25 November 2026

* Complete live LOCK, RING and LOCATE through visible owner-command services.
* GPS-only map replies, validated destinations/default-SIM handling and all-part radio acknowledgement tracking.
* Separate reset consent, managed-device capability checks, portable-card guard, 15-second warning and persisted at-most-once reset commitment.
* Trusted-contact alert on entering the one-hour remote PIN lockout; test mode remains SMS-free.
* Generic encrypted pre-unlock pending reminder; fresh destructive countdown after first phone unlock.
* Bundled alarm, maximum alarm stream, five-minute ring limit, cancellation and volume restoration.
* Preserve original signer/keys; migrate to paused input, test mode on and reset/notification input off.
* Complete access guidance, capability status, privacy notes, rendered reset preview and safety tests.

# Release history

## 1.0.0-stage2 — 25 November 2026

Author: Jonathan Jackson

* Strict SMS and optional recent incoming message-notification command input.
* PIN-controlled arming, safe migration, separate remote lockout and keyed delivery deduplication.
* Explicit folder scope, presets and an in-app shared-storage browser.
* Read-only command previews and bounded encrypted command history.
* WIPE preflight, encrypted pending manifest, PIN-cancellable 15-second alarm,
  constrained overwrite/flush/delete, interruption recovery and truthful outcomes.
* Five-tab flat navigation; expanded guidance. Other device actions and SMS replies remain Stage 3 work.

## 1.0.0-stage1 — 25 November 2026

Author: Jonathan Jackson

* Animated shield, premium dark theme, optional light/system appearance.
* Consent onboarding, PIN setup, Keystore-protected settings and biometric access.
* Permission readiness dashboard with explanatory Android setup links.
* Solid full-width bottom bar with icon pills and labels.
* Settings, trusted-contact preference, future test-mode preference and Samsung guidance.
* No remote commands or destructive execution in this stage.
