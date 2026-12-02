# Third-party notices

## minecraft2shell-fix Java agent

Vanta downloads the upstream `m2sfix-agent-2.3.0.jar` at runtime when Mojang's
official Minecraft metadata still selects an unpatched FreeType build.

- Project: https://github.com/sunrisemc-tw/minecraft2shell-fix
- Release: https://github.com/sunrisemc-tw/minecraft2shell-fix/releases/tag/v2.3.0
- SHA-256: `c073f82a460559151f720f635266077248807eb6939a0eee4aa10d5081405bbe`
- License: MIT
- Copyright: Copyright (c) 2026 duckducktw

The upstream agent is a temporary client-side mitigation, not a Mojang fix.
It disables font hinting in its default safe policy and applies an additional
image-input guard. This changes small-font rendering slightly. Upstream testing
covers macOS game clients; Windows has not been reported as tested. Vanta
verifies the downloaded artifact against the pinned SHA-256 digest and checks
its Java-agent manifest before attaching it to Minecraft.

## authlib-injector

Vanta downloads the unmodified upstream authlib-injector Java agent at runtime
when an Ely.by account is used to launch a supported Minecraft version.

- Project: https://github.com/yushijinhun/authlib-injector
- Release: https://github.com/yushijinhun/authlib-injector/releases/tag/v1.2.8
- Artifact: `authlib-injector-1.2.8.jar`
- SHA-256: `9c7f4343e6c82034958ffb48c14a2cb0c85928be7283103ce17da00c6d5a7b10`
- License: GNU AGPLv3 with the authlib-injector exception

The upstream exception explicitly permits an unmodified binary to be included
and loaded as a Java agent without extending the host application's license.
Vanta verifies the pinned release digest before the agent is used.
