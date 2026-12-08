import React, { useEffect, useState } from 'react';
import { subscribeServerStatus, ServerStatusSnapshot } from '../api/http';

export const ServerWakeupBanner: React.FC = () => {
  const [snapshot, setSnapshot] = useState<ServerStatusSnapshot>({ status: 'idle', startedAt: null });
  const [elapsedSec, setElapsedSec] = useState<number>(3);
  const [dismissed, setDismissed] = useState<boolean>(false);

  useEffect(() => {
    return subscribeServerStatus((next) => {
      setSnapshot(next);
      if (next.status === 'waking') {
        setDismissed(false);
      }
    });
  }, []);

  useEffect(() => {
    if (snapshot.status !== 'waking' || !snapshot.startedAt) return;
    const interval = setInterval(() => {
      setElapsedSec(Math.max(1, Math.floor((Date.now() - snapshot.startedAt!) / 1000) + 2));
    }, 1000);
    return () => clearInterval(interval);
  }, [snapshot]);

  if (snapshot.status !== 'waking' || dismissed) {
    return null;
  }

  return (
    <div
      role="status"
      aria-live="polite"
      className="fixed top-16 left-0 right-0 z-[90] px-4 py-2 bg-amber-500/15 border-b border-amber-400/30 backdrop-blur-md text-amber-100 text-xs flex items-center justify-center gap-3"
    >
      <span className="w-2 h-2 rounded-full bg-amber-400 animate-pulse shrink-0" aria-hidden="true" />
      <p className="font-medium text-center">
        Waking up the server (cold start after inactivity may take up to 50s · {elapsedSec}s elapsed)...
      </p>
      <button
        type="button"
        onClick={() => setDismissed(true)}
        aria-label="Dismiss server warmup notice"
        className="text-amber-300 hover:text-white font-bold underline shrink-0"
      >
        Hide
      </button>
    </div>
  );
};
