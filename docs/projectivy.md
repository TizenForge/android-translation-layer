# Projectivy Launcher

Projectivy Launcher 4.74 is the Home screen of the TV. The APK is not changed. ATL leaves out only the libraries of other processors. This page has the result of each option and each screen.

## Results

- `works`: the option has its effect, and the value stays after a restart of the app.
- `locked`: the app shows "Premium only!" or a gray row. The purchase needs Google Play.
- `not possible on Tizen`: the proof names the missing part.

`tests/projectivy/run.py` checks the rows in the desktop build, see [Projectivy Launcher](testing.md#projectivy-launcher). For the effect, it compares a picture of the home screen with the changed value and a picture with the first value. A proof with "On the TV" comes from the TV.

The launcher saves a change of a category or a channel when its page closes.

## Settings

All options that the table below does not name work. The test showed their effect on the home screen, the cards, the wallpaper, the status bar, the left headers or the text. These options are:

- General: Enable channels, Programs per channel, Check for updates.
- Appearance: Load cards while scrolling, Accent color, and Hide status bar on scroll.
- Appearance → Categories / Channels: all options except "Tint customized icons".
- Appearance → Cards: all options. "Icon pack" shows "No icon pack installed".
- Appearance → Cards → Focused card and Program cards: all options. A focused program plays its H.264 preview.
- Appearance → Wallpaper: Image transition, Update frequency, Display mode, In case of bad ratio/quality, Minimum accepted width, and all options of Picture adjustment.
- Appearance → Status Bar → Clock and Icons, Appearance → Left headers, Appearance → Launcher Idle Mode: all options.
- Appearance → Font: Choose from list, Bold, Italic, Size.
- Power: …and upon resuming from standby, Ignore idle mode during media playback, Shutdown action.
- Parental Control: the options after "Set a new parental code".
- Remote Control: both options.
- Accessibility service: Use alternate config, Volume buttons fix, Enable button remapping, Show reminder.
- Display Profiles: Profile Name, Preview, and the three options of Display profiles association.

| page | option | result | proof |
|---|---|---|---|
| General | Change application language | works | The menus change to the new language and keep it after a restart. |
| General | Change default launcher | works | On the TV, a bar asks "Use Projectivy Launcher as Home?" with the answers Cancel and Use. If Projectivy is the Home app already, the row opens nothing, as on Android. |
| General | Override current launcher | works | The accessibility service opens Projectivy at the TV start. The service sees only windows of Android apps, so it does not react when Samsung Home is in front. |
| General | Enable anonymous usage reports, Enable anonymous crash reports | works | The value reaches Firebase. Firebase sends nothing, because the TV has no internet access and no Google services. |
| Appearance → Categories / Channels | Tint customized icons | locked | "Change icon" shows "Premium only!", so no customized icon exists. |
| Appearance → Wallpaper | Launcher wallpaper | works | None, Wikimedia Commons, Dynamic colors and Default wallpaper work. Reddit shows no picture, because Reddit stopped this interface. Media file, Media folder and Focused program are locked. |
| Appearance → Wallpaper → Video wallpaper | Ignore update frequency | works | On the TV with a delay of 15 s, the clip repeats with the option off (38 s in the test). With it on, the clip ends after one run of 12 s and the player closes. |
| Appearance → Wallpaper → Video wallpaper | Dynamic color update frequency | works | On the TV, the cards and the status bar take the color of the clip each 2 s. |
| Appearance → Wallpaper → Video wallpaper | Volume | works | On the TV, the player gets audio packets with 0.5 and no audio packets with 0. |
| Appearance → Wallpaper → Video wallpaper | Use hardware rendering (tunneling), Enable decoders fallback | works | On the TV, the clip plays with the option on. Tizen always decodes and shows a video in the hardware, so the picture does not change. |
| Appearance → Status Bar | Manage notifications permission | works | The row opens the notification page of ATL. |
| Appearance → Status Bar | Show system status bar | not possible on Tizen | Tizen has no status bar. The option changes only `FLAG_FULLSCREEN`. |
| Appearance → Font | Font (Google Fonts) | locked | The row is gray and has the premium badge. |
| Input | Prefer internal TV View | works | On the TV, the card of HDMI 3 shows the input in both cases. With the option off, the log has the `VIEW` intent of the TV input. With it on, the log has `InternalTvActivity` directly. |
| Input → Enable inputs | HDMI 1 to HDMI 4 | works | The card of the input goes away and comes back. On the TV, the card of HDMI 3 shows the connected device. A card of a port without a device opens the page with the name of the input. |
| Input → Enable inputs | Input sources popup | not possible on Tizen | The popup belongs to one of six vendor packages, for example `com.mediatek.wwtv.tvcenter`. |
| Power | Autostart on boot, Autostart delay (seconds) | works | On the TV, HDMI 1 and an app open 15.7 s after the start. With a delay of 20 s, HDMI 1 opens after 35.7 s. |
| Power | Auto shutdown when the HDMI input signal stops (experimental) | works | The accessibility service must be on, and the input must be open for more than 30 s. On the TV, the disconnected state of HDMI 3 brings the launcher to the front, and the dialog "The TV turns off in 29 s" opens. |
| Power | Prevent system automatic shutdown when idle | works | The accessibility service must be on. On the TV, the launcher reports user activity each 60 s, and the TV logs "Reset timeout" for each report. |
| Power | Enable internal idle detection, Idle timeout (hour:min) | works | On the TV, the message "User inactivity detected, shutdown in 60s" appears. The launcher checks each 60 s, so with a timeout of 30 s the message appears at the next check. |
| Power | Action on idle | works | On the TV, a key cancels the countdown. Without a key, "Shutdown" opens the power dialog and the TV turns off, "Screen off" turns the panel off, and "Screensaver" starts the screensaver of the TV until a key comes. |
| Parental Control | Set a new parental code | works | The launcher asks for the new code. |
| Accessibility service | Show Accessibility settings | works | The row opens the accessibility page of ATL. |
| Display Profiles → Display profiles list → Default Profile | Full Screen preview | works | On the TV, the menu goes away and the HEVC test video fills the screen. Back closes the preview. |
| Display Profiles → Display profiles list → Default Profile | No picture manager loaded | not possible on Tizen | The picture managers need the vendor classes `com.droidlogic.app.SystemControlManager` or `com.droidlogic.app.tv.TvControlManager`. |
| Display Profiles → Display profiles list → Default Profile | Delete profile | works | The row asks for a confirmation. |

## Other screens

These screens work: Edit categories, Edit channels, Watch Next, About → Projectivy Launcher and About → This device. Manage settings can export, import and reset the settings, and it makes an automatic backup. Install 3rd party apps downloads and installs plugins, icon packs, file managers, tools, and the APK of a custom URL or a Downloader code. "Change icon" with a picture is locked in Edit categories and Edit channels.

| screen | entry | result | proof |
|---|---|---|---|
| Manage settings | Themes | locked | "Premium only!" |
| About | Getting premium | locked | The page opens and tells that the Google services are missing. "Activate license" opens the page for a license key. |
| About | This wallpaper | works | "Next" changes the picture. "Set as user wallpaper" is locked. "View" is gray, because Wikimedia gives no link. |
| Home | Samsung Home, Projectivy, TV Apps, Mobile Apps, HDMI 1 to 4 | works | On the TV, the cards open Samsung Home, the launcher, the apps and the connected input HDMI 3. |
| Home | Card menu, category menu, Reorder, Ambient Mode | works | The menus open, and the change stays. |

## Hidden screens

The launcher shows these entries only on devices that have the named part. They are all not possible on Tizen. The root commands are for partitions and packages of Android, so a root operation of the System root helpers cannot replace them.

| entry | missing part |
|---|---|
| Block Google Play self update | root of Android (`su`) and the package `com.android.vending` |
| Remove Google apps | `/system/bin/gapps-uninstall.sh` of Xiaomi |
| Fix Google Play | the package `com.android.vending` |
| Freeze stock apps, Freeze launchers | the stock packages of Android TV, for example `com.google.android.tvlauncher` |
| Override device properties | Magisk and the property service of Android |
| 4K window manager | `/sys/class/display/mode` of Amlogic |
| Input lag | `/sys/module/di/parameters/nr2_en` of Amlogic |
| Zoom | `/sys/class/video/zoom` of Amlogic, or `com.xiaomi.mitv.settings` |
| Vendor settings | one of `com.droidlogic.tv.settings`, `com.formovie.gsettings`, `mediatek.factorymenu.ui`, `com.xiaomi.mitv.settings` |
| Engineering menu | `com.fengmi.testsuite` or `com.fengmi.autofocustest` |
| Media explorer | `com.xiaomi.mitv.mediaexplorer` or `com.fengos.fmexplorer` |
| Web remote | the service of Xiaomi. The launcher tests `Build.MANUFACTURER` |
| Google smart home, Profile picker | the Google app that answers the intent |
| Assistant on the microphone button | the Google assistant. Samsung owns the microphone button |

## Known behaviour of the app

- The wallpaper can be black after a return to the launcher, because the app uses a bitmap that its image library recycled. The Android emulator shows the same fault.
- The default display profile gets a new ID at each start, until a profile page closes.
- A video wallpaper and the wallpaper plugins need the premium version. The list of sources shows an installed plugin, for example "Folder Walls", and its choice opens the premium page. A plugin is a service in another app, which ATL does not connect, see [Other apps of the TV](architecture.md#other-apps-of-the-tv).
- The glow of the focused card moves without an end, so the launcher draws 30 to 50 frames each second. It stops after the two minutes of the idle mode. The option "Glow animation" turns it off.
- The cards of HDMI 1 to 4 have fixed icons and no live picture. The app does not read the connection state that ATL gives for each port. "Input → Enable inputs" hides the cards of the empty ports.
- The end of the HDMI signal comes from the cable state of the port. A device that keeps its connection in standby gives no end, because the TV sends no event for the standby of a device. The shutdown then does not start.
- The preview of a display profile can use an HDMI input. The TV gives no picture of an input to another app, so the input then covers the whole screen.
- The cards of Tizen apps without an icon in the package database show the name of the app.
- The dynamic color of a video wallpaper is off by default, except on devices of NVIDIA.
