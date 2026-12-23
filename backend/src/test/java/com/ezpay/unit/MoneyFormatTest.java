package com.ezpay.unit;

import com.ezpay.common.util.MoneyFormat;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MoneyFormatTest {

    @Test
    void formatsPaiseInIndianStyle() {
        assertEquals("₹0.00", MoneyFormat.formatInr(0));
        assertEquals("₹100.00", MoneyFormat.formatInr(10_000));
        assertEquals("₹1,00,000.50", MoneyFormat.formatInr(10_000_050));
        assertEquals("-₹250.75", MoneyFormat.formatInr(-25_075));
    }
}
