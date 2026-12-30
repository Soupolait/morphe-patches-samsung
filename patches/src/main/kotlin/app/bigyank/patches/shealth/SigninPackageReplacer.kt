package app.bigyank.patches.shealth

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.findMutableMethodOf
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue

internal const val SAMSUNG_ACCOUNT_PACKAGE = "com.osp.app.signin"

private val REAL_ACCOUNT_CLASS_PREFIXES = listOf(
    "Lcom/samsung/android/sdk/healthdata/privileged/",
    "Lcom/samsung/android/sdk/mobileservice/",
    "Lcom/samsung/android/service/health/server/",
)

private val REAL_ACCOUNT_CLASSES = setOf(
    "Lcom/samsung/android/service/health/status/SamsungAccountValidationReceiver;",
    "Lcom/osp/app/signin/sasdk/common/Util;",
)

private val REAL_ACCOUNT_METHODS = setOf(
    "Lcom/osp/app/signin/sasdk/core/SaSDKManager;->makeConnectedServicesIntent",
)

private fun preservesRealAccountClass(classType: String): Boolean =
    classType in REAL_ACCOUNT_CLASSES || REAL_ACCOUNT_CLASS_PREFIXES.any(classType::startsWith)

private data class StringReplacement(val index: Int, val body: String)

internal fun makeSigninPackageRuntimeConfigurable() {
    val accountFields = mutableSetOf<String>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/bigyank/extension/") || preservesRealAccountClass(classDef.type)) {
            return@classDefForEach
        }
        classDef.fields.forEach { field ->
            val initial = field.initialValue as? StringEncodedValue
            if (initial != null && SAMSUNG_ACCOUNT_PACKAGE in initial.value) {
                accountFields += "${classDef.type}->${field.name}:${field.type}"
            }
        }
    }

    var replacements = 0
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/bigyank/extension/") || preservesRealAccountClass(classDef.type)) {
            return@classDefForEach
        }
        val methodReplacements = classDef.methods.mapNotNull { method ->
            if ("${classDef.type}->${method.name}" in REAL_ACCOUNT_METHODS) return@mapNotNull null
            val instructions = method.implementation?.instructions?.toList() ?: return@mapNotNull null
            val bodies = instructions.withIndex().mapNotNull { (index, instruction) ->
                val reference = (instruction as? ReferenceInstruction)?.reference
                when {
                    (instruction.opcode == Opcode.CONST_STRING || instruction.opcode == Opcode.CONST_STRING_JUMBO) &&
                        reference is StringReference && SAMSUNG_ACCOUNT_PACKAGE in reference.string -> {
                        val register = (instruction as OneRegisterInstruction).registerA
                        StringReplacement(
                            index,
                            listOf(
                                "const-string t0, ${smaliString(reference.string)}",
                                "invoke-static { t0 }, $RUNTIME_CLASS->resolveAccountString(Ljava/lang/String;)Ljava/lang/String;",
                                "move-result-object v$register",
                            ).joinToString("\n"),
                        )
                    }

                    instruction.opcode == Opcode.SGET_OBJECT && reference is FieldReference -> {
                        val field = "${reference.definingClass}->${reference.name}:${reference.type}"
                        if (field !in accountFields) {
                            null
                        } else {
                            val register = (instruction as OneRegisterInstruction).registerA
                            StringReplacement(
                                index,
                                listOf(
                                    "sget-object v$register, $field",
                                    "invoke-static { v$register }, $RUNTIME_CLASS->resolveAccountString(Ljava/lang/String;)Ljava/lang/String;",
                                    "move-result-object v$register",
                                ).joinToString("\n"),
                            )
                        }
                    }

                    else -> null
                }
            }
            if (bodies.isEmpty()) null else method to bodies
        }
        if (methodReplacements.isEmpty()) return@classDefForEach

        val mutableClass = mutableClassDefBy(classDef)
        methodReplacements.forEach { (method, bodies) ->
            val mutableMethod = mutableClass.findMutableMethodOf(method)
            bodies.asReversed().forEach { replacement ->
                mutableMethod.removeInstruction(replacement.index)
                mutableMethod.addInstructions(replacement.index, replacement.body)
                replacements++
            }
        }
    }

    if (replacements == 0) {
        throw PatchException("Signin package runtime resolver: no Samsung Account strings found")
    }
    java.util.logging.Logger.getLogger("SamsungHealth").info(
        "Account strings: $replacements runtime resolvers installed",
    )
}
