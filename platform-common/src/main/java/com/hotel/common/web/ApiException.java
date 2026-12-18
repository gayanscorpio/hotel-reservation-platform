package com.hotel.common.web;

import org.springframework.http.HttpStatus;

/**
 * An error the caller can understand: HTTP status + a stable machine code + a
 * human message.
 */

public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	public ApiException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	public static ApiException notFound(String what) {
		return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " not found");
	}

	public static ApiException badRequest(String code, String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, code, message);
	}

	public static ApiException conflict(String code, String message) {
		return new ApiException(HttpStatus.CONFLICT, code, message);
	}

	public static ApiException gone(String code, String message) {
		return new ApiException(HttpStatus.GONE, code, message);
	}

	public static ApiException unavailable(String code, String message) {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, code, message);
	}

}
