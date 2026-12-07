package com.microclinicplus.api.clinic;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.Test;

import com.microclinicplus.api.clinic.ClinicContracts.PaymentRequest;
import com.microclinicplus.api.patient.PatientAddressRequest;
import com.microclinicplus.api.patient.PatientCreateRequest;

class ClinicInputValidationTest {

    @Test
    void acceptsFormattedAndUnformattedCpfAndPhonesWithRequiredDigits() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            PatientAddressRequest address = new PatientAddressRequest(
                    "Rua A", "1", null, "Centro", "São Paulo", "SP", "01001-000");

            PatientCreateRequest formatted = new PatientCreateRequest(
                    "Pessoa", "075.961.243-99", LocalDate.of(1990, 1, 1),
                    "+55 (11) 98765-4321", null, address, null, null, true);
            PatientCreateRequest unformatted = new PatientCreateRequest(
                    "Pessoa", "07596124399", LocalDate.of(1990, 1, 1),
                    "11987654321", null, address, null, null, true);
            PatientCreateRequest invalidPhone = new PatientCreateRequest(
                    "Pessoa", "07596124399", LocalDate.of(1990, 1, 1),
                    "----------", null, address, null, null, true);

            assertThat(validator.validate(formatted)).isEmpty();
            assertThat(validator.validate(unformatted)).isEmpty();
            assertThat(validator.validate(invalidPhone)).isNotEmpty();
        }
    }

    @Test
    void paymentAmountMustFitDatabasePrecisionAndScale() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(new PaymentRequest(
                    1L, "PIX", new BigDecimal("99999999.99"), null))).isEmpty();
            assertThat(validator.validate(new PaymentRequest(
                    1L, "PIX", new BigDecimal("100000000.00"), null))).isNotEmpty();
            assertThat(validator.validate(new PaymentRequest(
                    1L, "PIX", new BigDecimal("10.001"), null))).isNotEmpty();
        }
    }
}