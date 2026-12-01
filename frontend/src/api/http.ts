import axios from 'axios';

const http = axios.create();

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('mock_mitra_token');
  if (token) {
    config.headers = config.headers || {};
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

http.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error?.response?.status;
    const url = error?.config?.url || '';
    if (status === 401 && !url.includes('/users/login') && !url.includes('/users/register')) {
      localStorage.removeItem('mock_mitra_token');
      localStorage.removeItem('mock_mitra_user');
      if (window.location.pathname !== '/login') {
        window.location.href = '/login';
      }
    }
    return Promise.reject(error);
  }
);

export default http;
