import http from './http';
import { API_ENDPOINTS } from './config';

const BASE_URL = API_ENDPOINTS.interview;

export const generateQuestion = async (
  techStack: string,
  section: string,
  difficulty: string,
  history: string[],
  lastAnswer?: string,
  focusTrack?: string,
  resumeContext?: any
) => {
  const response = await http.post(`${BASE_URL}/generate-question`, {
    techStack,
    section,
    difficulty,
    history,
    lastAnswer,
    focusTrack,
    resumeContext
  });
  return response.data;
};

export const submitAndAnalyze = async (
  username: string,
  techStack: string,
  qnaHistory: any[],
  codingSubmission?: any
) => {
  const response = await http.post(`${BASE_URL}/submit-and-analyze`, {
    username,
    techStack,
    qnaHistory,
    codingSubmission
  });
  return response.data;
};

export const getInterviewHistory = async (username: string) => {
    const response = await http.get(`${BASE_URL}/history/${username}`);
    return response.data;
};
