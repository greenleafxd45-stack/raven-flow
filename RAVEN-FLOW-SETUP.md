# Raven Flow – build setup

Package name: `com.raven.flow` (Android package names cannot contain spaces).

1. Create a **private** GitHub repo called `raven-flow` and push this folder to it.
2. Repo → Settings → Secrets and variables → Actions → add:
   - `RELEASE_KEYSTORE_BASE64`  (contents of keystore.b64)
   - `STORE_PASSWORD`           (see SIGNING-INFO.txt)
   - `KEY_ALIAS`                = `ravenflow`
   - `KEY_PASSWORD`             (same as STORE_PASSWORD)
3. Actions tab → "Raven Flow release APK" → Run workflow. The signed APK is attached to the run as an artifact.

Never commit the keystore. Keep a backup of it: every future update must be signed with this same key.
