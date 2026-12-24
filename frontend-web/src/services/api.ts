
import axios from 'axios';

const VITE_API_BASE = import.meta.env.VITE_API_BASE;

let base = VITE_API_BASE || 'https://sparehub-0t47.onrender.com/api';
if (base.endsWith('/')) {
  base = base.substring(0, base.length - 1);
}
// Ensure it has the /api prefix if it's missing
if (!base.endsWith('/api') && !base.includes('/api/')) {
  base += '/api';
}

export const API_BASE_URL = base + '/';

// Log the API Base URL in production to help debug
if (import.meta.env.PROD) {
  console.log('API Base URL:', API_BASE_URL);
}

const api = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    'Content-Type': 'application/json',
    'Accept': 'application/json',
  },
});

api.interceptors.request.use(
  (config) => {
    const user = JSON.parse(localStorage.getItem('user') || '{}');
    if (user && user.token) {
      config.headers['Authorization'] = 'Bearer ' + user.token;
    }
    return config;
  },
  (error) => {
    return Promise.reject(error);
  }
);

// Tell the UI when a request is slow, and retry safe reads that failed briefly
let slow = 0;
const notify = () => window.dispatchEvent(new CustomEvent('api-slow', { detail: slow > 0 }));
const done = (config: any) => {
  if (!config?.slowTimer) return;
  clearTimeout(config.slowTimer);
  config.slowTimer = 0;
  if (config.wasSlow) { config.wasSlow = false; slow--; notify(); }
};
api.interceptors.request.use((config: any) => {
  config.slowTimer = window.setTimeout(() => { config.wasSlow = true; slow++; notify(); }, 4000);
  return config;
});
api.interceptors.response.use(
  (response) => { done(response.config); return response; },
  async (error) => {
    const config: any = error.config;
    done(config);
    const temporary = !error.response || [502, 503, 504].includes(error.response.status);
    if (config?.method === 'get' && temporary && error.code !== 'ERR_CANCELED' && (config.retries ?? 0) < 2) {
      config.retries = (config.retries ?? 0) + 1;
      await new Promise(r => setTimeout(r, 2000 * config.retries));
      return api(config);
    }
    return Promise.reject(error);
  }
);

api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
      localStorage.removeItem('user');
      // Only redirect if not already on the login page to avoid refresh loops
      if (window.location.pathname !== '/login') {
        window.location.href = '/login';
      }
    }
    return Promise.reject(error);
  }
);

export default api;
