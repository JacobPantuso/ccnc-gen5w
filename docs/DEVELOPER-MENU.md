# Developer menu

[← Back to README](../README.md)

Tap the clock in any ccNC top bar **7 times** within 3 seconds. Close it with **✕**, or tap outside it once it has been open for 3 seconds. The header shows the detected brand and the head unit's firmware, and the bottom of the page list shows the version of the installed ccNC for Gen5W package (for example 2.0.8), not an app's version. The package writes it to `/data/ccnc/version` when it installs; apps installed on their own (over adb, say) show just "ccNC".

![Developer menu, Status page scrolled to System Patches](screenshots/dev-menu.png)

| Page | What it shows |
|---|---|
| **Status** | The ccNC for Gen5W package version, every ccNC app and its version, the theme and brand; **System Patches**, the state of each [system change](#system-patches); **Tools**: the NEMESIS CLI, ccNC's tools in `/data/ccnc` and HMG-API; **Device**: firmware, Android version, uptime, memory and storage. **Open Stock Home** opens the Gen5W's own home screen; press Home to come back |
| **CPU Usage** | Total CPU, cores, load and free memory, and the busiest processes, refreshed every 2 seconds |
| **Compatibility** | Firmware, brand and how it was detected, screen, which system changes fit this firmware, car services (climate, seats, EV, audio) and the stock apps ccNC uses |
| **Export Logs** | Saves a summary of the car and ccNC (package version included) plus the head unit's recent logs to `ccNC logs/<date-time>/` on a USB stick, for bug reports. Personal information is removed first: paired phones' names and addresses, profile names, Wi-Fi network, phone numbers, email addresses, locations, VIN, device IDs and phone book, message and call lines (`SANITIZED.txt` lists what was removed). Needs a stick (greyed out without one) and NEMESIS root. Look the files over before sharing them. **Quick Self-Check** works without root: it checks that each ccNC app is installed and opens, and that the theme provider answers |
| **Reboot** | Restarts the head unit, after a confirmation |

## System patches

Status and Compatibility list these. Unless the table says otherwise, each one can be turned off, and back on, in **Settings > General > ccNC System Changes** (see [Features](FEATURES.md)).

| Name in the menu | Setting in ccNC System Changes | What it changes |
|---|---|---|
| Volume Strip Off | ccNC Volume Bar | Hides the Gen5W volume strip so ccNC's volume bar shows instead |
| Side Popups Off | Hide Side Popups | Hides the Gen5W popups on the right-hand screen (track changes, Media off) |
| Drive Mode Popup | goes with Hide Side Popups | ccNC's drive mode popup on every screen except the rear camera |
| Climate Buttons | Climate Buttons Open ccNC Climate | The car's climate and seat buttons open ccNC Climate |
| Start-Up Chooser | ccNC Start-Up Profile Chooser | ccNC's start-up profile screen |
| Startup Video | ccNC Start-Up Video | ccNC's welcome video |
| USB Messages | ccNC USB Messages | ccNC's popup for a USB stick without music or video, instead of the stock "No supported files" |
| Navigation Map on Home | Live Navigation Map on Home | The Map widget on Home shows the stock navigation's live map |
| Low Battery Popup | ccNC Low Battery Popup | ccNC's low-battery popup instead of the EV app's own (and ccNC's notice instead of its short low-battery bar) |

**NAV, MEDIA, SETUP Open ccNC Apps** is also in ccNC System Changes; it takes effect at once and isn't listed here.

### States

All of them are LivePatch changes:

| State | Meaning |
|---|---|
| **Active** | LivePatch has the patched copy in place |
| **Installed, restart to apply** | Installed; applies at the next restart (or NEMESIS is in safe mode) |
| **Not supported on this firmware** | The change didn't fit this firmware and was skipped; the file is stock |
| **Not supported here (another package patches this file)** | ccNC skipped it, and another NEMESIS package has its own patch on the same file |
| **Patch tool error** | The patch tool failed; see NEMESIS's log (the install stopped, so nothing was changed) |
| **Turned off in ccNC Setup** | You turned it off in ccNC System Changes; the file is stock |
| **Patched by LivePatch (no ccNC record)** | Something is mounted over the file but ccNC has no record of it |
| **Active (1.x patch)** | The file is the byte-patched copy from ccNC 1.x |
| **Off** | Not installed |

With LivePatch, a change that installs successfully is supported on your firmware.

> Stuck on the stock home screen, or on the wrong one after tapping **Always**? That's in Settings, not here: **Settings > Screen Theme > Home Screen > Choose Home Screen** clears the default and Android asks again. See [Troubleshooting](TROUBLESHOOTING.md).

<table>
<tr>
<td width="50%"><img src="screenshots/dev-menu-compat.png"><br>Compatibility (emulator)</td>
<td width="50%"><img src="screenshots/dev-menu-reboot.png"><br>Reboot asks first</td>
</tr>
</table>
