package app.bigyank.patches.shealth

import app.bigyank.patches.shared.Constants.COMPATIBILITY_SHEALTH
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.findMutableMethodOf
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val SETTINGS_ACTIVITY = "Lcom/samsung/android/app/shealth/home/settings/HomeSettingsMainActivity;"
private const val SETTINGS_EXTENSION = "Lapp/bigyank/extension/shealth/MorpheSettings;"
private const val SETTINGS_ITEM_INTERFACE = "Lbnx;"
private const val SETTINGS_ITEM_WRAPPER = "Ljnx;"
private val LOG = java.util.logging.Logger.getLogger("SamsungHealth")

@Suppress("unused")
val morpheRuntimeSettingsPatch = patch(
    name = "Morphe runtime settings",
    description = "Adds a Patchs Morphe row to Samsung Health settings with persistent runtime toggles.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SHEALTH)
    extendWith("extensions/shealth.mpe")

    execute {
        val activity = classDefByOrNull(SETTINGS_ACTIVITY)
        val populate = activity?.methods?.firstOrNull { method ->
            if (method.returnType != "V" || method.parameterTypes.isNotEmpty() ||
                !method.referencesField(SETTINGS_ACTIVITY, "b")
            ) {
                return@firstOrNull false
            }
            method.implementation?.instructions?.any { instruction ->
                if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@any false
                val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                reference?.definingClass == "Ljava/util/ArrayList;" && reference.name == "addAll"
            } == true
        }
        val itemInterface = classDefByOrNull(SETTINGS_ITEM_INTERFACE)
        val itemWrapper = classDefByOrNull(SETTINGS_ITEM_WRAPPER)
        val wrapperConstructor = itemWrapper?.methods?.firstOrNull {
            it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) ==
                listOf(SETTINGS_ITEM_INTERFACE)
        }
        val itemsField = activity?.fields?.firstOrNull {
            it.name == "b" && it.type == "Ljava/util/ArrayList;"
        }
        if (activity == null || populate == null || itemInterface == null ||
            wrapperConstructor == null || itemsField == null
        ) {
            LOG.warning("Morphe settings: settings activity, list builder or item types not found on this build")
            return@execute
        }

        mutableClassDefBy(activity).findMutableMethodOf(populate).addInstructions(
            0,
            """
                invoke-static { p0 }, $SETTINGS_EXTENSION->createItem(Landroid/app/Activity;)Ljava/lang/Object;
                move-result-object t0
                check-cast t0, $SETTINGS_ITEM_INTERFACE
                new-instance t1, $SETTINGS_ITEM_WRAPPER
                invoke-direct { t1, t0 }, $SETTINGS_ITEM_WRAPPER-><init>($SETTINGS_ITEM_INTERFACE)V
                iget-object t2, p0, $SETTINGS_ACTIVITY->b:Ljava/util/ArrayList;
                invoke-virtual { t2, t1 }, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
                move-result t0
            """.trimIndent(),
        )
    }
}
