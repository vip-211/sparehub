
import React, { useState, useEffect } from 'react';
import { Routes, Route, Navigate, Link, useNavigate, useLocation } from 'react-router-dom';
import { ShoppingCart } from 'lucide-react';
import api from './services/api';
import Login from './pages/Login';
const Register = React.lazy(() => import('./pages/Register'));
const ForgotPassword = React.lazy(() => import('./pages/ForgotPassword'));
const AdminDashboard = React.lazy(() => import('./pages/AdminDashboard'));
const StaffDashboard = React.lazy(() => import('./pages/StaffDashboard'));
const WholesalerDashboard = React.lazy(() => import('./pages/WholesalerDashboard'));
const OrderTracking = React.lazy(() => import('./pages/OrderTracking'));
const Shop = React.lazy(() => import('./pages/Shop'));
const Cart = React.lazy(() => import('./pages/Cart'));
import { useCart } from './context/CartContext';
import { useAuth } from './context/AuthContext';
import { useLanguage } from './context/LanguageContext';
const OrderStatus = React.lazy(() => import('./pages/OrderStatus'));
import { ROLE_ADMIN, ROLE_SUPER_MANAGER, ROLE_WHOLESALER, ROLE_STAFF } from './services/constants';
import AIChatbot from './components/AIChatbot';
const AdminCategories = React.lazy(() => import('./pages/AdminCategories'));
const MobileDashboard = React.lazy(() => import('./pages/MobileDashboard'));
const PendingApproval = React.lazy(() => import('./pages/PendingApproval'));
import { ROLE_MECHANIC, ROLE_RETAILER } from './services/constants';
const Stock = React.lazy(() => import('./pages/Stock'));
const Offers = React.lazy(() => import('./pages/Offers'));
const Purchases = React.lazy(() => import('./pages/Purchases'));
const UserActivityDashboard = React.lazy(() => import('./pages/UserActivityDashboard'));

const App: React.FC = () => {
  const { currentUser, logout } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const { count } = useCart();
  const { language, toggleLanguage, t } = useLanguage();
  const [currentSessionId, setCurrentSessionId] = useState<number | null>(null);

  const logOut = () => {
    logout();
    navigate('/login');
  };

  const userRoles = currentUser?.roles ?? [];
  const isAdminOrSuper = userRoles.includes(ROLE_ADMIN) || userRoles.includes(ROLE_SUPER_MANAGER);
  const isStaff = userRoles.includes(ROLE_STAFF);
  const canManagePurchases = isAdminOrSuper || isStaff;
  const canViewUserActivity = isAdminOrSuper;
  const isPending = currentUser?.status === 'PENDING';
  const isAuthPage = location.pathname === '/login' || location.pathname === '/register' || location.pathname === '/forgot-password' || (location.pathname === '/pending-approval' && isPending);

  // User activity session tracking
  useEffect(() => {
    if (!currentUser || isAuthPage) return;

    const startSession = async () => {
      try {
        const res = await api.post('user-activities/start-session', null, {
          params: {
            deviceInfo: navigator.userAgent,
            appVersion: 'Web v1.0'
          }
        });
        if (res.data && res.data.id) {
          setCurrentSessionId(res.data.id);
        }
      } catch (e) {
        console.error('Failed to start session:', e);
      }
    };

    startSession();

    const endSession = async () => {
      if (currentSessionId) {
        try {
          await api.put(`user-activities/end-session/${currentSessionId}`);
        } catch (e) {
          console.error('Failed to end session:', e);
        }
      }
    };

    const handleBeforeUnload = () => {
      endSession();
    };

    window.addEventListener('beforeunload', handleBeforeUnload);

    return () => {
      window.removeEventListener('beforeunload', handleBeforeUnload);
      endSession();
    };
  }, [currentUser, isAuthPage]);

  useEffect(() => {
    // Listen to foreground webpush events
    const handler = (e: Event) => {
      const detail = (e as CustomEvent).detail as {
        route?: string;
        offerType?: string;
        role?: string;
        title?: string;
        message?: string;
        imageUrl?: string;
      };
      if (!detail) return;
      const role = (detail.role || '').toUpperCase();
      if (role === ROLE_ADMIN || role === ROLE_SUPER_MANAGER) {
        navigate('/admin', { state: detail });
      } else if (role === ROLE_WHOLESALER) {
        navigate('/wholesaler', { state: detail });
      } else if (role === ROLE_STAFF) {
        navigate('/staff', { state: detail });
      } else if (role === ROLE_MECHANIC) {
        navigate('/dashboard', { state: detail }); // mobile dashboard covers mechanic
      } else if (role === ROLE_RETAILER) {
        navigate('/shop', { state: detail });
      }
      if ((detail.route || 'offers') === 'offers') {
        navigate('/shop', { state: detail }); // use Shop as offers destination in web
      }
    };
    window.addEventListener('webpush' as any, handler);
    // Also listen to SW postMessage clicks
    navigator.serviceWorker?.addEventListener('message', (event: MessageEvent) => {
      if (event.data?.type === 'webpush') {
        const detail = event.data.detail;
        window.dispatchEvent(new CustomEvent('webpush', { detail }));
      }
    });
    return () => {
      window.removeEventListener('webpush' as any, handler);
    };
  }, [navigate]);

  return (
    <div className="min-h-screen bg-gray-50 flex flex-col">
      {!isAuthPage && (
        <nav className="bg-white shadow-sm px-4 py-3 flex flex-col md:flex-row justify-between items-center space-y-3 md:space-y-0 sticky top-0 z-50">
          <div className="flex items-center justify-between w-full md:w-auto">
            <Link to="/" className="flex items-center gap-2 text-xl font-bold text-primary-600">
              <img src="/logo.png" alt="Logo" className="h-8 w-auto" />
              Parts Mitra
            </Link>
          </div>

          <div className="flex flex-wrap justify-center items-center gap-3 md:gap-4 w-full md:w-auto">
            <div className="flex items-center bg-primary-50 px-3 py-1.5 rounded-full border border-primary-100 shadow-sm">
              <span className="text-xs font-bold text-primary-700 mr-2 uppercase">Translator</span>
              <button
                onClick={toggleLanguage}
                className="px-3 py-1 text-xs font-bold bg-white border-2 border-primary-600 rounded-lg text-primary-600 hover:bg-primary-600 hover:text-white transition-all shadow-sm"
              >
                {language === 'en' ? 'हिन्दी' : 'English'}
              </button>
            </div>
            
            {currentUser ? (
              <>
                <span className="text-gray-600 font-medium hidden lg:inline mr-2">Welcome, {currentUser.name || currentUser.email}</span>
                
                {/* Common Management Links for Admin & Staff */}
                {canManagePurchases && (
                  <Link to="/purchases" className="text-primary-600 hover:text-primary-700 font-black flex items-center gap-1.5 bg-primary-50 px-4 py-2 rounded-xl border-2 border-primary-100 transition-all shadow-sm hover:shadow-md active:scale-95 text-xs uppercase tracking-wider">
                    <ShoppingCart size={16} />
                    Purchases
                  </Link>
                )}

                {isAdminOrSuper && (
                  <>
                    <Link to="/admin" className="text-gray-600 hover:text-primary-600 font-bold text-xs uppercase tracking-wider">
                      {t('role.admin')}
                    </Link>
                    <Link to="/admin-categories" className="text-gray-600 hover:text-primary-600 font-bold text-xs uppercase tracking-wider">
                      Categories
                    </Link>
                    <Link to="/stock" className="text-gray-600 hover:text-primary-600 font-bold text-xs uppercase tracking-wider">
                      Stock
                    </Link>
                    <Link to="/user-activity" className="text-gray-600 hover:text-primary-600 font-bold text-xs uppercase tracking-wider">
                      User Activity
                    </Link>
                  </>
                )}
                {userRoles.includes(ROLE_WHOLESALER) && (
                  <Link to="/wholesaler" className="text-gray-600 hover:text-primary-600 font-medium">
                    {t('role.wholesaler')}
                  </Link>
                )}
                {isStaff && (
                  <>
                    <Link to="/staff" className="text-gray-600 hover:text-primary-600 font-medium">
                      {t('role.staff')}
                    </Link>
                  </>
                )}
                {!isStaff && (
                  <>
                    <Link to="/shop" className="text-gray-600 hover:text-primary-600 font-medium">
                      {t('shop.title')}
                    </Link>
                    <Link to="/offers" className="text-gray-600 hover:text-primary-600 font-medium">
                      Offers
                    </Link>
                    <Link to="/cart" className="relative text-gray-600 hover:text-primary-600 font-medium">
                      {t('shop.cart')}
                      {count > 0 && (
                        <span className="ml-1 inline-block text-xs px-2 py-0.5 rounded-full bg-primary-600 text-white">
                          {count}
                        </span>
                      )}
                    </Link>
                  </>
                )}
                <button
                  onClick={logOut}
                  className="text-gray-600 hover:text-red-600 font-medium"
                >
                  {t('shop.logout')}
                </button>
              </>
            ) : (
              <>
                <Link to="/login" className="text-gray-600 hover:text-primary-600 font-medium">
                  {t('login.title')}
                </Link>
                <Link to="/register" className="bg-primary-600 text-white px-4 py-2 rounded-lg hover:bg-primary-700 transition font-medium">
                  {t('reg.title')}
                </Link>
              </>
            )}
          </div>
        </nav>
      )}

      <main className={`flex-grow ${!isAuthPage ? 'p-4 md:p-6 w-full max-w-7xl mx-auto' : ''}`}>
        <React.Suspense fallback={<div role="status" className="p-10 text-center text-slate-500">Loading…</div>}>
        <Routes>
          <Route path="/login" element={<Login />} />
          <Route path="/register" element={<Register />} />
          <Route path="/forgot-password" element={<ForgotPassword />} />
          <Route path="/pending-approval" element={<PendingApproval />} />
          <Route
            path="/dashboard"
            element={
              isPending ? <Navigate to="/pending-approval" /> : <MobileDashboard />
            }
          />
          <Route
            path="/track/:id"
            element={
              !currentUser ? <Navigate to="/login" /> : (isPending ? <Navigate to="/pending-approval" /> : <OrderTracking />)
            }
          />
          <Route
            path="/shop"
            element={
              !currentUser ? <Navigate to="/login" /> : (isPending ? <Navigate to="/pending-approval" /> : <Shop />)
            }
          />
          <Route
            path="/purchases"
            element={
              !currentUser ? <Navigate to="/login" /> : (isPending ? <Navigate to="/pending-approval" /> : <Purchases />)
            }
          />
          <Route
            path="/offers"
            element={
              !currentUser ? <Navigate to="/login" /> : (isPending ? <Navigate to="/pending-approval" /> : <Offers />)
            }
          />
          <Route
            path="/cart"
            element={
              !currentUser ? <Navigate to="/login" /> : (isPending ? <Navigate to="/pending-approval" /> : <Cart />)
            }
          />
          <Route
            path="/stock"
            element={
              !currentUser
                ? <Navigate to="/login" />
              : (isPending
                  ? <Navigate to="/pending-approval" />
                  : (isAdminOrSuper ? <Stock /> : <Navigate to="/shop" />))
            }
          />
          <Route
            path="/order/:id"
            element={
              !currentUser ? <Navigate to="/login" /> : (isPending ? <Navigate to="/pending-approval" /> : <OrderStatus />)
            }
          />
          <Route
            path="/admin/*"
            element={
              isAdminOrSuper ? <AdminDashboard /> : <Navigate to="/login" />
            }
          />
          <Route
            path="/admin-categories"
            element={
              isAdminOrSuper ? <AdminCategories /> : <Navigate to="/login" />
            }
          />
          <Route
            path="/user-activity"
            element={
              canViewUserActivity ? <UserActivityDashboard /> : <Navigate to="/login" />
            }
          />
          <Route
            path="/wholesaler/*"
            element={
              userRoles.includes(ROLE_WHOLESALER) ? (
                isPending ? <Navigate to="/pending-approval" /> : <WholesalerDashboard />
              ) : (
                <Navigate to="/login" />
              )
            }
          />
          <Route
            path="/staff/*"
            element={
              isStaff ? (
                isPending ? <Navigate to="/pending-approval" /> : <StaffDashboard />
              ) : (
                <Navigate to="/login" />
              )
            }
          />
          <Route path="/" element={<Navigate to={currentUser ? (isPending ? "/pending-approval" : (isAdminOrSuper ? "/admin" : "/shop")) : "/login"} />} />
        </Routes>
        </React.Suspense>
      </main>

      {!isAuthPage && (
        <footer className="bg-white border-t border-gray-200 py-4 px-6 text-center text-gray-500 text-sm">
          © 2026 Parts Mitra. All rights reserved.
        </footer>
      )}
      {currentUser && <AIChatbot />}
    </div>
  );
};

export default App;
