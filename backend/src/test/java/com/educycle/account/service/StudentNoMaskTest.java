package com.educycle.account.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 学号脱敏（02 §2.3：保留前 4 位与后 2 位，中间以 * 代替）。 */
class StudentNoMaskTest {

    @Test
    void masksLongNumber() {
        assertEquals("2023**01", VerificationService.maskStudentNo("20230001"));
        assertEquals("2023***01", VerificationService.maskStudentNo("202300001"));
    }

    @Test
    void masksShortNumber() {
        assertEquals("1***5", VerificationService.maskStudentNo("12345"));
    }

    @Test
    void nullSafe() {
        assertNull(VerificationService.maskStudentNo(null));
    }

    @Test
    void edgeLengths() {
        assertEquals("", VerificationService.maskStudentNo(""));
        assertEquals("*", VerificationService.maskStudentNo("a"));
        assertEquals("**", VerificationService.maskStudentNo("ab"));
        assertEquals("1*5", VerificationService.maskStudentNo("125"));
    }
}
