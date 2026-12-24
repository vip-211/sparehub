#!/usr/bin/env python3
"""Google Play in-app updates for the Android app.
python patch_autoupdate.py [path/to/sparehub]   (safe to re-run)"""
import sys
from pathlib import Path

APP = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve() / "spare_parts_app_new"
files, crlf, problems = {}, {}, []


def edit(rel, marker, old, new):
    """Insert a change unless `marker` shows it is already there."""
    if rel not in files:
        raw = (APP / rel).read_bytes().decode("utf-8")
        crlf[rel] = "\r\n" in raw
        files[rel] = raw.replace("\r\n", "\n")
    if marker in files[rel]:
        return
    if old not in files[rel]:
        problems.append(f"{rel}: {old.strip()[:50]!r}")
        return
    files[rel] = files[rel].replace(old, new, 1)


edit("pubspec.yaml", "in_app_update:", "  package_info_plus:", "  in_app_update: ^5.0.0\n  package_info_plus:")

S = "lib/services/settings_service.dart"
edit(S, "import 'play_update.dart';", "import ", "import 'play_update.dart';\nimport ")
edit(S, "PlayUpdate.run(",
     "{bool force = false}) async {\n    try {\n      final latestVersion",
     """{bool force = false}) async {
    // Runs after the first screen, so waiting for settings here blocks nothing
    await preloadRemoteSettings();
    // Ask Google Play first; the dialog below is only for installs outside Play
    final mustUpdate = getCachedRemoteSetting('FORCE_UPDATE_REQUIRED', 'false') == 'true';
    if (await PlayUpdate.run(mustUpdate: mustUpdate)) return;
    try {
      final latestVersion""")

M = "lib/main.dart"
edit(M, "PlayUpdate.onResume", "void didChangeAppLifecycleState(AppLifecycleState state) async {\n",
     "void didChangeAppLifecycleState(AppLifecycleState state) async {\n    if (state == AppLifecycleState.resumed) PlayUpdate.onResume();\n")
edit(M, "import 'services/play_update.dart';", "import 'services/settings_service.dart';\n",
     "import 'services/settings_service.dart';\nimport 'services/play_update.dart';\n")

NEW = """import 'package:flutter/foundation.dart';
import 'package:in_app_update/in_app_update.dart';

/// Updates the app through Google Play (full-screen, then restarts).
class PlayUpdate {
  static bool _busy = false;
  static bool _asked = false;
  static bool _mustUpdate = false;

  /// Returns false when Play cannot answer (iOS, web, APK installs).
  static Future<bool> run({bool mustUpdate = false}) async {
    if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) return false;
    _mustUpdate = mustUpdate;
    if (_busy) return true;
    _busy = true;
    try {
      final info = await InAppUpdate.checkForUpdate();
      final resume = info.updateAvailability ==
          UpdateAvailability.developerTriggeredUpdateInProgress;
      final fresh = info.updateAvailability == UpdateAvailability.updateAvailable &&
          info.immediateUpdateAllowed;
      // Optional updates are offered once per launch; required ones every time
      if (resume || (fresh && (_mustUpdate || !_asked))) {
        _asked = true;
        await InAppUpdate.performImmediateUpdate();
      }
      return true;
    } catch (e) {
      debugPrint('Play update unavailable: $e');
      return false;
    } finally {
      _busy = false;
    }
  }

  static Future<void> onResume() => run(mustUpdate: _mustUpdate);
}
"""
if problems:
    sys.exit("Nothing was changed. These did not match:\n  " + "\n  ".join(problems))
files["lib/services/play_update.dart"], crlf["lib/services/play_update.dart"] = NEW, False
changed = 0
for rel, text in files.items():
    path = APP / rel
    data = (text.replace("\n", "\r\n") if crlf[rel] else text).encode("utf-8")
    if not path.exists() or path.read_bytes() != data:
        path.write_bytes(data)
        changed += 1
        print("patched", rel)
print(f"Done: {changed} file(s) changed.")