import React from 'react';
import { render, screen, fireEvent } from '@testing-library/react';
import { vi } from 'vitest';
import { ProgressAnalyticsPanel } from '../Components/ProgressAnalyticsPanel';

vi.mock('recharts', async () => {
  const Original = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...Original,
    ResponsiveContainer: ({ children }: any) => <div data-testid="recharts-container">{children}</div>
  };
});

describe('ProgressAnalyticsPanel Component', () => {
  test('renders summary KPIs, weak topics, and triggers Practice callback on recommendation', () => {
    const onPracticeTrack = vi.fn();
    render(
      <ProgressAnalyticsPanel
        onPracticeTrack={onPracticeTrack}
        analytics={{
          username: 'Sanket',
          summary: {
            totalSessions: 4,
            averageScore: 79,
            bestScore: 91,
            latestDelta: 7,
            tracksPracticed: 2
          },
          score_trends: [
            { session: 'S1', techStack: 'java', score: 72, communication: 74, technicalDepth: 70, correctness: 75, confidence: 71, date: 'Dec 01' },
            { session: 'S2', techStack: 'mern', score: 79, communication: 80, technicalDepth: 78, correctness: 82, confidence: 76, date: 'Dec 05' }
          ],
          skill_radar: [
            { skill: 'Communication', score: 77, fullMark: 100 },
            { skill: 'Technical Depth', score: 74, fullMark: 100 },
            { skill: 'Correctness', score: 79, fullMark: 100 },
            { skill: 'Confidence', score: 74, fullMark: 100 },
            { skill: 'Coding', score: 85, fullMark: 100 }
          ],
          weak_topics: [{ topic: 'Distributed Caching', count: 3 }],
          track_breakdown: [{ track: 'java', sessions: 2, avgScore: 76, bestScore: 84 }],
          recommended_topics: [
            {
              title: 'Distributed Caching',
              reason: 'Flagged across 3 session(s) as a weak area',
              priority: 'High',
              suggestedTrack: 'java'
            }
          ]
        }}
      />
    );

    expect(screen.getByText('4')).toBeInTheDocument();
    expect(screen.getByText('79%')).toBeInTheDocument();
    expect(screen.getByText('91%')).toBeInTheDocument();
    expect(screen.getByText('+7 pts')).toBeInTheDocument();
    expect(screen.getByText('Score Trends Over Sessions')).toBeInTheDocument();
    expect(screen.getByText('Skill Areas Radar')).toBeInTheDocument();
    expect(screen.getAllByText('Distributed Caching').length).toBeGreaterThanOrEqual(1);

    fireEvent.click(screen.getByRole('button', { name: /Practice/i }));
    expect(onPracticeTrack).toHaveBeenCalledWith('java');
  });
});
