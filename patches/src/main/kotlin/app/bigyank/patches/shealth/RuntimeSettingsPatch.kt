package app.bigyank.patches.shealth

import app.bigyank.patches.shared.Constants.COMPATIBILITY_SHEALTH
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.findMutableMethodOf
import com.android.tools.smali.dexlib2.Opcode

private const val SETTINGS_ACTIVITY = "Lcom/samsung/android/app/shealth/home/settings/HomeSettingsMainActivity;"
private const val SETTINGS_EXTENSION = "Lapp/bigyank/extension/shealth/MorpheSettings;"
private val LOG = java.util.logging.Logger.getLogger("SamsungHealth")

@Suppress("unused")
val morpheRuntimeSettingsPatch = patch(
    name = "Morphe runtime settings",
    description = "Adds a Patchs Morphe screen to Samsung Health settings with persistent runtime toggles.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SHEALTH)
    extendWith("extensions/shealth.mpe")

    execute {
        val activity = classDefByOrNull(SETTINGS_ACTIVITY)
        val onCreate = activity?.methods?.firstOrNull {
            it.name == "onCreate" && it.returnType == "V" &&
                it.parameterTypes == listOf("Landroid/os/Bundle;")
        }
        if (activity == null || onCreate == null) {
            LOG.warning("Morphe settings: HomeSettingsMainActivity.onCreate not found on this build")
            return@execute
        }
        val returnIndices = onCreate.implementation?.instructions?.mapIndexedNotNull { index, instruction ->
            if (instruction.opcode == Opcode.RETURN_VOID) index else null
        }.orEmpty()
        if (returnIndices.isEmpty()) {
            LOG.warning("Morphe settings: no onCreate return anchor on this build")
            return@execute
        }
        val mutableMethod = mutableClassDefBy(activity).findMutableMethodOf(onCreate)
        returnIndices.asReversed().forEach { index ->
            mutableMethod.addInstructions(
                index,
                "invoke-static { p0 }, $SETTINGS_EXTENSION->install(Landroid/app/Activity;)V",
            )
        }
    }
}
