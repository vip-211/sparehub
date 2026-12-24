import 'package:flutter/foundation.dart';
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
