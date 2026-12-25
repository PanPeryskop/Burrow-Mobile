<p align="center">
  <img src="docs/images/header.png" width="880" alt="Burrow for Android">
</p>

<p align="center">
  All your servers in your pocket: terminals, files, tunnels, logs and alerts.<br>
  No account, no subscription, the same data as Burrow on your computer.
</p>

<p align="center">
  <a href="https://github.com/PanPeryskop/Burrow-Mobile/actions/workflows/check.yml"><img src="https://img.shields.io/github/actions/workflow/status/PanPeryskop/Burrow-Mobile/check.yml?branch=main&style=flat-square&label=tests" alt="Tests"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/PanPeryskop/Burrow-Mobile?style=flat-square&color=555" alt="MIT License"></a>
</p>

<p align="center">
  <img src="docs/images/home.webp" width="24%" alt="The list of servers, each with its own shape and colour">
  <img src="docs/images/terminal.webp" width="24%" alt="A terminal with keys for Ctrl, Esc and arrows above the keyboard">
  <img src="docs/images/watch.webp" width="24%" alt="A stopped service with Restart and Logs buttons">
  <img src="docs/images/server.webp" width="24%" alt="Load, memory and disk of one server">
</p>

## Features

| | |
| --- | --- |
| **Terminals** | Fast, with keys the phone keyboard lacks, an arrow pad, pinch to zoom, search, snippets and suggestions. They stay connected when you leave the app |
| **Persistent terminals** | Run on the server in tmux, so nothing is lost when the train enters a tunnel |
| **Alerts** | A notification when a server goes down, a service stops, a disk fills up or a certificate is about to end, with **Restart** and **Logs** right in it |
| **Apps** | Status, logs, restart and rollback of apps deployed with Burrow on the computer |
| **Files** | Browse, edit, download, upload, share to a server from any app |
| **Tunnels** | Open a web panel hidden behind a server in the browser of the phone |
| **Services** | What pm2, Docker and systemd run, with live logs, restart and stop |
| **Security** | Firewall, root login, fail2ban, updates and keys, each with a button that fixes it |
| **Many servers** | One command or one scenario on several servers, with the same answers grouped |
| **Databases** | Tables and rows of PostgreSQL and MySQL, only for reading |
| **Backups** | Copy a database or a folder to the phone, and put it back |
| **Sync** | The same servers and keys as on your computers, straight over Wi-Fi or through a shared folder |
| **Widget and shortcuts** | See if everything is fine without opening the app. Hold the icon to jump into a terminal |

## A server went down and you are not at home

1. The phone tells you: **web-2: nginx stopped**.
2. Tap **Restart** in the notification. The phone asks you to unlock it first.
3. Still wrong? **Logs** shows the last lines, and an app deployed with Burrow goes back to its previous version with one button.

Checks run about every 15 minutes, because Android does not allow more often in the background. To save the battery it can also wait longer. This is a quick look from your phone, not a replacement for monitoring that never sleeps.

## Install

Android 10 or newer, 64-bit. When the first release is out, download the APK from [Releases](https://github.com/PanPeryskop/Burrow-Mobile/releases) and open it on the phone. Next to it there is a `.sha256` file to check the download.

## Bring your servers

- **Burrow on a computer:** turn on Sync in both, with the same password. Or export a `.burrow` file there and import it here.
- **Another app:** import an OpenSSH config, a CSV file from Termius or an Ansible inventory in **Tools > Export and import**.
- **From scratch:** tap **Add a server**, or type `you@example.com` in the field at the bottom and connect.

## Your data

- Everything stays on the phone, encrypted. The key is kept in Android Keystore, in the secure chip when the phone has one.
- A master password is optional. With it on, alerts stop after a restart of the phone until you open Burrow.
- Android backup is turned off for the app, so passwords and keys do not go to Google Drive.
- No accounts, no analytics, no ads. Burrow connects only to your servers and to devices you sync with. Checking certificates connects to the domains you added.

## Only on the computer

Some things need a desk: deploying from a project folder, AI agents and the AI helper, sharing servers with a team through git, scheduled backups and editing in VS Code. They are in [Burrow for Windows, macOS and Linux](https://github.com/PanPeryskop/burrow).

## Build it yourself

You need JDK 21, the Android SDK with platform 37.1 and NDK 28.2, [Rust](https://rustup.rs) and `cargo-ndk`.

```
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked
./gradlew :app:assembleDebug
```

The screens are in Kotlin with Jetpack Compose. Everything about servers is in Rust, in `burrow-core`, the same library that Burrow on the computer uses. `rust/` connects the two with UniFFI.

How releases are signed: [docs/signing.md](docs/signing.md).

## License

[MIT](LICENSE). Fonts, icons and libraries have their own licenses, listed in the app under **Settings > Licenses** and in [licenses](licenses).
