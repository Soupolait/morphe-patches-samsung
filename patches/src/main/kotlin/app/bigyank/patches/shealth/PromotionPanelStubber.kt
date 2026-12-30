package app.bigyank.patches.shealth

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.findMutableMethodOf
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PROMOTION_LOG_TAG = "SHEALTH#PromotionDiscoverCardViewModel"
private const val HOME_EVENT_TAG = "SHEALTH#HomeEventFragment"
private const val PROMOTION_MESSAGE_TAG = "SHEALTH#PromotionMessageListener"
private const val HOME_PROMOTION_PACKAGE = "Lcom/samsung/android/app/shealth/home/promotion/"
private const val RESPONSE_TYPE = "Lcom/samsung/android/app/shealth/home/promotion/HomeEventListViewModel\$ResponseType;"
private const val DISCOVER_CARD_VIEW = "Lcom/samsung/android/app/shealth/home/promotion/discoverplus/PromotionDiscoverCardView;"
private const val DISCOVER_BASE_CARD_VIEW = "Lcom/samsung/android/app/shealth/home/discoverplus/tileview/DpDefaultCardView;"
private const val CALM_CARD_VIEW = "Lcom/samsung/android/app/shealth/tracker/mindfulness/main/views/MoodCalmSubscriptionCard;"
private const val COUPON_CARD_VIEW = "Lcom/samsung/android/app/shealth/tracker/medication/ui/widget/MedicationCouponCardView;"
private const val COUPON_ACTIVITY = "Lcom/samsung/android/app/shealth/tracker/medication/ui/views/coupon/MedicationCouponActivity;"
private const val DASHBOARD_FRAGMENT = "Lcom/samsung/android/app/shealth/app/DashboardFragment;"
private const val PROMOTION_MENU_ITEM_ID = 0x7f0a10db
private val PROMOTION_ACTIVITIES = listOf(
    "Lcom/samsung/android/app/shealth/home/promotion/HomeEventTabActivity;",
    "Lcom/samsung/android/app/shealth/home/promotion/HomePromotionDetailActivity;",
    "Lcom/samsung/android/app/shealth/home/promotion/HomeSecondWebViewActivity;",
    COUPON_ACTIVITY,
)
private val LOG = java.util.logging.Logger.getLogger("SamsungHealth")

internal fun stubPromotionDisplayPath() {
    val loadPaths = stubDiscoverPromotionLoad()
    val viewHooks = hideCommercialViews()
    val homeHooks = stubHomePromotionPaths()
    val activityHooks = finishPromotionActivities()
    val entryPoints = stubCommercialEntryPoints()
    val menuHooks = hidePromotionMenuItem()
    LOG.info(
        "Promotions: $loadPaths load paths, $viewHooks view groups, $homeHooks home paths, " +
            "$activityHooks activities, $entryPoints entry points and $menuHooks menu hooks runtime-guarded",
    )
}

private fun hidePromotionMenuItem(): Int {
    val dashboard = classDefByOrNull(DASHBOARD_FRAGMENT) ?: return 0
    val menuMethods = dashboard.methods.filter { method ->
        if (method.returnType != "V" || method.implementation == null ||
            AccessFlags.STATIC.isSet(method.accessFlags)
        ) {
            return@filter false
        }
        val parameters = method.parameterTypes.map(CharSequence::toString)
        val prepare = method.name == "onPrepareOptionsMenu" && parameters == listOf("Landroid/view/Menu;")
        val inflate = parameters == listOf("Landroid/view/Menu;", "Landroid/view/MenuInflater;") &&
            "inflateCommonDashboardMenu()" in method.stringConstants()
        prepare || inflate
    }
    if (menuMethods.isEmpty()) return 0

    val mutableClass = mutableClassDefBy(dashboard)
    var hooked = 0
    menuMethods.forEach { method ->
        val mutableMethod = mutableClass.findMutableMethodOf(method)
        val instructions = method.implementation!!.instructions.toList()
        val visibilityCalls = instructions.mapIndexedNotNull { index, instruction ->
            if (instruction.opcode != Opcode.INVOKE_INTERFACE) return@mapIndexedNotNull null
            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            if (reference?.definingClass != "Landroid/view/MenuItem;" || reference.name != "setVisible" ||
                reference.parameterTypes.map(CharSequence::toString) != listOf("Z")
            ) {
                return@mapIndexedNotNull null
            }
            if (instructions.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT) {
                return@mapIndexedNotNull null
            }
            index to (instruction as FiveRegisterInstruction)
        }
        visibilityCalls.asReversed().forEach { (index, invoke) ->
            mutableMethod.removeInstruction(index)
            mutableMethod.addInstructions(
                index,
                "invoke-static { v${invoke.registerC}, v${invoke.registerD} }, " +
                    "$RUNTIME_CLASS->setMenuItemVisibility(Landroid/view/MenuItem;Z)V",
            )
            hooked++
        }
    }

    val prepare = menuMethods.firstOrNull { it.name == "onPrepareOptionsMenu" } ?: return hooked
    val instructions = prepare.implementation!!.instructions.toList()
    val returns = instructions.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode == Opcode.RETURN_VOID) index else null
    }
    val superIndex = instructions.indexOfLast { instruction ->
        if (instruction.opcode != Opcode.INVOKE_SUPER) return@indexOfLast false
        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        reference?.name == "onPrepareOptionsMenu"
    }
    val superCall = instructions.getOrNull(superIndex) as? FiveRegisterInstruction
    val menuRegister = prepare.implementation!!.registerCount - 1
    if (returns.size != 1 || superIndex != instructions.lastIndex - 1 ||
        superCall?.registerD != menuRegister
    ) {
        LOG.warning("Promotions: dashboard menu register shape drifted; final visibility update skipped")
        return hooked
    }

    val mutablePrepare = mutableClass.findMutableMethodOf(prepare)
    returns.forEach { index ->
        mutablePrepare.addInstructions(
            index,
            """
                const t0, 0x${PROMOTION_MENU_ITEM_ID.toString(16)}
                invoke-interface { v$menuRegister, t0 }, Landroid/view/Menu;->findItem(I)Landroid/view/MenuItem;
                move-result-object t0
                invoke-static { t0 }, $RUNTIME_CLASS->updatePromotionMenuItem(Landroid/view/MenuItem;)V
            """.trimIndent(),
        )
        hooked++
    }
    return hooked
}

private fun stubDiscoverPromotionLoad(): Int {
    var hooked = 0
    classDefForEach { classDef ->
        if (!classDef.type.contains("promotion/discoverplus")) return@classDefForEach
        val stubs = classDef.methods.mapNotNull { method ->
            if (!isPromotionDisplayPath(method)) return@mapNotNull null
            val unitField = method.findUnitSingletonField() ?: return@mapNotNull null
            method to unitField
        }
        if (stubs.isEmpty()) return@classDefForEach
        val mutableClass = mutableClassDefBy(classDef)
        stubs.forEach { (method, unitField) ->
            mutableClass.findMutableMethodOf(method).returnEarlyWhenEnabled(
                RuntimeKey.PROMOTIONS,
                "sget-object t1, $unitField\nreturn-object t1",
            )
            hooked++
        }
    }
    return hooked
}

private fun isPromotionDisplayPath(method: Method): Boolean {
    if (method.returnType != "Ljava/lang/Object;") return false
    if (method.parameterTypes.size != 2) return false
    if (!AccessFlags.STATIC.isSet(method.accessFlags)) return false
    if (AccessFlags.ABSTRACT.isSet(method.accessFlags)) return false
    if (method.implementation == null) return false
    return method.stringConstants().contains(PROMOTION_LOG_TAG)
}

private fun Method.findUnitSingletonField(): String? {
    val impl = implementation ?: return null
    return impl.instructions.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
        val ref = (instruction as? ReferenceInstruction)?.reference as? FieldReference
            ?: return@mapNotNull null
        if (ref.name == "a" && ref.definingClass == ref.type) {
            "${ref.definingClass}->${ref.name}:${ref.type}"
        } else {
            null
        }
    }.firstOrNull()
}

private fun hideCommercialViews(): Int {
    var groups = 0
    groups += hideViewConstructors(DISCOVER_CARD_VIEW)
    hideNamedMethod(DISCOVER_CARD_VIEW, "r", "V", 2)?.hideViewAndReturnEarlyWhenEnabled("p0", "return-void")?.let { groups++ }
    hideNamedMethod(DISCOVER_CARD_VIEW, "setView", "V", 1)?.hideViewAndReturnEarlyWhenEnabled("p0", "return-void")?.let { groups++ }

    val discoverCard = classDefByOrNull(DISCOVER_BASE_CARD_VIEW)
    val baseType = discoverCard?.superclass
    if (baseType != null) {
        groups += hideViewConstructors(baseType)
        hideNamedMethod(baseType, "setContents", "Z", 1)?.hideViewAndReturnEarlyWhenEnabled(
            "p0",
            "const/4 t0, 0x0\nreturn t0",
        )?.let { groups++ }
    }

    groups += hideViewConstructors(CALM_CARD_VIEW)
    hideNamedMethod(CALM_CARD_VIEW, "setUpdated", "V", 1)?.hideViewAndReturnEarlyWhenEnabled("p0", "return-void")?.let { groups++ }
    groups += hideViewConstructors(COUPON_CARD_VIEW)
    return groups
}

private fun hideViewConstructors(type: String): Int {
    val classDef = classDefByOrNull(type) ?: return 0
    val constructors = classDef.methods.filter { it.name == "<init>" && it.implementation != null }
    if (constructors.isEmpty()) return 0
    val mutableClass = mutableClassDefBy(classDef)
    var hooked = 0
    constructors.forEach { method ->
        val returns = method.implementation!!.instructions.mapIndexedNotNull { index, instruction ->
            if (instruction.opcode == Opcode.RETURN_VOID) index else null
        }
        if (returns.isEmpty()) return@forEach
        val mutableMethod = mutableClass.findMutableMethodOf(method)
        returns.asReversed().forEach { index -> mutableMethod.hideViewAt(index, "p0") }
        hooked++
    }
    return if (hooked == 0) 0 else 1
}

private fun hideNamedMethod(type: String, name: String, returnType: String, parameterCount: Int) =
    classDefByOrNull(type)?.let { classDef ->
        val method = classDef.methods.firstOrNull {
            it.name == name && it.returnType == returnType && it.parameterTypes.size == parameterCount &&
                it.implementation != null
        } ?: return@let null
        mutableClassDefBy(classDef).findMutableMethodOf(method)
    }

private fun stubHomePromotionPaths(): Int {
    var hooked = 0
    val fragments = mutableListOf<ClassDef>()
    classDefForEach { classDef ->
        if (!classDef.type.startsWith(HOME_PROMOTION_PACKAGE)) return@classDefForEach
        if (classDef.methods.any { HOME_EVENT_TAG in it.stringConstants() }) fragments += classDef
    }
    val fragment = fragments.firstOrNull { candidate ->
        candidate.methods.any {
            it.name == "onCreateView" && it.returnType == "Landroid/view/View;" && it.parameterTypes.size == 3
        }
    }
    if (fragment != null) {
        val mutableClass = mutableClassDefBy(fragment)
        fragment.methods.filter {
            it.name in setOf("l0", "o0", "q0") && it.returnType == "V" && it.parameterTypes.isEmpty() &&
                it.implementation != null
        }.forEach { method ->
            mutableClass.findMutableMethodOf(method).returnVoidWhenEnabled(RuntimeKey.PROMOTIONS)
            hooked++
        }
        fragment.methods.filter {
            it.name == "onCreateView" && it.returnType == "Landroid/view/View;" && it.parameterTypes.size == 3 &&
                it.implementation != null
        }.forEach { method ->
            val returns = method.implementation!!.instructions.mapIndexedNotNull { index, instruction ->
                if (instruction.opcode != Opcode.RETURN_OBJECT) return@mapIndexedNotNull null
                index to (instruction as OneRegisterInstruction).registerA
            }
            if (returns.isNotEmpty()) {
                val mutableMethod = mutableClass.findMutableMethodOf(method)
                returns.asReversed().forEach { (index, register) -> mutableMethod.hideViewAt(index, "v$register") }
                hooked++
            }
        }
    }

    classDefForEach { classDef ->
        if (!classDef.type.startsWith(HOME_PROMOTION_PACKAGE)) return@classDefForEach
        val responses = classDef.methods.filter {
            it.returnType == "V" && it.implementation != null &&
                (it.referencesField(RESPONSE_TYPE, "RESPONSE") || it.referencesField(RESPONSE_TYPE, "ERROR"))
        }
        val messages = classDef.methods.filter {
            it.returnType == "V" && it.parameterTypes.size == 1 && it.implementation != null &&
                PROMOTION_MESSAGE_TAG in it.stringConstants()
        }
        val methods = (responses + messages).distinctBy { it.name + it.parameterTypes.joinToString() }
        if (methods.isEmpty()) return@classDefForEach
        val mutableClass = mutableClassDefBy(classDef)
        methods.forEach { method ->
            mutableClass.findMutableMethodOf(method).returnVoidWhenEnabled(RuntimeKey.PROMOTIONS)
            hooked++
        }
    }
    return hooked
}

private fun finishPromotionActivities(): Int {
    var hooked = 0
    val guarded = mutableSetOf<Pair<String, String>>()
    PROMOTION_ACTIVITIES.forEach { type ->
        val classDef = classDefByOrNull(type) ?: return@forEach
        var owner = classDef
        var onCreate = owner.methods.firstOrNull(::isActivityOnCreate)
        var instanceType: String? = null
        if (onCreate == null) {
            val superclass = owner.superclass ?: return@forEach
            owner = classDefByOrNull(superclass) ?: return@forEach
            onCreate = owner.methods.firstOrNull(::isActivityOnCreate) ?: return@forEach
            instanceType = type
        }
        val instructions = onCreate.implementation!!.instructions.toList()
        val superCall = instructions.indexOfFirst { instruction ->
            if (instruction.opcode != Opcode.INVOKE_SUPER) return@indexOfFirst false
            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            reference?.name == "onCreate"
        }
        if (superCall < 0) return@forEach
        val key = owner.type to (instanceType ?: type)
        if (!guarded.add(key)) return@forEach
        val typeCheck = instanceType?.let {
            "instance-of t0, p0, $it\nif-eqz t0, :morphe_original\n"
        }.orEmpty()
        mutableClassDefBy(owner).findMutableMethodOf(onCreate).addInstructions(
            superCall + 1,
            """
                ${typeCheck}invoke-static {}, $RUNTIME_CLASS->${RuntimeKey.PROMOTIONS.methodName}()Z
                move-result t0
                if-eqz t0, :morphe_original
                invoke-virtual { p0 }, Landroid/app/Activity;->finish()V
                return-void
                :morphe_original
                nop
            """.trimIndent(),
        )
        hooked++
    }
    return hooked
}

private fun isActivityOnCreate(method: Method): Boolean =
    method.name == "onCreate" && method.returnType == "V" &&
        method.parameterTypes.map(CharSequence::toString) == listOf("Landroid/os/Bundle;") &&
        method.implementation != null

private fun stubCommercialEntryPoints(): Int {
    var hooked = 0
    classDefForEach { classDef ->
        val methods = classDef.methods.filter { method ->
            if (method.returnType != "V" || method.implementation == null) return@filter false
            val strings = method.stringConstants()
            val couponStart = method.parameterTypes.size == 4 &&
                method.parameterTypes.firstOrNull()?.toString() == "Landroid/content/Context;" &&
                strings.any { "startMedicationCouponActivity sourceType=" in it }
            val partnerClick = method.parameterTypes.map(CharSequence::toString) == listOf("I") &&
                strings.any { "pharmeasy.in/samsung-health" in it } &&
                strings.any { "1mg.com/online-doctor-consultation" in it }
            couponStart || partnerClick
        }
        if (methods.isEmpty()) return@classDefForEach
        val mutableClass = mutableClassDefBy(classDef)
        methods.forEach { method ->
            mutableClass.findMutableMethodOf(method).returnVoidWhenEnabled(RuntimeKey.PROMOTIONS)
            hooked++
        }
    }
    return hooked
}
