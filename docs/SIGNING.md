# Signing the Windows and Android apps

Why Windows and Android warn about Longbox's downloads, what removes each warning, and how to set it up. Prices and rules
were checked in December 2026.

| Warning | What removes it |
|---|---|
| Windows: "Windows protected your PC", unknown publisher | **Signing** puts your name on it. The warning itself goes only once Microsoft has seen enough clean installs. |
| Windows: any warning at all | Only the Microsoft Store |
| Android: the app is from an unverified developer (from 2027) | **Registering** the app with Google |
| Android: allow installs from this browser, "file might be harmful" | Only Google Play. Android asks this of every APK from outside a store, however it's signed. |

## Windows

Every release is signed once the variables below are set. Until then the workflow builds an unsigned MSI and says so in a
warning.

**Signing doesn't stop SmartScreen on day one.** Microsoft says a new certificate needs
[several weeks and hundreds of clean installs](https://learn.microsoft.com/windows/apps/package-and-deploy/smartscreen-reputation),
and that a costlier EV certificate no longer skips this. Reputation then carries over between releases signed by the same
publisher; an unsigned MSI starts from nothing every time.

| Option | Cost | Notes |
|---|---|---|
| [Azure Artifact Signing](https://learn.microsoft.com/azure/artifact-signing/quickstart) | $9.99 a month | What `release.yml` uses. Individuals in the US and Canada only. |
| [SignPath Foundation](https://signpath.org/terms) | Free | For projects whose every component has an OSI-approved licence. Longbox's code does (the AGPL), but the publisher logos and the font it bundles don't come under it, so those would have to be settled first. The publisher shown is SignPath Foundation. |
| Microsoft Store, as an MSIX | Free | No warnings, as Microsoft signs it. Needs an MSIX package, which Longbox doesn't build. |

### Setting up Azure Artifact Signing

1. In the [Azure portal](https://portal.azure.com), register the `Microsoft.CodeSigning` resource provider on a paid subscription.
   Its billing account must be of type *Individual*, with the name and address on your government ID.
2. Create an **Artifact Signing account** on the Basic tier, and note its region's endpoint (East US is `https://eus.codesigning.azure.net/`).
3. Give yourself the *Artifact Signing Identity Verifier* role, then under **Identity validations** start a new *Public* one.
   It takes from 1 to 30 business days.
4. Create a *Public Trust* **certificate profile** from that identity.
5. In Microsoft Entra, register an app for GitHub. Give it a **federated credential** for GitHub Actions: organization `guturner`,
   repository `longbox`, entity type **Environment**, name `release`. No password is stored anywhere.
6. On the signing account, give that app the *Artifact Signing Certificate Profile Signer* role.
7. In GitHub, under Settings → Environments, create `release` and allow only tags matching `v*` to deploy to it, so that nothing else can sign as you.
   To release by hand (*Run workflow*), choose a `v*` tag to run it from.
8. Under Settings → Secrets and variables → Actions → **Variables**, add `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`,
   `AZURE_SIGNING_ENDPOINT`, `AZURE_SIGNING_ACCOUNT` and `AZURE_SIGNING_PROFILE`.

The next release signs `Longbox.exe` and the MSI, and fails if either signature isn't valid.

### Skipping the warning on your own PC

SmartScreen looks at files a browser marked as downloaded. `gh release download --repo guturner/longbox --pattern '*.msi'` doesn't mark them.

## Android

The release APK is already signed with Longbox's own key, so it needs no certificate. What's new is
[developer verification](https://developer.android.com/developer-verification/guides/android-developer-console): it began
in September 2026 for some app stores in Brazil, Indonesia, Singapore and Thailand, and goes [worldwide in 2027](https://developer.android.com/developer-verification),
for APKs from anywhere. People will then have to go through a long "advanced flow" once, with a day's wait, before they can install an app nobody has registered.

| Account | Cost | Reach |
|---|---|---|
| Full distribution | $25 once, with an ID check | Anyone |
| Limited distribution | Free, no ID | 50 devices, each one invited |

For people to install an APK from a public releases page without that flow, it needs full distribution.

1. Sign up at the [Android Developer Console](https://developer.android.com/developer-verification/guides/android-developer-console) and verify your identity.
2. Register the package name `com.guturner.longbox` with the SHA-256 fingerprint of the release key. Each release prints it in its run summary.
3. If it asks for proof that the key is yours, save the snippet it gives you as `androidApp/src/main/assets/adi-registration.properties`,
   build a release APK with your keystore, and upload that. Then delete the file; it isn't needed again.

**Keep a backup of the keystore.** Android refuses an update signed with another key, and the registration is tied to it.

To have no prompts at all, use Google Play. Its internal testing track takes up to 100 people, invited by email.
