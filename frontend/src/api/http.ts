import axios from 'axios';
import { API_BASE_URL } from './config';

export type ServerStatusState = 'idle' | 'waking' | 'ready';

export interface ServerStatusSnapshot {
  status: ServerStatusState;
  startedAt: number | null;
}

type StatusListener = (snapshot: ServerStatusSnapshot) => void;

const listeners = new Set<StatusListener>();
let currentSnapshot: ServerStatusSnapshot = { status: 'idle', startedAt: null };
let activeSlowRequests = 0;
const requestTimers = new WeakMap<object, ReturnType<typeof setTimeout>>();

const emitStatus = (next: ServerStatusSnapshot) => {
  currentSnapshot = next;
  listeners.forEach((fn) => fn(currentSnapshot));
};

export const subscribeServerStatus = (listener: StatusListener): (() => void) => {
  listeners.add(listener);
  listener(currentSnapshot);
  return () => {
    listeners.delete(listener);
  };
};

const clearRequestWakeTimer = (config: any) => {
  if (!config) return;
  const timer = requestTimers.get(config);
  if (timer) {
    clearTimeout(timer);
    requestTimers.delete(config);
  }
  if (config._markedWaking) {
    config._markedWaking = false;
    activeSlowRequests = Math.max(0, activeSlowRequests - 1);
  }
};

export const warmUpServer = async (): Promise<void> => {
  try {
    await http.get(`${API_BASE_URL}/api/health`, { timeout: 55000 });
  } catch {
    // Non-blocking warmup check; UI surfaces waking status when requests are slow
  }
};

const http = axios.create();

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('mock_mitra_token');
  if (token) {
    config.headers = config.headers || {};
    config.headers.Authorization = `Bearer ${token}`;
  }

  // Flag slow requests (>2.5s) as a potential Render free-tier cold start
  const timer = setTimeout(() => {
    (config as any)._markedWaking = true;
    activeSlowRequests += 1;
    if (currentSnapshot.status !== 'waking') {
      emitStatus({ status: 'waking', startedAt: Date.now() });
    }
  }, 2500);
  requestTimers.set(config, timer);

  return config;
});

http.interceptors.response.use(
  (response) => {
    clearRequestWakeTimer(response.config);
    if (currentSnapshot.status !== 'ready' && activeSlowRequests === 0) {
      emitStatus({ status: 'ready', startedAt: null });
    }
    return response;
  },
  (error) => {
    clearRequestWakeTimer(error?.config);
    const status = error?.response?.status;
    const url = error?.config?.url || '';

    // If Render proxy returns 502/503/504 or times out during spin-up, keep/show waking hint cleanly
    if (status === 502 || status === 504 || error?.code === 'ECONNABORTED') {
      emitStatus({ status: 'waking', startedAt: currentSnapshot.startedAt ?? Date.now() });
    } else if (error?.response && activeSlowRequests === 0) {
      emitStatus({ status: 'ready', startedAt: null });
    }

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

  if (status === 502 || status === 504) {
    return 'The server is waking up from inactivity (Render free-tier cold start). Please retry in a few seconds.';
  }

  if (status === 503) {
    return serverMessage || 'AI service is temporarily busy or unavailable. Please try again shortly.';
  }

  if (error?.code === 'ECONNABORTED' || !error?.response) {
    return 'Waking up the server or waiting on network response — please wait a few seconds and retry.';
  }

  return serverMessage || fallback;
}

export default http;
