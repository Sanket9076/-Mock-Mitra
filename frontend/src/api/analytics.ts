import http from './http';
import { API_ENDPOINTS } from './config';

export interface ScoreTrendPoint {
  session: string;
  techStack: string;
  score: number;
  communication: number;
  technicalDepth: number;
  correctness: number;
  confidence: number;
  codingScore?: number;
  date: string;
}

export interface SkillRadarPoint {
  skill: string;
  score: number;
  fullMark: number;
}

export interface WeakTopicItem {
  topic: string;
  count: number;
}

export interface RecommendedTopicItem {
  title: string;
  reason: string;
  priority: string;
  suggestedTrack: string;
}

export interface TrackBreakdownItem {
  track: string;
  sessions: number;
  avgScore: number;
  bestScore: number;
}

export interface AnalyticsSummary {
  totalSessions: number;
  averageScore: number;
  bestScore: number;
  latestDelta: number;
  tracksPracticed: number;
}

export interface UserAnalyticsResponse {
  username: string;
  summary: AnalyticsSummary;
  score_trends: ScoreTrendPoint[];
  skill_radar: SkillRadarPoint[];
  weak_topics: WeakTopicItem[];
  track_breakdown: TrackBreakdownItem[];
  recommended_topics: RecommendedTopicItem[];
}

export const getUserAnalytics = async (username: string): Promise<UserAnalyticsResponse> => {
  const response = await http.get<UserAnalyticsResponse>(`${API_ENDPOINTS.analytics}/${encodeURIComponent(username)}`);
  return response.data;
};

export const downloadInterviewPdf = async (interviewId: string): Promise<void> => {
  const response = await http.get(`${API_ENDPOINTS.interview}/${encodeURIComponent(interviewId)}/report.pdf`, {
    responseType: 'blob'
  });
  const blob = new Blob([response.data], { type: 'application/pdf' });
  const url = window.URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.setAttribute('download', `mock-mitra-report-${interviewId}.pdf`);
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.URL.revokeObjectURL(url);
};
