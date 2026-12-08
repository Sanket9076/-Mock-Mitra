import React, { useEffect, useState } from "react";
import Editor from "@monaco-editor/react";
import {
  CodingProblem,
  CodingRunResponse,
  CodingSubmissionPayload,
  getCodingProblems,
  runCodingSubmission
} from "../api/coding";
import { extractApiError } from "../api/http";
import { HiCheckCircle, HiXCircle, HiPlay, HiCodeBracket, HiArrowLeft, HiRocketLaunch } from "react-icons/hi2";

interface CodingRoundPanelProps {
  track: string;
  savedSubmission: CodingSubmissionPayload | null;
  onSaveSubmission: (submission: CodingSubmissionPayload) => void;
  onBackToQna: () => void;
  onCompleteAndFinish: (submission: CodingSubmissionPayload) => void;
}

const LANGUAGES: { id: string; label: string }[] = [
  { id: "javascript", label: "JavaScript (Node.js)" },
  { id: "python", label: "Python 3" },
  { id: "java", label: "Java" }
];

export const CodingRoundPanel: React.FC<CodingRoundPanelProps> = ({
  track,
  savedSubmission,
  onSaveSubmission,
  onBackToQna,
  onCompleteAndFinish
}) => {
  const [problems, setProblems] = useState<CodingProblem[]>([]);
  const [selectedProblemId, setSelectedProblemId] = useState<string>(savedSubmission?.problemId || "");
  const [language, setLanguage] = useState<string>(savedSubmission?.language || "javascript");
  const [codeDrafts, setCodeDrafts] = useState<Record<string, string>>({});
  const [loadingProblems, setLoadingProblems] = useState<boolean>(true);
  const [running, setRunning] = useState<boolean>(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [runResult, setRunResult] = useState<CodingRunResponse | null>(
    savedSubmission
      ? {
          problemId: savedSubmission.problemId,
          problemTitle: savedSubmission.problemTitle,
          language: savedSubmission.language,
          passedCount: savedSubmission.passedCount,
          totalCount: savedSubmission.totalCount,
          allPassed: savedSubmission.totalCount > 0 && savedSubmission.passedCount === savedSubmission.totalCount,
          avgRuntimeMs: savedSubmission.avgRuntimeMs,
          testResults: savedSubmission.testResults
        }
      : null
  );

  useEffect(() => {
    let active = true;
    const load = async () => {
      setLoadingProblems(true);
      setErrorMsg(null);
      try {
        const list = await getCodingProblems(track);
        if (!active) return;
        setProblems(list);
        if (list.length > 0) {
          const initial = savedSubmission?.problemId && list.some(p => p.id === savedSubmission.problemId)
            ? savedSubmission.problemId
            : list[0].id;
          setSelectedProblemId(initial);
          if (savedSubmission?.sourceCode) {
            setCodeDrafts(prev => ({
              ...prev,
              [`${savedSubmission.problemId}:${savedSubmission.language}`]: savedSubmission.sourceCode
            }));
          }
        }
      } catch (err) {
        if (active) {
          setErrorMsg(extractApiError(err, "Unable to load coding problems for this track."));
        }
      } finally {
        if (active) setLoadingProblems(false);
      }
    };
    load();
    return () => { active = false; };
  }, [track, savedSubmission]);

  const currentProblem = problems.find(p => p.id === selectedProblemId) || problems[0];
  const draftKey = currentProblem ? `${currentProblem.id}:${language}` : "";
  const activeCode = currentProblem
    ? (codeDrafts[draftKey] ?? currentProblem.starterCode?.[language] ?? "")
    : "";

  const handleCodeChange = (val: string | undefined) => {
    if (!draftKey) return;
    setCodeDrafts(prev => ({ ...prev, [draftKey]: val ?? "" }));
  };

  const handleRunCode = async () => {
    if (!currentProblem || running) return;
    setRunning(true);
    setErrorMsg(null);
    try {
      const result = await runCodingSubmission(currentProblem.id, language, activeCode);
      setRunResult(result);
    } catch (err) {
      setErrorMsg(extractApiError(err, "Code execution failed. Check Judge0 sandbox configuration."));
    } finally {
      setRunning(false);
    }
  };

  const buildPayload = (): CodingSubmissionPayload | null => {
    if (!currentProblem) return null;
    const matchingRun = runResult && runResult.problemId === currentProblem.id && runResult.language === language
      ? runResult
      : null;
    return {
      problemId: currentProblem.id,
      problemTitle: currentProblem.title,
      language,
      sourceCode: activeCode,
      passedCount: matchingRun ? matchingRun.passedCount : 0,
      totalCount: matchingRun ? matchingRun.totalCount : (currentProblem.testCases?.length || 0),
      avgRuntimeMs: matchingRun ? matchingRun.avgRuntimeMs : 0,
      testResults: matchingRun ? matchingRun.testResults : []
    };
  };

  const handleSaveAndBack = () => {
    const payload = buildPayload();
    if (payload) {
      onSaveSubmission(payload);
    }
    onBackToQna();
  };

  const handleFinishWithCode = () => {
    const payload = buildPayload();
    if (payload) {
      onCompleteAndFinish(payload);
    }
  };

  if (loadingProblems) {
    return (
      <div className="flex-1 flex items-center justify-center p-8 text-gray-300 text-sm font-bold uppercase tracking-widest">
        Loading coding round problems...
      </div>
    );
  }

  return (
    <div className="flex-1 p-4 grid grid-cols-12 gap-4 overflow-y-auto lg:overflow-hidden">
      {/* LEFT: PROBLEM STATEMENT & TEST CASES */}
      <div className="col-span-12 lg:col-span-5 bg-[#121212] border border-white/5 rounded-3xl p-6 flex flex-col gap-5 overflow-y-auto custom-scrollbar">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-white/5 pb-4">
          <div className="flex items-center gap-2 text-purple-400">
            <HiCodeBracket className="text-xl" />
            <span className="text-xs font-black uppercase tracking-widest">Coding Round</span>
          </div>
          <button
            type="button"
            onClick={onBackToQna}
            className="inline-flex items-center gap-1.5 text-xs font-bold text-gray-300 hover:text-white px-3 py-1.5 rounded-xl bg-white/5 hover:bg-white/10 transition-colors"
          >
            <HiArrowLeft size={14} /> Back to Voice Q&A
          </button>
        </div>

        {/* PROBLEM TABS */}
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="Coding problems">
          {problems.map((p, idx) => (
            <button
              key={p.id}
              type="button"
              role="tab"
              aria-selected={currentProblem?.id === p.id}
              onClick={() => {
                setSelectedProblemId(p.id);
                setErrorMsg(null);
              }}
              className={`px-3 py-1.5 rounded-xl text-xs font-bold border focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-purple-400 transition-all ${
                currentProblem?.id === p.id
                  ? "bg-purple-600/25 border-purple-400 text-white"
                  : "bg-white/5 border-white/10 text-gray-400 hover:text-white"
              }`}
            >
              Problem {idx + 1}: {p.title}
            </button>
          ))}
        </div>

        {currentProblem && (
          <div className="space-y-5 text-sm">
            <div className="flex items-center justify-between gap-3">
              <h2 className="text-xl font-bold text-white">{currentProblem.title}</h2>
              <span className="px-2.5 py-1 rounded-full text-[10px] font-black uppercase tracking-wider bg-purple-500/15 text-purple-300 border border-purple-500/30">
                {currentProblem.difficulty}
              </span>
            </div>

            <p className="text-gray-300 leading-relaxed text-xs md:text-sm">
              {currentProblem.description}
            </p>

            {/* EXAMPLES */}
            {currentProblem.examples?.length > 0 && (
              <div className="space-y-3">
                <p className="text-[10px] font-black uppercase tracking-widest text-gray-400">Examples</p>
                {currentProblem.examples.map((ex, idx) => (
                  <div key={idx} className="p-3.5 rounded-2xl bg-black/40 border border-white/5 text-xs space-y-1.5 font-mono">
                    <div>
                      <span className="text-gray-500">Input: </span>
                      <pre className="inline text-gray-200 whitespace-pre-wrap">{ex.input}</pre>
                    </div>
                    <div>
                      <span className="text-gray-500">Output: </span>
                      <span className="text-emerald-300">{ex.output}</span>
                    </div>
                    {ex.explanation && (
                      <p className="font-sans text-gray-400 pt-1">{ex.explanation}</p>
                    )}
                  </div>
                ))}
              </div>
            )}

            {/* RUN TEST RESULTS */}
            {runResult && runResult.problemId === currentProblem.id && (
              <div className="space-y-3 pt-2 border-t border-white/10">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-black uppercase tracking-widest text-gray-300">
                    Test Results: {runResult.passedCount}/{runResult.totalCount} Passed
                  </span>
                  <span className="text-xs font-mono text-purple-300">
                    Avg runtime: {runResult.avgRuntimeMs} ms
                  </span>
                </div>
                <div className="space-y-2">
                  {runResult.testResults.map((tr) => (
                    <div
                      key={tr.testCaseId}
                      className={`p-3 rounded-2xl border text-xs space-y-1 ${
                        tr.passed
                          ? "bg-emerald-500/10 border-emerald-500/25"
                          : "bg-red-500/10 border-red-500/25"
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="flex items-center gap-1.5 font-bold text-white">
                          {tr.passed ? (
                            <HiCheckCircle className="text-emerald-400 text-base" />
                          ) : (
                            <HiXCircle className="text-red-400 text-base" />
                          )}
                          Case #{tr.testCaseId} {tr.hidden ? "(Hidden)" : ""} — {tr.statusDescription}
                        </span>
                        <span className="font-mono text-[11px] text-gray-300">
                          {tr.runtimeMs >= 0 ? `${tr.runtimeMs} ms` : "—"}
                        </span>
                      </div>
                      {!tr.hidden && (
                        <div className="font-mono text-[11px] text-gray-300 space-y-0.5 pt-1">
                          <div>Expected: <span className="text-emerald-300">{tr.expectedOutput}</span></div>
                          <div>Actual: <span className={tr.passed ? "text-emerald-300" : "text-red-300"}>{tr.actualOutput || "(empty)"}</span></div>
                        </div>
                      )}
                      {(tr.compileOutput || tr.stderr) && (
                        <pre className="mt-1 p-2 rounded-lg bg-black/50 text-red-200 text-[11px] whitespace-pre-wrap overflow-x-auto">
                          {tr.compileOutput || tr.stderr}
                        </pre>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}
      </div>

      {/* RIGHT: MONACO EDITOR & CONTROLS */}
      <div className="col-span-12 lg:col-span-7 bg-[#121212] border border-white/5 rounded-3xl p-5 flex flex-col gap-4 overflow-hidden">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <label htmlFor="coding-lang-select" className="text-xs font-bold uppercase tracking-widest text-gray-400">
              Language
            </label>
            <select
              id="coding-lang-select"
              value={language}
              onChange={(e) => setLanguage(e.target.value)}
              className="bg-black/60 border border-white/15 rounded-xl px-3 py-1.5 text-xs font-bold text-white focus:outline-none focus:border-purple-400"
            >
              {LANGUAGES.map((lang) => (
                <option key={lang.id} value={lang.id}>{lang.label}</option>
              ))}
            </select>
          </div>

          <button
            type="button"
            onClick={handleRunCode}
            disabled={running || !currentProblem}
            aria-label="Run code against Judge0 test cases"
            className="inline-flex items-center gap-2 px-5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 text-white text-xs font-black uppercase tracking-wider focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-300 transition-all"
          >
            <HiPlay size={15} />
            {running ? "Running Sandbox..." : "Run Code"}
          </button>
        </div>

        {errorMsg && (
          <div role="alert" className="p-3 rounded-xl bg-red-500/10 border border-red-500/30 text-xs text-red-200 font-medium">
            {errorMsg}
          </div>
        )}

        <div className="flex-1 min-h-[300px] rounded-2xl overflow-hidden border border-white/10 bg-[#1e1e1e]">
          <Editor
            height="100%"
            language={language}
            theme="vs-dark"
            value={activeCode}
            onChange={handleCodeChange}
            options={{
              minimap: { enabled: false },
              fontSize: 13,
              automaticLayout: true,
              scrollBeyondLastLine: false,
              wordWrap: "on"
            }}
          />
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
          <button
            type="button"
            onClick={handleSaveAndBack}
            className="px-4 py-3 rounded-xl bg-white/5 hover:bg-white/10 text-gray-200 text-xs font-bold uppercase tracking-wider transition-colors"
          >
            Save Code & Return to Q&A
          </button>

          <button
            type="button"
            onClick={handleFinishWithCode}
            disabled={!currentProblem || running}
            className="inline-flex items-center gap-2 px-6 py-3 rounded-xl bg-purple-600 hover:bg-purple-500 disabled:opacity-40 text-white text-xs font-black uppercase tracking-wider transition-all shadow-lg shadow-purple-600/20"
          >
            <HiRocketLaunch size={15} />
            Submit & Generate Final Report
          </button>
        </div>
      </div>
    </div>
  );
};
