import axios from 'axios';

const api = axios.create({
  baseURL: '/api',
  headers: {
    'Content-Type': 'application/json',
  },
});

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('nib_token');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  // When sending FormData, delete Content-Type to let Axios & browser set boundary automatically
  if (config.data instanceof FormData) {
    delete config.headers['Content-Type'];
  }
  return config;
}, (error) => {
  return Promise.reject(error);
});

export const authApi = {
  login: (username, password) => api.post('/auth/login', { username, password }),
  getMe: () => api.get('/auth/me'),
};

export const logsApi = {
  getLogs: (params) => api.get('/logs', { params }),
  getStats: () => api.get('/logs/stats'),
  unmask: (id, justification) => api.post(`/logs/${id}/unmask`, { justification }),
  simulateLiveLog: () => api.post('/logs/simulate'),
  uploadLogFile: (file, serverName) => {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('serverName', serverName);
    // Send FormData directly without forcing Content-Type header
    return api.post('/logs/upload', formData);
  },
};

export const serversApi = {
  getServers: () => api.get('/servers'),
  getServer: (name) => api.get(`/servers/${name}`),
  updateStatus: (name, status) => api.post(`/servers/${name}/status`, { status }),
};

export const transactionsApi = {
  getTransactions: (params) => api.get('/transactions', { params }),
  getTrace: (txId) => api.get(`/transactions/${txId}`),
  getCorrelatedLogs: (txId) => api.get(`/transactions/${txId}/logs`),
  getStats: () => api.get('/transactions/stats'),
};

export const alertsApi = {
  getAlerts: () => api.get('/alerts'),
  acknowledge: (id) => api.post(`/alerts/${id}/acknowledge`),
  dispatchEmail: (id) => api.post(`/alerts/${id}/dispatch-email`),
};

export const usersApi = {
  getUsers: () => api.get('/users'),
  getUser: (id) => api.get(`/users/${id}`),
  createUser: (userData) => api.post('/users', userData),
  toggleStatus: (id, enabled) => api.put(`/users/${id}/status`, enabled !== undefined ? { enabled } : {}),
  updateRoles: (id, roles) => api.put(`/users/${id}/roles`, { roles }),
};

export const rolesApi = {
  getRoles: () => api.get('/roles'),
  getPermissions: () => api.get('/roles/permissions'),
  createRole: (roleData) => api.post('/roles', roleData),
};

export const incidentsApi = {
  getIncidents: (params) => api.get('/incidents', { params }),
  getIncident: (id) => api.get(`/incidents/${id}`),
  getSummary: () => api.get('/incidents/summary'),
  createIncident: (data) => api.post('/incidents', data),
  updateStatus: (id, status) => api.put(`/incidents/${id}/status`, { status }),
  assignIncident: (id, assignedTo) => api.put(`/incidents/${id}/assign`, { assignedTo }),
  appendNote: (id, note) => api.post(`/incidents/${id}/notes`, { note }),
};

export const chatApi = {
  query: (query) => api.post('/chat', { query }),
};

export default api;
