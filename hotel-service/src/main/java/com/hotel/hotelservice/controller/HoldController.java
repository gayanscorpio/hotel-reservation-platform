package com.hotel.hotelservice.controller;

import com.hotel.hotelservice.Dtos.HoldRequest;
import com.hotel.hotelservice.Dtos.HoldResponse;
import com.hotel.hotelservice.service.HoldService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by the booking service only (role SERVICE). The gateway has no route
 * to /internal/**.
 */
@RestController
@RequestMapping("/internal/holds")
public class HoldController {

	private final HoldService holds;

	public HoldController(HoldService holds) {
		this.holds = holds;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public HoldResponse hold(@Valid @RequestBody HoldRequest request) {
		return holds.hold(request);
	}

	@PostMapping("/{ref}/confirm")
	public HoldResponse confirm(@PathVariable String ref) {
		return holds.confirm(ref);
	}

	@PostMapping("/{ref}/extend")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void extend(@PathVariable String ref, @RequestParam(defaultValue = "900") int seconds) {
		holds.extend(ref, Math.min(Math.max(seconds, 30), 3600));
	}

	@DeleteMapping("/{ref}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void release(@PathVariable String ref) {
		holds.release(ref);
	}

}
