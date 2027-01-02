# Net meter

Windows tray app (Java 21 + JavaFX 21) that tracks network usage by local-time buckets:
- Off-peak: `00:00:00 - 05:59:59`
- Peak: `06:00:00 - 23:59:59`

Data is stored locally in SQLite under `%APPDATA%\NetworkUsageWidget`.

## Requirements

- Windows 10/11 x64
- JDK 21 (for build)
- Maven 3.9+

## Run (development)

```powershell
mvn javafx:run
```

Run tray-only (no dashboard window on start):

```powershell
mvn javafx:run -Djavafx.run.args="--tray"
```

## Test

```powershell
mvn clean test
```

## Package (MSI)

The packaging profile uses `jpackage` and requires WiX Toolset on Windows (`candle.exe`/`light.exe` for WiX 3, or `wix.exe` for WiX 4+).

```powershell
mvn -DskipTests -Ppackage-msi clean package
```

Output:

- `target/jpackage/NetMeter-1.0.0.msi`

The MSI uses `--win-dir-chooser`, `--win-menu`, `--win-shortcut`, and `--win-per-user-install`. On first packaged run the app stores its install path in `%APPDATA%\NetworkUsageWidget\settings.json` (`jpackage.app-path`).

To build an app image without WiX:

```powershell
mvn -DskipTests -Ppackage-msi -Djpackage.type=app-image clean package
```

## Data & settings

- Database: `%APPDATA%\NetworkUsageWidget\usage.db`
- Settings: `%APPDATA%\NetworkUsageWidget\settings.json`
- Logs: `%APPDATA%\NetworkUsageWidget\logs\`

Uninstall keeps user data by default. Use **Settings -> Reset all data** to clear stored usage.

## Troubleshooting

- **Autostart not working:** Open Settings and toggle Autostart on. The app writes `HKCU\Software\Microsoft\Windows\CurrentVersion\Run\NetworkUsageWidget` to launch the installed app with `--tray`.
- **DB locked / cannot open:** Close other running instances. The app uses a single-instance lock at `%APPDATA%\NetworkUsageWidget\instance.lock` and SQLite WAL mode; stale Java processes can be ended from Task Manager.
- **Wrong adapter counted:** Open Settings and use the detected adapter list to include/exclude adapters, or add an exclude regex. Loopback/virtual adapters are excluded by default.
- **No tray icon:** Ensure Windows system tray icons are visible for Net meter and that the app is running (`--tray` starts without opening the dashboard).
