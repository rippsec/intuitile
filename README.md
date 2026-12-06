# intuitile

**intuitile-launcher**: intuitive + TUI + tile. Inspired by the [bspwn](https://github.com/rippsec/bspwn) desktop;
it is not related to the `bspwm` window manager.

A minimal, text-only Android home screen.
Plain Java, no libraries, no background work of its own. Android 5.0 or newer.

- **Spaces:** the screens you swipe between. Add blank ones, rename, reorder or delete them and pick which is
  home (hold an empty spot). Widgets (notifications, sliders, clock, status row, media, pinned apps, and
  buttons that open the app or work list) can be placed in any blank space. Search, apps and work are spaces too.
- Tapping the clock opens the default clock app. It can also show seconds and the next alarm (both off by default).
- **Hold a widget** to make it bigger or smaller, taller or shorter (room above and below, the text keeps its size), move it up or down, or remove it; changes show as you tap.
  The clock, status row, media and pinned apps also offer their own *settings* there.
  Widgets are evenly spaced; add **gap** widgets (as many as you like) where you want more room.
  A **filled gap** is the same with the widget background (and frame) behind it, like an empty widget.
  The widget that takes the room left over keeps its content at the middle of the space, so the clock stays
  in place when widgets are added above or below it (as far as its own box allows).
- **Spaces window:** every space and its widgets as one tree. Tap a space to fold or unfold it (folded ones
  show how many widgets they hold), hold it to rename it, make it home or delete it. Tap a widget for its
  options, drag `≡` (on the right) to move a widget, also into another space, or a whole space with its
  widgets. *[+] add* adds a widget to a space, *[+] new space* at the end of the tree adds a space.
- **Endless swiping** (Layout, off by default): past the last space comes the first again.
- **Gaps:** the edges either uniform (one value) or free (top, bottom, sides), and between widgets on its own.
  The tallest widget in a space grows into the room that is left; app list widgets share it evenly.
- **Side by side:** hold a widget and choose *beside the one before* to tile it to the right of the widget
  above it; *wider* and *narrower* set its share of the row, live.
- **Widgets here** lists a space's widgets in order: drag `≡` to move, `[x]` to remove, tap for settings.
  **Add widgets** is its own window.
- **Notifications** widget: tap the heading to show the icons of the apps with something unread (scroll
  sideways if there are many); tap one to open the app. The full list is in the widget's settings (hold it). For privacy the icons are
  hidden again whenever you leave the launcher. Widgets *fill* the space from the top gap to the bottom
  gap, so every space lines up, or sit *centred*.
- **Apps tiled / work tiled** widgets: the app lists inside a space, filling it between the gaps; two in one
  space share it evenly. The keyboard opens when you swipe to them (if auto keyboard is on).
- **Termux** widget: your saved connections (a name and a command such as `ssh user@host -p 22`); tap one to
  open it in Termux. Termux's F-Droid or GitHub builds run it directly (allow it when asked, and set
  `allow-external-apps = true` in Termux's `termux.properties`); the Play build takes no commands from other
  apps, so the command is copied and Termux opened for you to paste. Connections stay on the phone and are
  not exported.
- **Terminal** widgets (*Add widgets* → `[+] terminal`, as many as you like): a terminal tiled into a space,
  like a terminal window in bspwm. It lists the saved connections that are `ssh` commands; tap one and the
  session opens right in the tile, with its own SSH client (no Termux needed). Type with the phone's keyboard;
  the key row adds ESC, TAB, CTRL, ALT, `- / | ~` and arrows (held arrows repeat). Drag up and down to scroll
  back (in full screen programs such as `less` or `vim` it moves as the arrows do); drag sideways to change
  space. The title row has keyboard, full screen and disconnect buttons; Back leaves full screen. A tile too small to type in goes full screen by itself when the keyboard opens. Holding the
  terminal gives paste, copy and text size; holding its title row gives the widget's panel. Sessions keep
  running while you use other spaces or apps, until the shell ends.
  - SSH: ECDH P-256 key exchange, AES-CTR with HMAC-SHA2 (encrypt-then-MAC first), host keys Ed25519 (where
    Android offers it), ECDSA or RSA. Strict key exchange (the Terrapin fix) when the server offers it.
  - The first time a computer is met, its key fingerprint is shown and you type `yes`, as with ssh; a changed
    key is refused with a warning. *Known computers* in the widget's settings forgets one.
  - Log in with a password (asked in the terminal, never saved) or with *this phone's key*: an ECDSA key made in
    Android's keystore that cannot be copied off the phone. Add the line it shows to `authorized_keys` in the `.ssh` folder of your home on each computer.
- **World clock** widget: the time in cities you pick from Android's own list (offline), with the weekday.
- **Animations** are off by default (under *Look*): pages and windows appear at once.
- Hold an empty spot and choose **Layout** for the static bar, tiled pages and gaps.
- **Bar** (on by default): like polybar, a boxed line as wide as the widgets on every space, always below
  Android's status bar and the camera. Hold it to choose and order its modules: time, notifications `*`,
  camera and microphone (red while an app uses them), ringer, network (tap for the network panel),
  volume (tap to mute or unmute) and brightness (tap to switch Night Light) with level bars: slide on the level bar
  at once, slide up or down on the icon, or hold and slide (up and down or sideways as chosen), weather
  (icon, icon and temperature, or temperature, in °C or °F), lamp, battery, a spaces button (opens the spaces
  window, to add and arrange spaces) and a gear for the settings.
  The first sits on the left, the others on the right, sliding sideways if they do not all fit. Icons only unless you choose to show the battery %.
  Holding the thin strip above the bar opens the same menu as holding an empty spot. Tap the `*` for a second row with the
  icons of the apps that have notifications; tap one to open it.
- **Android widgets** of installed apps can be placed in blank spaces (*Widgets here*, *Android widget*).
- **Sketch pad** widget (draw right in the space, with its own eraser button, resize it by holding its buttons, or go full screen. The sketch in a space starts locked: read only, so nothing draws or erases (tap the padlock), and a
  notebook keeps named sketches on the phone): pen, lines, boxes, arrows, eraser, undo; saved as you draw, exportable as PNG.
- **Backup:** export spaces, look, pinned apps, renames and wallpaper to a file and import it on another phone.
  Imports are strictly checked and shown first. Android widgets are set up again with one tap each.
  The weather place, notification list and sketch are not included.
- **Your own widgets:** see [docs/WIDGETS.md](docs/WIDGETS.md).
- **Home:** clock, date, media controls and as many pinned apps as you like, in a box that
  scrolls (hold it to choose how many rows show, and for an optional scrollbar on its right).
- **Weather:** tap "enable weather" to allow approximate location, or long-press to type a city instead.
  Coordinates are rounded (to about 10 km from location) and sent to [Open-Meteo](https://open-meteo.com/)
  (data CC BY 4.0). It refreshes at most every 30 minutes, only while the home screen is shown.
  Tap the weather to open your weather app.
- **Media controls:** title, progress bar (tap or drag to seek) and previous / play / next for whatever is playing; tap the title to open the player.
  Android requires **notification access** for this (tap the hint on the home screen).
- **Sorting:** name A-Z or Z-A, newest installed, most used, or recently opened (both count only launches made
  from this launcher).
- **Swipe right:** search the web. What you type opens in your default browser (DuckDuckGo, Google, Brave,
  Startpage or Bing; an address is opened directly), or is shared to an installed AI app (Claude, Gemini,
  ChatGPT and others) or any app you pick. Tap the line under the box to switch. The page can be turned off.
- Lists that can be rearranged are dragged by their `≡` handle.
- Menus have one look: the title bar holds `[< | >]` on the left: back (as Android's Back), and the next settings
  window in turn (Settings, Look, Theme, Colors, ... round and round), and `[x]` on the right to close it. The next
  window is up before the last one goes, so nothing behind them can be tapped by mistake;
  everything else is plain rows with names on the left and values on the right; hex colors are shown in
  their own color. A section's options are set in by a tab, and *search...* stays at the top. The bar's modules, the gaps, the line width and the widget background opacity
  change on screen as you set them.
- **Colors:** widget background, text, dim text, accent, and the solid wallpaper color. A wallpaper picture can
  also be darkened. The widget background has its opacity right below the picker. The solid wallpaper follows
  the widget background only until either is changed: from then on each keeps its own color. Every color is picked the same way: a square for saturation and brightness, a hue bar, the
  hex code on its own color, *use this color* filled with it, and swatches to start from (the theme's colors, the last ones used, the wallpaper picture's).
- **Text size** (Look, 70 to 150%): every text at once, widgets, app lists, the bar and menus. A widget made
  bigger or smaller by holding it keeps that step on top. The app list's search hint shrinks to fit when a
  wide font or a large size leaves it too little room.
- **Text style** (Look): none, fill, frame, shadow or glow. The chosen one opens to show its own settings: the fill
  color (and the line color for frame) or the shadow or glow color, and an opacity slider.
- Menus are as wide as the spaces (the same side gaps) and all of the same height, so `<` and `>` stay in one
  place from window to window; with the keyboard up they shrink to fit above it. A menu longer than the window shows a scrollbar on
  its right, and settings windows start with a *search...* row: type in it and the matching settings take the
  place of the window's rows, each under the place it is found (for example *Layout* above *endless swiping*). Opening the settings (the gear) puts the
  keyboard up in that row at once, as the app drawer does; **Settings keyboard** (Look, on by default) turns it off.
- Text fields (app search, settings search, web search) have a blinking block cursor, as a terminal does
  (Android 10 and newer).
- In any menu, Android's Back goes up one level, like the *< Back* button.
- **Long press on empty home screen space:** wallpaper, lines and frames, or all settings. Settings are grouped
  in sections that open one at a time, and can be searched.
- **Double tap** on empty space of the home or search page turns the screen off (Android 9+). It needs the
  launcher's accessibility service, which receives no events and cannot read the screen. Note that some banking
  apps object to any enabled accessibility service.
- **Brightness and volume sliders** (off by default, under widgets). Brightness needs "modify system settings"
  and switches adaptive brightness off when used.
- **Lines & frames:** one switch for the frames around widgets, pinned apps, app lists and the search page, its
  own for the frame around the status bar, and lines between apps, each optional, in their own color and a
  width you set, from 1 to 16 px.
- **Swipe left:** every app, alphabetical, with the keyboard ready (this can be turned off). Type to filter; the keyboard's Go key opens the first match.
- **Swipe up** (Apps, off by default): the app list over any blank space; swipe down at its top, Back or Home
  closes it. The bar stays in sight above it. With a work profile, the icon in its header switches between
  personal and work apps.
- **App lists** start with *Notifications* and then *Pinned* (the same apps as the pinned widget); both fold.
- **App list and search look:** full screen, or a *tiled* window with a border and the wallpaper around it. The keyboard
  button above the list chooses whether the keyboard opens by itself.
- **Long-press:** a text menu to pin, unpin, rename, open app info, force stop (on Android's app page; a
  launcher may not stop apps itself) or uninstall (Android asks to confirm; preinstalled apps can be disabled); pinned apps can also be moved up and down.
- **Settings** (gear above the app list): 18 color themes, a color picker or hex codes, saving your own themes, a wallpaper that runs on behind the navigation buttons, colors taken from your wallpaper, six fonts, text styles for readability (box,
  frame, shadow, glow), wallpaper (a picture with adjustable shade, or a solid color; choosing a theme brings
  back its own background, and *show the picture again* under Wallpaper undoes that), which widgets
  show, the style of the audio buttons and of the notification marks.
- **Notifications:** with notification access, a section at the top of each app list, and a line at the top of
  the home screen, show the apps with unread ones. Apps also get a red mark (`*`, `[3]`, `[!]` or off). Swiping a
  notification away does not clear it: it stays until you open the app from the launcher, tap the notification,
  the app withdraws it, or you choose "mark all as read" (before Android 8, any removal clears it). Only the
  sending app, a number identifying each notification, two flags and whether it is a media player are read,
  never the text. That list stays on the phone.
- **Status line below Android's** (off by default, when fullscreen is off): the launcher's own line without
  hiding the system bar.
- **Fullscreen** (off by default): hides Android's status bar on the launcher and shows its own line with the time,
  silent or vibrate mode, unread apps, network and battery. Swipe from the top edge for the system bar.
- **Letter headings:** when sorted by name, tap a letter to close or open its group. The button beside the sort
  closes or opens everything at once.
- **Shared names:** apps with the same name get their maker added, taken from the package name.
- **App icons** (off by default): the original icons, monochrome ones, or Nerd Font symbols chosen from the
  app's name or category, so newly installed apps get one too.
- **Work profile:** work apps get their own page, which appears only when such a profile has apps.
- **Fast start:** the app list is cached on the phone and refreshed in the background.

## Permissions

| Permission | Used for | Needed? |
|---|---|---|
| Notification access | media controls and notification marks; never reads notification text | optional |
| Accessibility service | locking the screen on double tap, nothing else | optional |
| Modify system settings | the brightness slider only | optional |
| Write secure settings | switching Night Light straight from the bar (a moon shows while it is on); Android only allows it once you give it over adb: `adb shell pm grant dev.intuitile.launcher android.permission.WRITE_SECURE_SETTINGS` | optional |
| Approximate location | local weather, rounded to about 10 km before it is sent | optional |
| Internet | the weather lookup and terminal connections, nothing else | |
| Network state | the Wi-Fi or mobile icon in fullscreen mode | |
| Request uninstall | the uninstall menu entry; Android always asks to confirm | |

## Build

Needs JDK 17+, `zip`, and an Android SDK with `platforms;android-35` and `build-tools;35.0.0`
(set `ANDROID_HOME` to its location; `JAVA_HOME` is used when set).

```sh
./build.sh            # build/intuitile-launcher.apk
./build.sh install    # build and install over adb
```

The first build creates `signing.keystore`. Keep it: updates must be signed with the same key.

## Fonts

- `assets/fonts/`: JetBrains Mono, Terminus, Tinos, 0xProto and Adwaita Mono; copyrights and licences in
  `assets/fonts/NOTICE.txt`.
- Atkinson Hyperlegible Mono, SIL Open Font License (`assets/OFL.txt`).
- `assets/icons.ttf`: a few Material Design Icons (Apache License 2.0) taken from
  [Nerd Fonts](https://github.com/ryanoasis/nerd-fonts)' patched Hack (MIT License).

## License

GPL-2.0-only (`LICENSE`), copyright rippsec and contributors. The font keeps its own licence.
