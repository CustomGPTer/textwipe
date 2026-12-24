<p align="center"><img src="screens/textwipe-icon.svg" width="96" height="96" alt="TextWipe icon"></p>

<h1 align="center">TextWipe</h1>

<p align="center"><b>Lock, ring, find or wipe your phone by text.</b><br>A free Android app. No adverts, no tracking, no internet access.</p>

<p align="center"><a href="https://torusapps.com/textwipe/"><b>Download TextWipe APK</b></a> &nbsp;·&nbsp; <a href="https://torusapps.com/apps/">All Torus apps</a> &nbsp;·&nbsp; <a href="https://torusapps.com/textwipe/privacy/">Privacy policy</a></p>

<p align="center"><img src="screens/textwipe-1.webp" width="220" alt="TextWipe screen 1"> <img src="screens/textwipe-2.webp" width="220" alt="TextWipe screen 2"> <img src="screens/textwipe-3.webp" width="220" alt="TextWipe screen 3"></p>

## Open source

TextWipe is free and open source under the [GNU GPL version 3](LICENSE), with the additional terms in [NOTICE](NOTICE). Anyone can read the code, check what it does and build it themselves.

- **Source code:** the [`TextWipe/`](TextWipe/) folder.
- **How it is secured:** [SECURITY.md](SECURITY.md) explains what it protects against and how.
- **Every release is checked:** the [Verify release](../../actions/workflows/verify.yml) workflow builds TextWipe from this code and confirms the published APK matches it file for file (apart from its signature).
- **Forks are welcome,** but they must keep the credit "Based on TextWipe by Jonathan Jackson – torusapps.com" in their About screen, use their own name and icon, and stay under GPL-3.0.
- **Questions and ideas:** [Torus Apps community](https://github.com/CustomGPTer/torus-community/discussions).

### Build it yourself

JDK 21 and the Android SDK:

```
cd TextWipe
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleRelease
python3 ../.github/verify_apk.py TextWipe.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Without the signing files the build is left unsigned. The last line compares your build with an APK downloaded from torusapps.com or the Releases page.

## About TextWipe

Text your own phone a command word and your command PIN to lock it, ring it at full volume, get a GPS map link back, wipe the folders you chose or factory reset it, each behind a 15-second warning you can cancel. No internet permission, no account, nothing leaves the phone except the texts.

### Five commands

- **LOCK:** Locks the screen straight away and texts back where the phone is.
- **RING:** Full alarm volume for up to five minutes, even on silent. Your app PIN stops it.
- **LOCATE:** A satellite GPS fix with its accuracy and age, sent back as a map link.
- **WIPE and RESET:** Wipe only the folders you chose, or ask Android for a full factory reset where the phone allows it. Android 14 and later needs a [one-time setup](TextWipe/FACTORY_RESET.md) for RESET.

### Built to be safe

- **15-second warning:** A loud on-screen alarm before any wipe or reset, cancelled by your app PIN.
- **Two PINs:** The command PIN goes in the text. The app PIN is private, so whoever has the phone cannot read the text and cancel the wipe.
- **Test mode:** Every command a dry run: no alarm, no GPS, no texts and nothing deleted.
- **Wrong-PIN lockout:** Three wrong PINs lock out that sender for an hour and text your trusted contact.
- **Nothing chosen for you:** No folders are picked until you pick them, and RESET has its own switch.

### Private

- **No internet permission:** TextWipe cannot go online. Replies are ordinary texts.
- **Encrypted on the phone:** Settings, history and pending commands, with keys in the phone's secure hardware.
- **No PIN or message kept:** PINs are stored only as a salted hash and message text is never saved.
- **Locked app:** App PIN or fingerprint to open it, and it locks again when you leave it.

### Optional extras

- **WhatsApp and RCS:** Commands can also come from message notifications, if you switch it on.
- **Trusted contact:** A number to text if someone keeps guessing your PIN.
- **After a restart:** A pending wipe or reset starts a fresh warning after the first unlock.
- **Dark, light or match phone:** Pick the look in Settings.

> **Please read before you download:** Using it on a phone that isn't yours, or to destroy evidence, is a crime. [What the law says](https://torusapps.com/law/#textwipe).

## Download the TextWipe APK

- **Official download:** [torusapps.com/textwipe](https://torusapps.com/textwipe/), where you confirm you have read the note above before the APK downloads.
- **Needs:** Android 10 or later. **Works on:** phones, tablets, foldables.
- **Updates:** the free [Torus Apps](https://torusapps.com/torusapps/) app installs every Torus app and keeps them up to date.

## Privacy

| Adverts | Trackers | Internet access |
| :---: | :---: | :---: |
| None | None | No |

Full details: [privacy policy](https://torusapps.com/textwipe/privacy/) and [terms of use](https://torusapps.com/textwipe/terms/).

---

TextWipe is developed by Jonathan Jackson and is one of the free Android apps at [Torus Apps](https://torusapps.com/), all with no adverts and no tracking. Questions: [hello@torusapps.com](mailto:hello@torusapps.com).

If it's useful to you, you can [buy me a coffee](https://torusapps.com/coffee?from=github). Even one helps, and nothing is ever locked.
