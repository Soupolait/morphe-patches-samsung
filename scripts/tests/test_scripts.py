#!/usr/bin/env python3
"""Unit tests for scripts/ — the parts that need neither an APK nor androguard.

Covers the coupling between the Python tools and the Kotlin sources (the
fingerprints regex, the optional-target detection, Constants.kt), and the
dex checks in verify_patched.py against small fake method bodies.

Run from the repo root:
    python3 -m unittest discover -s scripts/tests
"""

from __future__ import annotations

import re
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace

SCRIPTS = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(SCRIPTS))

import preflight_fingerprints as preflight  # noqa: E402
import verify_patched as verify  # noqa: E402


def method(name, descriptor, flags=0, *insns):
    """A DexMethod whose method_ref yields (name, output) instructions."""
    ref = SimpleNamespace(
        get_instructions=lambda: (
            SimpleNamespace(get_name=lambda n=n: n, get_output=lambda o=o: o) for n, o in insns
        ),
        get_code=lambda: None,
    )
    return preflight.DexMethod(name=name, descriptor=descriptor, access_flags=flags, method_ref=ref)


def index_of(*classes):
    return {cls: list(methods) for cls, methods in classes}


def account_sync_index():
    classes = []
    for cls, names in preflight.ACCOUNT_SYNC_REQUIRED_METHODS.items():
        methods = []
        for name in sorted(names):
            insns = []
            if cls.endswith("SamsungAccountOdcConnection;") and name == "bindService":
                insns = [
                    ("const-string", 'v0, "com.osp.app.signin"'),
                    ("invoke-virtual", "v0, v1, v2, Landroid/content/Intent;->setClassName(Ljava/lang/String; Ljava/lang/String;)Landroid/content/Intent;"),
                    ("invoke-virtual", "v3, v0, v1, v2, Landroid/content/Context;->bindService(Landroid/content/Intent; Landroid/content/ServiceConnection; I)Z"),
                ]
            methods.append(method(name, "()V", 0, *insns))
        classes.append((cls, methods))
    return index_of(*classes)


def heuristic(report, name):
    return next(h for h in report if h["heuristic"] == name)


def runtime_guard(key, *body):
    return [
        ("invoke-static", f"{{}}, {verify.RUNTIME_CLASS}->{key}()Z"),
        ("move-result", "v0"),
        ("if-eqz", "v0, +0000h"),
        *body,
    ]


class KotlinCoupling(unittest.TestCase):
    def test_every_fingerprint_block_is_parsed(self):
        source = preflight.FINGERPRINTS_KT.read_text(encoding="utf-8")
        declared = re.findall(r"^object (\w+Fingerprint) : Fingerprint\(", source, re.MULTILINE)
        self.assertEqual(declared, [fp.name for fp in preflight.parse_fingerprints()])

    def test_every_fingerprint_is_stubbed_and_every_stub_target_exists(self):
        defined = {fp.name for fp in preflight.parse_fingerprints()}
        referenced = set()
        for kt in preflight.SHEALTH_DIR.glob("*.kt"):
            if kt.name != "Fingerprints.kt":
                referenced.update(re.findall(r"\b(\w+Fingerprint)\b", kt.read_text(encoding="utf-8")))
        self.assertEqual(referenced, defined)

    def test_optional_targets_are_declared(self):
        fingerprints = preflight.parse_fingerprints()
        preflight.mark_optional(fingerprints)
        optional = {fp.name for fp in fingerprints if fp.optional}
        self.assertTrue(optional)
        self.assertLessEqual(optional, {fp.name for fp in fingerprints})

    def test_targets_are_versions_newest_first(self):
        targets = preflight.supported_targets()
        as_tuples = [tuple(map(int, t.split("."))) for t in targets]
        self.assertTrue(all(len(t) == 4 for t in as_tuples), targets)
        self.assertEqual(as_tuples, sorted(as_tuples, reverse=True))
        self.assertIn("7.1.4.003", targets)
        self.assertIn("6.31.3.013", targets)


class RuntimeSourceChecks(unittest.TestCase):
    ROOT = SCRIPTS.parent
    SHEALTH = ROOT / "patches/src/main/kotlin/app/bigyank/patches/shealth"
    EXTENSION = ROOT / "extensions/shealth/src/main/java/app/bigyank/extension/shealth"

    def test_account_resolution_is_bidirectional_and_default_on(self):
        source = (self.EXTENSION / "MorpheRuntime.java").read_text(encoding="utf-8")
        self.assertIn("return value.replace(ACCOUNT_PACKAGE, DUMMY_ACCOUNT_PACKAGE);", source)
        self.assertIn("return value.replace(DUMMY_ACCOUNT_PACKAGE, ACCOUNT_PACKAGE);", source)
        self.assertIn("store == null || store.getBoolean(key, true)", source)

    def test_account_transformer_replaces_only_the_target_instruction(self):
        source = (self.SHEALTH / "SigninPackageReplacer.kt").read_text(encoding="utf-8")
        self.assertIn("mutableMethod.removeInstruction(replacement.index)", source)
        self.assertIn("mutableMethod.addInstructions(replacement.index, replacement.body)", source)
        self.assertNotIn("mutableMethod.replaceInstructions", source)

    def test_account_transformer_preserves_real_sync_identity(self):
        source = (self.SHEALTH / "SigninPackageReplacer.kt").read_text(encoding="utf-8")
        for prefix in preflight.REAL_ACCOUNT_CLASS_PREFIXES:
            with self.subTest(prefix=prefix):
                self.assertIn(f'"{prefix}"', source)
        for cls in preflight.REAL_ACCOUNT_CLASSES:
            with self.subTest(cls=cls):
                self.assertIn(f'"{cls}"', source)
        for method_ref in preflight.REAL_ACCOUNT_METHODS:
            with self.subTest(method_ref=method_ref):
                self.assertIn(f'"{method_ref}"', source)
        self.assertIn("preservesRealAccountClass(classDef.type)", source)
        self.assertIn('"${classDef.type}->${method.name}" in REAL_ACCOUNT_METHODS', source)

    def test_every_feature_patch_depends_on_runtime_settings(self):
        for name in (
            "KnoxBypassPatch.kt",
            "AccountBypassPatch.kt",
            "PromotionPatch.kt",
            "DiagnosticsPatch.kt",
            "HealthSharingPatch.kt",
            "SignInReturnPatch.kt",
            "OpenStreetMapPatch.kt",
        ):
            with self.subTest(name=name):
                self.assertIn("dependsOn(morpheRuntimeSettingsPatch)", (self.SHEALTH / name).read_text(encoding="utf-8"))
        runtime = (self.EXTENSION / "MorpheRuntime.java").read_text(encoding="utf-8")
        for key in verify.RUNTIME_KEYS:
            self.assertIn(f"public static boolean {key}()", runtime)
        settings = (self.EXTENSION / "MorpheSettings.java").read_text(encoding="utf-8")
        self.assertIn('title.setText("Patchs Morphe")', settings)
        self.assertIn("Proxy.newProxyInstance", settings)
        self.assertIn("Switch[] switches = new Switch[KEYS.length]", settings)
        self.assertIn("dialog.setContentView(createScreen(activity, dialog, switches))", settings)
        self.assertIn("toggle.setOnCheckedChangeListener", settings)
        self.assertIn("WindowManager.LayoutParams.MATCH_PARENT", settings)
        self.assertIn("View[] cachedRow = new View[1]", settings)
        self.assertIn('"home_settings_main_item_layout", "layout"', settings)
        self.assertIn("WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS", settings)
        self.assertIn("window.setDecorFitsSystemWindows(false)", settings)
        self.assertIn("root.setOnApplyWindowInsetsListener", settings)
        self.assertNotIn("setMultiChoiceItems", settings)

    def test_settings_row_and_promotion_menu_use_targeted_anchors(self):
        settings_patch = (self.SHEALTH / "RuntimeSettingsPatch.kt").read_text(encoding="utf-8")
        self.assertIn("GENERAL_HEADER_ID = 0x7f14053e", settings_patch)
        self.assertIn("val section = instructions?.let(::findGeneralSection)", settings_patch)
        self.assertIn("section.insertionIndex", settings_patch)
        self.assertIn("check-cast t0, $SETTINGS_ITEM_INTERFACE", settings_patch)
        self.assertNotIn("SETTINGS_ITEM_WRAPPER", settings_patch)
        self.assertNotIn("findMutableMethodOf(populate).addInstructions(\n            0,", settings_patch)
        self.assertNotIn("onCreateReturns", settings_patch)
        promotion_patch = (self.SHEALTH / "PromotionPanelStubber.kt").read_text(encoding="utf-8")
        self.assertIn("PROMOTION_MENU_ITEM_ID = 0x7f0a10db", promotion_patch)
        self.assertIn("setMenuItemVisibility(Landroid/view/MenuItem;Z)V", promotion_patch)
        self.assertIn("updatePromotionMenuItem(Landroid/view/MenuItem;)V", promotion_patch)
        runtime = (self.EXTENSION / "MorpheRuntime.java").read_text(encoding="utf-8")
        self.assertIn("PROMOTION_MENU_ITEM_ID = 0x7f0a10db", runtime)
        self.assertIn("PROMOTION_MENU_VISIBILITY.put(item, stockVisible)", runtime)

    def test_diagnostics_do_not_permanently_rewrite_hosts(self):
        source = (self.SHEALTH / "DiagnosticsPatch.kt").read_text(encoding="utf-8")
        self.assertNotIn("replaceStrings", source)
        self.assertIn("returnRuntimeStringWhenEnabled", source)


class FingerprintChecks(unittest.TestCase):
    FP = preflight.Fingerprint("ExampleFingerprint", "Lx/A;", "run", ["PRIVATE", "STATIC"], "Z", ["I"])

    def test_status_by_shape(self):
        cases = {
            "OK": method("run", "(I)Z", 0xA),
            "FLAGS_MISMATCH": method("run", "(I)Z", 0x1),  # public, not private static
            "SIG_MISMATCH": method("run", "(J)Z", 0xA),
            "MISSING_METHOD": method("walk", "(I)Z", 0xA),
        }
        for status, m in cases.items():
            with self.subTest(status=status):
                self.assertEqual(preflight.check_fingerprint(self.FP, index_of(("Lx/A;", [m])))["status"], status)
        self.assertEqual(preflight.check_fingerprint(self.FP, {})["status"], "MISSING_CLASS")


class Heuristics(unittest.TestCase):
    KNOX = "Lcom/samsung/android/service/health/security/"
    ROOT_CHECK = ("invoke-static", f"{KNOX}KnoxControl;->checkWarrantyBit(Ljava/lang/String;)I")

    def test_counts_only_methods_matching_the_kotlin_predicates(self):
        k = self.KNOX
        index = index_of(
            ("Lx/HomeAppCloseActivity;", [
                method("isRooted", "()Z", preflight.PRIVATE, self.ROOT_CHECK),
                method("isRootedPublic", "()Z", preflight.PUBLIC, self.ROOT_CHECK),  # Kotlin requires private
            ]),
            ("Lx/KnoxHandlerViewModel;", [
                method("isEnabled", "()Z", 0, ("iget-boolean", "v0, p0, Lx;->a:Z")),
                method("setEnabled", "(Z)V", 0, ("iput-boolean", "p1, p0, Lx;->a:Z")),
                method("helper", "()Z", preflight.STATIC, ("iget-boolean", "v0, v1, Lx;->a:Z")),  # static: skipped
            ]),
            ("Lx/Root;", [method("isRooted", "(Ljava/io/File;)Z", preflight.STATIC, ("const-string", '"$this$isRooted"'))]),
            (f"{k}sak/SakChecker;", [method("isSakSupported", "()Z", preflight.PUBLIC, ("const/4", "v0, 0x1"), ("return", "v0"))]),
            ("Lqsv;", [method("isSakSupported", "()Z", preflight.PUBLIC, ("const/4", "v0, 0x1"), ("return", "v0"))]),
            ("Labstract;", [method("isSakSupported", "()Z", preflight.ABSTRACT)]),
            ("Lx/promotion/discoverplus/j;", [
                method("load", "(Lx;Ljava/lang/Object;)Ljava/lang/Object;", preflight.STATIC, ("const-string", '"SHEALTH#PromotionDiscoverCardViewModel"')),
            ]),
        )
        report = preflight.run_heuristics(index, [b"com.osp.app.signin", b"com.osp.app.signin"])
        hits = {h["heuristic"]: h["hits"] for h in report}
        self.assertEqual(hits["oobe_knox_popup_launcher"], 0)
        self.assertEqual(hits["home_app_close_root_check"], 1)
        self.assertEqual(hits["knox_handler_viewmodel_getter"], 1)
        self.assertEqual(hits["knox_handler_viewmodel_setter"], 1)
        self.assertEqual(hits["rooted_file_check"], 1)
        self.assertEqual(hits["obfuscated_sak_checker"], 1)
        self.assertEqual(hits["promotion_display_path"], 1)
        self.assertEqual(hits["signin_package_strings"], 2)
        # Drift intel: the matched root check is excluded, the public
        # (unmatched) checkWarrantyBit caller is reported.
        intel = next(h for h in report if h["heuristic"] == "drift_intel")["intel"]
        self.assertEqual(intel[0]["classes"], ["Lx/HomeAppCloseActivity;->isRootedPublic"])

    def test_popup_launcher_needs_all_three_markers(self):
        def launcher(*insns):
            return index_of(("Lx/Oobe;", [method("launch", "(Landroid/app/Activity;Z)V", 0, *insns)]))

        markers = [("const-class", "Lx/HomeAppCloseActivity;"), ("const-string", '"OOBE_ERROR_KNOX"'), ("const-string", '"extra_error_code"')]
        self.assertEqual(heuristic(preflight.run_heuristics(launcher(*markers), []), "oobe_knox_popup_launcher")["hits"], 1)
        for drop in range(len(markers)):
            with self.subTest(dropped=drop):
                partial = [m for i, m in enumerate(markers) if i != drop]
                self.assertEqual(heuristic(preflight.run_heuristics(launcher(*partial), []), "oobe_knox_popup_launcher")["hits"], 0)

    def test_provider_fetch_is_only_required_without_the_6x_redirect(self):
        six_x = ("Lcom/samsung/android/sdk/healthdata/privileged/samsungaccount/SamsungAccountUtils;", [
            method("getSamsungAccountId", "(Landroid/content/Context;)Ljava/lang/String;", preflight.PRIVATE),
        ])
        empty = preflight.run_heuristics(index_of(six_x), [])
        self.assertEqual(heuristic(empty, "account_provider_fetch"), {"heuristic": "account_provider_fetch", "required": False, "hits": 0, "classes": [], "status": "INFO"})

        fetch = method("invokeSuspend", "(Ljava/lang/Object;)Ljava/lang/Object;", preflight.PUBLIC, ("const-string", '"getSamsungAccountId"'), ("invoke-virtual", "Landroid/content/ContentResolver;->call(Ljava/lang/String;)Ljava/lang/Object;"))
        found = preflight.run_heuristics(index_of(("Lx/SamsungAccountDataSourceImpl$1;", [fetch])), [])
        self.assertEqual(heuristic(found, "account_provider_fetch")["status"], "OK")
        missing = preflight.run_heuristics(index_of(("Lx/SamsungAccountDataSourceImpl$1;", [method("other", "()V", 0)])), [])
        self.assertEqual(heuristic(missing, "account_provider_fetch")["status"], "NO_TARGET")


class AccountSyncChecks(unittest.TestCase):
    def test_stock_preflight_requires_every_sync_anchor(self):
        report = preflight.run_heuristics(account_sync_index(), [])
        anchors = heuristic(report, "account_sync_anchors")
        self.assertEqual(anchors["status"], "OK")
        self.assertEqual(anchors["hits"], sum(map(len, preflight.ACCOUNT_SYNC_REQUIRED_METHODS.values())))

        broken = account_sync_index()
        cls = "Lcom/samsung/android/service/health/server/account/SamsungAccountOdcConnection;"
        broken[cls] = [m for m in broken[cls] if m.name != "bindService"]
        anchors = heuristic(preflight.run_heuristics(broken, []), "account_sync_anchors")
        self.assertEqual(anchors["status"], "NO_TARGET")
        self.assertIn(f"{cls}->bindService", anchors["classes"])

    def test_real_account_method_scope(self):
        self.assertTrue(preflight.is_real_account_method(
            "Lcom/samsung/android/service/health/server/account/SamsungAccountOdcConnection;",
            "bindService",
        ))
        self.assertTrue(preflight.is_real_account_method(
            "Lcom/osp/app/signin/sasdk/core/SaSDKManager;",
            "makeConnectedServicesIntent",
        ))
        self.assertFalse(preflight.is_real_account_method(
            "Lcom/osp/app/signin/sasdk/core/SaSDKManager;",
            "startStandAloneSaApp",
        ))

    def test_patched_sync_path_rejects_account_rewriting(self):
        patched = account_sync_index()
        odc = "Lcom/samsung/android/service/health/server/account/SamsungAccountOdcConnection;"
        bind = next(m for m in patched[odc] if m.name == "bindService")
        patched[odc].remove(bind)
        patched[odc].append(method(
            "bindService",
            "()V",
            0,
            ("const-string", 'v0, "com.osp.app.signin"'),
            ("invoke-static", f"v0, {verify.RUNTIME_CLASS}->resolveAccountString(Ljava/lang/String;)Ljava/lang/String;"),
            ("invoke-virtual", "v0, v1, v2, Landroid/content/Intent;->setClassName(Ljava/lang/String; Ljava/lang/String;)Landroid/content/Intent;"),
            ("invoke-virtual", "v3, v0, v1, v2, Landroid/content/Context;->bindService(Landroid/content/Intent; Landroid/content/ServiceConnection; I)Z"),
        ))
        ok, detail = verify.account_sync_path(patched, require_anchors=True)
        self.assertFalse(ok)
        self.assertIn("account resolver", detail)

    def test_patched_sync_path_keeps_real_odc_and_interface_resolvers(self):
        patched = account_sync_index()
        patched["Lx/Ui;"] = [method(
            "onClick",
            "()V",
            0,
            ("const-string", 'v0, "com.osp.app.signin"'),
            ("invoke-static", f"v0, {verify.RUNTIME_CLASS}->resolveAccountString(Ljava/lang/String;)Ljava/lang/String;"),
        )]
        ok, detail = verify.account_sync_path(patched, require_anchors=True)
        self.assertTrue(ok, detail)
        self.assertIn("1 interface resolvers retained", detail)

    def test_patched_sync_path_rejects_missing_odc_anchor(self):
        patched = account_sync_index()
        cls = "Lcom/samsung/android/service/health/server/account/SamsungAccountOdcConnection;"
        patched[cls] = [m for m in patched[cls] if m.name != "bindService"]
        ok, detail = verify.account_sync_path(patched, require_anchors=True)
        self.assertFalse(ok)
        self.assertIn("missing", detail)


class VerifyChecks(unittest.TestCase):
    SOURCE = "Lx/SamsungAccountDataSourceImpl$fetchAccountId$2;"
    FETCH = method("invokeSuspend", "(Ljava/lang/Object;)Ljava/lang/Object;", preflight.PUBLIC, ("const-string", '"getSamsungAccountId"'), ("invoke-virtual", "Landroid/content/ContentResolver;->call(Ljava/lang/String;)Ljava/lang/Object;"))
    NULL_STUB = method(
        "invokeSuspend",
        "(Ljava/lang/Object;)Ljava/lang/Object;",
        preflight.PUBLIC,
        *runtime_guard("isAccountBypassEnabled", ("const/4", "v1, 0x0"), ("return-object", "v1")),
    )

    def test_stub_shapes(self):
        zero = [("const/4", "v0, 0x0"), ("return", "v0")]
        cases = [
            ([("return-void", "")], "return-void"),
            (zero, "return-zero"),
            ([(n, o.replace("0x0", "0")) for n, o in zero], "return-zero"),
            ([("const/4", "v0, 0x0"), ("return-object", "v0")], "return-null"),
            # Patcher 2.9 prepends the stub; the original body stays as dead code.
            (zero + [("invoke-static", "Lx;->y()Z"), ("return", "v0")], "return-zero"),
            # Int-valued gates: returnEarly(0) writes a plain `const`, not `const/4`.
            ([("const", "v0, 0"), ("return", "v0"), ("invoke-static", "Lx;->y()I"), ("return", "v1")], "return-zero"),
            ([("const", "v0, 1"), ("return", "v0")], None),
            ([("return-void", ""), ("invoke-static", "Lx;->y()V")], "return-void"),
            ([("const/4", "v0, 0x0"), ("return-object", "v0"), ("const-string", '"tag"')], "return-null"),
            ([("const/4", "v0, 0x1"), ("return", "v0")], None),
            ([("invoke-static", "Lx;->y()Z"), ("return", "v0")], None),
            ([], None),
        ]
        for insns, shape in cases:
            with self.subTest(insns=insns):
                self.assertEqual(verify.stub_shape(method("m", "()V", 0, *insns)), shape)
        self.assertIsNone(verify.stub_shape(preflight.DexMethod("m", "()V", 0)))

    def test_runtime_stub_shapes(self):
        cases = [
            (("const/4", "v1, 0"), ("return", "v1"), "return-zero"),
            (("const/4", "v1, 0"), ("return-object", "v1"), "return-null"),
            (("return-void", ""), None, "return-void"),
            (("const-string", "v1, \"https://example.invalid\""), ("return-object", "v1"), "return-string"),
            (("sget-object", "v1, Lx;->a:Lx;"), ("return-object", "v1"), "return-field"),
        ]
        for first, second, expected in cases:
            body = [first] + ([second] if second else [])
            with self.subTest(expected=expected):
                meth = method("m", "()V", 0, *runtime_guard("isDiagnosticsBlockingEnabled", *body))
                self.assertEqual(verify.runtime_stub_shape(meth, "isDiagnosticsBlockingEnabled"), expected)
                self.assertIsNone(verify.runtime_stub_shape(meth, "isAccountBypassEnabled"))
        runtime_string = method(
            "m",
            "()Ljava/lang/String;",
            0,
            *runtime_guard(
                "isDiagnosticsBlockingEnabled",
                ("invoke-static", f"{{}}, {verify.RUNTIME_CLASS}->blockedAtlasEndpoint()Ljava/lang/String;"),
                ("move-result-object", "v1"),
                ("return-object", "v1"),
            ),
        )
        self.assertEqual(
            verify.runtime_stub_shape(runtime_string, "isDiagnosticsBlockingEnabled"),
            "return-runtime-string",
        )

    def test_prepare_index_caches_strings_and_runtime_calls(self):
        index = index_of(("Lx;", [method(
            "m",
            "()V",
            0,
            ("const-string", "v0, \"com.osp.app.signin\""),
            ("invoke-static", f"{{}}, {verify.RUNTIME_CLASS}->resolveAccountString(Ljava/lang/String;)Ljava/lang/String;"),
        )]))
        try:
            verify.prepare_index(index)
            self.assertEqual(verify.runtime_call_hits(index, "resolveAccountString"), 1)
            self.assertEqual(verify.const_string_hits(index, "com.osp.app.signin"), 1)
        finally:
            verify._STRING_CACHE.clear()
            verify._CALL_COUNTS.clear()

    def test_find_fingerprint(self):
        fp = preflight.Fingerprint("ExampleFingerprint", "Lx/A;", "run", [], "Z", ["I", "Z"])
        m = method("run", "(IZ)Z", 0)
        self.assertIs(verify.find_fingerprint(index_of(("Lx/A;", [m, method("run", "(I)Z", 0)])), fp), m)
        self.assertIsNone(verify.find_fingerprint(index_of(("Lx/B;", [m])), fp))

    def test_provider_fetch_verdicts(self):
        self.assertEqual(verify.account_provider_fetch(index_of((self.SOURCE, [self.FETCH])), True), (False, f"provider fetch still alive: {self.SOURCE}->invokeSuspend"))
        self.assertEqual(verify.account_provider_fetch(index_of((self.SOURCE, [self.NULL_STUB])), True)[0], True)
        self.assertEqual(verify.account_provider_fetch({}, True)[0], True)  # 6.x: getSamsungAccountId covers it
        self.assertFalse(verify.account_provider_fetch({}, False)[0])

    def test_promotion_display_path_verdicts(self):
        cls = "Lx/promotion/discoverplus/PromotionDiscoverCardViewModel;"
        tag = ("const-string", '"SHEALTH#PromotionDiscoverCardViewModel"')
        live = method("load", "(Lx;Ljava/lang/Object;)Ljava/lang/Object;", preflight.STATIC, tag)
        stub = method(
            "load",
            "(Lx;Ljava/lang/Object;)Ljava/lang/Object;",
            preflight.STATIC,
            *runtime_guard(
                "isPromotionBlockingEnabled",
                ("sget-object", "v1, Lu;->a:Lu;"),
                ("return-object", "v1"),
            ),
            tag,
        )
        self.assertTrue(verify.promotion_display_path({})[0])
        self.assertTrue(verify.promotion_display_path(index_of((cls, [stub])))[0])
        self.assertFalse(verify.promotion_display_path(index_of((cls, [live])))[0])
        self.assertFalse(verify.promotion_display_path(index_of((cls, [stub, live])))[0])
        self.assertFalse(verify.promotion_display_path(index_of((cls, [])))[0])

    def test_settings_general_preflight_anchor(self):
        activity = method("A1", "()V", 0, ("const", f"v5, {preflight.GENERAL_HEADER_ID}"))
        report = preflight.run_heuristics(index_of((verify.SETTINGS_ACTIVITY, [activity])), [])
        anchor = heuristic(report, "settings_general_section")
        self.assertEqual(anchor["status"], "OK")
        self.assertEqual(anchor["hits"], 1)

    def test_settings_row_must_use_the_local_general_section_list_once(self):
        header = [
            ("const", f"v5, {preflight.GENERAL_HEADER_ID}"),
            ("invoke-direct", "v3, v5, Luqd;-><init>(I)V"),
            ("invoke-virtual", "v1, v3, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z"),
        ]
        create = [
            ("invoke-static", f"v7, {verify.SETTINGS_CLASS}->createItem(Landroid/app/Activity;)Ljava/lang/Object;"),
            ("move-result-object", "v8"),
            ("check-cast", "v8, Lbnx;"),
            ("invoke-virtual", "v1, v8, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z"),
        ]
        stock = [
            ("new-instance", "v3, Lefd;"),
            ("invoke-virtual", "v0, v1, Lpyg;->A(Ljava/util/ArrayList;)V"),
            ("iget-object", f"v7, v7, {verify.SETTINGS_ACTIVITY}->b Ljava/util/ArrayList;"),
            ("iget-object", "v0, v0, Lpyg;->b Ljava/lang/Object;"),
            ("invoke-virtual", "v7, v0, Ljava/util/ArrayList;->addAll(Ljava/util/Collection;)Z"),
            ("return-void", ""),
        ]
        valid = method("A1", "()V", 0, *header, *create, *stock)
        self.assertTrue(verify.settings_row_hook(index_of((verify.SETTINGS_ACTIVITY, [valid])))[0])

        old_global = [
            ("invoke-static", f"v7, {verify.SETTINGS_CLASS}->createItem(Landroid/app/Activity;)Ljava/lang/Object;"),
            ("move-result-object", "v8"),
            ("check-cast", "v8, Lbnx;"),
            ("new-instance", "v9, Ljnx;"),
            ("invoke-direct", "v9, v8, Ljnx;-><init>(Lbnx;)V"),
            ("iget-object", f"v10, v7, {verify.SETTINGS_ACTIVITY}->b Ljava/util/ArrayList;"),
            ("invoke-virtual", "v10, v9, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z"),
        ]
        wrong_list = create[:-1] + [("invoke-virtual", "v2, v8, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z")]
        after_stock_item = header + [stock[0], ("invoke-virtual", "v1, v3, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z")] + create + stock
        cases = {
            "old global insertion": method("A1", "()V", 0, *old_global, *header, *stock),
            "duplicate insertion": method("A1", "()V", 0, *header, *create, *create, *stock),
            "wrong section register": method("A1", "()V", 0, *header, *wrong_list, *stock),
            "not at section top": method("A1", "()V", 0, *after_stock_item),
        }
        for name, candidate in cases.items():
            with self.subTest(name=name):
                ok, detail = verify.settings_row_hook(index_of((verify.SETTINGS_ACTIVITY, [candidate])))
                self.assertFalse(ok)
                self.assertIn("General", detail)

    def test_settings_screen_requires_native_row_and_edge_to_edge_insets(self):
        insns = [
            ("invoke-virtual", "v0, v1, Landroid/app/Dialog;->setContentView(Landroid/view/View;)V"),
            ("invoke-virtual", "v0, v1, v2, v3, Landroid/view/LayoutInflater;->inflate(ILandroid/view/ViewGroup;Z)Landroid/view/View;"),
            ("invoke-virtual", "v0, v1, v2, v3, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I"),
            ("invoke-virtual", "v0, v1, Landroid/view/View;->findViewById(I)Landroid/view/View;"),
            ("new-instance", "v0, Landroid/widget/ScrollView;"),
            ("invoke-direct", "v0, v2, Landroid/widget/ScrollView;-><init>(Landroid/content/Context;)V"),
            ("new-instance", "v1, Landroid/widget/Switch;"),
            ("invoke-direct", "v1, v2, Landroid/widget/Switch;-><init>(Landroid/content/Context;)V"),
            ("invoke-virtual", "v1, v2, Landroid/widget/CompoundButton;->setChecked(Z)V"),
            ("invoke-virtual", "v1, v2, Landroid/widget/CompoundButton;->setOnCheckedChangeListener(Landroid/widget/CompoundButton$OnCheckedChangeListener;)V"),
            ("invoke-virtual", "v0, v1, v2, Landroid/view/Window;->setLayout(II)V"),
            ("const", "v2, 201326594"),
            ("invoke-virtual", "v1, v2, Landroid/view/Window;->clearFlags(I)V"),
            ("const", "v2, -2147483136"),
            ("invoke-virtual", "v1, v2, Landroid/view/Window;->addFlags(I)V"),
            ("invoke-virtual", "v0, v1, Landroid/view/View;->setOnApplyWindowInsetsListener(Landroid/view/View$OnApplyWindowInsetsListener;)V"),
            ("invoke-static", "v0, Landroid/view/WindowInsets$Type;->systemBars()I"),
            ("invoke-virtual", "v0, v1, Landroid/view/WindowInsets;->getInsets(I)Landroid/graphics/Insets;"),
            ("invoke-virtual", "v0, Landroid/view/WindowInsets;->getSystemWindowInsetBottom()I"),
            ("invoke-virtual", "v0, v1, Landroid/view/Window;->setStatusBarColor(I)V"),
            ("invoke-virtual", "v0, v1, Landroid/view/Window;->setNavigationBarColor(I)V"),
            ("invoke-virtual", "v0, v1, Landroid/graphics/drawable/GradientDrawable;->setCornerRadius(F)V"),
        ]
        api_class = verify.SETTINGS_CLASS[:-1] + "$$ExternalSyntheticApiModelOutline2;"
        api = method(
            "m",
            "(Landroid/view/Window;Z)V",
            0,
            ("invoke-virtual", "v0, v1, Landroid/view/Window;->setDecorFitsSystemWindows(Z)V"),
        )
        index = index_of(
            (verify.SETTINGS_CLASS, [method("show", "()V", 0, *insns)]),
            (api_class, [api]),
        )
        self.assertTrue(verify.settings_screen(index)[0])
        for needle, expected in (
            ("getInsets", "Modern window insets"),
            ("getSystemWindowInsetBottom", "Bottom window inset"),
            ("getIdentifier", "Native resource lookup"),
            ("-2147483136", "Layout behind system bars"),
            ("201326594", "Dim behind cleared"),
        ):
            with self.subTest(needle=needle):
                broken_insns = [ins for ins in insns if needle not in ins[1]]
                broken = index_of(
                    (verify.SETTINGS_CLASS, [method("show", "()V", 0, *broken_insns)]),
                    (api_class, [api]),
                )
                ok, detail = verify.settings_screen(broken)
                self.assertFalse(ok)
                self.assertIn(expected, detail)
        without_api = index_of((verify.SETTINGS_CLASS, [method("show", "()V", 0, *insns)]))
        ok, detail = verify.settings_screen(without_api)
        self.assertFalse(ok)
        self.assertIn("Edge-to-edge window", detail)

    def test_const_string_hits_count_methods_not_occurrences(self):
        index = index_of(("Lx;", [
            method("a", "()V", 0, ("const-string", '"com.osp.app.signin"'), ("const-string/jumbo", '"com.osp.app.signin:x"')),
            method("b", "()V", 0, ("const-string", '"com.notsamsung.dummy"')),
        ]))
        self.assertEqual(verify.const_string_hits(index, "com.osp.app.signin"), 1)
        self.assertEqual(verify.const_string_hits(index, "com.notsamsung.dummy"), 1)
        self.assertEqual(verify.const_string_hits(index, "absent"), 0)

    def test_string_value_unquotes_androguard_and_fake_renderings(self):
        real = SimpleNamespace(get_name=lambda: "const-string", get_output=lambda: 'v2, "https://dc.di.atlas.samsung.com"')
        fake = SimpleNamespace(get_name=lambda: "const-string", get_output=lambda: '"x"')
        self.assertEqual(verify.string_value(real), "https://dc.di.atlas.samsung.com")
        self.assertEqual(verify.string_value(fake), "x")


class PromotionSurfaceChecks(unittest.TestCase):
    def test_discover_view_refresh_is_explicitly_hidden(self):
        guarded = method(
            "r",
            "(Landroid/view/View;Ljava/lang/Object;)V",
            preflight.STATIC,
            *runtime_guard("hidePromotionView", ("return-void", "")),
        )
        live = method("r", "(Landroid/view/View;Ljava/lang/Object;)V", preflight.STATIC, ("return-void", ""))
        self.assertTrue(verify.promotion_surface_hooks(index_of((verify.DISCOVER_VIEW, [guarded])))[0])
        ok, detail = verify.promotion_surface_hooks(index_of((verify.DISCOVER_VIEW, [live])))
        self.assertFalse(ok)
        self.assertIn("Discover+ view refresh", detail)

    def test_activity_finish_guard_preserves_super_call(self):
        guarded = method(
            "onCreate",
            "(Landroid/os/Bundle;)V",
            0,
            ("invoke-super", "v0, v1, Lx/Base;->onCreate(Landroid/os/Bundle;)V"),
            *runtime_guard(
                "isPromotionBlockingEnabled",
                ("invoke-virtual", "v1, Landroid/app/Activity;->finish()V"),
                ("return-void", ""),
            ),
        )
        self.assertTrue(verify.activity_finish_guard(guarded))
        self.assertFalse(verify.activity_finish_guard(method("onCreate", "(Landroid/os/Bundle;)V", 0, ("return-void", ""))))

    def test_promotion_menu_replaces_stock_visibility_and_updates_after_super(self):
        gateway = ("invoke-static", f"v0, v2, {verify.RUNTIME_CLASS}->setMenuItemVisibility(Landroid/view/MenuItem; Z)V")
        prepare = method(
            "onPrepareOptionsMenu",
            "(Landroid/view/Menu;)V",
            0,
            gateway,
            ("invoke-super", "v8, v9, Landroidx/fragment/app/Fragment;->onPrepareOptionsMenu(Landroid/view/Menu;)V"),
            ("const", f"v0, {verify.PROMOTION_MENU_ID}"),
            ("invoke-interface", "v9, v0, Landroid/view/Menu;->findItem(I)Landroid/view/MenuItem;"),
            ("move-result-object", "v0"),
            ("invoke-static", f"v0, {verify.RUNTIME_CLASS}->updatePromotionMenuItem(Landroid/view/MenuItem;)V"),
            ("return-void", ""),
        )
        inflate = method(
            "C0",
            "(Landroid/view/Menu; Landroid/view/MenuInflater;)V",
            0,
            ("const-string", '"inflateCommonDashboardMenu()"'),
            gateway,
            ("return-void", ""),
        )
        index = index_of((verify.DASHBOARD_FRAGMENT, [prepare, inflate]))
        self.assertTrue(verify.promotion_menu_hooks(index)[0])
        stock = method(
            "onPrepareOptionsMenu",
            "(Landroid/view/Menu;)V",
            0,
            ("invoke-interface", "v0, v2, Landroid/view/MenuItem;->setVisible(Z)Landroid/view/MenuItem;"),
            ("return-void", ""),
        )
        self.assertFalse(verify.promotion_menu_hooks(index_of((verify.DASHBOARD_FRAGMENT, [stock, inflate])))[0])


class DiagnosticsChecks(unittest.TestCase):
    HOST = "https://dls.di.atlas.samsung.com/v3/sdk/stream"
    TAG = "[DLS SEND] Send :"

    def atlas_index(self, guarded):
        api_body = runtime_guard(
            "isDiagnosticsBlockingEnabled",
            ("invoke-static", f"{{}}, {verify.RUNTIME_CLASS}->blockedAtlasEndpoint()Ljava/lang/String;"),
            ("move-result-object", "v1"),
            ("return-object", "v1"),
        ) if guarded else []
        sender_body = runtime_guard("isDiagnosticsBlockingEnabled", ("return-void", "")) if guarded else []
        return index_of(
            (verify.ATLAS_API, [method("b", "()Ljava/lang/String;", 0, *api_body)]),
            ("Lfdw;", [method(
                "d",
                "()V",
                0,
                *sender_body,
                ("const-string", f'"{self.HOST}"'),
                ("const-string", f'"{self.TAG}"'),
            )]),
        )

    def test_atlas_runtime_guard_verdicts(self):
        self.assertTrue(verify.atlas_runtime_blocked(self.atlas_index(True))[0])
        self.assertFalse(verify.atlas_runtime_blocked(self.atlas_index(False))[0])
        ok, detail = verify.atlas_runtime_blocked({})
        self.assertTrue(ok)
        self.assertIn("absent", detail)

    def test_diagmon_writer_verdicts(self):
        authority = ("const-string", f'"{verify.DIAGMON_AUTHORITY}"')
        stubbed = index_of(("Lx/Log;", [method(
            "report",
            "()V",
            0,
            *runtime_guard("isDiagnosticsBlockingEnabled", ("return-void", "")),
            authority,
        )]))
        live = index_of(("Lx/Log;", [method("report", "()V", 0, authority, ("return-void", ""))]))
        self.assertTrue(verify.diagmon_writers_stubbed(stubbed)[0])
        self.assertFalse(verify.diagmon_writers_stubbed(live)[0])
        self.assertTrue(verify.diagmon_writers_stubbed(index_of(("Lx/Log;", [
            method("query", "()Ljava/lang/String;", 0, authority),
            method("<init>", "()V", 0, authority, ("return-void", "")),
        ])))[0])
        ok, detail = verify.diagmon_writers_stubbed({})
        self.assertTrue(ok)
        self.assertIn("absent", detail)


class PrivacyTelemetryChecks(unittest.TestCase):
    TAG = ("const-string", f'"{verify.UEP_TAG}"')

    def health_index(self, guarded=True):
        key = "isHealthAnalyticsBlockingEnabled"
        post_body = runtime_guard(key, ("return-void", "")) if guarded else []
        queue_body = runtime_guard(key, ("const/4", "v0, 0"), ("return", "v0")) if guarded else []
        url_body = runtime_guard(
            key,
            ("const-string", "v1, \"https://analytics-api.samsunghealthanalytics.com.invalid\""),
            ("return-object", "v1"),
        ) if guarded else []
        worker_body = runtime_guard(key, ("const/4", "v0, 0"), ("return", "v0")) if guarded else []
        return index_of(
            ("Lr080;", [
                method("a", "(IILandroid/os/Bundle;)V", preflight.STATIC, *post_body, self.TAG),
                method("e", "(Lorg/json/JSONObject;)I", preflight.STATIC, *queue_body, self.TAG),
                method("b", "()Ljava/lang/String;", preflight.STATIC, *url_body, self.TAG,
                       ("const-string", '"https://analytics-api.samsunghealthanalytics.com"')),
            ]),
            (verify.SYNC_TELEMETRY_WORKER, [method("checkConsent", "()Z", 0, *worker_body)]),
        )

    def test_health_analytics_guards(self):
        ok, detail = verify.health_analytics_blocked(self.health_index())
        self.assertTrue(ok, detail)
        self.assertFalse(verify.health_analytics_blocked(self.health_index(False))[0])

    def test_insight_analytics_guards(self):
        key = "isHealthAnalyticsBlockingEnabled"
        url = method(
            "a",
            "()Ljava/lang/String;",
            0,
            *runtime_guard(key, ("const-string", "v1, \"https://insight.samsunghealth.com.invalid/v3/\""),
                           ("return-object", "v1")),
            ("const-string", "v0, \"https://insight.samsunghealth.com/v3/\""),
        )
        writer = method("b", "(Lioj;)V", 0, *runtime_guard(key, ("return-void", "")))
        index = index_of((verify.INSIGHT_URL_PROVIDER, [url]), (verify.INSIGHT_LOG_MANAGER, [writer]))
        self.assertTrue(verify.insight_analytics_blocked(index)[0])
        live_url = method("a", "()Ljava/lang/String;", 0,
                          ("const-string", "v0, \"https://insight.samsunghealth.com/v3/\""))
        live_writer = method("b", "(Lioj;)V", 0, ("return-void", ""))
        live = index_of((verify.INSIGHT_URL_PROVIDER, [live_url]), (verify.INSIGHT_LOG_MANAGER, [live_writer]))
        self.assertFalse(verify.insight_analytics_blocked(live)[0])

    def test_ai_health_data_guards_every_session_call(self):
        key = "isAiHealthDataBlockingEnabled"
        guarded = method(
            "M",
            "(Ljkx;Ldq5;)Ljava/lang/Object;",
            0,
            ("const-string", "v0, \"app/chat/sessions\""),
            *runtime_guard(
                key,
                ("new-instance", "v0, Ljava/io/IOException;"),
                ("invoke-direct", "v0, Ljava/io/IOException;-><init>(Ljava/lang/String;)V"),
                ("throw", "v0"),
            ),
            ("invoke-interface", "v0, Lvjx;->b(Ljava/lang/String;Lx;Lx;)Ljava/lang/Object;"),
        )
        index = index_of((verify.AI_SESSION_REPOSITORY, [guarded]))
        self.assertTrue(verify.ai_health_data_blocked(index)[0])
        live = method(
            "M",
            "(Ljkx;Ldq5;)Ljava/lang/Object;",
            0,
            ("const-string", "v0, \"app/chat/sessions\""),
            ("invoke-interface", "v0, Lvjx;->b(Ljava/lang/String;Lx;Lx;)Ljava/lang/Object;"),
        )
        self.assertFalse(verify.ai_health_data_blocked(index_of((verify.AI_SESSION_REPOSITORY, [live])))[0])

    def test_network_log_guard(self):
        key = "isNetworkLogBlockingEnabled"
        guarded = method(
            "intercept",
            "(Lw3i;)Lunv;",
            0,
            *runtime_guard(
                key,
                ("check-cast", "p1, Ltxu;"),
                ("iget-object", "v0, p1, Ltxu;->e:Lzfv;"),
                ("invoke-virtual", "p1, v0, Ltxu;->b(Lzfv;)Lunv;"),
                ("move-result-object", "v0"),
                ("return-object", "v0"),
            ),
        )
        self.assertTrue(verify.network_logs_blocked(index_of((verify.HTTP_LOGGING_INTERCEPTOR, [guarded])))[0])
        live = method("intercept", "(Lw3i;)Lunv;", 0,
                      ("invoke-virtual", "p1, v0, Ltxu;->b(Lzfv;)Lunv;"))
        self.assertFalse(verify.network_logs_blocked(index_of((verify.HTTP_LOGGING_INTERCEPTOR, [live])))[0])

    def test_precise_location_guard(self):
        cls = sorted(verify.PRECISE_LOCATION_FETCHERS)[0]
        key = "isPreciseLocationBlockingEnabled"
        guarded = method("fetchCurrentCondition", "(DDLwya0;)V", 0,
                         *runtime_guard(key, ("return-void", "")))
        self.assertTrue(verify.precise_location_blocked(index_of((cls, [guarded])))[0])
        live = method("fetchCurrentCondition", "(DDLwya0;)V", 0, ("return-void", ""))
        self.assertFalse(verify.precise_location_blocked(index_of((cls, [live])))[0])

    def test_firebase_guards(self):
        key = "isFirebaseAnalyticsBlockingEnabled"
        methods = [
            method("logToScion", "(Ljava/lang/String;Landroid/os/Bundle;)V", preflight.STATIC,
                   *runtime_guard(key, ("return-void", ""))),
            method("logToFirelog", "(Lx;Lx;Lx;)V", preflight.STATIC,
                   *runtime_guard(key, ("return-void", ""))),
            method("deliveryMetricsExportToBigQueryEnabled", "()Z", preflight.STATIC,
                   *runtime_guard(key, ("const/4", "v0, 0"), ("return", "v0"))),
        ]
        self.assertTrue(verify.firebase_analytics_blocked(index_of((verify.FIREBASE_ANALYTICS, methods)))[0])
        self.assertFalse(verify.firebase_analytics_blocked(index_of((verify.FIREBASE_ANALYTICS, methods[:2])))[0])

    def test_firebase_data_collection_guards(self):
        key = "isFirebaseAnalyticsBlockingEnabled"
        methods = [
            method(name, "()Z", 0, *runtime_guard(key, ("const/4", "v0, 0"), ("return", "v0")))
            for name in ("readAutoDataCollectionEnabled", "readManifestDataCollectionEnabled", "isEnabled")
        ]
        index = index_of((verify.FIREBASE_DATA_COLLECTION, methods))
        ok, detail = verify.firebase_analytics_blocked(index)
        self.assertTrue(ok, detail)
        self.assertIn("3 Firebase", detail)
        live = [method(m.name, m.descriptor, 0, ("const/4", "v0, 0"), ("return", "v0")) for m in methods]
        self.assertFalse(verify.firebase_analytics_blocked(
            index_of((verify.FIREBASE_DATA_COLLECTION, live))
        )[0])

    def test_open_telemetry_noop_singleton_guard(self):
        guarded = method(
            "a",
            "()Lsyo;",
            0,
            *runtime_guard(
                "isOpenTelemetryBlockingEnabled",
                ("sget-object", "v1, Lxs7;->a:Lxs7;"),
                ("return-object", "v1"),
            ),
        )
        self.assertTrue(verify.open_telemetry_blocked(index_of((verify.BWELL_TELEMETRY, [guarded])))[0])
        live = method("a", "()Lsyo;", 0, ("sget-object", "v1, Lxs7;->a:Lxs7;"), ("return-object", "v1"))
        self.assertFalse(verify.open_telemetry_blocked(index_of((verify.BWELL_TELEMETRY, [live])))[0])


class HealthSharingChecks(unittest.TestCase):
    MAKER = method("h", "()Z", preflight.STATIC,
                   ("sget-object", "v0, Landroid/os/Build;->MANUFACTURER:Ljava/lang/String;"),
                   ("const-string", '"samsung"'))
    LOG = ("const-string", f'"{verify.SHARE_LOG}"')
    CALL = ("invoke-static", "Lal30;->h()Z")

    def test_maker_check_shape(self):
        self.assertEqual(verify.maker_check_methods(index_of(("Lal30;", [self.MAKER]))), {("Lal30;", "h")})
        # Non-static or exact-string mismatches do not qualify.
        self.assertEqual(verify.maker_check_methods(index_of(("Lal30;", [
            method("h", "()Z", 0, ("sget-object", "v0, Landroid/os/Build;->MANUFACTURER:Ljava/lang/String;"), ("const-string", '"samsung"')),
        ]))), set())
        self.assertEqual(verify.maker_check_methods(index_of(("Lal30;", [
            method("h", "()Z", preflight.STATIC, ("sget-object", "v0, Landroid/os/Build;->MANUFACTURER:Ljava/lang/String;"), ("const-string", '"samsungx"')),
        ]))), set())

    def test_forced_verdicts(self):
        def guarded(register="v0", literal="0x1"):
            return index_of(
                ("Lal30;", [self.MAKER]),
                ("Lpxg;", [method(
                    "run",
                    "()V",
                    0,
                    self.LOG,
                    self.CALL,
                    ("move-result", register),
                    ("invoke-static", f"{{}}, {verify.RUNTIME_CLASS}->isHealthSharingEnabled()Z"),
                    ("move-result", "v1"),
                    ("if-eqz", "v1, +0000h"),
                    ("const/16", f"{register}, {literal}"),
                    ("nop", ""),
                )]),
            )

        live = index_of(("Lal30;", [self.MAKER]), ("Lpxg;", [method("run", "()V", 0, self.LOG, self.CALL, ("move-result", "v0"))]))
        old_forced = index_of(("Lal30;", [self.MAKER]), ("Lpxg;", [method("run", "()V", 0, self.LOG, self.CALL, ("const/16", "v0, 0x1"))]))
        self.assertFalse(verify.health_sharing_forced(live)[0])
        self.assertFalse(verify.health_sharing_forced(old_forced)[0])
        ok, detail = verify.health_sharing_forced(guarded())
        self.assertTrue(ok, detail)
        self.assertIn("1 maker results conditionally read Samsung", detail)
        self.assertTrue(verify.health_sharing_forced(guarded("v10", "1"))[0])
        self.assertFalse(verify.health_sharing_forced(guarded(literal="0"))[0])
        self.assertFalse(verify.health_sharing_forced(index_of(("Lal30;", [self.MAKER]), ("Lpxg;", [method("run", "()V", 0, self.LOG)])))[0])
        ok, detail = verify.health_sharing_forced({})
        self.assertTrue(ok)
        self.assertIn("patch no-ops", detail)


class SignInReturnChecks(unittest.TestCase):
    RECEIVER, SCREEN = verify.RESPONSE_ACTIVITY, verify.SIGNIN_ACTIVITY
    ACCESSOR = "Lp54;->getBoundReceiver()Ljava/lang/Object;"
    # The stock redirect receiver: read the callback, call it with the URI, finish.
    STOCK = [
        ("sget-object", "v0, Lr0x;->i Ll5c;"),
        ("if-eqz", "v0, +0009h"),
        ("iget-object", "v0, v0, Ll5c;->a Ljava/lang/Object;"),
        ("check-cast", "v0, Lb6d;"),
        ("invoke-interface", f"v0, v3, {verify.FUNCTION1_INVOKE}"),
        ("invoke-virtual", "v2, Landroid/app/Activity;->finish()V"),
        ("return-void", ""),
    ]
    # The patch's block, as androguard renders it: ints stay in v1, references in v0/v3.
    BLOCK = [
        ("invoke-static", f"{{}}, {verify.RUNTIME_CLASS}->isSignInReturnEnabled()Z"),
        ("move-result", "v1"),
        ("if-eqz", "v1, +0000h"),
        ("instance-of", "v1, v0, Lp54;"),
        ("if-eqz", "v1, +0019h"),
        ("invoke-virtual", f"v0, {ACCESSOR}"),
        ("move-result-object", "v0"),
        ("instance-of", f"v1, v0, {SCREEN}"),
        ("if-eqz", "v1, +0011h"),
        ("new-instance", "v3, Landroid/content/Intent;"),
        ("const-class", f"v0, {SCREEN}"),
        ("invoke-direct", f"v3, v2, v0, Landroid/content/Intent;-><init>(Landroid/content/Context; Ljava/lang/Class;)V"),
        ("const/high16", "v1, 1677721600"),  # androguard renders the literal in decimal
        ("invoke-virtual", "v3, v1, Landroid/content/Intent;->addFlags(I)Landroid/content/Intent;"),
        ("invoke-virtual", "v2, v3, Landroid/app/Activity;->startActivity(Landroid/content/Intent;)V"),
        ("invoke-virtual", "v2, Landroid/app/Activity;->finish()V"),  # the block's own finish
        ("return-void", ""),
        ("nop", ""),
    ]
    STOCK_TAIL = [("invoke-virtual", "v2, Landroid/app/Activity;->finish()V"), ("return-void", "")]

    def receiver(self, *insns):
        return index_of((self.RECEIVER, [method("onCreate", "(Landroid/os/Bundle;)V", 4, *insns)]))

    def patched(self, overrides=None):
        """The patched receiver: stock dispatch, the block, then the stock finish()."""
        overrides = overrides or {}
        block = [overrides.get(k, insn) for k, insn in enumerate(self.BLOCK)]
        return self.STOCK[:5] + block + self.STOCK[5:]

    def handoff(self, *classes):
        """A fake web sign-in hand-off: receiver, registering screen, function, accessor."""
        return index_of(
            (self.RECEIVER, [method("onCreate", "(Landroid/os/Bundle;)V", 4, *self.STOCK)]),
            # finish() clears the callback slot and precedes onCreate in the class.
            (self.SCREEN, [
                method("finish", "()V", 0x11, ("const/4", "v0, 0x0"), ("sput-object", "v0, Lr0x;->i Ll5c;")),
                method("onCreate", "(Landroid/os/Bundle;)V", 0x10, *self.SCREEN_INSNS),
            ]),
            ("Lx2;", [method("invoke", "(Ljava/lang/Object;)Ljava/lang/Object;", 0x11,
                             ("iget-object", "v0, v0, Lp54;->receiver Ljava/lang/Object;"),
                             ("check-cast", f"v0, {self.SCREEN}"))]),
            *classes,
        )

    SCREEN_INSNS = [
        ("new-instance", "v0, Lx2;"),
        ("invoke-direct/range", "v0 ... v7, Lx2;-><init>(I Ljava/lang/Object; Ljava/lang/Class; Ljava/lang/String; Ljava/lang/String; I I)V"),
        ("new-instance", "v1, Ll5c;"),
        ("invoke-direct", "v1, v0, Ll5c;-><init>(Lkotlin/jvm/functions/Function1;)V"),
        ("sput-object", "v1, Lr0x;->i Ll5c;"),
    ]
    ACCESSOR_BODY = [("iget-object", "v0, v0, Lp54;->receiver Ljava/lang/Object;"), ("return-object", "v0")]

    def test_refront_verdicts(self):
        ok, detail = verify.signin_return_refront(self.receiver(*self.patched()))
        self.assertTrue(ok, detail)
        self.assertIn("re-front block in place", detail)
        self.assertIn("getBoundReceiver", detail)
        # Stock: the receiver only finishes after the callback.
        self.assertFalse(verify.signin_return_refront(self.receiver(*self.STOCK))[0])
        # No hand-off at all: the patch no-ops and so does the check.
        self.assertTrue(verify.signin_return_refront(self.receiver())[0])
        self.assertTrue(verify.signin_return_refront({})[0])
        # CLEAR_TOP without SINGLE_TOP would recreate the sign-in screen.
        self.assertTrue(verify.signin_return_refront(self.receiver(*self.patched({12: ("const/high16", "v1, 0x64000000")})))[0])
        alone = self.receiver(*self.patched({12: ("const/high16", "v1, 268435456")}))
        self.assertIn("CLEAR_TOP | SINGLE_TOP", verify.signin_return_refront(alone)[1])
        # Every register keeps its role: an int in the reference register is not the patch's block.
        mixed = self.receiver(*self.patched({3: ("instance-of", "v3, v0, Lp54;")}))
        self.assertIn("do not keep their roles", verify.signin_return_refront(mixed)[1])
        # A block that no longer type-checks the bound screen differs from the patch's.
        unchecked = self.receiver(*self.patched({7: ("nop", "")}))
        self.assertIn("differs at instruction 7", verify.signin_return_refront(unchecked)[1])
        # The stock finish must still follow the block.
        truncated = self.receiver(*self.STOCK[:5], *self.BLOCK)
        self.assertFalse(verify.signin_return_refront(truncated)[0])

    def test_handoff_anchors_mirror_the_patch(self):
        def accessor(*body, flags=preflight.PUBLIC, name="getBoundReceiver"):
            return ("Lp54;", [method(name, "()Ljava/lang/Object;", flags, *body)])

        good = accessor(*self.ACCESSOR_BODY)
        index = self.handoff(good)
        self.assertEqual(preflight.signin_return_anchors(index), "Lx2; via Lp54;->getBoundReceiver()")
        h = heuristic(preflight.run_heuristics(index, []), "signin_return_handoff")
        self.assertEqual((h["status"], h["hits"]), ("OK", 1))

        def drift(index):
            with self.assertRaises(preflight.SigninReturnDrift) as caught:
                preflight.signin_return_anchors(index)
            return str(caught.exception)

        # The captured screen is protected: only a public instance accessor will do.
        self.assertIn("no public accessor", drift(self.handoff()))
        self.assertIn("no public accessor", drift(self.handoff(accessor(*self.ACCESSOR_BODY, flags=preflight.PUBLIC | preflight.STATIC))))
        self.assertIn("no public accessor", drift(self.handoff(accessor(
            ("iget-object", "v0, v0, Lp54;->owner Ljava/lang/Class;"), ("return-object", "v0")))))
        # Nothing registering the callback in the sign-in screen.
        self.assertIn("nothing in AuthenticatorActivity registers", drift(index_of(
            (self.RECEIVER, [method("onCreate", "(Landroid/os/Bundle;)V", 4, *self.STOCK)]),
            (self.SCREEN, [method("onCreate", "(Landroid/os/Bundle;)V", 0x10, ("return-void", ""))]),
            good,
        )))
        missing = heuristic(preflight.run_heuristics({}, []), "signin_return_handoff")
        self.assertEqual((missing["status"], missing["hits"]), ("INFO", 0))
        self.assertTrue(missing["classes"][0].startswith("drift: "))


def osm_call(name, descriptor, regs):
    return ("invoke-static", f"{regs}, {verify.OSM_RUNTIME_CLASS}->{name}{descriptor}")


def osm_fake_index():
    runtime_names = {
        "beginMapView", "wrapMapView", "wrapDirectMapView", "bindGoogleMap", "resolveMapType",
        "addPolyline", "addMarker", "addCircle", "clearMap", "shouldSkipSnapshot", "destroyMapView",
        "registerDirectLifecycle", "setGoogleMapType",
    }
    runtime = [method(name, "()V") for name in sorted(runtime_names)]
    strings = [
        "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        "https://unpkg.com/leaflet@1.9.4/dist/leaflet.js",
        "© OpenStreetMap contributors",
        "shealthClear",
    ]
    runtime.append(method("strings", "()V", 0, *[("const-string", f'v0, "{value}"') for value in strings]))
    fragment_create = method(
        "onCreateView",
        "(Landroid/view/LayoutInflater; Landroid/view/ViewGroup; Landroid/os/Bundle;)Landroid/view/View;",
        0,
        osm_call("beginMapView", "(Ljava/lang/Object;)V", "v0"),
        osm_call("wrapMapView", "(Landroid/view/View;)Landroid/view/View;", "v0"),
        ("move-result-object", "v0"),
        ("return-object", "v0"),
    )
    fragment_destroy = method(
        "onDestroyView", "()V", 0, osm_call("destroyMapView", "(Ljava/lang/Object;)V", "v1")
    )
    google = []
    for name, descriptor in (
        ("addPolyline", "(Lcom/google/android/gms/maps/model/PolylineOptions;)Lcom/google/android/gms/maps/model/Polyline;"),
        ("addMarker", "(Lcom/google/android/gms/maps/model/MarkerOptions;)Lcom/google/android/gms/maps/model/Marker;"),
        ("addCircle", "(Lcom/google/android/gms/maps/model/CircleOptions;)Lcom/google/android/gms/maps/model/Circle;"),
    ):
        google.append(method(name, descriptor, 0, osm_call(name, "(Ljava/lang/Object; Ljava/lang/Object;)V", "v1, v2")))
    google.append(method("clear", "()V", 0, osm_call("clearMap", "(Ljava/lang/Object;)V", "v1")))
    google.append(method(
        "setMapType", "(I)V", 0,
        osm_call("resolveMapType", "(Ljava/lang/Object; I)I", "v0, v1"),
        ("move-result", "v1"),
        ("return-void", ""),
    ))
    for descriptor in (f"({verify.SNAPSHOT_CALLBACK})V", f"({verify.SNAPSHOT_CALLBACK} Landroid/graphics/Bitmap;)V"):
        google.append(method(
            "snapshot", descriptor, 0,
            osm_call("shouldSkipSnapshot", "(Ljava/lang/Object; Ljava/lang/Object;)Z", "v1, v2"),
            ("move-result", "v0"),
            ("if-eqz", "v0, +0000h"),
            ("return-void", ""),
            ("nop", ""),
        ))
    direct = method(
        "onCreate", "(Landroid/os/Bundle;)V", 0,
        osm_call("wrapDirectMapView", "(Ljava/lang/Object;)Landroid/view/View;", "v2"),
        ("move-result-object", "v0"),
        ("return-void", ""),
    )
    callback = method(
        "onMapReady", f"({verify.GOOGLE_MAP})V", 0,
        osm_call("bindGoogleMap", "(Ljava/lang/Object; Ljava/lang/Object;)V", "v0, v1"),
    )
    attach = verify.OSM_RUNTIME_CLASS[:-1] + "$1;"
    return index_of(
        (verify.OSM_RUNTIME_CLASS, runtime),
        (verify.SUPPORT_MAP_FRAGMENT, [fragment_create, fragment_destroy]),
        (verify.GOOGLE_MAP, google),
        (verify.MAP_VIEW, [direct]),
        ("Lx/Callback;", [callback]),
        (attach, [method("onViewAttachedToWindow", "()V"), method("onViewDetachedFromWindow", "()V")]),
    )


def osm_verdict(index):
    verify.prepare_index(index)
    try:
        return verify.open_street_map_installed(index)
    finally:
        verify._STRING_CACHE.clear()
        verify._CALL_COUNTS.clear()


class OpenStreetMapChecks(unittest.TestCase):
    def test_source_contains_network_attribution_fallback_and_switch(self):
        root = SCRIPTS.parent
        runtime = (root / "extensions/shealth/src/main/java/app/bigyank/extension/shealth/OsmMapRuntime.java").read_text(encoding="utf-8")
        for needle in (
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
            "https://unpkg.com/leaflet@1.9.4/dist/leaflet.js",
            "© OpenStreetMap contributors",
            "shealthClear",
            "setGoogleMapType(session, 0)",
            "restoreStockMapType(session)",
            "WebSettings.MIXED_CONTENT_NEVER_ALLOW",
            "onViewDetachedFromWindow",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, runtime)
        self.assertNotIn("setMixedContentMode(0)", runtime)
        preferences = (root / "extensions/shealth/src/main/java/app/bigyank/extension/shealth/MorpheRuntime.java").read_text(encoding="utf-8")
        self.assertIn('KEY_OPEN_STREET_MAP = "open_street_map"', preferences)
        self.assertIn("OsmMapRuntime.applyMode()", preferences)
        settings = (root / "extensions/shealth/src/main/java/app/bigyank/extension/shealth/MorpheSettings.java").read_text(encoding="utf-8")
        self.assertIn("Utiliser OpenStreetMap", settings)
        patch = (root / "patches/src/main/kotlin/app/bigyank/patches/shealth/OpenStreetMapPatch.kt").read_text(encoding="utf-8")
        self.assertIn("default = true", patch)
        self.assertIn("dependsOn(morpheRuntimeSettingsPatch)", patch)
        self.assertIn("beginMapView", patch)
        self.assertIn("wrapMapView(Landroid/view/View;)", patch)

    def test_null_stock_layout_params_have_a_nonnull_fallback(self):
        runtime = (SCRIPTS.parent / "extensions/shealth/src/main/java/app/bigyank/extension/shealth/OsmMapRuntime.java").read_text(encoding="utf-8")
        self.assertNotIn("container.setLayoutParams(stockView.getLayoutParams())", runtime)
        self.assertIn("if (stockParams != null) {", runtime)
        self.assertIn("} else if (parent == null) {", runtime)
        self.assertIn("new ViewGroup.LayoutParams(", runtime)
        self.assertIn("parent.addView(container, index);", runtime)
        self.assertIn("parent.addView(container, index, stockParams);", runtime)

    def test_verifier_accepts_complete_hooks(self):
        ok, detail = osm_verdict(osm_fake_index())
        self.assertTrue(ok, detail)
        self.assertIn("callbacks=1", detail)

    def test_verifier_rejects_stock_and_missing_hooks(self):
        self.assertFalse(osm_verdict(index_of())[0])
        broken = osm_fake_index()
        broken[verify.GOOGLE_MAP] = [m for m in broken[verify.GOOGLE_MAP] if m.name != "clear"]
        ok, detail = osm_verdict(broken)
        self.assertFalse(ok)
        self.assertIn("clear", detail)

    def test_verifier_rejects_aliased_snapshot_registers(self):
        broken = osm_fake_index()
        broken[verify.GOOGLE_MAP] = [
            method(
                m.name, m.descriptor, 0,
                osm_call("shouldSkipSnapshot", "(Ljava/lang/Object; Ljava/lang/Object;)Z", "v1, v1"),
                ("move-result", "v0"),
                ("if-eqz", "v0, +0000h"),
                ("return-void", ""),
                ("nop", ""),
            ) if m.name == "snapshot" else m
            for m in broken[verify.GOOGLE_MAP]
        ]
        ok, detail = osm_verdict(broken)
        self.assertFalse(ok)
        self.assertIn("snapshot", detail)


if __name__ == "__main__":
    unittest.main()
