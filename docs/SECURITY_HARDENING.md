# Vanta security hardening milestone

This document tracks the security hardening work against the source tree. It is
not a penetration-test certification.

## Implemented in this milestone

- Release publishing is now manual-only and restricted to workflow dispatches
  from `main`. Tag pushes no longer execute a workflow definition taken from
  the tagged commit before the signing job runs.
- Modrinth modpack imports cannot overwrite Vanta-owned root instance metadata
  (`settings.json`, `instance.json`, or `.installing`), including case variants.
- Modpack paths reject Windows alternate data stream syntax, reserved device
  names, traversal components, trailing dots/spaces, and invalid path segments.
- Modrinth mod, resource-pack, shader-pack, and data-pack artifacts are verified against published SHA-512 hashes, with SHA-1 also checked when supplied, before staged files are published. Tracked mods are revalidated before same-version reuse.
- Forge Maven metadata and installer artifacts are checked against their Maven SHA-1 sidecars; Forge metadata XML parsing disables DTDs and external entities.
- Modrinth index parsing is bounded to 4 MiB.
- Modpack file declarations and archive entries are bounded to 100,000.
- Override extraction enforces 512 MiB per file and 2 GiB aggregate expanded
  data limits while streaming; declared ZIP sizes are not trusted.

## Remaining work / release blockers

### Initial Windows installer authenticity

The NSIS bootstrap currently verifies the downloaded legacy ZIP using the SHA-256
digest returned by GitHub release metadata when available, with a legacy
checksum-sidecar fallback. This detects transfer corruption but does not provide
an independent signature trust root: a compromised release-publishing account
could replace both the asset and its digest.

Do not describe the initial installer as cryptographically authenticated until
the bootstrap verifies a signature rooted in a public key embedded in the
installer, or the installer itself is distributed with independently validated
Authenticode signing. The existing Ed25519 manifest verification in the normal
updater does not automatically protect this bootstrap path.

### Remaining engineering tasks

- Add signed-manifest verification to the initial installer bootstrap using a
  verifier that is supported on the minimum Windows version. Fail closed when
  the manifest or signature is missing or invalid.
- Pin the remaining GitHub Actions workflows to immutable commit SHAs. The
  platform release workflow now pins all seven third-party actions to reviewed
  commit revisions. Configure the GitHub `release-signing` environment with
  required reviewers and restrict deployment branches to `main`; merely naming
  the environment in YAML does not create approval protection.
- Enable Gradle dependency locking and dependency verification; commit generated
  lock and verification metadata only after running the Gradle generation tasks.
- Add dependency vulnerability scanning, Java SAST, and release SBOM generation.
- Apply bounded download sizes and strict HTTPS/redirect policy to the shared
  download service, preserving explicitly documented exceptions if any.
- Add a clear UI warning that Minecraft RCON is unencrypted and recommend
  restricting it to trusted networks or encrypted tunnels.

## Verification required

Run the full Gradle test suite and platform release validation on Windows,
Linux, and macOS. In particular, test malicious modpack archives on Windows
because its filesystem path semantics differ from POSIX.
