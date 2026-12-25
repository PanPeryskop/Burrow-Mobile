<p align="center">
  <img src="docs/images/header.svg" width="880" alt="Burrow for Android. A server turns red, one tap on Restart brings it back">
</p>

<p align="center">
  All your servers in your pocket: terminals, files, tunnels, logs and alerts.<br>
  No account, no subscription, the same data as Burrow on your computer.
</p>

<p align="center">
  <a href="https://github.com/PanPeryskop/Burrow-Mobile/releases/latest/download/Burrow-android.apk"><img src="docs/images/download-android.svg" height="56" alt="Download for Android"></a>
  <a href="https://github.com/PanPeryskop/burrow#install"><img src="docs/images/download-computer.svg" height="56" alt="Get Burrow for Windows, macOS and Linux"></a>
</p>

<p align="center">
  <a href="https://github.com/PanPeryskop/Burrow-Mobile/releases/latest"><img src="https://img.shields.io/github/v/release/PanPeryskop/Burrow-Mobile?style=flat-square&label=release&color=555" alt="Latest release"></a>
  <a href="https://github.com/PanPeryskop/Burrow-Mobile/actions/workflows/check.yml"><img src="https://img.shields.io/github/actions/workflow/status/PanPeryskop/Burrow-Mobile/check.yml?branch=main&style=flat-square&label=tests" alt="Tests"></a>
  <img src="https://img.shields.io/badge/Android-10%20and%20newer-555?style=flat-square" alt="Android 10 and newer">
  <a href="LICENSE"><img src="https://img.shields.io/github/license/PanPeryskop/Burrow-Mobile?style=flat-square&color=555" alt="MIT License"></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#a-server-went-down-and-you-are-not-at-home">Alerts</a> ·
  <a href="#install">Install</a> ·
  <a href="#bring-your-servers">Bring your servers</a> ·
  <a href="#your-data">Your data</a> ·
  <a href="#build-it-yourself">Build it yourself</a>
</p>

<br>

<p align="center">
  <img src="docs/images/home.webp" width="31%" alt="The list of servers, each with its own shape and colour">
  <img src="docs/images/terminal.webp" width="31%" alt="A command is typed in a terminal and shows running services and recent requests. Keys for Ctrl, Esc and arrows are above the keyboard">
  <img src="docs/images/server.webp" width="31%" alt="Load, memory and disk of one server">
</p>

## Features

<table>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/terminal.svg" width="24" height="24" alt=""></td>
    <td><b>Terminals</b></td>
    <td>Fast, with keys the phone keyboard lacks, an arrow pad, pinch to zoom, search, snippets and suggestions. They stay connected when you leave the app</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/persistent.svg" width="24" height="24" alt=""></td>
    <td><b>Persistent terminals</b></td>
    <td>Run on the server in tmux, so nothing is lost when the train enters a tunnel</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/bell.svg" width="24" height="24" alt=""></td>
    <td><b>Alerts</b></td>
    <td>A notification when a server goes down, a service stops, a disk fills up or a certificate is about to end, with <b>Restart</b> and <b>Logs</b> right in it</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/deploy.svg" width="24" height="24" alt=""></td>
    <td><b>Apps</b></td>
    <td>Status, logs, restart and rollback of apps deployed with Burrow on the computer</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/files.svg" width="24" height="24" alt=""></td>
    <td><b>Files</b></td>
    <td>Browse, edit, download, upload, share to a server from any app</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/tunnel.svg" width="24" height="24" alt=""></td>
    <td><b>Tunnels</b></td>
    <td>Open a web panel hidden behind a server in the browser of the phone</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/services.svg" width="24" height="24" alt=""></td>
    <td><b>Services</b></td>
    <td>What pm2, Docker and systemd run, with live logs, restart and stop</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/shield.svg" width="24" height="24" alt=""></td>
    <td><b>Security</b></td>
    <td>Firewall, root login, fail2ban, updates and keys, each with a button that fixes it</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/snippet.svg" width="24" height="24" alt=""></td>
    <td><b>Many servers</b></td>
    <td>One command or one scenario on several servers, with the same answers grouped</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/state.svg" width="24" height="24" alt=""></td>
    <td><b>Databases</b></td>
    <td>Tables and rows of PostgreSQL and MySQL, only for reading</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/backup.svg" width="24" height="24" alt=""></td>
    <td><b>Backups</b></td>
    <td>Copy a database or a folder to the phone, and put it back</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/sync.svg" width="24" height="24" alt=""></td>
    <td><b>Sync</b></td>
    <td>The same servers and keys as on your computers, straight over Wi-Fi or through a shared folder</td>
  </tr>
  <tr>
    <td width="48" align="center"><img src="docs/images/icons/phone.svg" width="24" height="24" alt=""></td>
    <td><b>Widget and shortcuts</b></td>
    <td>See if everything is fine without opening the app. Hold the icon to jump into a terminal</td>
  </tr>
</table>

## A server went down and you are not at home

<table>
  <tr>
    <td width="62%" valign="middle">
      <p><b>1. The phone tells you.</b><br>The notification says what broke: nginx stopped on web-1.</p>
      <p><b>2. Tap Restart.</b><br>Right in the notification or in the app. From the notification the phone asks you to unlock it first.</p>
      <p><b>3. Still wrong? Open Logs.</b><br>You see the last lines, and an app deployed with Burrow goes back to its previous version with one button.</p>
    </td>
    <td width="38%" align="center"><img src="docs/images/watch.webp" width="270" alt="nginx stopped on web-1. After a tap on Restart all 8 servers are fine again"></td>
  </tr>
</table>

> [!NOTE]
> Checks run about every 15 minutes, because Android does not allow more often in the background. To save the battery it can also wait longer. This is a quick look from your phone, not a replacement for monitoring that never sleeps.

## Install

Android 10 or newer, 64-bit. Download [Burrow-android.apk](https://github.com/PanPeryskop/Burrow-Mobile/releases/latest/download/Burrow-android.apk) and open it on the phone. Android asks once if it may install apps from your browser.

Older versions and checksums are on the [Releases](https://github.com/PanPeryskop/Burrow-Mobile/releases) page.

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

## License

[MIT](LICENSE). Fonts, icons and libraries have their own licenses, listed in the app under **Settings > Licenses** and in [licenses](licenses).
