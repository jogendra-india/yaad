# Publishing Yaad on Google Play

The working notes for the Play Console. The app code is already Play-ready: the `play` flavor builds the bundle.

## Builds

| Flavor | Output | Used for |
|---|---|---|
| `github` | `yaad-<ver>-<build>.apk` | GitHub Releases; updates itself from there |
| `play` | `yaad-play-<ver>-<build>.aab` | Play Console upload |

Both use the same `applicationId` (`com.yaad.revision`) and the same signing key, so either installs over the other and keeps its data. CI builds both on every push to `main` and attaches both to the GitHub Release.

The `play` flavor drops the self-updater, `REQUEST_INSTALL_PACKAGES` and `USE_EXACT_ALARM`. For exact reminders it asks for `SCHEDULE_EXACT_ALARM`, which the user grants from Settings → Reminders → Allow. Until then reminders use inexact alarms.

## Signing (do this once, carefully)

When creating the app, Play Console asks how to sign it. Choose **Use a different key → Export and upload a key from Java keystore** (PEPK), and upload the existing release key (the same one that signs the GitHub APKs, backed up outside this repo).

- Do **not** let Google generate a new key. With a new key, the Play version could not install over the GitHub APK, and users would have to uninstall and lose their data.
- PEPK needs Java 11+ on the machine that runs it. Never commit the key or the PEPK output.

## Store listing (draft)

- **App name** (30 max): `Yaad: Spaced Revision`
- **Short description** (80 max): `Save what you study and revise it at growing intervals. Offline, no account.`
- **Full description** (4000 max): adapt the Features list in README.md. Leave out the browser extension, server setup and the GitHub update.
- **Category**: Education. **Contact email**: required, and shown publicly.
- **Privacy policy URL**: `https://github.com/jogendra-india/yaad/blob/main/PRIVACY.md`
- **Graphics**: 512×512 icon, 1024×500 feature graphic, 2–8 phone screenshots (Home, Review, Note, Library, Settings).

## Policy forms

- **Ads**: No.
- **App access**: all features are available without login. Sync needs the user's own server; say so.
- **Data safety**:
  - Data collected: **none**. Yaad has no developer server. The optional Sync and Share deck list features talk only to a server the user enters.
  - Data shared: **none**.
  - Encrypted in transit: yes (HTTPS, when the user's server uses it).
  - Users can request deletion: data lives on the device; uninstall deletes it.
  - If unsure, declare "User-generated content (optional, user-initiated)" for Share deck list. Over-declaring is safe; under-declaring is a policy strike.
- **Content rating**: questionnaire → Reference/Education, no violence or user-to-user communication → expect "Everyone"/"3+".
- **Target audience**: 13+ or 18+, so the Families policy does not apply.
- **Permissions declaration**: none needed. `RECORD_AUDIO` is a normal runtime permission. Exact alarms use `SCHEDULE_EXACT_ALARM`.

## Release path (personal account created after Nov 2023)

1. Internal testing: upload the first `.aab` **by hand** (the Play API refuses the first upload).
2. Closed testing: at least **12 testers opted in for 14 continuous days**. Testers should actually use the app.
3. Dashboard → Apply for production access → short questionnaire about the test.
4. Production release. Review takes about 1–7 days.

After that, CI uploads can be automated with a Play service account (`r0adkll/upload-google-play` or the `gpd` CLI).
