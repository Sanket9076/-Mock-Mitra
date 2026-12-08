import React, { Suspense, lazy } from 'react';
import { Routes, Route } from 'react-router-dom';
import { Loader } from '../Components/Loader';

const Home = lazy(() => import('../Pages/Home').then((m) => ({ default: m.Home })));
const InterviewTypes = lazy(() => import('../Components/InterviewTypes').then((m) => ({ default: m.InterviewTypes })));
const Interview = lazy(() => import('../Components/Interview').then((m) => ({ default: m.Interview })));
const Contact = lazy(() => import('../Pages/Contact').then((m) => ({ default: m.Contact })));
const Dashboard = lazy(() => import('../Pages/Dashboard').then((m) => ({ default: m.Dashboard })));
const Login = lazy(() => import('../Pages/Login').then((m) => ({ default: m.Login })));
const Signup = lazy(() => import('../Pages/Signup').then((m) => ({ default: m.Signup })));

const RouteFallback: React.FC = () => (
  <div
    className="min-h-screen flex flex-col items-center justify-center gap-4 text-white"
    style={{ background: 'linear-gradient(135deg, #020617 0%, #0F172A 50%, #111827 100%)' }}
    role="status"
    aria-label="Loading page"
  >
    <Loader />
    <span className="text-xs font-bold uppercase tracking-widest text-gray-400">Loading workspace...</span>
  </div>
);

export const MainRoutes = () => {
  return (
    <Suspense fallback={<RouteFallback />}>
      <Routes>
        <Route path="/" element={<Home />} />
        <Route path="/interviews" element={<InterviewTypes />} />
        <Route path="/contact" element={<Contact />} />
        <Route path="/login" element={<Login />} />
        <Route path="/signup" element={<Signup />} />
        <Route path="/interview/:techStack" element={<Interview />} />
        <Route path="/dashboard" element={<Dashboard />} />
      </Routes>
    </Suspense>
  );
};
