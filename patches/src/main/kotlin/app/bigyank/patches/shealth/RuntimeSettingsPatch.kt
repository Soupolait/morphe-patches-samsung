package app.bigyank.patches.shealth

import app.bigyank.patches.shared.Constants.COMPATIBILITY_SHEALTH
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.findMutableMethodOf
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val SETTINGS_ACTIVITY = "Lcom/samsung/android/app/shealth/home/settings/HomeSettingsMainActivity;"
private const val SETTINGS_EXTENSION = "Lapp/bigyank/extension/shealth/MorpheSettings;"
private const val SETTINGS_ITEM_INTERFACE = "Lbnx;"
private const val GENERAL_HEADER_ID = 0x7f14053e
private val LOG = java.util.logging.Logger.getLogger("SamsungHealth")

private data class GeneralSection(val listRegister: Int, val insertionIndex: Int)

private fun findGeneralSection(instructions: List<Instruction>): GeneralSection? {
    val headerIndex = instructions.indexOfFirst { instruction ->
        (instruction as? WideLiteralInstruction)?.wideLiteral == GENERAL_HEADER_ID.toLong()
    }
    if (headerIndex < 0) return null
    val literalRegister = (instructions[headerIndex] as? OneRegisterInstruction)?.registerA ?: return null
    val constructorIndex = (headerIndex + 1 until minOf(headerIndex + 8, instructions.size)).firstOrNull { index ->
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.INVOKE_DIRECT) return@firstOrNull false
        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        val registers = instruction as? FiveRegisterInstruction
        reference?.name == "<init>" && reference.parameterTypes.map(CharSequence::toString) == listOf("I") &&
            registers?.registerD == literalRegister
    } ?: return null
    val itemRegister = (instructions[constructorIndex] as FiveRegisterInstruction).registerC
    val addIndex = (constructorIndex + 1 until minOf(constructorIndex + 5, instructions.size)).firstOrNull { index ->
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@firstOrNull false
        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        val registers = instruction as? FiveRegisterInstruction
        reference?.definingClass == "Ljava/util/ArrayList;" && reference.name == "add" &&
            reference.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;") &&
            registers?.registerD == itemRegister
    } ?: return null
    val add = instructions[addIndex] as FiveRegisterInstruction
    val insertionIndex = if (instructions.getOrNull(addIndex + 1)?.opcode == Opcode.MOVE_RESULT) {
        addIndex + 2
    } else {
        addIndex + 1
    }
    return GeneralSection(add.registerC, insertionIndex)
}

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
        val instructions = populate?.implementation?.instructions?.toList()
        val section = instructions?.let(::findGeneralSection)
        if (activity == null || populate == null || itemInterface == null || section == null) {
            LOG.warning("Morphe settings: settings activity, General section or item type not found on this build")
            return@execute
        }

        mutableClassDefBy(activity).findMutableMethodOf(populate).addInstructions(
            section.insertionIndex,
            """
                invoke-static { p0 }, $SETTINGS_EXTENSION->createItem(Landroid/app/Activity;)Ljava/lang/Object;
                move-result-object t0
                check-cast t0, $SETTINGS_ITEM_INTERFACE
                invoke-virtual { v${section.listRegister}, t0 }, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
            """.trimIndent(),
        )
    }
}
