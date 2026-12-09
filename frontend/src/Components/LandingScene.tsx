import React from 'react';
import { SplineHero } from './SplineHero';
import { SplineErrorBoundary } from './SplineErrorBoundary';
import { LightweightHeroFallback } from './LightweightHeroFallback';
import { useReducedMotionPreference } from '../hooks/useReducedMotionPreference';

const LandingScene: React.FC = () => {
  const prefersReducedMotion = useReducedMotionPreference();

  return (
    <SplineErrorBoundary fallback={<LightweightHeroFallback />}>
      <SplineHero reducedMotion={prefersReducedMotion} />
    </SplineErrorBoundary>
  );
};

export default LandingScene;
