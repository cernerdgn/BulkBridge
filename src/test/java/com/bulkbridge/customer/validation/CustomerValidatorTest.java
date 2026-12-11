package com.bulkbridge.customer.validation;

import static org.junit.jupiter.api.Assertions.*;

import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.customer.model.CustomerCsvRecord;
import org.junit.jupiter.api.Test;

class CustomerValidatorTest {

    private final CustomerValidator validator = new CustomerValidator();

    @Test
    void shouldAcceptValidCustomer() {

        ValidationResult result =
                validator.validate(createRecord("10000000146", "test@example.com", "2000-01-23"));

        assertTrue(result.isValid());
        assertTrue(result.errors().isEmpty());
    }

    @Test
    void shouldRejectInvalidNationalId() {

        ValidationResult result =
                validator.validate(createRecord("12345678901", "test@example.com", "2000-01-23"));

        assertHasError(result, "nationalId", MessageCode.INVALID_NATIONAL_ID);
    }

    @Test
    void shouldRejectInvalidEmail() {

        ValidationResult result =
                validator.validate(createRecord("10000000146", "invalid-email", "2000-01-23"));

        assertHasError(result, "email", MessageCode.INVALID_EMAIL);
    }

    @Test
    void shouldRejectInvalidDateWithoutThrowingException() {

        ValidationResult result =
                assertDoesNotThrow(
                        () ->
                                validator.validate(
                                        createRecord(
                                                "10000000146", "test@example.com", "2000-02-30")));

        assertHasError(result, "birthDate", MessageCode.INVALID_DATE);
    }

    @Test
    void shouldCollectMultipleErrors() {

        ValidationResult result =
                validator.validate(createRecord("123", "invalid-email", "invalid-date"));

        assertFalse(result.isValid());
        assertEquals(3, result.errors().size());
    }

    @Test
    void shouldRejectMissingEmail() {

        ValidationResult result = validator.validate(createRecord("10000000146", "", "2000-01-23"));

        assertHasError(result, "email", MessageCode.REQUIRED_FIELD);

        assertEquals(1, result.errors().size());
    }

    @Test
    void shouldRejectInvalidDateRange() {

        ValidationResult result =
                validator.validate(createRecord("10000000146", "test@example.com", "2030-01-01"));

        assertHasError(result, "birthDate", MessageCode.INVALID_DATE_RANGE);
    }

    private CustomerCsvRecord createRecord(String nationalId, String email, String birthDate) {

        return new CustomerCsvRecord(
                2,
                "CUST001",
                "Test",
                "Customer",
                nationalId,
                email,
                "5551234567",
                birthDate,
                "2026-12-08");
    }

    @Test
    void rejectsFieldsThatDoNotFitDatabaseColumns() {
        var record =
                new CustomerCsvRecord(
                        2,
                        "C".repeat(101),
                        "N".repeat(101),
                        "L".repeat(101),
                        "10000000146",
                        "a".repeat(250) + "@example.com",
                        "",
                        "2000-01-01",
                        "2026-01-01");
        var result = validator.validate(record);
        assertEquals(
                4,
                result.errors().stream()
                        .filter(error -> error.code().equals(MessageCode.FIELD_TOO_LONG.getCode()))
                        .count());
    }

    @Test
    void rejectsYearZeroWhichPostgresCannotStore() {
        assertHasError(
                validator.validate(createRecord("10000000146", "test@example.com", "0000-01-01")),
                "birthDate",
                MessageCode.INVALID_DATE);
    }

    private void assertHasError(ValidationResult result, String field, MessageCode messageCode) {

        assertFalse(result.isValid());

        assertTrue(
                result.errors().stream()
                        .anyMatch(
                                error ->
                                        error.field().equals(field)
                                                && error.code().equals(messageCode.getCode())));
    }
}
