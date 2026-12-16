# Consumo

**Consumo** is a JavaFX desktop application for shared household utility consumption and billing management, currently implementing household consumer management, water billing calculations, immutable billing history, CSV persistence, and validated backup/restore.

## Technology Stack

- **Java 25**
- **JavaFX 25.0.1** (`javafx-controls`)
- **Maven** (with bundled Maven Wrapper `mvnw` / `mvnw.cmd`)
- **CSV Local Persistence** (UTF-8, RFC 4180 escaping, atomic file writes)
- **JUnit 5** (`junit-jupiter`) for automated testing

## Current Modules & Navigation

- **Persistent Application Shell (`MainLayout`)**: Collapsible left navigation sidebar (manual toggle + hover-overlay expansion), maximized startup, `F11` borderless fullscreen toggle, and centralized themes.
- **Navigation Pages**:
  1. **Overview** *(Coming Soon)*
  2. **Consumers** *(Implemented)* — Household-level consumer registration (`C001`, …), contact editing, independent utility assignment management (`WATER`, `ELECTRICITY`, `ROOM`) with historical retention, archiving with automatic utility deactivation, restoration without auto-reactivation, and live search/filtering.
  3. **Bill Generation**
     - **Water Billing** *(Implemented)* — Shared reading dates for main meter and household submeters, consumption & unaccounted water tracking, configurable default water rate (initial `₱55.00/m³`) with history and cycle overrides, Laguna Water provider bill recording (subtotal incl. VAT; no separate VAT or Sewer Charge), reusable Equal and Consumption-Based additional charge allocations (including optional Environmental Charges) with exact centavo rounding, owner reconciliation (separating excess collections), concise household statements, optional previous-reading carry-forward with manual correction audit logging, and immutable finalized snapshots.
     - **Electricity Billing** *(Coming Soon)*
     - **Room Billing** *(Coming Soon)*
  4. **Payments** *(Coming Soon)*
  5. **Billing History** *(Implemented)* — Read-only browser and search over finalized water billing cycles, full snapshot inspection, manual correction audit display, and original preserved household statements.
  6. **Settings** *(Implemented)* — Theme selection (**Classic Blue**, **Slate & Amber**, **Dark Mode**) with persisted theme memory, **Automatically Fill Previous Meter Readings** toggle (default OFF), and manual **Data & Backups** creation and restoration.

> **Note:** Electricity billing calculations, Room billing calculations, payment processing, PDF statement printing, and SQLite migration are not implemented in this version.

## Architecture

Consumo follows a layered architecture where JavaFX UI components never read or write CSV files directly:

```text
JavaFX UI (com.consumo.ui.*)
   ↓
Service Layer (com.consumo.service)
   ↓
Repository Interfaces (com.consumo.repository)
   ↓
CSV Storage & Preferences (com.consumo.storage) + Backup Layer (com.consumo.backup)
```

### Major Packages

- `com.consumo` — `Launcher`, `ConsumoApp`, `AppContext` (composition root)
- `com.consumo.model` — Domain records and enums (`Consumer`, `UtilityAssignment`, `WaterBillingCycle`, `HouseholdWaterStatement`, `WaterRateEntry`, `MeterReadingCorrection`, etc.)
- `com.consumo.repository` — Storage-agnostic repository interfaces and `BillingTransactionCoordinator`
- `com.consumo.service` — Business rules, validation, `WaterBillingCalculator`, `ConsumerService`, `UtilityAssignmentService`, `WaterRateService`, `WaterBillingService`, `AppSettingsService`
- `com.consumo.storage` — `StorageConfig`, `StorageInitializer`, `CsvCodec`, `CsvFileSupport`, `MultiFileTransaction`, `AppPreferencesStore`, and CSV repository implementations
- `com.consumo.backup` — `BackupService`, `BackupRecord`, `RestoreResult`, `BackupException`
- `com.consumo.navigation` — `NavDestination`, `NavigationController`
- `com.consumo.theme` — `AppTheme`, `ThemeManager`
- `com.consumo.ui` — `MainLayout`, components (`Sidebar`, `NavIcons`, `UnderConstructionView`), and page views (`ConsumersView`, `BillGenerationView`, `WaterBillingPane`, `BillingHistoryView`, `SettingsView`, etc.)

## Local Storage, Preferences & Backups

Runtime data is stored outside the source repository by default (configurable via `-Dconsumo.home`, `-Dconsumo.data.dir`, `-Dconsumo.backup.dir`, or matching `CONSUMO_*` environment variables):

```text
%USERPROFILE%\Consumo\
├── settings.properties                (persisted theme & auto-fill preference)
├── data\
│   ├── consumers.csv
│   ├── consumer_utilities.csv
│   ├── water_rates.csv
│   ├── water_bills.csv
│   ├── water_bill_statements.csv
│   ├── water_bill_charges.csv
│   └── water_reading_corrections.csv
└── backup-data\
    └── YYYY-MM-DD\
        └── HH-mm-ss\
```

- Backups are staged before committing so failed operations never leave partial snapshots, and old backups are never automatically deleted.
- Restorations validate all 7 CSV files and cross-file references first, automatically create a safety backup of live data, and roll back automatically if applying files or reloading repositories fails.

## Prerequisites

- **JDK 25** installed and available on `PATH` (or `JAVA_HOME` configured).
- Maven is optional — the bundled Apache Maven Wrapper (`mvnw.cmd` on Windows, `./mvnw` on macOS/Linux) is included.

## Build, Test, and Run

### Windows PowerShell / CMD

Run a clean compile and the full JUnit 5 test suite:
```powershell
.\mvnw.cmd clean test
```

Run tests without cleaning:
```powershell
.\mvnw.cmd test
```

Compile with strict warning and deprecation checks:
```powershell
.\mvnw.cmd clean test-compile "-Dmaven.compiler.showWarnings=true" "-Dmaven.compiler.showDeprecation=true" "-Dmaven.compiler.compilerArgs=-Xlint:all"
```

Launch the JavaFX desktop application:
```powershell
.\mvnw.cmd javafx:run
```

### macOS / Linux

```bash
./mvnw clean test
./mvnw javafx:run
```
