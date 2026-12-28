# Adding your app to ccNC

[← Back to README](../README.md)

From ccNC 2.1.2.1, any Android app on the head unit can add:

| What | Where it shows |
|---|---|
| **Widgets** | ccNC Home (the two welcome cards and the app pages) and Quick Control |
| **Actions** | Automation › Add Step, in a group with your app's name |
| **Conditions** | Automation › Add Step › Conditions ("If Garage Is Open") |
| **Triggers** | Automation › When, in a group with your app's name ("Garage Opened") |

You describe the contents and ccNC draws them, so they follow the driver's theme, font and screen size. Nothing appears
until the driver adds it. Your app doesn't need to look like ccNC or be signed by anyone in particular; to build a whole
app in the ccNC style, see [Building apps for ccNC](DEVELOPING-APPS.md).

## Quick start

1. Copy [`CcncExtension.java`](../ccnc-sdk/sdk/dev/ccnc/sdk/CcncExtension.java) into your app, in the package
   `dev.ccnc.sdk`. It's one file with no dependencies, for Android 4.4 (API 19) and later.
2. Extend it:

   ```java
   public final class GarageExtension extends CcncExtension {
       @Override protected void onList(Catalog c) {
           c.widget("door", "Garage Door")
                   .choiceAction("door", "Garage Door", "Open", "Close")
                   .condition("open", "Garage Is Open", "Garage Is Closed")
                   .trigger("opened", "Garage Opened");
       }

       @Override protected Widget onWidget(String id) {
           boolean open = Garage.open(getContext());
           return new Widget().value(open ? "Open" : "Closed").on(open).onTap()
                   .button("open", "Open", open).button("close", "Close", !open);
       }

       @Override protected boolean onTap(String id, String button) {   // button null: the widget itself
           Garage.setOpen(getContext(), button == null ? !Garage.open(getContext()) : button.equals("open"));
           return true;
       }
       @Override protected boolean onAction(String id, int value) {        // 0 Open, 1 Close
           Garage.setOpen(getContext(), value == 0);
           return true;
       }
       @Override protected Boolean onCondition(String id) { return Garage.open(getContext()); }
   }
   ```

3. Declare it. The authority must be your package name followed by `.ccnc`, with no permission on it:

   ```xml
   <provider android:name=".GarageExtension" android:authorities="com.example.garage.ccnc" android:exported="true">
       <intent-filter><action android:name="dev.ccnc.action.EXTENSION" /></intent-filter>
   </provider>
   ```

4. Say when something happens, from a background thread:

   ```java
   CcncExtension.widgetChanged(context, "door");   // read the widget again
   CcncExtension.fire(context, "opened");          // run the routines waiting for this trigger
   ```

[`ccnc-sdk`](../ccnc-sdk) is this example as a complete app: `cd ccnc-sdk && ./build.sh`.

## Widgets

| | Home | Quick Control, Small | Quick Control, Medium |
|---|---|---|---|
| Name, `value` | Yes, value large | Yes | Yes |
| `lines`, `progress` | Yes; with a bar, only the second line (or the first, if it's the only one) | No | Yes, without buttons |
| `icon` | Yes, up to 192 x 192; without one, your app's icon | No | No |
| `button` (up to three) | No | No | Yes |
| `on` | Accent border | Accent border | Accent border |

A tap opens your app, or calls `onTap(id, null)` if you set `.onTap()`. A widget should make sense in every size: put the
main thing in `value`.

ccNC reads a widget when it comes into view and after `widgetChanged`, at most once a second. If your app doesn't answer, it
tries again after 5, 15 and 60 seconds. It isn't read while nobody
can see it.

### Larger widgets and expandable app cards

Home keeps the driver's card order and each card's chosen width per profile. In edit mode, tap the arrows
on a widget to choose its width (one to four card slots, depending on screen size); neighboring cards
reflow to the next page when necessary. The arrows on a compatible app tile offer its built-in widgets
or the Home widgets declared by that app. Collapse an expanded app to restore the original tile in place.
Resizing ordinary cards changes their available space, not the content contract: dedicated richer layouts and
size-dependent widget data are outside this change. A widget can also be added independently with Add Widget. On the welcome page, long-press a card and
choose a Both Cards variant to fill the combined area; selecting an ordinary card restores the split layout.

The optional overload `widget(id, name, home, quickControl, minSpan, preferredSpan)` declares a minimum
and preferred width for app pages (1–4). Existing widgets default to one slot. On narrow screens the
available columns cap both values. The driver can choose a different supported width. The existing
Quick Control renderer is unchanged.

### Live surface widgets (Home only)

Use `liveWidget(id, name, minSpan, preferredSpan)` for a map or other continuously rendered picture.
The app owns the producer; ccNC owns the Android `TextureView` inside its Home window. No frames are
sent through the normal one-second widget update mechanism. The existing `onWidget` response is the
fallback until a picture is ready and on older ccNC hosts.

```java
@Override protected void onList(Catalog c) {
    c.liveWidget("map", "Navigation", 2, 3);
}

@Override protected Widget onWidget(String id) {
    return new Widget().value("Waiting for Map").onTap();
}

@Override protected boolean onSurfaceAttached(LiveSurface target) {
    // Start your renderer asynchronously with target.surface, target.width and target.height.
    // Once a frame is posted, call target.ready(true); on loss of video call target.ready(false).
    return renderer.attach(target);
}

@Override protected void onSurfaceDetached(LiveSurface target) {
    renderer.detach(target); // stop using this target before returning
}
```

Only the displayed, settled Home page gets surfaces; edit mode, leaving Home, or losing window focus
releases them. A resize creates a replacement target. If the same widget appears twice on one page,
only the first instance receives the live surface; others show the fallback. Across pages, the same
widget ID retains its own state. Keep the decoder independent of the surface, and never reconnect the
phone merely because the driver moved to a different page. Render on a worker thread, not in the Binder
callback. The SDK owns the supplied Surface and releases it after the detach callback. Do not draw
into a detached Surface or retain a reference to it. The renderer should stop promptly on detachment.
The SDK observes host process death; the host observes provider process death and retries with a delay.

The sample Garage app includes a **Live Demo** widget which renders an animated dot at about 15 FPS
without a phone or a decoder. Install it and test adding, dragging, resizing, merging welcome cards,
switching pages, rotating/resizing the display, leaving and returning to Home, and killing/restarting
the sample process. Check that a swipe beginning over the video still changes pages, that disconnected
video falls back, and on the car that the camera and other factory overlays take precedence.

## Actions

| Method | The driver chooses | `onAction` gets |
|---|---|---|
| `action` | Nothing | 0 |
| `switchAction` | On or Off | 1 or 0 |
| `choiceAction` | One of up to 20 | Its place in your list, from 0 |
| `levelAction` | A number | The number |

Return `true` once it's done and `false` if it didn't work; the driver is told that a step didn't work. You can take up to 15
seconds. After that ccNC counts it as failed and doesn't try again, as you may still have done it.

## Rules

- **Answer fast.** Widgets have 5 seconds, conditions and taps 8, the list 8. Answer from what you already know, and do network
  work elsewhere. Your app is asked one thing at a time, and waiting counts, so slow widgets hold up each other. A
  widget that doesn't answer in time shows "--" on Home and "Unavailable" in Quick Control.
- **Never change or reuse an id.** Layouts and routines keep them. Ids use letters, digits, `_`, `-` and `.`, up to 40.
- **Names are Title Case**, up to 34 characters, at most 40 items in all. Longer texts are cut: `value` at 24, each of `lines` at 40,
  a button at 16, a unit at 8. A `levelAction` stays within -100000 to 100000.
- **New choices go at the end** of a `choiceAction`: routines keep the position.
- **Don't open a screen** from an action, tap or condition. The car may be moving or the camera may be showing.
- **Ask before anything that can hurt someone or let someone in.** A routine runs without the driver looking.

## Privacy and safety

- `CcncExtension` answers only ccNC Home, ccNC Automation and your own app.
- ccNC sends your app only the id, the button and the chosen value (or a live surface, its dimensions and a lifetime Binder): nothing about the car, the phone or the driver.
- An app can fire only its own triggers: ccNC Automation gets the sender from Android, not from the message. More than 20 events in
  10 seconds are dropped.
- Your app runs in its own process. If it crashes or hangs, ccNC carries on.

## Without the Java file

For other languages, implement the provider's `call(method, arg, extras)` yourself. All extras are in plain Bundles, and `extras`
always has `api` (int, 1 for existing calls and 2 for optional surface calls). Check the caller as `CcncExtension.fromCcnc` does.

| Method | `arg` | `extras` | Answer |
|---|---|---|---|
| `ccnc.list` | | | `items`: ArrayList of Bundles with `type` (`widget`, `action`, `condition`, `trigger`), `id`, `label`; widgets `home`, `quick`, optional `live` (boolean), `min_span`, `preferred_span` (int, defaults 1); conditions `not`; actions `kind` (0 switch, 1 choice, 2 level, 3 none), `values` (int[]), `names` (String[]), `min`, `max`, `step`, `start`, `unit` |
| `ccnc.widget` | id | | `value`, `line1`, `line2`, `icon` (Bitmap), `progress` (int), `on`, `tap` (boolean), `button_ids`, `buttons` (String[]), `button_on` (boolean[]) |
| `ccnc.surface.attach` | id | `host` (IBinder), `surface` (Surface), `width`, `height` (int) | `ok` (boolean), `lease` (IBinder from provider process) |
| `ccnc.surface.detach` | id | `host` (same IBinder) | `ok` (boolean) |
| `ccnc.tap` | id | `button` or none | `ok` (boolean) |
| `ccnc.run` | id | `value` (int) | `ok` (boolean), `why` (logged only) |
| `ccnc.check` | id | | `state` (boolean), left out when unknown |

For surface calls, accept only ccNC Home (not Automation), verify the widget declared `live`, and retain at most one
target per ID. Detach only the matching host Binder, link to its death, and release the previous surface before
accepting a replacement. To signal visibility, call `host.transact(IBinder.FIRST_CALL_TRANSACTION, parcel, null,
IBinder.FLAG_ONEWAY)` with interface token `dev.ccnc.surface` followed by an int (1 ready, 0 hidden). Return a
Binder owned by the provider as `lease`; ccNC uses its death notification. The app is responsible for its own renderer
and for the contents of that surface. Calls that are not part of this optional surface protocol remain API v1.

Widget changes: `ContentResolver.notifyChange` on `content://<authority>/widget/<id>`. Triggers: `call("fire", id)` on
`content://dev.ccnc.automation.events`; use an unstable provider client, so your app doesn't stop if Automation does.

## Testing

Logs: `adb logcat -s ccncExt CcncExtension ccncAuto`. After changing what `onList` returns, install the app again or open Edit
in Quick Control; ccNC asks again then. ccNC's own code for this is
[`Extensions.java`](../ccnc-common/java/dev/ccnc/common/Extensions.java).
