package com.hotel.payment.model;

/** Life of a refund: REQUESTED -> PROCESSING -> SUCCEEDED (or FAILED when the provider refuses). */
public enum RefundStatus {
    REQUESTED, PROCESSING, SUCCEEDED, FAILED
}
