package com.bulkbridge.customer.validation;

import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.customer.model.CustomerCsvRecord;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class CustomerValidator {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private static final Pattern NATIONAL_ID_PATTERN = Pattern.compile("^[1-9][0-9]{10}$");

    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\+?[0-9]{10,15}$");
    private static final Pattern DATE_PATTERN =
            Pattern.compile("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}");

    public ValidationResult validate(CustomerCsvRecord record) {

        List<ValidationError> errors = new ArrayList<>();

        validateRequired(record.customerId(), "customerId", errors);
        validateRequired(record.firstName(), "firstName", errors);
        validateRequired(record.lastName(), "lastName", errors);
        validateLength(record.customerId(), "customerId", 100, errors);
        validateLength(record.firstName(), "firstName", 100, errors);
        validateLength(record.lastName(), "lastName", 100, errors);
        validateLength(record.email(), "email", 254, errors);

        validateNationalId(record.nationalId(), errors);
        validateEmail(record.email(), errors);
        validatePhone(record.phone(), errors);

        LocalDate birthDate = validateDate(record.birthDate(), "birthDate", errors);

        LocalDate createdDate = validateDate(record.createdDate(), "createdDate", errors);

        if (birthDate != null && createdDate != null && birthDate.isAfter(createdDate)) {

            errors.add(ValidationError.of("birthDate", MessageCode.INVALID_DATE_RANGE));
        }

        return new ValidationResult(errors);
    }

    private boolean validateRequired(String value, String field, List<ValidationError> errors) {

        if (value == null || value.isBlank()) {

            errors.add(ValidationError.of(field, MessageCode.REQUIRED_FIELD));

            return false;
        }

        return true;
    }

    private void validateLength(
            String value, String field, int limit, List<ValidationError> errors) {
        if (value != null && value.length() > limit) {
            errors.add(ValidationError.of(field, MessageCode.FIELD_TOO_LONG));
        }
    }

    private void validateNationalId(String nationalId, List<ValidationError> errors) {

        if (!validateRequired(nationalId, "nationalId", errors)) {
            return;
        }

        if (!isValidNationalId(nationalId)) {

            errors.add(ValidationError.of("nationalId", MessageCode.INVALID_NATIONAL_ID));
        }
    }

    private boolean isValidNationalId(String nationalId) {

        if (!NATIONAL_ID_PATTERN.matcher(nationalId).matches()) {
            return false;
        }

        int oddSum = 0;
        int evenSum = 0;
        int totalSum = 0;

        for (int i = 0; i < 9; i++) {

            int digit = nationalId.charAt(i) - '0';

            if (i % 2 == 0) {
                oddSum += digit;
            } else {
                evenSum += digit;
            }

            totalSum += digit;
        }

        int tenthDigit = Math.floorMod(oddSum * 7 - evenSum, 10);

        int eleventhDigit = (totalSum + tenthDigit) % 10;

        return tenthDigit == nationalId.charAt(9) - '0'
                && eleventhDigit == nationalId.charAt(10) - '0';
    }

    private void validateEmail(String email, List<ValidationError> errors) {

        if (!validateRequired(email, "email", errors)) {
            return;
        }

        if (!EMAIL_PATTERN.matcher(email).matches()) {

            errors.add(ValidationError.of("email", MessageCode.INVALID_EMAIL));
        }
    }

    private void validatePhone(String phone, List<ValidationError> errors) {

        if (phone == null || phone.isBlank()) {
            return;
        }

        if (!PHONE_PATTERN.matcher(phone).matches()) {

            errors.add(ValidationError.of("phone", MessageCode.INVALID_PHONE));
        }
    }

    private LocalDate validateDate(String value, String field, List<ValidationError> errors) {

        if (!validateRequired(value, field, errors)) {
            return null;
        }

        try {
            if (!DATE_PATTERN.matcher(value).matches()) {
                errors.add(ValidationError.of(field, MessageCode.INVALID_DATE));
                return null;
            }
            return LocalDate.parse(value);

        } catch (DateTimeParseException exception) {

            errors.add(ValidationError.of(field, MessageCode.INVALID_DATE));

            return null;
        }
    }
}
