import React, { useEffect, useState, useRef } from "react";
import SpeechRecognition, { useSpeechRecognition } from "react-speech-recognition";
import { useParams, useSearchParams, useNavigate } from "react-router-dom";
import { Loader } from "./Loader";
import { generateQuestion, submitAndAnalyze } from "../api/interview";
import { extractApiError } from "../api/http";
import {
  clearCachedResumeProfile,
  getCachedResumeProfile,
  getResumeStatus,
  ResumeProfile
} from "../api/resume";
import { motion, AnimatePresence } from "framer-motion";
import { HiCpuChip, HiRocketLaunch, HiCheckBadge, HiXMark, HiVideoCamera, HiClock, HiCodeBracket } from "react-icons/hi2";
import { BsMicFill, BsMicMuteFill } from "react-icons/bs";
import Webcam from "react-webcam";
import { CodingRoundPanel } from "./CodingRoundPanel";
import { CodingReviewObj, CodingSubmissionPayload } from "../api/coding";
import { downloadInterviewPdf } from "../api/analytics";

// --- SUB-COMPONENTS ---

// --- SUB-COMPONENTS ---

const TypingText = ({ text, speed = 30 }: { text: string; speed?: number }) => {
  const [displayedText, setDisplayedText] = useState("");
  useEffect(() => {
    setDisplayedText("");
    let i = 0;
    const typingInterval = setInterval(() => {
      if (i < text.length) {
        setDisplayedText(text.slice(0, i + 1));
        i++;
      } else {
        clearInterval(typingInterval);
      }
    }, speed);
    return () => clearInterval(typingInterval);
  }, [text, speed]);
  return <span>{displayedText}</span>;
};

const MetricCircle = ({ score, label, color }: { score: number; label: string; color: string }) => {
  const percentage = score || 0; // Score is already 0-100
  const strokeDasharray = 2 * Math.PI * 30;
  const strokeDashoffset = strokeDasharray - (percentage / 100) * strokeDasharray;

  return (
    <div className="flex flex-col items-center gap-4 group">
      <div className="relative w-20 h-20 flex items-center justify-center">
        <svg className="w-full h-full -rotate-90">
          <circle cx="50%" cy="50%" r="30" className="stroke-white/5 fill-none stroke-[6]" />
          <motion.circle
            cx="50%" cy="50%" r="30"
            className={`fill-none stroke-[6] ${color}`}
            strokeDasharray={strokeDasharray}
            initial={{ strokeDashoffset: strokeDasharray }}
            animate={{ strokeDashoffset }}
            transition={{ duration: 1.5, ease: "circOut" }}
          />
        </svg>
        <span className="absolute text-lg font-black italic tracking-tighter text-white">{score}</span>
      </div>
      <p className="text-[9px] font-black uppercase tracking-[0.2em] text-gray-500 group-hover:text-white transition-colors">{label}</p>
    </div>
  );
};

// Types
type QuestionObj = { section: string; question: string; difficulty: string };
type FeedbackObj = { 
  score: number; 
  detected_level: string;
  analysis: {
    concepts_captured: string[];
    missing_terms: string[];
    technical_errors: string[];
  };
  feedback_direct: string;
  next_step: string;
};
type QnaRecord = { 
  question: string; 
  answer: string; 
  feedback: FeedbackObj | null;
};
type QuestionFeedbackObj = {
  question: string;
  score: number;
  strengths: string[];
  weaknesses: string[];
  ideal_answer_summary: string;
};
type FinalReportObj = { 
  overall_score: number; 
  metrics?: {
    communication: number;
    technical_depth?: number;
    technical?: number;
    correctness?: number;
    confidence: number;
    overall: number;
  };
  section_analysis: {
    section_name: string;
    score: number;
    comments: string;
  }[];
  question_feedback?: QuestionFeedbackObj[];
  coding_review?: CodingReviewObj;
  weak_areas: string[]; 
  improvement_plan: string[]; 
  personalized_tips: string[];
  interview_id?: string;
  degraded?: boolean;
  degraded_reason?: string;
};

const SoundVisualizer = ({ active }: { active: boolean }) => {
    return (
        <div className="flex items-center gap-1 h-4">
            {[...Array(5)].map((_, i) => (
                <motion.div
                    key={i}
                    animate={active ? {
                        height: [4, 16, 8, 14, 4],
                    } : { height: 4 }}
                    transition={{
                        repeat: Infinity,
                        duration: 0.5 + (i * 0.1),
                        ease: "easeInOut"
                    }}
                    className="w-1 bg-accent-green rounded-full shadow-[0_0_8px_rgba(16,185,129,0.5)]"
                />
            ))}
        </div>
    );
};

// --- MAIN COMPONENT ---

export const Interview = () => {
  const navigate = useNavigate();
  const { techStack: routeTechStack } = useParams();
  const [searchParams] = useSearchParams();
  const techStack = routeTechStack || searchParams.get("techStack") || "Full Stack Web Developer";
  const focusTrack = searchParams.get("focusTrack") || undefined;
  const isResumeTrack = techStack.toLowerCase().includes("resume");

  // Auth Guard
  useEffect(() => {
    if (!localStorage.getItem('mock_mitra_token')) {
      navigate('/login');
    }
  }, [navigate]);

  // Speech hooks
  const { transcript, listening, browserSupportsSpeechRecognition, resetTranscript } = useSpeechRecognition();
  
  // States
  const [isLoading, setIsLoading] = useState<boolean>(true);
  const [loadingText, setLoadingText] = useState<string>("Establishing Encrypted Link...");
  const [isFinalizing, setIsFinalizing] = useState<boolean>(false);
  
  const [currentIndex, setCurrentIndex] = useState<number>(0);
  const [qnaHistory, setQnaHistory] = useState<QnaRecord[]>([]);

  // Meeting Features
  const [timeLeft, setTimeLeft] = useState<number>(60);
  const [currentQuestion, setCurrentQuestion] = useState<QuestionObj | null>(null);
  const [finalReport, setFinalReport] = useState<FinalReportObj | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [reportError, setReportError] = useState<string | null>(null);
  const [lastSubmittedHistory, setLastSubmittedHistory] = useState<QnaRecord[]>([]);
  const [resumeProfile, setResumeProfile] = useState<ResumeProfile | null>(() => getCachedResumeProfile());
  const [resumeClearedNotice, setResumeClearedNotice] = useState<boolean>(false);
  const [activeRound, setActiveRound] = useState<'qa' | 'coding'>('qa');
  const [codingSubmission, setCodingSubmission] = useState<CodingSubmissionPayload | null>(null);
  const isEvaluating = false;

  // Score tracker: array of scores as answered (15 questions: 10 Easy, 3 Medium, 2 Hard)
  const TOTAL_QUESTIONS = 15;
  const [scoreHistory, setScoreHistory] = useState<number[]>([]);
  const [globalTimeLeft, setGlobalTimeLeft] = useState<number>(900); // 15 Minutes
  const transcriptRef = useRef<HTMLDivElement>(null);
  const ignoreLateSpeechUntilRef = useRef<number>(0);

  const clearSpokenAnswer = () => {
    ignoreLateSpeechUntilRef.current = Date.now() + 500;
    if (listening) {
      try {
        SpeechRecognition.abortListening();
      } catch {
        SpeechRecognition.stopListening();
      }
    }
    resetTranscript();
  };

  // Audio / Voice Logic (REMOVED)

  // Timer Logic
  useEffect(() => {
    if (isLoading || isFinalizing || activeRound === 'coding') return;
    const timer = setInterval(() => {
        setTimeLeft((prev) => (prev > 0 ? prev - 1 : 0));
        setGlobalTimeLeft((prev) => (prev > 0 ? prev - 1 : 0));
    }, 1000);
    return () => clearInterval(timer);
  }, [isLoading, isFinalizing, activeRound]);

  // Auto-scroll transcript
  useEffect(() => {
    if (transcriptRef.current) {
        transcriptRef.current.scrollTop = transcriptRef.current.scrollHeight;
    }
  }, [transcript]);

  // Auto-submit on time up (STRICT 1-MIN LIMIT)
  useEffect(() => {
    if (timeLeft === 0 && !isFinalizing && !isLoading) {
      // If time is up, force submission even if silent
      submitAnswer(true); 
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [timeLeft]);

  // Surface friendly Render cold-start hint if initial connection / report takes > 3s
  useEffect(() => {
    if (!isLoading) return;
    const coldTimer = setTimeout(() => {
      setLoadingText("Waking up the server... First request after inactivity may take up to 50 seconds.");
    }, 3000);
    return () => clearTimeout(coldTimer);
  }, [isLoading]);

  // Keyboard shortcuts for accessibility (Ctrl/Cmd+Enter submits answer, Escape clears banner)
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && statusMessage) {
        setStatusMessage(null);
      }
      if ((e.ctrlKey || e.metaKey) && e.key === 'Enter' && activeRound === 'qa' && !isLoading && !isFinalizing && transcript.trim()) {
        e.preventDefault();
        submitAnswer();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeRound, isLoading, isFinalizing, transcript, statusMessage]);

  // Load Initial Question (verifying resume context first for Resume Interview track)
  useEffect(() => {
    let active = true;
    const init = async () => {
      if (isResumeTrack && !resumeProfile) {
        try {
          const status = await getResumeStatus();
          if (!active) return;
          if (status?.hasResume) {
            setResumeProfile(status);
          } else {
            navigate('/interviews?openResume=1');
            return;
          }
        } catch {
          if (active) navigate('/interviews?openResume=1');
          return;
        }
      }
      if (active) {
        fetchNextQuestion();
      }
    };
    init();
    return () => { active = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Guard against delayed Web Speech API onresult flushes after submitting/changing question
  useEffect(() => {
    if (transcript && (isLoading || Date.now() < ignoreLateSpeechUntilRef.current)) {
      resetTranscript();
    }
  }, [transcript, isLoading, resetTranscript]);

  // Clear transcript whenever active question changes
  useEffect(() => {
    resetTranscript();
  }, [currentIndex, currentQuestion, resetTranscript]);

  const fetchNextQuestion = async (providedHistory?: QnaRecord[]) => {
  setTimeLeft(60);
  setIsLoading(true);
  clearSpokenAnswer();

  let section = "Technical";
  let difficulty = "Easy";
  if (currentIndex >= 10 && currentIndex < 13) {
    section = "Intermediate";
    difficulty = "Medium";
  } else if (currentIndex >= 13) {
    section = "Deep Dive";
    difficulty = "Hard";
  }

  const historyToUse = providedHistory || qnaHistory;
  const historyStr = historyToUse.map((q) => q.question);
  setStatusMessage(null);
  const lastAnswer = historyToUse.length > 0 ? historyToUse[historyToUse.length - 1].answer : undefined;
  const activeResumeContext = isResumeTrack ? (resumeProfile || getCachedResumeProfile() || undefined) : undefined;
  let attempts = 0;
  let nextQ: any = null;
  let lastErrorMsg: string | null = null;
  while (attempts < 3) {
    try {
      const candidate = await generateQuestion(
        techStack,
        section,
        difficulty,
        historyStr,
        lastAnswer,
        focusTrack,
        activeResumeContext
      );
      if (!historyStr.includes(candidate.question)) {
        nextQ = candidate;
        if (candidate?.degraded) {
          setStatusMessage("Live AI generation is temporarily unavailable. Using a curated backup question.");
        }
        break;
      }
    } catch (e: any) {
      console.error(e);
      lastErrorMsg = extractApiError(e, "AI question service is temporarily unavailable.");
      if (e?.response?.status === 429) {
        break;
      }
    }
    attempts++;
  }
  if (!nextQ) {
    setStatusMessage(lastErrorMsg || "AI service is unavailable. Showing a local backup question so your session can continue.");
    nextQ = {
      section,
      difficulty,
      question: `Tell me about your experience with ${techStack}.`
    };
  }
  setCurrentQuestion(nextQ);
  resetTranscript();
  setIsLoading(false);
};



  const submitAnswer = async (isForcedMove: boolean = false) => {
    if (!currentQuestion) return;
    
    // Auto-skip logic for silent/timeout responses
    if (!transcript || transcript.trim() === "") {
        if (isForcedMove) {
            const newRecord: QnaRecord = {
                question: currentQuestion.question,
                answer: "[TIMEOUT / NO RESPONSE]",
                feedback: null
            };
            setQnaHistory(prev => [...prev, newRecord]);
            setScoreHistory(prev => [...prev, 0]);
            clearSpokenAnswer();
            if (currentIndex < TOTAL_QUESTIONS - 1) {
                setCurrentIndex(prev => prev + 1);
                fetchNextQuestion([...qnaHistory, newRecord]);
                setTimeLeft(60);
            } else {
                handleFinalSubmission([...qnaHistory, newRecord]);
            }
            return;
        } else {
            setStatusMessage("No audio detected. Please speak your answer or wait for the timer to auto-skip.");
            return;
        }
    }

    setStatusMessage(null);
    const finalAnswer = transcript.trim();
    clearSpokenAnswer();
    
    const newRecord: QnaRecord = {
        question: currentQuestion.question,
        answer: finalAnswer,
        feedback: null
    };
    
    setQnaHistory(prev => [...prev, newRecord]);
    setScoreHistory(prev => [...prev, 100]); // Mark as answered for progress bar

    if (currentIndex < TOTAL_QUESTIONS - 1) {
        setCurrentIndex(prev => prev + 1);
        fetchNextQuestion([...qnaHistory, newRecord]);
    } else {
        handleFinalSubmission([...qnaHistory, newRecord]);
    }
  };

  const handleFinalSubmission = async (fullHistory: QnaRecord[], overrideCoding?: CodingSubmissionPayload | null) => {
      setIsFinalizing(true);
      setIsLoading(true);
      setReportError(null);
      setLastSubmittedHistory(fullHistory);
      const effectiveCoding = overrideCoding !== undefined ? overrideCoding : codingSubmission;
      setLoadingText("Compiling overall performance evaluation...");
      try {
          const username = localStorage.getItem('mock_mitra_user') || 'Anonymous';
          // Send all QnAs (and optional coding submission) to backend for macro evaluation and storage
          const report = await submitAndAnalyze(username, techStack, fullHistory, effectiveCoding || undefined);
          setFinalReport(report);
          if (isResumeTrack) {
              clearCachedResumeProfile();
              setResumeProfile(null);
              setResumeClearedNotice(true);
          }
      } catch (error) {
          console.error("Report Error:", error);
          setReportError(extractApiError(error, "Unable to generate your performance report right now. Please retry."));
      } finally {
          setIsLoading(false);
      }
  };

  // REMOVED EFFECT: fetchNextQuestion is now called explicitly in submitAnswer
  // to avoid stale state issues with qnaHistory.

  if (!browserSupportsSpeechRecognition) {
    return <div className="h-screen bg-black flex items-center justify-center text-white">Browser support missing for AI Link.</div>;
  }

  return (
    <div className="min-h-screen lg:h-screen text-white font-sans overflow-y-auto lg:overflow-hidden flex flex-col pt-16" style={{ background: 'linear-gradient(135deg, #020617 0%, #0F172A 50%, #111827 100%)' }}>
      
      {/* HEADER: DUAL TIMERS & SESSION INFO */}
      <header className="min-h-16 border-b border-white/5 bg-[#111] flex flex-wrap items-center justify-between gap-3 px-4 md:px-8 py-2 shrink-0 z-50">
        <div className="flex items-center gap-4">
          <div className="flex items-center gap-2 px-3 py-1 bg-purple-600/10 border border-purple-600/20 rounded-full">
             <div className="w-1.5 h-1.5 rounded-full bg-purple-500 animate-pulse"></div>
             <p className="text-[10px] font-bold tracking-widest uppercase text-purple-400">
                Live: {techStack}
             </p>
          </div>
          <div className="w-px h-4 bg-white/10 hidden sm:block"></div>
          <p className="text-[10px] font-bold uppercase tracking-widest text-gray-500 hidden sm:block">Section: {currentQuestion?.section || "Syncing"}</p>
        </div>

        {/* PROGRESS DOTS - COMPACT */}
        <div className="hidden xl:flex items-center gap-1 opacity-80">
          {Array.from({ length: TOTAL_QUESTIONS }).map((_, i) => {
            const answered = i < scoreHistory.length;
            const score = scoreHistory[i] ?? 0;
            const dotColor = answered
              ? score >= 80 ? 'bg-green-500' : score >= 60 ? 'bg-purple-500' : score >= 30 ? 'bg-orange-500' : 'bg-red-500'
              : 'bg-white/5';
            const isCurrent = i === currentIndex;
            return (
              <div 
                key={i} 
                className={`w-1 h-4 rounded-full transition-all duration-300 ${isCurrent ? 'bg-purple-500 ring-2 ring-purple-500/30' : dotColor}`}
              />
            );
          })}
        </div>
        
        <div className="flex items-center gap-4">
           <button
             type="button"
             onClick={() => setActiveRound(prev => prev === 'qa' ? 'coding' : 'qa')}
             aria-label={activeRound === 'coding' ? 'Switch back to Voice Q&A round' : 'Open Coding Round editor'}
             aria-pressed={activeRound === 'coding'}
             className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-xl text-[11px] font-black uppercase tracking-wider border focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-purple-400 transition-all ${
               activeRound === 'coding'
                 ? 'bg-purple-600 text-white border-purple-400'
                 : 'bg-white/5 text-purple-300 border-purple-500/30 hover:bg-purple-600/20'
             }`}
           >
             <HiCodeBracket className="text-sm" />
             {activeRound === 'coding'
               ? 'Voice Q&A'
               : codingSubmission
                 ? `Coding (${codingSubmission.passedCount}/${codingSubmission.totalCount})`
                 : 'Coding Round'}
           </button>

           {/* GLOBAL TIMER */}
           <div className="flex flex-col items-end">
              <span className="text-[9px] uppercase font-black text-gray-600 tracking-widest leading-none mb-1">Total Remaining</span>
              <div className="flex items-center gap-2">
                <HiClock className="text-gray-500 text-xs" />
                <span className="text-sm font-mono font-black text-white">
                  {Math.floor(globalTimeLeft / 60)}:{String(globalTimeLeft % 60).padStart(2, '0')}
                </span>
              </div>
           </div>

           {/* QUESTION TIMER */}
           <div className={`flex flex-col items-end px-4 py-1.5 rounded-xl border transition-all duration-300 ${timeLeft < 15 ? 'bg-red-500/10 border-red-500/20' : 'bg-white/5 border-white/5'}`}>
              <span className="text-[9px] uppercase font-black text-gray-600 tracking-widest leading-none mb-1">Time Left</span>
              <div className="flex items-center gap-2">
                <HiClock className={`${timeLeft < 15 ? 'text-red-500' : 'text-purple-500'} text-xs`} />
                <span className={`text-base font-mono font-black ${timeLeft < 15 ? 'text-red-500 animate-pulse' : 'text-purple-500'}`}>
                  {String(Math.floor(timeLeft / 60)).padStart(2, '0')}:{String(timeLeft % 60).padStart(2, '0')}
                </span>
              </div>
           </div>
        </div>
      </header>

      {/* MAIN CONTENT AREA */}
      {activeRound === 'coding' ? (
        <CodingRoundPanel
          track={focusTrack || resumeProfile?.targetTrack || techStack}
          savedSubmission={codingSubmission}
          onSaveSubmission={(sub) => {
            setCodingSubmission(sub);
            setStatusMessage(`Saved coding solution (${sub.passedCount}/${sub.totalCount} tests passed).`);
          }}
          onBackToQna={() => setActiveRound('qa')}
          onCompleteAndFinish={(sub) => {
            setCodingSubmission(sub);
            handleFinalSubmission(qnaHistory, sub);
          }}
        />
      ) : (
      <main id="main-content" aria-label="Interview workspace" className="flex-1 p-3 md:p-4 grid grid-cols-12 gap-4 lg:overflow-hidden">
        
        {/* LEFT: INTERVIEWER & QUESTION */}
        <div className="col-span-12 lg:col-span-7 xl:col-span-8 flex flex-col gap-4 lg:overflow-hidden">
            <div className="flex-1 bg-[#121212] border border-white/5 rounded-3xl p-6 sm:p-10 md:p-12 flex flex-col items-center justify-center relative overflow-hidden shadow-xl">
                {/* AMBIENCE */}
                <div className="absolute top-0 left-0 w-full h-1 bg-gradient-to-r from-transparent via-purple-500/20 to-transparent" aria-hidden="true"></div>

                {/* QUESTION BOX - CENTERED & EXPANSIVE */}
                <div className="w-full max-w-3xl text-center space-y-6 md:space-y-8" aria-live="polite">
                    <div className="inline-flex items-center gap-2 px-3 py-1 rounded-lg bg-white/5 border border-white/10">
                      <HiCpuChip className="text-purple-500 text-xs" aria-hidden="true" />
                      <span className="text-[10px] font-black uppercase tracking-widest text-gray-400 font-mono">Channel {currentIndex + 1} {'//'} Technical Phase</span>
                    </div>
                    
                    <h2 className="text-xl sm:text-3xl md:text-5xl font-black italic tracking-tight leading-[1.15] text-white line-clamp-6">
                      <TypingText text={currentQuestion?.question || "Establishing link to AI core..."} />
                    </h2>

                    {statusMessage && (
                      <div role="status" className="mx-auto max-w-xl px-4 py-3 rounded-2xl bg-amber-500/10 border border-amber-500/30 text-amber-200 text-xs font-semibold flex items-center justify-between gap-3 text-left">
                        <span>{statusMessage}</span>
                        <button
                          type="button"
                          onClick={() => setStatusMessage(null)}
                          className="text-amber-300 hover:text-white shrink-0 font-bold"
                          aria-label="Dismiss notice"
                        >
                          Dismiss
                        </button>
                      </div>
                    )}
                    
                    <AnimatePresence>
                      {isEvaluating && (
                        <motion.div 
                          initial={{ opacity: 0, y: 10 }}
                          animate={{ opacity: 1, y: 0 }}
                          className="flex items-center justify-center gap-3 text-purple-400 font-bold text-sm uppercase tracking-widest italic"
                        >
                          <div className="w-3 h-3 border-2 border-purple-500 border-t-transparent rounded-full animate-spin"></div>
                          Synthesizing evaluate...
                        </motion.div>
                      )}
                    </AnimatePresence>
                </div>
            </div>
            
            {/* TRANSCRIPTION FOOTER - INCREASED SCALE */}
            <section aria-label="Live Transcription Feed" className="h-44 sm:h-48 shrink-0 bg-[#121212] border border-white/5 rounded-3xl p-5 md:p-6 flex flex-col relative overflow-hidden group">
                <div className="absolute top-0 right-0 p-6 opacity-30 transition-opacity group-hover:opacity-100" aria-hidden="true">
                  <SoundVisualizer active={listening} />
                </div>
                <div className="flex items-center gap-3 mb-3 md:mb-4">
                  <span className="w-1 h-1 rounded-full bg-purple-500 animate-pulse" aria-hidden="true"></span>
                  <span className="text-[10px] font-black text-gray-400 uppercase tracking-[0.3em]">Live Transcription Feed</span>
                </div>
                <div ref={transcriptRef} aria-live="polite" className="flex-1 overflow-y-auto pr-4 md:pr-6 custom-scrollbar">
                    <p className={`text-base sm:text-xl font-bold leading-relaxed tracking-tight ${transcript ? 'text-gray-200' : 'text-gray-500 italic'}`}>
                        {transcript || (listening ? "Node active. Initializing speech-to-text..." : "Mic standby. Press Start Mic or speak to initiate protocol.")}
                    </p>
                </div>
            </section>
        </div>

        {/* RIGHT: CAMERA & CONTROLS */}
        <div className="col-span-12 lg:col-span-5 xl:col-span-4 flex flex-col gap-4 lg:overflow-hidden">
            {/* WEBCAM FEED - VERTICALLY FLEXIBLE */}
            <div className="relative h-56 sm:h-64 lg:h-auto lg:flex-1 min-h-0 bg-black rounded-3xl overflow-hidden shadow-2xl border border-white/5 group">
                <Webcam audio={false} className="w-full h-full object-cover grayscale-[0.2]" mirrored={true} />
                
                {/* HUD Overlay Elements */}
                <div className="absolute inset-0 bg-gradient-to-tr from-purple-500/5 to-transparent pointer-events-none"></div>
                
                <div className="absolute top-4 right-4 flex flex-col gap-2">
                   <div className="w-10 h-10 bg-black/60 backdrop-blur-xl rounded-xl flex items-center justify-center text-white/80 border border-white/10 shadow-lg">
                        <HiVideoCamera className="text-xl" />
                   </div>
                   <div className={`w-10 h-10 rounded-xl flex items-center justify-center backdrop-blur-xl border transition-all duration-300 shadow-lg ${listening ? 'bg-purple-600 border-purple-400 text-white animate-pulse' : 'bg-black/60 border-white/10 text-white/50'}`}>
                        {listening ? <BsMicFill className="text-lg" /> : <BsMicMuteFill className="text-lg" />}
                   </div>
                </div>

                <div className="absolute bottom-4 left-4 flex items-center gap-2 px-3 py-1.5 bg-black/60 backdrop-blur-xl rounded-lg border border-white/10">
                  <div className={`w-1.5 h-1.5 rounded-full ${listening ? 'bg-purple-500 animate-pulse' : 'bg-gray-600'}`}></div>
                  <span className="text-[8px] font-black uppercase tracking-[0.2em] text-white">Capture: Synchronized</span>
                </div>
            </div>

            {/* CONTROL PANEL - COMPACT GRID */}
            <div className="bg-[#121212] border border-white/5 rounded-3xl p-5 md:p-6 shrink-0 shadow-xl relative overflow-hidden">
                <div className="grid grid-cols-2 gap-3 mb-4">
                    <button 
                        type="button"
                        aria-label={listening ? 'Stop microphone recording' : 'Start microphone recording'}
                        aria-pressed={listening}
                        className={`h-14 rounded-xl flex items-center justify-center gap-2 text-xs font-black uppercase tracking-widest focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-purple-400 transition-all ${listening ? 'bg-red-600 text-white shadow-lg shadow-red-600/20 active:scale-95' : 'bg-white/5 text-gray-300 hover:text-white hover:bg-white/10'}`}
                        onClick={() => {
                          if (listening) {
                            SpeechRecognition.stopListening();
                          } else {
                            ignoreLateSpeechUntilRef.current = 0;
                            SpeechRecognition.startListening({ continuous: true, language: "en-IN" });
                          }
                        }}
                    >
                        {listening ? <HiXMark size={16} aria-hidden="true" /> : <BsMicFill size={14} aria-hidden="true" />}
                        {listening ? 'Stop' : 'Start Mic'}
                    </button>

                    <button 
                        type="button"
                        aria-label="Clear current spoken transcript"
                        className="h-14 bg-white/5 text-gray-300 rounded-xl text-xs font-black uppercase tracking-widest hover:bg-white/10 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-purple-400 transition-all active:scale-95 flex items-center justify-center gap-2"
                        onClick={() => resetTranscript()}
                    >
                        Clear
                    </button>
                </div>

                <button 
                    type="button"
                    aria-label={currentIndex < TOTAL_QUESTIONS - 1 ? 'Submit answer and load next question' : 'Submit final answer and generate report'}
                    className="w-full h-16 bg-purple-600 hover:bg-purple-500 active:scale-[0.98] text-white rounded-2xl font-black uppercase tracking-[0.2em] text-xs focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white transition-all flex items-center justify-center gap-3 disabled:opacity-30 disabled:grayscale shadow-xl shadow-purple-600/20"
                    onClick={() => submitAnswer()}
                    disabled={isLoading || !transcript || isEvaluating}
                >
                    {isLoading ? 'Syncing...' : (currentIndex < TOTAL_QUESTIONS - 1 ? 'Next Protocol' : 'Finalize Session')}
                    <HiRocketLaunch className="text-base" aria-hidden="true" />
                </button>
                <p className="mt-2.5 text-[10px] text-center text-gray-400 font-medium">
                  Keyboard shortcut: <kbd className="px-1.5 py-0.5 rounded bg-white/10 text-gray-200 font-mono">Ctrl+Enter</kbd> to submit answer
                </p>
            </div>
        </div>
      </main>
      )}

      {/* FINAL REPORT OVERLAY */}
      <AnimatePresence>
          {isFinalizing && (
              <motion.div 
                initial={{ opacity: 0 }}
                animate={{ opacity: 1 }}
                className="fixed inset-0 z-[100] p-8 overflow-y-auto" style={{ background: 'linear-gradient(135deg, #020617 0%, #0F172A 50%, #111827 100%)' }}
              >
                  <div className="max-w-5xl mx-auto py-10">
                    <div className="text-center mb-16 space-y-4">
                        <h1 className="text-4xl md:text-6xl font-bold tracking-tight text-white italic">
                            Performance <span className="text-purple-500 underline decoration-purple-500/20 underline-offset-8">Report</span>
                        </h1>
                        <p className="text-gray-500 font-medium tracking-wide text-xs uppercase tracking-[0.3em]">Candidate Technical Analysis Dashboard</p>
                    </div>

                    {finalReport ? (
                        <div className="space-y-12 pb-20">
                            {finalReport.degraded && (
                              <div className="p-6 rounded-3xl bg-amber-500/10 border border-amber-500/30 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                                <div className="text-sm text-amber-200">
                                  <p className="font-bold uppercase tracking-wider text-xs text-amber-300 mb-1">Fallback Report Mode</p>
                                  <p>{finalReport.degraded_reason || "AI evaluation was temporarily unavailable. Your answers are saved."}</p>
                                </div>
                                <button
                                  type="button"
                                  onClick={() => handleFinalSubmission(lastSubmittedHistory.length ? lastSubmittedHistory : qnaHistory)}
                                  className="px-5 py-2.5 rounded-xl bg-amber-500 text-black font-black text-xs uppercase tracking-wider hover:bg-amber-400 transition-colors shrink-0"
                                >
                                  Retry Analysis
                                </button>
                              </div>
                            )}

                            {resumeClearedNotice && (
                              <div className="p-4 rounded-2xl bg-emerald-500/10 border border-emerald-500/25 text-xs text-emerald-200 font-semibold text-center">
                                Session complete — your temporary resume data has been automatically cleared.
                              </div>
                            )}

                            {/* SCORE DASHBOARD */}
                            <div className="grid grid-cols-2 md:grid-cols-5 gap-6">
                                <MetricCircle score={finalReport.metrics?.communication || 0} label="Communication" color="stroke-purple-500" />
                                <MetricCircle score={finalReport.metrics?.technical_depth ?? finalReport.metrics?.technical ?? 0} label="Technical Depth" color="stroke-indigo-500" />
                                <MetricCircle score={finalReport.metrics?.correctness || 0} label="Correctness" color="stroke-cyan-400" />
                                <MetricCircle score={finalReport.metrics?.confidence || 0} label="Confidence" color="stroke-green-500" />
                                <MetricCircle score={finalReport.overall_score || 0} label="Overall" color="stroke-white" />
                            </div>

                            {/* DETAILED FEEDBACK */}
                            <div className="bg-[#121212] border border-white/5 rounded-[2.5rem] p-10 shadow-2xl">
                                <div className="flex items-center gap-3 mb-10 border-b border-white/5 pb-6">
                                    <HiCheckBadge className="text-purple-500 text-3xl" />
                                    <h3 className="text-2xl font-bold text-white tracking-tight">Section-wise Analysis</h3>
                                </div>
                                <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
                                    {finalReport.section_analysis?.map((item: any, i: number) => (
                                        <div key={i} className="p-8 bg-white/[0.02] border border-white/5 rounded-3xl hover:border-purple-500/30 transition-all group">
                                            <div className="flex justify-between items-center mb-4">
                                                <span className="font-bold text-purple-500 uppercase tracking-[0.2em] text-[10px]">{item.section_name}</span>
                                                <span className="bg-purple-500/10 text-purple-400 px-3 py-1 rounded-full text-[10px] font-black">{item.score}/100</span>
                                            </div>
                                            <p className="text-gray-400 text-sm leading-relaxed font-bold group-hover:text-gray-200 transition-colors">{item.comments}</p>
                                        </div>
                                    ))}
                                </div>
                            </div>

                            {/* CODING ROUND REVIEW */}
                            {finalReport.coding_review && (
                              <div className="bg-[#121212] border border-purple-500/25 rounded-[2.5rem] p-10 shadow-2xl space-y-6">
                                <div className="flex flex-wrap items-center justify-between gap-4 border-b border-white/5 pb-6">
                                  <div className="flex items-center gap-3">
                                    <HiCodeBracket className="text-purple-400 text-3xl" />
                                    <div>
                                      <h3 className="text-2xl font-bold text-white tracking-tight">Coding Round Assessment</h3>
                                      <p className="text-xs text-gray-400 mt-0.5">
                                        {finalReport.coding_review.problem_title} ({finalReport.coding_review.language})
                                      </p>
                                    </div>
                                  </div>
                                  <div className="flex flex-wrap items-center gap-2 text-xs font-black">
                                    <span className="px-3 py-1 rounded-full bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">
                                      Tests: {finalReport.coding_review.passed_tests}/{finalReport.coding_review.total_tests} Passed
                                    </span>
                                    <span className="px-3 py-1 rounded-full bg-white/5 text-gray-300 border border-white/10">
                                      Avg Runtime: {finalReport.coding_review.avg_runtime_ms} ms
                                    </span>
                                  </div>
                                </div>

                                <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
                                  <div className="p-5 rounded-2xl bg-white/[0.02] border border-white/5">
                                    <p className="text-[10px] font-black uppercase tracking-widest text-gray-400">Code Correctness</p>
                                    <p className="text-2xl font-black text-emerald-400 mt-1">{finalReport.coding_review.code_correctness}/100</p>
                                  </div>
                                  <div className="p-5 rounded-2xl bg-white/[0.02] border border-white/5">
                                    <p className="text-[10px] font-black uppercase tracking-widest text-gray-400">Approach Quality</p>
                                    <p className="text-2xl font-black text-purple-400 mt-1">{finalReport.coding_review.approach_quality}/100</p>
                                  </div>
                                  <div className="p-5 rounded-2xl bg-white/[0.02] border border-white/5">
                                    <p className="text-[10px] font-black uppercase tracking-widest text-gray-400">Code Style</p>
                                    <p className="text-2xl font-black text-cyan-400 mt-1">{finalReport.coding_review.style_score}/100</p>
                                  </div>
                                </div>

                                <div className="p-5 rounded-2xl bg-black/40 border border-white/5 text-xs space-y-2">
                                  <div className="flex flex-wrap gap-6 font-mono text-purple-300">
                                    <span>Time: {finalReport.coding_review.time_complexity}</span>
                                    <span>Space: {finalReport.coding_review.space_complexity}</span>
                                  </div>
                                  <p className="text-gray-300">{finalReport.coding_review.complexity_review}</p>
                                  <p className="text-gray-200 font-semibold pt-1">{finalReport.coding_review.review_summary}</p>
                                </div>

                                <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
                                  {finalReport.coding_review.style_feedback && finalReport.coding_review.style_feedback.length > 0 && (
                                    <div className="p-4 rounded-2xl bg-white/[0.02] border border-white/5">
                                      <p className="font-black uppercase tracking-widest text-cyan-400 mb-2">Style & Structure Feedback</p>
                                      <ul className="list-disc list-inside text-gray-300 space-y-1">
                                        {finalReport.coding_review.style_feedback.map((sf, idx) => <li key={idx}>{sf}</li>)}
                                      </ul>
                                    </div>
                                  )}
                                  {finalReport.coding_review.improvements && finalReport.coding_review.improvements.length > 0 && (
                                    <div className="p-4 rounded-2xl bg-white/[0.02] border border-white/5">
                                      <p className="font-black uppercase tracking-widest text-amber-400 mb-2">Suggested Improvements</p>
                                      <ul className="list-disc list-inside text-gray-300 space-y-1">
                                        {finalReport.coding_review.improvements.map((imp, idx) => <li key={idx}>{imp}</li>)}
                                      </ul>
                                    </div>
                                  )}
                                </div>
                              </div>
                            )}

                            {/* PER-QUESTION FEEDBACK */}
                            {finalReport.question_feedback && finalReport.question_feedback.length > 0 && (
                              <div className="bg-[#121212] border border-white/5 rounded-[2.5rem] p-10 shadow-2xl space-y-6">
                                <div className="flex items-center gap-3 border-b border-white/5 pb-6">
                                  <HiCpuChip className="text-purple-500 text-3xl" />
                                  <h3 className="text-2xl font-bold text-white tracking-tight">Per-Question Feedback</h3>
                                </div>
                                <div className="space-y-4">
                                  {finalReport.question_feedback.map((qf, idx) => (
                                    <div key={idx} className="p-6 bg-white/[0.02] border border-white/5 rounded-3xl space-y-4">
                                      <div className="flex items-start justify-between gap-4">
                                        <p className="text-sm font-bold text-white">Q{idx + 1}. {qf.question}</p>
                                        <span className="bg-purple-500/15 text-purple-300 px-3 py-1 rounded-full text-xs font-black shrink-0">{qf.score}/100</span>
                                      </div>
                                      <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
                                        <div>
                                          <p className="font-black uppercase tracking-widest text-green-400 mb-1">Strengths</p>
                                          <ul className="list-disc list-inside text-gray-300 space-y-1">
                                            {(qf.strengths || []).map((s, si) => <li key={si}>{s}</li>)}
                                          </ul>
                                        </div>
                                        <div>
                                          <p className="font-black uppercase tracking-widest text-red-400 mb-1">Weaknesses</p>
                                          <ul className="list-disc list-inside text-gray-300 space-y-1">
                                            {(qf.weaknesses || []).map((w, wi) => <li key={wi}>{w}</li>)}
                                          </ul>
                                        </div>
                                      </div>
                                      {qf.ideal_answer_summary && (
                                        <div className="p-4 rounded-2xl bg-purple-500/5 border border-purple-500/15 text-xs text-gray-300">
                                          <span className="font-black uppercase tracking-widest text-purple-400 block mb-1">Ideal Answer Summary</span>
                                          {qf.ideal_answer_summary}
                                        </div>
                                      )}
                                    </div>
                                  ))}
                                </div>
                              </div>
                            )}
                            
                            <div className="flex flex-col sm:flex-row gap-4">
                              {finalReport.interview_id && (
                                <button
                                  type="button"
                                  onClick={() => downloadInterviewPdf(finalReport.interview_id!)}
                                  className="sm:w-1/2 h-16 bg-white/10 hover:bg-white/20 text-white font-black uppercase tracking-[0.2em] text-xs rounded-2xl transition-all border border-white/15"
                                >
                                  Download PDF Report
                                </button>
                              )}
                              <button 
                                  className="w-full h-16 bg-purple-600 hover:bg-purple-500 text-white font-black uppercase tracking-[0.2em] text-xs rounded-2xl transition-all shadow-xl shadow-purple-600/20"
                                  onClick={() => navigate('/dashboard')}
                              >
                                  Return to Dashboard
                              </button>
                            </div>
                        </div>
                    ) : reportError ? (
                        <div className="flex flex-col items-center justify-center py-32 gap-6 text-center max-w-xl mx-auto">
                            <div className="p-6 rounded-3xl bg-red-500/10 border border-red-500/30 space-y-3">
                                <p className="text-sm font-black uppercase tracking-widest text-red-300">Evaluation Request Failed</p>
                                <p className="text-sm text-gray-200">{reportError}</p>
                            </div>
                            <div className="flex flex-wrap items-center justify-center gap-4">
                                <button
                                    type="button"
                                    onClick={() => handleFinalSubmission(lastSubmittedHistory.length ? lastSubmittedHistory : qnaHistory)}
                                    className="px-6 py-3 bg-purple-600 hover:bg-purple-500 text-white font-black uppercase tracking-widest text-xs rounded-2xl transition-all"
                                >
                                    Retry Analysis
                                </button>
                                <button
                                    type="button"
                                    onClick={() => navigate('/dashboard')}
                                    className="px-6 py-3 bg-white/10 hover:bg-white/20 text-white font-black uppercase tracking-widest text-xs rounded-2xl transition-all"
                                >
                                    Return to Dashboard
                                </button>
                            </div>
                        </div>
                    ) : (
                        <div className="flex flex-col items-center justify-center py-40 gap-8">
                            <Loader />
                            <div className="text-center">
                                <p className="text-xl font-black text-white tracking-[0.3em] uppercase animate-pulse">Analyzing Session Data</p>
                                <p className="mt-4 text-gray-500 text-xs font-bold uppercase tracking-widest">Please wait while we synthesize your performance metrics...</p>
                            </div>
                        </div>
                    )}
                  </div>
              </motion.div>
          )}
      </AnimatePresence>

      <AnimatePresence>
        {isLoading && !isFinalizing && (
            <motion.div 
                exit={{ opacity: 0 }}
                className="fixed inset-0 z-[100] flex flex-col items-center justify-center gap-8" style={{ background: 'linear-gradient(135deg, #020617 0%, #0F172A 50%, #111827 100%)' }}
            >
                <Loader />
                <div className="text-center">
                    <p className="text-lg font-black text-white tracking-[0.4em] uppercase">Initializing Connection</p>
                    <p className="text-gray-500 font-bold uppercase tracking-widest text-[10px] mt-2">{loadingText}</p>
                </div>
            </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
};

export default Interview;
