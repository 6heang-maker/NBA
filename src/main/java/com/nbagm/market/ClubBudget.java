package com.nbagm.market;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.List;

/** All money is stored and checked in integer dollars. */
public record ClubBudget(long salaryCap, long payroll, long reservedSalary, int rosterSize, int reservedSlots) {
    public static final int MIN_ROSTER = 10;
    public static final int MAX_ROSTER = 15;

    @JsonProperty public long capRoom() { return salaryCap - payroll - reservedSalary; }
    @JsonProperty public int openSlots() { return MAX_ROSTER - rosterSize - reservedSlots; }

    public ClubBudget project(long salaryChange, int playerChange) {
        return new ClubBudget(salaryCap, payroll + salaryChange, reservedSalary, rosterSize + playerChange, reservedSlots);
    }

    public ClubBudget reserve(long salaryChange, int slotChange) {
        return new ClubBudget(salaryCap, payroll, reservedSalary + salaryChange, rosterSize, reservedSlots + slotChange);
    }

    public List<Violation> violations() {
        return violations(true);
    }

    public List<Violation> violations(boolean requireMinimum) {
        List<Violation> violations = new ArrayList<>();
        if (capRoom() < 0) violations.add(Violation.HARD_CAP);
        if (requireMinimum && rosterSize < MIN_ROSTER) violations.add(Violation.ROSTER_MINIMUM);
        if (openSlots() < 0) violations.add(Violation.ROSTER_MAXIMUM);
        return violations;
    }

    public enum Violation {
        HARD_CAP("샐러리캡을 초과합니다. 진행 중인 FA 제안의 예약 연봉도 포함됩니다."),
        ROSTER_MINIMUM("실제 소속 선수는 최소 10명이어야 합니다."),
        ROSTER_MAXIMUM("소속 선수와 예약된 FA 자리를 합해 최대 15명이어야 합니다.");

        private final String message;

        Violation(String message) { this.message = message; }
        public String message() { return message; }
    }
}
