package app.bigyank.patches.shealth

import app.bigyank.patches.shared.Constants.COMPATIBILITY_SHEALTH
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.findMutableMethodOf
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val ATLAS_API = "Lcom/samsung/context/sdk/samsunganalytics/internal/connection/API;"
private const val ATLAS_DOMAIN = "Lcom/samsung/context/sdk/samsunganalytics/internal/connection/Domain;"
private const val ATLAS_DIRECTORY = "Lcom/samsung/context/sdk/samsunganalytics/internal/connection/Directory;"
private const val DIAGMON_AUTHORITY = "com.sec.android.log.diagmonagent"
private const val UEP_TAG = "SHEALTH#UepAnalyticsServer"
private const val SYNC_TELEMETRY_WORKER = "Lcom/samsung/android/service/health/server/stats/worker/SyncTelemetryWorker;"
private const val FIREBASE_ANALYTICS = "Lcom/google/firebase/messaging/MessagingAnalytics;"
private const val BWELL_TELEMETRY = "Lcom/bwell/core/network/telemetry/a;"
private const val BLOCKED_HEALTH_ANALYTICS_ENDPOINT = "https://analytics-api.samsunghealthanalytics.com.invalid"
private val LOG = java.util.logging.Logger.getLogger("SamsungHealth")

@Suppress("unused")
val disableSamsungDiagnosticsPatch = patch(
    name = "Disable Samsung diagnostics",
    description = "Adds runtime switches for the identified Samsung Atlas, DiagMon, Health/UEP, " +
        "Firebase Messaging and OpenTelemetry/BWell senders on Health 7.1.4.003. Default-on; " +
        "missing or drifted anchors no-op without affecting the other patches.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SHEALTH)
    dependsOn(morpheRuntimeSettingsPatch)

    execute {
        disableDiagnosticsInDex()
    }
}

internal fun disableDiagnosticsInDex() {
    val atlas = stubAtlas()
    val diagmon = stubDiagMonWriters()
    val health = stubHealthAnalytics()
    val firebase = stubFirebaseAnalytics()
    val openTelemetry = stubOpenTelemetry()
    LOG.info(
        "Telemetry: Atlas=$atlas, DiagMon=$diagmon, Health/UEP=$health, " +
            "Firebase=$firebase, OpenTelemetry=$openTelemetry runtime hooks",
    )
}

private fun stubAtlas(): Int {
    var hooked = 0
    val api = classDefByOrNull(ATLAS_API)
    val urlBuilder = api?.methods?.firstOrNull {
        it.returnType == "Ljava/lang/String;" && it.parameterTypes.isEmpty() &&
            it.referencesField(ATLAS_DOMAIN, "domain") && it.referencesField(ATLAS_DIRECTORY, "directory")
    }
    if (api != null && urlBuilder != null) {
        mutableClassDefBy(api).findMutableMethodOf(urlBuilder).returnRuntimeStringWhenEnabled(
            RuntimeKey.DIAGNOSTICS,
            "blockedAtlasEndpoint",
        )
        hooked++
    } else if (api != null) {
        LOG.warning("Telemetry: Atlas URL builder not found; its hook no-ops on this build")
    }

    classDefForEach { classDef ->
        val senders = classDef.methods.filter(::isAtlasDlsSender)
        if (senders.isEmpty()) return@classDefForEach
        val mutableClass = mutableClassDefBy(classDef)
        senders.forEach { method ->
            mutableClass.findMutableMethodOf(method).returnVoidWhenEnabled(RuntimeKey.DIAGNOSTICS)
            hooked++
        }
    }
    return hooked
}

private fun isAtlasDlsSender(method: Method): Boolean {
    if (method.returnType != "V" || method.parameterTypes.isNotEmpty() || method.implementation == null) return false
    val strings = method.stringConstants()
    return strings.any { "dls.di.atlas.samsung.com" in it } && strings.any { "[DLS SEND] Send :" in it }
}

private fun stubDiagMonWriters(): Int {
    var hooked = 0
    classDefForEach { classDef ->
        val writers = classDef.methods.filter(::isDiagMonWriter)
        if (writers.isEmpty()) return@classDefForEach
        val mutableClass = mutableClassDefBy(classDef)
        writers.forEach { method ->
            mutableClass.findMutableMethodOf(method).returnVoidWhenEnabled(RuntimeKey.DIAGNOSTICS)
            hooked++
        }
    }
    return hooked
}

private fun isDiagMonWriter(method: Method): Boolean {
    if (method.returnType != "V") return false
    if (method.name == "<init>" || method.name == "<clinit>") return false
    if (method.implementation == null) return false
    return method.stringConstants().any { DIAGMON_AUTHORITY in it }
}

private fun stubHealthAnalytics(): Int {
    var hooked = 0
    classDefForEach { classDef ->
        val methods = classDef.methods.filter {
            isUepPost(it) || isUepQueue(it) || isUepBaseUrl(it)
        }
        if (methods.isEmpty()) return@classDefForEach
        val mutableClass = mutableClassDefBy(classDef)
        methods.forEach { method ->
            val mutableMethod = mutableClass.findMutableMethodOf(method)
            when {
                isUepPost(method) -> mutableMethod.returnVoidWhenEnabled(RuntimeKey.HEALTH_ANALYTICS)
                isUepQueue(method) -> mutableMethod.returnZeroWhenEnabled(RuntimeKey.HEALTH_ANALYTICS)
                else -> mutableMethod.returnStringWhenEnabled(
                    RuntimeKey.HEALTH_ANALYTICS,
                    BLOCKED_HEALTH_ANALYTICS_ENDPOINT,
                )
            }
            hooked++
        }
    }

    val worker = classDefByOrNull(SYNC_TELEMETRY_WORKER)
    val checkConsent = worker?.methods?.firstOrNull {
        it.name == "checkConsent" && it.returnType == "Z" && it.parameterTypes.isEmpty()
    }
    if (worker != null && checkConsent != null) {
        mutableClassDefBy(worker).findMutableMethodOf(checkConsent).returnZeroWhenEnabled(RuntimeKey.HEALTH_ANALYTICS)
        hooked++
    } else if (worker != null) {
        LOG.warning("Telemetry: SyncTelemetryWorker.checkConsent not found; its hook no-ops on this build")
    }
    return hooked
}

private fun isUepPost(method: Method): Boolean =
    UEP_TAG in method.stringConstants() && method.returnType == "V" &&
        method.parameterTypes.map(CharSequence::toString) == listOf("I", "I", "Landroid/os/Bundle;")

private fun isUepQueue(method: Method): Boolean =
    UEP_TAG in method.stringConstants() && method.returnType == "I" &&
        method.parameterTypes.map(CharSequence::toString) == listOf("Lorg/json/JSONObject;")

private fun isUepBaseUrl(method: Method): Boolean {
    if (method.returnType != "Ljava/lang/String;" || method.parameterTypes.isNotEmpty()) return false
    val strings = method.stringConstants()
    return UEP_TAG in strings && strings.any {
        "https://analytics-api." in it && "samsunghealthanalytics.com" in it
    }
}

private fun stubFirebaseAnalytics(): Int {
    val classDef = classDefByOrNull(FIREBASE_ANALYTICS) ?: return 0
    val methods = classDef.methods.filter {
        when (it.name) {
            "logToScion" -> it.returnType == "V" &&
                it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;", "Landroid/os/Bundle;")
            "logToFirelog" -> it.returnType == "V" && it.parameterTypes.size == 3
            "deliveryMetricsExportToBigQueryEnabled" -> it.returnType == "Z" && it.parameterTypes.isEmpty()
            else -> false
        }
    }
    if (methods.isEmpty()) return 0
    val mutableClass = mutableClassDefBy(classDef)
    methods.forEach { method ->
        val mutableMethod = mutableClass.findMutableMethodOf(method)
        if (method.name == "deliveryMetricsExportToBigQueryEnabled") {
            mutableMethod.returnZeroWhenEnabled(RuntimeKey.FIREBASE_ANALYTICS)
        } else {
            mutableMethod.returnVoidWhenEnabled(RuntimeKey.FIREBASE_ANALYTICS)
        }
    }
    if (methods.size != 3) {
        LOG.warning("Telemetry: only ${methods.size}/3 Firebase analytics hooks matched on this build")
    }
    return methods.size
}

private fun stubOpenTelemetry(): Int {
    val classDef = classDefByOrNull(BWELL_TELEMETRY) ?: return 0
    val factory = classDef.methods.singleOrNull {
        it.returnType.startsWith("L") && it.parameterTypes.isEmpty() &&
            it.referencesMethod("io/opentelemetry/sdk/OpenTelemetrySdk", "builder")
    } ?: run {
        LOG.warning("Telemetry: BWell/OpenTelemetry factory not found; its hook no-ops on this build")
        return 0
    }
    val noOpSingleton = factory.findNoOpSingletonField() ?: run {
        LOG.warning("Telemetry: BWell no-op singleton not found; its hook no-ops on this build")
        return 0
    }
    mutableClassDefBy(classDef).findMutableMethodOf(factory).returnFieldWhenEnabled(
        RuntimeKey.OPEN_TELEMETRY,
        noOpSingleton,
    )
    return 1
}

private fun Method.findNoOpSingletonField(): String? {
    val instructions = implementation?.instructions?.toList() ?: return null
    for (index in instructions.indices) {
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.SGET_OBJECT) continue
        val reference = (instruction as? ReferenceInstruction)?.reference as? FieldReference ?: continue
        if (reference.definingClass != reference.type) continue
        val register = (instruction as OneRegisterInstruction).registerA
        val returned = instructions.drop(index + 1).take(4).any {
            it.opcode == Opcode.RETURN_OBJECT && (it as OneRegisterInstruction).registerA == register
        }
        if (returned) return "${reference.definingClass}->${reference.name}:${reference.type}"
    }
    return null
}
