#!/usr/bin/env python3
"""Statically verify the runtime-guarded Samsung Health patches in a patched APK."""

from __future__ import annotations

import argparse
import gc
import json
import re
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from preflight_fingerprints import (  # noqa: E402
    ACCOUNT_SYNC_REQUIRED_METHODS,
    DexMethod,
    Fingerprint,
    FUNCTION1_INVOKE,
    GENERAL_HEADER_ID,
    RESPONSE_ACTIVITY,
    SIGNIN_ACTIVITY,
    has_six_x_account_redirect,
    is_real_account_method,
    load_dex_index,
    make_console_safe,
    mark_optional,
    method_references,
    method_strings as _method_strings_uncached,
    missing_account_sync_methods,
    parse_descriptor,
    parse_fingerprints,
    registers,
    registers_before_ref,
    STATIC,
)

SIGNIN = "com.osp.app.signin"
DUMMY = "com.notsamsung.dummy"
ACCOUNT_SOURCE = "SamsungAccountDataSourceImpl"
PROMOTION_TAG = "SHEALTH#PromotionDiscoverCardViewModel"
RUNTIME_CLASS = "Lapp/bigyank/extension/shealth/MorpheRuntime;"
SETTINGS_CLASS = "Lapp/bigyank/extension/shealth/MorpheSettings;"
OSM_RUNTIME_CLASS = "Lapp/bigyank/extension/shealth/OsmMapRuntime;"
SUPPORT_MAP_FRAGMENT = "Lcom/google/android/gms/maps/SupportMapFragment;"
MAP_VIEW = "Lcom/google/android/gms/maps/MapView;"
GOOGLE_MAP = "Lcom/google/android/gms/maps/GoogleMap;"
SNAPSHOT_CALLBACK = "Lcom/google/android/gms/maps/GoogleMap$SnapshotReadyCallback;"
SETTINGS_ACTIVITY = "Lcom/samsung/android/app/shealth/home/settings/HomeSettingsMainActivity;"
DASHBOARD_FRAGMENT = "Lcom/samsung/android/app/shealth/app/DashboardFragment;"
PROMOTION_MENU_ID = 0x7F0A10DB
DIAGMON_AUTHORITY = "com.sec.android.log.diagmonagent"
SHARE_LOG = "isHealthSharingAvailable: Not Samsung Device"
BUILD_MANUFACTURER = "Landroid/os/Build;->MANUFACTURER"
UEP_TAG = "SHEALTH#UepAnalyticsServer"
SYNC_TELEMETRY_WORKER = "Lcom/samsung/android/service/health/server/stats/worker/SyncTelemetryWorker;"
FIREBASE_ANALYTICS = "Lcom/google/firebase/messaging/MessagingAnalytics;"
FIREBASE_DATA_COLLECTION = "Lcom/google/firebase/internal/DataCollectionConfigStorage;"
BWELL_TELEMETRY = "Lcom/bwell/core/network/telemetry/a;"
INSIGHT_URL_PROVIDER = "Lb20;"
INSIGHT_LOG_MANAGER = "Lepj;"
AI_SESSION_REPOSITORY = "Lcvw;"
AI_RETROFIT_API = "Lvjx;"
HTTP_LOGGING_INTERCEPTOR = "Lg8h;"
PRECISE_LOCATION_FETCHERS = {
    "Lcom/samsung/android/app/shealth/weather/fetcher/cp/twc/TwcWeatherCurrentConditionFetcher;",
    "Lcom/samsung/android/app/shealth/weather/fetcher/cp/weathernews/japan/WeatherNewsJapanCurrentWeatherFetcher;",
    "Lcom/samsung/android/app/shealth/weather/fetcher/cp/weathernews/korea/WeatherNewsKoreaCurrentWeatherFetcher;",
}
ATLAS_API = "Lcom/samsung/context/sdk/samsunganalytics/internal/connection/API;"
DISCOVER_VIEW = "Lcom/samsung/android/app/shealth/home/promotion/discoverplus/PromotionDiscoverCardView;"
CALM_VIEW = "Lcom/samsung/android/app/shealth/tracker/mindfulness/main/views/MoodCalmSubscriptionCard;"
COUPON_VIEW = "Lcom/samsung/android/app/shealth/tracker/medication/ui/widget/MedicationCouponCardView;"
SECOND_WEB_VIEW = "Lcom/samsung/android/app/shealth/home/promotion/HomeSecondWebViewActivity;"
SIMPLE_WEB_VIEW = "Lcom/samsung/android/app/shealth/home/content/HomeSimpleWebViewActivity;"
RETURN_FLAGS = 0x64000000
RUNTIME_KEYS = [
    "isKnoxBypassEnabled",
    "isAccountBypassEnabled",
    "isPromotionBlockingEnabled",
    "isDiagnosticsBlockingEnabled",
    "isHealthSharingEnabled",
    "isSignInReturnEnabled",
    "isHealthAnalyticsBlockingEnabled",
    "isFirebaseAnalyticsBlockingEnabled",
    "isOpenTelemetryBlockingEnabled",
    "isAiHealthDataBlockingEnabled",
    "isNetworkLogBlockingEnabled",
    "isPreciseLocationBlockingEnabled",
    "isOpenStreetMapEnabled",
]
REFRONT_BLOCK = [
    ("invoke-static", "MorpheRuntime;->isSignInReturnEnabled()Z"),
    ("move-result", None),
    ("if-eqz", None),
    ("instance-of", None),
    ("if-eqz", None),
    ("invoke-virtual", "()Ljava/lang/Object;"),
    ("move-result-object", None),
    ("instance-of", SIGNIN_ACTIVITY),
    ("if-eqz", None),
    ("new-instance", "Landroid/content/Intent;"),
    ("const-class", SIGNIN_ACTIVITY),
    ("invoke-direct", "Landroid/content/Intent;-><init>(Landroid/content/Context; Ljava/lang/Class;)V"),
    ("const/high16", None),
    ("invoke-virtual", "Landroid/content/Intent;->addFlags(I)"),
    ("invoke-virtual", "Landroid/app/Activity;->startActivity(Landroid/content/Intent;)V"),
    ("invoke-virtual", "->finish()V"),
    ("return-void", None),
    ("nop", None),
]

_STRING_CACHE: dict[int, set[str]] = {}
_CALL_COUNTS: Counter = Counter()


def _clear_instruction_cache(meth: DexMethod) -> None:
    if meth.method_ref is None:
        return
    code = meth.method_ref.get_code()
    if code is not None:
        code.get_bc().cached_instructions = None


def prepare_index(index: dict) -> None:
    _STRING_CACHE.clear()
    _CALL_COUNTS.clear()
    for methods in index.values():
        for meth in methods:
            ins_list = instructions_of(meth)
            _STRING_CACHE[id(meth)] = {
                ins.get_output() or ""
                for ins in ins_list
                if ins.get_name() in ("const-string", "const-string/jumbo")
            }
            for ins in ins_list:
                if not ins.get_name().startswith("invoke-"):
                    continue
                out = ins.get_output() or ""
                for class_name in (RUNTIME_CLASS, SETTINGS_CLASS, OSM_RUNTIME_CLASS):
                    marker = f"{class_name}->"
                    if marker in out:
                        method_name = out.split(marker, 1)[1].split("(", 1)[0]
                        _CALL_COUNTS[(class_name, method_name)] += 1
            _clear_instruction_cache(meth)


def method_strings(meth: DexMethod) -> set[str]:
    cached = _STRING_CACHE.get(id(meth))
    return cached if cached is not None else _method_strings_uncached(meth)


def instructions_of(meth: DexMethod | None) -> list:
    return list(meth.method_ref.get_instructions()) if meth is not None and meth.method_ref else []


def string_value(ins) -> str | None:
    out = ins.get_output() or ""
    start, end = out.find('"'), out.rfind('"')
    return out[start + 1 : end] if start >= 0 and end > start else None


def const_string_hits(index: dict, needle: str) -> int:
    if _STRING_CACHE:
        return sum(
            any(needle in value for value in method_strings(m))
            for methods in index.values()
            for m in methods
        )
    return sum(
        any(i.get_name().startswith("const-string") and needle in (i.get_output() or "") for i in instructions_of(m))
        for methods in index.values()
        for m in methods
    )


def find_fingerprint(index: dict, fp: Fingerprint) -> DexMethod | None:
    return next(
        (
            m
            for m in index.get(fp.defining_class, [])
            if m.name == fp.method and parse_descriptor(m.descriptor) == (fp.parameters, fp.return_type)
        ),
        None,
    )


def _literal(out: str) -> int | None:
    token = out.split(",")[-1].strip()
    try:
        return int(token, 16) if token.lower().startswith(("0x", "-0x")) else int(token)
    except ValueError:
        return None


def _return_shape_at(ins: list, start: int) -> str | None:
    if start >= len(ins):
        return None
    name = ins[start].get_name()
    if name == "return-void":
        return "return-void"
    if start + 1 < len(ins) and name in ("const/4", "const", "const/16"):
        following = ins[start + 1].get_name()
        if following in ("return", "return-object") and _literal(ins[start].get_output() or "") == 0:
            return "return-zero" if following == "return" else "return-null"
    if start + 1 < len(ins) and ins[start + 1].get_name() == "return-object":
        if name == "sget-object":
            return "return-field"
        if name.startswith("const-string"):
            return "return-string"
    if (
        start + 2 < len(ins)
        and name.startswith("invoke-static")
        and ins[start + 1].get_name() == "move-result-object"
        and ins[start + 2].get_name() == "return-object"
    ):
        return "return-runtime-string"
    return None


def stub_shape(meth: DexMethod) -> str | None:
    return _return_shape_at(instructions_of(meth), 0)


def runtime_stub_shape(meth: DexMethod, method_name: str | None = None, start: int = 0) -> str | None:
    ins = instructions_of(meth)
    if start + 3 >= len(ins) or not ins[start].get_name().startswith("invoke-static"):
        return None
    call = ins[start].get_output() or ""
    if RUNTIME_CLASS not in call or (method_name and f"->{method_name}(" not in call):
        return None
    if ins[start + 1].get_name() != "move-result" or ins[start + 2].get_name() != "if-eqz":
        return None
    return _return_shape_at(ins, start + 3)


def find_runtime_stub(meth: DexMethod, method_name: str) -> str | None:
    for start in range(len(instructions_of(meth))):
        shape = runtime_stub_shape(meth, method_name, start)
        if shape:
            return shape
    return None


def activity_finish_guard(meth: DexMethod, method_name: str = "isPromotionBlockingEnabled") -> bool:
    ins_list = instructions_of(meth)
    for index, ins in enumerate(ins_list):
        if not ins.get_name().startswith("invoke-static"):
            continue
        out = ins.get_output() or ""
        if RUNTIME_CLASS not in out or f"->{method_name}(" not in out or index + 4 >= len(ins_list):
            continue
        if ins_list[index + 1].get_name() != "move-result" or ins_list[index + 2].get_name() != "if-eqz":
            continue
        finish = ins_list[index + 3]
        if finish.get_name().startswith("invoke-virtual") and "Landroid/app/Activity;->finish()V" in (finish.get_output() or ""):
            return ins_list[index + 4].get_name() == "return-void"
    return False


def has_runtime_call(meth: DexMethod, method_name: str, class_name: str = RUNTIME_CLASS) -> bool:
    needle = f"{class_name}->{method_name}("
    return any(
        ins.get_name().startswith("invoke-") and needle in (ins.get_output() or "")
        for ins in instructions_of(meth)
    )


def runtime_call_hits(index: dict, method_name: str, class_name: str = RUNTIME_CLASS) -> int:
    if _STRING_CACHE:
        return _CALL_COUNTS.get((class_name, method_name), 0)
    return sum(
        ins.get_name().startswith("invoke-") and f"{class_name}->{method_name}(" in (ins.get_output() or "")
        for methods in index.values()
        for m in methods
        for ins in instructions_of(m)
    )


def account_provider_fetch(index: dict, has_get_samsung_account_id: bool) -> tuple[bool, str]:
    live, stubbed = [], []
    for cls, methods in index.items():
        if ACCOUNT_SOURCE not in cls:
            continue
        for m in methods:
            if m.name != "invokeSuspend" or m.method_ref is None:
                continue
            if runtime_stub_shape(m, "isAccountBypassEnabled") == "return-null":
                stubbed.append(f"{cls}->{m.name}")
            elif any("getSamsungAccountId" in s for s in method_strings(m)) and method_references(m, "ContentResolver", "call"):
                live.append(f"{cls}->{m.name}")
    if live:
        return False, f"provider fetch still alive: {live[0]}"
    if stubbed:
        return True, f"conditional null stub: {stubbed[0]}"
    if has_get_samsung_account_id:
        return True, "6.x build — getSamsungAccountId covers the fetch"
    return False, "no conditionally stubbed provider fetch under SamsungAccountDataSourceImpl"


def account_sync_path(index: dict, require_anchors: bool) -> tuple[bool, str]:
    violations = []
    interface_resolvers = 0
    for cls, methods in index.items():
        for meth in methods:
            protected = is_real_account_method(cls, meth.name)
            resolver_calls = [
                ins
                for ins in instructions_of(meth)
                if ins.get_name().startswith("invoke-")
                and f"{RUNTIME_CLASS}->resolveAccountString(" in (ins.get_output() or "")
            ]
            if resolver_calls and protected:
                violations.append(f"account resolver in {cls}->{meth.name}")
            else:
                interface_resolvers += len(resolver_calls)
            if protected and any(DUMMY in value for value in method_strings(meth)):
                violations.append(f"dummy account string in {cls}->{meth.name}")

    if require_anchors:
        violations.extend(f"missing {name}" for name in missing_account_sync_methods(index))
        odc_class = "Lcom/samsung/android/service/health/server/account/SamsungAccountOdcConnection;"
        bind = next((m for m in index.get(odc_class, []) if m.name == "bindService"), None)
        if bind is not None:
            outputs = [ins.get_output() or "" for ins in instructions_of(bind)]
            if not any(SIGNIN in output for output in outputs):
                violations.append("ODC bind lost the real Samsung Account package")
            if not any("Landroid/content/Intent;->setClassName" in output for output in outputs):
                violations.append("ODC bind lost its explicit service intent")
            if not any("Landroid/content/Context;->bindService" in output for output in outputs):
                violations.append("ODC bind lost Context.bindService")

    if violations:
        suffix = f" ({len(violations)} total)" if len(violations) > 4 else ""
        return False, "; ".join(violations[:4]) + suffix
    anchor_count = sum(map(len, ACCOUNT_SYNC_REQUIRED_METHODS.values()))
    return True, f"{anchor_count} sync anchors preserved; {interface_resolvers} interface resolvers retained"


def promotion_display_path(index: dict) -> tuple[bool, str]:
    live, stubbed = [], []
    view_models = {
        cls: methods
        for cls, methods in index.items()
        if "promotion/discoverplus" in cls and "PromotionDiscoverCardViewModel" in cls
    }
    if not view_models:
        return True, "promotion package absent (patch no-ops)"
    for cls, methods in view_models.items():
        for m in methods:
            ins = instructions_of(m)
            has_tag = any(
                i.get_name().startswith("const-string") and PROMOTION_TAG in (i.get_output() or "")
                for i in ins
            )
            params, ret = parse_descriptor(m.descriptor)
            if (
                ret == "Ljava/lang/Object;"
                and len(params) == 2
                and m.access_flags & STATIC
                and runtime_stub_shape(m, "isPromotionBlockingEnabled") == "return-field"
            ):
                stubbed.append(f"{cls}->{m.name}")
            elif has_tag:
                live.append(f"{cls}->{m.name}")
    if live:
        return False, f"display path still live: {live[0]}"
    if stubbed:
        return True, f"conditional load stub plus explicit view hooks required: {stubbed[0]}"
    return False, "ViewModel present but no conditional display-path stub found"


def _method(index: dict, cls: str, name: str) -> DexMethod | None:
    return next((m for m in index.get(cls, []) if m.name == name), None)


def _general_header(ins) -> bool:
    if not ins.get_name().startswith("const"):
        return False
    output = ins.get_output() or ""
    try:
        return int(output.rsplit(",", 1)[-1].strip(), 0) == GENERAL_HEADER_ID
    except (ValueError, IndexError):
        return False


def settings_row_hook(index: dict) -> tuple[bool, str]:
    candidates = [
        m
        for m in index.get(SETTINGS_ACTIVITY, [])
        if m.descriptor == "()V"
        and not m.access_flags & STATIC
        and method_references(m, "ArrayList", "addAll")
        and any(
            SETTINGS_ACTIVITY + "->b" in (ins.get_output() or "")
            for ins in instructions_of(m)
        )
    ]
    if not candidates:
        return False, "settings list builder not found"
    for meth in candidates:
        body = instructions_of(meth)
        outputs = [ins.get_output() or "" for ins in body]
        create_indices = [
            i for i, output in enumerate(outputs)
            if "MorpheSettings;->createItem(Landroid/app/Activity;)Ljava/lang/Object;" in output
        ]
        if len(create_indices) != 1:
            continue
        create_index = create_indices[0]
        prefix = body[create_index:create_index + 4]
        if len(prefix) != 4 or [ins.get_name() for ins in prefix] != [
            "invoke-static",
            "move-result-object",
            "check-cast",
            "invoke-virtual",
        ]:
            continue
        prefix_outputs = outputs[create_index:create_index + 4]
        if "Lbnx;" not in prefix_outputs[2] or "Ljava/util/ArrayList;->add(" not in prefix_outputs[3]:
            continue
        if any(SETTINGS_ACTIVITY + "->b" in output for output in prefix_outputs):
            continue
        create_registers = registers_before_ref(prefix_outputs[0])
        add_registers = registers_before_ref(prefix_outputs[3])
        if not create_registers or len(add_registers) < 2:
            continue
        activity_registers = {
            field_registers[-1]
            for output in outputs
            if SETTINGS_ACTIVITY + "->b" in output
            if (field_registers := registers_before_ref(output))
        }
        if create_registers[0] not in activity_registers:
            continue
        header_indices = [i for i in range(create_index) if _general_header(body[i])]
        if not header_indices:
            continue
        header_index = header_indices[-1]
        header_adds = [
            i for i in range(header_index + 1, create_index)
            if "Ljava/util/ArrayList;->add(" in outputs[i]
        ]
        if len(header_adds) != 1:
            continue
        header_registers = registers_before_ref(outputs[header_adds[0]])
        if not header_registers or header_registers[0] != add_registers[0]:
            continue
        if not any("Lpyg;->A(Ljava/util/ArrayList;)V" in output for output in outputs[create_index + 4:]):
            continue
        return True, f"{meth.name}() adds one row at the top of the General section through its local list"
    return False, "createItem is not a single local-list insertion immediately after the General header"


def _is_settings_class(cls: str) -> bool:
    return cls == SETTINGS_CLASS or cls.startswith(SETTINGS_CLASS[:-1] + "$$")


def _window_flag(index: dict, method_name: str, flag_name: str, mask: int) -> bool:
    for cls, methods in index.items():
        if not _is_settings_class(cls):
            continue
        for meth in methods:
            body = instructions_of(meth)
            for i, ins in enumerate(body):
                output = ins.get_output() or ""
                if f"Landroid/view/Window;->{method_name}" not in output:
                    continue
                invoke_registers = registers_before_ref(output)
                if len(invoke_registers) < 2:
                    continue
                value_register = invoke_registers[1]
                for previous in reversed(body[max(0, i - 4):i]):
                    previous_output = previous.get_output() or ""
                    previous_registers = registers_before_ref(previous_output)
                    if not previous_registers or previous_registers[0] != value_register:
                        continue
                    if flag_name in previous_output:
                        return True
                    if not previous.get_name().startswith("const"):
                        continue
                    try:
                        value = int(previous_output.rsplit(",", 1)[-1].strip(), 0)
                    except (ValueError, IndexError):
                        continue
                    if value & mask == mask:
                        return True
    return False


def settings_screen(index: dict) -> tuple[bool, str]:
    outputs = [
        ins.get_output() or ""
        for cls, methods in index.items()
        if _is_settings_class(cls)
        for meth in methods
        for ins in instructions_of(meth)
    ]
    checks = {
        "Dialog content": ("Landroid/app/Dialog;->setContentView",),
        "Native layout inflation": ("Landroid/view/LayoutInflater;->inflate",),
        "Native resource lookup": ("Landroid/content/res/Resources;->getIdentifier",),
        "Native view lookup": ("Landroid/view/View;->findViewById",),
        "ScrollView": ("Landroid/widget/ScrollView;-><init>",),
        "Switch": ("Landroid/widget/Switch;-><init>",),
        "Switch checked state": (
            "Landroid/widget/Switch;->setChecked",
            "Landroid/widget/CompoundButton;->setChecked",
        ),
        "Switch listener": (
            "Landroid/widget/Switch;->setOnCheckedChangeListener",
            "Landroid/widget/CompoundButton;->setOnCheckedChangeListener",
        ),
        "Full-screen window": ("Landroid/view/Window;->setLayout",),
        "Edge-to-edge window": ("Landroid/view/Window;->setDecorFitsSystemWindows",),
        "Window inset listener": ("Landroid/view/View;->setOnApplyWindowInsetsListener",),
        "Modern window insets": ("Landroid/view/WindowInsets;->getInsets",),
        "System bars inset type": ("Landroid/view/WindowInsets$Type;->systemBars",),
        "Bottom window inset": ("Landroid/view/WindowInsets;->getSystemWindowInsetBottom",),
        "Status bar color": ("Landroid/view/Window;->setStatusBarColor",),
        "Navigation bar color": ("Landroid/view/Window;->setNavigationBarColor",),
        "Rounded cards": ("Landroid/graphics/drawable/GradientDrawable;->setCornerRadius",),
    }
    missing = [
        name
        for name, needles in checks.items()
        if not any(needle in output for needle in needles for output in outputs)
    ]
    if not _window_flag(index, "addFlags", "FLAG_LAYOUT_NO_LIMITS", 0x80000200):
        missing.append("Layout behind system bars")
    if not _window_flag(index, "clearFlags", "FLAG_DIM_BEHIND", 0x00000002):
        missing.append("Dim behind cleared")
    if missing:
        return False, "missing " + ", ".join(missing)
    return True, "native Samsung row, edge-to-edge opaque Dialog, window insets, switches and rounded cards"


def promotion_menu_hooks(index: dict) -> tuple[bool, str]:
    methods = index.get(DASHBOARD_FRAGMENT, [])
    prepare = next(
        (
            m
            for m in methods
            if m.name == "onPrepareOptionsMenu"
            and m.descriptor == "(Landroid/view/Menu;)V"
            and not m.access_flags & STATIC
        ),
        None,
    )
    inflate = next(
        (
            m
            for m in methods
            if m.descriptor.replace(" ", "") == "(Landroid/view/Menu;Landroid/view/MenuInflater;)V"
            and not m.access_flags & STATIC
            and any("inflateCommonDashboardMenu()" in s for s in method_strings(m))
        ),
        None,
    )
    if prepare is None or inflate is None:
        return False, "dashboard menu creation/prepare anchors not found"
    gateway_calls = sum(
        1
        for meth in (prepare, inflate)
        for ins in instructions_of(meth)
        if "MorpheRuntime;->setMenuItemVisibility(Landroid/view/MenuItem;Z)V" in (
            (ins.get_output() or "").replace(" ", "")
        )
    )
    stock_calls = [
        meth.name
        for meth in (prepare, inflate)
        if method_references(meth, "MenuItem", "setVisible")
    ]
    prepare_body = instructions_of(prepare)
    update_indices = [
        i
        for i, ins in enumerate(prepare_body)
        if "MorpheRuntime;->updatePromotionMenuItem(Landroid/view/MenuItem;)V" in (ins.get_output() or "")
    ]
    super_indices = [i for i, ins in enumerate(prepare_body) if ins.get_name() == "invoke-super"]
    super_registers = registers(prepare_body[super_indices[-1]].get_output() or "") if super_indices else []
    find_indices = [
        i
        for i, ins in enumerate(prepare_body)
        if "Landroid/view/Menu;->findItem(I)" in (ins.get_output() or "")
    ]
    menu_register_ok = bool(update_indices) and len(super_registers) >= 2 and any(
        super_indices[-1] < i < update_indices[-1]
        and (regs := registers(prepare_body[i].get_output() or ""))
        and regs[0] == super_registers[1]
        for i in find_indices
    )
    menu_id_present = any(
        ins.get_name().startswith("const")
        and (
            str(PROMOTION_MENU_ID) in (ins.get_output() or "")
            or hex(PROMOTION_MENU_ID) in (ins.get_output() or "")
        )
        for ins in prepare_body
    )
    update_ok = bool(update_indices) and bool(super_indices) and update_indices[-1] > super_indices[-1]
    ok = gateway_calls >= 2 and not stock_calls and update_ok and menu_register_ok and menu_id_present
    detail = (
        f"visibility gateway calls={gateway_calls}, stock calls={stock_calls}, "
        f"prepare update={update_ok}, menu register={menu_register_ok}, menu id={menu_id_present}"
    )
    return ok, detail


def promotion_surface_hooks(index: dict) -> tuple[bool, str]:
    checks: list[tuple[str, bool]] = []
    view = _method(index, DISCOVER_VIEW, "r")
    if view:
        checks.append(("Discover+ view refresh", find_runtime_stub(view, "hidePromotionView") == "return-void"))
    calm = _method(index, CALM_VIEW, "setUpdated")
    if calm:
        checks.append(("Calm Premium card", find_runtime_stub(calm, "hidePromotionView") == "return-void"))
    coupon_view = index.get(COUPON_VIEW, [])
    if coupon_view:
        checks.append(("coupon card inflation", any(m.name == "<init>" and has_runtime_call(m, "hidePromotionView") for m in coupon_view)))
    discover_contents = [
        (cls, m)
        for cls, methods in index.items()
        for m in methods
        if m.name == "setContents" and m.descriptor.startswith("(Lcom/samsung/android/app/shealth/discoverplus/")
    ]
    if discover_contents:
        guarded = [m for _, m in discover_contents if find_runtime_stub(m, "hidePromotionView") == "return-zero"]
        inherited = [
            m
            for _, m in discover_contents
            if m not in guarded and any(ins.get_name() == "invoke-super" for ins in instructions_of(m))
        ]
        checks.append(("Discover+ cards", bool(guarded) and len(guarded) + len(inherited) == len(discover_contents)))
    home_views = [
        m
        for cls, methods in index.items()
        if cls.startswith("Lcom/samsung/android/app/shealth/home/promotion/")
        for m in methods
        if m.name == "onCreateView"
    ]
    if home_views:
        checks.append(("home promotion reinflation", all(has_runtime_call(m, "hidePromotionView") for m in home_views)))
    commercial_entries = [
        (cls, m)
        for cls, methods in index.items()
        for m in methods
        if any("startMedicationCouponActivity sourceType=" in s or "1mg.com/online-doctor-consultation" in s for s in method_strings(m))
    ]
    if commercial_entries:
        checks.append(("coupon/partner entry points", all(find_runtime_stub(m, "isPromotionBlockingEnabled") == "return-void" for _, m in commercial_entries)))
    activity_types = [
        "Lcom/samsung/android/app/shealth/home/promotion/HomeEventTabActivity;",
        "Lcom/samsung/android/app/shealth/home/promotion/HomePromotionDetailActivity;",
        "Lcom/samsung/android/app/shealth/tracker/medication/ui/views/coupon/MedicationCouponActivity;",
    ]
    for cls in activity_types:
        on_create = _method(index, cls, "onCreate")
        if on_create:
            checks.append((f"activity {cls.rsplit('/', 1)[-1]}", activity_finish_guard(on_create)))
    simple_web = _method(index, SIMPLE_WEB_VIEW, "onCreate")
    if simple_web:
        checks.append(("second promotion WebView", activity_finish_guard(simple_web) and any(
            ins.get_name() == "instance-of" and SECOND_WEB_VIEW in (ins.get_output() or "")
            for ins in instructions_of(simple_web)
        )))
    failed = [name for name, ok in checks if not ok]
    if failed:
        return False, "missing or invalid hooks: " + ", ".join(failed)
    if not checks:
        return True, "commercial anchors absent (patch no-ops)"
    return True, f"{len(checks)} identified view/activity/entry-point groups guarded"


def atlas_runtime_blocked(index: dict) -> tuple[bool, str]:
    checks: list[tuple[str, bool]] = []
    api_methods = index.get(ATLAS_API, [])
    if api_methods:
        checks.append(("Atlas URL builder", any(
            runtime_stub_shape(m, "isDiagnosticsBlockingEnabled") == "return-runtime-string"
            and has_runtime_call(m, "blockedAtlasEndpoint")
            for m in api_methods
        )))
    senders = [
        (cls, m)
        for cls, methods in index.items()
        for m in methods
        if any("dls.di.atlas.samsung.com" in s for s in method_strings(m))
        and any("[DLS SEND] Send :" in s for s in method_strings(m))
    ]
    if senders:
        checks.append(("Atlas DLS sender", all(find_runtime_stub(m, "isDiagnosticsBlockingEnabled") == "return-void" for _, m in senders)))
    failed = [name for name, ok in checks if not ok]
    if failed:
        return False, ", ".join(failed)
    return True, f"{len(checks)} Atlas send paths conditionally blocked" if checks else "Atlas anchors absent"


def diagmon_writers_stubbed(index: dict) -> tuple[bool, str]:
    live, stubbed, found_authority = [], [], False
    for cls, methods in index.items():
        for m in methods:
            if not any(DIAGMON_AUTHORITY in s for s in method_strings(m)):
                continue
            found_authority = True
            _, ret = parse_descriptor(m.descriptor)
            if ret != "V" or m.name in ("<init>", "<clinit>"):
                continue
            if runtime_stub_shape(m, "isDiagnosticsBlockingEnabled") == "return-void":
                stubbed.append(f"{cls}->{m.name}")
            else:
                live.append(f"{cls}->{m.name}")
    if live:
        return False, f"DiagMon writer still live: {live[0]}"
    if stubbed:
        return True, f"{len(stubbed)} conditional DiagMon writers"
    return True, "DiagMon authority present but no eligible writers" if found_authority else "DiagMon anchor absent"


def health_analytics_blocked(index: dict) -> tuple[bool, str]:
    expected = {"post", "queue", "baseUrl"}
    found, hooked = set(), set()
    for cls, methods in index.items():
        for m in methods:
            strings = method_strings(m)
            if not any(UEP_TAG in s for s in strings):
                continue
            params, ret = parse_descriptor(m.descriptor)
            kind = None
            shape = None
            if ret == "V" and params == ["I", "I", "Landroid/os/Bundle;"]:
                kind, shape = "post", "return-void"
            elif ret == "I" and params == ["Lorg/json/JSONObject;"]:
                kind, shape = "queue", "return-zero"
            elif ret == "Ljava/lang/String;" and not params and any("samsunghealthanalytics.com" in s for s in strings):
                kind, shape = "baseUrl", "return-string"
            if kind:
                found.add(kind)
                if runtime_stub_shape(m, "isHealthAnalyticsBlockingEnabled") == shape:
                    hooked.add(kind)
                else:
                    return False, f"UEP {kind} is not conditionally blocked ({cls}->{m.name})"
    worker = _method(index, SYNC_TELEMETRY_WORKER, "checkConsent")
    if worker:
        found.add("worker")
        if runtime_stub_shape(worker, "isHealthAnalyticsBlockingEnabled") == "return-zero":
            hooked.add("worker")
        else:
            return False, "SyncTelemetryWorker.checkConsent is not conditionally false"
    missing = (expected | {"worker"}) - hooked
    if missing and found:
        return False, f"missing Health/UEP hooks: {sorted(missing)}"
    return True, f"Health/UEP hooks: {sorted(hooked)}" if hooked else "Health/UEP anchors absent"


def insight_analytics_blocked(index: dict) -> tuple[bool, str]:
    hooked, found = 0, 0
    for method in index.get(INSIGHT_URL_PROVIDER, []):
        params, ret = parse_descriptor(method.descriptor)
        if method.name not in {"a", "b", "d"} or ret != "Ljava/lang/String;" or params:
            continue
        if not any("insight" in s and "samsunghealth.com" in s for s in method_strings(method)):
            continue
        found += 1
        if runtime_stub_shape(method, "isHealthAnalyticsBlockingEnabled") != "return-string":
            return False, f"Insight URL is not conditionally blocked: {method.name}"
        hooked += 1
    for method in index.get(INSIGHT_LOG_MANAGER, []):
        if method.name not in {"a", "b", "c"} or not method.descriptor.endswith(")V"):
            continue
        found += 1
        if runtime_stub_shape(method, "isHealthAnalyticsBlockingEnabled") != "return-void":
            return False, f"Insight log writer is not conditionally blocked: {method.name}"
        hooked += 1
    if not found:
        return True, "Insight anchors absent"
    return True, f"{hooked}/{found} Insight URL/log paths conditionally blocked"


def _runtime_io_guard_before(meth: DexMethod, call_index: int, key: str) -> bool:
    ins_list = instructions_of(meth)
    for position in range(call_index - 1, -1, -1):
        instruction = ins_list[position]
        output = instruction.get_output() or ""
        if instruction.get_name() != "invoke-static" or f"{RUNTIME_CLASS}->{key}()Z" not in output:
            continue
        guard = ins_list[position + 1:call_index]
        return (
            any(i.get_name() == "new-instance" and "Ljava/io/IOException;" in (i.get_output() or "") for i in guard)
            and any(i.get_name() == "throw" for i in guard)
        )
    return False


def ai_health_data_blocked(index: dict) -> tuple[bool, str]:
    methods = index.get(AI_SESSION_REPOSITORY, [])
    if not methods:
        return True, "AI/Healix anchor absent"
    calls, hooked = 0, 0
    for method in methods:
        if not any("app/chat/sessions" in s for s in method_strings(method)):
            continue
        for position, instruction in enumerate(instructions_of(method)):
            output = instruction.get_output() or ""
            if instruction.get_name() != "invoke-interface" or f"{AI_RETROFIT_API}->" not in output:
                continue
            calls += 1
            if _runtime_io_guard_before(method, position, "isAiHealthDataBlockingEnabled"):
                hooked += 1
            else:
                return False, f"AI session call is not conditionally blocked: {method.name}"
    if not calls:
        return False, "AI session methods found but no Retrofit calls"
    return True, f"{hooked}/{calls} AI/Healix session calls conditionally blocked"


def network_logs_blocked(index: dict) -> tuple[bool, str]:
    method = _method(index, HTTP_LOGGING_INTERCEPTOR, "intercept")
    if method is None:
        return True, "HTTP logging anchor absent"
    ins_list = instructions_of(method)
    bypass = any(
        i.get_name() == "invoke-virtual" and "Ltxu;->b(Lzfv;)Lunv;" in (i.get_output() or "")
        for i in ins_list
    )
    if not has_runtime_call(method, "isNetworkLogBlockingEnabled") or not bypass:
        return False, "HTTP logging interceptor lacks the conditional proceed/request bypass"
    return True, "HTTP logging conditionally bypasses body/header logging"


def precise_location_blocked(index: dict) -> tuple[bool, str]:
    found, hooked = 0, 0
    for cls in sorted(PRECISE_LOCATION_FETCHERS):
        method = _method(index, cls, "fetchCurrentCondition")
        if method is None:
            continue
        found += 1
        if runtime_stub_shape(method, "isPreciseLocationBlockingEnabled") != "return-void":
            return False, f"Precise-location fetcher is not conditionally blocked: {cls}"
        hooked += 1
    if not found:
        return True, "Precise-location anchors absent"
    return True, f"{hooked}/{found} precise-location fetchers conditionally blocked"


def firebase_analytics_blocked(index: dict) -> tuple[bool, str]:
    hooked = 0
    methods = index.get(FIREBASE_ANALYTICS, [])
    if methods:
        expected = {
            "logToScion": "return-void",
            "logToFirelog": "return-void",
            "deliveryMetricsExportToBigQueryEnabled": "return-zero",
        }
        for name, shape in expected.items():
            method = _method(index, FIREBASE_ANALYTICS, name)
            if method is None or runtime_stub_shape(method, "isFirebaseAnalyticsBlockingEnabled") != shape:
                return False, f"Firebase hook missing or invalid: {name}"
            hooked += 1
    collection_methods = index.get(FIREBASE_DATA_COLLECTION, [])
    if collection_methods:
        for name in ("readAutoDataCollectionEnabled", "readManifestDataCollectionEnabled", "isEnabled"):
            method = _method(index, FIREBASE_DATA_COLLECTION, name)
            if method is None or runtime_stub_shape(method, "isFirebaseAnalyticsBlockingEnabled") != "return-zero":
                return False, f"Firebase data-collection hook missing or invalid: {name}"
            hooked += 1
    if not hooked:
        return True, "Firebase analytics/data-collection anchors absent"
    return True, f"{hooked} Firebase analytics/data-collection hooks conditionally blocked"


def open_telemetry_blocked(index: dict) -> tuple[bool, str]:
    methods = index.get(BWELL_TELEMETRY, [])
    if not methods:
        return True, "OpenTelemetry/BWell anchor absent"
    if not any(runtime_stub_shape(m, "isOpenTelemetryBlockingEnabled") == "return-field" for m in methods):
        return False, "BWell no-op singleton is not conditionally returned"
    return True, "BWell/OpenTelemetry no-op singleton conditionally returned"


def maker_check_methods(index: dict) -> set[tuple[str, str]]:
    makers = set()
    for cls, methods in index.items():
        for m in methods:
            if m.descriptor != "()Z" or not m.access_flags & STATIC or m.method_ref is None:
                continue
            if not any("samsung" in value for value in method_strings(m)):
                continue
            ins_list = instructions_of(m)
            if not any(i.get_name() == "sget-object" and BUILD_MANUFACTURER in (i.get_output() or "") for i in ins_list):
                continue
            if any(string_value(i) == "samsung" for i in ins_list if i.get_name().startswith("const-string")):
                makers.add((cls, m.name))
    return makers


def _static_callee(out: str) -> tuple[str, str] | None:
    ref = out.split("}, ")[-1].strip()
    if "->" not in ref:
        return None
    cls, rest = ref.split("->", 1)
    return cls, rest.split("(", 1)[0]


def _sharing_guard(ins_list: list, call_index: int) -> bool:
    i = call_index + 1
    if i + 5 >= len(ins_list):
        return False
    if ins_list[i].get_name() != "move-result":
        return False
    if not ins_list[i + 1].get_name().startswith("invoke-static") or "MorpheRuntime;->isHealthSharingEnabled()Z" not in (ins_list[i + 1].get_output() or ""):
        return False
    if ins_list[i + 2].get_name() != "move-result" or ins_list[i + 3].get_name() != "if-eqz":
        return False
    if ins_list[i + 4].get_name() != "const/16" or _literal(ins_list[i + 4].get_output() or "") != 1:
        return False
    original = registers_before_ref(ins_list[i].get_output() or "")
    forced = registers_before_ref(ins_list[i + 4].get_output() or "")
    return len(original) == len(forced) == 1 and original == forced


def health_sharing_forced(index: dict) -> tuple[bool, str]:
    gates = [
        (cls, m)
        for cls, methods in index.items()
        for m in methods
        if any(SHARE_LOG in s for s in method_strings(m))
    ]
    if not gates:
        return True, "no sharing checks (patch no-ops)"
    makers = maker_check_methods(index)
    live, guarded = 0, 0
    for cls, m in gates:
        ins_list = instructions_of(m)
        for i, ins in enumerate(ins_list):
            if not ins.get_name().startswith("invoke-static"):
                continue
            if _static_callee(ins.get_output() or "") not in makers:
                continue
            if _sharing_guard(ins_list, i):
                guarded += 1
            else:
                live += 1
    if live:
        return False, f"{live} maker check result(s) lack the runtime guard"
    if guarded:
        return True, f"{guarded} maker results conditionally read Samsung"
    return False, "sharing gates present but no maker check call sites found"


def _branch_offset(out: str) -> int | None:
    match = re.search(r"([+-]?)([0-9a-f]+)h\s*$", out)
    return (-1 if match.group(1) == "-" else 1) * int(match.group(2), 16) if match else None


def _matches(ins, want) -> bool:
    name, needle = want
    return ins.get_name() == name and (not needle or needle in (ins.get_output() or ""))


def _regs(out: str, invoke: bool) -> list[int]:
    return registers(out) if invoke else registers_before_ref(out)


def signin_return_refront(index: dict) -> tuple[bool, str]:
    on_create = next(
        (m for m in index.get(RESPONSE_ACTIVITY, []) if m.name == "onCreate" and m.descriptor == "(Landroid/os/Bundle;)V"),
        None,
    )
    ins_list = instructions_of(on_create) if on_create else []
    dispatch = next(
        (i for i, ins in enumerate(ins_list) if ins.get_name() == "invoke-interface" and FUNCTION1_INVOKE in (ins.get_output() or "")),
        None,
    )
    if dispatch is None:
        return True, "no browser sign-in hand-off (patch no-ops)"
    names = [i.get_name() for i in ins_list]
    outs = [i.get_output() or "" for i in ins_list]
    start = dispatch + 1
    own_finish = start + 15
    disabled_nop = start + 17
    stock_finish = start + 18
    if (
        len(ins_list) < stock_finish + 2
        or names[stock_finish] != "invoke-virtual"
        or "->finish()V" not in outs[stock_finish]
        or names[stock_finish + 1] != "return-void"
    ):
        return False, "the redirect receiver still only finishes after the callback"
    block = ins_list[start:stock_finish]
    if len(block) != len(REFRONT_BLOCK):
        return False, "the conditional re-front block has an unexpected length"
    for k, want in enumerate(REFRONT_BLOCK):
        if not _matches(block[k], want):
            return False, f"the re-front block differs at instruction {k} ({names[start + k]})"

    def one(k: int, invoke: bool, position: int = 0) -> int:
        return _regs(outs[start + k], invoke)[position]

    accessor_out = outs[start + 5].split(", ", 1)[-1]
    function = registers(outs[dispatch])[0]
    int_register = one(3, False)
    reference_roles = {function, one(5, True), one(6, False), one(7, False, 1), one(10, False)}
    int_roles = {
        int_register, one(1, False), one(2, False), one(4, False), one(7, False),
        one(8, False), one(12, False), one(13, True, 1),
    }
    owner = registers(outs[stock_finish])[0]
    owner_roles = {owner, one(11, True, 1), one(14, True), one(15, True)}
    intent = one(9, False)
    intent_roles = {intent, one(11, True), one(13, True), one(14, True, 1)}
    if len(reference_roles) != 1 or len(int_roles) != 1 or len(owner_roles) != 1 or len(intent_roles) != 1:
        return False, "the re-front block's registers do not keep their roles"
    if len({next(iter(reference_roles)), next(iter(int_roles)), next(iter(owner_roles)), next(iter(intent_roles))}) != 4:
        return False, "the re-front block's register roles overlap"
    if _literal(outs[start + 12]) != RETURN_FLAGS:
        return False, "the re-front flags are not CLEAR_TOP | SINGLE_TOP"

    lengths = [getattr(ins, "get_length", lambda: None)() for ins in ins_list]
    if all(isinstance(n, int) for n in lengths):
        offsets = [sum(lengths[:i]) // 2 for i in range(len(ins_list))]
        for k, target in ((2, disabled_nop), (4, own_finish), (8, own_finish)):
            rel = _branch_offset(outs[start + k])
            if rel is None or offsets[start + k] + rel != offsets[target]:
                return False, f"branch {k} in the re-front block does not land on its intended target"
        stock_skips = [
            i
            for i in range(dispatch)
            if names[i] == "if-eqz"
            and (rel := _branch_offset(outs[i])) is not None
            and offsets[i] + rel == offsets[stock_finish]
        ]
        if not stock_skips:
            return False, "the stock no-callback skip no longer lands on the stock finish()"
    return True, f"conditional re-front block in place ({accessor_out})"


def _osm_method(index: dict, cls: str, name: str, descriptor: str) -> DexMethod | None:
    return next((m for m in index.get(cls, []) if m.name == name and m.descriptor == descriptor), None)


def _osm_call(ins, name: str, descriptor: str | None = None) -> bool:
    out = ins.get_output() or ""
    return (
        ins.get_name().startswith("invoke-")
        and f"{OSM_RUNTIME_CLASS}->{name}(" in out
        and (descriptor is None or descriptor in out)
    )


def _osm_entry_hook(meth: DexMethod | None, name: str, descriptor: str, register_count: int) -> bool:
    ins_list = instructions_of(meth)
    if not ins_list or not _osm_call(ins_list[0], name, descriptor):
        return False
    regs = registers(ins_list[0].get_output() or "")
    return len(regs) == register_count and len(set(regs)) == register_count


def _osm_snapshot_guard(meth: DexMethod | None) -> bool:
    ins_list = instructions_of(meth)
    if len(ins_list) < 5 or not _osm_call(
        ins_list[0], "shouldSkipSnapshot", "(Ljava/lang/Object; Ljava/lang/Object;)Z"
    ):
        return False
    call_regs = registers(ins_list[0].get_output() or "")
    if len(call_regs) != 2 or len(set(call_regs)) != 2:
        return False
    if ins_list[1].get_name() != "move-result" or ins_list[2].get_name() != "if-eqz":
        return False
    if ins_list[3].get_name() != "return-void" or ins_list[4].get_name() != "nop":
        return False
    result_regs = registers_before_ref(ins_list[1].get_output() or "")
    branch_regs = registers_before_ref(ins_list[2].get_output() or "")
    if len(result_regs) != 1 or result_regs != branch_regs:
        return False
    lengths = [getattr(ins, "get_length", lambda: None)() for ins in ins_list]
    if all(isinstance(length, int) for length in lengths):
        offsets = [sum(lengths[:i]) // 2 for i in range(len(ins_list))]
        relative = _branch_offset(ins_list[2].get_output() or "")
        if relative is None or offsets[2] + relative != offsets[4]:
            return False
    return True


def open_street_map_installed(index: dict) -> tuple[bool, str]:
    runtime_methods = index.get(OSM_RUNTIME_CLASS, [])
    if not runtime_methods:
        return False, "OpenStreetMap runtime absent"
    required_runtime_methods = {
        "beginMapView",
        "wrapMapView",
        "wrapDirectMapView",
        "bindGoogleMap",
        "resolveMapType",
        "addPolyline",
        "addMarker",
        "addCircle",
        "clearMap",
        "shouldSkipSnapshot",
        "destroyMapView",
        "registerDirectLifecycle",
        "setGoogleMapType",
    }
    present_runtime_methods = {m.name for m in runtime_methods}
    missing_runtime_methods = sorted(required_runtime_methods - present_runtime_methods)
    if missing_runtime_methods:
        return False, f"OpenStreetMap runtime methods missing: {missing_runtime_methods}"
    for needle in (
        "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        "https://unpkg.com/leaflet@1.9.4/dist/leaflet.js",
        "© OpenStreetMap contributors",
        "shealthClear",
    ):
        if const_string_hits(index, needle) == 0:
            return False, f"OpenStreetMap runtime string missing: {needle}"

    fragment_create = _osm_method(
        index,
        SUPPORT_MAP_FRAGMENT,
        "onCreateView",
        "(Landroid/view/LayoutInflater; Landroid/view/ViewGroup; Landroid/os/Bundle;)Landroid/view/View;",
    )
    if not _osm_entry_hook(fragment_create, "beginMapView", "(Ljava/lang/Object;)V", 1):
        return False, "SupportMapFragment owner is not captured at onCreateView entry"
    fragment_ins = instructions_of(fragment_create)
    wrap_indices = [i for i, ins in enumerate(fragment_ins) if _osm_call(ins, "wrapMapView", "(Landroid/view/View;)")]
    if len(wrap_indices) != 1:
        return False, "SupportMapFragment must have exactly one one-argument wrapMapView call"
    wrap_index = wrap_indices[0]
    if wrap_index + 2 >= len(fragment_ins):
        return False, "SupportMapFragment wrap has no result/return pair"
    if fragment_ins[wrap_index + 1].get_name() != "move-result-object" or fragment_ins[wrap_index + 2].get_name() != "return-object":
        return False, "SupportMapFragment wrap does not feed the actual return register"
    wrap_regs = registers(fragment_ins[wrap_index].get_output() or "")
    result_regs = registers_before_ref(fragment_ins[wrap_index + 1].get_output() or "")
    return_regs = registers_before_ref(fragment_ins[wrap_index + 2].get_output() or "")
    if len(wrap_regs) != 1 or wrap_regs != result_regs or result_regs != return_regs:
        return False, "SupportMapFragment wrap/register roles are inconsistent"
    fragment_destroy = _osm_method(index, SUPPORT_MAP_FRAGMENT, "onDestroyView", "()V")
    if not _osm_entry_hook(fragment_destroy, "destroyMapView", "(Ljava/lang/Object;)V", 1):
        return False, "SupportMapFragment.onDestroyView cleanup is missing"

    overlay_methods = (
        ("addPolyline", "(Lcom/google/android/gms/maps/model/PolylineOptions;)Lcom/google/android/gms/maps/model/Polyline;", "addPolyline"),
        ("addMarker", "(Lcom/google/android/gms/maps/model/MarkerOptions;)Lcom/google/android/gms/maps/model/Marker;", "addMarker"),
        ("addCircle", "(Lcom/google/android/gms/maps/model/CircleOptions;)Lcom/google/android/gms/maps/model/Circle;", "addCircle"),
    )
    for method_name, descriptor, runtime_name in overlay_methods:
        if not _osm_entry_hook(
            _osm_method(index, GOOGLE_MAP, method_name, descriptor),
            runtime_name,
            "(Ljava/lang/Object; Ljava/lang/Object;)V",
            2,
        ):
            return False, f"GoogleMap.{method_name} overlay hook is missing or has aliased registers"
    if not _osm_entry_hook(_osm_method(index, GOOGLE_MAP, "clear", "()V"), "clearMap", "(Ljava/lang/Object;)V", 1):
        return False, "GoogleMap.clear hook is missing"
    map_type = _osm_method(index, GOOGLE_MAP, "setMapType", "(I)V")
    map_type_ins = instructions_of(map_type)
    if len(map_type_ins) < 3 or not _osm_call(map_type_ins[0], "resolveMapType", "(Ljava/lang/Object; I)I"):
        return False, "GoogleMap.setMapType resolver is missing"
    map_type_regs = registers(map_type_ins[0].get_output() or "")
    if len(map_type_regs) != 2 or len(set(map_type_regs)) != 2:
        return False, "GoogleMap.setMapType resolver registers are aliased"
    if map_type_ins[1].get_name() != "move-result":
        return False, "GoogleMap.setMapType resolver result is not consumed"
    if registers_before_ref(map_type_ins[1].get_output() or "") != [map_type_regs[1]]:
        return False, "GoogleMap.setMapType resolver does not replace the requested type register"
    snapshot_one = _osm_method(index, GOOGLE_MAP, "snapshot", f"({SNAPSHOT_CALLBACK})V")
    snapshot_two = _osm_method(index, GOOGLE_MAP, "snapshot", f"({SNAPSHOT_CALLBACK} Landroid/graphics/Bitmap;)V")
    if not _osm_snapshot_guard(snapshot_one) or not _osm_snapshot_guard(snapshot_two):
        return False, "GoogleMap snapshot guards or branch targets are invalid"

    direct_create = _osm_method(index, MAP_VIEW, "onCreate", "(Landroid/os/Bundle;)V")
    if not _osm_entry_hook(direct_create, "wrapDirectMapView", "(Ljava/lang/Object;)Landroid/view/View;", 1):
        return False, "MapView.onCreate direct wrapping is missing"
    direct_destroy = _osm_method(index, MAP_VIEW, "onDestroy", "()V")
    if direct_destroy is not None:
        if not _osm_entry_hook(direct_destroy, "destroyMapView", "(Ljava/lang/Object;)V", 1):
            return False, "MapView.onDestroy cleanup is missing"
    else:
        attach_methods = {
            m.name
            for cls, methods in index.items()
            if cls.startswith(OSM_RUNTIME_CLASS[:-1] + "$")
            for m in methods
        }
        if not {"onViewAttachedToWindow", "onViewDetachedFromWindow"}.issubset(attach_methods):
            return False, "direct MapView attach-state cleanup is missing"

    callbacks = [
        (cls, m)
        for cls, methods in index.items()
        for m in methods
        if m.name == "onMapReady" and m.descriptor == f"({GOOGLE_MAP})V" and instructions_of(m)
    ]
    if not callbacks:
        return False, "no concrete onMapReady callbacks found"
    for cls, callback in callbacks:
        if not _osm_entry_hook(callback, "bindGoogleMap", "(Ljava/lang/Object; Ljava/lang/Object;)V", 2):
            return False, f"onMapReady binding is missing or has aliased registers: {cls}"
    return True, f"fragment=3, GoogleMap=7, direct=1, callbacks={len(callbacks)}, runtime strings and cleanup present"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--original", required=True, type=Path)
    parser.add_argument("--patched", required=True, type=Path)
    parser.add_argument("--json-out", type=Path)
    args = parser.parse_args()
    make_console_safe()
    for path in (args.original, args.patched):
        if not path.is_file():
            sys.exit(f"FATAL: APK not found: {path}")
    print(f"Verifying patched APK: {args.patched.name}")
    print("Indexing patched dex…", file=sys.stderr)
    patched_index, patched_dex_buffers = load_dex_index(args.patched)
    prepare_index(patched_index)
    fingerprints = parse_fingerprints()
    mark_optional(fingerprints)
    hard_fail, results = [], []

    for fp in fingerprints:
        match = find_fingerprint(patched_index, fp)
        shape = runtime_stub_shape(match) if match else None
        if shape:
            status, detail = "GUARDED", shape
        elif match is None and fp.optional:
            status, detail = "ABSENT", "not in this Health version"
        elif match is None:
            status, detail = "MISSING", "not found in patched dex"
            hard_fail.append(fp.name)
        else:
            status, detail = "NOT_GUARDED", f"{len(instructions_of(match))} instructions"
            hard_fail.append(fp.name)
        results.append({"check": fp.name, "status": status, "detail": detail})
    guarded = sum(r["status"] == "GUARDED" for r in results)
    absent = sum(r["status"] == "ABSENT" for r in results)
    print(f"Fingerprint stubs: {guarded} guarded, {absent} absent (optional), {len(results) - guarded - absent} not")

    six_x_redirect = has_six_x_account_redirect(patched_index)
    fetch_ok, fetch_detail = account_provider_fetch(patched_index, six_x_redirect)
    resolver_count = runtime_call_hits(patched_index, "resolveAccountString")
    sync_ok, sync_detail = account_sync_path(patched_index, require_anchors=not six_x_redirect)
    signin_count = const_string_hits(patched_index, SIGNIN)
    dummy_count = const_string_hits(patched_index, DUMMY)
    account_ok = fetch_ok and resolver_count > 0 and sync_ok
    print(f"Account: {'OK' if account_ok else 'FAIL'} — {fetch_detail}; {resolver_count} runtime resolvers")
    print(f"Account sync: {'OK' if sync_ok else 'FAIL'} — {sync_detail}")
    print(f"Account strings retained for bidirectional resolution: {SIGNIN}={signin_count}, {DUMMY}={dummy_count}")
    if not fetch_ok or resolver_count == 0:
        hard_fail.append("account_runtime_resolver")
    if not sync_ok:
        hard_fail.append("account_sync_path")

    missing_keys = [key for key in RUNTIME_KEYS if runtime_call_hits(patched_index, key) == 0]
    settings_count = runtime_call_hits(patched_index, "createItem", SETTINGS_CLASS)
    settings_ok, settings_detail = settings_row_hook(patched_index)
    runtime_ok = not missing_keys and settings_count > 0 and settings_ok
    print(
        f"Runtime settings: {'OK' if runtime_ok else 'FAIL'} — createItem calls={settings_count}, "
        f"{settings_detail}; missing keys={missing_keys}"
    )
    if not runtime_ok:
        hard_fail.append("runtime_settings")

    screen_ok, screen_detail = settings_screen(patched_index)
    print(f"Settings screen: {'OK' if screen_ok else 'FAIL'} — {screen_detail}")
    if not screen_ok:
        hard_fail.append("settings_screen")

    promo_ok, promo_detail = promotion_display_path(patched_index)
    surfaces_ok, surfaces_detail = promotion_surface_hooks(patched_index)
    menu_ok, menu_detail = promotion_menu_hooks(patched_index)
    promotions_ok = promo_ok and surfaces_ok and menu_ok
    print(
        f"Promotions: {'OK' if promotions_ok else 'FAIL'} — {promo_detail}; {surfaces_detail}; "
        f"menu: {menu_detail}"
    )
    if not promotions_ok:
        hard_fail.append("promotion_runtime_hooks")

    diagnostic_checks = {
        "atlas": atlas_runtime_blocked(patched_index),
        "diagmon": diagmon_writers_stubbed(patched_index),
        "health_analytics": health_analytics_blocked(patched_index),
        "insight_analytics": insight_analytics_blocked(patched_index),
        "firebase": firebase_analytics_blocked(patched_index),
        "open_telemetry": open_telemetry_blocked(patched_index),
        "ai_health_data": ai_health_data_blocked(patched_index),
        "network_logs": network_logs_blocked(patched_index),
        "precise_location": precise_location_blocked(patched_index),
    }
    for name, (ok, detail) in diagnostic_checks.items():
        print(f"Telemetry {name}: {'OK' if ok else 'FAIL'} — {detail}")
        if not ok:
            hard_fail.append(f"telemetry_{name}")

    share_ok, share_detail = health_sharing_forced(patched_index)
    print(f"Health sharing: {'OK' if share_ok else 'FAIL'} — {share_detail}")
    if not share_ok:
        hard_fail.append("health_sharing_forced")
    return_ok, return_detail = signin_return_refront(patched_index)
    print(f"Sign-in return: {'OK' if return_ok else 'FAIL'} — {return_detail}")
    if not return_ok:
        hard_fail.append("signin_return_refront")

    osm_ok, osm_detail = open_street_map_installed(patched_index)
    print(f"OpenStreetMap: {'OK' if osm_ok else 'FAIL'} — {osm_detail}")
    if not osm_ok:
        hard_fail.append("open_street_map_installed")

    print("Indexing original dex for the OpenStreetMap negative control…", file=sys.stderr)
    del patched_index, patched_dex_buffers
    prepare_index({})
    gc.collect()
    original_index, original_dex_buffers = load_dex_index(args.original)
    prepare_index(original_index)
    stock_osm_ok, stock_osm_detail = open_street_map_installed(original_index)
    stock_rejected = not stock_osm_ok
    print(f"OpenStreetMap stock negative control: {'OK' if stock_rejected else 'FAIL'} — {stock_osm_detail}")
    if not stock_rejected:
        hard_fail.append("open_street_map_stock_negative_control")
    del original_index, original_dex_buffers

    report = {
        "original": str(args.original),
        "patched": str(args.patched),
        "fingerprint_stubs": results,
        "account_provider_fetch": {"ok": fetch_ok, "detail": fetch_detail},
        "account_runtime_resolvers": resolver_count,
        "account_sync_path": {"ok": sync_ok, "detail": sync_detail},
        "signin_const_strings_retained": signin_count,
        "dummy_const_strings": dummy_count,
        "runtime_settings": {
            "ok": runtime_ok,
            "create_item_calls": settings_count,
            "detail": settings_detail,
            "missing_keys": missing_keys,
        },
        "settings_screen": {"ok": screen_ok, "detail": screen_detail},
        "promotion_display_path": {"ok": promo_ok, "detail": promo_detail},
        "promotion_surface_hooks": {"ok": surfaces_ok, "detail": surfaces_detail},
        "promotion_menu_hooks": {"ok": menu_ok, "detail": menu_detail},
        "telemetry": {name: {"ok": ok, "detail": detail} for name, (ok, detail) in diagnostic_checks.items()},
        "health_sharing_forced": {"ok": share_ok, "detail": share_detail},
        "signin_return_refront": {"ok": return_ok, "detail": return_detail},
        "open_street_map": {"ok": osm_ok, "detail": osm_detail},
        "open_street_map_stock_negative_control": {"ok": stock_rejected, "detail": stock_osm_detail},
        "hard_failures": hard_fail,
    }
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(json.dumps(report, indent=2))
    print()
    if hard_fail:
        print(f"RESULT: FAIL — {', '.join(hard_fail)}")
        return 1
    print("RESULT: PASS — all identified runtime guards and static DEX checks landed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
