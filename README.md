# Qt UI Compiler

[![JetBrains Plugins](https://img.shields.io/jetbrains/plugin/v/29493.svg)](https://plugins.jetbrains.com/plugin/29493-qt-ui-compiler)
[![JetBrains Plugins](https://img.shields.io/jetbrains/plugin/d/29493.svg)](https://plugins.jetbrains.com/plugin/29493-qt-ui-compiler)
[![JetBrains Plugins](https://img.shields.io/jetbrains/plugin/r/rating/29493.svg)](https://plugins.jetbrains.com/plugin/29493-qt-ui-compiler)

Automated conversion of Qt Designer `.ui` files for IntelliJ-based IDEs.

## Overview

The **Qt UI Compiler** is an extension that automates the generation of code from Qt Designer XML user interface files. It ensures that the visual design remains synchronized with the implementation by monitoring changes and invoking the appropriate compilation tools automatically.

### Supported Frameworks

| Framework | Executable | Output |
|-----------|------------|--------|
| **PyQt6** | `pyuic6` | Python |
| **PySide6** | `pyside6-uic` | Python |
| **PyQt5** | `pyuic5` | Python |
| **PySide2** | `pyside2-uic` | Python |
| **Native Qt** | `uic` | C++ headers |

### Supported IDEs

Works with all JetBrains IDEs:
- **PyCharm** (Community & Professional)
- **IntelliJ IDEA** (Community & Ultimate)
- **CLion**
- **WebStorm**
- **Rider**
- And other IntelliJ-based IDEs

Supported platform versions: **2024.2 through 2026.3**.

## Features

- **Automatic Compilation:** Detects modifications in `.ui` files and generates the corresponding output files instantly upon saving.
- **Manual Execution:** Provides context menu actions and keyboard shortcuts (`Ctrl+Alt+U`) for on-demand compilation.
- **Environment Awareness:** Supports virtual environments (`venv`) and custom executable paths.
- **Flexible Configuration:** Offers glob pattern filtering for targeted file monitoring and customizable output paths.
- **Auto-Detection:** Automatically finds the appropriate UIC executable in your virtual environment or system PATH.
- **I18n Support:** Fully internationalized interface and notifications.
- **Cross-Platform:** Compatible with Windows, macOS, and Linux.

## Installation

The plugin can be installed via the JetBrains Marketplace within any compatible IDE:

1. Navigate to **Settings/Preferences | Plugins**.
2. Search for **Qt UI Compiler**.
3. Click **Install**.

## Configuration

Settings are located under **Settings/Preferences | Tools | Qt UI Compiler**.

Settings belong to the selected project. Existing application preferences are
copied into each project on first use; later changes affect only that project.

### Environment Settings

- **Virtual Environment Path:** Specify the path to the project's virtual environment (default: `.venv`).
- **Custom UIC Path:** Optional path to a specific `uic` executable if auto-detection is not sufficient.
- **Path Mode:** Toggle whether the paths above are interpreted relative to the project root.

### Compilation Settings

- **Enable auto-compilation:** Globally enable or disable background compilation on save.
- **UI Files Filter:** Use glob patterns (e.g., `**/ui/*.ui`) to define which files the plugin should process (default: `*.ui`).
- **Output Path/Pattern:** Define where the generated files should be stored. Use `$1` as a placeholder for the original filename.

Output defaults to `<filename>.py` for Python bindings and `<filename>.h` for
native Qt `uic`. An explicit file path such as `generated/ui_window.h` is used
as-is; a trailing slash, an existing directory, or a name without an extension
selects a directory. Absolute environment and compiler paths are preserved even
when relative path mode is enabled.

Compilations are queued per project, with newer saves superseding pending work
for the same UI file. Output is replaced only after a successful compilation;
failed or timed-out runs preserve the previous output. Closing a project cancels
pending work and terminates its active compiler process.

## Usage

1. Configure the environment and compilation settings (or use auto-detection).
2. The plugin will monitor files matching the defined pattern.
3. Upon saving a `.ui` file, the corresponding output file is generated or updated.
4. Alternatively, right-click a `.ui` file in the **Project View** or **Editor** and select **Compile UI File**.

Select multiple `.ui` files to compile them together. **Tools | Compile All UI
Files** (`Ctrl+Alt+Shift+U`) compiles the whole project, or selected directories
from the Project View. The batch skips excluded/ignored folders and the configured
virtual environment, applies the UI filter, and reports a single summary with
error details. Conflicting output paths are rejected instead of overwriting files.
Compilation appears as a cancellable background task in the IDE status bar.
Cancelling stops the active compiler and skips remaining files while preserving
previous output for unfinished compilations.

### For CLion / C++ Users

If you're using Qt with C++, the plugin will automatically detect the native `uic` executable in your PATH. Make sure Qt's bin directory is in your system PATH, or configure a custom UIC path in the settings.

## Building from Source

### Prerequisites

- JDK 21 (set `JAVA_HOME` to its installation directory)
- Gradle (provided via wrapper)

### Build Steps

To build the plugin distribution:
```bash
./gradlew buildPlugin
```

The resulting ZIP file will be located in `build/distributions/`.

### Running Tests

```bash
./gradlew test
```

The tests exercise executable selection and caching, project settings migration,
command construction, batch summaries, process failures, timeouts, cancellation,
concurrent saves, output paths, actions, file filters, and VFS events without
requiring Qt. To also test an
installed UIC executable, set `QT_UI_COMPILER_UIC` to its full path before running
the same command. Pull requests run the build and tests on Windows and Linux,
followed by compatibility verification against both supported IDE endpoints.

### Compatibility Verification

The plugin compiles against IntelliJ IDEA Community 2024.2 with Java 21 and
Kotlin language/API 1.9 to preserve compatibility with the oldest supported platform.
Kotlin Gradle plugin 2.3.21 retains support for this language level; Kotlin 2.4
removes it. The wrapper uses Gradle 9.3.0, which is supported by Kotlin 2.3.21.
The Plugin Verifier checks both 2024.2 and 2026.3 using their bundled runtimes:

```bash
./gradlew verifyPluginProjectConfiguration verifyPluginStructure verifyPlugin
```

On Windows, use `gradlew.bat` in place of `./gradlew`.

## License

This project is licensed under the terms specified in the [LICENSE](LICENSE) file.
