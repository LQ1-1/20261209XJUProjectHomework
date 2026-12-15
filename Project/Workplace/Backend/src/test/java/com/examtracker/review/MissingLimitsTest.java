package com.examtracker.review;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MissingLimitsTest {
    @Test
    void ratioAndMinimumMustBothHoldButAbsoluteAndEmptyAreIndependent() {
        var rules = new ReviewData.Limits(30,5,100);
        assertThat(rules.freezes(0,0,0)).isFalse();
        assertThat(rules.freezes(1,1,0)).isTrue();
        assertThat(rules.freezes(10,4,6)).isFalse();
        assertThat(rules.freezes(20,5,15)).isFalse();
        assertThat(rules.freezes(20,6,14)).isTrue();
        assertThat(rules.freezes(500,100,400)).isTrue();
    }
}
