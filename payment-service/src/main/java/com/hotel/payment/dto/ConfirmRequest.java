package com.hotel.payment.dto;

/**
 * What the guest's browser sends to POST /api/payments/{id}/confirm.
 * methodToken stands for the card. The browser NEVER sends a card number to us: in real life the card
 * form is hosted by the provider and only a token comes back. Here the tokens are tok_success,
 * tok_declined, tok_insufficient, tok_expired, tok_error and tok_timeout.
 */
public record ConfirmRequest(String methodToken) {
}
