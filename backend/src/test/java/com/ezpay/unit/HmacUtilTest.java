package com.ezpay.unit;

import com.ezpay.common.util.HmacUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HmacUtilTest {

    @Test
    void signsAndVerifiesConstantTime() {
        String secret = "ezpay-webhook-secret-key-2026";
        String msg = "1700000000.{\"eventId\":\"e1\"}";
        String sig = HmacUtil.signHex(secret, msg);

        assertEquals(64, sig.length());
        assertTrue(HmacUtil.verifyConstantTime(secret, msg, sig));
        assertTrue(HmacUtil.verifyConstantTime(secret, msg, "sha256=" + sig));
        assertFalse(HmacUtil.verifyConstantTime(secret, msg + " ", sig));
        assertFalse(HmacUtil.verifyConstantTime("wrong-secret", msg, sig));
        assertFalse(HmacUtil.verifyConstantTime(secret, msg, ""));
    }
}
