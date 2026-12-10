# HyperFPS (LSPosed) v1.51

Per-app FPS unlocker for Xiaomi HyperOS, with an in-app UI.

## New in 1.50 / 1.51 (1.51: Classic style is the default, Liquid glass is optional; fixes)

- Style option (Home > Appearance): Classic (default, solid dark) or Liquid glass. The animated About banner is always on.
- Liquid glass UI: glass cards, floating glass nav bar, animated aurora background that follows your touch (a glass look over soft moving gradients, not a real backdrop blur)
- About page styled like HyperOS "About phone": flowing gradient banner that moves by itself and reacts to touch, plus a facts list
- "What's new" pages shown once after an update (also from About)
- Game monitor: overlay with a tap-to-open game panel (live refresh rate chips, Boost, performance mode, Game DND)
- Session stats with FPS and temperature graphs
- Smart auto profile (Performance / Balanced / Battery from charging, battery level and heat), applied live in the hooked app
- Game DND (priority-only Do Not Disturb while an unlocked app is in front)
- Add all games in one tap, wider game detection
- Home screen widget (master switch, temperature, profile)
- Diagnostics with a copyable report

## Features

- First-run intro, then a requirements check: module active in LSPosed, root access, HyperOS
- Three tabs: Home, Hook Apps (search, All / Games / Enabled filter, per-app settings), About
- Master on/off switch, also as a Quick Settings tile
- Per-app unlock: target FPS (60-165), device spoof (presets or your own custom one, including SoC model), refresh-rate reporting, FPS counter
- Limits: hot (adjustable, optional gradual 120 -> 90 -> 60 steps) and low battery, both overridable per app; optional "ignore limits while charging"; optional notifications
- Profiles: Performance / Balanced / Battery
- Game monitor / real FPS overlay (root): reads the foreground app's SurfaceFlinger layer, plus CPU / GPU / battery temperature
- Root tools: Boost, lock refresh rate (experimental), performance mode with your own commands, "Find" for performance-related settings
- Per-app "Last applied" status, "Restart and launch app", share an app's config (import it from the clipboard)
- Backup / restore settings as a JSON file
- Launcher long-press shortcuts: Soft reboot, Boost
- Update check against GitHub releases, light / dark / system theme
- Soft reboot button (top right); also offered after saving an app

## How it works (per enabled app)

- Sets the window's preferred refresh rate / display mode on every `onResume`
- Overrides `Surface.setFrameRate` / `SurfaceControl.Transaction.setFrameRate`
- Optional `Build.*` spoof, `Display.getRefreshRate` spoof, and a Choreographer based counter
- Sends a small status broadcast back to HyperFPS (last applied FPS, limit notifications)

It cannot push the screen above its real panel maximum.

## Build (GitHub Actions)

```
git add .
git commit -m "update"
git push
```

Open the Actions tab and download the `HyperFPS` artifact (APK).

## Use

1. Install the APK, enable the module in LSPosed, and tick HyperFPS itself plus each target game in the module scope.
2. Open HyperFPS, follow the intro and requirements.
3. Hook Apps tab -> tap an app, enable it, pick FPS, Save.
4. Soft reboot (or force-stop the app) to apply.

## Notes

- Signing: releases are signed with the fixed key in `app/hyperfps.jks`, so new versions install straight over the old one. The key is public in the repo (fine for a hobby module). Switching to this key from an older build signed with a random debug key needs one last uninstall (export a backup first). To use a private key, set `HFPS_KEYSTORE`, `HFPS_STORE_PASS`, `HFPS_KEY_ALIAS`, `HFPS_KEY_PASS` as environment variables in the workflow.

- Device preset values (model, SoC, ...) are from memory. Use "Custom device" if a game doesn't react.
- No verified public setting exists for Game Turbo's performance mode, so the toggle runs commands you set yourself.
- The real FPS overlay and refresh lock depend on the ROM's SurfaceFlinger / settings output.
