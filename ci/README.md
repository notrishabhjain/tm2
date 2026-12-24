# Signing

The phone replaces TaskMind with a new version only when both are signed with
the same key, or when the new one proves that its key took over from the old.

There are two keys:

| Key | Where | Status |
|---|---|---|
| Old | `ci/taskmind-release.jks` in this folder, password `taskmind` | Public. Every version up to 1.48.0 is signed with it alone |
| New | Two repository secrets, never in the repository | Private |

`ci/signing-lineage.bin` is the record, signed by the old key, that the new one
replaces it. It holds two public certificates and no private key.

## How a build is signed

1. Gradle signs the APK with the old key.
2. If `KEYSTORE_BASE64` is set, `.github/workflows/build.yml` signs it again
   with both keys and the record. A phone with an older version updates as
   usual, without an uninstall, and from then on refuses an APK that carries
   only the old key.
3. Without the secrets the APK keeps the old key alone and the build shows a
   warning. Anyone can sign with that key, and a phone that has already moved
   to the new one will not install such an APK.

The old key file has to stay: step 2 needs it, and it gives nobody anything
once the phone has moved.

## The secrets

**Settings → Secrets and variables → Actions → New repository secret**

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | the new key file (PKCS12, alias `taskmind`), base64-encoded |
| `KEYSTORE_PASSWORD` | its password |

Keep a copy of both somewhere safe outside GitHub, which never shows a secret
again. If they are lost, the next version can only be installed after an
uninstall (export a backup in the app first).
