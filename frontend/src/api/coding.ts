import http from './http';
import { API_ENDPOINTS } from './config';

export interface CodingExample {
  input: string;
  output: string;
  explanation: string;
}

export interface CodingTestCase {
  id: number;
  hidden: boolean;
  stdin: string;
  expectedOutput: string;
}

export interface CodingProblem {
  id: string;
  track: string;
  title: string;
  difficulty: string;
  description: string;
  examples: CodingExample[];
  starterCode: Record<string, string>;
  testCases: CodingTestCase[];
}

export interface CodingTestResult {
  testCaseId: number;
  hidden: boolean;
  passed: boolean;
  statusId: number;
  statusDescription: string;
  stdin: string;
  expectedOutput: string;
  actualOutput: string;
  stderr?: string;
  compileOutput?: string;
  runtimeMs: number;
  memoryKb?: number | null;
}

export interface CodingRunResponse {
  problemId: string;
  problemTitle: string;
  language: string;
  passedCount: number;
  totalCount: number;
  allPassed: boolean;
  avgRuntimeMs: number;
  testResults: CodingTestResult[];
}

export interface CodingSubmissionPayload {
  problemId: string;
  problemTitle: string;
  language: string;
  sourceCode: string;
  passedCount: number;
  totalCount: number;
  avgRuntimeMs: number;
  testResults: CodingTestResult[];
}

export interface CodingReviewObj {
  problem_title: string;
  language: string;
  passed_tests: number;
  total_tests: number;
  avg_runtime_ms: number;
  code_correctness: number;
  approach_quality: number;
  style_score: number;
  time_complexity: string;
  space_complexity: string;
  complexity_review: string;
  style_feedback?: string[];
  strengths?: string[];
  improvements?: string[];
  review_summary: string;
  degraded?: boolean;
}

export const getCodingProblems = async (track: string): Promise<CodingProblem[]> => {
  const response = await http.get<CodingProblem[]>(`${API_ENDPOINTS.coding}/problems`, {
    params: { track }
  });
  return response.data;
};

export const runCodingSubmission = async (
  problemId: string,
  language: string,
  sourceCode: string
): Promise<CodingRunResponse> => {
  const response = await http.post<CodingRunResponse>(`${API_ENDPOINTS.coding}/run`, {
    problemId,
    language,
    sourceCode
  });
  return response.data;
};
