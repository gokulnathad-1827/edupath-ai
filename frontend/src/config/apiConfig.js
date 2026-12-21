import axios from 'axios';

const normalizeBaseUrl = (envValue, devFallback, envName) => {
  const trimmed = typeof envValue === 'string' ? envValue.trim().replace(/\/+$/, '') : '';
  if (trimmed) {
    return trimmed;
  }
  if (import.meta.env.PROD) {
    console.error(
      `[API Config] Missing ${envName} in production build. Falling back to ${devFallback}, which requires a reverse proxy.`
    );
  }
  return devFallback;
};

const AUTH_URL = normalizeBaseUrl(import.meta.env.VITE_AUTH_URL, '/auth-service', 'VITE_AUTH_URL');
const EDUPATH_URL = normalizeBaseUrl(import.meta.env.VITE_EDUPATH_URL, '/edupath-service', 'VITE_EDUPATH_URL');
const CAREER_URL = normalizeBaseUrl(import.meta.env.VITE_CAREER_URL, '/career-service', 'VITE_CAREER_URL');
const COURSE_URL = normalizeBaseUrl(import.meta.env.VITE_COURSE_URL, '/course-service', 'VITE_COURSE_URL');
const AI_URL = normalizeBaseUrl(import.meta.env.VITE_AI_URL, '/ai-service', 'VITE_AI_URL');

export const API_URLS = {
  auth: AUTH_URL,
  edupath: EDUPATH_URL,
  career: CAREER_URL,
  course: COURSE_URL,
  ai: AI_URL,
};

const PUBLIC_AUTH_ENDPOINTS = [
  '/auth/login',
  '/auth/register',
  '/auth/refresh-token',
  '/auth/forgot-password',
  '/auth/reset-password',
];

const isPublicEndpoint = (url) => {
  if (!url) return false;
  return PUBLIC_AUTH_ENDPOINTS.some((ep) => url.includes(ep));
};

const isExpiredTokenError = (error) => {
  const msg = (
    error.response?.data?.message ||
    error.response?.data?.error ||
    error.response?.data?.detail ||
    error.message ||
    ''
  ).toLowerCase();

  return (
    msg.includes('expired') ||
    msg.includes('jwt expired') ||
    msg.includes('token expired') ||
    msg.includes('invalid token')
  );
};

const extractErrorMessage = (error) => {
  const data = error.response?.data;
  const candidate =
    data?.message ||
    data?.error ||
    data?.detail ||
    (typeof data === 'string' && data.trim() ? data.trim() : '') ||
    error.message ||
    'An unexpected server error occurred.';

  return typeof candidate === 'string' ? candidate : JSON.stringify(candidate);
};

const clearAuthStorage = () => {
  localStorage.removeItem('edupath_token');
  localStorage.removeItem('edupath_user');
  localStorage.removeItem('edupath_role');
  localStorage.removeItem('edupath_permissions');
};

const createApiClient = (baseURL, { timeout = 15000, attachAuth = true } = {}) => {
  const instance = axios.create({
    baseURL,
    timeout,
    headers: {
      'Content-Type': 'application/json',
    },
  });

  instance.interceptors.request.use(
    (config) => {
      const url = config.url || '';

      if (!attachAuth || isPublicEndpoint(url)) {
        delete config.headers.Authorization;
      } else {
        const token = localStorage.getItem('edupath_token');

        if (token && token !== 'dummy_jwt_token_edupath_2025') {
          config.headers.Authorization = `Bearer ${token}`;
        }
      }

      return config;
    },
    (error) => Promise.reject(error)
  );

  instance.interceptors.response.use(
    (response) => response,
    async (error) => {
      const status = error.response?.status;
      const originalRequest = error.config;
      const currentRole = localStorage.getItem('edupath_role') || 'Unknown';
      const url = originalRequest?.url || 'Unknown Endpoint';

      if (attachAuth && status === 401) {
        const storedToken = localStorage.getItem('edupath_token');

        if (storedToken && originalRequest && !originalRequest._retry && !isPublicEndpoint(url)) {
          originalRequest._retry = true;

          try {
            const refreshRes = await axios.post(
              `${AUTH_URL}/auth/refresh-token`,
              { token: storedToken }
            );

            if (refreshRes.data?.token) {
              const newToken = refreshRes.data.token;
              localStorage.setItem('edupath_token', newToken);
              originalRequest.headers.Authorization = `Bearer ${newToken}`;
              return instance(originalRequest);
            }
          } catch (refreshErr) {
            console.warn('[API Auth] Refresh token attempt failed:', refreshErr);
          }
        }

        clearAuthStorage();
        sessionStorage.setItem(
          'edupath_auth_message',
          'Your session has expired. Please sign in again.'
        );

        if (window.location.pathname !== '/login') {
          window.location.href = '/login';
        }
      } else if (attachAuth && status === 403) {
        if (isExpiredTokenError(error)) {
          clearAuthStorage();
          sessionStorage.setItem(
            'edupath_auth_message',
            'Your session has expired. Please sign in again.'
          );

          if (window.location.pathname !== '/login') {
            window.location.href = '/login';
          }
        } else {
          const tokenPresent = !!localStorage.getItem('edupath_token');

          console.error(
            `[API 403 Forbidden Mismatch Report]\n` +
            `Endpoint: ${url}\n` +
            `Current User Role: ${currentRole}\n` +
            `JWT Attached: ${tokenPresent}\n` +
            `Message: ${extractErrorMessage(error)}`
          );
        }
      }

      const errorMessage = extractErrorMessage(error);
      const normalizedError = error instanceof Error ? error : new Error(errorMessage);
      normalizedError.message = errorMessage;

      if (error.response !== undefined && normalizedError.response === undefined) {
        normalizedError.response = error.response;
      }
      if (status !== undefined && normalizedError.status === undefined) {
        normalizedError.status = status;
      }
      if (error.response?.data !== undefined && normalizedError.data === undefined) {
        normalizedError.data = error.response.data;
      }

      return Promise.reject(normalizedError);
    }
  );

  return instance;
};

export const authApiClient = createApiClient(AUTH_URL);
export const edupathApiClient = createApiClient(EDUPATH_URL);
export const careerApiClient = createApiClient(CAREER_URL);
export const courseApiClient = createApiClient(COURSE_URL);
export const aiApiClient = createApiClient(AI_URL, { timeout: 60000, attachAuth: false });
