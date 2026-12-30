# Contributing to GlassMail

Thank you for helping. Small, focused changes are the easiest to review.

## Before you start

- Search the [existing issues](https://github.com/Rossonerian/GlassMail/issues) first.
- Open an issue before a large change, so the approach can be agreed on.
- Report security problems through the [Security policy](.github/SECURITY.md), not in a public issue.

## Set up

You need JDK 17 and Android SDK 35, with `ANDROID_HOME` set. Then run:

```bash
./gradlew :app:assembleDebug
```

Use the debug mailbox on the setup screen, or a dedicated Gmail test account. Do not develop against your personal mailbox.

## Make a change

1. Fork the repository and create a branch.
2. Add or update tests for the behavior you change.
3. Run the same checks as CI:

   ```bash
   ./gradlew test lintDebug :app:assembleDebug
   ```

4. Add a line under `Unreleased` in [CHANGELOG.md](CHANGELOG.md) if users will notice the change.
5. Open a pull request that says what changed, why, and how you tested it.

## Guidelines

- Follow the module boundaries in [Architecture](Architecture.md). Screens use repository contracts, not the database or network directly.
- Use the existing theme tokens and glass components. Keep touch targets at least 48 dp, and respect reduced motion and transparency.
- Discuss new dependencies in an issue first.
- Database changes need an explicit migration and a migration test.
- Write commit messages as [Conventional Commits](https://www.conventionalcommits.org/), for example `fix(sync): keep drafts when offline`.

## Keep mail private

Never commit or post real mail, addresses, passwords, tokens, or signing keys. Take screenshots with the debug mailbox.

By contributing, you agree that your work is licensed under the [Apache License 2.0](LICENSE).
