# HyperFPS (LSPosed)

Per-app FPS unlocker for Xiaomi HyperOS, with an in-app UI.

## Features

- First-run intro, then a requirements check: module active in LSPosed, root access, HyperOS
- Master on/off switch
- Per-app unlock: target FPS (60-165), optional device spoof, optional refresh-rate reporting
- Limit to 60 FPS when the battery is hot (adjustable threshold, live battery temperature)
- Default FPS for newly enabled apps, display info, force-stop enabled apps
- Soft reboot button (top right); also offered after saving an app

## How it works (per enabled app)

- Sets the window's preferred refresh rate / display mode on every `onResume`
- Overrides `Surface.setFrameRate` / `SurfaceControl.Transaction.setFrameRate`
- Optional `Build.*` spoof (ROG Phone 6, S23 Ultra, Pixel 8 Pro, RedMagic 8 Pro)
- Optional `Display.getRefreshRate` spoof

It cannot push the screen above its real panel maximum.

## Build (GitHub Actions)

```
git init
git add .
git commit -m "init"
git branch -M main
git remote add origin https://github.com/<user>/HyperFPS.git
git push -u origin main
```

Open the Actions tab and download the `HyperFPS` artifact (APK).

## Use

1. Install the APK, enable the module in LSPosed, and tick HyperFPS itself plus each target game in the module scope.
2. Open HyperFPS, follow the intro and requirements.
3. Home -> Choose apps -> tap an app, enable it, pick FPS, Save.
4. Soft reboot (or force-stop the app) to apply.

Set your Telegram link in `Config.TELEGRAM_URL`.
