# APK Explorer & Editor (AEE)

![AEE](app/src/main/res/mipmap-xxxhdpi/ic_launcher.png?raw=true)

[![](https://img.shields.io/badge/APK%20Explorer%20&%20Editor%20(AEE)-v0.36-green)](https://github.com/apk-editor/APK-Explorer-Editor/releases)
![](https://img.shields.io/github/downloads/apk-editor/APK-Explorer-Editor/total)
![](https://img.shields.io/github/languages/top/apk-editor/APK-Explorer-Editor)
![](https://img.shields.io/github/contributors/apk-editor/APK-Explorer-Editor)
![](https://img.shields.io/github/license/apk-editor/APK-Explorer-Editor)

### APK Explorer & Editor, an open-source tool to explore the contents of an installed APK, is strictly made with an aim to inspect an installed APK file.

## Features
AEE currently supports the following tasks
* Explore an installed application or APK file picked from the device storage and navigate through its contents.
* Save/export individual resource files such as icon, fonts, graphics, binary XML files, etc to device storage.
* Export and easily manage (install, share etc.) APK's/Split APK's into device storage.
* Includes a feature-rich APK/Split APK/App bundle installer (easily pick and install files from device storage)
* Edit text/binary XML files using an in-built text/XML editor (still, a bit buggy when working with too huge APK's).
* Delete or replaces resources.
* Assemble modified smali files into new classes (.dex).
* Decode and view the contents of "resources.arsc".
* Create signed APK's/App Bundles after the above-mentioned processes.
* Resign APK's/bundles with AEE custom key.
* A lot more...

## Download
[<img src="https://play.google.com/intl/en_us/badges/images/generic/en-play-badge.png"
     alt="" height="80">](https://play.google.com/store/apps/details?id=com.apk.explorer)
[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png"
               alt=""
               height="80">](https://f-droid.org/packages/com.apk.editor/)
[<img src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png"
          alt=""
          height="80">](https://apt.izzysoft.de/fdroid/index/apk/com.apk.editor)
[<img src="https://i.ibb.co/q0mdc4Z/get-it-on-github.png"
                    alt="" height="80">](https://github.com/apk-editor/APK-Explorer-Editor/releases)

## Support
[<img src="https://github.com/SmartPack/SmartPack.github.io/blob/master/assets/pic006.png?raw=true"
     alt=""
     height="80">](https://t.me/apkexplorer)

## Credits
A list of people who contributed to this project is available [here](Credits.md).

## Translations
Please help me to translate this application via [POEditor](https://poeditor.com/join/project?hash=QztabxONOp). You may also translate after downloading the original language string available [here](app/src/main/res/values/strings.xml).

## License

    Copyright (C) 2021-2026 APK Explorer & Editor <apkeditor@protonmail.com>

    APK Explorer & Editor (AEE) is a free softwares: you can redistribute it and/or
    modify it under the terms of the GNU General Public License as published by the
    Free Software Foundation, either version 3 of the License, or (at
    your option) any later version.

    APK Explorer & Editor is distributed in the hope that it will be useful, but
    WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
    FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
    for more details.

    You should have received a copy of the GNU General Public License along
    with APK Explorer & Editor. If not, see <http://www.gnu.org/licenses/>.

---
# APK Explorer 404
A fork of [APK Explorer & Editor](https://github.com/apk-editor/APK-Explorer-Editor) by Sunil Paul Mathew and contributors, licensed GPL-3.0 (see LICENSE and Credits.md). This fork keeps that license.

Changes: new name, icon and package (`com.scripting404.apkexplorer`); accent colors and AMOLED black in Settings; an MCP server in Settings so an AI client can read and write files, edit zips and APKs, sign, and run shell commands through Shizuku, with a live view of what it does (`mcp/` holds the Cloudflare Worker; deploy with `bash mcp/deploy.sh`).

## Connecting AI clients
Run `bash mcp/deploy.sh`. It prints two URLs:
- **Phone app URL** (with `?key=`): paste into Settings, MCP URL, then start the MCP service.
- **AI connector URL** (`.../mcp`, no key): add it as a remote MCP / custom connector in Claude, Gemini, ChatGPT or any MCP client. The client opens a page asking for a 6-digit code. The code appears as a notification on the phone (and in the app); type it on the page and press Enter. Five wrong codes lock the request, and **Deny** in the notification cancels it.

The worker implements OAuth 2.1 (discovery, Dynamic Client Registration, PKCE S256, refresh tokens) over Streamable HTTP. Access tokens last 8 hours, refresh tokens 180 days. Delete `~/.apkx_token` and redeploy to revoke every connection.

## Scanning tools (phone_scan_*, phone_lib_*)
`src` is a phone path, an https URL (read with HTTP ranges, nothing is saved) or `app:com.package`.
- `scan_apk`: one-call report (manifest, risks, libraries, native libs, packages, obfuscation hint)
- `scan_manifest`, `scan_libs`, `scan_secrets` (URLs, IPs, API keys, tokens)
- `scan_dex`: Java-like class outlines straight from DEX (`filter` = package or class)
- `lib_search`, `lib_info`, `lib_source`: look up a Maven library and read its source code without downloading it
