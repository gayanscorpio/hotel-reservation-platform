package com.hotel.hotelservice.controller;

import com.hotel.hotelservice.Dtos.HotelDetail;
import com.hotel.hotelservice.Dtos.HotelOffer;
import com.hotel.hotelservice.service.HotelCatalog;
import com.hotel.hotelservice.service.SearchService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public read API: anyone may search (the gateway rate-limits it). */
@RestController
@RequestMapping("/api/hotels")
public class HotelController {

	private final SearchService search;
	private final HotelCatalog catalog;

	public HotelController(SearchService search, HotelCatalog catalog) {
		this.search = search;
		this.catalog = catalog;
	}

	@GetMapping("/cities")
	public List<String> cities() {
		return catalog.cities();
	}

	@GetMapping("/search")
	public List<HotelOffer> search(@RequestParam String city,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
			@RequestParam(defaultValue = "2") int guests, @RequestParam(defaultValue = "1") int rooms) {
		return search.search(city, checkIn, checkOut, guests, rooms);
	}

	@GetMapping("/{id}")
	public HotelDetail detail(@PathVariable long id,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
			@RequestParam(defaultValue = "2") int guests, @RequestParam(defaultValue = "1") int rooms) {
		return search.detail(id, checkIn, checkOut, guests, rooms);
	}

}
