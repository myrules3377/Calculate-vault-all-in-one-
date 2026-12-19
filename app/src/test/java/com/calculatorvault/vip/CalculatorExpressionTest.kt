package com.calculatorvault.vip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorExpressionTest {
    @Test fun respectsOperatorPrecedence() {
        assertEquals("14", calculate("2+3×4"))
    }

    @Test fun supportsNegativeNumbersAndUnarySigns() {
        assertEquals("1", calculate("−2+3"))
        assertEquals("-6", calculate("2×−3"))
        assertEquals("5", calculate("2−−3"))
    }

    @Test fun supportsDecimalNumbers() {
        assertEquals("25", calculate("12.5×2"))
        assertEquals("0.3", calculate("0.1+0.2"))
    }

    @Test fun supportsPostfixPercent() {
        assertEquals("0.5", calculate("50%"))
        assertEquals("10", calculate("100×10%"))
    }

    @Test fun rejectsDivisionByZero() {
        assertNull(calculate("10÷0"))
        assertNull(calculate("10÷(0)"))
    }

    @Test fun rejectsIncompleteAndMalformedExpressions() {
        assertNull(calculate("5+"))
        assertNull(calculate("1..2"))
        assertNull(calculate("2+unknown"))
    }

    @Test fun rejectsExpressionsLongerThanTheSafetyLimit() {
        assertNull(calculate("1+".repeat(70) + "1"))
    }
}
