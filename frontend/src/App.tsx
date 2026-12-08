import React, { useEffect } from 'react';
import { MotionConfig } from 'framer-motion';
import './App.css';
import { MainRoutes } from './Routes/MainRoutes';
import { NavBar } from './Components/NavBar';
import { Chatbot } from './Components/Chatbot';
import { ServerWakeupBanner } from './Components/ServerWakeupBanner';
import { warmUpServer } from './api/http';

function App() {
  useEffect(() => {
    warmUpServer();
  }, []);

  return (
    <MotionConfig reducedMotion="user">
      <div className="App">
        <a
          href="#main-content"
          className="sr-only focus:not-sr-only focus:fixed focus:top-3 focus:left-3 focus:z-[200] focus:px-4 focus:py-2 focus:rounded-xl focus:bg-purple-600 focus:text-white focus:text-xs focus:font-bold"
        >
          Skip to main content
        </a>
        <NavBar />
        <ServerWakeupBanner />
        <MainRoutes />
        <Chatbot />
      </div>
    </MotionConfig>
  );
}

export default App;
