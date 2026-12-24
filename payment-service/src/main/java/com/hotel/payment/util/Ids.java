package com.hotel.payment.util;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** Small helpers: random readable ids and "now in UTC". */
public final class Ids {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789".toCharArray();   // no 0/o/1/l

    private Ids() { }

    /** e.g. pay_k3x9m2q7d1 (prefix + 10 random chars). */
    public static String newId(String prefix) {
        StringBuilder sb = new StringBuilder(prefix).append('_');
        for (int i = 0; i < 10; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }

    /** The database stores UTC DATETIME(3); Java side uses LocalDateTime in UTC. */
    public static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
