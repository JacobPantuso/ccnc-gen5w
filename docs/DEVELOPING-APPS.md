# Building apps for ccNC

[← Back to README](../README.md)

This guide is for developers who want to write a Gen5W app that looks and behaves like the ccNC apps: the same
top bar, menus, popups, fonts and colours, and the same reaction to the owner's **theme**, **accent colour**,
**light/dark mode** and **font**, including community theme packs from the Theme Store.

You don't start from nothing. Every ccNC app is built on **`ccnc-common`**, a small framework that is compiled into
each app, and it has a **menu kit** (`dev.ccnc.common.menu`) for Setup-style screens. **`ccnc-template`** is a
working starter app that uses both.

To add widgets or Automation actions from any app, ccNC-styled or not, see
[Linking your app into ccNC](#linking-your-app-into-ccnc).

- [Quick start](#quick-start)
- [The screen](#the-screen)
- [App skeleton](#app-skeleton)
- [Menu screens](#menu-screens)
- [Free-form screens](#free-form-screens)
- [Style reference](#style-reference)
- [Making user themes apply](#making-user-themes-apply)
- [Linking your app into ccNC](#linking-your-app-into-ccnc)
- [Writing UI text](#writing-ui-text)
- [Car rules](#car-rules)
- [Testing checklist](#testing-checklist)
- [Framework reference](#framework-reference)

---

## Quick start

1. **Copy the template.** `cp -R ccnc-template ccnc-myapp`
2. **Rename it.**
   - `build.sh`: `APP=ccnc-myapp`
   - `src/main/AndroidManifest.xml`: `package="dev.example.myapp"` and `android:label`
   - Move `src/main/java/dev/ccnc/template` to your package and change the `package` lines.
   - Use your own package name, not `dev.ccnc.*`: those belong to the ccNC apps and would clash on install.
3. **Build** (plain SDK tools, no Gradle; see [Building](../BUILDING.md) for what you need):

   | Command | Output |
   |---|---|
   | `./build.sh` | Car build (Android 4.4, API 19) in `build/` |
   | `TARGET_SDK=30 DEBUGGABLE=1 ./build.sh` | Emulator build for a 1920 x 720 AVD. Never put it on a car |

4. **Install.** `adb install -r build/ccnc-myapp.apk`. ccNC Home lists every app that has a launcher activity,
   with the app's own label and icon.

The ccNC fonts and artwork aren't in this repository (they belong to Hyundai and Kia). Without them your app still
builds and runs: text falls back to the system font and missing pictures aren't drawn. Everything the menu kit
draws is painted, so menus look right either way.

---

## The screen

The Gen5W screen is **1920 x 720**. ccNC's own layouts are written in screen pixels on that grid, and so is the
menu kit: a size like `LIST_W = 896` means 896 pixels. (`Chrome` and `Popup` size themselves in dp through
`Palette.px()`.)

```
y 0    ┌──────────────────────────────────────────────────────────────────────────────┐
       │ Profile │ Title  › Sub-page                         date   ᛒ   12:45          │  top bar (Chrome.topBar)
y 94   ├────────────────┬─────────────────────────────────────────┬───────────────────┤
       │ Menus          │ List                                    │ Guide picture     │
       │ 512 wide       │ 896 wide                                │ 512 wide          │  content (MenuActivity.BODY_H = 536)
       │                │                                         │                   │
y 630  ├────────────────┴─────────────────────────────────────────┴───────────────────┤
       │ ◀  ⌂  (back / home)                                    now playing ▸          │  bottom bar (drawn by Chrome)
y 720  └──────────────────────────────────────────────────────────────────────────────┘
```

- **Top bar** (`Chrome.topBar`): profile chip, your title, then the date, Bluetooth and clock. Tapping the clock 7
  times opens the ccNC developer menu.
- **Bottom bar**: ccNC draws its system bar in its own process, which our apps don't get, so `Chrome.topBar` also
  adds the back/home pill and the now-playing button over the bottom corners. Keep your content above y 630, or let
  it scroll up from under the pill.
- **Right-hand drive**: `Drive.rhd(context)` is true on RHD cars. The bottom bar mirrors itself; if your layout
  puts driver-side controls on one side, mirror them too.

---

## App skeleton

`ccnc-template/src/main/AndroidManifest.xml` is the reference. What matters:

```xml
<application android:name="dev.ccnc.common.CcncApp"
    android:theme="@style/CcncTheme" ...>
    <activity android:name=".MainActivity"
        android:launchMode="singleTask"
        android:screenOrientation="landscape"
        android:configChanges="mcc|mnc|orientation|screenSize|keyboardHidden|keyboard|navigation|locale|layoutDirection|uiMode">
```

| Setting | Why |
|---|---|
| `android:name="dev.ccnc.common.CcncApp"` | **Required.** Installs the crash log, handles the car's MEDIA key, and keeps the theme current: when a screen comes back to the front it re-reads the owner's theme and rebuilds the screen if it changed |
| `CcncTheme` (full screen, no action bar, no window animation) | ccNC screens draw their own bars and background |
| `landscape`, `configChanges` | The head unit never rotates; don't let a config change restart the screen |
| `singleTask` on the launcher activity | Opening the app again returns to it instead of stacking copies |
| Permissions `BLUETOOTH`, `GET_TASKS`, `QUERY_ALL_PACKAGES` | Used by the top and bottom bars |

**Platform limits.** The car runs **Android 4.4 (API 19)**. Code is compiled with `javac -source 8` against the SDK's
`android.jar` and dexed with `d8`. **Lambdas and method references don't compile** there (the jar has no
`LambdaMetafactory`), so callbacks are anonymous classes. There is no AndroidX, no `java.util.function`, no
`java.time`, and no XML layouts in the ccNC apps: views are built in code. Use the menu kit's `Fn` callbacks
instead of `java.util.function`.

---

## Menu screens

For anything that looks like ccNC **Setup** (a column of menus, a list of settings, sub-pages), extend
`dev.ccnc.common.menu.MenuActivity`. You describe the menus and rows; the kit draws them in ccNC's layout and in the
owner's theme.

```java
public final class MainActivity extends MenuActivity {
    @Override protected String title() { return "My App"; }

    @Override protected void menus(Menus m) {
        m.add("General", new Fn.Build() { @Override public void build(Page p) { general(p); } });
        m.add("Card Screen", new Intent(this, CardsActivity.class));   // opens another screen
    }

    private void general(Page p) {
        p.heading("Driving");
        p.toggle("Show Speed", "Shows the current speed in the top corner.",
                new Fn.Bool() { @Override public boolean get() { return prefs.getBoolean("speed", true); } },
                new Fn.SetBool() { @Override public void set(boolean v) { prefs.edit().putBoolean("speed", v).apply(); } });
        p.choice("Distance Unit", new String[]{"Kilometres", "Miles"}, unitGet, unitSet);
    }
}
```

Anonymous classes get long. The template keeps rows to one line with small helpers such as
`bool("speed", true)` / `setBool("speed")` that wrap a preference; copy them.

**How it works.** A page is a function that adds rows (`Fn.Build`). It runs every time the page is shown and every
time you call `refresh()`, so each row reads its value from your getter then. Don't keep row views around; keep
your state, and rebuild.

### Rows

| Method | Looks like | Use for |
|---|---|---|
| `heading(t)` | Small heading with a bar at the left | Grouping rows |
| `toggle(t, [sub], get, set)` | Check box, title, optional caption | On/off settings. After a tap it shows what `get` reads back, so a refused change looks refused |
| `radios(labels, [subs], get, set)` | One radio row per label | Picking one of a few options on the page itself |
| `choice(t, labels, get, set)` | Title, chosen label underneath, arrow | Picking one of many: opens a sub-page of radios |
| `segmented(t, labels, get, set)` | Title over a 2–4 part switch | Short options that fit side by side |
| `slider(t, min, max, get, set)` | Title, value, − / + and a bar | Levels. `set` runs on release and on each − / + |
| `value(t, valueFn, act)` | Title with the value underneath, arrow if tappable | A value with its own action |
| `drill(t, valueFn, build)` | Title, optional value, arrow | A sub-page. The top bar shows "Menu › Sub-page"; Back returns |
| `activity(t, intent)` | Title, arrow | Opening another screen |
| `button(t, act)` | Title only, no arrow | Actions: Reset, Delete All |
| `info(t, value)` | Title with the value underneath, not tappable | Read-only values |
| `note(t)` | Wrapped sub text | Explanations, "Not available on this unit." |
| `custom(view, h)` | Your own view, full list width | Anything else. Paint it with `Look` / `Palette` colours |

Every row method returns a `Row`; `row.enabled(false)` greys it out (ccNC's 30 % disabled state) and makes it
untappable.

`p.guide(bitmap)` puts a picture in the guide area to the right of the list, like the illustrations in ccNC Setup.

### The screen's own methods

From an `Fn.Act` (its `run(MenuActivity menu)`) or your activity:

| Method | Does |
|---|---|
| `push(title, build)` | Opens a sub-page in place of the list (what `drill` does) |
| `refresh()` | Rebuilds the current page, keeping its scroll position |
| `back()` | Leaves the sub-page, like the Back key |
| `select(i)` | Selects the i-th menu |
| `rebuildMenus()` | Runs `menus()` again, e.g. when a menu should appear once a device is found |
| `start(intent)` | Starts an activity; a missing app is logged, never a crash |

Confirmations use the ccNC popup:

```java
p.button("Reset to Defaults", new Fn.Act() {
    @Override public void run(final MenuActivity menu) {
        new Popup(menu, "Reset to Defaults", "All of this app's settings go back to their defaults.")
                .options(new String[]{"Reset", "Cancel"}, -1, new Popup.Pick() {
                    @Override public void onPick(int i) { if (i == 0) { reset(); menu.refresh(); } }
                }).show();
    }
});
```

`options(labels, selected, pick)` lists the choices; `selected` gets the accent highlight (-1 for none), and a
tap closes the popup and calls `pick` with the index.

---

## Free-form screens

Not every screen is a menu (Climate, Media and Weather aren't). Build those from the same parts.
`ccnc-template/.../CardsActivity.java` is a complete example.

```java
@Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    Themes.apply(this);                                   // 1. theme, accent and font first
    FrameLayout root = new FrameLayout(this);
    root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));   // 2. theme background / wallpaper
    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    root.addView(col, new FrameLayout.LayoutParams(-1, -1));
    col.addView(Chrome.topBar(this, "My Screen"));         // 3. top bar (+ bottom bar)
    col.addView(content());                               // 4. your views
    setContentView(root);
}
```

| Part | Class |
|---|---|
| Background (gradient, or the theme's wallpaper) | `Bg` |
| Top and bottom bars | `Chrome.topBar(activity, title)` |
| Popup with a list of options or a grid of pictures | `Popup` (`options`, `pictures`) |
| Pill switch, disclosure chevron, category glyphs | `Widgets.Switch`, `Widgets.Chevron`, `Widgets.Glyph` |
| Text in ccNC style | `Look.text(context, text, px, color, semibold, lineHeight, maxLines)` |
| ccNC app icons | `Art.icon(context, "set_sound")` (names: `ccnc-common/assets/ccnc/<brand>/icons`) |
| The head unit's touch beep | `Chrome.beep(context)` |
| Going home | `Chrome.goHome(context)` |

---

## Style reference

### Colour tokens (`Palette`)

These are **theme values**: they change when the owner picks another theme. Read them when you draw; never copy
them into constants.

| Token | Use |
|---|---|
| `BG[4]`, `GLOW1`, `GLOW2`, `SHADE` | Background gradient stops and glows. `Bg` draws them; you rarely need them |
| `CARD` | Card and panel fill (translucent) |
| `BORDER` | 1–2 px outline of cards |
| `DIVIDER` | Separator lines |
| `PRESS` | Overlay on a pressed element |
| `TEXT` | Main text |
| `SUBTEXT` | Secondary text, values, captions |
| `HINT` | Placeholder and faint text |
| `ACCENT`, `ACCENT_DIM` | The owner's accent colour: selection, progress, the main button. Use it sparingly |
| `ON`, `OFF` | Fixed status colours (green / grey) |
| `LIGHT` | `true` for a light theme (Day, or a light pack) |
| `WALLPAPER`, `ICONS` | Theme pack wallpaper and icon folder, used through `Bg` and `Art` |

Helpers: `Palette.alpha(color, a)` sets the alpha byte, `Palette.lum(color)` gives the brightness (0–1).
For text on the accent, use `Look.onAccent()` (dark on light accents, white on the rest).

Menu colours, matching ccNC Setup (`Look`): `fg()` row titles, `sub()` values, `head()` headings, `line()`
separators, `fgOff()` / `subOff()` disabled, `selected()` the chosen menu. They already switch for light themes.

### Type

Always get fonts from `Fonts.get(context, weight)`. It returns the car's brand font (Hyundai or Kia) or the font
the owner picked from a theme pack.

| Weight | Use |
|---|---|
| `Fonts.SEMIBOLD` | Titles, row titles, buttons, the selected option |
| `Fonts.REGULAR` | Body, values, menus, notes |
| `Fonts.BOLD` | Rare emphasis |
| `Fonts.NUMERIC`, `NUMERIC_SEMIBOLD` | Clocks and changing numbers (no width jumps) |

| Size (px) | Where |
|---|---|
| 42 | Left-column menus |
| 40 | Large card titles |
| 32 | Row titles, depth text in the top bar |
| 28 | Values, captions, headings, notes |

Keep the font padding (`setIncludeFontPadding(true)`, which `Look.text` does): without it, descenders are clipped
on the car.

### Geometry and states

| | |
|---|---|
| List row | 896 wide, at least 124 high, text at x 44, 1 px separator at the bottom |
| Check / radio | 42 x 42 at x 63, text at x 142 |
| Arrow | 40 x 40, 50 from the right |
| Menu (tab) | 472 wide, at least 96 high, text at x 50, 10 x 44 accent bar when selected |
| Segments | 278 x 78 each |
| Corners | Cards 24–28, popup panel 24 dp, pills fully round |
| Pressed | `PRESS` overlay |
| Disabled | Text and art at 30 % (`Row.enabled(false)`) |
| Selected | Accent (indicator, segment, menu bar) |

Touch targets should be at least 60 x 60 px: the screen is used at arm's length in a moving car.

---

## Making user themes apply

### How theming works

1. The owner picks a theme, accent and font in ccNC Setup. **ccNC Home** stores the choice and serves it through
   its content provider `content://dev.ccnc.home.theme`.
2. `Themes.apply(context)` reads it and points the static `Palette` fields at that theme. It also loads the chosen
   font into `Fonts`, and bumps `Palette.VERSION` when anything changed.
3. `CcncApp` calls `Themes.apply` whenever one of your screens comes back to the front, and **recreates** the
   activity if `Palette.VERSION` changed while it was away.
4. Theme packs (installed from the Theme Store) are just more themes: colours from their `theme.json`, plus an
   optional wallpaper, icon overrides and a font, all served by ccNC Home. `Palette.WALLPAPER` and `ICONS` point
   at them, and `Bg` and `Art.icon` load them for you.

If ccNC Home isn't installed, the app falls back to the default theme (ccNC Nebula) and nothing breaks.

### The rules

1. **Call `Themes.apply(this)` first** in `onCreate`, before building views. (`MenuActivity` does it for you.)
2. **Never hard-code a colour** for anything that sits on the background. Use `Palette` or `Look`. A fixed
   `0xFFFFFFFF` title disappears on the Day theme.
3. **Read colours when you build or draw**, not into `static final` fields: the palette changes at runtime.
4. **Cached shaders and bitmaps**: if a view caches something made from palette colours (a gradient, a tinted
   bitmap), remember `Palette.VERSION` and rebuild when it changes. `Bg` is the example.
5. **White line art** (icons, glyphs made for a dark screen) goes through `Art.ink(bitmap)`: on light themes it's
   redrawn in the text colour, on dark ones it's returned as is.
6. **Icons by name.** `Art.icon(context, name)` returns the theme pack's override when the pack has one, and
   ccNC's own icon otherwise. Loading the PNG yourself skips the pack's icons.
7. **Cards** use `Palette.CARD` with a `Palette.BORDER` outline: it's translucent, so the wallpaper shows through.
8. **Fonts.** Only `Fonts.get(...)`. `Typeface.createFromAsset` skips the owner's font choice.
9. **Accent with care.** Owners pick any accent (cyan, yellow, pink...). Put text on it with `Look.onAccent()`,
   and don't use it for large areas.
10. **Fixed colours are fine only on fixed artwork**, e.g. white text on a photo, or a red record dot.

### Without ccnc-common

If your app doesn't use `ccnc-common` (another language, another toolkit), you can still follow the theme by
reading ccNC Home's provider:

| URI | Returns |
|---|---|
| `content://dev.ccnc.home.theme/theme` | One row: column 0 theme id (`nebula`, `day`, `auto`, `pack.<id>`...), column 1 accent override (ARGB int, 0 = the theme's own), column `font` (pack id, or empty for ccNC's font) |
| `content://dev.ccnc.home.theme/packs` | One row per installed pack: column 0 id, column 1 its `theme.json` |
| `content://dev.ccnc.home.theme/file/<pack id>/<path>` | A pack file (wallpaper, icon, font), as a stream |

The built-in themes' colours are in `ccnc-common/java/dev/ccnc/common/Themes.java`; the `theme.json` format is
described in `ThemePacks.java` and in the [ccnc-themes](https://github.com/JacobPantuso/ccnc-themes) repository.

---

## Linking your app into ccNC

From ccNC 2.1.2.1, any app can add widgets to ccNC Home and Quick Control, and actions, conditions and triggers to
Automation. It doesn't need `ccnc-common` or the ccNC style.

1. **Copy one file**, [`CcncExtension.java`](../ccnc-sdk/sdk/dev/ccnc/sdk/CcncExtension.java), into your app, in the
   package `dev.ccnc.sdk`.
2. **Extend it.** List what you offer in `onList`, then answer `onWidget`, `onTap`, `onAction` and `onCondition` for the
   parts you use.
3. **Declare it** in your manifest. The authority must be your package name followed by `.ccnc`:

   ```xml
   <provider android:name=".MyExtension" android:authorities="dev.example.myapp.ccnc" android:exported="true">
       <intent-filter><action android:name="dev.ccnc.action.EXTENSION" /></intent-filter>
   </provider>
   ```

4. **Tell ccNC when something changes**, from a background thread: `CcncExtension.widgetChanged(context, id)` for a
   widget, `CcncExtension.fire(context, id)` for a trigger.
5. **Install it.** Your items appear in the Home and Quick Control widget choosers and in Automation, for the driver to add.

[Adding your app to ccNC](EXTENSIONS.md) has the code for each step, the limits, the safety rules, how to do it without
the Java file, and how to test. [`ccnc-sdk`](../ccnc-sdk) is a complete sample app.

---

## Writing UI text

- **Labels use Title Case**: screen titles, menus, row titles, buttons, tabs, chips ("Show Speed", "Reset to
  Defaults", "Drag to Rearrange"). Short words stay lowercase inside a label: a, an, the, and, or, to, of, in, on,
  at, by, for, as, from, with.
- **Sentences use sentence case**: notes, captions, popup messages, toasts, empty states ("Not available on this
  unit.", "Shows the current speed in the top corner.").
- Keep labels short; a row title has two lines at most before it's cut off.

---

## Car rules

- **Never crash.** A crash on the head unit is a driver looking at an error. Wrap car APIs and anything reflective
  in `try { } catch (Throwable t)`. `CcncApp` saves crashes to a log you can read in the developer menu, but it
  can't undo one.
- **Don't block the main thread**: network, file and car-service calls go on a background thread.
- **Nothing that needs attention while driving.** No video, no long text, no fast animation, no small targets.
- **Respect the car's keys.** Back goes back (sub-page first, then the screen); `CcncApp` already sends MEDIA to
  ccNC Media.
- **Don't write to `/system`** and don't assume root. If your app needs a system change, it belongs in a NEMESIS
  package (see `livepatch/gen5w/README.md`).

---

## Testing checklist

Switch themes in **ccNC Setup › Screen Theme** while your app is open, then come back to it.

- [ ] **ccNC Nebula** (default, wallpaper) and **Hyundai Blue** (gradient): everything readable.
- [ ] **Day**: no white text or white icons on the light background.
- [ ] **Mono** with a **Yellow** accent: text on accent fills is readable.
- [ ] A **theme pack with a font and icons** from the Theme Store: your text uses the font, your icons use the
      pack's.
- [ ] Coming back after a theme change rebuilds the screen (no half-old colours).
- [ ] Right-hand drive: `adb shell settings put global ccnc_rhd 1`, restart the app.
- [ ] Back from a sub-page returns to the list; Back from the list leaves the app.
- [ ] Nothing important sits under the back/home pill or the now-playing button.
- [ ] A car build (`./build.sh`, API 19) runs; the emulator build is only for previews.

---

## Framework reference

Everything below is in `ccnc-common/java/dev/ccnc/common`.

| Class | What it's for |
|---|---|
| `CcncApp` | Application class for every ccNC app (crash log, MEDIA key, theme refresh) |
| `Palette` | The current theme's colour tokens, `px()`, `alpha()`, `lum()` |
| `Themes` | Built-in themes, `apply()`, `all()` (built-in + packs), accents |
| `ThemePacks` | Installed theme packs and their `theme.json` |
| `Fonts` | Brand / pack fonts by weight, `brand()` (hyundai / kia) |
| `Art` | ccNC artwork: `icon`, `wallpaper`, `ink`, `chrome`, `weather`, `climate` |
| `NinePatchArt` | Raw `.9.png` files from assets as drawables |
| `Bg` | Full-screen theme background (gradient or wallpaper) |
| `Chrome` | Top bar, bottom bar, `beep`, `goHome` |
| `Popup` | ccNC popup: a list of options or a grid of pictures |
| `Widgets` | Pill switch, chevron, category glyphs |
| `Drive` | Left- or right-hand drive |
| `CrashLog` | Crash catcher (installed by `CcncApp`) |
| `menu.MenuActivity` | Setup-style menu screen: menus, list, guide picture, sub-pages |
| `menu.Page` | Row builders for a menu page |
| `menu.Row` | A row just added (`enabled`) |
| `menu.Look` | Menu geometry, colours, `text()`, painted check / radio / arrow, scroller |
| `menu.Fn` | Callback interfaces (`Bool`, `Int`, `Str`, `SetBool`, `SetInt`, `Act`, `Build`) |

The ccNC apps themselves are good references: **ccnc-voicememo** and **ccnc-weather** are small free-form apps,
**ccnc-settings** is the full Setup (its own menu API, `dev.ccnc.settings.api`, uses ccNC's artwork; the menu kit
is the painted, shareable version of it).
