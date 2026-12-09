import React from 'react';
import { render, screen, act, fireEvent } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';
import { NavBar } from './Components/NavBar';
import { ServerWakeupBanner } from './Components/ServerWakeupBanner';

let mockListeners: Array<(state: any) => void> = [];

vi.mock('./api/http', () => ({
  __esModule: true,
  default: { get: vi.fn(), post: vi.fn(), delete: vi.fn() },
  subscribeServerStatus: (mockFn: any) => {
    mockListeners.push(mockFn);
    mockFn({ status: 'idle', startedAt: null });
    return () => {
      mockListeners = mockListeners.filter((l) => l !== mockFn);
    };
  },
  __emitStatus: (mockSnap: any) => mockListeners.forEach((mockFn) => mockFn(mockSnap)),
  warmUpServer: vi.fn(),
  extractApiError: (_e: any, fallback: string) => fallback
}));

describe('Navigation and Cold-Start Banner', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  test('NavBar displays Login and Get Started for guests and username + Logout when authenticated', () => {
    const guestView = render(
      <MemoryRouter>
        <NavBar />
      </MemoryRouter>
    );

    expect(screen.getByText('Login')).toBeInTheDocument();
    expect(screen.getByText('Get Started')).toBeInTheDocument();
    guestView.unmount();

    localStorage.setItem('mock_mitra_token', 'jwt-token-123');
    localStorage.setItem('mock_mitra_user', 'Sanket Kesharwani');

    render(
      <MemoryRouter initialEntries={['/dashboard']}>
        <NavBar />
      </MemoryRouter>
    );

    expect(screen.getByText('Sanket')).toBeInTheDocument();
    expect(screen.getByText('Dashboard')).toBeInTheDocument();
    expect(screen.getByText('Logout')).toBeInTheDocument();
  });

  test('ServerWakeupBanner displays cold-start notice while waking and can be dismissed', async () => {
    const httpMod: any = await import('./api/http');
    render(<ServerWakeupBanner />);

    expect(screen.queryByRole('status')).not.toBeInTheDocument();

    act(() => {
      httpMod.__emitStatus({ status: 'waking', startedAt: Date.now() });
    });

    expect(screen.getByRole('status')).toHaveTextContent(/Waking up the server/i);

    fireEvent.click(screen.getByRole('button', { name: /Dismiss server warmup notice/i }));
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });
});
