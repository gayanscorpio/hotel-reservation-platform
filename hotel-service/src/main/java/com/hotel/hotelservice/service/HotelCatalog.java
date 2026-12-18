package com.hotel.hotelservice.service;

import com.hotel.common.web.ApiException;
import com.hotel.hotelservice.Dtos.HotelInfo;
import com.hotel.hotelservice.Dtos.RoomTypeInfo;
import com.hotel.hotelservice.repository.HotelRepository;
import com.hotel.hotelservice.repository.HotelRepository.HotelRow;
import java.util.Arrays;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Static hotel information: changes rarely, read constantly, so it lives in
 * Redis (cache-aside, 30 minutes).
 */
@Service
public class HotelCatalog {

	private final HotelRepository repo;

	public HotelCatalog(HotelRepository repo) {
		this.repo = repo;
	}

	@Cacheable(cacheNames = "cities")
	public List<String> cities() {
		return repo.cities();
	}

	@Cacheable(cacheNames = "hotel", key = "#id", sync = true) // sync: one MySQL read on a miss, others wait
	public HotelInfo info(long id) {
		HotelRow h = repo.hotel(id).orElseThrow(() -> ApiException.notFound("Hotel"));
		List<RoomTypeInfo> types = repo.roomTypes(id).stream()
				.map(t -> new RoomTypeInfo(t.id(), t.name(), t.description(), t.maxGuests(), t.basePriceCents()))
				.toList();
		return new HotelInfo(h.id(), h.name(), h.city(), h.address(), h.description(), h.starRating(),
				split(h.amenities()), h.imageColor(), h.latitude(), h.longitude(), types);
	}

	public static List<String> split(String amenities) {
		if (amenities == null || amenities.isBlank())
			return List.of();
		return Arrays.stream(amenities.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
	}
}
