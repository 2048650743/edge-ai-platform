import request from '../utils/request';

export const login = (data: any) => {
  return request.post('/api/auth/login', data);
};

export const getMe = () => {
  return request.get('/api/auth/me');
};

export const updateProfile = (payload: any) => {
  return request.put('/api/auth/me/profile', payload);
};

export const uploadMyAvatar = (file: File) => {
  const formData = new FormData();
  formData.append('file', file);
  return request.post('/api/auth/me/avatar', formData, {
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  });
};

export const updatePassword = (payload: any) => {
  return request.put('/api/auth/me/password', payload);
};

export const getPermissions = () => {
  return request.get('/api/auth/admin/permissions');
};

/** 按姓名解析患者：唯一匹配返回 {patientId, realName}，重名返回 {conflict, candidates} */
export const resolvePatientByName = (realName: string) => {
  return request.post('/api/auth/resolve-patient', { realName });
};

export const getRoles = () => {
  return request.get('/api/auth/admin/roles');
};

export const createRole = (payload: any) => {
  return request.post('/api/auth/admin/roles', payload);
};

export const updateRole = (roleId: number, payload: any) => {
  return request.put(`/api/auth/admin/roles/${roleId}`, payload);
};

export const getUsers = () => {
  return request.get('/api/auth/admin/users');
};

export const createUser = (payload: any) => {
  return request.post('/api/auth/admin/users', payload);
};

export const assignUserRoles = (userId: number, roleIds: number[]) => {
  return request.put(`/api/auth/admin/users/${userId}/roles`, { roleIds });
};

export const getTenants = () => {
  return request.get('/api/auth/admin/tenants');
};

export const createTenant = (payload: any) => {
  return request.post('/api/auth/admin/tenants', payload);
};

export const getPublicTenants = () => {
  return request.get('/api/auth/public/tenants');
};

export const refreshToken = (data: any) => {
  return request.post('/api/auth/refresh', data);
};

export const register = (payload: any) => {
  return request.post('/api/auth/register', payload);
};

export const logout = () => {
  return request.post('/api/auth/logout');
};
