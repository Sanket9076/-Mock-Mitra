package com.mockmitra.service;

import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.aggregation.ConditionalOperators;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AnalyticsService {

    private static final DateTimeFormatter LABEL_FMT =
            DateTimeFormatter.ofPattern("MMM dd").withZone(ZoneOffset.UTC);

    private final MongoTemplate mongoTemplate;

    public AnalyticsService(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public Map<String, Object> getUserAnalytics(String username) {
        List<Map<String, Object>> scoreTrends = aggregateScoreTrends(username);
        List<Map<String, Object>> skillRadar = aggregateSkillRadar(username);
        List<Map<String, Object>> weakTopics = aggregateWeakTopics(username);
        List<Map<String, Object>> trackBreakdown = aggregateTrackBreakdown(username);
        Map<String, Object> summary = computeSummary(scoreTrends, trackBreakdown);
        List<Map<String, Object>> recommendedTopics = buildRecommendations(skillRadar, weakTopics, trackBreakdown);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("username", username);
        response.put("summary", summary);
        response.put("score_trends", scoreTrends);
        response.put("skill_radar", skillRadar);
        response.put("weak_topics", weakTopics);
        response.put("track_breakdown", trackBreakdown);
        response.put("recommended_topics", recommendedTopics);
        return response;
    }

    List<Map<String, Object>> aggregateScoreTrends(String username) {
        Aggregation agg = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("username").is(username)),
                Aggregation.sort(Sort.Direction.ASC, "date"),
                Aggregation.project("techStack", "date", "overallScore")
                        .and(ConditionalOperators.ifNull("finalReport.overall_score").thenValueOf("overallScore"))
                        .as("effectiveScore")
                        .and("finalReport.metrics.communication").as("communication")
                        .and("finalReport.metrics.technical_depth").as("technicalDepth")
                        .and("finalReport.metrics.correctness").as("correctness")
                        .and("finalReport.metrics.confidence").as("confidence")
                        .and("finalReport.coding_review.code_correctness").as("codingScore")
        );

        AggregationResults<Document> results = mongoTemplate.aggregate(agg, "interviews", Document.class);
        List<Map<String, Object>> trends = new ArrayList<>();
        int index = 1;
        for (Document doc : results.getMappedResults()) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("session", "S" + index++);
            point.put("techStack", doc.getString("techStack"));
            point.put("score", clampInt(doc.get("effectiveScore")));
            point.put("communication", clampInt(doc.get("communication")));
            point.put("technicalDepth", clampInt(doc.get("technicalDepth")));
            point.put("correctness", clampInt(doc.get("correctness")));
            point.put("confidence", clampInt(doc.get("confidence")));
            if (doc.get("codingScore") instanceof Number) {
                point.put("codingScore", clampInt(doc.get("codingScore")));
            }
            Object rawDate = doc.get("date");
            point.put("date", formatDateLabel(rawDate));
            trends.add(point);
        }
        return trends;
    }

    List<Map<String, Object>> aggregateSkillRadar(String username) {
        Aggregation agg = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("username").is(username)
                        .and("finalReport.metrics").exists(true)),
                Aggregation.group()
                        .avg("finalReport.metrics.communication").as("communication")
                        .avg(ConditionalOperators.ifNull("finalReport.metrics.technical_depth").thenValueOf("finalReport.metrics.technical")).as("technicalDepth")
                        .avg("finalReport.metrics.correctness").as("correctness")
                        .avg("finalReport.metrics.confidence").as("confidence")
                        .avg("finalReport.coding_review.code_correctness").as("coding")
        );

        AggregationResults<Document> results = mongoTemplate.aggregate(agg, "interviews", Document.class);
        Document doc = results.getUniqueMappedResult();

        int comm = doc != null ? clampInt(doc.get("communication")) : 0;
        int tech = doc != null ? clampInt(doc.get("technicalDepth")) : 0;
        int corr = doc != null ? clampInt(doc.get("correctness")) : 0;
        int conf = doc != null ? clampInt(doc.get("confidence")) : 0;
        int coding = (doc != null && doc.get("coding") instanceof Number) ? clampInt(doc.get("coding")) : tech;

        return List.of(
                radarPoint("Communication", comm),
                radarPoint("Technical Depth", tech),
                radarPoint("Correctness", corr),
                radarPoint("Confidence", conf),
                radarPoint("Coding", coding)
        );
    }

    List<Map<String, Object>> aggregateWeakTopics(String username) {
        Aggregation agg = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("username").is(username)
                        .and("finalReport.weak_areas").exists(true)),
                Aggregation.unwind("finalReport.weak_areas"),
                Aggregation.group("finalReport.weak_areas").count().as("count"),
                Aggregation.sort(Sort.Direction.DESC, "count"),
                Aggregation.limit(8)
        );

        AggregationResults<Document> results = mongoTemplate.aggregate(agg, "interviews", Document.class);
        List<Map<String, Object>> weakTopics = new ArrayList<>();
        for (Document doc : results.getMappedResults()) {
            String topic = doc.getString("_id");
            if (topic == null || topic.isBlank()) continue;
            if (topic.toLowerCase(Locale.ROOT).contains("ai service unavailable")) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("topic", topic);
            row.put("count", doc.get("count") instanceof Number n ? n.intValue() : 1);
            weakTopics.add(row);
        }
        return weakTopics;
    }

    List<Map<String, Object>> aggregateTrackBreakdown(String username) {
        Aggregation agg = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("username").is(username)),
                Aggregation.project("techStack")
                        .and(ConditionalOperators.ifNull("finalReport.overall_score").thenValueOf("overallScore"))
                        .as("effectiveScore"),
                Aggregation.group("techStack")
                        .count().as("sessions")
                        .avg("effectiveScore").as("avgScore")
                        .max("effectiveScore").as("bestScore"),
                Aggregation.sort(Sort.Direction.ASC, "avgScore")
        );

        AggregationResults<Document> results = mongoTemplate.aggregate(agg, "interviews", Document.class);
        List<Map<String, Object>> breakdown = new ArrayList<>();
        for (Document doc : results.getMappedResults()) {
            String track = doc.getString("_id");
            if (track == null || track.isBlank()) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("track", track);
            item.put("sessions", doc.get("sessions") instanceof Number n ? n.intValue() : 0);
            item.put("avgScore", clampInt(doc.get("avgScore")));
            item.put("bestScore", clampInt(doc.get("bestScore")));
            breakdown.add(item);
        }
        return breakdown;
    }

    private Map<String, Object> computeSummary(
            List<Map<String, Object>> trends,
            List<Map<String, Object>> trackBreakdown) {
        int totalSessions = trends.size();
        int avgScore = 0;
        int bestScore = 0;
        int delta = 0;

        if (!trends.isEmpty()) {
            int sum = 0;
            for (Map<String, Object> t : trends) {
                int s = (Integer) t.getOrDefault("score", 0);
                sum += s;
                if (s > bestScore) bestScore = s;
            }
            avgScore = Math.round((float) sum / totalSessions);
            if (totalSessions >= 2) {
                int latest = (Integer) trends.get(totalSessions - 1).getOrDefault("score", 0);
                int prev = (Integer) trends.get(totalSessions - 2).getOrDefault("score", 0);
                delta = latest - prev;
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalSessions", totalSessions);
        summary.put("averageScore", avgScore);
        summary.put("bestScore", bestScore);
        summary.put("latestDelta", delta);
        summary.put("tracksPracticed", trackBreakdown.size());
        return summary;
    }

    private List<Map<String, Object>> buildRecommendations(
            List<Map<String, Object>> skillRadar,
            List<Map<String, Object>> weakTopics,
            List<Map<String, Object>> trackBreakdown) {
        List<Map<String, Object>> recs = new ArrayList<>();

        for (int i = 0; i < Math.min(3, weakTopics.size()); i++) {
            String topic = String.valueOf(weakTopics.get(i).get("topic"));
            recs.add(Map.of(
                    "title", topic,
                    "reason", "Flagged across " + weakTopics.get(i).get("count") + " session(s) as a weak area",
                    "priority", "High",
                    "suggestedTrack", trackBreakdown.isEmpty() ? "node" : String.valueOf(trackBreakdown.get(0).get("track"))
            ));
        }

        skillRadar.stream()
                .filter(s -> (Integer) s.getOrDefault("score", 0) > 0 && (Integer) s.getOrDefault("score", 0) < 75)
                .sorted(Comparator.comparingInt(s -> (Integer) s.getOrDefault("score", 0)))
                .limit(2)
                .forEach(s -> {
                    String skill = String.valueOf(s.get("skill"));
                    recs.add(Map.of(
                            "title", "Strengthen " + skill,
                            "reason", "Current average is " + s.get("score") + "/100 across interviews",
                            "priority", ((Integer) s.get("score")) < 55 ? "High" : "Medium",
                            "suggestedTrack", "Coding".equals(skill) ? "mern" : (trackBreakdown.isEmpty() ? "node" : String.valueOf(trackBreakdown.get(0).get("track")))
                    ));
                });

        if (recs.isEmpty() && !trackBreakdown.isEmpty()) {
            Map<String, Object> lowestTrack = trackBreakdown.get(0);
            recs.add(Map.of(
                    "title", "Deep-dive " + lowestTrack.get("track") + " system design & coding",
                    "reason", "Build consistency above " + lowestTrack.get("avgScore") + "/100 average",
                    "priority", "Medium",
                    "suggestedTrack", String.valueOf(lowestTrack.get("track"))
            ));
        }
        return recs;
    }

    private Map<String, Object> radarPoint(String skill, int score) {
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("skill", skill);
        point.put("score", score);
        point.put("fullMark", 100);
        return point;
    }

    private int clampInt(Object raw) {
        if (raw instanceof Number n) {
            return Math.max(0, Math.min(100, (int) Math.round(n.doubleValue())));
        }
        return 0;
    }

    private String formatDateLabel(Object rawDate) {
        if (rawDate instanceof Instant instant) {
            return LABEL_FMT.format(instant);
        }
        if (rawDate instanceof Date d) {
            return LABEL_FMT.format(d.toInstant());
        }
        return "Session";
    }
}
