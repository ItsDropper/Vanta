<div align="center">
  <img src="assets/vanta-logo.svg" alt="Vanta logo" width="170" />
  <h1>Vanta</h1>
  <p>A Minecraft launcher built around instances, loaders, mod management and the stuff that usually takes a pile of separate tools.</p>
  <p>
    <a href="https://github.com/ItsDropper/Vanta/releases"><img alt="Latest release" src="https://img.shields.io/github/v/release/ItsDropper/Vanta?style=flat-square&label=release"></a>
    <a href="https://github.com/ItsDropper/Vanta/stargazers"><img alt="GitHub stars" src="https://img.shields.io/github/stars/ItsDropper/Vanta?style=flat-square"></a>
    <a href="https://github.com/ItsDropper/Vanta/issues"><img alt="Open issues" src="https://img.shields.io/github/issues/ItsDropper/Vanta?style=flat-square"></a>
    <img alt="Java 21" src="https://img.shields.io/badge/Java-21-blue?style=flat-square">
    <img alt="JavaFX" src="https://img.shields.io/badge/UI-JavaFX-2f6f9f?style=flat-square">
    <img alt="Build system" src="https://img.shields.io/badge/build-Gradle-02303A?style=flat-square">
    <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/ItsDropper/Vanta?style=flat-square"></a>
  </p>
</div>

Vanta is a Minecraft Java launcher I'm building in Java and JavaFX. It started as an instance manager, but it has grown into a much bigger project: loader installation, mod and modpack management, server tools, backups, diagnostics, importing from other launchers and application updates.

The goal is to make the complicated parts work properly, while keeping each Minecraft installation separate and leaving the user's files under their control.

## What it can do

- **Manage instances** — create, clone, import, configure, launch, back up and restore separate installations.
- **Work with 13 loaders** — Fabric, Forge, NeoForge, Quilt, Ornithe, Legacy Fabric, Babric, VantaLoader, NilLoader, LiteLoader, Rift, Stein and Risugami's ModLoader.
- **Browse Modrinth** — find mods, modpacks, resource packs, shaders and data packs, with version and loader filtering.
- **Import and export modpacks** — import supported Modrinth `.mrpack` files and export Vanta's `.vantapack` format.
- **Migrate existing setups** — import supported instances from Prism Launcher and Modrinth App without modifying the source installation.
- **Inspect and repair instances** — check managed files, compare environment snapshots and repair supported installation problems.
- **Back up automatically** — schedule full-instance ZIP backups, verify archives and configure retention.
- **Investigate crashes** — keep local launch history, compare failed launches with earlier successful ones and get rule-based diagnostic suggestions.
- **Manage servers** — create or import server profiles, run the process, use the console, edit properties, back up and restore.
- **Manage accounts and skins** — use Microsoft or Ely.by authentication, local offline profiles, account switching and the Microsoft skin/cape tools. Ely.by skin textures are supplied by Ely.by in-game.
- **Update and recover Vanta** — verify downloaded update packages, stage replacements and recover from failed updates.

## The technically interesting parts

A lot of launchers can download a version JSON and call it a day. The harder part is dealing with how different loaders actually install and launch. Vanta has separate integrations for those different models instead of pretending they are all the same thing.

### Loader installation and launch

The 13 integrations cover several different approaches:

| Approach | What Vanta has to handle |
|---|---|
| Profile-based loaders | Fetch loader metadata, validate profiles and merge libraries and launch settings with the selected Minecraft version |
| Installer-driven loaders | Run or process the upstream installer and normalize the generated launch profile |
| Legacy LaunchWrapper loaders | Preserve tweaker arguments and the correct order when profiles are layered |
| Java-agent loaders | Verify the agent artifact and launch it with `-javaagent`, outside the normal Minecraft classpath |
| Client-JAR patching | Patch an instance-local client copy without changing the shared Mojang artifact |

Some of the less ordinary integrations are worth calling out:

- **Babric** — its Beta 1.7.3 bootstrap needs a compatibility bridge because Fabric Meta does not accept that historical game ID. Vanta adapts a supported bootstrap profile, removes the modern game-specific dependency and adds Babric's own mappings and patch libraries.
- **Stein** — Vanta stages a separate Minecraft 1.8.9 installation, runs the official CLI installer against that temporary directory, validates the generated client and Java 25 runtime, then imports the result into the selected instance. It does not modify the user's normal `.minecraft` directory.
- **VantaLoader** — this is an independent Java-agent loader, not a Fabric or Forge overlay. Instances are pinned to commit-specific nightly artifacts; Vanta checks the SHA-256 digest and expected agent contents before adding it to the launch command.
- **Risugami's ModLoader** — this is a client-JAR patcher, not a profile merge. Vanta uses version-specific pinned patch archives, verifies them, patches an instance-local JAR and keeps the shared Mojang client untouched.
- **LaunchWrapper profile stacks** — compatible legacy layers can be represented in an explicit order, rather than merging every tweaker into one generic profile.

Loader support is version-specific. Having an installer or seeing a project in Modrinth does not automatically mean every Minecraft version or every mod is compatible. The compatibility document records the actual scope.

See [Loader Compatibility](docs/LOADER_COMPATIBILITY.md) and [Loader Implementations](docs/LOADER_IMPLEMENTATIONS.md).

### Instance state, backups and recovery

Vanta has a few separate systems for keeping track of installations:

- **State Center** checks launcher-managed files and reports missing or invalid components.
- **Environment snapshots** record fingerprints of managed mods, configs, resource packs and shader packs, then show what changed later. Comparing a snapshot is read-only; it does not silently roll back files.
- **Environment Guardian** can schedule full-instance backups, verify the resulting ZIP archives and apply retention rules.
- **Repair tools** restore supported game files and metadata while trying to preserve worlds and other user-owned content.

Scheduled backups run while Vanta is open. Instances Vanta knows are running are skipped; it cannot detect every Minecraft process started outside the launcher.

### Crash Lab

Crash Lab keeps launch history locally and uses deterministic diagnostic rules rather than sending logs to an online AI service. It can compare a failed launch with the latest earlier successful launch of the same instance and show the evidence that changed.

Crash text can still contain personal information that automatic filtering misses. Check logs before sharing them.

### Server Manager

Server Manager is more than a list of server JARs. It handles local Java server profiles, process lifecycle, live console output, commands, server properties, backups, restores and crash reports. Vanta can also provision a Java runtime for supported server software. Remote connections are a separate workflow from local process management.

## Interface and shortcuts

| Shortcut | Action |
|---|---|
| `Ctrl+1`–`Ctrl+9` | Open a numbered sidebar page |
| `Ctrl+K` | Open the command palette |
| `Ctrl+N` | Create an instance |

The command palette also exposes launch, import, creation and launcher-repair actions.

## Platforms

| Platform | Available target |
|---|---|
| Windows 10/11 | x64 |
| Linux | glibc desktop, x64 and ARM64 |
| macOS | Intel and Apple Silicon |

Vanta uses Java 21 and JavaFX 21. The application images bundle a trimmed runtime, so users do not need to install Java separately to run those packages.

A few limitations worth knowing:

- Windows on ARM uses x64 emulation; there is no native Windows ARM build.
- Linux needs a working desktop/display environment. Secure account storage needs a Secret Service provider and `secret-tool`.
- macOS packages are not signed or notarized yet.
- Native MSI, DEB, RPM and DMG installers are not currently published.

## Privacy and local data

Vanta is local-first. Instances, worlds, settings and launch history are stored on the user's machine. Account credentials use the platform credential store where available: Windows DPAPI, macOS Keychain or Linux Secret Service.

The launcher still needs network access for Microsoft authentication, Minecraft files, Modrinth, loader downloads, release checks and runtime provisioning. Optional telemetry and crash diagnostics are opt-in. See [Privacy](PRIVACY.md) for the details.

## Build from source

You'll need JDK 21 and Git. The repository includes the Gradle wrapper.

```bash
git clone https://github.com/ItsDropper/Vanta.git
cd Vanta
./gradlew test build
```

On Windows:

```powershell
git clone https://github.com/ItsDropper/Vanta.git
cd Vanta
.\gradlew.bat test build
```

To build portable archives and a host-platform application image:

```bash
./gradlew distZip distTar platformImageChecksum
```

Packaging is host-specific. See the [Development Guide](docs/DEVELOPMENT.md) for build, debugging and packaging details.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Loader Compatibility](docs/LOADER_COMPATIBILITY.md)
- [Loader Implementations](docs/LOADER_IMPLEMENTATIONS.md)
- [Development Guide](docs/DEVELOPMENT.md)
- [Platform Support](docs/PLATFORM_SUPPORT.md)
- [Localization](docs/LOCALIZATION.md)
- [UX System](docs/UX_SYSTEM.md)
- [Mod Dependency Resolution](docs/MOD_DEPENDENCY_RESOLUTION.md)
- [Product Direction](docs/PRODUCT_DIRECTION.md)
- [Release Manifests](docs/RELEASE_MANIFESTS.md)
- [Crash Diagnosis](docs/CRASH_DIAGNOSIS.md)
- [Runtime Security Policy](docs/RUNTIME_SECURITY_POLICY.md)
- [Contributing](CONTRIBUTING.md)
- [Security](SECURITY.md)
- [License](LICENSE)

## Contributing

Issues and contributions are welcome. If you report a bug, include steps to reproduce it, the Minecraft version, loader and operating system. Remove personal information from logs before attaching them.

## Disclaimer

Vanta is an independent project and is not affiliated with Mojang Studios, Microsoft, Fabric, Forge or Modrinth. Minecraft is a trademark of Microsoft and/or its affiliates.
