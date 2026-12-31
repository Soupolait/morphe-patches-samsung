package app.bigyank.patches.shealth

import app.bigyank.patches.shared.Constants.COMPATIBILITY_SHEALTH
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.findMutableMethodOf
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val OSM_RUNTIME_CLASS = "Lapp/bigyank/extension/shealth/OsmMapRuntime;"
private const val SUPPORT_MAP_FRAGMENT = "Lcom/google/android/gms/maps/SupportMapFragment;"
private const val MAP_VIEW = "Lcom/google/android/gms/maps/MapView;"
private const val GOOGLE_MAP = "Lcom/google/android/gms/maps/GoogleMap;"
private const val POLYLINE_OPTIONS = "Lcom/google/android/gms/maps/model/PolylineOptions;"
private const val MARKER_OPTIONS = "Lcom/google/android/gms/maps/model/MarkerOptions;"
private const val CIRCLE_OPTIONS = "Lcom/google/android/gms/maps/model/CircleOptions;"
private const val SNAPSHOT_CALLBACK = "Lcom/google/android/gms/maps/GoogleMap\$SnapshotReadyCallback;"
private const val BITMAP = "Landroid/graphics/Bitmap;"
private const val BUNDLE = "Landroid/os/Bundle;"
private val OSM_LOG = java.util.logging.Logger.getLogger("SamsungHealth")

@Suppress("unused")
val openStreetMapPatch = patch(
    name = "OpenStreetMap maps",
    description = "Replaces identified embedded Google base maps with a runtime-switchable Leaflet/OpenStreetMap view on Health 7.1.4.003. " +
        "Retains Samsung polylines, markers and circles, restores the stock map on failure or when disabled, and requires network access to unpkg and OpenStreetMap tiles.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SHEALTH)
    dependsOn(morpheRuntimeSettingsPatch)

    execute {
        installOpenStreetMapHooks()
    }
}

internal fun installOpenStreetMapHooks() {
    val fragmentHooks = hookSupportMapFragment()
    val googleMapHooks = hookGoogleMap()
    val directHooks = hookDirectMapView()
    val callbacks = hookMapReadyCallbacks()
    OSM_LOG.info(
        "OpenStreetMap: fragment=$fragmentHooks, GoogleMap=$googleMapHooks, direct MapView=$directHooks, " +
            "onMapReady=$callbacks runtime hooks",
    )
}

private fun hookSupportMapFragment(): Int {
    val classDef = classDefByOrNull(SUPPORT_MAP_FRAGMENT) ?: run {
        OSM_LOG.warning("OpenStreetMap: SupportMapFragment not found; fragment maps are unchanged")
        return 0
    }
    var hooked = 0
    val createView = classDef.methods.firstOrNull {
        it.signature("onCreateView", "Landroid/view/View;", listOf("Landroid/view/LayoutInflater;", "Landroid/view/ViewGroup;", BUNDLE))
    }
    if (createView == null) {
        OSM_LOG.warning("OpenStreetMap: SupportMapFragment.onCreateView anchor not found")
    } else {
        val instructions = createView.implementation?.instructions?.toList().orEmpty()
        val returnIndex = instructions.indexOfFirst { it.opcode == Opcode.RETURN_OBJECT }
        val returnRegister = (instructions.getOrNull(returnIndex) as? OneRegisterInstruction)?.registerA
        if (returnIndex >= 0 && returnRegister != null) {
            hooked += addInstructionsAt(
                classDef,
                createView,
                returnIndex,
                """
                    invoke-static { v$returnRegister }, $OSM_RUNTIME_CLASS->wrapMapView(Landroid/view/View;)Landroid/view/View;
                    move-result-object v$returnRegister
                """.trimIndent(),
                "SupportMapFragment.onCreateView",
            )
            hooked += addInstructionsAt(
                classDef,
                createView,
                0,
                "invoke-static { p0 }, $OSM_RUNTIME_CLASS->beginMapView(Ljava/lang/Object;)V",
                "SupportMapFragment.onCreateView owner",
            )
        } else {
            OSM_LOG.warning("OpenStreetMap: SupportMapFragment return register is unavailable")
        }
    }
    val destroyView = classDef.methods.firstOrNull { it.signature("onDestroyView", "V", emptyList()) }
    if (destroyView == null) {
        OSM_LOG.warning("OpenStreetMap: SupportMapFragment.onDestroyView anchor not found")
    } else {
        hooked += addInstructionsAt(
            classDef,
            destroyView,
            0,
            "invoke-static { p0 }, $OSM_RUNTIME_CLASS->destroyMapView(Ljava/lang/Object;)V",
            "SupportMapFragment.onDestroyView",
        )
    }
    return hooked
}

private fun hookGoogleMap(): Int {
    val classDef = classDefByOrNull(GOOGLE_MAP) ?: run {
        OSM_LOG.warning("OpenStreetMap: GoogleMap not found; map overlays are unchanged")
        return 0
    }
    var hooked = 0
    hooked += hookEntry(
        classDef,
        classDef.methods.firstOrNull { it.signature("addPolyline", "Lcom/google/android/gms/maps/model/Polyline;", listOf(POLYLINE_OPTIONS)) },
        "invoke-static { p0, p1 }, $OSM_RUNTIME_CLASS->addPolyline(Ljava/lang/Object;Ljava/lang/Object;)V",
        "GoogleMap.addPolyline",
    )
    hooked += hookEntry(
        classDef,
        classDef.methods.firstOrNull { it.signature("addMarker", "Lcom/google/android/gms/maps/model/Marker;", listOf(MARKER_OPTIONS)) },
        "invoke-static { p0, p1 }, $OSM_RUNTIME_CLASS->addMarker(Ljava/lang/Object;Ljava/lang/Object;)V",
        "GoogleMap.addMarker",
    )
    hooked += hookEntry(
        classDef,
        classDef.methods.firstOrNull { it.signature("addCircle", "Lcom/google/android/gms/maps/model/Circle;", listOf(CIRCLE_OPTIONS)) },
        "invoke-static { p0, p1 }, $OSM_RUNTIME_CLASS->addCircle(Ljava/lang/Object;Ljava/lang/Object;)V",
        "GoogleMap.addCircle",
    )
    hooked += hookEntry(
        classDef,
        classDef.methods.firstOrNull { it.signature("clear", "V", emptyList()) },
        "invoke-static { p0 }, $OSM_RUNTIME_CLASS->clearMap(Ljava/lang/Object;)V",
        "GoogleMap.clear",
    )
    hooked += hookEntry(
        classDef,
        classDef.methods.firstOrNull { it.signature("setMapType", "V", listOf("I")) },
        """
            invoke-static { p0, p1 }, $OSM_RUNTIME_CLASS->resolveMapType(Ljava/lang/Object;I)I
            move-result p1
        """.trimIndent(),
        "GoogleMap.setMapType",
    )
    hooked += hookSnapshot(classDef, listOf(SNAPSHOT_CALLBACK))
    hooked += hookSnapshot(classDef, listOf(SNAPSHOT_CALLBACK, BITMAP))
    return hooked
}

private fun hookSnapshot(classDef: ClassDef, parameters: List<String>): Int {
    val method = classDef.methods.firstOrNull { it.signature("snapshot", "V", parameters) }
    return hookEntry(
        classDef,
        method,
        """
            invoke-static { p0, p1 }, $OSM_RUNTIME_CLASS->shouldSkipSnapshot(Ljava/lang/Object;Ljava/lang/Object;)Z
            move-result t0
            if-eqz t0, :osm_stock_snapshot
            return-void
            :osm_stock_snapshot
            nop
        """.trimIndent(),
        "GoogleMap.snapshot${parameters.size}",
    )
}

private fun hookDirectMapView(): Int {
    val classDef = classDefByOrNull(MAP_VIEW) ?: run {
        OSM_LOG.warning("OpenStreetMap: MapView not found; direct maps are unchanged")
        return 0
    }
    var hooked = 0
    hooked += hookEntry(
        classDef,
        classDef.methods.firstOrNull { it.signature("onCreate", "V", listOf(BUNDLE)) },
        """
            invoke-static { p0 }, $OSM_RUNTIME_CLASS->wrapDirectMapView(Ljava/lang/Object;)Landroid/view/View;
            move-result-object t0
        """.trimIndent(),
        "MapView.onCreate",
    )
    val destroy = classDef.methods.firstOrNull { it.signature("onDestroy", "V", emptyList()) }
    if (destroy == null) {
        OSM_LOG.info("OpenStreetMap: MapView.onDestroy is absent on this R8 build; attach-state cleanup is used")
    } else {
        hooked += hookEntry(
            classDef,
            destroy,
            "invoke-static { p0 }, $OSM_RUNTIME_CLASS->destroyMapView(Ljava/lang/Object;)V",
            "MapView.onDestroy",
        )
    }
    return hooked
}

private fun hookMapReadyCallbacks(): Int {
    var hooked = 0
    classDefForEach { classDef ->
        val callbacks = classDef.methods.filter {
            it.implementation != null && it.signature("onMapReady", "V", listOf(GOOGLE_MAP))
        }
        if (callbacks.isEmpty()) return@classDefForEach
        callbacks.forEach { method ->
            hooked += addInstructionsAt(
                classDef,
                method,
                0,
                "invoke-static { p0, p1 }, $OSM_RUNTIME_CLASS->bindGoogleMap(Ljava/lang/Object;Ljava/lang/Object;)V",
                "${classDef.type}->onMapReady",
            )
        }
    }
    if (hooked == 0) {
        OSM_LOG.warning("OpenStreetMap: no concrete onMapReady callbacks found")
    }
    return hooked
}

private fun hookEntry(classDef: ClassDef, method: Method?, smali: String, label: String): Int {
    if (method == null) {
        OSM_LOG.warning("OpenStreetMap: $label anchor not found")
        return 0
    }
    return addInstructionsAt(classDef, method, 0, smali, label)
}

private fun addInstructionsAt(classDef: ClassDef, method: Method, index: Int, smali: String, label: String): Int {
    if (method.implementation == null) {
        OSM_LOG.warning("OpenStreetMap: $label has no executable body")
        return 0
    }
    return try {
        mutableClassDefBy(classDef).findMutableMethodOf(method).addInstructions(index, smali)
        1
    } catch (error: Exception) {
        OSM_LOG.warning("OpenStreetMap: $label hook skipped: ${error.message}")
        0
    }
}

private fun Method.signature(name: String, returnType: String, parameters: List<String>): Boolean =
    this.name == name && this.returnType == returnType && this.parameterTypes.map { it.toString() } == parameters
