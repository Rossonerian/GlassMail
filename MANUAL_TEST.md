# Manual test checklist

Work through part A with the made-up mailbox. It needs no account and cannot send mail. Use part B only with a dedicated Gmail test account.

To report a problem, give the item number, what happened, and a screenshot if it helps. For example: "A14: Undo appeared, but the message did not come back."

## A. Made-up mailbox

If the setup screen appears, tap **Use 100-message debug mailbox**. The mailbox has no password, so a "password is missing" notice is expected.

### Look and feel

- [ ] **A1** The app opens quickly and without a flash of the wrong color.
- [ ] **A2** Scroll the inbox fast. It stays smooth, and mail blurs behind the top bar and the dock.
- [ ] **A3** Tap every dock tab. The selected tab is clear, and nothing jumps.
- [ ] **A4** In Settings, try **Theme**: Light, Dark, and System. All text is easy to read.
- [ ] **A5** Try each **Color palette**.
- [ ] **A6** Try each **Glass quality**. Pick the one that looks best and stays smooth.
- [ ] **A7** Turn on **Reduce transparency** and **Reduce motion**. The app becomes calmer and stays readable.
- [ ] **A8** Set the phone to its largest text size. No text is cut off or overlapping.
- [ ] **A9** Turn the phone sideways and back. You stay on the same screen.

### Inbox

- [ ] **A10** Tap Primary, Social, Promotions, and Updates. The list and unread counts change.
- [ ] **A11** Open the filter at the top right. Try Unread and Starred, then return to All mail.
- [ ] **A12** Tap a star on and off.
- [ ] **A13** Pull down to refresh. The app shows a clear message and does not freeze.
- [ ] **A14** Swipe left a little. The message is archived, and **Undo** brings it back.
- [ ] **A15** Swipe left farther. The message is deleted, and **Undo** brings it back.
- [ ] **A16** Swipe right a little to mark as read, and farther to star.
- [ ] **A17** Press and hold a message to select it. Select a few more and use the actions that appear.
- [ ] **A18** Change a swipe action in Settings. The inbox uses the new one.
- [ ] **A19** Tap the round account button. The account list opens and closes properly.

### Reading

- [ ] **A20** Open a conversation. The newest message is open, and older ones expand when tapped.
- [ ] **A21** Archive and delete from the top bar.
- [ ] **A22** In the **More** menu, try the star, **Mark unread**, and **Edit labels**.
- [ ] **A23** Go back. The inbox is where you left it.

### Search

- [ ] **A24** Search for a sender, such as "Ada", and for a subject, such as "Travel".
- [ ] **A25** Search for nonsense. A clear "nothing found" message appears.

### Writing

- [ ] **A26** Tap **Reply** or **Reply all**. The addresses are filled in correctly, without a warning.
- [ ] **A27** Write a new message to `test@example.com`. The address becomes a chip that you can remove.
- [ ] **A28** Type an invalid address. The app explains what is wrong.
- [ ] **A29** Add Cc and Bcc, and attach a file.
- [ ] **A30** Type something and leave at once. The draft is in Drafts with your last words.
- [ ] **A31** Open the draft, edit it, then discard it. The app asks before deleting it.

### Settings and safety

- [ ] **A32** Turn on **Block screenshots**. Taking a screenshot fails. Turn it off again.
- [ ] **A33** Close the app from recent apps and reopen it. Your mail and settings are still there.
- [ ] **A34** Turn on airplane mode. You can still read, search, star, and archive.
- [ ] **A35** With TalkBack on, open a message and reply. Every button has a sensible name.

## B. Gmail test account

Do not use your personal account. Never put the App Password in a file, command, screenshot, or report.

- [ ] **B1** Sign in with the address and a Google App Password. A wrong password gives a clear message.
- [ ] **B2** The first sync shows recent mail. Reopening the app continues where it stopped.
- [ ] **B3** Read, star, archive, and delete a message. Gmail on the web shows the same changes.
- [ ] **B4** Send a message. The countdown appears, and **Undo** stops it. No mail arrives.
- [ ] **B5** Send again without Undo. It arrives once and is in Sent.
- [ ] **B6** Reply to a person whose name is shown. It arrives, and Gmail keeps it in the same conversation.
- [ ] **B7** Reply all to a message with several people. Everyone is included, except you.
- [ ] **B8** Forward a message, and send one with an attachment.
- [ ] **B9** Edit a draft in the app and find the change in Gmail. Then edit it in Gmail and sync.
- [ ] **B10** Receive a message while the app is closed. A notification appears and opens that message.
- [ ] **B11** Open a newsletter. The layout is readable, remote images stay blocked, and links work.
- [ ] **B12** Unsubscribe from a disposable list. The app asks first.
- [ ] **B13** Download and open an attachment, then open it again in airplane mode.
- [ ] **B14** Go offline, archive something, and reconnect. Gmail catches up.
- [ ] **B15** Add a second account, switch between them, and try **Both inboxes**. A third account is refused.
- [ ] **B16** Remove the account. Its mail is gone from the app but not from Gmail.

If a message is marked as uncertain after sending, check Sent in Gmail before you send it again.

## C. Automated device tests

These run on a connected device. The layout tests are skipped if a real account is connected.

```bash
./gradlew :core:database:connectedDebugAndroidTest :core:security:connectedDebugAndroidTest :sync:connectedDebugAndroidTest
```

Running `:app:connectedDebugAndroidTest` removes the app and its data from the device when it finishes.
