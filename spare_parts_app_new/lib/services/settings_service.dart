import 'play_update.dart';
import 'dart:async';
import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:package_info_plus/package_info_plus.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:url_launcher/url_launcher.dart';
import 'remote_client.dart';
import '../utils/constants.dart';

class SettingsService {
  static final _remote = RemoteClient();
  static final StreamController<String> _settingsChangedController =
      StreamController<String>.broadcast();
  static Stream<String> get onSettingsChanged =>
      _settingsChangedController.stream;

  static bool isOutsideDeliveryHours() {
    final now = DateTime.now();
    final startHour = int.tryParse(getCachedRemoteSetting('DELIVERY_START_HOUR', '10')) ?? 10;
    final endHour = int.tryParse(getCachedRemoteSetting('DELIVERY_END_HOUR', '19')) ?? 19;

    // Delivery hours: e.g. 10 AM to 7 PM (19:00)
    // If endHour < startHour (e.g. night shift), logic would be different, 
    // but assuming typical day hours.
    if (now.hour < startHour || now.hour >= endHour) {
      return true;
    }
    return false;
  }

  static String getDeliveryStartTime() {
    return getCachedRemoteSetting('DELIVERY_START_HOUR', '10') + ':00 AM';
  }

  static Future<void> checkAppUpdate(BuildContext context, {bool force = false}) async {
    // Runs after the first screen, so waiting for settings here blocks nothing
    await preloadRemoteSettings();
    // Ask Google Play first; the dialog below is only for installs outside Play
    final mustUpdate = getCachedRemoteSetting('FORCE_UPDATE_REQUIRED', 'false') == 'true';
    if (await PlayUpdate.run(mustUpdate: mustUpdate)) return;
    try {
      final latestVersion = getCachedRemoteSetting('LATEST_APP_VERSION', '1.0.0');
      final updateUrl = getCachedRemoteSetting('APP_UPDATE_URL', 'https://play.google.com/store/apps/details?id=com.partsmitra.app');
      final isForceUpdate = getCachedRemoteSetting('FORCE_UPDATE_REQUIRED', 'false') == 'true';
      
      final packageInfo = await PackageInfo.fromPlatform();
      final currentVersion = packageInfo.version;

      if (_isVersionNewer(currentVersion, latestVersion)) {
        if (!context.mounted) return;
        
        showDialog(
          context: context,
          barrierDismissible: !isForceUpdate,
          builder: (context) => PopScope(
            canPop: !isForceUpdate,
            child: AlertDialog(
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(20)),
              title: Row(
                children: [
                  Icon(Icons.system_update_alt, color: Theme.of(context).colorScheme.primary),
                  const SizedBox(width: 12),
                  const Text('Update Available'),
                ],
              ),
              content: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'We are back with new update! Please update it now.',
                    style: const TextStyle(fontSize: 15),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    'Latest version: $latestVersion',
                    style: TextStyle(color: Colors.grey.shade600),
                  ),
                  if (isForceUpdate)
                    const Padding(
                      padding: EdgeInsets.only(top: 16),
                      child: Text(
                        'This is a required update.',
                        style: TextStyle(color: Colors.red, fontWeight: FontWeight.bold),
                      ),
                    ),
                ],
              ),
              actions: [
                if (!isForceUpdate)
                  TextButton(
                    onPressed: () => Navigator.pop(context),
                    child: Text(
                      'Later',
                      style: TextStyle(color: Colors.grey.shade600),
                    ),
                  ),
                ElevatedButton(
                  onPressed: () async {
                    final url = Uri.parse(updateUrl);
                    if (await canLaunchUrl(url)) {
                      await launchUrl(url, mode: LaunchMode.externalApplication);
                    }
                  },
                  style: ElevatedButton.styleFrom(
                    backgroundColor: Theme.of(context).colorScheme.primary,
                    foregroundColor: Theme.of(context).colorScheme.onPrimary,
                    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                  ),
                  child: const Text('Update Now'),
                ),
              ],
            ),
          ),
        );
      }
    } catch (e) {
      debugPrint('SettingsService: Error checking app update: $e');
    }
  }

  static bool _isVersionNewer(String current, String latest) {
    try {
      // Remove build numbers (e.g. 1.0.0+1 -> 1.0.0)
      String cleanCurrent = current.split('+')[0];
      String cleanLatest = latest.split('+')[0];

      List<int> currentParts = cleanCurrent.split('.').map(int.parse).toList();
      List<int> latestParts = cleanLatest.split('.').map(int.parse).toList();

      for (int i = 0; i < latestParts.length; i++) {
        int currentPart = i < currentParts.length ? currentParts[i] : 0;
        if (latestParts[i] > currentPart) return true;
        if (latestParts[i] < currentPart) return false;
      }
    } catch (_) {}
    return false;
  }

  static const _voiceTrainingKey = 'voice_training_enabled';
  static const _aiChatbotKey = 'ai_chatbot_enabled';
  static const _websocketKey = 'websocket_enabled';
  static const _forceLocalOtpKey = 'force_local_otp';
  static const _themeModeKey = 'theme_mode'; // system | light | dark
  static const _themeSeedKey = 'theme_seed_color'; // int value
  static const _textScaleKey = 'text_scale'; // double
  static const _animationSpeedKey = 'animation_speed'; // double multiplier
  static const _batteryPromptKey = 'battery_prompt_shown';

  static Future<SharedPreferences> _prefs() async =>
      await SharedPreferences.getInstance();

  static Future<bool> isVoiceTrainingEnabled() async {
    final p = await _prefs();
    return p.getBool(_voiceTrainingKey) ?? true;
  }

  static Future<void> setVoiceTrainingEnabled(bool v) async {
    final p = await _prefs();
    await p.setBool(_voiceTrainingKey, v);
  }

  static Future<bool> isAiChatbotEnabled() async {
    // 1. Check Global Admin Setting first
    if (Constants.useRemote) {
      final remoteValue = getCachedRemoteSetting('AI_CHATBOT_ENABLED', 'true');
      if (remoteValue == 'false') return false;
    }
    
    // 2. Fallback to local user preference
    final p = await _prefs();
    return p.getBool(_aiChatbotKey) ?? true;
  }

  static Future<void> setAiChatbotEnabled(bool v) async {
    final p = await _prefs();
    await p.setBool(_aiChatbotKey, v);
  }

  static Future<bool> isWebSocketEnabled() async {
    final p = await _prefs();
    return p.getBool(_websocketKey) ?? false;
  }

  static Future<void> setWebSocketEnabled(bool v) async {
    final p = await _prefs();
    await p.setBool(_websocketKey, v);
  }

  static Future<bool> isForceLocalOtp() async {
    final p = await _prefs();
    return p.getBool(_forceLocalOtpKey) ?? false;
  }

  static Future<void> setForceLocalOtp(bool v) async {
    final p = await _prefs();
    await p.setBool(_forceLocalOtpKey, v);
  }

  static Future<String> getThemeMode() async {
    final p = await _prefs();
    return p.getString(_themeModeKey) ?? 'system';
  }

  static Future<void> setThemeMode(String mode) async {
    final p = await _prefs();
    await p.setString(_themeModeKey, mode);
  }

  static Future<int?> getThemeSeedColor() async {
    final p = await _prefs();
    return p.getInt(_themeSeedKey);
  }

  static Future<void> setThemeSeedColor(int value) async {
    final p = await _prefs();
    await p.setInt(_themeSeedKey, value);
  }

  static Future<double> getTextScale() async {
    final p = await _prefs();
    return p.getDouble(_textScaleKey) ?? 1.0;
  }

  static Future<void> setTextScale(double v) async {
    final p = await _prefs();
    await p.setDouble(_textScaleKey, v);
  }

  static Future<double> getAnimationSpeed() async {
    final p = await _prefs();
    return p.getDouble(_animationSpeedKey) ?? 1.0;
  }

  static Future<void> setAnimationSpeed(double v) async {
    final p = await _prefs();
    await p.setDouble(_animationSpeedKey, v);
  }

  static Future<bool> isBatteryPromptShown() async {
    final p = await _prefs();
    return p.getBool(_batteryPromptKey) ?? false;
  }

  static Future<void> setBatteryPromptShown(bool v) async {
    final p = await _prefs();
    await p.setBool(_batteryPromptKey, v);
  }

  static Map<String, String> _remoteCache = {};
  static DateTime? _lastCacheTime;
  static const Duration _cacheExpiry = Duration(minutes: 15);

  static Future<void> preloadRemoteSettings({bool force = false}) async {
    if (!force && _lastCacheTime != null && DateTime.now().difference(_lastCacheTime!) < _cacheExpiry) {
      return;
    }
    _remoteCache = await getRemoteSettings();
    _lastCacheTime = DateTime.now();
  }

  static String getCachedRemoteSetting(String key, String defaultValue) {
    return _remoteCache[key] ?? defaultValue;
  }

  static Future<Map<String, String>> getRemoteSettings() async {
    if (!Constants.useRemote) return {};
    try {
      final Map<String, String> res = {};

      final publicList = await _remote.getList('/settings/public');
      _addSettingsToMap(res, publicList);

      if (!await _canReadAdminSettings()) {
        return res;
      }

      final list = await _remote.getList('/admin/settings');
      _addSettingsToMap(res, list);
      return res;
    } catch (e) {
      debugPrint('SettingsService: Error fetching remote settings: $e');
      return _remoteCache; // Return existing cache on failure
    }
  }

  static void _addSettingsToMap(
      Map<String, String> target, List<dynamic> settings) {
    for (var item in settings) {
      final m = item as Map<String, dynamic>;
      target[m['settingKey']] = m['settingValue'];
    }
  }

  static Future<bool> _canReadAdminSettings() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final userStr = prefs.getString('user');
      if (userStr == null) return false;
      final user = jsonDecode(userStr) as Map<String, dynamic>;
      final roles = (user['roles'] as List? ?? [])
          .map((e) => e.toString().toUpperCase())
          .toSet();
      return roles.contains(Constants.roleAdmin) ||
          roles.contains(Constants.roleSuperManager) ||
          roles.contains(Constants.roleStaff);
    } catch (_) {
      return false;
    }
  }

  static Future<Map<String, String>> getAdminRemoteSettings() async {
    if (!Constants.useRemote) return {};
    try {
      final list = await _remote.getList('/admin/settings');
      final Map<String, String> res = {};
      _addSettingsToMap(res, list);
      return res;
    } catch (_) {
      return {};
    }
  }

  static Future<void> saveRemoteSetting(String key, String value) async {
    if (!Constants.useRemote) return;
    try {
      await _remote.postJson('/admin/settings', {
        'settingKey': key,
        'settingValue': value,
      });
      _remoteCache[key] = value;
      _settingsChangedController.add(key);
    } catch (e) {
      debugPrint('SettingsService: Error saving remote setting $key: $e');
    }
  }

  static Future<void> saveRemoteSettingsBulk(Map<String, String> settings) async {
    if (!Constants.useRemote) return;
    try {
      final List<Map<String, String>> payload = settings.entries.map((e) => {
        'settingKey': e.key,
        'settingValue': e.value,
      }).toList();
      
      await _remote.postJson('/admin/settings/bulk', payload);
      _remoteCache.addAll(settings);
      for (var key in settings.keys) {
        _settingsChangedController.add(key);
      }
    } catch (e) {
      debugPrint('SettingsService: Error saving bulk remote settings: $e');
      rethrow;
    }
  }

  static const _lastOtpErrorMsgKey = 'last_otp_error_msg';
  static const _lastOtpErrorAtKey = 'last_otp_error_at';

  static Future<void> setLastOtpFailure(String message) async {
    final p = await _prefs();
    await p.setString(_lastOtpErrorMsgKey, message);
    await p.setInt(_lastOtpErrorAtKey, DateTime.now().millisecondsSinceEpoch);
  }

  static Future<Map<String, dynamic>?> getLastOtpFailure() async {
    final p = await _prefs();
    final msg = p.getString(_lastOtpErrorMsgKey);
    final at = p.getInt(_lastOtpErrorAtKey);
    if (msg == null || at == null) return null;
    return {'message': msg, 'at': at};
  }

  static Future<void> clearLastOtpFailure() async {
    final p = await _prefs();
    await p.remove(_lastOtpErrorMsgKey);
    await p.remove(_lastOtpErrorAtKey);
  }
}
