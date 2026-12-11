import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { vi } from 'vitest';
import { Dashboard } from '../Pages/Dashboard';
import * as interviewApi from '../api/interview';
import * as analyticsApi from '../api/analytics';

vi.mock('../api/interview', () => ({
  getInterviewHistory: vi.fn()
}));

vi.mock('../api/analytics', () => ({
  getUserAnalytics: vi.fn(),
  downloadInterviewPdf: vi.fn()
}));

vi.mock('recharts', async () => {
  const Original = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...Original,
    ResponsiveContainer: ({ children }: any) => <div data-testid="recharts-container">{children}</div>
  };
});

describe('Dashboard Page', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.clearAllMocks();
  });

  test('redirects unauthenticated users to login', async () => {
    render(
      <MemoryRouter initialEntries={['/dashboard']}>
        <Routes>
          <Route path="/dashboard" element={<Dashboard />} />
          <Route path="/login" element={<div>Login Gate</div>} />
        </Routes>
      </MemoryRouter>
    );

    expect(await screen.findByText('Login Gate')).toBeInTheDocument();
  });

  test('renders empty state when user has no recorded sessions', async () => {
    localStorage.setItem('mock_mitra_token', 'jwt-token');
    localStorage.setItem('mock_mitra_user', 'Sanket');
    vi.mocked(interviewApi.getInterviewHistory).mockResolvedValueOnce([]);
    vi.mocked(analyticsApi.getUserAnalytics).mockResolvedValueOnce(null as any);

    render(
      <MemoryRouter>
        <Dashboard />
      </MemoryRouter>
    );

    expect(await screen.findByText('No sessions recorded yet')).toBeInTheDocument();
    expect(screen.getByText('Sanket')).toBeInTheDocument();
  });

  test('loads history and analytics, inspects a session report, and downloads PDF', async () => {
    localStorage.setItem('mock_mitra_token', 'jwt-token');
    localStorage.setItem('mock_mitra_user', 'Sanket');

    vi.mocked(interviewApi.getInterviewHistory).mockResolvedValueOnce([
      {
        _id: '65f000000000000000000123',
        techStack: 'java',
        date: '2026-12-08T10:00:00Z',
        overallScore: 88,
        qnaHistory: [
          {
            question: 'How does ConcurrentHashMap achieve thread safety?',
            answer: 'Segment / bucket-level CAS and synchronized bin heads.',
            score: 88,
            topic_to_study: 'Java Concurrency'
          }
        ],
        finalReport: {
          overall_score: 88,
          metrics: {
            communication: 86,
            technical_depth: 90,
            correctness: 88,
            confidence: 85
          },
          section_analysis: [
            { section_name: 'Technical', score: 88, comments: 'Strong concurrency fundamentals.' }
          ],
          question_feedback: [
            {
              question: 'How does ConcurrentHashMap achieve thread safety?',
              score: 88,
              strengths: ['Mentioned CAS and bucket locking'],
              weaknesses: ['Could cover sizeCtl resizing'],
              ideal_answer_summary: 'Java 8 uses CAS for empty bins and synchronized on bin heads.'
            }
          ],
          coding_review: {
            problem_title: 'Two Sum',
            language: 'java',
            passed_tests: 5,
            total_tests: 5,
            avg_runtime_ms: 12,
            code_correctness: 95,
            approach_quality: 92,
            time_complexity: 'O(n)',
            space_complexity: 'O(n)',
            review_summary: 'Optimal hash map single-pass lookup.'
          },
          weak_areas: ['Concurrent resizing internals'],
          improvement_plan: ['Trace transfer() in OpenJDK ConcurrentHashMap']
        }
      }
    ]);

    vi.mocked(analyticsApi.getUserAnalytics).mockResolvedValueOnce({
      username: 'Sanket',
      summary: {
        totalSessions: 1,
        averageScore: 88,
        bestScore: 88,
        latestDelta: 0,
        tracksPracticed: 1
      },
      score_trends: [
        { session: 'S1', techStack: 'java', score: 88, communication: 86, technicalDepth: 90, correctness: 88, confidence: 85, date: 'Dec 08' }
      ],
      skill_radar: [
        { skill: 'Communication', score: 86, fullMark: 100 }
      ],
      weak_topics: [{ topic: 'Concurrent resizing internals', count: 1 }],
      track_breakdown: [{ track: 'java', sessions: 1, avgScore: 88, bestScore: 88 }],
      recommended_topics: []
    });

    vi.mocked(analyticsApi.downloadInterviewPdf).mockResolvedValueOnce(undefined);

    render(
      <MemoryRouter>
        <Dashboard />
      </MemoryRouter>
    );

    // Initially renders analytics overview plus sidebar session card
    expect(await screen.findByText('Score Trends Over Sessions')).toBeInTheDocument();
    expect(screen.getAllByText('java').length).toBeGreaterThanOrEqual(1);

    // Click session card in sidebar to view detailed executive report
    fireEvent.click(screen.getByText('java'));

    expect(await screen.findByText('Executive Summary')).toBeInTheDocument();
    expect(screen.getByText(/Coding Round: Two Sum \(java\)/i)).toBeInTheDocument();
    expect(screen.getByText('How does ConcurrentHashMap achieve thread safety?')).toBeInTheDocument();
    expect(screen.getByText(/Mentioned CAS and bucket locking/i)).toBeInTheDocument();
    expect(screen.getByText('Concurrent resizing internals')).toBeInTheDocument();

    // Download PDF button invokes downloadInterviewPdf with session ID
    fireEvent.click(screen.getByRole('button', { name: /Download PDF Report/i }));
    await waitFor(() => {
      expect(analyticsApi.downloadInterviewPdf).toHaveBeenCalledWith('65f000000000000000000123');
    });

    // Return to analytics overview
    fireEvent.click(screen.getByRole('button', { name: /Progress Analytics Overview/i }));
    expect(await screen.findByText('Score Trends Over Sessions')).toBeInTheDocument();
  });
});
