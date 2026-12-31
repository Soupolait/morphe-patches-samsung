package app.bigyank.patches.shealth

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.findMutableMethodOf
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val RUNTIME_CLASS = "Lapp/bigyank/extension/shealth/MorpheRuntime;"

internal enum class RuntimeKey(val methodName: String) {
    KNOX("isKnoxBypassEnabled"),
    ACCOUNT("isAccountBypassEnabled"),
    PROMOTIONS("isPromotionBlockingEnabled"),
    DIAGNOSTICS("isDiagnosticsBlockingEnabled"),
    HEALTH_SHARING("isHealthSharingEnabled"),
    SIGNIN_RETURN("isSignInReturnEnabled"),
    HEALTH_ANALYTICS("isHealthAnalyticsBlockingEnabled"),
    FIREBASE_ANALYTICS("isFirebaseAnalyticsBlockingEnabled"),
    OPEN_TELEMETRY("isOpenTelemetryBlockingEnabled"),
    AI_HEALTH_DATA("isAiHealthDataBlockingEnabled"),
    NETWORK_LOGS("isNetworkLogBlockingEnabled"),
    PRECISE_LOCATION("isPreciseLocationBlockingEnabled"),
    OPEN_STREET_MAP("isOpenStreetMapEnabled"),
}

internal enum class StubReturn { ZERO, NULL, VOID }

internal fun Fingerprint.returnZero(key: RuntimeKey) = method.returnZeroWhenEnabled(key)
internal fun Fingerprint.returnNull(key: RuntimeKey) = method.returnNullWhenEnabled(key)

internal fun Fingerprint.returnZeroIfPresent(key: RuntimeKey) {
    methodOrNull?.returnZeroWhenEnabled(key)
}

internal fun Fingerprint.returnNullIfPresent(key: RuntimeKey) {
    methodOrNull?.returnNullWhenEnabled(key)
}

internal fun MutableMethod.returnZeroWhenEnabled(key: RuntimeKey) {
    when (returnType) {
        "Z", "I" -> returnEarlyWhenEnabled(key, "const/4 t0, 0x0\nreturn t0")
        else -> throw PatchException("$definingClass->$name returns $returnType; only Z and I can be zeroed")
    }
}

internal fun MutableMethod.returnNullWhenEnabled(key: RuntimeKey) {
    returnEarlyWhenEnabled(key, "const/4 t1, 0x0\nreturn-object t1")
}

internal fun MutableMethod.returnVoidWhenEnabled(key: RuntimeKey) {
    returnEarlyWhenEnabled(key, "return-void")
}

internal fun MutableMethod.returnStringWhenEnabled(key: RuntimeKey, value: String) {
    returnEarlyWhenEnabled(key, "const-string t1, ${smaliString(value)}\nreturn-object t1")
}

internal fun MutableMethod.returnRuntimeStringWhenEnabled(key: RuntimeKey, methodName: String) {
    returnEarlyWhenEnabled(
        key,
        "invoke-static {}, $RUNTIME_CLASS->$methodName()Ljava/lang/String;\n" +
            "move-result-object t1\nreturn-object t1",
    )
}

internal fun MutableMethod.returnFieldWhenEnabled(key: RuntimeKey, field: String) {
    returnEarlyWhenEnabled(key, "sget-object t1, $field\nreturn-object t1")
}

internal fun MutableMethod.returnEarlyWhenEnabled(key: RuntimeKey, stub: String) {
    addInstructions(
        0,
        listOf(
            "invoke-static {}, $RUNTIME_CLASS->${key.methodName}()Z",
            "move-result t0",
            "if-eqz t0, :morphe_original",
            stub,
            ":morphe_original",
            "nop",
        ).joinToString("\n"),
    )
}

internal fun MutableMethod.throwIoWhenEnabledAt(index: Int, key: RuntimeKey) {
    addInstructions(
        index,
        listOf(
            "invoke-static {}, $RUNTIME_CLASS->${key.methodName}()Z",
            "move-result t0",
            "if-eqz t0, :morphe_original",
            "new-instance t0, Ljava/io/IOException;",
            "const-string t1, \"Blocked by Morphe privacy settings\"",
            "invoke-direct { t0, t1 }, Ljava/io/IOException;-><init>(Ljava/lang/String;)V",
            "throw t0",
            ":morphe_original",
            "nop",
        ).joinToString("\n"),
    )
}

internal fun MutableMethod.hideViewAndReturnEarlyWhenEnabled(viewRegister: String, stub: String) {
    addInstructions(
        0,
        listOf(
            "invoke-static { $viewRegister }, $RUNTIME_CLASS->hidePromotionView(Landroid/view/View;)Z",
            "move-result t0",
            "if-eqz t0, :morphe_original",
            stub,
            ":morphe_original",
            "nop",
        ).joinToString("\n"),
    )
}

internal fun MutableMethod.hideViewAt(index: Int, viewRegister: String) {
    addInstructions(
        index,
        "invoke-static { $viewRegister }, $RUNTIME_CLASS->hidePromotionView(Landroid/view/View;)Z\n" +
            "move-result t0",
    )
}

internal fun stubMatches(
    key: RuntimeKey,
    classGate: (ClassDef) -> Boolean,
    match: (ClassDef, Method) -> StubReturn?,
) {
    classDefForEach { classDef ->
        if (!classGate(classDef)) return@classDefForEach
        val stubs = classDef.methods.mapNotNull { method -> match(classDef, method)?.let { method to it } }
        if (stubs.isEmpty()) return@classDefForEach

        val mutableClass = mutableClassDefBy(classDef)
        stubs.forEach { (method, value) ->
            val mutableMethod = mutableClass.findMutableMethodOf(method)
            when (value) {
                StubReturn.ZERO -> mutableMethod.returnZeroWhenEnabled(key)
                StubReturn.NULL -> mutableMethod.returnNullWhenEnabled(key)
                StubReturn.VOID -> mutableMethod.returnVoidWhenEnabled(key)
            }
        }
    }
}

internal fun smaliString(value: String): String = buildString {
    append('"')
    value.forEach { char ->
        when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(char)
        }
    }
    append('"')
}

// ── Instruction inspection (shared by the scan heuristics) ───────────────────

internal fun Method.stringConstants(): Set<String> {
    val impl = implementation ?: return emptySet()
    return impl.instructions.mapNotNull { instruction ->
        when (instruction.opcode) {
            Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO ->
                (instruction as ReferenceInstruction).reference as? StringReference
            else -> null
        }?.string
    }.toSet()
}

internal fun Method.referencesType(typeSuffix: String): Boolean {
    val impl = implementation ?: return false
    return impl.instructions.any { instruction ->
        if (instruction.opcode != Opcode.CONST_CLASS) return@any false
        val ref = (instruction as ReferenceInstruction).reference as? TypeReference ?: return@any false
        ref.type.contains(typeSuffix)
    }
}

internal fun Method.referencesField(definingClass: String, name: String): Boolean {
    val impl = implementation ?: return false
    return impl.instructions.any { instruction ->
        val ref = (instruction as? ReferenceInstruction)?.reference as? FieldReference
        ref != null && ref.definingClass == definingClass && ref.name == name
    }
}

internal fun Method.referencesMethod(definingClassSuffix: String, name: String): Boolean {
    val impl = implementation ?: return false
    return impl.instructions.any { instruction ->
        val opcode = instruction.opcode
        if (opcode != Opcode.INVOKE_STATIC &&
            opcode != Opcode.INVOKE_VIRTUAL &&
            opcode != Opcode.INVOKE_DIRECT &&
            opcode != Opcode.INVOKE_INTERFACE
        ) {
            return@any false
        }
        val ref = (instruction as ReferenceInstruction).reference as? MethodReference ?: return@any false
        ref.name == name && ref.definingClass.contains(definingClassSuffix)
    }
}

internal fun Method.usesOpcode(opcode: Opcode): Boolean {
    val impl = implementation ?: return false
    return impl.instructions.any { it.opcode == opcode }
}
