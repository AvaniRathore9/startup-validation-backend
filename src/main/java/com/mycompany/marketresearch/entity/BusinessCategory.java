package com.mycompany.marketresearch.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(
    name = "business_categories",
    indexes = {
        @Index(name = "uk_category_code", columnList = "code", unique = true)
    }
)
public class BusinessCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 60)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "parent_group", nullable = false, length = 60)
    private String parentGroup;

    @Column(name = "osm_filter", nullable = false, length = 500)
    private String osmFilter;

    public BusinessCategory() {}

    public BusinessCategory(String code, String name, String parentGroup, String osmFilter) {
        this.code = code;
        this.name = name;
        this.parentGroup = parentGroup;
        this.osmFilter = osmFilter;
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getParentGroup() { return parentGroup; }
    public void setParentGroup(String parentGroup) { this.parentGroup = parentGroup; }
    public String getOsmFilter() { return osmFilter; }
    public void setOsmFilter(String osmFilter) { this.osmFilter = osmFilter; }
}
