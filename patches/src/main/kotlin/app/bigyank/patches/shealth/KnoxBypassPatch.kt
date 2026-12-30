package app.bigyank.patches.shealth

import app.morphe.patcher.patch.patch
import app.bigyank.patches.shared.Constants.COMPATIBILITY_SHEALTH

/**
 * Bypass Samsung Health Knox/root/warranty/SAK integrity checks.
 *
 * Stubs stable SDK methods (KnoxAdapter, KnoxControl, SakChecker, etc.) plus
 * OOBE popup/root gates and `$this$isRooted` file checks (content-scanned dex).
 */
@Suppress("unused")
val disableKnoxIntegrityChecksPatch = patch(
    name = "Disable Knox integrity checks",
    description = "Bypass Knox, root, warranty bit, and SAK checks so Samsung Health runs on Knox-tripped devices (0x1) without root.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SHEALTH)
    dependsOn(morpheRuntimeSettingsPatch)

    execute {
        KnoxAdapterCheckKnoxCompromisedExternalFingerprint.returnNull(RuntimeKey.KNOX)
        KnoxAdapterCheckKnoxCompromisedInternalFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxAdapterCheckKnoxInitMigConditionFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxAdapterIsKnoxAvailableFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxAdapterIsKnoxAvailableCoreFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxAdapterIsAksSakMandatoryFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxAdapterIsLicenseActivatedFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxAdapterShouldUseKnoxFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxAdapterIsSupportedTimaVersionFingerprint.returnZero(RuntimeKey.KNOX)
        IcccAdapterCheckKnoxCompromisedFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxControlIsKnoxAvailableFingerprint.returnZero(RuntimeKey.KNOX)
        KnoxControlCheckKnoxCompromisedFingerprint.returnNull(RuntimeKey.KNOX)
        KnoxControlCheckWarrantyBitFingerprint.returnZero(RuntimeKey.KNOX)
        IKnoxControlProxyIsKnoxAvailableFingerprint.returnZero(RuntimeKey.KNOX)
        IKnoxControlProxyRequestKeyInitForKnoxFingerprint.returnZero(RuntimeKey.KNOX)
        SakCheckerIsSupportedFingerprint.returnZero(RuntimeKey.KNOX)
        stubObfuscatedSakCheckers()

        stubOobeKnoxGates()
    }
}
