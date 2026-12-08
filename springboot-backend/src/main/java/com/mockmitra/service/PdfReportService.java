package com.mockmitra.service;

import com.mockmitra.model.Interview;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class PdfReportService {

    private static final float MARGIN = 50f;
    private static final float PAGE_WIDTH = PDRectangle.A4.getWidth();
    private static final float PAGE_HEIGHT = PDRectangle.A4.getHeight();
    private static final float CONTENT_WIDTH = PAGE_WIDTH - (2 * MARGIN);
    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    public byte[] generateInterviewReportPdf(Interview interview) {
        if (interview == null) {
            throw new IllegalArgumentException("Interview session not found.");
        }

        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font boldFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regularFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            PdfCursor cursor = new PdfCursor(doc, boldFont, regularFont);

            cursor.writeHeading("Mock Mitra - Technical Interview Report", 18);
            cursor.advance(6);

            Map<String, Object> report = interview.getFinalReport();
            int overallScore = report != null && report.get("overall_score") instanceof Number n
                    ? EvaluationRubric.clampScore(n)
                    : (interview.getOverallScore() != null ? interview.getOverallScore() : 0);

            cursor.writeLine("Candidate: " + safeStr(interview.getUsername()), 11, true);
            cursor.writeLine("Track: " + safeStr(interview.getTechStack()), 11, false);
            cursor.writeLine("Date: " + (interview.getDate() != null ? DATE_FMT.format(interview.getDate()) : "N/A"), 11, false);
            cursor.writeLine("Overall Score: " + overallScore + " / 100", 12, true);
            cursor.advance(10);

            if (report != null && report.get("metrics") instanceof Map<?, ?> metrics) {
                cursor.writeHeading("Rubric Competency Breakdown", 13);
                Object techDepth = metrics.containsKey("technical_depth") ? metrics.get("technical_depth") : metrics.get("technical");
                cursor.writeWrapped("- Communication: " + EvaluationRubric.clampScore(metrics.get("communication")) + "/100", 10);
                cursor.writeWrapped("- Technical Depth: " + EvaluationRubric.clampScore(techDepth) + "/100", 10);
                cursor.writeWrapped("- Correctness: " + EvaluationRubric.clampScore(metrics.get("correctness")) + "/100", 10);
                cursor.writeWrapped("- Confidence: " + EvaluationRubric.clampScore(metrics.get("confidence")) + "/100", 10);
                cursor.advance(8);
            }

            if (report != null && report.get("coding_review") instanceof Map<?, ?> coding) {
                cursor.writeHeading("Coding Round Assessment", 13);
                cursor.writeWrapped(
                        "Problem: " + safeStr(coding.get("problem_title")) + " (" + safeStr(coding.get("language")) + ")", 10);
                cursor.writeWrapped(
                        "Tests Passed: " + safeStr(coding.get("passed_tests")) + "/" + safeStr(coding.get("total_tests"))
                                + " | Avg Runtime: " + safeStr(coding.get("avg_runtime_ms")) + " ms", 10);
                cursor.writeWrapped(
                        "Code Correctness: " + EvaluationRubric.clampScore(coding.get("code_correctness"))
                                + "/100 | Approach Quality: " + EvaluationRubric.clampScore(coding.get("approach_quality"))
                                + "/100 | Style: " + EvaluationRubric.clampScore(coding.get("style_score")) + "/100", 10);
                cursor.writeWrapped(
                        "Complexity: Time " + safeStr(coding.get("time_complexity"))
                                + ", Space " + safeStr(coding.get("space_complexity")), 10);
                cursor.writeWrapped("Review: " + safeStr(coding.get("review_summary")), 10);
                cursor.advance(8);
            }

            if (report != null && report.get("weak_areas") instanceof List<?> weakAreas && !weakAreas.isEmpty()) {
                cursor.writeHeading("Weak Areas", 13);
                for (Object w : weakAreas) {
                    cursor.writeWrapped("- " + safeStr(w), 10);
                }
                cursor.advance(8);
            }

            if (report != null && report.get("improvement_plan") instanceof List<?> plan && !plan.isEmpty()) {
                cursor.writeHeading("Improvement Plan", 13);
                int idx = 1;
                for (Object item : plan) {
                    cursor.writeWrapped(idx++ + ". " + safeStr(item), 10);
                }
                cursor.advance(8);
            }

            if (report != null && report.get("question_feedback") instanceof List<?> qList && !qList.isEmpty()) {
                cursor.writeHeading("Per-Question Feedback", 13);
                int qNum = 1;
                for (Object rawQ : qList) {
                    if (rawQ instanceof Map<?, ?> qf) {
                        cursor.writeWrapped(
                                "Q" + qNum++ + " (" + EvaluationRubric.clampScore(qf.get("score")) + "/100): "
                                        + safeStr(qf.get("question")), 10, true);
                        if (qf.get("ideal_answer_summary") != null) {
                            cursor.writeWrapped("Ideal Summary: " + safeStr(qf.get("ideal_answer_summary")), 9, false);
                        }
                        cursor.advance(4);
                    }
                }
            }

            cursor.close();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to generate PDF interview report.", e);
        }
    }

    private String safeStr(Object value) {
        if (value == null) return "";
        String raw = String.valueOf(value)
                .replace('\u2014', '-')
                .replace('\u2013', '-')
                .replace('\u2018', '\'')
                .replace('\u2019', '\'')
                .replace('\u201C', '"')
                .replace('\u201D', '"')
                .replace('\u2192', '>');
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\t') {
                sb.append(' ');
            } else if (c >= 32 && c <= 255) {
                sb.append(c);
            } else if (c == '\n' || c == '\r') {
                sb.append(' ');
            }
        }
        return sb.toString().trim();
    }

    private static class PdfCursor {
        private final PDDocument doc;
        private final PDType1Font boldFont;
        private final PDType1Font regularFont;
        private PDPageContentStream stream;
        private float y;

        PdfCursor(PDDocument doc, PDType1Font boldFont, PDType1Font regularFont) throws IOException {
            this.doc = doc;
            this.boldFont = boldFont;
            this.regularFont = regularFont;
            newPage();
        }

        private void newPage() throws IOException {
            if (stream != null) {
                stream.close();
            }
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            stream = new PDPageContentStream(doc, page);
            y = PAGE_HEIGHT - MARGIN;
        }

        void writeHeading(String text, float fontSize) throws IOException {
            ensureSpace(fontSize + 10);
            writeRawLine(text, fontSize, true);
            y -= 4;
        }

        void writeLine(String text, float fontSize, boolean bold) throws IOException {
            ensureSpace(fontSize + 6);
            writeRawLine(text, fontSize, bold);
        }

        void writeWrapped(String text, float fontSize) throws IOException {
            writeWrapped(text, fontSize, false);
        }

        void writeWrapped(String text, float fontSize, boolean bold) throws IOException {
            PDType1Font font = bold ? boldFont : regularFont;
            List<String> lines = wrapText(text, font, fontSize, CONTENT_WIDTH);
            for (String line : lines) {
                ensureSpace(fontSize + 5);
                writeRawLine(line, fontSize, bold);
            }
        }

        void advance(float delta) {
            y -= delta;
        }

        void close() throws IOException {
            if (stream != null) {
                stream.close();
                stream = null;
            }
        }

        private void ensureSpace(float needed) throws IOException {
            if (y - needed < MARGIN) {
                newPage();
            }
        }

        private void writeRawLine(String text, float fontSize, boolean bold) throws IOException {
            stream.beginText();
            stream.setFont(bold ? boldFont : regularFont, fontSize);
            stream.newLineAtOffset(MARGIN, y);
            stream.showText(text);
            stream.endText();
            y -= (fontSize + 4.5f);
        }

        private List<String> wrapText(String text, PDType1Font font, float fontSize, float maxWidth) throws IOException {
            if (text == null || text.isEmpty()) {
                return List.of("");
            }
            List<String> lines = new ArrayList<>();
            String[] words = text.split("\\s+");
            StringBuilder current = new StringBuilder();
            for (String word : words) {
                String candidate = current.length() == 0 ? word : current + " " + word;
                float width = font.getStringWidth(candidate) / 1000f * fontSize;
                if (width > maxWidth && current.length() > 0) {
                    lines.add(current.toString());
                    current = new StringBuilder(word);
                } else {
                    current = new StringBuilder(candidate);
                }
            }
            if (current.length() > 0) {
                lines.add(current.toString());
            }
            return lines;
        }
    }
}
