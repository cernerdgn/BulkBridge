package com.bulkbridge.customer.model;

public record CustomerCsvRecord(
        long rowNumber,
        String customerId,
        String firstName,
        String lastName,
        String nationalId,
        String email,
        String phone,
        String birthDate,
        String createdDate) {}
