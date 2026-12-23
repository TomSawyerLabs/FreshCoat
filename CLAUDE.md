# FreshCoat

Native Android (Kotlin + Jetpack Compose) Home Assistant kiosk app. See
`README.md` for what it does and how tablets are set up.

## Git

- **Push to master freely, without asking** (Cameron, 2026-12-12). The repo is
  public, so CI is free, and a push deploys nothing: every master push
  publishes a GitHub Release, but tablets install only the build the ops repo
  pins (`github.com/cinderblock/ops`, a separate, approved change).
- After a push, watch the `Build` workflow to completion
  (`gh run view <id> --json conclusion`) and check the release assets.

## This repo is public

- No site config in the repo: entity ids, URLs, hostnames, user names and PIN
  hashes live in the Home Assistant `freshcoat-config` dashboard. Tests use made-up
  ids only.
- Release signing comes only from the environment (`FRESHCOAT_KEYSTORE`,
  `FRESHCOAT_KEYSTORE_PASSWORD`, `FRESHCOAT_KEY_ALIAS`,
  `FRESHCOAT_KEY_PASSWORD`). CI gets them from the repo's GitHub secrets
  (`FRESHCOAT_KEYSTORE_B64` holds the keystore). The keystore is backed up
  privately (where: the ops plan `plans/front-door-tablet-app.md`). Never
  commit a keystore or print its passwords.

## Checks

Run before committing (they are what CI runs):

```sh
./gradlew testDebugUnitTest lintDebug
```

Kotlin warnings are errors.

To see the UI without a tablet or Home Assistant, render the debug previews
(`app/src/debug/.../preview/Previews.kt`, a made-up site on a fake
`HomeAssistant`) with the Android CLI, and look at the PNGs:

```sh
android preview list --build-working-dir=app
android preview render --build-working-dir=app -o <dir> --fqn=<name from list>
```

On Windows, wrap Gradle runs in the compute budget
(`srmctl run --slots 4 --low ...`) with `--max-workers=4`.
