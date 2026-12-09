# HaroDB

A native desktop database client built with **Kotlin**, **JetBrains Compose Multiplatform for Desktop**, and **JetBrains Jewel**, featuring **Cross-Connection Database Copy/Sync** and **built-in SSH Tunneling**.

## Features

- **Connection & Security**

  - Supports **MySQL**, **MariaDB**, and **PostgreSQL** via JDBC + **HikariCP** connection pooling.
  - Built-in **SSH Tunneling** (`com.github.mwiede:jsch`) supporting Password and Private Key (Ed25519 / RSA-SHA2) authentication with automatic local port forwarding.
  - Encrypted local profile storage (`~/.dbclient/profiles.db`) using **AES-256-GCM** (`~/.dbclient/master.key`).
  - Per-connection **Visible Databases** filter (editable in connection settings or interactively from the sidebar).
- **Cross-Connection Copy / Sync Wizard**

  - High-performance streaming transfer (`ResultSet` streaming + batched `PreparedStatement`) with low memory footprint.
  - Independent SSH tunnels for Source and Target connections.
  - Copy modes: **Structure & Data**, **Structure Only**, **Data Only**, and **Sync / Upsert Data** (`ON DUPLICATE KEY UPDATE` / `ON CONFLICT DO UPDATE`).
  - Optional **Drop target table if exists** and **Include Views & Triggers**.
  - Handles legacy MySQL zero-dates (`0000-00-00`), `NO_AUTO_VALUE_ON_ZERO`, `CREATE TABLE IF NOT EXISTS`, and excludes generated columns automatically.
  - Real-time progress bar, rows/sec throughput, auto-scrolling selectable execution log, and instant cancellation with rollback.
- **Desktop Workspace (JetBrains Jewel UI)**

  - Dark & Light theme toggle (`IntUiTheme`).
  - Resizable connection tree sidebar with instant search/filter.
  - Tabbed workspace with right-click context menu (*Close*, *Close Other Tabs*, *Close All Tabs*).
  - SQL Editor with keyword highlighting, `Ctrl+Enter` execution, searchable DB switcher, and persistent **Query History**.
  - Virtualized data grid with pagination (`LIMIT 100 OFFSET X`), inline cell inspector, and **Export CSV / SQL**.

## Tech Stack

- **Language:** Kotlin 2.1.20 (JVM 21 target)
- **UI:** Compose Multiplatform Desktop 1.7.3 + JetBrains Jewel 0.27.0
- **JDBC Drivers:** `mysql-connector-j`, `mariadb-java-client`, `postgresql`, `sqlite-jdbc`
- **SSH:** `com.github.mwiede:jsch`
- **Pooling:** `HikariCP`

## Getting Started

### Prerequisites

- **JDK 21+** (targets JVM 21; Gradle Wrapper is included).
- If you have multiple JDK versions installed, make sure `JAVA_HOME` points to your JDK 21+ installation before running Gradle commands (for example, in PowerShell: `$env:JAVA_HOME = "<path-to-your-jdk-21+>"` or in bash: `export JAVA_HOME="<path-to-your-jdk-21+>"`).

### Run the Application

```powershell
.\gradlew.bat run
```

### Run Unit Tests

```powershell
.\gradlew.bat test
```

### Build Native Distribution (`.exe`)

- **Portable app bundle (`HaroDB.exe` + bundled JRE):**

  ```powershell
  .\gradlew.bat createDistributable
  ```

  Output: `build/compose/binaries/main/app/HaroDB/`
- **Windows installer (requires WiX Toolset):**

  ```powershell
  .\gradlew.bat packageExe
  ```

## Project Structure

```text
src/main/kotlin/com/app/
├── Main.kt                     # App entry point, toolbar, split layout & lifecycle
├── db/                         # HikariCP ConnectionManager, Inspectors & ResultExporter
├── network/                    # JSch SshTunnelManager
├── storage/                    # ConnectionProfile, AES-256-GCM CryptoService, SQLite repositories
├── sync/                       # Streaming DatabaseCopyEngine & CopyModels
└── ui/
    ├── components/             # SidebarTree, DataGrid, SqlEditor, SearchableDropdown
    ├── dialogs/                # ConnectionDialog (General + SSH Tunnel tabs)
    ├── theme/                  # JetBrains Jewel Dark/Light theme
    ├── wizard/                 # CopyDatabaseWizard
    └── workspace/              # QueryTab, TableDataTab, QueryHistoryDialog
```
