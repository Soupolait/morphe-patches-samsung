package app.bigyank.patches.shealth

import app.morphe.patcher.patch.patch
import app.bigyank.patches.shared.Constants.COMPATIBILITY_SHEALTH

/**
 * Hide the identified commercial surfaces on Health 7.1.4.003.
 *
 * Content-scanned against stable promotion tags and view classes; no-ops on
 * builds whose promotion display paths have drifted.
 */
@Suppress("unused")
val hideHomePromotionPanelPatch = patch(
    name = "Hide home promotion panel",
    description = "Runtime-blocks the identified Home/Discover+ promotions, Promotions menu, Calm Premium " +
        "and coupon surfaces on Health 7.1.4.003, including view reinflation and network responses. " +
        "Missing or drifted anchors no-op on other builds.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SHEALTH)
    dependsOn(morpheRuntimeSettingsPatch)

    execute {
        stubPromotionDisplayPath()
    }
}
