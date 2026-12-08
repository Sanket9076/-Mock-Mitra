import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { useEffect, useState } from "react";
import { motion, AnimatePresence } from "framer-motion";
import {
  HiRocketLaunch,
  HiCpuChip,
  HiChartBar,
  HiSquare3Stack3D,
  HiDocumentText,
  HiTrash,
  HiArrowUpTray,
  HiXMark,
  HiSquares2X2
} from "react-icons/hi2";
import {
  uploadResume,
  getResumeStatus,
  deleteResume,
  getCachedResumeProfile,
  ResumeProfile
} from "../api/resume";
import { extractApiError } from "../api/http";

const MAX_PDF_BYTES = 5 * 1024 * 1024;

const ROLES = [
  {
    id: 'mern',
    title: 'MERN Stack',
    description: 'Evaluate proficiency in MongoDB, Express, React, and Node.js ecosystems.',
    icon: <HiRocketLaunch />,
    color: 'text-fuchsia-500',
    bg: 'bg-fuchsia-500/10'
  },
  {
    id: 'node',
    title: 'Backend Engineering',
    description: 'Test knowledge in Node.js server-side logic and microservices architecture.',
    icon: <HiCpuChip />,
    color: 'text-purple-500',
    bg: 'bg-purple-500/10'
  },
  {
    id: 'java',
    title: 'Java Enterprise',
    description: 'Assessment for JVM tuning, Spring Boot, and enterprise design patterns.',
    icon: <HiSquare3Stack3D />,
    color: 'text-red-500',
    bg: 'bg-red-500/10'
  },
  {
    id: 'data-analyst',
    title: 'Data Analysis',
    description: 'Evaluate statistical modeling, SQL processing, and data visualization skills.',
    icon: <HiChartBar />,
    color: 'text-green-500',
    bg: 'bg-green-500/10'
  },
  {
    id: 'all',
    title: 'All Tracks',
    description: 'Mixed full-spectrum interview spanning MERN, Backend Engineering, Java Enterprise, and Data Analysis.',
    icon: <HiSquares2X2 />,
    color: 'text-amber-400',
    bg: 'bg-amber-500/10'
  }
];

export const InterviewTypes = () => {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const [showResumeModal, setShowResumeModal] = useState<boolean>(false);
  const [focusTrack, setFocusTrack] = useState<string>('auto');
  const [resumeProfile, setResumeProfile] = useState<ResumeProfile | null>(() => getCachedResumeProfile());
  const [uploading, setUploading] = useState<boolean>(false);
  const [deleting, setDeleting] = useState<boolean>(false);
  const [resumeError, setResumeError] = useState<string | null>(null);
  const [resumeNotice, setResumeNotice] = useState<string | null>(null);

  useEffect(() => {
    if (!localStorage.getItem('mock_mitra_token')) {
      navigate('/login');
      return;
    }
    if (searchParams.get('openResume') === '1') {
      setShowResumeModal(true);
    }
  }, [navigate, searchParams]);

  useEffect(() => {
    if (!showResumeModal) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setShowResumeModal(false);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [showResumeModal]);

  const openResumeModal = async () => {
    setShowResumeModal(true);
    setResumeError(null);
    if (!resumeProfile) {
      try {
        const status = await getResumeStatus();
        if (status?.hasResume) {
          setResumeProfile(status);
        }
      } catch {
        // Silent check failure is non-blocking; user can upload a new PDF
      }
    }
  };

  const handleFileChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;

    setResumeError(null);
    setResumeNotice(null);

    const lowerName = file.name.toLowerCase();
    if (!lowerName.endsWith('.pdf') && file.type !== 'application/pdf') {
      setResumeError('Only PDF files (.pdf) are supported.');
      return;
    }
    if (file.size === 0) {
      setResumeError('Selected PDF file is empty.');
      return;
    }
    if (file.size > MAX_PDF_BYTES) {
      setResumeError('PDF file exceeds the 5 MB size limit.');
      return;
    }

    setUploading(true);
    try {
      const profile = await uploadResume(file, focusTrack);
      setResumeProfile(profile);
      setResumeNotice('Resume parsed in memory. Raw PDF was discarded immediately.');
    } catch (err) {
      setResumeError(extractApiError(err, 'Failed to process PDF resume. Please try another file.'));
    } finally {
      setUploading(false);
    }
  };

  const handleDeleteResume = async () => {
    setDeleting(true);
    setResumeError(null);
    setResumeNotice(null);
    try {
      await deleteResume();
      setResumeProfile(null);
      setResumeNotice('Resume data permanently deleted.');
    } catch (err) {
      setResumeError(extractApiError(err, 'Could not delete resume data.'));
    } finally {
      setDeleting(false);
    }
  };

  const handleStartResumeInterview = () => {
    if (!resumeProfile?.hasResume) {
      setResumeError('Please upload a PDF resume first.');
      return;
    }
    const resolvedFocus = focusTrack === 'auto'
      ? (resumeProfile.targetTrack || 'node')
      : focusTrack;
    navigate(`/interview/resume?focusTrack=${encodeURIComponent(resolvedFocus)}`);
  };

  return (
    <main id="main-content" className="min-h-screen text-white pt-40 pb-20 px-6 relative overflow-hidden" style={{ background: 'linear-gradient(135deg, #020617 0%, #0F172A 50%, #111827 100%)' }}>
      
      {/* Lightweight Ambient CSS Mesh Backdrop (3D scenes restricted to landing page) */}
      <div
        className="absolute inset-0 z-0 pointer-events-none opacity-60"
        aria-hidden="true"
        style={{
          backgroundImage: 'radial-gradient(circle at 20% 25%, rgba(168,85,247,0.16), transparent 45%), radial-gradient(circle at 80% 75%, rgba(59,130,246,0.12), transparent 45%), linear-gradient(rgba(124,58,237,0.06) 1px, transparent 1px), linear-gradient(90deg, rgba(124,58,237,0.06) 1px, transparent 1px)',
          backgroundSize: '100% 100%, 100% 100%, 48px 48px, 48px 48px'
        }}
      />

      <div className="relative z-10 max-w-4xl mx-auto text-center mb-16 space-y-4">
        <h1 className="text-4xl md:text-6xl font-bold tracking-tight">Choose your <span className="text-[#A855F7]">path</span>.</h1>
        <p className="text-gray-400 text-lg md:text-xl max-w-xl mx-auto">
          Select a domain or upload your PDF resume. Each section runs <span className="text-white font-semibold">15 questions</span> (10 Easy · 3 Medium · 2 Hard).
        </p>
      </div>

      <div className="relative z-10 grid grid-cols-1 md:grid-cols-2 gap-6 max-w-5xl mx-auto">
        {ROLES.map((role, idx) => (
          <motion.div 
            key={role.id} 
            initial={{ opacity: 0, y: 20 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ delay: idx * 0.1 }}
            className="group"
          >
            <Link to={`/interview/${role.id}`} className="block h-full transition-all duration-300 hover:-translate-y-2">
              <div className="h-full p-8 glass-card rounded-3xl transition-all duration-300 hover:border-[#A855F7]/40 hover:shadow-[0_0_30px_rgba(168,85,247,0.15)] relative overflow-hidden">
                <div className="absolute inset-0 bg-gradient-to-br from-white/5 to-transparent opacity-0 group-hover:opacity-100 transition-opacity" />
                <div className="flex items-start justify-between mb-8">
                  <div className={`w-14 h-14 ${role.bg} rounded-2xl flex items-center justify-center text-3xl ${role.color} transition-transform group-hover:scale-110`}>
                    {role.icon}
                  </div>
                  <span className="text-[10px] font-bold text-gray-400 uppercase tracking-widest pt-2">15 Qs · 10E / 3M / 2H</span>
                </div>
                
                <div className="space-y-4">
                  <h2 className="text-2xl font-bold text-white group-hover:text-[#A855F7] transition-colors">
                    {role.title}
                  </h2>
                  <p className="text-gray-400 leading-relaxed text-base font-medium">
                    {role.description}
                  </p>
                </div>

                <div className="mt-8 flex items-center gap-2 text-sm font-bold text-[#A855F7] opacity-0 group-hover:opacity-100 transition-opacity">
                  Start Session <span className="text-lg">→</span>
                </div>
              </div>
            </Link>
          </motion.div>
        ))}

        {/* RESUME INTERVIEW TRACK */}
        <motion.div
          initial={{ opacity: 0, y: 20 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ delay: 0.4 }}
          className="group md:col-span-2"
        >
          <button
            type="button"
            onClick={openResumeModal}
            className="w-full text-left block transition-all duration-300 hover:-translate-y-1.5"
          >
            <div className="p-8 glass-card rounded-3xl border border-[#A855F7]/30 transition-all duration-300 hover:border-[#A855F7]/60 hover:shadow-[0_0_36px_rgba(168,85,247,0.2)] relative overflow-hidden">
              <div className="flex flex-col md:flex-row md:items-center justify-between gap-6">
                <div className="flex items-start gap-5">
                  <div className="w-14 h-14 bg-cyan-500/10 rounded-2xl flex items-center justify-center text-3xl text-cyan-400 shrink-0 transition-transform group-hover:scale-110">
                    <HiDocumentText />
                  </div>
                  <div className="space-y-2">
                    <div className="flex flex-wrap items-center gap-3">
                      <h2 className="text-2xl font-bold text-white group-hover:text-[#A855F7] transition-colors">
                        Resume Interview
                      </h2>
                      <span className="text-[10px] font-black uppercase tracking-widest px-3 py-1 rounded-full bg-[#A855F7]/20 text-purple-300 border border-[#A855F7]/30">
                        AI Personalized
                      </span>
                      {resumeProfile?.hasResume && (
                        <span className="text-[10px] font-black uppercase tracking-widest px-3 py-1 rounded-full bg-green-500/15 text-green-300 border border-green-500/30">
                          Ready: {resumeProfile.fileName}
                        </span>
                      )}
                    </div>
                    <p className="text-gray-400 leading-relaxed text-base font-medium max-w-2xl">
                      Upload a PDF resume to extract your projects and skills, then answer tailored questions about your own work mixed with domain fundamentals.
                    </p>
                  </div>
                </div>
                <div className="text-sm font-bold text-[#A855F7] shrink-0">
                  {resumeProfile?.hasResume ? 'Configure / Start →' : 'Upload PDF →'}
                </div>
              </div>
            </div>
          </button>
        </motion.div>
      </div>

      {/* RESUME UPLOAD & MANAGEMENT MODAL */}
      <AnimatePresence>
        {showResumeModal && (
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            role="dialog"
            aria-modal="true"
            aria-labelledby="resume-modal-title"
            className="fixed inset-0 z-50 bg-black/80 backdrop-blur-md flex items-center justify-center p-4 overflow-y-auto"
          >
            <motion.div
              initial={{ scale: 0.96, y: 16 }}
              animate={{ scale: 1, y: 0 }}
              exit={{ scale: 0.96, y: 16 }}
              className="w-full max-w-2xl bg-[#0F172A] border border-white/10 rounded-3xl p-6 md:p-8 shadow-2xl space-y-6 my-8"
            >
              <div className="flex items-start justify-between gap-4 border-b border-white/10 pb-4">
                <div>
                  <h3 id="resume-modal-title" className="text-2xl font-bold text-white">Resume Interview Setup</h3>
                  <p className="text-xs text-gray-400 mt-1">
                    PDF resumes are parsed in memory and discarded immediately. Extracted skills/projects auto-expire and can be deleted anytime.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setShowResumeModal(false)}
                  aria-label="Close resume modal"
                  className="p-2 rounded-xl bg-white/5 hover:bg-white/10 text-gray-400 hover:text-white transition-colors"
                >
                  <HiXMark size={20} />
                </button>
              </div>

              {/* COMPANION TRACK MIX SELECTOR */}
              <div className="space-y-2">
                <label className="text-xs font-bold uppercase tracking-widest text-gray-400">
                  Companion Track Mix
                </label>
                <div className="grid grid-cols-2 sm:grid-cols-6 gap-2">
                  {[
                    { id: 'auto', label: 'Auto' },
                    { id: 'all', label: 'All' },
                    { id: 'mern', label: 'MERN' },
                    { id: 'node', label: 'Backend' },
                    { id: 'java', label: 'Java' },
                    { id: 'data-analyst', label: 'Data' }
                  ].map(opt => (
                    <button
                      key={opt.id}
                      type="button"
                      onClick={() => setFocusTrack(opt.id)}
                      className={`py-2 px-3 rounded-xl text-xs font-bold border transition-all ${
                        focusTrack === opt.id
                          ? 'bg-purple-600/30 border-purple-400 text-white'
                          : 'bg-white/5 border-white/10 text-gray-400 hover:text-white'
                      }`}
                    >
                      {opt.label}
                    </button>
                  ))}
                </div>
              </div>

              {/* PDF UPLOAD BOX */}
              <div className="space-y-3">
                <label className="flex flex-col items-center justify-center gap-3 p-6 rounded-2xl border-2 border-dashed border-white/15 hover:border-purple-400/60 bg-white/[0.02] cursor-pointer transition-colors text-center">
                  <HiArrowUpTray className="text-3xl text-purple-400" />
                  <div>
                    <p className="text-sm font-bold text-white">
                      {uploading ? 'Extracting skills & projects...' : 'Click to upload PDF resume (max 5 MB)'}
                    </p>
                    <p className="text-xs text-gray-400 mt-1">Text-based .pdf files only</p>
                  </div>
                  <input
                    type="file"
                    accept=".pdf,application/pdf"
                    disabled={uploading}
                    onChange={handleFileChange}
                    className="hidden"
                  />
                </label>

                {resumeError && (
                  <div role="alert" className="p-3 rounded-xl bg-red-500/10 border border-red-500/30 text-xs text-red-200 font-medium">
                    {resumeError}
                  </div>
                )}
                {resumeNotice && (
                  <div role="status" className="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/30 text-xs text-emerald-200 font-medium">
                    {resumeNotice}
                  </div>
                )}
              </div>

              {/* EXTRACTED RESUME PREVIEW */}
              {resumeProfile?.hasResume && (
                <div className="p-5 rounded-2xl bg-white/[0.03] border border-white/10 space-y-4">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <p className="text-sm font-bold text-white">{resumeProfile.fileName}</p>
                      <p className="text-xs text-gray-400">
                        Recommended Track: <span className="text-purple-300 font-semibold uppercase">{resumeProfile.targetTrack}</span>
                      </p>
                    </div>
                    <button
                      type="button"
                      onClick={handleDeleteResume}
                      disabled={deleting}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-red-500/15 hover:bg-red-500/25 text-red-300 border border-red-500/30 text-xs font-bold transition-colors disabled:opacity-50"
                    >
                      <HiTrash size={14} />
                      {deleting ? 'Deleting...' : 'Delete Resume'}
                    </button>
                  </div>

                  {resumeProfile.experienceSummary && (
                    <p className="text-xs text-gray-300 leading-relaxed">
                      {resumeProfile.experienceSummary}
                    </p>
                  )}

                  {resumeProfile.skills && resumeProfile.skills.length > 0 && (
                    <div>
                      <p className="text-[10px] font-black uppercase tracking-widest text-gray-400 mb-2">Extracted Skills</p>
                      <div className="flex flex-wrap gap-1.5">
                        {resumeProfile.skills.map((skill, idx) => (
                          <span key={idx} className="px-2.5 py-1 rounded-lg bg-purple-500/15 border border-purple-500/25 text-purple-200 text-xs font-semibold">
                            {skill}
                          </span>
                        ))}
                      </div>
                    </div>
                  )}

                  {resumeProfile.projects && resumeProfile.projects.length > 0 && (
                    <div>
                      <p className="text-[10px] font-black uppercase tracking-widest text-gray-400 mb-2">Extracted Projects</p>
                      <div className="space-y-2 max-h-40 overflow-y-auto pr-1">
                        {resumeProfile.projects.map((proj, idx) => (
                          <div key={idx} className="p-3 rounded-xl bg-black/30 border border-white/5 text-xs space-y-1">
                            <p className="font-bold text-white">{proj.name}</p>
                            {proj.summary && <p className="text-gray-400">{proj.summary}</p>}
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              )}

              {/* MODAL ACTIONS */}
              <div className="flex flex-wrap items-center justify-end gap-3 pt-2">
                <button
                  type="button"
                  onClick={() => setShowResumeModal(false)}
                  className="px-5 py-3 rounded-xl bg-white/5 hover:bg-white/10 text-gray-300 text-xs font-bold uppercase tracking-wider transition-colors"
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={handleStartResumeInterview}
                  disabled={!resumeProfile?.hasResume || uploading}
                  className="px-6 py-3 rounded-xl bg-[#A855F7] hover:bg-purple-500 disabled:opacity-40 text-white text-xs font-black uppercase tracking-wider transition-all"
                >
                  Start Resume Interview →
                </button>
              </div>
            </motion.div>
          </motion.div>
        )}
      </AnimatePresence>
    </main>
  );
};
