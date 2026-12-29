# FreshCoat

A fast, dedicated Home Assistant panel for wall and shop tablets. It replaces
the HA Companion app and a Lovelace dashboard with a native Android app
(Kotlin + Jetpack Compose) that talks to HA's WebSocket API directly, and
locks the tablet down as a kiosk.

- **Main screen:** the time and date; Gate, Bathroom, Lockup and All Lights;
  the live cameras;
  the weather and forecast; a calendar, or what's playing with synced
  lyrics; and the thermostats. With a `warehouse_map`, the map takes the
  middle instead: the whole building to scale, with the lights, heat pumps,
  doors, printers and fans drawn and controlled where they are.
- **Shop map:** a to-scale map of the shop's light Ts, every channel drawn
  live, with a toggle on each T's bar and Off / Half / On along each stem.
- **pFMS pages:** when enabled on a tablet, a bottom-center button opens a
  switcher for Home and the practice Field Management System pages, so a
  single stray tap won't switch screens. Pages open inside the app and can't
  leave the pFMS site.
- **Event mode:** one switch puts a tablet on a queue screen for teams, with
  only the gate and bathroom buttons beside it and everything else behind the
  admin PIN.
- **Kiosk:** as Device Owner it's the home screen, starts on boot, pins
  itself, hides the status bar, keeps the screen on, and updates itself.
- **Admin escape hatch:** hold the top-left corner for 5 s, enter the PIN.
- **Looks like HA:** HA's default light or dark theme, following the
  tablet's dark-mode setting, and the dashboard's Material Design Icons
  ([Pictogrammers](https://pictogrammers.com/library/mdi/), Apache-2.0).

Android 9 (API 28) or newer.

## Nothing site-specific is in this repo

The app is generic. You give the HA URL once at sign-in; it starts filled
in with HA's LAN default, `http://homeassistant.local:8123`. Plain http is
allowed only to `.local` names, and Android resolves those itself only
from Android 12, so on older tablets type the https address. Everything else
(entity ids, scripts, the map, which tablet is a kiosk, the admin PIN's hash,
the update URL) is read from Home Assistant after sign-in, from the raw
config of a dashboard whose URL is `freshcoat-config`, under a `freshcoat` key.
Its shape is [`SiteConfig`](app/src/main/java/com/tomsawyerlabs/freshcoat/config/SiteConfig.kt)
and [`ShopMapConfig`](app/src/main/java/com/tomsawyerlabs/freshcoat/config/ShopMapConfig.kt);
[the test fixture](app/src/test/java/com/tomsawyerlabs/freshcoat/Fixtures.kt)
is a complete made-up example. Every key is required except the optional
panels below, unknown keys are errors, and a bad config stops the app with a
message naming the key.

The optional panels (leave a key out and that panel isn't shown):

```json
"cameras": [{"name": "Front Door", "rtsp_url": "rtsp://cams.example:8554/door"}],
"weather": {"entity": "weather.home", "forecast_days": 6},
"calendar": {"entity": "calendar.events", "title": "Reservations", "days": 7},
"music": {"player": "media_player.speaker", "lyrics_path": "/local/lyrics_data.json"}
```

- `cameras` play RTSP (over TCP) straight from the stream server, so it has
  to be reachable from the tablet. One shows at a time; tap for the next.
  With more than one, the name of the one showing is captioned.
  Video only (no audio). Playback speeds up when it falls behind, so it
  stays near live over long runs.
  An optional `"crop": {"aspect": "16:9", "focus_y": 0.55}` fills a pane of
  that shape with the picture instead of showing all of it with bars;
  `focus_y` is the point down the picture (0 top, 1 bottom) to keep centred.
- `weather` and `calendar` are read with `weather.get_forecasts` and
  `calendar.get_events`.
- `music` shows the player while it isn't idle. `lyrics_path` is optional:
  the JSON the [synced lyrics](https://community.home-assistant.io/t/universal-synced-lyrics-for-dashboards-appdaemon-lrclib/1000697)
  AppDaemon app writes under HA's `www/`; while the player plays, its lyrics
  take the calendar's place. `presets` (optional) lists the presets of a
  player from HA's WiiM integration as
  `{"number": 1, "name": "Radio", "image": "https://…"}` (`image` is optional
  cover art). Use the preset numbers from the WiiM app. When `presets` is
  set, "Play music" (or the playlist button beside the controls) opens a
  picker, and tapping a tile calls `media_player.play_media` with the
  preset's number.

`warehouse_map` (optional) puts a to-scale, top-down map of the building on
the main screen, the same shape as ops's `warehouse-map-card` config less
what only made sense in Lovelace (`left`, `right`, `idle_reset`, the
printers' `navigation_path`, `here.device_model`), plus `set_lights_script`.
Its shape is [`WarehouseMapConfig`](app/src/main/java/com/tomsawyerlabs/freshcoat/config/WarehouseMapConfig.kt).
Tap a T's bar to toggle it and its stem to step On → Half → Off; tap a heat
pump's ± to change its setpoint (taps collect into one call), or the chip
for its full controls. A unit that is off refuses ± and fan changes, since
an LG unit given either turns itself on. "You are here" (`here`) is
a dot, with its label outside the nearest wall, clear of any swing door. Leave
out a swing door's `name` to draw it without a label.

`pfms` (optional) configures a practice field management system and the
pages a tablet can switch to:

```json
"pfms": {"url": "https://pfms.example.com", "pages": [
  {"name": "Match", "path": "/match", "icon": "flag-checkered"},
  {"name": "Queue", "path": "/queue", "icon": "human-queue"},
  {"name": "CSA", "path": "/csa", "icon": "lan-check"}
]}
```

`url` must be an HTTPS origin with no path. Define up to five `pages`, each
with a `path` starting with `/` and an `icon` of `flag-checkered`,
`human-queue`, `lan-check`, `test-tube`, or `text-box-outline`. Links to
other origins don't open. Tapping the active page returns to its `path`; the
tablet's Back button navigates within the page. A tablet with `pfms` set and
no `pfms` block here is a config error.

`event` (optional) configures Event Mode. It needs the `pfms` block:

```json
"event": {"switch": "input_boolean.event_mode", "page": "/line?kiosk"}
```

- `switch` is an `input_boolean` helper that is on during an event. If HA
  can't report its state, tablets stay in their current mode.
- `page` is the path on `pfms.url` to show during an event, starting with `/`.
- A tablet with `event_screen` shows that page while the switch is on, with
  the gate and bathroom buttons beside it. **Staff only** asks for the admin
  PIN and brings back the usual screen until the tablet has been idle for
  `idle_return_seconds`.
- `gate.hold` (optional, in the `gate` block) is an entity that is `on` while
  anything holds the gate open. When it is `on` and `gate.cancel_timer` is
  `idle`, something else holds the gate open, so the event screen hides the
  gate button.

A build rejects a config key it doesn't know, so add a new key to the config
only after every tablet has updated to a build that reads it.

To make it in HA: Settings → Dashboards → Add dashboard (URL `freshcoat-config`,
not in the sidebar, not admin-only, since the tablets' users aren't admins),
then ⋮ → Edit → ⋮ → Raw configuration editor, and paste the config. The
tablets reload it as soon as it's saved, on every reconnect, and from the
admin panel.

`devices` is keyed by the name of the HA user each tablet signs in as, so
give each tablet its own non-admin HA user. Each sets `kiosk`,
`keep_screen_on`, and `show_marker`, and optionally:

- `turn_map` (default `true`): `false` hides the warehouse map's turn
  button (for wall-mounted tablets).
- `show_printers` (default `true`): `false` hides the 3D printers on the
  warehouse map.
- `pfms` (default `false`): `true` adds navigation to the `pfms` pages.
- `event_screen` (default `false`): `true` switches the tablet to the event
  screen during an event. Needs the `event` block.
- `event_switch` (default `false`): `true` adds the **Event Mode** switch to
  the main screen. Needs the `event` block.
- `wireless_debugging` (default `false`): `true` keeps Android's Wireless
  debugging on, so a paired computer can still reach the tablet with `adb`
  after a restart or a Wi-Fi drop. Needs Android 11 or newer and Device
  Owner; see [Keeping wireless adb on](#keeping-wireless-adb-on).

The admin PIN's hash: `bun scripts/pin-hash.ts`, type the PIN, paste the
output into `admin.pin_hash`.

## Setting up a tablet

One visit, with a laptop that has `adb` (Android platform-tools).

1. **Developer options:** Settings → About tablet → tap **Build number**
   seven times. Then Settings → System → Developer options → **USB
   debugging** on.
2. **Connect:** USB cable, `adb devices`, accept the prompt on the tablet.
   Android 9 and 10 have no Wireless debugging; to finish over the network,
   run `adb tcpip 5555`, unplug, and `adb connect <tablet-ip>:5555` (this
   lasts until the tablet reboots, which is all setup needs).
3. **No accounts:** Android only makes an app Device Owner on a tablet with
   no accounts. Settings → Accounts → remove each. If one can't be removed,
   factory reset and skip adding any.
4. **Install** the APK from the latest
   [release](https://github.com/TomSawyerLabs/FreshCoat/releases):
   `adb install freshcoat-<build>.apk`
5. **Make it Device Owner:**
   `adb shell dpm set-device-owner com.tomsawyerlabs.freshcoat/.kiosk.KioskAdminReceiver`
6. **Sign in:** open FreshCoat. The URL starts as
   `http://homeassistant.local:8123`; to start it at your own address,
   open it with
   `adb shell am start -n com.tomsawyerlabs.freshcoat/.MainActivity --es ha_url https://<your-ha>`.
   Then the tablet's HA username and password. It locks down as soon as the
   config loads.
7. **Leave USB debugging on.** It's the way back in when something goes
   wrong; without it, the only way in is a factory reset. Do turn network
   adb back off (reboot the tablet, or `adb usb`).

After that nobody needs to visit the tablet: it updates itself, and an
admin can restart it from the admin panel.

FreshCoat can't be uninstalled while it's Device Owner. To take a tablet
out of service, factory reset it.

### Keeping wireless adb on

Android turns Wireless debugging off when the tablet loses Wi-Fi or moves to
another access point. With `wireless_debugging` set to `true`, FreshCoat
turns it back on. You still need to do two things on the tablet:

- **Trust each access point.** Android trusts each BSSID separately, so one
  physical access point can prompt more than once (2.4 and 5 GHz). On an
  untrusted one, Android prompts on screen and turns Wireless debugging back
  off. Check **Always allow on this network**, then tap **Allow**. Until you
  do, FreshCoat tries again once an hour and whenever the tablet reconnects.
- **Keep the pairing.** Android forgets a computer that hasn't connected for
  7 days. To stop that, turn on **Disable adb authorization timeout** in
  Developer options.

## Updates

CI builds every push to `master` and publishes a GitHub Release
`build-<n>` holding the signed APK and a `pin.json`:

```json
{"version_code": 42, "version_name": "0123456789ab", "apk_url": "https://…/freshcoat-42.apk", "sha256": "…"}
```

A release is not a deploy. The tablets poll the pin URL named in the site
config (`update.pin_url`), which ops publishes; to roll out a build, copy
its `pin.json` into ops. A tablet installs a pin whose `version_code` is
higher than its own, after checking the APK's SHA-256 against the pin,
once nobody has touched the screen for 2 minutes. Android's installer
refuses an update signed with a different key, and never installs a lower
`version_code`, so a rollback is a new commit (a revert) and a new pin.

`version_code` is the number of commits on `master`, so builds only ever
count up.

## Building

Needs JDK 17+ and the Android SDK (`local.properties` → `sdk.dir`).

```bash
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

Release builds need the signing key in the environment
(`FRESHCOAT_KEYSTORE`, `FRESHCOAT_KEYSTORE_PASSWORD`, `FRESHCOAT_KEY_ALIAS`,
`FRESHCOAT_KEY_PASSWORD`); CI takes them from the repo's secrets
(`FRESHCOAT_KEYSTORE_B64` is the keystore, base64). An update must be
signed with the same key as the installed app, so the keystore is backed up
outside GitHub.

## Layout

- `ha/` — the `HomeAssistant` interface and its one backend,
  `WebSocketHomeAssistant`; HA's login flow (`HaAuth`); the encrypted login
  store.
- `config/` — the site config read from HA.
- `lights/` — Off / Half / On logic, the same rule as HA's `script.set_lights`.
- `map/` — the shop map (`FloorPlan`) and the warehouse map: geometry
  (`WarehouseGeometry`), tap targets (`WarehouseScene`), drawing in layers
  (the floor once, fans, then live state), the FRC field.
- `kiosk/` — Device Owner policy, the admin PIN.
- `update/` — self-update.
- `weather/`, `calendar/`, `music/` — reading the forecast, events and synced lyrics.
- `ui/` — the screens.

Debug builds also have `.preview.PreviewActivity`: the main screen with
made-up data, for checking layouts on an emulator. `--es rtsp_url rtsp://…`
points its cameras at a real stream, and `--es dashboard <file>` draws a real
`freshcoat-config` dashboard (pushed to the device, never committed) with
made-up states. Where FreshCoat is the home app (Device Owner), add
`-f 0x18000000` so it opens in a task of its own:

```bash
adb push site.json /data/local/tmp/site.json
adb shell am start -f 0x18000000 -n com.tomsawyerlabs.freshcoat/.preview.PreviewActivity --es dashboard /data/local/tmp/site.json
```
