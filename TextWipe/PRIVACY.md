# TextWipe — privacy and owner consent

Author: Jonathan Jackson

TextWipe has no internet permission, server, analytics or hidden icon. All app
processing is on this phone. SMS uses the mobile provider and can cost money;
RCS/WhatsApp notification input depends on those separate apps and their networks.
A recipient opening a map link uses their own map app/network. SMS is not an
encrypted secret channel: choose a long command PIN, and never text the app PIN.

| Access | Purpose and scope |
| --- | --- |
| Receive SMS | Examine new deliveries while owner input is enabled; no inbox scan |
| Notification access | Optional supported incoming messages; off by default; sensitive access explained before enabling |
| Send SMS | Command confirmations, GPS links and trusted-contact alerts; the SIM that received the command is used and carrier charges apply |
| Precise/background location | Bounded satellite-only fix for live confirmations and RESET's pre-reset SMS; never requested by test mode |
| Shared/all-files storage | Only owner-selected folder trees for WIPE; private/protected Android data remains inaccessible |
| Device Admin | Screen lock and supported wipe-data policy; no silent self-enrolment; factory reset separately armed |
| Notifications/full-screen/exact alarms | Visible status and safety warning; Android retains display/scheduling control |
| Sound/DND | Maximum alarm stream for warning/ring; DND must allow alarms; prior volume restored when appropriate |
| Boot/battery/wake lock | Resume pending work after first unlock; minimal generic pre-unlock reminder; bounded visible services |
| Strong biometric | Optional local unlock alternative; the app PIN still protects sensitive changes |

Settings/PIN verifiers, history, pending requests and their folder lists are encrypted
using Android Keystore AES-GCM. PIN verification uses a salted slow hash. Raw
received message bodies and PINs are never saved or passed in intents. History
may include sender numbers, outcomes and GPS links. It is capped at 300 entries /
1 MB and can be cleared with the app PIN while no command is active. Settings keep
the last eight numbers that sent the right PIN, the numbers that sent a wrong one,
and when a command last arrived, to tell known senders from guessers. No export or cloud
backup/device transfer is enabled. Clearing app storage/uninstalling destroys
access to local state.

Before first phone unlock after restart, only an encrypted pending-work boolean
is kept in device-protected storage. It contains no PIN, sender, path or body and
cannot execute commands. Work waits for credential-encrypted storage to unlock.

Read all permission explanations and the reset/flash-storage limits before arming.
Only use this on a phone you own and control. Android can remove ordinary Device
Admin without the app PIN. Full reset on Android 14+ requires eligible Device Owner
management. Portable public SD volumes block RESET. A reset may require the prior
Google account; no protection bypass is provided. All Android file erasers share
flash wear-levelling limits; one overwrite is best effort, not forensic proof.
