package com.bulkbridge.common.message;

public enum MessageCode {
    REQUIRED_FIELD("VAL1001", "Required field is missing"),

    INVALID_NATIONAL_ID("VAL1002", "Invalid national ID"),

    INVALID_EMAIL("VAL1003", "Invalid email format"),

    INVALID_DATE("VAL1004", "Invalid date format"),

    INVALID_PHONE("VAL1005", "Invalid phone number"),

    INVALID_DATE_RANGE("VAL1006", "Invalid date range"),
    FIELD_TOO_LONG("VAL1007", "Field exceeds maximum length"),

    INVALID_FILE("IMP1001", "Invalid CSV file"),

    FILE_SIZE_EXCEEDED("IMP1002", "File size limit exceeded"),

    DUPLICATE_CUSTOMER("IMP1003", "Duplicate customer record"),

    JOB_NOT_FOUND("IMP1004", "Import job not found"),
    JOB_NOT_READY("IMP1005", "Job is still processing"),

    INTERNAL_ERROR("SYS1001", "Unexpected system error"),

    CAPACITY_EXCEEDED("SYS1002", "Processing capacity exceeded");

    private final String code;
    private final String defaultMessage;

    MessageCode(String code, String defaultMessage) {
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public String getCode() {
        return code;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
