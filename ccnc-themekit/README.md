# Making a ccNC theme

A ccNC theme pack changes the colours, wallpaper and (optionally) icons of every ccNC app: Home, Settings,
Climate, Media, EV and the rest. It's installed from NEMESIS like any package and picked in
**Settings > Screen Theme > ccNC Theme**. A pack is files only; the install scripts are the same for every pack.

## 1. Start from the template

Copy `template/` to a new folder and edit `theme.json`:

| Field | What |
|---|---|
| `id` | short unique name, `a-z 0-9 _ -` (becomes the package id `ccnc.theme.<id>`) |
| `name`, `author`, `version`, `description` | shown in NEMESIS and in the theme list (`version` = dotted numbers) |
| `brands` | `["hyundai"]`, `["kia"]` or both. ccNC only lists the pack on matching cars |
| `light` | `true` for a light theme (dark text), else `false` |
| `colors.background` | 4 colours of the diagonal background gradient (drawn when there's no wallpaper, and behind it) |
| `colors.glow1`, `glow2` | soft glows over the gradient (use `#00000000` for none) |
| `colors.shade` | the darkening at the bottom of the screen, over the wallpaper |
| `colors.card` | card fill (keep it translucent, e.g. `#5C2A343D`). When set, it also replaces the pastel art of the Kia card style |
| `colors.subtext` | secondary text |
| `colors.accent` | highlight colour (selections, progress, toggles). Owners can still override it |
| `colors.popup` | optional: panel of the pop-ups for volume, the new track and short notices |
| `colors.popup_text` | optional: text and icons on it. Left out, ccNC picks white or near-black |
| `colors.alert` | optional: panel of ccNC's dialogs, lists, low-battery warning, keyboard, incoming call, Quick Control, and the seat and air-flow pop-ups. Text on it is the theme's own, so keep it dark on a dark theme and light on a light one |
| `colors.alert_button` | optional: main button and selected item there. Left out, the accent |
| `colors.slider` | optional: filled part of sliders, the volume bar and song progress |
| `colors.slider_track`, `slider_knob` | optional: the rest of the slider, and its knob |
| `wallpaper` | `wallpaper.jpg`: **1920 x 720 JPEG**, at most 2 MB |
| `icons` | folder of **90 x 90 PNG** icons replacing ccNC's; names must be from `icon-names.txt`. Leave any out to keep ccNC's |
| `cards` | optional folder of Home card pictures, `card_01.png`, `card_02.png` ... (PNG, 150 to 1024 px a side, at most 1 MB each). Each app's card gets one (always the same one), filling the card behind its name |
| `boot_video`, `shutdown_video` | optional `.mp4` (max 30 MB). Make `boot_video` like ccNC's own welcome videos: 1920x720, 60 fps, H.264 High, exactly 5.0 s, no audio (the car plays it at start-up and again at switch-off). |

Colours are `#rrggbb` or `#aarrggbb` (alpha first).

The optional colours need ccNC 2.1.2; older versions ignore them, and any you leave out stay as ccNC draws them. They are
always solid (alpha is ignored). An accent the owner picks replaces `slider` and `alert_button` too. Pop-ups from
the car's own system, and Apple CarPlay and Android Auto, don't follow the theme.

## 2. Build

    ./mktheme.sh path/to/your-theme

This checks everything (sizes, names, colours) and writes to `dist/`:

- `ccnc.theme.<id>-<version>-nemesis-package.zip`: submit this one to the NEMESIS Package Store
- `ccnc.theme.<id>-<version>-nemesis.zip`: unzip onto the root of a USB stick to install it directly

## 3. Install and test

Install it from NEMESIS (ccNC Home must already be installed), then choose it in
Settings > Screen Theme > ccNC Theme. Every ccNC app switches when it next comes to the front.
Uninstalling the package removes the theme. If it was in use, ccNC goes back to ccNC Nebula.

`examples/sample-ember` is a complete pack to copy from.

## 4. Publish to the online Theme Store

ccNC Home can install themes straight from the internet when the head unit is on Wi-Fi: Settings > Screen Theme >
Theme Store lists them (with previews), installs, updates and removes them. Nothing installs by itself; when the
unit joins Wi-Fi, Home only says when there are new themes or updates.

    store/publish.sh <tag>       e.g. store/publish.sh 2026.11.24

builds every pack in packs/, makes the signed index (`store/mkstore.py`: themes.json + themes.json.sig, previews and
the pack zips in store/out/) and uploads them as the latest release of JacobPantuso/ccnc-themes. Home only trusts an
index signed with keys/ccnc-themes-store.pem (keep that file private); each pack zip must match the index's size and
SHA-256, and only a pack's own files are unpacked. The pack zip is the same NEMESIS package used for USB installs.
