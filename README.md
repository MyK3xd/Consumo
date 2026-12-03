# Consumo

**Consumo** is a JavaFX desktop application for shared household utility consumption and billing management, initially focused on water billing.

This repository currently contains the **initial JavaFX UI foundation**: application shell, collapsible navigation sidebar with hover-overlay expansion, six navigation views, reusable placeholder pages, and a centralized theme system.

## Technology Stack

- **Java 25**
- **JavaFX 25** (`javafx-controls`)
- **Maven** (with bundled Maven Wrapper `mvnw` / `mvnw.cmd`)
- **JavaFX CSS** for centralized styling and themes

## Features Included in This Foundation

- **Persistent Application Shell (`MainLayout`)**: Shared left navigation sidebar and right main content area across all pages.
- **Collapsible Sidebar (`Sidebar`)**:
  - Expanded mode shows icons and labels; collapsed mode shows icons only.
  - Manual collapse/expand toggle button.
  - Hovering over a collapsed sidebar temporarily expands it as an overlay (capped at 30% of the window width) without resizing or shifting the main content.
  - Leaving the sidebar restores the collapsed state; manually expanded mode stays open without hover.
- **Six Navigation Pages**:
  1. Overview *(Under Construction)*
  2. Tenants *(Under Construction)*
  3. Bill Generation *(Under Construction)*
  4. Payments *(Under Construction)*
  5. Billing History *(Under Construction)*
  6. Settings *(Functional Appearance Settings)*
- **Centralized Theme System (`ThemeManager` + CSS Tokens)**:
  - **Classic Blue** (Light): `#FFFFFF`, `#DCEEFF`, `#2878B8`
  - **Slate & Amber** (Light): `#F8FAFC`, `#263445`, `#E5A343`
  - **Dark Mode** (Dark): `#171B22`, `#293341`, `#5B9BD5`

## Prerequisites

- **JDK 25** installed and available on `PATH` (or `JAVA_HOME` configured).
- Maven is optional — the project includes the Apache Maven Wrapper (`mvnw.cmd` on Windows, `./mvnw` on macOS/Linux).

## Build and Run

### Using the Maven Wrapper (Windows PowerShell / CMD)

Compile the project:
```powershell
.\mvnw.cmd clean compile
```

Launch the JavaFX application:
```powershell
.\mvnw.cmd javafx:run
```

### Using the Maven Wrapper (macOS / Linux)

```bash
./mvnw clean compile
./mvnw javafx:run
```

### Using a Global Maven Installation

```bash
mvn clean compile
mvn javafx:run
```

## Project Structure

```text
Consumo/
├── pom.xml
├── mvnw / mvnw.cmd
├── .mvn/wrapper/maven-wrapper.properties
├── src/main/java/
│   ├── module-info.java
│   └── com/consumo/
│       ├── ConsumoApp.java
│       ├── Launcher.java
│       ├── navigation/
│       │   ├── NavDestination.java
│       │   └── NavigationController.java
│       ├── theme/
│       │   ├── AppTheme.java
│       │   └── ThemeManager.java
│       └── ui/
│           ├── MainLayout.java
│           ├── components/
│           │   ├── NavIcons.java
│           │   ├── Sidebar.java
│           │   └── UnderConstructionView.java
│           └── views/
│               ├── OverviewView.java
│               ├── TenantsView.java
│               ├── BillGenerationView.java
│               ├── PaymentsView.java
│               ├── BillingHistoryView.java
│               └── SettingsView.java
└── src/main/resources/com/consumo/css/
    ├── base.css
    └── themes/
        ├── classic-blue.css
        ├── slate-amber.css
        └── dark-mode.css
```
