package com.ezpay.common.util;

import java.util.Locale;

public final class MoneyFormat {

    private MoneyFormat() {
    }

    /** Formats paise as Indian Rupees string (en-IN lakh/crore grouping) strictly for display/audit descriptions. */
    public static String formatInr(long paise) {
        long abs = Math.abs(paise);
        long rupees = abs / 100;
        long rem = abs % 100;
        String sign = paise < 0 ? "-" : "";
        return sign + "₹" + formatIndianGrouping(rupees) + "." + String.format(Locale.US, "%02d", rem);
    }

    private static String formatIndianGrouping(long value) {
        String s = Long.toString(value);
        int len = s.length();
        if (len <= 3) {
            return s;
        }
        String lastThree = s.substring(len - 3);
        String rest = s.substring(0, len - 3);
        StringBuilder sb = new StringBuilder();
        int restLen = rest.length();
        for (int i = 0; i < restLen; i++) {
            sb.append(rest.charAt(i));
            int remaining = restLen - i - 1;
            if (remaining > 0 && remaining % 2 == 0) {
                sb.append(',');
            }
        }
        sb.append(',').append(lastThree);
        return sb.toString();
    }
}
