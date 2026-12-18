package com.hotel.hotelservice.controller;

import com.hotel.hotelservice.Dtos.InventoryUpdate;
import com.hotel.hotelservice.service.ManageService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ManageController {

	private final ManageService manage;

	public ManageController(ManageService manage) {
		this.manage = manage;
	}

	@PutMapping("/api/manage/room-types/{id}/inventory")
	public Map<String, Object> updateInventory(@PathVariable long id, @Valid @RequestBody InventoryUpdate update,
			@AuthenticationPrincipal Jwt jwt) {
		return Map.of("updatedNights", manage.updateInventory(jwt, id, update));
	}

}
