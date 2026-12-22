import { authApi } from '../../services/authApi';

const normalizeRole = (rawRole) =>
  (rawRole || '').toString().trim().toLowerCase().replace('role_', '');

export const authService = {
  login: async (email, password) => {
    const data = await authApi.login(email, password);
    if (!data || typeof data.token !== 'string' || !data.token.trim()) {
      throw new Error('Authentication failed: missing access token.');
    }
    if (typeof data.refreshToken !== 'string' || !data.refreshToken.trim()) {
      throw new Error('Authentication failed: missing refresh token.');
    }

    const roleStr = normalizeRole(data.role);
    const user = {
      id: data.id,
      email: data.email,
      fullName: data.fullName,
      name: data.fullName,
      role: roleStr,
    };

    return {
      token: data.token,
      refreshToken: data.refreshToken,
      type: data.type || 'Bearer',
      user,
      role: roleStr,
    };
  },

  register: async (formData) => {
    const data = await authApi.register(formData);
    const roleStr = normalizeRole(data?.role || formData?.roleName || formData?.role);
    const user = {
      id: data?.id,
      email: data?.email,
      fullName: data?.fullName,
      name: data?.fullName,
      phoneNumber: data?.phoneNumber,
      role: roleStr,
    };

    return {
      user,
      role: roleStr,
    };
  },

  forgotPassword: async (email) => {
    return await authApi.forgotPassword(email);
  },

  resetPassword: async (token, newPassword) => {
    return await authApi.resetPassword(token, newPassword);
  },

  getMe: async () => {
    const data = await authApi.getMe();
    const roleStr = normalizeRole(data?.role);
    return {
      id: data?.id,
      email: data?.email,
      fullName: data?.fullName,
      name: data?.fullName,
      role: roleStr,
    };
  },
};

export default authService;
