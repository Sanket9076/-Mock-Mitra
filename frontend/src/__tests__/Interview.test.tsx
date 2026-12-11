import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { vi } from 'vitest';
import { Interview } from '../Components/Interview';
import SpeechRecognition from 'react-speech-recognition';
import * as interviewApi from '../api/interview';
import * as analyticsApi from '../api/analytics';
import * as resumeApi from '../api/resume';

const speechState = {
  transcript: '',
  listening: false,
  browserSupportsSpeechRecognition: true
};

const resetTranscriptMock = vi.fn(() => {
  speechState.transcript = '';
});

vi.mock('react-speech-recognition', () => ({
  default: {
    startListening: vi.fn(() => {
      speechState.listening = true;
    }),
    stopListening: vi.fn(() => {
      speechState.listening = false;
    }),
    abortListening: vi.fn(() => {
      speechState.listening = false;
    })
  },
  useSpeechRecognition: () => ({
    transcript: speechState.transcript,
    listening: speechState.listening,
    browserSupportsSpeechRecognition: speechState.browserSupportsSpeechRecognition,
    resetTranscript: resetTranscriptMock
  })
}));

vi.mock('react-webcam', () => ({
  default: () => <div data-testid="mock-webcam" />
}));

vi.mock('../Components/CodingRoundPanel', () => ({
  CodingRoundPanel: ({ onBackToQna, onCompleteAndFinish }: any) => (
    <div data-testid="mock-coding-panel">
      <button type="button" onClick={onBackToQna}>Back to QnA</button>
      <button
        type="button"
        onClick={() =>
          onCompleteAndFinish({
            problemId: 'two-sum',
            problemTitle: 'Two Sum',
            language: 'java',
            languageId: 62,
            sourceCode: 'class Solution {}',
            passedCount: 3,
            totalCount: 3,
            avgRuntimeMs: 14,
            testResults: []
          })
        }
      >
        Finish Coding Round
      </button>
    </div>
  )
}));

vi.mock('../api/interview', () => ({
  generateQuestion: vi.fn(),
  submitAndAnalyze: vi.fn()
}));

vi.mock('../api/analytics', () => ({
  downloadInterviewPdf: vi.fn()
}));

vi.mock('../api/resume', () => ({
  getCachedResumeProfile: vi.fn(() => null),
  getResumeStatus: vi.fn(async () => ({ hasResume: false })),
  clearCachedResumeProfile: vi.fn()
}));

describe('Interview Flow Component', () => {
  beforeEach(() => {
    localStorage.clear();
    localStorage.setItem('mock_mitra_token', 'jwt-token');
    speechState.transcript = '';
    speechState.listening = false;
    speechState.browserSupportsSpeechRecognition = true;
    vi.clearAllMocks();
  });

  test('loads initial question, advances to next question on answer submit, and completes session with report', async () => {
    vi.mocked(interviewApi.generateQuestion)
      .mockResolvedValueOnce({
        section: 'Technical',
        difficulty: 'Easy',
        question: 'What is the difference between HashMap and Hashtable?'
      })
      .mockResolvedValueOnce({
        section: 'Technical',
        difficulty: 'Easy',
        question: 'Explain Java Virtual Machine class loading.'
      });

    vi.mocked(interviewApi.submitAndAnalyze).mockResolvedValueOnce({
      overall_score: 86,
      metrics: {
        communication: 84,
        technical_depth: 88,
        correctness: 86,
        confidence: 85,
        overall: 86
      },
      section_analysis: [
        { section_name: 'Technical', score: 86, comments: 'Clear concurrency explanation.' }
      ],
      question_feedback: [
        {
          question: 'What is the difference between HashMap and Hashtable?',
          score: 86,
          strengths: ['Identified synchronization differences'],
          weaknesses: ['Could compare null keys'],
          ideal_answer_summary: 'HashMap is non-synchronized and permits one null key; Hashtable is legacy synchronized.'
        }
      ],
      weak_areas: ['Null handling nuances'],
      improvement_plan: ['Compare ConcurrentHashMap partitioning'],
      personalized_tips: ['State time complexity upfront'],
      interview_id: 'int-99'
    });

    vi.mocked(analyticsApi.downloadInterviewPdf).mockResolvedValueOnce(undefined);

    const { rerender } = render(
      <MemoryRouter initialEntries={['/interview/java']}>
        <Routes>
          <Route path="/interview/:techStack" element={<Interview />} />
          <Route path="/dashboard" element={<div>Dashboard Page</div>} />
        </Routes>
      </MemoryRouter>
    );

    // 1. Initial question loads for Channel 1
    await waitFor(() => {
      expect(interviewApi.generateQuestion).toHaveBeenCalledWith(
        'java',
        'Technical',
        'Easy',
        [],
        undefined,
        undefined,
        undefined
      );
    });
    expect(await screen.findByText(/Channel 1 \/\/ Technical Phase/i)).toBeInTheDocument();

    // 2. Simulate candidate speaking via Web Speech hook and re-rendering with updated transcript
    fireEvent.click(screen.getByRole('button', { name: /Start microphone recording/i }));
    expect(SpeechRecognition.startListening).toHaveBeenCalled();

    speechState.transcript = 'HashMap is not synchronized and allows a null key while Hashtable is synchronized.';
    rerender(
      <MemoryRouter initialEntries={['/interview/java']}>
        <Routes>
          <Route path="/interview/:techStack" element={<Interview />} />
          <Route path="/dashboard" element={<div>Dashboard Page</div>} />
        </Routes>
      </MemoryRouter>
    );

    const nextBtn = screen.getByRole('button', { name: /Submit answer and load next question/i });
    expect(nextBtn).toBeEnabled();
    fireEvent.click(nextBtn);

    // 3. Second question fetches with first question & lastAnswer passed cleanly
    await waitFor(() => {
      expect(interviewApi.generateQuestion).toHaveBeenNthCalledWith(
        2,
        'java',
        'Technical',
        'Easy',
        ['What is the difference between HashMap and Hashtable?'],
        'HashMap is not synchronized and allows a null key while Hashtable is synchronized.',
        undefined,
        undefined
      );
    });
    expect(await screen.findByText(/Channel 2 \/\/ Technical Phase/i)).toBeInTheDocument();
    expect(resetTranscriptMock).toHaveBeenCalled();

    // 4. Switch to Coding Round and finish interview
    fireEvent.click(screen.getByRole('button', { name: /Coding Round/i }));
    expect(await screen.findByTestId('mock-coding-panel')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Finish Coding Round/i }));

    await waitFor(() => {
      expect(interviewApi.submitAndAnalyze).toHaveBeenCalledWith(
        'java',
        [
          {
            question: 'What is the difference between HashMap and Hashtable?',
            answer: 'HashMap is not synchronized and allows a null key while Hashtable is synchronized.',
            feedback: null
          }
        ],
        expect.objectContaining({
          problemId: 'two-sum',
          language: 'java',
          passedCount: 3
        })
      );
    });

    // 5. Final report overlay renders with score, PDF download, and dashboard navigation
    expect(await screen.findByText('Performance')).toBeInTheDocument();
    expect(screen.getByText('Per-Question Feedback')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Download PDF Report/i }));
    await waitFor(() => {
      expect(analyticsApi.downloadInterviewPdf).toHaveBeenCalledWith('int-99');
    });

    fireEvent.click(screen.getByRole('button', { name: /Return to Dashboard/i }));
    expect(await screen.findByText('Dashboard Page')).toBeInTheDocument();
  });

  test('redirects to /interviews?openResume=1 when Resume track has no uploaded resume', async () => {
    vi.mocked(resumeApi.getResumeStatus).mockResolvedValueOnce({ hasResume: false });

    render(
      <MemoryRouter initialEntries={['/interview/resume']}>
        <Routes>
          <Route path="/interview/:techStack" element={<Interview />} />
          <Route path="/interviews" element={<div>Select Track Modal Page</div>} />
        </Routes>
      </MemoryRouter>
    );

    expect(await screen.findByText('Select Track Modal Page')).toBeInTheDocument();
  });
});
