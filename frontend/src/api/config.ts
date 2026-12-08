// Centralized API configuration
// - Vercel / decoupled hosting: set REACT_APP_API_URL to your Render backend URL (e.g. https://mock-mitra-api.onrender.com).
// - Docker / Nginx: leave REACT_APP_API_URL unset in production so relative paths are proxied by Nginx.
// - Local development: defaults to http://localhost:8080.

const isProduction = process.env.NODE_ENV === 'production';
const configuredApiUrl = process.env.REACT_APP_API_URL?.trim().replace(/\/+$/, '');

export const API_BASE_URL = configuredApiUrl
    ? configuredApiUrl
    : (isProduction ? '' : 'http://localhost:8080');

export const API_ENDPOINTS = {
    interview: `${API_BASE_URL}/api/interview`,
    resume: `${API_BASE_URL}/api/resume`,
    coding: `${API_BASE_URL}/api/coding`,
    analytics: `${API_BASE_URL}/api/analytics`,
    users: `${API_BASE_URL}/users`,
    bot: `${API_BASE_URL}/bot`
};
