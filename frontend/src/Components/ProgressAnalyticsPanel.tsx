import React from 'react';
import {
  ResponsiveContainer,
  LineChart,
  Line,
  XAxis,
  YAxis,
  Tooltip,
  CartesianGrid,
  RadarChart,
  PolarGrid,
  PolarAngleAxis,
  PolarRadiusAxis,
  Radar
} from 'recharts';
import {
  HiArrowTrendingUp,
  HiCpuChip,
  HiExclamationTriangle,
  HiLightBulb,
  HiRocketLaunch
} from 'react-icons/hi2';
import { UserAnalyticsResponse } from '../api/analytics';

interface ProgressAnalyticsPanelProps {
  analytics: UserAnalyticsResponse | null;
  onPracticeTrack: (track: string) => void;
}

export const ProgressAnalyticsPanel: React.FC<ProgressAnalyticsPanelProps> = ({
  analytics,
  onPracticeTrack
}) => {
  if (!analytics || analytics.summary.totalSessions === 0) {
    return (
      <div className="h-full rounded-[2.5rem] flex flex-col items-center justify-center text-center p-12 space-y-6"
        style={{
          background: 'rgba(2, 6, 23, 0.5)',
          border: '1px dashed rgba(124, 58, 237, 0.25)',
          backdropFilter: 'blur(12px)'
        }}>
        <HiArrowTrendingUp className="text-5xl text-[#A855F7]/50" />
        <h3 className="text-2xl font-bold text-[#F8FAFC]">No analytics data yet</h3>
        <p className="text-sm text-[#94A3B8] max-w-md">
          Complete at least one interview session to view your score trend, skill radar, weak topics, and recommended practice areas.
        </p>
      </div>
    );
  }

  const { summary, score_trends, skill_radar, weak_topics, recommended_topics } = analytics;
  const deltaSign = summary.latestDelta > 0 ? `+${summary.latestDelta}` : `${summary.latestDelta}`;

  return (
    <div className="h-full overflow-y-auto pr-1 space-y-6 custom-scrollbar">
      {/* KPI SUMMARY */}
      <div className="grid grid-cols-2 xl:grid-cols-4 gap-4">
        <div className="rounded-3xl p-5 bg-[#020617]/60 border border-purple-500/20">
          <p className="text-[10px] font-black uppercase tracking-widest text-[#94A3B8]">Sessions</p>
          <p className="text-3xl font-black text-white mt-1">{summary.totalSessions}</p>
        </div>
        <div className="rounded-3xl p-5 bg-[#020617]/60 border border-purple-500/20">
          <p className="text-[10px] font-black uppercase tracking-widest text-[#94A3B8]">Average Score</p>
          <p className="text-3xl font-black text-[#A855F7] mt-1">{summary.averageScore}%</p>
        </div>
        <div className="rounded-3xl p-5 bg-[#020617]/60 border border-emerald-500/20">
          <p className="text-[10px] font-black uppercase tracking-widest text-[#94A3B8]">Best Score</p>
          <p className="text-3xl font-black text-emerald-400 mt-1">{summary.bestScore}%</p>
        </div>
        <div className="rounded-3xl p-5 bg-[#020617]/60 border border-cyan-500/20">
          <p className="text-[10px] font-black uppercase tracking-widest text-[#94A3B8]">Latest Trend</p>
          <p className={`text-3xl font-black mt-1 ${summary.latestDelta >= 0 ? 'text-cyan-400' : 'text-amber-400'}`}>
            {deltaSign} pts
          </p>
        </div>
      </div>

      {/* CHARTS ROW: LINE TREND + SKILL RADAR */}
      <div className="grid grid-cols-1 xl:grid-cols-12 gap-6">
        <div className="xl:col-span-7 rounded-[2rem] p-6 bg-[#020617]/70 border border-purple-500/20 space-y-4">
          <div className="flex items-center justify-between">
            <h3 className="text-xs font-black uppercase tracking-widest text-[#A855F7] flex items-center gap-2">
              <HiArrowTrendingUp className="text-base" /> Score Trends Over Sessions
            </h3>
            <span className="text-[11px] text-[#94A3B8]">Overall & Technical Depth</span>
          </div>
          <div className="h-64 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={score_trends} margin={{ top: 10, right: 16, left: -12, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" stroke="rgba(148,163,184,0.12)" />
                <XAxis dataKey="session" stroke="#94A3B8" fontSize={11} />
                <YAxis domain={[0, 100]} stroke="#94A3B8" fontSize={11} />
                <Tooltip
                  contentStyle={{
                    backgroundColor: '#0F172A',
                    borderColor: 'rgba(168, 85, 247, 0.35)',
                    borderRadius: '12px',
                    color: '#F8FAFC',
                    fontSize: '12px'
                  }}
                />
                <Line
                  type="monotone"
                  dataKey="score"
                  name="Overall Score"
                  stroke="#A855F7"
                  strokeWidth={3}
                  dot={{ r: 4, fill: '#A855F7' }}
                  activeDot={{ r: 6 }}
                />
                <Line
                  type="monotone"
                  dataKey="technicalDepth"
                  name="Technical Depth"
                  stroke="#06B6D4"
                  strokeWidth={2}
                  dot={{ r: 3, fill: '#06B6D4' }}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
        </div>

        <div className="xl:col-span-5 rounded-[2rem] p-6 bg-[#020617]/70 border border-purple-500/20 space-y-4">
          <div className="flex items-center justify-between">
            <h3 className="text-xs font-black uppercase tracking-widest text-cyan-400 flex items-center gap-2">
              <HiCpuChip className="text-base" /> Skill Areas Radar
            </h3>
            <span className="text-[11px] text-[#94A3B8]">Aggregated Avg</span>
          </div>
          <div className="h-64 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <RadarChart cx="50%" cy="50%" outerRadius="72%" data={skill_radar}>
                <PolarGrid stroke="rgba(148,163,184,0.2)" />
                <PolarAngleAxis dataKey="skill" tick={{ fill: '#CBD5E1', fontSize: 11 }} />
                <PolarRadiusAxis angle={30} domain={[0, 100]} tick={{ fill: '#64748B', fontSize: 9 }} />
                <Radar
                  name="Skill Average"
                  dataKey="score"
                  stroke="#A855F7"
                  fill="#7C3AED"
                  fillOpacity={0.45}
                />
                <Tooltip
                  contentStyle={{
                    backgroundColor: '#0F172A',
                    borderColor: 'rgba(168, 85, 247, 0.35)',
                    borderRadius: '12px',
                    color: '#F8FAFC',
                    fontSize: '12px'
                  }}
                />
              </RadarChart>
            </ResponsiveContainer>
          </div>
        </div>
      </div>

      {/* WEAK-TOPIC DETECTION & RECOMMENDED NEXT PRACTICE TOPICS */}
      <div className="grid grid-cols-1 xl:grid-cols-2 gap-6">
        <div className="rounded-[2rem] p-6 bg-[#020617]/70 border border-red-500/20 space-y-4">
          <h3 className="text-xs font-black uppercase tracking-widest text-red-400 flex items-center gap-2">
            <HiExclamationTriangle className="text-base" /> Weak-Topic Detection
          </h3>
          {weak_topics.length === 0 ? (
            <p className="text-xs text-[#94A3B8]">No recurring weak topics detected yet.</p>
          ) : (
            <div className="space-y-2.5">
              {weak_topics.map((wt, idx) => (
                <div
                  key={idx}
                  className="flex items-center justify-between gap-3 p-3.5 rounded-2xl bg-red-500/5 border border-red-500/15 text-xs"
                >
                  <span className="text-gray-200 font-medium">{wt.topic}</span>
                  <span className="px-2.5 py-0.5 rounded-full bg-red-500/15 text-red-300 font-black shrink-0">
                    {wt.count}x
                  </span>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="rounded-[2rem] p-6 bg-[#020617]/70 border border-emerald-500/20 space-y-4">
          <h3 className="text-xs font-black uppercase tracking-widest text-emerald-400 flex items-center gap-2">
            <HiLightBulb className="text-base" /> Recommended Next Practice Topics
          </h3>
          {recommended_topics.length === 0 ? (
            <p className="text-xs text-[#94A3B8]">Keep practicing across tracks to unlock tailored focus topics.</p>
          ) : (
            <div className="space-y-3">
              {recommended_topics.map((rec, idx) => (
                <div
                  key={idx}
                  className="p-4 rounded-2xl bg-white/[0.03] border border-white/10 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                >
                  <div className="space-y-1">
                    <div className="flex items-center gap-2">
                      <span className="text-xs font-bold text-white">{rec.title}</span>
                      <span className={`px-2 py-0.5 rounded-full text-[10px] font-black uppercase ${
                        rec.priority === 'High'
                          ? 'bg-amber-500/20 text-amber-300'
                          : 'bg-purple-500/20 text-purple-300'
                      }`}>
                        {rec.priority}
                      </span>
                    </div>
                    <p className="text-[11px] text-[#94A3B8]">{rec.reason}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => onPracticeTrack(rec.suggestedTrack || 'node')}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-purple-600/25 hover:bg-purple-600/40 text-purple-200 border border-purple-500/30 text-[11px] font-bold shrink-0 transition-colors"
                  >
                    <HiRocketLaunch size={13} /> Practice
                  </button>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
