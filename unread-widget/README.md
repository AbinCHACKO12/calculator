# Unread Glance: unread Teams, Outlook and WhatsApp in one Android widget

A home-screen widget with three tabs: **Teams**, **Outlook** and **WhatsApp**. Each tab shows its
unread count. Tap a tab to switch to it, and tap the open tab to jump into that app. The list
shows 3–4 items at the default size and scrolls, so 10 or more fit. A new widget opens on the
first work app that has something unread, and after that it stays on whichever tab you picked
last. It follows the phone's light and dark mode.

Android widgets can't respond to sideways swipes (the home screen uses that gesture to change
pages), so the widget uses tabs instead.

- Shows the contact or group name, the sender (in groups), the message and the time, with a
  coloured initial avatar.
- Under the tabs: how many unread items, and from how many chats.
- **Tap a message to open that exact chat or email**, the same as tapping its notification. If
  the notification is gone and the app was restarted, a saved chat link is used instead:
  WhatsApp one-to-one chats (via the contact's number) and Teams chats (via the chat's thread
  ID). Outlook notifications carry no email ID, so those open Outlook's inbox.
- **Tap ✓ to mark it read** without opening the app. The ✓ shows only when the app's
  notification has a "Mark as read" button: WhatsApp has one, and in Outlook you can add one
  under Settings → Notifications → Notification actions. Teams notifications usually don't.
- **Work-hours mode** (setup screen, section 4): pick your hours, work days and whether to show
  Teams or Outlook. When work starts the widget switches to that tab, and when work ends it
  switches to WhatsApp. A tab you pick by hand stays until the next start or end of work.
- Tap ⚙ to open the setup screen.
- An item leaves the widget once you read it in its app, on this phone or on another device. Swiping the notification away keeps it in the widget, because it's still unread.
- Messages stay on the phone. The one exception is the optional **Forward work notifications**
  feature (off by default); when you turn it on and add your own Google Sheet URL, it sends Teams
  and Outlook notifications there. See [`apps-script/README.md`](apps-script/README.md).

## How it works

WhatsApp, Teams and Outlook don't let other apps read your chats or email, so this app reads
the message notifications they post. It uses Android's notification-listener feature, the same one smartwatch apps
use. As a result:

- Android only. iPhone doesn't let apps read other apps' notifications.
- Messages appear from the moment you grant access. Older ones don't.
- Notifications must be on in each app, with previews showing. Muted chats and channels don't
  post notifications, so they don't appear. Outlook calendar reminders are left out; only emails
  are shown.

## Install (sideload)

1. Download `UnreadGlance.apk` to the phone and open it.
2. If Android asks, allow your browser or Files app to "install unknown apps".
3. Open **Unread Glance** → **Allow notification access** → turn on *Unread Glance*.
   - On Android 13 and later the switch may be greyed out ("Restricted setting"), because the
     app wasn't installed from the Play Store. Tap **Open App info** → ⋮ (top right) →
     **Allow restricted settings**, then turn on notification access again.
4. Tap **Add widget to home screen**, or long-press the home screen → Widgets → Unread Glance.
   Resize it as you like.

On some phones (Xiaomi, Oppo, Vivo, Samsung with strict battery saving) Android stops the
listener in the background. The app checks every 15 minutes and whenever you tap a widget tab,
restarting the listener and re-reading the notification shade. To stop it being killed in the
first place, turn on **Stay running in the background** (a silent foreground service that
also keeps the open/mark-read actions in memory) and use the setup screen's **Keep it running** section: *Battery: no restrictions* and
*Allow Autostart* (Xiaomi). On Xiaomi, also lock the app in Recents.

## Build from source

Requires JDK 17+ and the Android SDK (platform 35).

```sh
cd unread-widget
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleRelease        # → app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the local debug key. An APK built on another machine has a
different signature, so you have to uninstall the old app before installing it.

## Code map

| File | Role |
|------|------|
| `Source.java` | The three apps: package names, tab colours, labels |
| `WhatsAppListener.java` | Notification listener for all three apps (kept under its original name so the access you granted stays on) |
| `MessageStore.java` | Stores up to 60 unread items per app (newest first) in private app storage and refreshes the widget |
| `UnreadWidgetProvider.java` | Draws the tabs, switches between them and connects the scrollable list |
| `UnreadListService.java` | Builds each message row (avatar, name, time, preview) |
| `NotificationActions.java` | Keeps each notification's open and "Mark as read" actions in memory |
| `DeepLinks.java` | Saved links to an exact WhatsApp or Teams chat that survive restarts |
| `ActionActivity.java` | Invisible screen that runs a row tap (open exact chat, or mark read) |
| `WorkHours.java` | Work-hours mode: settings, deciding the tab, alarm at each start and end of work |
| `StayRunning.java` | Optional silent foreground service so HyperOS doesn't close the app |
| `KeepAlive.java` | 15-minute check that restarts the listener and applies work hours |
| `Forwarder.java` | Optional: posts Teams/Outlook notifications to the user's Google Sheet (off by default) |
| `MainActivity.java` | Setup screen: access, keep running, add widget, work hours, diagnostics |
