package com.dayo.careround.patientservice.utils;

import com.dayo.careround.patientservice.exception.BadRequestException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhoneNumbersTest {

    @ParameterizedTest
    @CsvSource({"08031234567,+2348031234567", "+234 803 123 4567,+2348031234567", "002348031234567,+2348031234567",
            "+234(0)803-123-4567,+2348031234567", "+234 0803 123 4567,+2348031234567", "00234 0803 123 4567,+2348031234567", "0703-123-4567,+2347031234567", "0913 123 4567,+2349131234567", "(01) 234 5678,+23412345678", "2348031234567,+2348031234567", "+44 20 7946 0000,+442079460000"})
    void normalises(String in, String out) {
        assertThat(PhoneNumbers.toE164(in, "234")).isEqualTo(out);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "8031234567", "+0803123456", "0803", "0803123456x", "+1234567890123456", "+234803+1234567", "080312345678", "+23480312345678", "080312", "0803123456", "+23480312345", "23480312345"})
    void refusesWithoutRepeatingTheNumber(String in) {
        assertThatThrownBy(() -> PhoneNumbers.toE164(in, "234")).isInstanceOf(BadRequestException.class)
                .hasMessage("phone: must be a valid number, e.g. 08031234567 or +2348031234567");
    }
}
