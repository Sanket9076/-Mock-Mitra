import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { vi } from 'vitest';
import { Chatbot } from '../Components/Chatbot';
import http from '../api/http';

vi.mock('../api/http', () => ({
  __esModule: true,
  default: {
    post: vi.fn()
  },
  extractApiError: (err: any, fallback: string) =>
    err?.response?.data?.error || fallback
}));

describe('Chatbot Component', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  test('opens assistant panel, sends prompt, and renders formatted AI response', async () => {
    vi.mocked(http.post).mockResolvedValueOnce({
      data: '**Tip:** Use a hash map to achieve O(n) lookup time.'
    } as any);

    render(<Chatbot />);

    fireEvent.click(screen.getAllByRole('button')[0]);
    const input = screen.getByPlaceholderText(/Ask anything/i);
    fireEvent.change(input, { target: { value: 'How do I optimize Two Sum?' } });
    fireEvent.submit(input.closest('form')!);

    expect(screen.getByText('How do I optimize Two Sum?')).toBeInTheDocument();
    await waitFor(() => {
      const strong = screen.getByText('Tip:');
      expect(strong.tagName).toBe('STRONG');
      expect(screen.getByText(/Use a hash map to achieve O\(n\) lookup time\./i)).toBeInTheDocument();
    });
  });

  test('surfaces HTTP 429 rate-limit error message clearly in chat', async () => {
    vi.mocked(http.post).mockRejectedValueOnce({
      response: {
        status: 429,
        data: { error: 'Too many AI requests. Please wait 25 seconds before trying again.' }
      }
    });

    render(<Chatbot />);
    fireEvent.click(screen.getAllByRole('button')[0]);
    const input = screen.getByPlaceholderText(/Ask anything/i);
    fireEvent.change(input, { target: { value: 'Hi' } });
    fireEvent.submit(input.closest('form')!);

    await waitFor(() => {
      expect(
        screen.getByText(/Too many AI requests\. Please wait 25 seconds/i)
      ).toBeInTheDocument();
    });
  });
});
