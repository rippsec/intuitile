# Roadmap

Plan only: nothing here is built yet. Effort: **S** a few hours of work, **M** about a day, **L** several days.

## What constrains the plan

- The app is plain Java with no libraries and no Gradle (about 6,800 lines, APK about 350 KB). It stays that
  way: no Kotlin, AndroidX or `RecyclerView`. `ListView` and custom views cover the needs below.
- A launcher cannot tile, stack or focus **other apps'** windows. Tiling is possible only for what the
  launcher draws itself (widgets in a space).
- `Main.java` is about 1,700 lines and should be split before large features are added.

## Already there

Android widgets (`AppWidgetHost`), spaces, gaps as widgets, hold-to-resize and reorder, sketch notebook,
status line in fullscreen mode, backup and restore.

## Phase 1: fix and tidy

| Item | Approach | Challenge | Effort |
|---|---|---|---|
| Split `Main.java` | Done: sketch widget and web page. Next: app lists, widget panel, notifications | Check every screen afterwards | M |
| Menu navigation | Done: a fixed, highlighted *back* on every window, and the system Back key does the same | | |
| Settings organisation | Done: search over all entries. Next: a full screen list instead of a small window | Settings rebuild the screen on change | M |
| Hold a widget: its settings too | Done: clock, status, media, pinned apps. Next: more per widget as they gain options | | |
| Bottom transparency | Done: Android's own navigation strip stayed visible after a rebuild | | |
| Status line position | Done: can sit under Android's status bar (with fullscreen off) | | |
| Animations off by default | Done: setting under Look; a finger still drags pages | | |
| Focus mode | Done: hold an empty spot; only clock and status row until *exit focus*, no screen lock | | |
| Scrollable pinned box | Done: no limit, 3 to 10 rows shown | | |
| Clock: seconds, next alarm | Done: both off by default, in the clock's hold panel | | |
| World clock | Done: its own widget with a searchable list of zones | | |

## Phase 2: window look (bspwm and retro)

| Item | Approach | Challenge | Effort |
|---|---|---|---|
| Gaps and border width | Done: four gaps, line width 1 to 6 px and its own colour | | |
| App list as a window | Done: app lists and search, full or tiled | | |
| Unicode borders | A `Drawable` that draws box characters (`┌─┐│└┘`, double, `+---+`) to fit any size | **Bundled fonts lack U+2500-259F**: add the range and draw borders with one font | M |
| ASCII art frames and dividers | A few styles drawn for this project | Art on asciiart.eu has its own authors: do not copy it into this repository without permission | M |
| Frutiger Aero theme | Gradients, gloss highlight, rounded boxes, as a theme style with static drawing | Real blur needs Android 12 and costs performance: leave it out | M |
| Live wallpapers | `FLAG_SHOW_WALLPAPER` and the system's live wallpaper chooser | Battery use depends on the wallpaper; shade and pywal colours will not apply | S |

## Phase 3: widgets and apps

| Item | Approach | Challenge | Effort |
|---|---|---|---|
| Same widget in several spaces | Layout names get an instance suffix; widgets become objects with their own start and stop | Largest refactor: today each widget is a single field | L |
| Categories in the app list | `ApplicationInfo.category`, plus a manual choice per app | Many apps declare no category | M |
| Sort by screen time | `UsageStatsManager`, needs *usage access*, which the owner is willing to grant | Sensitive permission: optional, never exported | M |
| History widget | Recent and most used from the same data; score = sum of `exp(-age / half life)` over launches | Without usage access, only launches from here are known | M |
| Gallery widget | A few recent pictures, tap to open | Needs photo access, or the user picks a folder | M |
| File widget | Browse one folder chosen with `ACTION_OPEN_DOCUMENT_TREE` | Avoid the all-files permission | M |
| Terminal widget | Done: its own SSH client and terminal, tiled into a space, full screen on demand | Local shell would need a pseudo terminal (native code): ssh only for now | |
| Night Light without a computer | Today the bar switches it after a one time `adb shell pm grant ... WRITE_SECURE_SETTINGS`. Next: ask Shizuku for it, or pair with the phone's own Wireless debugging | Shizuku is another app and must be started after each reboot; pairing means writing adb's pairing protocol here | M |
| Other apps as tiles | Open apps at a tile's place: `ActivityOptions.setLaunchBounds` in freeform mode, or two at once with `FLAG_ACTIVITY_LAUNCH_ADJACENT` (split screen). The app runs in its own window over the launcher; the space only reserves its place | Needs the developer option *freeform windows* (and a reboot) on phones that do not declare `freeform_window_management`; a launcher cannot draw another app inside its own window | L |
| Security widgets | VPN on or off (`NetworkCapabilities.TRANSPORT_VPN`), private DNS name, buttons that open chosen security apps | A launcher cannot edit the hosts file (needs root) or truly lock apps | M |
| Hidden apps ("vault") | Hide chosen apps from lists and search | This is hiding, not protection; use Android's private space or a work profile for that | S |

## Phase 4: tiling inside a space

Done as a first step: a widget can sit **beside** the one before it (hold it, *beside the one before*), with
*wider* and *narrower* setting its share of the row.

A space becomes a binary tree, as in bspwm: each node splits horizontally or vertically with a ratio, each
leaf holds a widget. Hold a widget to split, swap, rotate, resize the ratio or focus it full screen. The
current single column is the simplest such tree, so existing layouts convert. Depends on phase 3 instances. **L**

## Performance, checked in every phase

Measure before and after: cold start, memory, APK size. Nothing runs while the launcher is hidden. Seconds,
live wallpaper, gradients and animations are opt-in.

## Library choices

None needed. The colour picker, pager and widgets are already written here.
