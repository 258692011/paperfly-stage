<div align="center">

# PaperFly Stage · 纸飞工作台

<p><a href="README.md">简体中文</a> &nbsp;·&nbsp; <strong>English</strong></p>

**A multi-app workspace for Android phones, tablets and external displays**

Pin a lecture above your notes, drag a passage from the browser into a document, or arrange windows on an external display.

<p>
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/v/release/businiaoyo/paperfly-stage?style=flat-square&label=Latest%20Release&color=1b2029" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-10%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/No_Root-Wireless_ADB_%2F_Shizuku-4b5563?style=flat-square" alt="No Root Required" />
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/downloads/businiaoyo/paperfly-stage/total?style=flat-square&label=Downloads&color=2563eb" alt="Total Downloads" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MITNC--1.0-dc2626?style=flat-square" alt="License: MITNC-1.0" />
  </a>
</p>

<p>
  <strong><a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">Download Latest Android APK</a></strong>
  &nbsp;·&nbsp;
  <a href="#phone-portrait-mode">Phone Portrait Mode</a>
  &nbsp;·&nbsp;
  <a href="#multitasking-layouts">12 Multitasking Layouts</a>
  &nbsp;·&nbsp;
  <a href="#get-started-in-3-steps">Get Started in 3 Steps</a>
  &nbsp;·&nbsp;
  <a href="#compatibility--updates">Compatibility</a>
</p>

<br />

<img src="docs/screens/default.webp" alt="PaperFly Stage default interface" width="92%" />

<sub>1.x layout example on Xiaomi Pad 7S Pro · Live card rail on the left, full-size primary app on the right, and a bottom Dock for quick switching and adding apps</sub>

</div>

<br />

## Upgrading to 2.1.0

**Keep 1.x or 2.0.3 installed.** Download the APK from [GitHub Releases](https://github.com/businiaoyo/paperfly-stage/releases/latest) or [Gitee Releases](https://gitee.com/judydragon/paperfly-stage/releases/latest), choose **Update** and reactivate when prompted. Your saved app sets and settings migrate on first launch. Future updates will follow the 2.x series.

> [!WARNING]
> This major update may crash or have display, input or activation issues on some devices. Save your work first. If you rely on the app for work or school, consider waiting. Version 1.x cannot read the upgraded settings. Data from the earlier standalone preview (package ending in `.v2`) stays separate.

## What’s new in 2.0

Open the workspace menu and select **切换模式** to switch layouts. The Chinese labels below match the app.

| Mode | Try it |
| --- | --- |
| 台前调度 · Stage | Tap a card to bring it forward. Drag it into the main area to split the view. |
| 多任务平铺 · Tiles | Use two to four apps side by side and drag the dividers to resize them. |
| 连排分屏 · Ribbon | Scroll through a row of windows. Landscape mode also supports a vertical stack. |
| 全景屏 · Panorama | Arrange three apps across a larger workspace and bring the one you need into view. |
| PC 多窗口 · Desktop | Resize windows, pin an app to the taskbar, or keep a reference window on top. |
| 无限屏 · Infinite canvas | Choose **拼装** to keep just the useful area of a window. **还原窗** restores the full view. |
| 怀旧服 · Classic | Choose **钉视频** to keep a video above the app you are using. |

**Drag and drop.** Press and hold supported text or images, then drag to another app. Use the shelf to collect items temporarily. It clears when you exit the workspace.

**External displays.** Choose **扩展大屏** on compatible devices. Your phone or tablet can serve as a trackpad and keyboard. Available resolutions and refresh rates depend on the hardware.

The screenshots below illustrate layouts from 1.x. Some controls have moved in 2.0.

## Tablet workspace

The default rail lets you monitor background apps at a glance. When writing, reading, or watching videos in landscape, shrink the rail to **Compact** or **Icons-Only** to give the primary app more room.

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/compact.webp"><img src="docs/screens/compact.webp" alt="Compact rail" /></a><br />
      <sub><strong>Compact Rail</strong> · Slimmer previews to widen the main stage</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/icons.webp"><img src="docs/screens/icons.webp" alt="Icons-only rail" /></a><br />
      <sub><strong>Icons-Only Rail</strong> · Quick app icons only for maximum viewport width</sub>
    </td>
  </tr>
</table>

The Dock can be hidden or set to auto-hide, and frequently used toggles (**Keep Rail Active**, **Workbench Fullscreen**, **Multitasking**, **Multi-Finger Gestures**) are persisted globally. Turning off **Keep Rail Active** pauses background rail cards while retaining their last real frame, resuming instantly on tap.

<div align="center">
  <a href="docs/screens/hide-dock.webp"><img src="docs/screens/hide-dock.webp" alt="Hidden Dock mode" width="90%" /></a><br />
  <sub>Immersive main stage with the Dock hidden</sub>
</div>

---

## Phone Portrait Mode

On narrow screens such as phones in portrait orientation, PaperFly Stage automatically switches to a **top horizontal card rail**, eliminating cramped side-by-side layouts:

- **Full-Width 1:1 Main View**: The primary app fills the entire screen width, and extends all the way to the bottom when the Dock is hidden with virtually zero wasted space.
- **Intuitive One-Handed Gestures**: Swipe horizontally across the top rail to browse cards, **tap to swap seamlessly**, **drag downward into the main stage for top/bottom split-screen**, and **swipe upward to dismiss a card**. A compact `···` menu pill sits centered along the top edge of the main card.
- **Move the rail.** In Stage mode, open the workspace menu and choose **应用栏 → 方向** to position the rail at the top, bottom, left or right.

<div align="center">
<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-full.webp"><img src="docs/screens/phone-top-rail-full.webp" alt="Phone portrait mode with Dock hidden" width="300" /></a><br />
      <sub><strong>Hidden Dock · Full Vertical Canvas</strong></sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-dock.webp"><img src="docs/screens/phone-top-rail-dock.webp" alt="Phone portrait mode with Dock" width="300" /></a><br />
      <sub><strong>With Dock · Live Multi-Card Previews</strong></sub>
    </td>
  </tr>
</table>
</div>

---

## Use Multiple Apps Together on the Main Stage

- **Drag to Split-Screen**: Drag any side or top rail card directly onto the main stage to form a split-screen group, and drag the divider handle to resize both live surfaces in real time. Switching to another app moves the entire split group back to the rail together.
- **Freeform Windows**: Switch to Freeform mode to move, resize, and cascade multiple app windows just like on a desktop OS.
- **Borderless Portrait-Locked Apps**: In landscape, portrait-locked apps automatically center in a clean `9:16` / `3:4` rounded window. Long-press an app icon in the Dock to switch between 4 aspect ratios and 3 content-size presets anytime.
- **Automatic Cross-App Handoff**: When tapping a link inside one app launches another app already present in your workspace, the target task stays in its display and smoothly swaps onto the main stage while the previous app moves to the rail.

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/split.webp"><img src="docs/screens/split.webp" alt="Side-by-side split screen" /></a><br />
      <sub><strong>Side-by-Side Split</strong> · Drag into the main stage to group</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/split-resized.webp"><img src="docs/screens/split-resized.webp" alt="Live split-screen resizing" /></a><br />
      <sub><strong>Live Resizing</strong> · Both windows follow the divider in real time</sub>
    </td>
  </tr>
</table>

<div align="center">
  <a href="docs/screens/freeform.webp"><img src="docs/screens/freeform.webp" alt="Freeform window layout" width="90%" /></a><br />
  <sub>Freeform mode · Move and resize multiple apps independently</sub>
</div>

---

## Multitasking Layouts

Choose **切换模式 → 多任务平铺** in the workspace menu. Use the layout button on the right side of the Dock to switch between **12 grid layouts** spanning 2, 3, or 4 windows in a single tap.

<table>
  <tr>
    <td align="center" width="33%"><a href="docs/screens/two-columns.webp"><img src="docs/screens/two-columns.webp" alt="2-Column Split" /></a><br /><sub>2-Column Split</sub></td>
    <td align="center" width="33%"><a href="docs/screens/three-left.webp"><img src="docs/screens/three-left.webp" alt="1 Left, 2 Right" /></a><br /><sub>1 Left, 2 Right</sub></td>
    <td align="center" width="33%"><a href="docs/screens/four-grid.webp"><img src="docs/screens/four-grid.webp" alt="2×2 Grid" /></a><br /><sub>2×2 Grid</sub></td>
  </tr>
</table>

<details>
<summary><strong>Expand to view all 12 multitasking layouts</strong> (click any image to enlarge)</summary>

<br />

| 2-Column Split | 2-Row Split |
| :---: | :---: |
| [![2-Column Split](docs/screens/two-columns.webp)](docs/screens/two-columns.webp) | [![2-Row Split](docs/screens/two-rows.webp)](docs/screens/two-rows.webp) |

| 1 Left, 2 Right | 2 Left, 1 Right | 3 Columns |
| :---: | :---: | :---: |
| [![1 Left, 2 Right](docs/screens/three-left.webp)](docs/screens/three-left.webp) | [![2 Left, 1 Right](docs/screens/three-right.webp)](docs/screens/three-right.webp) | [![3 Columns](docs/screens/three-columns.webp)](docs/screens/three-columns.webp) |

| 1 Top, 2 Bottom | 2 Top, 1 Bottom | 2×2 Grid |
| :---: | :---: | :---: |
| [![1 Top, 2 Bottom](docs/screens/three-top.webp)](docs/screens/three-top.webp) | [![2 Top, 1 Bottom](docs/screens/three-bottom.webp)](docs/screens/three-bottom.webp) | [![2×2 Grid](docs/screens/four-grid.webp)](docs/screens/four-grid.webp) |

| 3 Top, 1 Bottom | 1 Top, 3 Bottom | 1 Left, 3 Right | 3 Left, 1 Right |
| :---: | :---: | :---: | :---: |
| [![3 Top, 1 Bottom](docs/screens/four-top-three.webp)](docs/screens/four-top-three.webp) | [![1 Top, 3 Bottom](docs/screens/four-bottom-three.webp)](docs/screens/four-bottom-three.webp) | [![1 Left, 3 Right](docs/screens/four-right-three.webp)](docs/screens/four-right-three.webp) | [![3 Left, 1 Right](docs/screens/four-left-three.webp)](docs/screens/four-left-three.webp) |

</details>

---

## App Sets & Home Screen Shortcuts

Save apps you frequently use together (for example, Video + Notes + Chat) as an App Set. Next time, tap once on the home screen to launch the entire workspace, or pin your favorite App Sets as home screen shortcuts.

<div align="center">
  <a href="docs/screens/combinations.webp"><img src="docs/screens/combinations.webp" alt="App Sets and home screen" width="90%" /></a><br />
  <sub>The home screen displays your last active workspace alongside saved App Sets</sub>
</div>

---

## Get Started in 3 Steps

1. Install the latest `OpenWorkbench-*-public-debug.apk` from [GitHub Releases](https://github.com/businiaoyo/paperfly-stage/releases/latest).
2. On **Android 11 or later**, start wireless pairing in the app, open **Developer options → Wireless debugging → Pair device with pairing code**, and enter the six-digit code in the pairing notification. On **Android 10**, use USB or Shizuku.
3. Once connected, add an app or open a saved app set. Reactivate after an update or device reboot if prompted.

**Other activation options** include [macOS USB](scripts/activate-usb.command) and [Windows USB](scripts/activate-usb.bat) with [PowerShell](scripts/activate-usb.ps1). Install ADB first and keep both Windows files together. Primary users can also use Shizuku 13+ started through ADB. Root activation requires Android 14 or later and an existing root manager.

On Xiaomi and Redmi devices, check **USB debugging (Security settings)** if the app displays a window but touch input fails. On Honor or Huawei devices, check **Allow ADB debugging in charging only mode**.

## Compatibility & Updates

App behavior varies by device, Android version and app. Some protected video and secure screens may remain blank. On supported builds, use **帮助与设置 → 软件更新** to check for updates. [Report a problem](https://github.com/businiaoyo/paperfly-stage/issues/new/choose) with your device, system version, workspace mode and steps to reproduce.

Official builds with daily update reminders use Cloudflare to fetch public release metadata, with direct fallback to the release hosts. We use aggregate request counts only. We do not generate tracking IDs, store IP addresses for analytics or send separate analytics requests. Disable daily checks under **帮助与设置 → 软件更新**. [Update privacy details (Chinese)](docs/github-update.md#自动查新与隐私).

## Building from Source & Project Structure

Stable releases are tagged on `main`. Use `dev` for ongoing development. See the [architecture](docs/architecture.md) and [contributor guide](AGENTS.md).

Ensure **JDK 17** and **Android SDK Platform 34** are installed with `ANDROID_HOME` set, then run from the repository root:

```sh
python3 scripts/check-architecture.py
./gradlew :app:testDebugUnitTest :wireless-adb:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

The built APK is output to `app/build/outputs/apk/debug/app-debug.apk`.

| Key Entry Point | Responsibility |
| --- | --- |
| [`model`](app/src/main/java/cn/paperfly/workbench/model) · [`data`](app/src/main/java/cn/paperfly/workbench/data) | Pure Java configuration model, stable identities, draft & saved App Set persistence, and schema migrations |
| [`StageLayout.java`](app/src/main/java/cn/paperfly/workbench/StageLayout.java) · [`CardSession.java`](app/src/main/java/cn/paperfly/workbench/CardSession.java) | Workspace geometry rules (side rail / phone top rail / split-screen), card ownership, focus, merging, and splitting |
| [`WorkbenchService.java`](app/src/main/java/cn/paperfly/workbench/WorkbenchService.java) | Virtual display lifecycle management, task ownership verification, and ordered input dispatch |
| [`third_party/libadb-android-bc`](third_party/libadb-android-bc/UPSTREAM.md) | On-device Wireless ADB pairing, connection, and protocol unit tests (including upstream version and license notices) |

---

## License

First-party source code and documentation in this repository are licensed under the **[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)** (`SPDX-License-Identifier: LicenseRef-MITNC-1.0`), a source-available license (not OSI Open Source). Anyone other than an Excluded Party defined in the license (Anthropic, its affiliates, and its automated systems) may freely use, copy, modify, distribute, and sell the Work under MIT-style terms.

Third-party components under `third_party/` and `app/src/main/assets/` remain under their respective original open-source licenses (such as Apache-2.0, BSD-3-Clause, and MIT).
