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

**Setup > Theme / Screen Layout > Card Style** switches the cards on Home and in Setup between Hyundai's rounded ones and
Kia's: cut corners, soft pastel art and white line icons. A theme with its own card pictures, card colour or icons
keeps them in either style.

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

Battery, range, AC and DC charge limits, departure and off-peak schedules and energy use. Tap a schedule on the
Charging tab to change it: departure time and days, the climate for it, or the off-peak hours. The car's
own EV settings, Utility Mode included, are in ccNC Settings.

While charging, a live page comes first: a ring with time, energy and range added on AC, and on DC the same large page as
the charging screen below.

With the car on and charging (AC or DC), the ambient light turns green and goes on and off every two seconds. Your own
colour and brightness come back when the charge ends, you switch the car off or it leaves P. Change the light yourself
meanwhile and yours stays. Turn it off in Settings > EV > Charging. It stays off if your ambient light is off, and on cars
without a green to choose.

## Media

![Media](screenshots/media.png)

CarPlay, Bluetooth, USB and radio sources in one place, with the now-playing card on Home.

## Settings

![Settings](screenshots/settings.png)

The car's own Settings categories, redrawn: vehicle, EV, display, sound, ambient-light colours (with colour
swatches) and themes.

**Automatic Daylight Saving Time** (Settings > General > Date & Time) turns the car's daylight saving switch on and off
for the place you're in; it's off until you turn it on.

The star buttons on the head unit and the steering wheel can open a ccNC app: pick one in **Settings > Button**.

## Themes

<table>
<tr>
<td width="50%"><img src="screenshots/theme-picker.png"><br>Settings > Screen Theme > ccNC Theme</td>
<td width="50%"><img src="screenshots/theme-store-detail.png"><br>The Theme Store</td>
</tr>
</table>

A theme changes the wallpaper, colours and icons of every ccNC app, and can colour its pop-ups, dialogs
and sliders. Eleven are built in; the Theme Store installs more over Wi-Fi from [ccnc-themes](https://github.com/JacobPantuso/ccnc-themes). Nothing installs
by itself: when the car joins Wi-Fi, ccNC only tells you about new themes and updates.

## More apps

ccNC-style versions of **Radio**, **Phone**, **Weather**, **Navigation**, **Voice Memo** and **Profile**, in the
same layout, fonts and theme as the rest.

Radio's left side switches between **Sources** and **Favorites**, so the station playing stays on screen beside your
favorites. It opens on the side you used last.

**Storage** (opened from Setup) shows how full the head unit is and what uses the space, biggest first, and clears leftover
install files and the caches of ccNC and added apps (it asks first; car apps are never touched).

**Automation** runs routines when something happens: a time, the temperature, shifting, a seatbelt, charging and more. Besides climate,
seats, windows and media, a routine can change car settings such as HUD and screen brightness, themes, ambient light,
volumes and charge limits, and check the time, day, range, navigation or Wi-Fi first.
The climate can also start a routine or be checked in one: Auto, A/C, temperature, fan, air flow, recirculation, defrost, rear defog, seats and more. Only settings your car has are listed;
driver assistance, drive modes, door locks and alarms can't be automated.

**Other apps** can add their own widgets to Home and Quick Control, and actions, conditions and triggers to Automation. They
show only once you add them. Developers: see [Adding your app to ccNC](EXTENSIONS.md).

**Dog Mode** (EVs, experimental) keeps the climate on while the car is off and locked, and tells people passing by on the screen. Start
it in P with at least 20% battery, then leave with your phone and key: the doors lock by themselves. It ends when you
unlock the car, and warns on the screen if the battery falls below 20% or the climate stops. Your car sends no alerts to
your phone, so come back soon, and never rely on it in dangerous heat or cold. Automation routines don't run while it's on.

**Plug-in Hybrid** (plug-in hybrids) opens on a see-through car whose engine, motor, battery and fuel tank light up as energy
moves between them, with range, charging and average fuel economy beside it. Four icons at the bottom open Home, Energy,
Charging and ECO Driving.

**Charging screen** (EVs): while the car is off and DC fast charging, the screen shows the battery level, charge limit, time
left, range and an estimate of the charging power, large enough to read from outside. It goes when the charge ends or you
switch the car on, and a tap turns it off for that charge. For AC charging
(Level 1 and 2) turn it on in Settings > EV > Charging; it then stays on until the charge ends. While Dog Mode is on, its
screen stays.

## System changes

Made with NEMESIS LivePatch: nothing is written to `/system`, and each one is undone by uninstalling.

| Change | What you notice |
|---|---|
| Climate buttons | The car's climate and seat buttons open ccNC Climate instead of the stock screens |
| Volume strip off | The Gen5W volume bar is hidden; ccNC shows its own |
| Side pop-ups off | The Gen5W pop-ups on the right-hand screen are hidden |
| Startup video | ccNC's welcome video (Hyundai or Kia) when the car starts |
| Call pop-up | The Gen5W incoming-call pop-up stays under ccNC's call screen; it has no switch |

If a change doesn't fit your firmware, it's skipped and that file stays stock; the apps still install. The
[developer menu](DEVELOPER-MENU.md) shows which changes are active.

Every other change is on by default and can be turned off, and back on, in **Settings > General > ccNC System Changes**,
along with the NAV, MEDIA and SETUP keys opening ccNC Navigation, ccNC Media and ccNC Settings. Turn the switches you want. When you leave
the page, ccNC asks to apply changes that require a restart (NEMESIS rebuilds the changed files first, a few minutes);
**Later** keeps them for next time. The NAV, MEDIA and SETUP keys and the call screen switch at once. Holding SETUP opens the stock
settings menu.

## Hyundai and Kia

ccNC detects the brand from the firmware and uses the matching fonts, names (for example *Kia Connect*),
startup video and brand themes.
