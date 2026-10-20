package com.example.stockup.core;

/**
 * 任务列表排序方式（大图界面与 HUD 共用）。
 */
public enum SortMode {

    /** 按"缺"降序、完成项沉底（默认，与 HUD 一致）。 */
    MISSING_DESC("按缺少量"),
    /** 按名称升序（中文按码点）。 */
    NAME("按名称");

    private final String displayName;

    SortMode(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    /** 下一个（界面上点一下就切换）。 */
    public SortMode next() {
        return this == MISSING_DESC ? NAME : MISSING_DESC;
    }

    /** 容错解析：认 {@code name}/{@code MISSING_DESC} 等写法，认不出给默认。 */
    public static SortMode fromString(String value) {
        if (value == null) {
            return MISSING_DESC;
        }
        String v = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (v.equals("name") || v.equals("name_asc") || v.equals("按名称")) {
            return NAME;
        }
        return MISSING_DESC;
    }

    public String jsonValue() {
        return this == NAME ? "name" : "missingDesc";
    }
}
