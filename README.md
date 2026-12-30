# LiteBox

A touch-first Alpine Linux desktop for Android. The app bundles a Linux filesystem, Android builds of PRoot and its loader, and a local RFB viewer. No root, separate Termux installation, VNC app or login is needed.

> **PRoot is not a security sandbox. Do not run untrusted code.** The desktop runs under LiteBox's Android identity. PRoot translates paths and system calls and does not provide a separate kernel, container security boundary or hard memory limit.

## Install on a phone

1. Open [LiteBox Android builds](https://github.com/Arjun2006-pro/Litebox/actions/workflows/build.yml). Open a successful build and download **LiteBox-arm64** for a 64-bit ARM phone or **LiteBox-armv7** for a 32-bit ARM Android system. GitHub requires sign-in for workflow artifacts.
2. Extract the downloaded ZIP and open its APK. These are debug builds for testing. Use Android 7.0 or newer. Android may reject an incompatible ABI before LiteBox opens.
3. Read the first-use notice. Tap **Start Sandbox** and allow notifications to see a stop action. The first launch extracts the included Alpine image to private app storage. Allow at least 1 GB free and keep LiteBox in the foreground.
4. The desktop opens in landscape. Use **Apps** to open File Manager, Text Editor, NetSurf or Terminal. The Documents folder persists across sessions. Save your work before leaving. **Stop**, the Android Back confirmation, the notification action or leaving LiteBox ends the session. No service keeps it running.

**Reset Alpine** erases all guest files and optional packages after confirmation. Uninstalling the app also removes them. Automated builds use temporary debug signing keys. An update signed with a different key cannot be installed over an earlier build. Do not uninstall a build with files you still need.

## Controls

| Gesture or control | Effect |
| --- | --- |
| Tap, hold, drag | Left click, right click, drag with the left button |
| Two fingers up or down | Scroll the window under the pointer in the fitted view |
| Zoom and Fit | Magnify around the last tap or return to the whole desktop. Pan with two fingers while zoomed or when the keyboard crops the desktop |
| Trackpad | Relative movement. Double-tap and drag to hold the left button |
| Keyboard | Open or hide the Android keyboard |
| Ctrl and Alt | Toggle modifiers for subsequent keystrokes. Tap again to release |
| Esc and Tab | Send the corresponding X key |
| Minus and Tools | Collapse or restore the horizontally scrollable toolbar |
| Physical mouse and keyboard | Forward button masks, wheel events, text and navigation keys |

## Memory and disks

IceWM at 1280 × 720 is the default for 2–4 GB devices. Xvnc runs at 24-bit depth. The client requests 16-bit RGB565 pixels and decodes only changed rectangles in 24-row stripes into one bitmap. The bitmap uses about 1.8 MiB at 720p and 4 MiB at 1080p. The framebuffer in Linux and Android's display buffers occupy additional memory. Memory-pressure callbacks release the bitmap and request a fresh frame. The Android code does not allocate a bitmap per frame.

The APK size check excludes the compressed Linux asset. Alpine includes IceWM, PCManFM, Mousepad, NetSurf, XTerm, fonts and Xvnc, so a complete APK is significantly larger than 30 MB. Each APK contains a single ABI. XFCE and LXQt are optional and require a network connection for the initial package installation. They consume more memory. For offline use start with IceWM. Browsing remote sites and fetching new packages require network access.

## Build from source

The main workflow assembles each ABI on Ubuntu. It checks signed Termux package indexes with the keyring at a fixed source revision, verifies individual package hashes, and includes only the PRoot executables and supporting native libraries. The Android NDK builds the process-group launcher. An Alpine 3.22 container supplies the mini root filesystem. Package versions are recorded inside the APK in `assets/installed.txt` and `assets/native.txt`. Upstream repositories can change between clean builds. Refresh the cache key to force a rebuild.

Local builds require Linux x86-64, Docker with ARM binfmt/QEMU support, Python 3, gpgv, curl, dpkg-deb, patchelf, binutils, Android SDK 35, NDK, JDK 17 or 21 and Gradle 8.10.2. Set `ANDROID_HOME` and `ANDROID_NDK_HOME` to the installed SDK and NDK. From the repository root run the following.

```sh
bash tools/runtime.sh arm64
gradle -PliteboxAbi=arm64 :app:testDebugUnitTest :app:assembleDebug
```

Use `armv7` in both commands for 32-bit ARM. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The Gradle project targets API 34 with minSdk 24. The build fails if native files or the image are missing. Generated runtime files, signing keys and build outputs stay outside source control.

## Runtime and display

- `RootFs.kt` streams the image into a staging directory, validates names, restores permissions, creates symlinks last and atomically renames a complete installation. Measurement and reset use lstat to avoid following guest links.
- `SandboxManager.kt` owns the process, notification and connection. It creates a new process group using `tools/session.c`, starts the PRoot loader from Android's installed native library directory and sends a small set of launcher commands over stdin. The guest shell never evaluates text from the launcher as shell code.
- `guest/session.sh` starts Xvnc with Xauthority and disables TCP listening for X11 and VNC. The Android client connects to a filesystem Unix socket in app-private storage. The RFB connection uses no password, so **do not expose it on a network socket**.
- `Rfb.kt` implements RFB 3.8, raw rectangles, incremental updates, keysyms and pointer masks. `DesktopView.kt` scales onto a SurfaceView and maps touch or physical input into desktop coordinates. `MainActivity.kt` supplies the Compose shell.

Xvnc combines an X server and framebuffer exporter in a single process. This avoids a separate Xvfb capture daemon and requires no Wayland compositor. Xvfb alone does not stream its framebuffer to an Android X11 client. This implementation uses standard local RFB, independent of the Termux:X11 protocol.

### Change the display

Implement `DisplayBridge` and provide the factory to `SandboxManager`. A bridge calls `FrameSink.resize`, `pixels` and `present` and implements refresh, keyboard, pointer and close. For an Android-hosted X server, replace Xvnc startup in the guest, bind an app-private X11 socket into the runtime and point the guest DISPLAY at it. A renderer owning its own Surface can replace ScreenBuffer directly. For a Wayland implementation, launch a headless compositor plus a private RFB exporter and keep the existing viewer if it supports Raw and local sockets.

### Change the Linux runtime or distribution

Implement `LinuxRuntime.start` for another backend. Return a process with stdin for the allowlisted launch commands and a readiness line on stdout. Keep the stop and child-process cleanup contract. A future chroot backend requires explicit device privileges and its own mount cleanup. LiteBox never requests root.

For Debian or Ubuntu, change the container image and package installation in `tools/runtime.sh` and `guest/install.sh`, map packages and desktop commands to that release, replace apk-based optional installs, and preserve each architecture's dynamic loader and symlinks. Use a distinct installation directory and version marker in RootFs so existing Alpine data cannot be overwritten. Keep the framebuffer socket, launcher protocol and smoke tests aligned.

## Verification and limitations

The runtime check opens PCManFM and Mousepad under Xvnc with each target architecture. JVM tests cover frame decoding, pointer bounds, key events and archive-path validation. The build verifies the APK signature, native libraries, required guest binaries and size. A separate workflow uses an x86-64 emulator-only image on Android 14 to exercise first boot and cleanup. Emulator results do not establish compatibility with a particular phone's kernel or vendor process limits.

PRoot requires Android to permit tracing its own child processes. Vendor restrictions can prevent startup. No hard RAM limit, background sessions, host shared-storage mounts, audio forwarding or clipboard sharing are implemented. For a failed optional desktop download, select IceWM in settings and check connectivity before retrying.

## Component sources

The Android and Linux tools retain their upstream licenses. See [PRoot](https://github.com/termux/proot), [Android package recipes and licenses](https://github.com/termux/termux-packages), [Alpine package sources](https://gitlab.alpinelinux.org/alpine/aports/-/tree/3.22-stable), [TigerVNC](https://github.com/TigerVNC/tigervnc), [IceWM](https://github.com/ice-wm/icewm), [PCManFM](https://github.com/lxde/pcmanfm), [Mousepad](https://gitlab.xfce.org/apps/mousepad) and [NetSurf](https://www.netsurf-browser.org/). Review component licenses and corresponding-source requirements before redistributing binaries.
