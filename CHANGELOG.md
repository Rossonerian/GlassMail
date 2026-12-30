# Changelog

All notable changes to GlassMail are documented here, following Keep a Changelog.

## [Unreleased]

### Added

- Redesigned inbox, search, drafts, reader, compose, setup, and settings, with a four-tab glass dock.
- Side-by-side inbox and message on screens at least 840 dp wide.
- Undo for delete, and an optional setting that blocks screenshots.
- Confirmation before unsubscribing.

### Changed

- A new App Password is checked with Gmail before it replaces the saved one.
- Android backup and device transfer now exclude all app data.

### Fixed

- Glass surfaces now blur the content behind them; the effect was drawn with an empty lens.
- A crash caused by negative padding in the inbox header.
- Replacing a Gmail draft stores the new copy before removing the old one.
- Temporary Gmail refusals are no longer reported as a wrong password.
- Replying to a sender with a display name works; the full name was used as the address, which blocked sending.
- Reply all includes everyone on To and Cc. It appears only when a message has other recipients.
- Replies carry the original message's ID, so other mail apps keep the conversation together.
- Replies to HTML mail quote its text instead of its code.
- Large text no longer clips avatars, dock labels, or the subject line.
- The last edit is kept when compose is closed right away, and blank drafts are no longer saved.

## [1.0.0] - 2026-10-05

### Added

- Room-backed threaded inbox, Gmail categories with header-based fallback, offline full-text search, and an expandable thread reader.
- Restricted HTML rendering with JavaScript, network loads, remote images, and link navigation disabled; tracking-image removal and counts.
- Configurable short/long swipe actions, thread archive/mute/star/delete, and undo for queued archive mutations.
- SMTP submission with configurable 5/10/15/30-second undo-send windows and recovery warnings for uncertain delivery.
- Sent-folder IMAP APPEND, Gmail Drafts synchronization using stable Message-ID replacement, and remote draft import.
- RFC 8058 HTTPS one-click unsubscribe and mailto unsubscribe handoff.
- Per-account body/attachment cache caps and eviction, IMAP quota queries, and Settings quota display.
- Up to two accounts, account switching, unified inbox/search, and independent periodic sync.
- Foreground IMAP IDLE with an ongoing notification, reconnect backoff, and 15-minute WorkManager fallback.
- Saveable navigation, search/category, reader, and compose disclosure state, plus Room draft autosave.
- Apache-2.0 license, privacy policy, F-Droid text metadata, R8 rules, and build-only native CI.

### Known limitations

- Remote images remain blocked. A safe image proxy requires a trusted relay service.
- Mailto unsubscribe opens a mail app for confirmation; only compliant HTTPS one-click endpoints can be submitted directly.
- A local draft can be imported without remote attachment parts when it was created on another client; local draft attachments remain supported.
- F-Droid screenshots and final listing assets are intentionally pending real-device manual verification.
- Live Gmail Sent APPEND, remote Drafts replacement/import, one-click unsubscribe, quota responses, IDLE delivery timing, reconnect behavior, and two-account operation are unverified.
- Room migration 8→9→10 on an existing user database, large-mailbox cache eviction, and actual phone layout/rotation/process-death behavior are unverified.
- Macrobenchmark performance and F-Droid reproducible build review are unverified.
