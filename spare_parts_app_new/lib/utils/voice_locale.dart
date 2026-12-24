import 'package:flutter/widgets.dart';
import 'package:provider/provider.dart';
import '../providers/language_provider.dart';

/// Speech recognition locale that follows the app language (Indian variants).
String voiceLocale(BuildContext context) {
  final code = Provider.of<LanguageProvider>(context, listen: false)
      .currentLocale
      .languageCode;
  return const {'hi': 'hi_IN', 'mr': 'mr_IN'}[code] ?? 'en_IN';
}
