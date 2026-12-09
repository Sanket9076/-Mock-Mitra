import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';
import { InterviewTypes } from '../Components/InterviewTypes';
import * as resumeApi from '../api/resume';

vi.mock('../api/resume', () => ({
  getCachedResumeProfile: vi.fn(() => null),
  getResumeStatus: vi.fn(async () => ({ hasResume: false })),
  uploadResume: vi.fn(),
  deleteResume: vi.fn()
}));

describe('InterviewTypes & Resume Interview Track', () => {
  beforeEach(() => {
    localStorage.setItem('mock_mitra_token', 'valid-token');
    vi.clearAllMocks();
  });

  test('renders core tracks plus Resume Interview and handles PDF upload and delete', async () => {
    vi.mocked(resumeApi.uploadResume).mockResolvedValueOnce({
      hasResume: true,
      fileName: 'sanket_cv.pdf',
      targetTrack: 'java',
      skills: ['Java', 'Spring Boot', 'MongoDB'],
      projects: [{ name: 'Mock Mitra', summary: 'AI mock interview platform.', tech_stack: ['React', 'Java'] }],
      experienceSummary: 'Full-stack engineer.'
    });
    vi.mocked(resumeApi.deleteResume).mockResolvedValueOnce({
      deleted: true,
      message: 'Resume data deleted.'
    });

    const { container } = render(
      <MemoryRouter>
        <InterviewTypes />
      </MemoryRouter>
    );

    expect(screen.getByText('MERN Stack')).toBeInTheDocument();
    expect(screen.getByText('Backend Engineering')).toBeInTheDocument();
    expect(screen.getByText('Java Enterprise')).toBeInTheDocument();
    expect(screen.getByText('Data Analysis')).toBeInTheDocument();
    expect(screen.getByText('All Tracks')).toBeInTheDocument();
    expect(screen.getByText('Resume Interview')).toBeInTheDocument();

    fireEvent.click(screen.getByText('Resume Interview'));
    expect(await screen.findByRole('dialog')).toBeInTheDocument();

    const fileInput = container.querySelector('input[type="file"]') as HTMLInputElement;
    expect(fileInput).toBeTruthy();

    // Reject non-PDF client-side
    const txtFile = new File(['hello'], 'notes.txt', { type: 'text/plain' });
    fireEvent.change(fileInput, { target: { files: [txtFile] } });
    expect(await screen.findByRole('alert')).toHaveTextContent(/Only PDF files/i);

    // Upload valid PDF
    const pdfFile = new File(['%PDF-1.4 content'], 'sanket_cv.pdf', { type: 'application/pdf' });
    fireEvent.change(fileInput, { target: { files: [pdfFile] } });

    await waitFor(() => {
      expect(resumeApi.uploadResume).toHaveBeenCalledWith(pdfFile, 'auto');
      expect(screen.getByText('Spring Boot')).toBeInTheDocument();
      expect(screen.getByText('Mock Mitra')).toBeInTheDocument();
    });

    // Delete uploaded resume data
    fireEvent.click(screen.getByRole('button', { name: /Delete Resume/i }));
    await waitFor(() => {
      expect(resumeApi.deleteResume).toHaveBeenCalled();
      expect(screen.queryByText('Spring Boot')).not.toBeInTheDocument();
    });
  });
});
