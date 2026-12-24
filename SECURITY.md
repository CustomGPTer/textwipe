# TextWipe security

This page explains how TextWipe protects a lost phone and keeps its own controls safe, in plain terms, with pointers to the code so anyone can check it.

## No internet

TextWipe has no internet permission. Commands arrive as text messages and replies go back as text messages.

## How commands are protected

- There are two PINs. The **command PIN** goes in the text, so anyone holding the phone may see it. The **app PIN** is never texted: it opens TextWipe, changes settings and cancels a warning. PINs are stored only as salted hashes, and message text is never saved.
- Three wrong command PINs lock out that sender for an hour and text your trusted contact. Other senders still work. Guessing from many numbers is slowed as well.
- Before any wipe or reset there is a loud 15-second warning that your app PIN cancels. Wrong PINs there make the next try wait, up to 15 seconds. Test mode runs every command as a dry run.
- Only the folders you choose are wiped. A full factory reset has its own switch and uses Android's device admin, or [Device Owner](TextWipe/FACTORY_RESET.md) on Android 14 and later.

## What TextWipe keeps

Settings, history and pending commands are encrypted with AES-GCM using keys held in Android Keystore. The app PIN or a fingerprint is needed to open the app, and Android backup is switched off.

## Permissions

Text messages (receive commands, send replies), location (LOCATE and LOCK replies), files (wiping the folders you choose), device admin (lock and factory reset), notifications access (optional WhatsApp and RCS commands), alarms and foreground services (RING and warnings), and fingerprint (optional). No adverts, trackers or analytics.

## Check the APK matches this code

Every release is checked automatically: the **Verify release** workflow builds TextWipe from this source and compares every file inside the published APK with its own build. It also runs the automated tests and lint. The only files allowed to differ are the signature files, which only the original signing key can make, and Android's start-up speed hints in `assets/dexopt/`, which the build tools write slightly differently on each machine. You can run the same check yourself with `.github/verify_apk.py`.

## Reporting a problem

If you find a security problem, please email **hello@torusapps.com** with "TextWipe security" in the subject, rather than opening a public issue. Reports are read by the developer, and confirmed issues are fixed and credited (with your permission) on torusapps.com.
