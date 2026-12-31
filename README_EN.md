<div align="center">

<h1><img src="docs/showcase/mark.png" width="40" align="absmiddle" alt="" /> PaperFly Stage 2.0</h1>

A free multi-window workspace for Android phones, tablets, and external displays.

<p>
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest"><img src="https://img.shields.io/github/v/release/businiaoyo/paperfly-stage?style=flat-square&label=Latest&color=1b2029" alt="Latest release" /></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/No_Root-ADB_%2F_Shizuku-4b5563?style=flat-square" alt="No root required" />
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest"><img src="https://img.shields.io/github/downloads/businiaoyo/paperfly-stage/total?style=flat-square&label=Downloads&color=2563eb" alt="GitHub downloads" /></a>
</p>

[2.0 Demo Video](https://www.bilibili.com/video/BV1kn2GzgECa/) · [GitHub APK](https://github.com/businiaoyo/paperfly-stage/releases/latest) · [Gitee APK](https://gitee.com/judydragon/paperfly-stage/releases/latest) · [Setup](#installation-and-activation) · [简体中文](README.md)

<br />

![Overview of all seven PaperFly Stage 2.0 modes on a phone and tablet](docs/showcase/overview.gif)

<sub>All animations below are simulated based on 2.1.0 UI and interactions.</sub>

</div>

**Stage** and **Tiling** (the 4-way split) from 1.0 are still here and more polished. Version 2.0 adds five new modes — **Ribbon, Panorama, PC Windows, Infinite Canvas, and Classic** — along with a customizable floating capsule, cross-window drag and drop, and an external display trackpad. Every mode works on both phones and tablets.

To switch modes at any time, pull out the floating capsule from the screen edge, open the main menu, and tap the current mode name at the top.

<details>
<summary>All 12 Tiling layouts (including the 4-way grid)</summary>

<br />

Switch to **Tiling (多任务平铺)** to open the default 2×2 grid. Tap **+** in any empty slot to add an app, drag dividers to resize panes, or use the layout picker when you only want two or three apps on screen:

![Twelve tiling layouts covering two, three, and four windows](docs/showcase/layouts.png)

</details>

## Stage

The classic side-rail + primary-window layout from 1.0 remains the everyday default.

By default on Android 11+, apps moved to the sidebar pause in place to save battery and avoid heat (Android 10 keeps them active). If you want a specific video or monitor app to stay live in the rail, long-press its card and tap the **lightning bolt** — other cards stay paused. You can also turn on **应用栏活跃** in the menu to keep the whole rail running, though keeping apps active uses more power and depends on the player app.

![Moving a video to the sidebar pauses it by default; long-pressing its card and tapping the lightning bolt resumes playback individually](docs/showcase/stage.gif)

- **Flexible rail layout**: Place the rail on the left, right, top, or bottom, or hide it completely (portrait phones default to the top rail). Switch from 3D tilt to flat cards if you prefer easier reading, and drag the curved handle at the bottom-left of the main window to resize the rail.
- **Blank password screens**: Android blocks virtual displays from rendering secure password views. On Android 11+, tap **切回原屏** to briefly bring the app back to the physical screen and finish signing in.

Video timestamps (Chinese): [Sidebar playback test (00:28)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=28) · [Return to device screen (01:16)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=76) · [Rail customization (01:36)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=96)

## Ribbon

Line apps up in a horizontal strip extending past the screen edge so the active window stays wide, and tap the peeking edge of a neighboring app to glide over to it. There is no fixed window cap beyond what your hardware and apps can handle, and with three or more apps you can adjust each window's width independently. In landscape, **整理连排** also lets you stack the strip vertically.

For side-by-side reading or comparing two pages, align two windows fully in view and tap the divider between them to toggle **同步滑动** (synced scroll) or **同步点击** (synced tap). With synced scroll on, dragging with one finger moves both panes together, while two fingers adjust a single pane on its own.

![Tapping a peeking window edge in Ribbon and enabling synced scrolling on the divider](docs/showcase/ribbon.gif)

> Synced controls require both apps to run under the same Android user. Synced tap requires Android 11+ and pauses automatically while the keyboard is open.

Video timestamps: [Per-window width (02:16)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=136) · [Synced scroll & tap (02:37)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=157)

## Panorama

Built for bouncing between three apps without feeling cramped. On a landscape tablet, choose **全景排布 → 左二右一** to see all three windows together. Tap either small pane on the left to zoom it into focus, and tap the peeking strip on the right to step back out to the full three-app view.

![Panorama left-two-right-one layout zooming into a small window and returning to all three](docs/showcase/panorama.gif)

Video timestamp: [Switching across three apps (02:55)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=175)

## PC Windows & Infinite Canvas

![Left: PC Windows switching Notes to a 9:16 portrait window; Right: Infinite Canvas pinch-to-zoom and partial window cropping](docs/showcase/pc-infinite.gif)

- **PC Windows** ([03:08](https://www.bilibili.com/video/BV1kn2GzgECa/?t=188)): Familiar desktop windowing with draggable title bars, corner resizing, desktop shortcuts, and a bottom taskbar. In development builds, choose a compact, standard, or tall taskbar under Start → Desktop settings → Taskbar height. Open the title bar's three-dot menu to snap an app to phone-friendly ratios like `9:16` or `3:4`, lock aspect ratio, or pin a window on top. Useful on a tablet by itself and especially natural on an external monitor.
- **Infinite Canvas** ([03:39](https://www.bilibili.com/video/BV1kn2GzgECa/?t=219)): A zoomable, pannable workspace with a corner minimap. Pinch out to inspect apps placed off-screen, or open a window's `··· → 拼装` menu to crop and keep only the part of an app you actually need (use **还原窗** to restore it). Honestly, this mode was originally built with AR glasses in mind — feel free to experiment with it on phones and tablets.

## On Portrait Phones

Everything in 2.0 also runs on phones. In portrait orientation, these three modes tend to feel the most natural:

![Three portrait phones showing Ribbon, Stage with top rail, and Classic with a pinned video](docs/showcase/phones.gif)

- **Ribbon** ([04:07](https://www.bilibili.com/video/BV1kn2GzgECa/?t=247)): Keeps your active app nearly full-width while leaving neighboring apps peeking along the left and right edges for one-tap switching.
- **Stage** ([04:28](https://www.bilibili.com/video/BV1kn2GzgECa/?t=268)): Defaults to a horizontal top rail on portrait screens. Tap a card to swap, drag it down to split vertically, or move the rail to the side if you prefer one-handed reach.
- **Classic** ([03:57](https://www.bilibili.com/video/BV1kn2GzgECa/?t=237)): A nod to classic one-handed multitasking, with quick top-bar switching and **钉视频** to keep a video playing at the top while you switch freely between apps below.

**Screen orientation (development build)** — In the main workbench menu, choose **Lock landscape** or **Lock portrait** to keep the workbench in one orientation when switching apps. Your choice persists across restarts. Choose **Auto** to restore the usual rotation behavior.

## Floating Capsule & Cross-Window Drag

![Left: one-tap mode toggle on the floating capsule; Right: dragging a video title into Notes](docs/showcase/capsule-drag.gif)

- **Customizable capsule** ([04:39](https://www.bilibili.com/video/BV1kn2GzgECa/?t=279)): Long-press the edge capsule and release in place to customize up to four shortcuts, docking position, or auto-avoidance. Set the mode button to **一键切换** and pick two modes (such as Stage and Ribbon) to flip the same set of apps back and forth with one tap. In 2.1.0, the bottom Dock can also be set to **跟随胶囊** so both appear and hide together.
- **Cross-window drag and drop** ([05:25](https://www.bilibili.com/video/BV1kn2GzgECa/?t=325)): Long-press selectable text or an image until a floating card appears, drag it onto another window until its border highlights green, and choose paste or share. You can also drop items onto the top **暂存架** (shelf) to use later in the same session. Keep in mind that drag-and-drop depends heavily on what each third-party app exposes to Android — notes and browsers usually work well, while apps like WeChat do not expose readable message text.

## External Display

On devices that support video out, connect a monitor and select **外接显示器 → 扩展大屏**. Paired with **PC Windows**, you get a clean desktop workspace on the big screen.

Even if your monitor isn't a touchscreen, your phone or tablet automatically turns into a tuned trackpad supporting Mac-style **one-finger pointer movement, two-finger scrolling, and three-finger window dragging**. Clicking an input field on the monitor lets you type right from your device's keyboard, and resolution, refresh rate, and gesture behavior can be tuned in settings.

When your phone or tablet forwards mouse input to **PC Windows**, adjust the speed under **外接显示器 → 鼠标速度** (External display → Mouse speed). The default is 50%. For mice that report only coordinates, the pointer gradually covers more distance near the phone’s edges so you can reach all four sides of the monitor. Hovering and dragging follow the same path in both directions. The trackpad has its own sensitivity setting.

![External display running PC Windows while the phone acts as a trackpad with three-finger window dragging](docs/showcase/external-display.gif)

Video timestamps: [External display setup (05:53)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=353) · [Three-finger drag demo (06:39)](https://www.bilibili.com/video/BV1kn2GzgECa/?t=399)

For saved app sets, home screen shortcuts, display resolution settings, and full 2.1.0 details, see the [User Guide](docs/workspace-guide.md) and [What's new in 2.1.0](docs/workspace-guide.md#210-新增操作) (Chinese).

## Installation and Activation

> [!WARNING]
> **Upgrading from 1.x or 2.0.3? Keep the existing app installed and update over it.** Saved sets and preferences migrate automatically on first launch, and you will be prompted to reactivate. Version 1.x cannot read migrated configs, and data from early standalone `.v2` test packages will not merge. Early 2.x builds may still run into crashes or display/input/activation quirks on some devices — back up your work or wait if you rely on it daily.

1. **Install the APK**: Download `OpenWorkbench-*-public-debug.apk` (for example `OpenWorkbench-2.1.0-public-debug.apk`) from Assets on [GitHub Releases](https://github.com/businiaoyo/paperfly-stage/releases/latest) or [Gitee Releases](https://gitee.com/judydragon/paperfly-stage/releases/latest). The source archives cannot be installed.
2. **Activate the service**: On Android 11+, tap **开始首次配对**, open **Developer options → Wireless debugging → Pair device with pairing code**, leave the dialog open, and reply to the PaperFly notification with the 6-digit pairing code. On Android 10, use USB or Shizuku below.
3. **Add apps**: Once connected, tap **+** to launch apps into the workspace. Open the workspace menu and choose **回到主页面** to return to the home screen. Reactivate after reboots or updates when prompted.

<details>
<summary>USB, Shizuku, and Root activation</summary>

- **USB (PC)**: Install ADB, enable USB debugging, connect only the target device, and accept the authorization prompt. On macOS run [activate-usb.command](scripts/activate-usb.command); on Windows place [activate-usb.bat](scripts/activate-usb.bat) and [activate-usb.ps1](scripts/activate-usb.ps1) in the same folder and run the `.bat` file (or copy the PowerShell command from the activation screen into `platform-tools`).
- **Shizuku**: On the primary user, start Shizuku 13+ via ADB, then select Shizuku activation inside PaperFly and grant permission.
- **Root**: Direct root activation or root-started Shizuku requires Android 14+ on the primary Android user.

</details>

<details>
<summary>Troubleshooting: install errors, pairing port, or touch not responding</summary>

- **Install or parse error**: Try the mirror release host and verify the device supports Android 10+ apps. If you hit a signature conflict, check the package source before uninstalling so you don't lose saved sets.
- **Pairing port not found**: Reply to the notification with `<pairing-port> <6-digit-code>`, using the port shown inside the pairing code dialog (not the connection port on the Wireless debugging main page).
- **Display works but touch doesn't**: On Xiaomi / Redmi devices activated via Wireless ADB, USB, or non-root Shizuku, enable **USB debugging (Security settings)**. On Honor / Huawei devices, check **Allow ADB debugging in charging only mode**.

</details>

## Freeware Notice, Updates & Feedback

- **Always free**: PaperFly Stage is completely free. If you see anyone reselling or charging for it, please report them.
- **Updates**: Check for updates in **帮助与设置 → 软件更新** (supports both GitHub and Gitee; daily checks can be turned off). Automatic checks fetch public release metadata via Cloudflare and only track aggregate request counts without device IDs or IP logging — see [Update privacy details (Chinese)](docs/github-update.md#自动查新与隐私).
- **Feedback**: Keyboard, rotation, and protected-window behavior varies across OEMs and apps. Report issues via **帮助与设置 → 意见反馈**, [GitHub Issues](https://github.com/businiaoyo/paperfly-stage/issues/new/choose), or the [2.0 video comments](https://www.bilibili.com/video/BV1kn2GzgECa/). Please include your device model, Android version, workspace mode, and steps to reproduce (removing personal info before posting publicly).

## Build from Source

Stable releases ship from `main` and active work lands on `dev`. Feel free to fork the repository and customize it under the license terms. With JDK 17, Android SDK Platform 34, and `ANDROID_HOME` configured, run from the repository root:

```sh
python3 scripts/check-architecture.py
./gradlew :app:testDebugUnitTest :wireless-adb:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. See [architecture](docs/architecture.md), [contributor guide](AGENTS.md), and [update notes](docs/github-update.md).

<details>
<summary>Source map</summary>

| Path | Responsibility |
| --- | --- |
| [model](app/src/main/java/cn/paperfly/workbench/model) · [data](app/src/main/java/cn/paperfly/workbench/data) | Pure Java configuration model, stable IDs, drafts, saved sets, and migrations |
| [StageLayout.java](app/src/main/java/cn/paperfly/workbench/StageLayout.java) · [CardSession.java](app/src/main/java/cn/paperfly/workbench/CardSession.java) | Stage & rail geometry, split-card grouping, focus, and switching |
| [WorkbenchService.java](app/src/main/java/cn/paperfly/workbench/WorkbenchService.java) | Virtual display lifecycle, task ownership, and input dispatch |
| [libadb-android-bc](third_party/libadb-android-bc/UPSTREAM.md) | Wireless ADB pairing, connections, and upstream license notices |

</details>

## License

First-party source code and documentation are licensed under the [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE) (`SPDX-License-Identifier: LicenseRef-MITNC-1.0`). This is a source-available license outside the OSI Open Source Definition. Except for the Excluded Party defined in the license (Anthropic, its affiliates, and its automated systems), anyone may use, modify, distribute, and sell the work under its terms.

Third-party components in `third_party/` and `app/src/main/assets/` remain under their original licenses.
