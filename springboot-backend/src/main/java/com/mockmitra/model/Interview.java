package com.mockmitra.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Document(collection = "interviews")
public class Interview {

    @Id
    @JsonProperty("_id")
    private String id;

    @Indexed
    private String username;

    private String techStack;

    private Integer overallScore;

    private List<Map<String, Object>> qnaHistory = new ArrayList<>();

    private Map<String, Object> finalReport;

    private Instant date = Instant.now();

    public Interview() {}

    public Interview(String username, String techStack, Integer overallScore,
                     List<Map<String, Object>> qnaHistory, Map<String, Object> finalReport) {
        this.username = username;
        this.techStack = techStack;
        this.overallScore = overallScore;
        this.qnaHistory = qnaHistory != null ? qnaHistory : new ArrayList<>();
        this.finalReport = finalReport;
        this.date = Instant.now();
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getTechStack() {
        return techStack;
    }

    public void setTechStack(String techStack) {
        this.techStack = techStack;
    }

    public Integer getOverallScore() {
        return overallScore;
    }

    public void setOverallScore(Integer overallScore) {
        this.overallScore = overallScore;
    }

    public List<Map<String, Object>> getQnaHistory() {
        return qnaHistory;
    }

    public void setQnaHistory(List<Map<String, Object>> qnaHistory) {
        this.qnaHistory = qnaHistory;
    }

    public Map<String, Object> getFinalReport() {
        return finalReport;
    }

    public void setFinalReport(Map<String, Object> finalReport) {
        this.finalReport = finalReport;
    }

    public Instant getDate() {
        return date;
    }

    public void setDate(Instant date) {
        this.date = date;
    }
}
