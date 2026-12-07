import http from './http';
import { API_ENDPOINTS } from './config';

const RESUME_SESSION_KEY = 'mock_mitra_resume_profile';

export interface ResumeProject {
  name: string;
  summary: string;
  tech_stack: string[];
}

export interface ResumeProfile {
  hasResume: boolean;
  fileName?: string;
  targetTrack?: string;
  skills?: string[];
  projects?: ResumeProject[];
  experienceSummary?: string;
  uploadedAt?: string;
  expiresAt?: string;
  degraded?: boolean;
}

export const getCachedResumeProfile = (): ResumeProfile | null => {
  try {
    const raw = sessionStorage.getItem(RESUME_SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as ResumeProfile;
    if (!parsed?.hasResume) return null;
    if (parsed.expiresAt && Date.now() > new Date(parsed.expiresAt).getTime()) {
      sessionStorage.removeItem(RESUME_SESSION_KEY);
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
};

export const clearCachedResumeProfile = () => {
  sessionStorage.removeItem(RESUME_SESSION_KEY);
};

export const uploadResume = async (file: File, targetTrack?: string): Promise<ResumeProfile> => {
  const formData = new FormData();
  formData.append('file', file);
  if (targetTrack && targetTrack.trim()) {
    formData.append('targetTrack', targetTrack.trim());
  }

  const response = await http.post<ResumeProfile>(`${API_ENDPOINTS.resume}/upload`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' }
  });
  if (response.data?.hasResume) {
    sessionStorage.setItem(RESUME_SESSION_KEY, JSON.stringify(response.data));
  }
  return response.data;
};

export const getResumeStatus = async (): Promise<ResumeProfile> => {
  const response = await http.get<ResumeProfile>(`${API_ENDPOINTS.resume}/status`);
  if (response.data?.hasResume) {
    sessionStorage.setItem(RESUME_SESSION_KEY, JSON.stringify(response.data));
  }
  return response.data;
};

export const deleteResume = async (): Promise<{ deleted: boolean; message: string }> => {
  try {
    const response = await http.delete<{ deleted: boolean; message: string }>(API_ENDPOINTS.resume);
    return response.data;
  } finally {
    clearCachedResumeProfile();
  }
};
