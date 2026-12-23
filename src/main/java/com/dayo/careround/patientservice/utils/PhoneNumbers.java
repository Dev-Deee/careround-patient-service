package com.dayo.careround.patientservice.utils;

import com.dayo.careround.patientservice.exception.BadRequestException;

/** Turns what staff type into E.164 ("+2348031234567"), or refuses it. The message never repeats the number. */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    public static String toE164(String input, String defaultCountryCode) {
        String s = input == null ? "" : input.strip().replace("(0)", "").replaceAll("[\\s().-]", "");
        if (s.startsWith("00")) {
            s = "+" + s.substring(2);
        } else if (s.startsWith("0")) {
            s = "+" + defaultCountryCode + s.substring(1);
        }
        // "234803 ..." without the plus, only at the length of a mobile number: anything else is ambiguous.
        if (s.matches(defaultCountryCode + "[1-9][0-9]{9}")) {
            s = "+" + s;
        }
        // "+234 0803 ..." is a common way to write it: the 0 only belongs in the national form.
        if (s.startsWith("+" + defaultCountryCode + "0")) {
            s = "+" + defaultCountryCode + s.substring(defaultCountryCode.length() + 2);
        }
        // Nigerian mobiles have 10 digits after +234, landlines 7 to 10; other countries are checked against E.164 only.
        if (!s.matches(s.startsWith("+234") ? "\\+234((70|80|81|90|91)[0-9]{8}|(?!70|80|81|90|91)[1-9][0-9]{6,9})" : "\\+[1-9][0-9]{7,14}")) {
            throw new BadRequestException("phone: must be a valid number, e.g. 08031234567 or +2348031234567");
        }
        return s;
    }
}
