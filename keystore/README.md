# Keystore

`vessel-debug.p12` is a **public debug signing key** (password `vesseldebug`, alias `vessel`).

It is committed on purpose: GitHub Actions runners are ephemeral, so the default debug keystore changes every build and new APKs fail to install over older ones (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). A committed key keeps the debug signature stable.

Never use this key for releases.
