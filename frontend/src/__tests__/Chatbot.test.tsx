import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { Chatbot } from '../Components/Chatbot';
import http from '../api/http';

jest.mock('../api/http', () => ({
  __esModule: true,
  default: {
    post: jest.fn()
  },
  extractApiError: (err: any, fallback: string) =>
    err?.response?.data?.error || fallback
}));

describe('Chatbot Component', () => {
  beforeEach(() => {
    jest.clearAllMocks();
  });

  test('opens assistant panel, sends prompt, and renders AI response', async () => {
    (http.post as jest.Mock).mockResolvedValueOnce({
      data: 'Use a hash map to achieve O(n) lookup time.'
    });

    render(<Chatbot />);

    fireEvent.click(screen.getAllByRole('button')[0]);
    const input = screen.getByPlaceholderText(/Ask anything/i);
    fireEvent.change(input, { target: { value: 'How do I optimize Two Sum?' } });
    fireEvent.submit(input.closest('form')!);

    expect(screen.getByText('How do I optimize Two Sum?')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByText('Use a hash map to achieve O(n) lookup time.')).toBeInTheDocument();
    });
  });

  test('surfaces HTTP 429 rate-limit error message clearly in chat', async () => {
    (http.post as jest.Mock).mockRejectedValueOnce({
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
