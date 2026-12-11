# Starter App

A small working Android app (Kotlin Multiplatform + Compose Multiplatform) that already looks like
GoalFlow and Atlas: the theme, gray outlined cards, the side menu with Settings pinned at the bottom,
the floating bottom toolbar, and a settings page with Appearance. Clone it and start building your
app on top. Rules for the look are in `../claude/STYLE_GUIDE.md` (beside this repo, not inside it).

## Start a new app

```bash
git clone <this repo> MyApp && cd MyApp
./rename.sh "My App" com.mycompany.myapp Indigo
./gradlew :app:assembleDebug
```

`rename.sh` sets the app name, package (and moves the source folders) and the default accent
(Teal, Indigo, Purple, Sky, Green, Orange, Rose or Copper; optional). Run it once, first. To start
fresh in git: `rm -rf .git && git init`.

Install on a phone or emulator: `./gradlew :app:installDebug`. Or open the folder in Android Studio.
If your Mac differs, fix `sdk.dir` in `local.properties` and `org.gradle.java.home` in
`gradle.properties` (or delete that line when JDK 17+ is on your PATH).

## What's in it

| Piece | File | Came from |
|---|---|---|
| Accent palettes, light/dark/AMOLED | `theme/AccentColor.kt`, `theme/Theme.kt` | GoalFlow (`AccentColorPalette.kt`, `Theme.kt`); Indigo, Rose, Copper and the AMOLED/dynamic order from Atlas |
| 16dp shapes, typography | `theme/Theme.kt` | GoalFlow |
| `appCardBorder()`, `readableItemColor()`, `AppCard`, `SettingsGroup`, chips | `ui/Components.kt` | GoalFlow (`FloatingAddBox.kt`, `StickyNotesScreen.kt`, `SettingsScreen.kt`); `AppCard` and chips from Atlas |
| Side menu, Settings pinned at the bottom | `ui/SideMenu.kt` | GoalFlow `SideMenu.kt` (list layout only), via Atlas |
| Floating bottom toolbar, 28dp | `ui/BottomBar.kt` | GoalFlow `App.kt` (`FloatingBottomBar`), via Atlas |
| App shell, gray top bar, back handling | `App.kt` | GoalFlow `App.kt`, simplified |
| Settings with Appearance | `ui/Screens.kt`, `data/Settings.kt` | GoalFlow `AppearanceSettingsScreen.kt`, via Atlas |
| Sample list + detail screens | `ui/Screens.kt`, `data/Items.kt` | New; follows GoalFlow's card rules |
| Icon picker over all 936 Ionicons, with search (`IconPickerSheet`) | `ui/IconPicker.kt`, `ionicons/IconSearch.kt` | New; used by the sample items' Icon row |
| Platform pieces (`expect`/`actual`) | `Platform.kt`, `androidMain/`, `iosMain/` | GoalFlow `Platform.kt` pattern |

## Layout

- `app/`: the Android app shell (just `MainActivity`).
- `shared/`: all the UI and logic, in `commonMain`, so it can run on iOS later. Phone APIs go
  behind `expect` in `Platform.kt` with the `actual`s in `androidMain` / `iosMain`.
- Navigation has no library: `Destination` picks the screen, and an open item shows its detail
  screen. Settings are saved in SharedPreferences (NSUserDefaults on iOS).

## Icons

- Every icon is an [Ionicon](https://ionic.io/ionicons) (8.0.13, MIT): 421 shapes in outline
  and filled, plus 94 brand logos (936 icons, no sharp style). There is no Google icons library.
- Use them as `Ionicons.HomeOutline`, `Ionicons.Home`, `Ionicons.LogoGithub`. Outline on
  screens; filled for selected and ticked states and the section you're on (see
  `Destination.icon(selected)`).
- They're generated Kotlin in `shared/.../ionicons/`, one file per shape, plus
  `IoniconsIndex.kt` (`Ionicons.all`, `Ionicons.byName("heart-outline")`) and `Ionicons.kt`.
  Don't edit them by hand. To remake them, from the app folder (beside `code/`):
  `claude/ionicons_update/tools/make_icons.sh code`.
- If you save an icon choice, store its Ionicons name (`"restaurant-outline"`), and never rename
  a stored name.

## Next steps

- Replace the sample `Item` (in `data/Items.kt`) with your model. It's in memory only; add Room or
  DataStore when you need saving (GoalFlow uses Room + DataStore).
- Item icons are stored by Ionicons name; never rename a stored name.
- Edit `ui/Destination.kt` for your sections, and `ui/Screens.kt` for your screens.
- Add a launcher icon (`res/drawable/ic_launcher_foreground.xml`).
- iOS: the targets are declared (`iosArm64`, `iosSimulatorArm64`) but the iOS app wrapper isn't
  included, and the `iosMain` code wasn't compiled on the Mac this was made on (no Xcode there).
  GoalFlow's `iosApp/` is the model for adding it.

## Versions

Gradle 9.2.1, AGP 8.13.2, Kotlin 2.2.21, Compose Multiplatform 1.9.3, minSdk 26, compileSdk 35 (the
same as GoalFlow).
