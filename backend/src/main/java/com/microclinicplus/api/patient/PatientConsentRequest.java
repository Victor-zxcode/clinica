package com.microclinicplus.api.patient;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

public record PatientConsentRequest(@NotNull @AssertTrue Boolean aceito) {
}
