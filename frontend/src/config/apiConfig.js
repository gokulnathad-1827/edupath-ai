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

const ACCESS_TOKEN_KEY = 'edupath_token';
const REFRESH_TOKEN_KEY = 'edupath_refresh_token';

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

const isInvalidSyntheticToken = (value) => {
  if (typeof value !== 'string') return true;
  const trimmed = value.trim();
  return (
    !trimmed ||
    trimmed === 'token' ||
    trimmed === 'demo_token' ||
    trimmed === 'dummy_jwt_token_edupath_2025'
  );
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

export const clearAuthStorage = () => {
  localStorage.removeItem(ACCESS_TOKEN_KEY);
  localStorage.removeItem(REFRESH_TOKEN_KEY);
  localStorage.removeItem('edupath_user');
  localStorage.removeItem('edupath_role');
  localStorage.removeItem('edupath_permissions');
};

let refreshPromise = null;
let refreshPromiseSessionVersion = null;
let authSessionVersion = 0;
let sessionExpiryHandled = false;

export const advanceAuthSessionVersion = () => {
  authSessionVersion += 1;
  refreshPromise = null;
  refreshPromiseSessionVersion = null;
  sessionExpiryHandled = false;
  return authSessionVersion;
};

const createSessionChangedError = () => {
  const err = new Error('Authentication session changed during token refresh.');
  err.isSessionChanged = true;
  return err;
};

const handleSessionExpired = () => {
  clearAuthStorage();
  sessionStorage.setItem(
    'edupath_auth_message',
    'Your session has expired. Please sign in again.'
  );

  if (window.location.pathname !== '/login' && !sessionExpiryHandled) {
    sessionExpiryHandled = true;
    window.location.href = '/login';
  }
};

const performTokenRefresh = (expectedSessionVersion) => {
  if (expectedSessionVersion !== authSessionVersion) {
    return Promise.reject(createSessionChangedError());
  }

  if (refreshPromise && refreshPromiseSessionVersion === expectedSessionVersion) {
    return refreshPromise;
  }

  const storedRefreshToken = localStorage.getItem(REFRESH_TOKEN_KEY);
  if (isInvalidSyntheticToken(storedRefreshToken)) {
    return Promise.reject(new Error('Missing or invalid refresh token.'));
  }

  const capturedVersion = expectedSessionVersion;
  const activePromise = axios
    .post(
      `${AUTH_URL}/auth/refresh-token`,
      { refreshToken: storedRefreshToken },
      {
        timeout: 15000,
        headers: { 'Content-Type': 'application/json' },
      }
    )
    .then((refreshRes) => {
      if (
        capturedVersion !== authSessionVersion ||
        localStorage.getItem(REFRESH_TOKEN_KEY) !== storedRefreshToken
      ) {
        throw createSessionChangedError();
      }

      const newAccessToken = refreshRes.data?.token;
      const newRefreshToken = refreshRes.data?.refreshToken;

      if (
        isInvalidSyntheticToken(newAccessToken) ||
        isInvalidSyntheticToken(newRefreshToken)
      ) {
        throw new Error('Refresh response did not contain valid tokens.');
      }

      localStorage.setItem(ACCESS_TOKEN_KEY, newAccessToken);
      localStorage.setItem(REFRESH_TOKEN_KEY, newRefreshToken);
      sessionExpiryHandled = false;
      return newAccessToken;
    })
    .finally(() => {
      if (refreshPromise === activePromise) {
        refreshPromise = null;
        refreshPromiseSessionVersion = null;
      }
    });

  refreshPromise = activePromise;
  refreshPromiseSessionVersion = capturedVersion;
  return activePromise;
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
        if (typeof config.headers?.delete === 'function') {
          config.headers.delete('Authorization');
        } else if (config.headers) {
          delete config.headers.Authorization;
        }
      } else {
        config._sessionVersion = authSessionVersion;
        const accessToken = localStorage.getItem(ACCESS_TOKEN_KEY);

        if (!isInvalidSyntheticToken(accessToken)) {
          if (typeof config.headers?.set === 'function') {
            config.headers.set('Authorization', `Bearer ${accessToken}`);
          } else {
            config.headers = config.headers || {};
            config.headers.Authorization = `Bearer ${accessToken}`;
          }
        } else if (typeof config.headers?.delete === 'function') {
          config.headers.delete('Authorization');
        } else if (config.headers) {
          delete config.headers.Authorization;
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

      const isStaleSessionRequest =
        originalRequest?._sessionVersion !== undefined &&
        originalRequest._sessionVersion !== authSessionVersion;

      if (attachAuth && status === 401 && !isPublicEndpoint(url)) {
        if (isStaleSessionRequest) {
          return Promise.reject(error);
        }

        const requestSessionVersion =
          originalRequest?._sessionVersion !== undefined
            ? originalRequest._sessionVersion
            : authSessionVersion;
        const storedRefreshToken = localStorage.getItem(REFRESH_TOKEN_KEY);

        if (
          originalRequest &&
          !originalRequest._retry &&
          !isInvalidSyntheticToken(storedRefreshToken)
        ) {
          originalRequest._retry = true;

          try {
            const newAccessToken = await performTokenRefresh(requestSessionVersion);
            if (
              requestSessionVersion !== authSessionVersion ||
              isInvalidSyntheticToken(localStorage.getItem(ACCESS_TOKEN_KEY))
            ) {
              return Promise.reject(error);
            }
            if (typeof originalRequest.headers?.set === 'function') {
              originalRequest.headers.set('Authorization', `Bearer ${newAccessToken}`);
            } else {
              originalRequest.headers = originalRequest.headers || {};
              originalRequest.headers.Authorization = `Bearer ${newAccessToken}`;
            }
            return instance(originalRequest);
          } catch (refreshErr) {
            if (
              refreshErr?.isSessionChanged ||
              requestSessionVersion !== authSessionVersion
            ) {
              return Promise.reject(error);
            }
            const refreshStatus = refreshErr?.response?.status;
            console.warn(
              refreshStatus
                ? `[API Auth] Refresh token request failed (status=${refreshStatus}).`
                : '[API Auth] Refresh token request failed.'
            );
            handleSessionExpired();
          }
        } else {
          handleSessionExpired();
        }
      } else if (attachAuth && status === 403) {
        if (isExpiredTokenError(error)) {
          if (!isStaleSessionRequest) {
            handleSessionExpired();
          }
        } else {
          const tokenPresent = !isInvalidSyntheticToken(localStorage.getItem(ACCESS_TOKEN_KEY));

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
