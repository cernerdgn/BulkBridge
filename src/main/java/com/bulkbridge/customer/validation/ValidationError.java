package com.bulkbridge.customer.validation;

import com.bulkbridge.common.message.MessageCode;

public record ValidationError(String field, String code, String message) {

    public static ValidationError of(String field, MessageCode messageCode) {

        return new ValidationError(field, messageCode.getCode(), messageCode.getDefaultMessage());
    }
}
