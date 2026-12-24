import 'dart:convert';
import 'dart:async';
import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:app_links/app_links.dart';
import 'providers/auth_provider.dart';
import 'providers/cart_provider.dart';
import 'providers/language_provider.dart';
import 'providers/theme_provider.dart';
import 'providers/notification_provider.dart';
import 'screens/login_screen.dart';
import 'screens/retailer_dashboard.dart';
import 'screens/mechanic_dashboard.dart';
import 'screens/wholesaler_dashboard.dart';
import 'screens/admin_dashboard.dart';
import 'screens/staff_dashboard.dart';
import 'screens/forgot_password_screen.dart';
import 'screens/reset_password_screen.dart';
import 'utils/constants.dart';
import 'screens/auth_home_screen.dart';
import 'screens/offers_screen.dart';
import 'screens/retailer_orders_screen.dart';
import 'screens/user_settings_screen.dart';
import 'widgets/oem_battery_prompt.dart';
import 'screens/admin_ai_training_report_screen.dart';
import 'screens/thank_you_screen.dart';
import 'screens/pending_approval_screen.dart';
import 'screens/mechanic_search_screen.dart';
import 'screens/category_list_screen.dart';
import 'screens/trending_products_screen.dart';
import 'screens/wholesaler_shop_screen.dart';
import 'services/product_service.dart';

import 'screens/splash_screen.dart';
import 'services/notification_service.dart';
import 'services/settings_service.dart';
import 'services/play_update.dart';
import 'services/user_activity_service.dart';
import 'utils/app_theme.dart';

import 'firebase_options.dart';
import 'models/product.dart';

// Reusable notification showing method for both foreground and background
Future<void> _showLocalNotification(RemoteMessage message) async {
  const AndroidInitializationSettings initializationSettingsAndroid =
      AndroidInitializationSettings('@mipmap/ic_launcher');
  const InitializationSettings initializationSettings =
      InitializationSettings(android: initializationSettingsAndroid);
  final FlutterLocalNotificationsPlugin localNotifications =
      FlutterLocalNotificationsPlugin();

  // Initialize if needed
  await localNotifications.initialize(
    initializationSettings,
    onDidReceiveNotificationResponse: (NotificationResponse response) {
      if (response.payload != null) {
        // Note: In background mode, navigation won't work immediately
        debugPrint("Background notification clicked: ${response.payload}");
      }
    },
  );

  // Create channel if not exists
  final androidSpecific =
      localNotifications.resolvePlatformSpecificImplementation<
          AndroidFlutterLocalNotificationsPlugin>();
  await androidSpecific?.createNotificationChannel(
    const AndroidNotificationChannel(
      'spare_parts_channel',
      'Spare Parts Notifications',
      description: 'Order updates and promotional offers',
      importance: Importance.max,
      playSound: true,
      showBadge: true,
    ),
  );

  // Determine title and body - prefer notification payload, fallback to data
  final title = message.notification?.title ?? message.data['title'] as String?;
  final body = message.notification?.body ?? message.data['message'] as String?;

  if (title == null && body == null) {
    debugPrint("No notification title or body found");
    return;
  }

  AndroidNotificationDetails androidPlatformChannelSpecifics =
      const AndroidNotificationDetails(
    'spare_parts_channel',
    'Spare Parts Notifications',
    importance: Importance.max,
    priority: Priority.high,
    channelShowBadge: true,
  );

  final payload = jsonEncode(message.data);

  // Show notification
  await localNotifications.show(
    DateTime.now().millisecondsSinceEpoch ~/ 1000,
    title ?? 'New Notification',
    body ?? '',
    NotificationDetails(android: androidPlatformChannelSpecifics),
    payload: payload,
  );

  debugPrint("Local notification shown successfully");
}

@pragma('vm:entry-point')
Future<void> _firebaseMessagingBackgroundHandler(RemoteMessage message) async {
  debugPrint("Handling a background message: ${message.messageId}");

  // Initialize Firebase for isolated isolate
  if (Firebase.apps.isEmpty) {
    await Firebase.initializeApp(
      options: DefaultFirebaseOptions.currentPlatform,
    );
  }

  await _showLocalNotification(message);
}

final GlobalKey<NavigatorState> _navigatorKey = GlobalKey<NavigatorState>();

void main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // 1. Centralized Initialization with Duplicate Prevention
  if (Firebase.apps.isEmpty) {
    try {
      await Firebase.initializeApp(
        options: DefaultFirebaseOptions.currentPlatform,
      );
      FirebaseMessaging.onBackgroundMessage(
          _firebaseMessagingBackgroundHandler);
    } catch (e) {
      debugPrint("Firebase initialization failed: $e");
    }
  }

  // 2. Preload Settings & Services
  NotificationService.configureNavigationKey(_navigatorKey);

  // 3. Error Handling (Production Hardening)
  FlutterError.onError = (FlutterErrorDetails details) {
    FlutterError.presentError(details);
    debugPrint("Flutter Error: ${details.exceptionAsString()}");
    // TODO: Add Crashlytics recordError here
  };

  // Plain message instead of a blank or red screen if one widget fails
  ErrorWidget.builder = (_) => const Material(
        child: Center(
          child: Text('This part did not load. Go back and try again.',
              textDirection: TextDirection.ltr, textAlign: TextAlign.center),
        ),
      );

  runApp(
    MultiProvider(
      providers: [
        ChangeNotifierProvider(create: (_) => LanguageProvider()),
        ChangeNotifierProvider(create: (_) => ThemeProvider()),
        ChangeNotifierProvider(create: (_) => AuthProvider()),
        ChangeNotifierProvider(create: (_) => CartProvider()),
        ChangeNotifierProvider(create: (_) => NotificationProvider()),
      ],
      child: const MyApp(),
    ),
  );

  // Network and permission work runs after the first screen is visible
  SettingsService.preloadRemoteSettings();
  NotificationService.initialize().catchError((Object e) {
    debugPrint('Notification setup failed: $e');
  });
}

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    final tprov = Provider.of<ThemeProvider>(context);
    final tm = tprov.themeMode;
    final seed = tprov.seedColor;
    final textScale = tprov.textScale;
    return MaterialApp(
      navigatorKey: _navigatorKey,
      title: 'Parts Mitra',
      debugShowCheckedModeBanner: false,
      theme: AppTheme.lightWithSeed(seed),
      darkTheme: AppTheme.darkWithSeed(seed),
      themeMode: tm,
      builder: (context, child) {
        final media = MediaQuery.of(context);
        final base = MediaQuery(
          data: media.copyWith(textScaler: TextScaler.linear(textScale)),
          child: child ?? const SizedBox.shrink(),
        );
        return Stack(
          children: [
            base,
            // if (NotificationService.hasPendingNavigation)
            //   Container(
            //     color: Colors.black45,
            //     child: const Center(
            //       child: Column(
            //         mainAxisSize: MainAxisSize.min,
            //         children: [
            //           SizedBox(
            //             height: 56,
            //             width: 56,
            //             child: CircularProgressIndicator(
            //               strokeWidth: 4,
            //               valueColor:
            //                   AlwaysStoppedAnimation<Color>(Colors.white),
            //             ),
            //           ),
            //           SizedBox(height: 12),
            //           Text(
            //             'Opening from notification…',
            //             style: TextStyle(
            //               color: Colors.white,
            //               fontWeight: FontWeight.bold,
            //             ),
            //           ),
            //         ],
            //       ),
            //     ),
            //   ),
          ],
        );
      },
      home: const SplashScreenWrapper(),
      routes: {
        '/forgot-password': (context) => const ForgotPasswordScreen(),
        '/reset-password': (context) {
          final email = ModalRoute.of(context)!.settings.arguments as String;
          return ResetPasswordScreen(email: email);
        },
        '/orders': (context) => const RetailerOrdersScreen(),
        '/settings': (context) => const UserSettingsScreen(),
        '/offers': (context) {
          final args = ModalRoute.of(context)!.settings.arguments;
          String? offerType;
          if (args is Map) {
            final dynamic t = args['offerType'];
            if (t is String) offerType = t;
          }
          return OffersScreen(initialOfferType: offerType);
        },
        '/dashboard/retailer': (context) => const RetailerDashboard(),
        '/dashboard/mechanic': (context) => const MechanicDashboard(),
        '/dashboard/wholesaler': (context) => const WholesalerDashboard(),
        '/dashboard/admin': (context) => const AdminDashboard(),
        '/dashboard/staff': (context) => const StaffDashboard(),
        '/admin/ai-training': (context) => const AdminAITrainingReportScreen(),
        '/thank-you': (context) => const ThankYouScreen(),
        '/search': (context) => const MechanicSearchScreen(),
        '/categories': (context) => const CategoryListScreen(),
        '/products/trending': (context) => const TrendingProductsScreen(),
      },
    );
  }
}

class SplashScreenWrapper extends StatefulWidget {
  const SplashScreenWrapper({super.key});

  @override
  State<SplashScreenWrapper> createState() => _SplashScreenWrapperState();
}

class _SplashScreenWrapperState extends State<SplashScreenWrapper> {
  bool _isSplashComplete = false;
  bool _isAuthLoaded = false;
  StreamSubscription<Uri>? _sub;
  final ProductService _productService = ProductService();
  late final AppLinks _appLinks;

  @override
  void initState() {
    super.initState();
    _initDeepLinks();
  }

  @override
  void dispose() {
    _sub?.cancel();
    super.dispose();
  }

  Future<void> _initDeepLinks() async {
    _appLinks = AppLinks();

    // Handle initial link when app is opened
    try {
      final initialUri = await _appLinks.getInitialLink();
      if (initialUri != null) {
        await _handleDeepLink(initialUri);
      }
    } catch (e) {
      debugPrint('Error getting initial deep link: $e');
    }

    // Handle incoming links while app is running
    _sub = _appLinks.uriLinkStream.listen((Uri uri) async {
      await _handleDeepLink(uri);
    }, onError: (err) {
      debugPrint('Error listening to deep links: $err');
    });
  }

  Future<void> _handleDeepLink(Uri uri) async {
    // Handle both custom scheme (spareparts://product/123) and web URLs (https://sparehub.../product/123)
    List<String> pathSegments = uri.pathSegments;
    
    // If it's a web URL and starts with /product, process it
    if ((uri.scheme == 'spareparts' && uri.host == 'product') || 
        (uri.scheme == 'https' && uri.host == 'sparehub-0t47.onrender.com' && pathSegments.isNotEmpty && pathSegments[0] == 'product')) {
      
      // Get product id - for custom scheme it's first path segment, for web it's second
      String? productIdStr;
      if (uri.scheme == 'spareparts') {
        if (pathSegments.isNotEmpty) productIdStr = pathSegments[0];
      } else {
        if (pathSegments.length > 1) productIdStr = pathSegments[1];
      }
      
      if (productIdStr != null) {
        final productId = int.tryParse(productIdStr);
        if (productId != null) {
          final product = await _productService.getProductById(productId);
          if (product != null && mounted) {
            WidgetsBinding.instance.addPostFrameCallback((_) {
              if (_isSplashComplete && _isAuthLoaded) {
                _showProduct(product);
              } else {
                // Wait until initialization is complete
                Future.doWhile(() async {
                  await Future.delayed(const Duration(milliseconds: 100));
                  return !(_isSplashComplete && _isAuthLoaded);
                }).then((_) {
                  if (mounted) _showProduct(product);
                });
              }
            });
          }
        }
      }
    }
  }

  void _showProduct(Product product) {
    // Get the navigator key from MyApp to show the product
    if (_navigatorKey.currentContext != null) {
      showModalBottomSheet(
        context: _navigatorKey.currentContext!,
        isScrollControlled: true,
        backgroundColor: Colors.transparent,
        builder: (context) => ProductDetailSheet(product: product),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final authProvider = Provider.of<AuthProvider>(context);
    _isAuthLoaded = !authProvider.isLoading;

    if (!_isSplashComplete || !_isAuthLoaded) {
      return SplashScreen(
        onInitializationComplete: () {
          setState(() {
            _isSplashComplete = true;
          });
        },
      );
    }
    return const AuthWrapper();
  }
}

class AuthWrapper extends StatefulWidget {
  const AuthWrapper({super.key});

  @override
  State<AuthWrapper> createState() => _AuthWrapperState();
}

class _AuthWrapperState extends State<AuthWrapper> with WidgetsBindingObserver {
  bool _showingExpiredDialog = false;
  final UserActivityService _activityService = UserActivityService();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      SettingsService.checkAppUpdate(context);
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _activityService.endSession();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) async {
    if (state == AppLifecycleState.resumed) PlayUpdate.onResume();
    if (state == AppLifecycleState.resumed) {
      final authProvider = Provider.of<AuthProvider>(context, listen: false);
      if (authProvider.user != null && authProvider.user!.status != 'PENDING') {
        await _activityService.startSession();
      }
    } else if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.inactive) {
      await _activityService.endSession();
    }
  }

  @override
  Widget build(BuildContext context) {
    final authProvider = Provider.of<AuthProvider>(context);

    return _buildAuthFlow(context, authProvider);
  }

  Widget _buildAuthFlow(BuildContext context, AuthProvider authProvider) {
    if (authProvider.user == null) {
      // Clear notification connection state on logout
      WidgetsBinding.instance.addPostFrameCallback((_) async {
        final np = Provider.of<NotificationProvider>(context, listen: false);
        if (np.isConnected) {
          np.disconnect();
        }
        // End user activity session on logout
        await _activityService.endSession();

        // Check if we just logged out due to session expiration
        if (authProvider.sessionWasExpired && !_showingExpiredDialog) {
          _showingExpiredDialog = true;
          showDialog(
            context: context,
            barrierDismissible: false,
            builder: (ctx) => AlertDialog(
              title: const Text('Session Expired'),
              content: const Text(
                  'Your session has expired. Please log in again to continue.'),
              actions: [
                TextButton(
                  onPressed: () {
                    authProvider.clearExpiredFlag();
                    _showingExpiredDialog = false;
                    Navigator.of(ctx).pop();
                  },
                  child: const Text('OK'),
                ),
              ],
            ),
          );
        }
      });
      return const AuthHomeScreen();
    }

    if (authProvider.user!.status == 'PENDING') {
      return const PendingApprovalScreen();
    }

    // Initialize notifications and start activity tracking
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      final np = Provider.of<NotificationProvider>(context, listen: false);
      if (authProvider.user != null && !np.isConnected) {
        final rolesString = authProvider.user!.roles.join(',');
        final userId = authProvider.user!.id;

        // This handles topic subscription, identity storage, WS connection, and fetching
        np.init(rolesString, userId: userId);

        showBatteryOptimizationPromptIfNeeded(context);
        NotificationService.tryConsumePendingNavigation();

        // Start user activity tracking
        await _activityService.startSession();
      }
    });

    if (authProvider.user!.roles.contains(Constants.roleRetailer)) {
      return const RetailerDashboard();
    } else if (authProvider.user!.roles.contains(Constants.roleMechanic)) {
      return const MechanicDashboard();
    } else if (authProvider.user!.roles.contains(Constants.roleWholesaler)) {
      return const WholesalerDashboard();
    } else if (authProvider.user!.roles.contains(Constants.roleAdmin) ||
        authProvider.user!.roles.contains(Constants.roleSuperManager)) {
      return const AdminDashboard();
    } else if (authProvider.user!.roles.contains(Constants.roleStaff)) {
      return const StaffDashboard();
    } else {
      return const LoginScreen();
    }
  }
}
