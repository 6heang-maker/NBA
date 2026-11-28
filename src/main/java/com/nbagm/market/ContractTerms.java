package com.nbagm.market;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

public record ContractTerms(long annualSalary, int years) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ContractTerms fromJson(JsonNode input) {
        JsonNode salary = input.path("annualSalary");
        JsonNode years = input.path("years");
        if (!salary.isIntegralNumber() || !salary.canConvertToLong() || !years.isIntegralNumber() || !years.canConvertToInt()) {
            throw new IllegalArgumentException("Annual salary and contract years must be integers");
        }
        return new ContractTerms(salary.longValue(), years.intValue());
    }

    public boolean isValid() {
        return annualSalary > 0 && years >= FreeAgencyRules.MIN_YEARS && years <= FreeAgencyRules.MAX_YEARS;
    }
}
