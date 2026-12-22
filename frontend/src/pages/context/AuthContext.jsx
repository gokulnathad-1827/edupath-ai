import { createContext, useState, useEffect, useCallback } from 'react';
import { authService } from '../services/authService';
import { advanceAuthSessionVersion } from '../../config/apiConfig';

export const AuthContext = createContext(null);

const clearStoredAuth = () => {
  localStorage.removeItem('edupath_token');
  localStorage.removeItem('edupath_refresh_token');
  localStorage.removeItem('edupath_user');
  localStorage.removeItem('edupath_role');
  localStorage.removeItem('edupath_permissions');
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

const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(null);
  const [token, setToken] = useState(null);
  const [role, setRole] = useState(null);
  const [permissions, setPermissions] = useState([]);
  const [loading, setLoading] = useState(true);

  // Initialise from localStorage on mount
  useEffect(() => {
    const storedToken = localStorage.getItem('edupath_token');
    const storedRefreshToken = localStorage.getItem('edupath_refresh_token');
    const storedUser = localStorage.getItem('edupath_user');
    const storedRole = localStorage.getItem('edupath_role');
    const storedPermissions = localStorage.getItem('edupath_permissions');

    if (storedToken || storedRefreshToken || storedUser) {
      if (isInvalidSyntheticToken(storedToken) || isInvalidSyntheticToken(storedRefreshToken) || !storedUser) {
        advanceAuthSessionVersion();
        clearStoredAuth();
      } else {
        try {
          setToken(storedToken);
          const parsedUser = JSON.parse(storedUser);
          setUser(parsedUser);
          setRole(storedRole || parsedUser?.role || null);
          setPermissions(
            storedPermissions ? JSON.parse(storedPermissions) : (parsedUser?.permissions || [])
          );
        } catch {
          advanceAuthSessionVersion();
          clearStoredAuth();
        }
      }
    }
    setLoading(false);
  }, []);

  const clearAuthState = useCallback(() => {
    advanceAuthSessionVersion();
    setToken(null);
    setUser(null);
    setRole(null);
    setPermissions([]);
    clearStoredAuth();
  }, []);

  const login = useCallback(async (email, password) => {
    const data = await authService.login(email, password);
    if (isInvalidSyntheticToken(data?.token) || isInvalidSyntheticToken(data?.refreshToken)) {
      clearAuthState();
      throw new Error('Authentication failed: missing access or refresh token.');
    }

    const activeToken = data.token;
    const activeRefreshToken = data.refreshToken;
    const activeUser = data.user || {
      id: data.id,
      email: data.email || email,
      fullName: data.fullName || data.name || 'User',
      role: data.role || '',
    };
    const activeRole = (activeUser.role || data.role || '')
      .toString()
      .toLowerCase()
      .replace('role_', '');
    const activePermissions = activeUser.permissions || data.permissions || [];

    advanceAuthSessionVersion();
    setToken(activeToken);
    setUser(activeUser);
    setRole(activeRole);
    setPermissions(activePermissions);

    localStorage.setItem('edupath_token', activeToken);
    localStorage.setItem('edupath_refresh_token', activeRefreshToken);
    localStorage.setItem('edupath_user', JSON.stringify(activeUser));
    localStorage.setItem('edupath_role', activeRole);
    localStorage.setItem('edupath_permissions', JSON.stringify(activePermissions));

    return { token: activeToken, user: activeUser, role: activeRole };
  }, [clearAuthState]);

  const register = useCallback(async (formData) => {
    const data = await authService.register(formData);
    const registeredUser = data?.user || {
      id: data?.id,
      email: data?.email || formData.email,
      fullName: data?.name || data?.fullName || formData.fullName || formData.name || 'User',
      role: data?.role || formData.roleName || formData.role || 'student',
    };
    const registeredRole = (registeredUser.role || '')
      .toString()
      .toLowerCase()
      .replace('role_', '');

    clearAuthState();

    return { user: registeredUser, role: registeredRole, requiresLogin: true };
  }, [clearAuthState]);

  const logout = useCallback(() => {
    clearAuthState();
    sessionStorage.clear();
  }, [clearAuthState]);

  const updateUser = useCallback((updatedUser) => {
    setUser(updatedUser);
    const normRole = (updatedUser?.role || '')
      .toString()
      .toLowerCase()
      .replace('role_', '');
    setRole(normRole);
    setPermissions(updatedUser?.permissions || []);
    localStorage.setItem('edupath_user', JSON.stringify(updatedUser));
    localStorage.setItem('edupath_role', normRole);
    localStorage.setItem('edupath_permissions', JSON.stringify(updatedUser?.permissions || []));
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        token,
        role,
        permissions,
        loading,
        isAuthenticated: !!token && !!user,
        login,
        register,
        logout,
        updateUser,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
};

export default AuthProvider;
