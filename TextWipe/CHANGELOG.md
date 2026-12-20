# Changes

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
