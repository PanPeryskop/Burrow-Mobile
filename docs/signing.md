# Signing key

Releases are signed with one key. Android installs an update only when it is signed with the same key as the version before, so keep the key and its passwords in a safe place and never commit them.

## 1. Make the key

Run it outside the repository. `keytool` comes with Java, and with Android Studio in its `jbr/bin` folder. It asks for a password, use a long one.

```
keytool -genkeypair -v -keystore burrow-release.keystore -storetype PKCS12 -alias burrow -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Burrow"
```

A PKCS12 keystore has one password for the store and for the key.

## 2. Make the environment on GitHub

In the repository open Settings, Environments, New environment, and name it `release`. Under "Deployment branches and tags" choose "Selected branches and tags" and add a tag rule `v*`. From then on only a pushed version tag can read the secrets, never a pull request.

You can also add yourself as a required reviewer. Then every release waits for your click.

## 3. Add the secrets

Add them to the environment, not to the repository. With the GitHub CLI, from the folder with the keystore:

```
base64 -w0 burrow-release.keystore | gh secret set BURROW_KEYSTORE_BASE64 --env release --repo PanPeryskop/Burrow-Mobile
gh secret set BURROW_KEYSTORE_PASSWORD --env release --repo PanPeryskop/Burrow-Mobile
gh secret set BURROW_KEY_ALIAS --env release --repo PanPeryskop/Burrow-Mobile --body burrow
gh secret set BURROW_KEY_PASSWORD --env release --repo PanPeryskop/Burrow-Mobile
```

In PowerShell the first one is:

```
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\burrow-release.keystore")) | gh secret set BURROW_KEYSTORE_BASE64 --env release --repo PanPeryskop/Burrow-Mobile
```

`BURROW_KEYSTORE_PASSWORD` and `BURROW_KEY_PASSWORD` are the same password.

## 4. Release

Set `appVersion` in `app/build.gradle.kts`, add a section for it to `CHANGELOG.md`, commit, then:

```
git tag v0.1.0
git push origin v0.1.0
```

The workflow tests the app, also on an emulator, and at the same time builds, signs and verifies the APK and the AAB. The release with both files and their SHA-256 checksums appears only when everything passed.

## Google Play

Play signs what users download with its own key. The key above becomes the upload key, and you send the `.aab` file there.
