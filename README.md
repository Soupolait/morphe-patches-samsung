<div align="center">

# Samsung Health Morphe Patches

**Dex-only Morphe patches for Samsung Health on Knox-tripped Samsung phones. Runtime switches for promotions and identified telemetry, without root or a custom keystore.**

[![Morphe](https://img.shields.io/badge/Morphe-Patches-8B5CF6?style=for-the-badge&logo=github)](https://morphe.software)

</div>

---

## Add to Morphe

### [Add Samsung Health Patches to Morphe Manager](https://morphe.software/add-source?github=Soupolait/morphe-patches-samsung)

Or add this remote patch source manually in Morphe Manager:

```text
https://github.com/Soupolait/morphe-patches-samsung
```

> [!NOTE]
> Patches are **dex-only**. No apktool, resource decoding, PC, or Termux scripts are required. Samsung Health is ~300–340 MB; set **Process runtime** to **1280 MB** before patching on-device.

> [!IMPORTANT]
> The runtime/privacy revision targets **Health 7.1.4.003** and is **desktop/static-verified only**. No device or emulator test has been performed for this revision. Watch4/7 synchronization is **not fixed**; see [Watch synchronization](#watch-synchronization).

## Who this is for

- Samsung phones with **Knox tripped** (0x1), currently unrooted.
- Users who want runtime controls for identified promotions and telemetry in Samsung Health.
- Users patching Health 7.1.4.003 who accept the verification and coverage limits below.

## Patches

<!-- PATCHES_START EXPANDED -->
> **Development bundle** — 7 patches total
<details open>
<summary>📦 Samsung Health&nbsp;&nbsp;•&nbsp;&nbsp;7 patches</summary>
<br>

**🎯 Supported versions:**

| 7.1.4.003 | 7.00.6.011 | 7.00.0.107 | 6.32.0.001 | 6.31.3.013 |
| :---: | :---: | :---: | :---: | :---: |

🧪 **Any other build** (experimental): unconfirmed; anchors that drift no-op where the patch is designed to fail soft.

| 💊&nbsp;Patch | 📜&nbsp;Description | ⚙️&nbsp;Options |
|----------|----------------|-----------|
| [Bypass Samsung Account provider checks](#bypass-samsung-account-provider-checks) | Runtime-configurable Samsung Account package resolution and provider stubs for re-signed builds. The account switch may require an app restart. | Runtime switch |
| [Disable Knox integrity checks](#disable-knox-integrity-checks) | Bypass Knox, root, warranty bit, and SAK checks so Samsung Health runs on Knox-tripped devices (0x1) without root. | Runtime switch; restart may be needed |
| [Disable Samsung diagnostics](#disable-samsung-diagnostics) | Runtime switches for identified Samsung Atlas, DiagMon, Health/UEP, Firebase Messaging and OpenTelemetry/BWell senders on Health 7.1.4.003. | Three runtime switches |
| [Health data sharing on non-Samsung phones](#health-data-sharing-on-non-samsung-phones) | Conditionally lets sharing screens read the device-maker check as Samsung while leaving the app-wide check and country rules unchanged. | Runtime switch |
| [Hide home promotion panel](#hide-home-promotion-panel) | Runtime-blocks identified Home/Discover+ promotions, Calm Premium and coupon surfaces on Health 7.1.4.003, including view reinflation and network responses. | Runtime switch |
| [Morphe runtime settings](#runtime-settings) | Adds the **Patchs Morphe** button and persistent runtime switches to Samsung Health settings. | Required for runtime controls |
| [Return to Health after browser sign-in](#return-to-health-after-browser-sign-in) | Conditionally brings Health back in front when the browser hands over the sign-in result. | Runtime switch |

</details>
<!-- PATCHES_END -->

All patches default **on**. The new commercial/telemetry hooks are verified only on **7.1.4.003**. Older targets retain their previous fail-soft behavior but are not verified for this revision.

## Runtime settings

Enable **Morphe runtime settings** when building the patched APK, then open:

**Samsung Health → Settings → Patchs Morphe**

The button opens a persistent dialog with these switches:

| Switch | Behavior when enabled |
| :--- | :--- |
| **Contournement Knox** | Conditional Knox/root/SAK/OOBE stubs |
| **Contournement du compte Samsung** | Conditional account provider stubs and bidirectional package resolution |
| **Masquer les promotions** | Hides identified commercial views and blocks their identified requests/responses |
| **Bloquer les diagnostics Samsung** | Conditional Atlas and DiagMon blocks |
| **Partage de données hors Samsung** | Conditional maker-check override only inside sharing screens |
| **Retour après la connexion Web** | Conditional sign-in re-front block |
| **Bloquer Health/UEP analytics** | Blocks the identified UEP post/queue/URL and sync telemetry worker |
| **Bloquer Firebase analytics** | Blocks the three identified Firebase Messaging analytics paths |
| **Bloquer OpenTelemetry/BWell** | Returns BWell's existing no-op OpenTelemetry singleton |

**Tout activer** and **Tout désactiver** are also provided. Preferences are private to Health and persist across restarts. Knox/account changes can require an app restart because Android or Samsung SDK state may already be cached. A runtime switch controls bytecode already installed by Morphe; it does not add a patch that was excluded at patch time.

### Promotion coverage and limits

On Health 7.1.4.003, the promotion switch covers the identified:

- Discover+ home card load path and explicit view hiding during state changes and reinflation;
- Home promotion requests, responses, push messages, tab/detail activities and second WebView;
- Discover+ base cards;
- Calm Premium subscription card;
- GoodRx/1mg coupon card, coupon activity/entry point and identified partner click-through.

This is **not a guarantee of zero advertising everywhere**. Future server-driven formats, every partner-service card, and promotional content inside user-requested web pages are outside the verified scope. The original visibility of each tracked view is restored when blocking is disabled.

### Privacy coverage and limits

The privacy switches target only the identified senders in this APK. They do **not** block every AI, location, or personalization path; all Firebase SDK traffic; other Samsung apps; or system-wide telemetry. They are bytecode guards, not a firewall. See [FEASIBILITY.md](FEASIBILITY.md) for the complete French feasibility study and hook inventory.

## Quick start

1. Install [Morphe Manager](https://github.com/MorpheApp/morphe-manager/releases/latest).
2. [Add this patch source](#add-to-morphe).
3. Set **Settings → Advanced → Process runtime** to **1280 MB**.
4. Obtain a Samsung Health **7.1.4.003** APK.
5. Enable the desired patches, including **Morphe runtime settings**, and patch.
6. Uninstall stock Health (signature mismatch), then install the patched APK.
7. Open **Health → Settings → Patchs Morphe** to change runtime options.

Morphe's default keystore is sufficient; no custom JKS is required. Turn off Health auto-update after installation.

## How the main patches work

### Disable Knox integrity checks

Stable Knox/SAK fingerprints and content-scanned OOBE/root gates are guarded by the runtime Knox switch. Knox/login stubs fail loudly if their required target drifts; convenience patches fail soft.

### Bypass Samsung Account provider checks

Provider gates and account-ID fetches are conditional. Samsung Account strings are resolved at runtime in both directions between `com.osp.app.signin` and `com.notsamsung.dummy`; the DEX is not permanently rewritten. This preserves the browser sign-in path used by earlier bundles while allowing the account option to be changed.

Sync-adapter XML can still reference `com.osp.app.signin`. No manifest or resource patch is reintroduced because resource decoding can OOM on this APK.

### Health data sharing on non-Samsung phones

Only the maker-check results inside the identified sharing screens are conditionally overridden. The original `move-result` remains in place, the app-wide maker check is untouched, and Samsung's country rules still apply.

### Return to Health after browser sign-in

After the redirect receiver hands the result to the waiting sign-in screen, the conditional block starts that screen with `CLEAR_TOP | SINGLE_TOP` and finishes the receiver. When the switch is off, execution branches to the stock `finish()` path. Register categories and branch targets are statically checked.

## Watch synchronization

**Watch4/7 synchronization is not fixed by this phone-only DEX patch.**

The watch trusts the original Samsung phone certificate. Morphe re-signing changes that certificate, and the watch's installed system application retains its own trusted-peer list. The phone manifest confirms the `wear-trusted-peer-packages` relationship, but a phone DEX edit cannot rewrite the watch's existing trust store.

Galaxy Fit3 uses a different path and does not prove Watch4/7 compatibility. A complete fix requires separate watch/Galaxy Wearable work and on-device validation. Certificate hashes and the manifest evidence are recorded in [FEASIBILITY.md](FEASIBILITY.md#synchronisation-watch--issue-7).

## Troubleshooting

### Morphe runs out of memory

Set **Process runtime** to **1280 MB**, close other apps, and keep the bundle dex-only. Do not enable manifest/resource patching for the account bypass.

### Login still fails

Confirm that the account and runtime-settings patches were enabled at patch time, then check **Patchs Morphe → Contournement du compte Samsung** and restart Health. Logcat signs of the original provider problem include `AccountManagerProvider` and `SignatureInfoDbHelper … mismatched`.

Samsung's web sign-in can require stock **Google Chrome** or **Samsung Internet** and an updated **Android System WebView**. Other browsers can be rejected by Samsung's sign-in SDK.

### A promotion or telemetry path is still present

Check that the corresponding runtime switch is enabled and restart the screen. The verified scope is limited to the anchors listed above and in [FEASIBILITY.md](FEASIBILITY.md). A new Health version can change obfuscated names and server-driven layouts; report the version and surface rather than assuming every path is covered.

## Verification

The current revision passed:

- **31 unit tests** with `python3 -m unittest discover -s scripts/tests`;
- `:patches:buildAndroid generatePatchesList`;
- stock-APK preflight on 7.1.4.003;
- Morphe Desktop 2.9.0 patching of all 7 patches;
- `dexdump/d8` verification of 11 DEX files, cross-DEX hierarchy checks, and signed APK verification;
- `scripts/verify_patched.py` static verification of all identified runtime guards.

During the final regeneration, the Morphe parent process was killed with code 137 during its last APK-verification stage, after signing. The recovered `rebuilt.apk` passed direct `apksigner verify` (v2 Morphe signature) and the complete static verifier; the regeneration is not claimed as a zero-exit Morphe command.

These are **desktop/static checks only**. Launch, account login, cloud restore, purchases, runtime switching on a real device, and Watch synchronization still need device testing.

## Building

Java 21 and an Android SDK are required:

```bash
./gradlew :patches:buildAndroid generatePatchesList
python3 -m unittest discover -s scripts/tests
```

Output: `patches/build/libs/patches-*.mpp` and the common `extensions/shealth.mpe` packaged into the bundle.

## Related projects

| Project | Notes |
| :--- | :--- |
| [Upstream patch bundle](https://github.com/bigyank/morphe-patches-samsung) | Original project and earlier device-verified work |
| [SamsungAppsPatcher](https://github.com/bigyank/SamsungAppsPatcher) | PC apktool predecessor and wearable references |
| [Morphe documentation](https://github.com/MorpheApp/morphe-documentation) | Patching guide and FAQ |
| [jadx-morphe](https://github.com/hoo-dles/jadx-morphe) | JADX plugin for fingerprint work |

See [CONTRIBUTING.md](CONTRIBUTING.md), [AUDIT.md](AUDIT.md), and the detailed [FEASIBILITY.md](FEASIBILITY.md).

## License

GPLv3. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Not affiliated with Samsung or Morphe.
