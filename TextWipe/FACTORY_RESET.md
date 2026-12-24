# Setting up RESET on Android 14 and later

From Android 14, only an app that is the phone's **Device Owner** can factory reset it.
Device Admin is not enough. This is Android's rule, and TextWipe cannot change it.

LOCK, RING, LOCATE and WIPE do **not** need any of this. On Android 10 to 13, RESET
works with Device Admin alone, so this page is only for Android 14 and later.

## Before you start

- The phone must have **no accounts on it**: no Google account, and no Samsung or
  other account. That normally means a new or freshly reset phone. Do not reset a
  phone you use just for this.
- It must have one user only: no Secure Folder, work profile or guest.
- You need a computer with Android's
  [Platform Tools](https://developer.android.com/tools/releases/platform-tools) and a
  USB cable.

## Steps

1. On the phone, open Settings, About phone, Software information, and tap **Build
   number** seven times. Then open Settings, Developer options, and turn on **USB
   debugging**.
2. Install TextWipe.
3. Connect the phone to the computer and accept the prompt on the phone.
4. On the computer, open a command window in the Platform Tools folder and run:

   ```
   adb shell dpm set-device-owner uk.jj.textwipe/.platform.TextWipeAdmin
   ```

   It should answer `Success: Device owner set to package`. If it says there are
   already some accounts on the device, remove every account and try again.
5. Turn USB debugging off, then add your accounts.
6. Open TextWipe. In Access, **Factory reset capability** should have a tick. RESET
   still has its own switch in Commands and stays off until you turn it on.

## Undoing it

In TextWipe, open Settings, **Remove Device Admin**, and confirm that Device Owner
should be removed too. LOCK and RESET stop working. Setting it up again needs the
same steps.

## Good to know

- Factory Reset Protection still applies. After a reset the phone may ask for the
  Google account that was on it.
- RESET will not run while a portable SD card is in the phone. Remove the card and
  erase it separately.
