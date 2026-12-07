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

export function extractApiError(error: any, fallback: string): string {
  const status = error?.response?.status;
  const data = error?.response?.data;
  const serverMessage =
    typeof data === 'string' && data.trim().length > 0
      ? data.trim()
      : (data?.error || data?.message || '').trim();

  if (status === 429) {
    const retryAfter = data?.retryAfterSeconds || error?.response?.headers?.['retry-after'];
    if (serverMessage) return serverMessage;
    return retryAfter
      ? `Rate limit reached. Please wait ${retryAfter} seconds before trying again.`
      : 'Too many AI requests. Please wait a moment and try again.';
  }

  if (status === 503) {
    return serverMessage || 'AI service is temporarily busy or unavailable. Please try again shortly.';
  }

  if (error?.code === 'ECONNABORTED' || !error?.response) {
    return 'Request timed out or server unreachable. Please check your connection and retry.';
  }

  return serverMessage || fallback;
}

export default http;
