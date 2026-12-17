# Publishing Knightlingo

How to put the extension on the Chrome Web Store and Firefox Add-ons (AMO). These steps need the
maintainer's own developer accounts, so they are done by hand; the repository only prepares the
packages and the texts.

Texts to paste: [store-listing.md](store-listing.md). Privacy policy URL:
<https://github.com/fadhiilhamizan/knightlingo/blob/main/docs/privacy.md>.

## Before every release

1. Bump the version in `extension/package.json`, `extension/static/manifest.json` and
   `app/build.gradle.kts` (`versionName`, and `versionCode` + 1). They must match: the update check
   compares the manifest version with the GitHub release tag.
2. In `extension/`: `npm ci`, `npm test`, `npm run build`, `npm run lint:firefox`.
3. Write `docs/releases/vX.Y.Z.md` and tag the commit `vX.Y.Z`; `release.yml` builds the APK and the
   extension zips for the GitHub release.

## Chrome Web Store

1. One time: register at <https://chrome.google.com/webstore/devconsole> (one-time fee) and verify
   the account's email.
2. Zip the **contents** of `extension/dist` (manifest.json at the top of the zip, not inside a
   folder).
3. Developer console → *New item* → upload the zip. For an update: open the item → *Package* →
   *Upload new package*.
4. *Store listing*: paste the name, descriptions and category from store-listing.md; add the icon
   and at least one 1280×800 screenshot (no Duolingo logo or Duo owl).
5. *Privacy practices*:
   - Single purpose: chess hints and reviews for Duolingo chess.
   - Justify each permission (wording in privacy.md → Permissions): `storage`, `offscreen`
     (Stockfish), `scripting` (restart in open tabs after an update), `downloads` (debug captures
     and data export), host `https://www.duolingo.com/*`.
   - Data use: "does not collect user data"; tick the three certifications.
   - Remote code: none (Stockfish WASM ships in the package).
6. *Distribution*: public or unlisted. Submit for review; reviews of extensions that read page
   pixels and send synthetic input can take longer and may ask questions: answer that Auto-play is
   off by default and only acts on the player's own game.

## Firefox Add-ons (AMO)

1. One time: create an account at <https://addons.mozilla.org/developers/>. For automated signing,
   create API keys under *Tools → Manage API Keys* and keep them out of the repository
   (`WEB_EXT_API_KEY` / `WEB_EXT_API_SECRET` environment variables).
2. `npm run package:firefox` builds `web-ext-artifacts/knightlingo-X.Y.Z.zip` from `dist-firefox`.
3. AMO also wants the source, because the extension is bundled: `npm run package:source` makes the
   source zip. Point the reviewer to `extension/README.md` for the build steps (Node version,
   `npm ci`, `npm run build`).
4. *Submit a new add-on* → *On this site* (listed) → upload the zip, then the source zip.
5. Listing: texts from store-listing.md; licence; privacy policy URL; support URL (the GitHub
   issues page).
6. Unlisted (self-hosted) instead: `npm run sign:firefox` signs with the API keys and gives an
   `.xpi` to attach to the GitHub release.

## Android

The app stays on GitHub Releases (signed APK from `release.yml`). A Play Store listing would need a
developer account and an accessibility-service declaration form; the app's accessibility service
is optional and only used by Auto-play and the Elo goal, which the declaration must explain.
