package com.mycompany.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "subscription_plans")
public class SubscriptionPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private Integer monthlyPriceInr = 0;

    @Column(nullable = false)
    private Integer ideaLimit = 3;

    @Column(nullable = false)
    private Integer reportLimit = 5;

    @Column(length = 1000)
    private String features;

    private boolean active = true;

    public Long getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Integer getMonthlyPriceInr() { return monthlyPriceInr; }
    public void setMonthlyPriceInr(Integer monthlyPriceInr) { this.monthlyPriceInr = monthlyPriceInr; }
    public Integer getIdeaLimit() { return ideaLimit; }
    public void setIdeaLimit(Integer ideaLimit) { this.ideaLimit = ideaLimit; }
    public Integer getReportLimit() { return reportLimit; }
    public void setReportLimit(Integer reportLimit) { this.reportLimit = reportLimit; }
    public String getFeatures() { return features; }
    public void setFeatures(String features) { this.features = features; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
