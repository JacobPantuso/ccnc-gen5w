# Features

[← Back to README](../README.md)

## Contents

- [Home](#home) · [Climate](#climate) · [EV](#ev) · [Media](#media) · [Settings](#settings) · [Themes](#themes)
- [More apps](#more-apps)
- [System changes](#system-changes)
- [Hyundai and Kia](#hyundai-and-kia)

---

## Home

![Welcome page](screenshots/welcome.png)

The welcome page shows a large clock, a greeting, the weather and what's playing.

![App pages](screenshots/home.png)

Swipe for your apps as ccNC cards. Long-press a card for edit mode: drag cards to rearrange them, hold one over
another to stack the two, tap **−** to hide one. Hidden apps wait after the others while editing, greyed with a
crossed-out eye: tap one to show it again. The edit-mode toolbar also has **Hide/Show Welcome** and **Reset Layout**. Apps you install yourself (from a file manager, HMG-API and so on)
get a card too. Stock apps that a ccNC app replaces (Phone, Radio, Climate, EV and so on) are hidden while the ccNC
version is installed; they're with the hidden apps at the end, so you can show them again.

The bottom bar has back, home and a now-playing strip on every ccNC screen.

## Climate

![Climate](screenshots/climate.png)

Driver and passenger temperatures, fan speed, air flow, A/C, sync, heated and ventilated seats, rear seats and
the heated steering wheel.

![Seat popup](screenshots/seat-popup.png)

The seat popup opens from the car's seat button. Every control on the screen changes the car's climate
directly, just like the stock climate screen.

## EV

<table>
<tr>
<td width="50%"><img src="screenshots/ev.png"></td>
<td width="50%"><img src="screenshots/ev-charging.png"></td>
</tr>
</table>

Battery, range, AC and DC charge limits, departure and off-peak schedules and energy use. The car's own EV
settings are available in ccNC Settings.

## Media

![Media](screenshots/media.png)

CarPlay, Bluetooth, USB and radio sources in one place, with the now-playing card on Home.

## Settings

![Settings](screenshots/settings.png)

The car's own Settings categories, redrawn: vehicle, EV, display, sound, ambient-light colours (with colour
swatches) and themes.

## Themes

<table>
<tr>
<td width="50%"><img src="screenshots/theme-picker.png"><br>Settings > Screen Theme > ccNC Theme</td>
<td width="50%"><img src="screenshots/theme-store-detail.png"><br>The Theme Store</td>
</tr>
</table>

A theme changes the wallpaper, colours and icons of every ccNC app. Eleven are built in; the Theme Store
installs more over Wi-Fi from [ccnc-themes](https://github.com/JacobPantuso/ccnc-themes). Nothing installs
by itself: when the car joins Wi-Fi, ccNC only tells you about new themes and updates.

## More apps

ccNC-style versions of **Radio**, **Phone**, **Weather**, **Navigation**, **Voice Memo** and **Profile**, in the
same layout, fonts and theme as the rest.

## System changes

Made with NEMESIS LivePatch: nothing is written to `/system`, and each one is undone by uninstalling.

| Change | What you notice |
|---|---|
| Climate buttons | The car's climate and seat buttons open ccNC Climate instead of the stock screens |
| Volume strip off | The Gen5W volume bar is hidden; ccNC shows its own |
| Side pop-ups off | The Gen5W pop-ups on the right-hand screen are hidden |
| Startup video | ccNC's welcome video (Hyundai or Kia) when the car starts |
| Navigation popups | The stock map's pop-ups (route questions, alternative route, loading) use the ccNC card, buttons and spinner |
| Navigation loading screen | The stock map's start-up screen and searching spinner are ccNC-styled |
| Navigation map skin | The stock map's own buttons, menus, search screens, result lists and keyboard take the ccNC look: flat slate cards with a light border and rounder corners instead of the bevelled grey, the ccNC accent for focus and selection (map, road signs and guidance pictures unchanged); prepared on the car after the install and applied from the next restart |

If a change doesn't fit your firmware, it's skipped and that file stays stock; the apps still install. The
[developer menu](DEVELOPER-MENU.md) shows which changes are active.

Every change is on by default and can be turned off, and back on, in **Settings > General > ccNC System Changes**,
along with the NAV and MEDIA keys opening ccNC Navigation and ccNC Media. Turn the switches you want. When you leave
the page, ccNC asks to apply changes that require a restart (NEMESIS rebuilds the changed files first, a few minutes);
**Later** keeps them for next time. The NAV and MEDIA keys and the call screen switch at once; the map skin needs only
the restart.

## Hyundai and Kia

ccNC detects the brand from the firmware and uses the matching fonts, names (for example *Kia Connect*),
startup video and brand themes.
