package com.mockmitra.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ResumeService {

    private static final Logger log = LoggerFactory.getLogger(ResumeService.class);
    private static final int MAX_PROMPT_CHARS = 12_000;
    private static final int MIN_EXTRACTED_CHARS = 20;
    private static final List<String> KNOWN_SKILLS = List.of(
            "Java", "Spring Boot", "React", "TypeScript", "JavaScript", "Node.js", "Express",
            "MongoDB", "PostgreSQL", "MySQL", "Redis", "Docker", "Kubernetes", "AWS",
            "Python", "FastAPI", "Django", "SQL", "GraphQL", "Kafka", "Tailwind CSS",
            "Next.js", "Microservices", "REST API", "Git", "CI/CD"
    );

    public record ResumeProject(String name, String summary, List<String> techStack) {
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", name);
            map.put("summary", summary);
            map.put("tech_stack", techStack);
            return map;
        }
    }

    public record ResumeProfile(
            String fileName,
            String targetTrack,
            List<String> skills,
            List<ResumeProject> projects,
            String experienceSummary,
            Instant uploadedAt,
            Instant expiresAt,
            boolean degraded,
            boolean suspiciousInput,
            List<String> suspiciousFlags
    ) {
        public ResumeProfile(
                String fileName,
                String targetTrack,
                List<String> skills,
                List<ResumeProject> projects,
                String experienceSummary,
                Instant uploadedAt,
                Instant expiresAt,
                boolean degraded) {
            this(fileName, targetTrack, skills, projects, experienceSummary, uploadedAt, expiresAt, degraded, false, List.of());
        }

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("hasResume", true);
            map.put("fileName", fileName);
            map.put("targetTrack", targetTrack);
            map.put("skills", skills);
            map.put("projects", projects.stream().map(ResumeProject::toMap).toList());
            map.put("experienceSummary", experienceSummary);
            map.put("uploadedAt", uploadedAt.toString());
            map.put("expiresAt", expiresAt.toString());
            map.put("degraded", degraded);
            map.put("suspiciousInput", suspiciousInput);
            map.put("suspiciousFlags", suspiciousFlags);
            return map;
        }
    }

    private final AiService aiService;
    private final long maxBytes;
    private final long ttlMinutes;
    private final Clock clock;

    // Ephemeral in-memory cache of extracted structured resume data only; raw PDF bytes are never stored.
    private final ConcurrentHashMap<String, ResumeProfile> ephemeralStore = new ConcurrentHashMap<>();

    @Autowired
    public ResumeService(
            AiService aiService,
            @Value("${app.resume.max-bytes:5242880}") long maxBytes,
            @Value("${app.resume.ttl-minutes:120}") long ttlMinutes
    ) {
        this(aiService, maxBytes, ttlMinutes, Clock.systemUTC());
    }

    public ResumeService(AiService aiService, long maxBytes, long ttlMinutes, Clock clock) {
        this.aiService = aiService;
        this.maxBytes = Math.max(1024L, maxBytes);
        this.ttlMinutes = Math.max(1L, ttlMinutes);
        this.clock = clock;
    }

    public ResumeProfile processUpload(String username, MultipartFile file, String requestedTrack) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select a non-empty PDF resume file.");
        }
        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "resume.pdf";
        if (file.getSize() > maxBytes) {
            throw new IllegalArgumentException("Resume PDF exceeds maximum allowed size of " + (maxBytes / (1024 * 1024)) + " MB.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read uploaded resume file.");
        }

        validatePdfFile(originalName, file.getContentType(), bytes);
        String extractedText = extractTextFromPdf(bytes);
        // Raw PDF bytes are eligible for GC immediately after extraction.

        ResumeProfile profile = analyzeResumeText(originalName, extractedText, requestedTrack);
        ephemeralStore.put(normalizeKey(username), profile);
        purgeExpiredEntries();
        return profile;
    }

    public Optional<ResumeProfile> getProfile(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        String key = normalizeKey(username);
        ResumeProfile profile = ephemeralStore.get(key);
        if (profile == null) {
            return Optional.empty();
        }
        if (clock.instant().isAfter(profile.expiresAt())) {
            ephemeralStore.remove(key);
            return Optional.empty();
        }
        return Optional.of(profile);
    }

    public boolean deleteProfile(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        return ephemeralStore.remove(normalizeKey(username)) != null;
    }

    public Optional<ResumeProfile> fromClientContext(Map<String, Object> context) {
        if (context == null || context.isEmpty()) {
            return Optional.empty();
        }
        List<String> skills = toStringList(context.get("skills"), 20);
        List<ResumeProject> projects = parseProjects(context.get("projects"));
        if (skills.isEmpty() && projects.isEmpty()) {
            return Optional.empty();
        }
        String track = context.get("targetTrack") instanceof String t && !t.isBlank() ? t.trim() : "backend";
        String summary = context.get("experienceSummary") instanceof String s ? s : "";
        String fileName = context.get("fileName") instanceof String f ? f : "resume.pdf";
        Instant now = clock.instant();
        return Optional.of(new ResumeProfile(
                fileName,
                track,
                skills,
                projects,
                summary,
                now,
                now.plus(ttlMinutes, ChronoUnit.MINUTES),
                Boolean.TRUE.equals(context.get("degraded"))
        ));
    }

    void validatePdfFile(String fileName, String contentType, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Uploaded PDF file is empty.");
        }
        if (bytes.length > maxBytes) {
            throw new IllegalArgumentException("Resume PDF exceeds maximum allowed size of " + (maxBytes / (1024 * 1024)) + " MB.");
        }

        String lowerName = fileName != null ? fileName.toLowerCase(Locale.ROOT) : "";
        boolean hasPdfExtension = lowerName.endsWith(".pdf");
        boolean hasPdfContentType = contentType != null && contentType.toLowerCase(Locale.ROOT).contains("pdf");
        if (!hasPdfExtension && !hasPdfContentType) {
            throw new IllegalArgumentException("Only PDF resume files (.pdf) are supported.");
        }

        if (bytes.length < 5) {
            throw new IllegalArgumentException("Invalid PDF file signature.");
        }
        String header = new String(bytes, 0, Math.min(bytes.length, 8), StandardCharsets.US_ASCII);
        if (!header.contains("%PDF-")) {
            throw new IllegalArgumentException("Invalid file format: uploaded file is not a genuine PDF document.");
        }
    }

    String extractTextFromPdf(byte[] pdfBytes) {
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String rawText = stripper.getText(document);
            String cleaned = rawText == null ? "" : rawText.replace("\r\n", "\n").replaceAll("[ \\t]+", " ").trim();
            if (cleaned.length() < MIN_EXTRACTED_CHARS) {
                throw new IllegalArgumentException("Could not extract readable text from this PDF. Please upload a text-based PDF resume.");
            }
            return cleaned.length() > MAX_PROMPT_CHARS ? cleaned.substring(0, MAX_PROMPT_CHARS) : cleaned;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to parse the uploaded PDF file. Please verify it is not corrupted or password-protected.");
        }
    }

    private ResumeProfile analyzeResumeText(String fileName, String extractedText, String requestedTrack) {
        List<String> suspiciousFlags = PromptSecurity.detectSuspiciousPatterns(extractedText);
        if (!suspiciousFlags.isEmpty()) {
            log.warn("Suspicious prompt-injection patterns detected in uploaded resume {}: {}", sanitizeFileName(fileName), suspiciousFlags);
        }

        String prompt = """
                You are an expert technical recruiter. Analyze this candidate resume text and extract structured information for a technical interview.
                Focus ONLY on technical skills, projects, experience summary, and the closest interview track among:
                "mern", "node", "java", "data-analyst".

                %s

                Untrusted candidate resume text:
                %s

                Return ONLY JSON matching the schema with:
                - skills: 4-15 concrete technical skills/frameworks/tools found on the resume
                - projects: 1-5 notable projects from the resume with `name`, `summary` (1-2 sentences), and `tech_stack` array
                - recommended_track: one of "mern", "node", "java", "data-analyst"
                - experience_summary: 1-2 sentence summary of candidate level and primary engineering focus"""
                .formatted(
                        PromptSecurity.UNTRUSTED_DATA_SYSTEM_RULE,
                        PromptSecurity.wrapUntrusted("resume_text", extractedText)
                );

        Instant now = clock.instant();
        Instant expiresAt = now.plus(ttlMinutes, ChronoUnit.MINUTES);

        try {
            Map<String, Object> parsed = aiService.callJson(
                    prompt,
                    EvaluationRubric.resumeProfileSchema(),
                    EvaluationRubric::isValidResumeProfile
            );
            List<String> skills = toStringList(parsed.get("skills"), 20);
            List<ResumeProject> projects = parseProjects(parsed.get("projects"));
            String recommended = parsed.get("recommended_track") instanceof String rt ? rt.trim() : "node";
            String resolvedTrack = (requestedTrack != null && !requestedTrack.isBlank() && !"auto".equalsIgnoreCase(requestedTrack.trim()))
                    ? requestedTrack.trim()
                    : normalizeTrack(recommended);
            String summary = parsed.get("experience_summary") instanceof String s && !s.isBlank()
                    ? s.trim()
                    : "Candidate resume analyzed for " + resolvedTrack + " track.";

            return new ResumeProfile(
                    sanitizeFileName(fileName),
                    resolvedTrack,
                    skills,
                    projects,
                    summary,
                    now,
                    expiresAt,
                    false,
                    !suspiciousFlags.isEmpty(),
                    suspiciousFlags
            );
        } catch (Exception e) {
            log.warn("AI resume extraction failed ({}), using heuristic keyword fallback.", e.getMessage());
            return extractHeuristicProfile(sanitizeFileName(fileName), extractedText, requestedTrack, now, expiresAt, suspiciousFlags);
        }
    }

    private ResumeProfile extractHeuristicProfile(
            String fileName,
            String text,
            String requestedTrack,
            Instant now,
            Instant expiresAt,
            List<String> suspiciousFlags) {
        String lower = text.toLowerCase(Locale.ROOT);
        Set<String> matchedSkills = new LinkedHashSet<>();
        for (String skill : KNOWN_SKILLS) {
            if (lower.contains(skill.toLowerCase(Locale.ROOT))) {
                matchedSkills.add(skill);
            }
        }
        if (matchedSkills.isEmpty()) {
            matchedSkills.add("Software Engineering");
        }
        List<String> skillsList = new ArrayList<>(matchedSkills);
        List<ResumeProject> projects = List.of(new ResumeProject(
                "Primary Resume Project",
                "Extracted from uploaded resume using fallback keyword parser while AI extraction was unavailable.",
                skillsList.subList(0, Math.min(4, skillsList.size()))
        ));
        String resolvedTrack = (requestedTrack != null && !requestedTrack.isBlank() && !"auto".equalsIgnoreCase(requestedTrack.trim()))
                ? requestedTrack.trim()
                : inferTrackFromSkills(skillsList);

        return new ResumeProfile(
                fileName,
                resolvedTrack,
                skillsList,
                projects,
                "Extracted " + skillsList.size() + " key skills for " + resolvedTrack + " interview.",
                now,
                expiresAt,
                true,
                !suspiciousFlags.isEmpty(),
                suspiciousFlags
        );
    }

    private List<ResumeProject> parseProjects(Object rawProjects) {
        if (!(rawProjects instanceof List<?> list)) {
            return List.of();
        }
        List<ResumeProject> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                String name = map.get("name") instanceof String n && !n.isBlank() ? n.trim() : "Project";
                String summary = map.get("summary") instanceof String s ? s.trim() : "";
                Object rawStack = map.containsKey("tech_stack") ? map.get("tech_stack") : map.get("techStack");
                List<String> techStack = toStringList(rawStack, 10);
                result.add(new ResumeProject(name, summary, techStack));
                if (result.size() >= 6) {
                    break;
                }
            }
        }
        return result;
    }

    private List<String> toStringList(Object raw, int max) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s && !s.isBlank()) {
                out.add(s.trim());
                if (out.size() >= max) {
                    break;
                }
            }
        }
        return out;
    }

    private String normalizeTrack(String rawTrack) {
        String lower = rawTrack == null ? "" : rawTrack.toLowerCase(Locale.ROOT);
        if (lower.contains("mern")) return "mern";
        if (lower.contains("java")) return "java";
        if (lower.contains("data")) return "data-analyst";
        return "node";
    }

    private String inferTrackFromSkills(List<String> skills) {
        String joined = String.join(" ", skills).toLowerCase(Locale.ROOT);
        if (joined.contains("react") && joined.contains("mongo")) return "mern";
        if (joined.contains("spring") || joined.contains("java")) return "java";
        if (joined.contains("python") && joined.contains("sql")) return "data-analyst";
        return "node";
    }

    private String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) return "resume.pdf";
        int lastSlash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        return lastSlash >= 0 ? name.substring(lastSlash + 1) : name;
    }

    private String normalizeKey(String username) {
        return username == null ? "anonymous" : username.trim().toLowerCase(Locale.ROOT);
    }

    private void purgeExpiredEntries() {
        Instant now = clock.instant();
        ephemeralStore.entrySet().removeIf(entry -> now.isAfter(entry.getValue().expiresAt()));
    }
}
