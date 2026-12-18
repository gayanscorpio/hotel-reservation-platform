package com.hotel.booking.service;

import java.security.SecureRandom;

/**
 * Generates the public booking reference, e.g. "BK-7H3K9Q2P".
 * - SecureRandom, so references cannot be guessed (they are used in URLs and by support).
 * - No 0/O/1/I/L, so they can be read out over the phone.
 * 32^8 is about 1.1e12 values (40 bits); the unique index on booking.reference is the final guard against a clash.
 */
final class BookingReferences {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private BookingReferences() {
    }

    static String next() {
        StringBuilder sb = new StringBuilder("BK-");
        for (int i = 0; i < 8; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
