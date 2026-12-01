// Centralized API configuration
// In production (Docker), the frontend is served via Nginx which proxies /api, /users, /bot, and /questions to the Spring Boot backend.
// In development, the Spring Boot API runs on localhost:8080 by default.

const isProduction = process.env.NODE_ENV === 'production';

// When in production, use relative paths so the Nginx reverse proxy handles routing.
// When in development, target localhost:8080 (or REACT_APP_API_URL).
export const API_BASE_URL = isProduction 
    ? '' 
    : (process.env.REACT_APP_API_URL || 'http://localhost:8080');

export const API_ENDPOINTS = {
    interview: `${API_BASE_URL}/api/interview`,
    users: `${API_BASE_URL}/users`,
    bot: `${API_BASE_URL}/bot`
};
