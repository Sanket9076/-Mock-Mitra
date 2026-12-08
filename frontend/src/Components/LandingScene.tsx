import React from 'react';
import { SplineHero } from './SplineHero';
import { SplineErrorBoundary } from './SplineErrorBoundary';
import { useReducedMotionPreference } from '../hooks/useReducedMotionPreference';

export const LightweightHeroFallback: React.FC = () => (
  <div
    className="w-full h-[400px] md:h-[500px] lg:h-[600px] relative flex items-center justify-center rounded-3xl border border-[#7C3AED]/20 bg-[#0F172A]/50 overflow-hidden"
    aria-label="AI Interview Interactive Preview"
  >
    <div className="w-56 h-56 rounded-full bg-gradient-to-tr from-[#7C3AED]/30 via-[#A855F7]/20 to-[#1E3A8A]/30 blur-2xl" />
    <div className="relative z-10 text-center space-y-2 px-6">
      <div className="w-16 h-16 mx-auto rounded-2xl bg-[#7C3AED]/20 border border-[#A855F7]/40 flex items-center justify-center text-2xl font-black text-[#A855F7]">
        AI
      </div>
      <p className="text-xs font-bold uppercase tracking-widest text-[#94A3B8]">
        Mock Mitra Intelligence Core
      </p>
    </div>
  </div>
);

const LandingScene: React.FC = () => {
  const prefersReducedMotion = useReducedMotionPreference();

  return (
    <SplineErrorBoundary fallback={<LightweightHeroFallback />}>
      <SplineHero reducedMotion={prefersReducedMotion} />
    </SplineErrorBoundary>
  );
};

export default LandingScene;
