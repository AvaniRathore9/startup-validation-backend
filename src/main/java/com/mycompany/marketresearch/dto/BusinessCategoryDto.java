package com.mycompany.marketresearch.dto;

public class BusinessCategoryDto {
    private String code;
    private String name;
    private String parentGroup;

    public BusinessCategoryDto(String code, String name, String parentGroup) {
        this.code = code;
        this.name = name;
        this.parentGroup = parentGroup;
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public String getParentGroup() { return parentGroup; }
}
