import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { vi } from 'vitest';
import { CodingRoundPanel } from '../Components/CodingRoundPanel';
import * as codingApi from '../api/coding';

vi.mock('@monaco-editor/react', () => ({
  __esModule: true,
  default: ({ value, onChange, language }: any) => (
    <textarea
      aria-label={`Code editor (${language})`}
      value={value}
      onChange={(e) => onChange?.(e.target.value)}
    />
  )
}));

vi.mock('../api/coding', () => ({
  getCodingProblems: vi.fn(),
  runCodingSubmission: vi.fn()
}));

describe('CodingRoundPanel Component', () => {
  const sampleProblem = {
    id: 'mern-two-sum',
    track: 'mern',
    title: 'Two Sum Indices',
    difficulty: 'Easy',
    description: 'Find two indices adding to target.',
    examples: [{ input: '2 7 11 15\n9', output: '0 1', explanation: '2 + 7 = 9.' }],
    starterCode: {
      javascript: 'console.log("0 1");',
      python: 'print("0 1")',
      java: 'public class Main {}'
    },
    testCases: [
      { id: 1, hidden: false, stdin: '2 7\n9', expectedOutput: '0 1' },
      { id: 2, hidden: false, stdin: '3 3\n6', expectedOutput: '0 1' }
    ]
  };

  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(codingApi.getCodingProblems).mockResolvedValue([sampleProblem]);
  });

  test('loads curated problems, executes sandbox run, and renders per-case results', async () => {
    vi.mocked(codingApi.runCodingSubmission).mockResolvedValueOnce({
      problemId: 'mern-two-sum',
      problemTitle: 'Two Sum Indices',
      language: 'python',
      passedCount: 2,
      totalCount: 2,
      allPassed: true,
      avgRuntimeMs: 18,
      testResults: [
        { testCaseId: 1, hidden: false, passed: true, statusId: 3, statusDescription: 'Accepted', stdin: '2 7', expectedOutput: '0 1', actualOutput: '0 1', runtimeMs: 16 },
        { testCaseId: 2, hidden: false, passed: true, statusId: 3, statusDescription: 'Accepted', stdin: '3 3', expectedOutput: '0 1', actualOutput: '0 1', runtimeMs: 20 }
      ]
    });

    const onCompleteAndFinish = vi.fn();
    render(
      <CodingRoundPanel
        track="mern"
        savedSubmission={null}
        onSaveSubmission={vi.fn()}
        onBackToQna={vi.fn()}
        onCompleteAndFinish={onCompleteAndFinish}
      />
    );

    expect(await screen.findByText('Two Sum Indices')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Language/i), { target: { value: 'python' } });
    fireEvent.click(screen.getByRole('button', { name: /Run code against Judge0/i }));

    await waitFor(() => {
      expect(codingApi.runCodingSubmission).toHaveBeenCalledWith('mern-two-sum', 'python', 'print("0 1")');
      expect(screen.getByText(/Test Results: 2\/2 Passed/i)).toBeInTheDocument();
      expect(screen.getByText(/Avg runtime: 18 ms/i)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Submit & Generate Final Report/i }));
    expect(onCompleteAndFinish).toHaveBeenCalledWith(expect.objectContaining({
      problemId: 'mern-two-sum',
      language: 'python',
      passedCount: 2,
      totalCount: 2,
      avgRuntimeMs: 18
    }));
  });
});
