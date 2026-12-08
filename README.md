# Wacom Explorer (Android)

A file manager for Android written in Kotlin + Jetpack Compose (Material 3).

## Features
The interface is modelled on **Windows 11 File Explorer**:

- **Address bar**: back, forward, up and refresh buttons, plus clickable breadcrumbs
  (`This tablet > Internal storage > DCIM >`). Tap the empty part of the bar to type a path.
- **Search box**: searches the current folder and everything inside it. Results come in as they're found,
  each with its location.
- **Command bar**: New ▾ (folder or text document), Cut, Copy, Paste, Rename, Share, Delete, Sort ▾, View ▾,
  and a ⋯ menu (Select all / none / invert, Pin to Quick access, Copy as path, Properties).
- **Navigation pane**: Home, Quick access folders (Downloads, Documents, Pictures, Music, Videos, Camera, plus
  your own pins), and *This tablet* with every storage volume. It stays open on tablets and slides out on phones.
- **Home page**: *Quick access* tiles and *Devices and drives*, with Explorer's capacity bars ("X GB free of Y GB").
  The bars turn red when a drive is over 90% full.
- **Details view**: Name / Date modified / Type / Size columns. Tap a column header to sort, tap again to reverse.
- **Large icons view**: a grid with real thumbnails for images, videos, **Krita (.kra)**, OpenRaster (.ora) and **Photoshop (.psd/.psb)** files.
- **Status bar**: item and selection counts, an **icon size slider** (1× to 3×, remembered), plus Details and Large icons toggles, like Explorer.
- **Zip files as compressed folders**: tap a `.zip` to browse it like a folder, open or share files inside it,
  or copy things out (pasting extracts them). Use **Extract all** (in the command bar inside a zip, or the touch-and-hold menu)
  to unpack into a new folder next to it. Choose **Compress to ZIP file** from the touch-and-hold menu to zip any selection.
- **Properties dialog**: type, location, size (worked out for folders), contents, modified date, attributes.
- Dark and light Fluent-style themes that follow the system setting.

**Touch and hold = right-click.** Holding an item opens a Windows 11 style context menu right under your finger.
The top row has quick icons (Cut, Copy, Rename, Share, Delete). Below are Open, Open with, Select, Pin to Quick access,
Copy as path and Properties. Hold an item inside a selection and the menu acts on every selected item.
Choose **Select** to start multi-select (check boxes appear), then tap more items to add them.

## Assistive Touch (iPhone-style floating button)
Turn it on from the ⋯ menu ▸ **Assistive Touch…** ▸ **Open settings**, then switch on *Assistive Touch*
under Accessibility. A floating button then sits over every app:

- **Tap** it for a panel of shortcuts: Notifications, Control Center, Screenshot, Back, Home, Recents, Volume −/+, Lock screen.
- **Drag** it anywhere. It snaps to the nearest edge, remembers its position, and fades when idle.

It runs as an accessibility service, because that's the only way Android lets an app draw over other apps
*and* press Home/Back/Recents. It doesn't read screen content.
On Android 13+ with a sideloaded APK, Android may block the switch as a *restricted setting*. To allow it,
go to **Settings ▸ Apps ▸ Wacom Explorer ▸ ⋮ ▸ Allow restricted settings**.
Google Play only allows accessibility services that genuinely help with accessibility.

## Using it as your main file manager
Android has no "default file manager" setting. Instead, the app answers the standard requests other apps send:

| When another app… | Android action | What happens |
|---|---|---|
| asks you to choose a file (attach, upload, import) | `GET_CONTENT`, `PICK` | A Windows-style **Open** dialog appears. Files that don't match the requested type are dimmed. The chosen files go back to the app with temporary read access. Multi-select works when the app allows it. |
| wants to show a folder ("Open folder") | `VIEW` with a directory type | Opens straight to that folder. |
| launches "the Files app" (Settings ▸ Storage, some launchers) | `MAIN` + `APP_FILES` | Opens the explorer. |

The first time, Android asks which app to use. Pick **Wacom Explorer** and tap **Always**.
To undo that later: **Settings ▸ Apps ▸ Wacom Explorer ▸ Open by default ▸ Clear defaults**.

### Open and Save As for Krita (and other apps that ask for it)
Apps can send the explorer two requests of its own, straight to `com.example.fileexplorer/.PickerActivity`:

| Action | Like | What happens |
|---|---|---|
| `com.example.fileexplorer.action.OPEN_DOCUMENT` | `ACTION_OPEN_DOCUMENT` | The **Open** dialog. Extras: type / `EXTRA_MIME_TYPES`, `EXTRA_ALLOW_MULTIPLE`, and `com.example.fileexplorer.extra.EXTENSIONS` (String[] such as `kra`, `png`) to dim the files the app can't use. |
| `com.example.fileexplorer.action.CREATE_DOCUMENT` | `ACTION_CREATE_DOCUMENT` | A **Save As** dialog: go to a folder, type a name (`EXTRA_TITLE` is the suggestion, tapping a file takes its name), Save. An existing file asks before it is replaced. |

The result is a document URI of the explorer's own documents provider (`com.example.fileexplorer.documents`)
with read **and write** access the app can keep (`takePersistableUriPermission`), so it can save back to the file
and reopen it later from its recent files. Both dialogs open in the folder used last time.
Nova Krita uses these for File ▸ Open, Import, Save As and Export when the explorer is installed.

The same documents provider also lists the explorer in Android's own file picker (☰ menu), for every app.

**Limitation:** many newer apps use `OPEN_DOCUMENT` or the photo picker. Android always routes those to its own system
picker, and no app can take them over. In the system picker, Wacom Explorer is still listed in the ☰ menu
whenever the requesting app used `GET_CONTENT`.

## Requirements
- Android Studio (Ladybug or newer), JDK 17
- minSdk 24 (Android 7.0), target/compile SDK 35

## Running it
1. Open the `FileExplorer` folder in Android Studio (**File → Open**).
2. Let Gradle sync. If Android Studio offers to create or upgrade the Gradle wrapper or AGP, accept.
3. Run on a device or emulator, tap **Grant access**, and turn on **Allow access to manage all files**.

## Project layout
```
app/src/main/java/com/example/fileexplorer/
├── MainActivity.kt         entry point and permission gate
├── StoragePermission.kt    permission checks and the "grant access" screen
├── FileOperations.kt       FileItem model, sorting, and file operations (list, create, rename, delete, copy, move)
├── StorageData.kt          storage volumes and Quick access pins
├── ExplorerViewModel.kt    state, back/forward history, search, selection, clipboard
├── ExplorerScreen.kt       window layout (pane + main area) and dialog routing
├── ExplorerChrome.kt       address bar, search box, command bar, status bar, navigation pane
├── ExplorerContent.kt      Home page, Details view, Large icons view
├── ExplorerDialogs.kt      New / Rename / Delete / Properties dialogs, Open-dialog bar
├── ContextMenu.kt          touch-and-hold (right-click) menu
├── AssistiveTouchService.kt  floating button overlay + system actions (accessibility service)
├── AssistiveMenu.kt        the shortcut panel shown when the button is tapped
├── ZipSupport.kt           browse, extract and create zip archives (java.util.zip)
├── DocThumbnails.kt        Krita / OpenRaster / Photoshop thumbnails
├── WinIcons.kt             folder and drive glyphs, file type icons, thumbnails, size formatting
├── FileIntents.kt          open and share through FileProvider
├── PickerActivity.kt       "choose a file" requests from other apps
├── PickSupport.kt          type filtering for picks; mapping "open folder" intents to paths
└── Theme.kt                Windows 11 colours (dark and light)
```

## Notes on permissions
- **Android 11+** uses `MANAGE_EXTERNAL_STORAGE` ("All files access"). This is the only way to get a real
  file manager on modern Android. Google Play only allows it for apps whose core purpose is file management,
  and you have to declare it in the Play Console.
- **Android 7–10** uses the classic `READ/WRITE_EXTERNAL_STORAGE` runtime permissions.
- Even with All files access, Android blocks `Android/data` and `Android/obb` on 11+. Those folders appear empty.

## Ideas for next steps
- Tabs, like Windows 11 Explorer
- A Recycle Bin instead of permanent delete
- Progress and cancel for large copies (move the work to `WorkManager`)
- Zip and unzip
