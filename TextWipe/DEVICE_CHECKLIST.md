# TextWipe — phone acceptance checklist

Author: Jonathan Jackson  
Release: 1.1.0 (107), Android 10–16.  
**These are pending manual checks, not a record of tests already performed.**

Use a second phone, reserved dummy files, and a spare test device for any reset.
Never test RESET on a phone containing personal data or an unknown Google account.

1. Update over 1.0.4 using the release APK without uninstalling. Confirm the theme,
   contact, folders, history and live input remain and RESET is off. Unlock with the
   old PIN, choose an app PIN, and confirm the old PIN no longer unlocks or cancels
   but still works in a text.
1a. On an ordinary phone without Device Admin enabled, unlock and open Overview,
    Access and Commands. These must show setup requirements without closing. Repeat
    after revoking ordinary Device Admin in Android settings. Unavailable shared
    storage must report not ready rather than crash.
2. Inspect opening animation, onboarding, dark/light/system themes, text scaling,
   TalkBack and the flat full-width five-tab bar in gesture and three-button modes.
3. Check PIN/strong biometric unlock, background locking and both change-PIN flows.
   Changing the command PIN pauses input and clears reset consent; changing the app
   PIN does not. Turn the phone in every screen: nothing locks or is lost.
4. Open every Access consent explanation and Android setting. Return and confirm
   ticks refresh. On Android 13+ (notifications) and 15+ (SMS, Device Admin) go through
   Allow restricted settings explicitly.
5. Configure default SMS SIM, trusted contact, battery exemption, Unrestricted battery
   and Samsung Never sleeping apps. Exercise dual-SIM/no-SIM and denied permissions.
6. With test mode on, send all five commands with the correct PIN. Confirm only dry
   runs in History: no ring, volume, GPS access, outgoing SMS, lock, reset or deletion.
7. Send wrong PIN three times in test mode. Confirm that number is locked
   out for an hour while another number still works, and a logged would-send alert
   without a transmitted SMS. Duplicate SMS/notification delivery must count once.
   The app PIN must still cancel.
8. In live mode repeat the three-failure test. Confirm one trusted-contact SMS attempt,
   no repeated alert during lockout, and honest radio failure/timeout logging. The
   alert cannot prove delivery. Wrong messages never expose their PIN in History.
9. Live LOCK with active Device Admin: screen locks; recipient receives confirmation
   and available GPS link. Revoke admin and verify a blocked result, not a lock claim.
10. Live RING in ordinary silent mode: maximum alarm volume, visible status, PIN stop,
    automatic five-minute limit and volume restoration. Change volume manually and
    verify cleanup does not overwrite that change. Test DND allowed/blocked, Bluetooth,
    calls, process death and audio-routing constraints on each phone.
11. LOCATE outside with satellite reception: verify coordinates, map link, disclosed
    accuracy/age, and SMS from the chosen SIM. Test indoors, Location off, revoked
    background access, stale/mock fix, no signal and radio timeout: no fabricated fix.
12. Enable supported notification input. Test incoming WhatsApp/Business and RCS where
    actual notifications expose content. Hidden/history/group summary/outgoing inputs
    are ignored. A display name must never become a reply number. Test an explicit
    tel: Person URI separately. RESET requires such a number or a plain-SMS sender.
13. Create a dedicated dummy folder containing nested files; leave nearby decoys outside
    its selection. Select it with the PIN. Confirm input pauses/test mode returns on.
    Verify presets and Android/media WhatsApp paths, primary and removable volumes.
14. Enable live input and send WIPE. Review preflight, full 15-second warning/alarm,
    PIN cancellation, Back/Home behaviour and heads-up versus locked-screen display.
    Wrong PIN cannot cancel; cancellation still works during a remote/app lockout.
15. Repeat dummy-folder WIPE without cancellation. Confirm only eligible selected
    files are overwritten/deleted; roots/directories and outside decoys remain.
    New/changed/linked files must be retained/reported. Review partial/error counts.
16. Interrupt dummy-folder countdown with a reboot. Before first unlock, expect only a
    generic reminder when Android permits. After first phone unlock a fresh full
    warning must occur; no pre-unlock deletion is claimed. Cancel that warning.
17. Interrupt a dummy-file overwrite; inspect partial state and fresh-warning resume.
    Prior overwritten bytes cannot be recovered; current-pass counts must not imply
    that previous interrupted work changed nothing. Test missing/ejected SD access.
18. Deny notifications/channel pop-ups/full-screen/exact alarm or disallow DND alarms.
    Alarm-dependent commands must block, not silently skip the warning. Restore access
    and review/restart the pending request through the app where appropriate.
19. On an ordinary Android 14–16 phone, confirm RESET is unavailable without Device
    Owner management. A profile-only configuration must not silently wipe that profile.
    A portable public SD volume must block RESET. Do not arm a personal phone to test.
20. On a suitable disposable managed test device, review wipe-data policy and separate
    reset consent. Use Preview RESET first. Test its 15-second PIN cancellation,
    missing GPS, unresolved sender, missing SIM/permission and SMS radio failure.
    Every such failure must prevent a reset request. Cancel before commitment.
21. Only if a real reset is deliberately authorised for that disposable test device:
    back up test data, know the previously synced Google account, remove/erase portable
    cards, and test successful GPS + all-part radio acknowledgement before reset.
    Verify actual factory reset/adopted-card erasure, FRP and at-most-once restart
    behaviour. Nothing in the automated suite performs this destructive check.
22. Test encrypted-record tampering and Device Keystore instrumentation on a fresh
    debug test installation only. Do not replace a working owner's release app with
    a debug signer or clear its private keys. No plaintext PIN/body should be logged.
23. Verify in-app ordinary Device Admin removal requires PIN, while Android system
    settings retain independent authority. Document Device Owner release restrictions.
24. Force stop: confirm no promise of background receipt until reopening. Verify phone
    powered-off behaviour, OEM delivery delays, and no permanent idle service. Record
    device model, Android/One UI, carrier/SIM, access state and observed result.

Store completed acceptance evidence separately. Passing desktop tests and signing
checks does not complete this checklist.
