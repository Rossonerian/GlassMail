<div align="center">

<img src="app/src/main/res/drawable-nodpi/glerio_logo.png" alt="GlassMail logo" width="112">

# GlassMail

**A private, local-first Gmail client for Android, with a liquid glass interface.**

[![Android checks](https://github.com/Rossonerian/GlassMail/actions/workflows/android.yml/badge.svg)](https://github.com/Rossonerian/GlassMail/actions/workflows/android.yml)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache_2.0-blue.svg)](LICENSE)
![Android 14 or newer](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
![Kotlin 2.0](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)

[Features](#features) · [Get started](#get-started) · [Privacy](#privacy-and-security) · [Architecture](#architecture) · [Contributing](#contributing)

</div>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Inbox with category tabs and a floating glass dock" width="23%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Conversation reader" width="23%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Inbox filter sheet" width="23%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Settings" width="23%">
</p>
<p align="center"><sub>Pixel 9a, showing the made-up mailbox included in debug builds.</sub></p>

GlassMail talks directly to Gmail over IMAP and SMTP. There is no GlassMail server, account, or analytics. Your mail is stored on your phone, so you can read and search it offline.

> [!NOTE]
> GlassMail is in active development and has no stable release yet. Sending and syncing with a live Gmail account have not been fully verified. See [Functional status](FUNCTIONAL_STATUS.md).

## Features

- **Conversations:** threaded inbox with Gmail categories and a unified view for up to two accounts
- **Offline search:** full-text search over the mail stored on your phone
- **Swipe actions:** four configurable gestures, with Undo for archive and delete
- **Undo send:** a delay of 5, 10, 15, or 30 seconds before a message leaves
- **Safe drafts:** saved as you type and synced to Gmail Drafts
- **Unsubscribe:** leave supported mailing lists from the message, after a confirmation
- **Your look:** light and dark themes, color palettes, and options to reduce transparency and motion
- **Large screens:** inbox and message side by side

## Get started

### Requirements

- A device with Android 14 or newer
- JDK 17 and Android SDK 35
- A Gmail account with 2-Step Verification and a [Google App Password](https://support.google.com/accounts/answer/185833)

### Build and install

```bash
git clone https://github.com/Rossonerian/GlassMail.git
cd GlassMail
./gradlew :app:installDebug
```

Set `ANDROID_HOME` to your Android SDK folder and connect a device with USB debugging on. To build the APK without installing it, run `./gradlew :app:assembleDebug`; the file is written to `app/build/outputs/apk/debug/`.

The installed app is currently labeled **glerio**.

### Try it without an account

On the first screen of a debug build, tap **Use 100-message debug mailbox**. It fills the app with made-up mail. For development with real mail, use a dedicated test account.

## Privacy and security

- **No middleman:** mail and credentials go only to Gmail. Unsubscribing contacts the mailing list, and only when you ask.
- **Protected password:** your App Password is encrypted with a key held in Android Keystore.
- **Encrypted connections:** TLS 1.2 or newer, with host name checks, for both IMAP and SMTP.
- **Locked-down reader:** scripts, remote images, and network requests are blocked in messages.
- **No backups:** app data is excluded from Android cloud backup and device transfer.

The local mail database relies on Android's app sandbox and is not separately encrypted.

Read the [Privacy policy](PRIVACY.md) and [Security design](Security.md). To report a vulnerability, follow the [Security policy](.github/SECURITY.md).

## Architecture

GlassMail is written in Kotlin with Jetpack Compose. The Room database is the single source of truth: the interface reads from it, and sync writes to it.

| Module | Purpose |
|---|---|
| `app` | Screens, navigation, and view models |
| `designsystem` | Theme, dock, and glass rendering |
| `domain/mail` | Mail models and repository contracts |
| `data/mail` | Repositories that connect storage and network |
| `core` | Database, IMAP and SMTP, credential storage, and shared models |
| `sync` | Background sync with WorkManager and IMAP IDLE |
| `benchmark` | Startup and scrolling benchmarks |

Learn more in [Architecture](Architecture.md), [Sync](Sync.md), and [Glass rendering](GlassRendering.md). An experimental Flutter version lives in [`flutter_app`](flutter_app/README.md).

## Testing

```bash
./gradlew test lintDebug
```

Device tests and manual checks are described in [Testing](Testing.md) and the [manual test plan](MANUAL_TEST.md).

## Contributing

Bug reports, ideas, and pull requests are welcome. Start with the [contributing guide](CONTRIBUTING.md), and see the [changelog](CHANGELOG.md) for recent work.

Please remove personal mail, addresses, and passwords from anything you post.

## License

GlassMail is available under the [Apache License 2.0](LICENSE). Bundled components are listed in [Third-party notices](THIRD_PARTY_NOTICES.md).

GlassMail is an independent project and is not affiliated with Google. Gmail and Android are trademarks of Google LLC.
