package com.hotel.hotelservice.service;

import com.hotel.common.time.StayRules;
import com.hotel.common.web.ApiException;
import com.hotel.hotelservice.Dtos.HotelDetail;
import com.hotel.hotelservice.Dtos.HotelOffer;
import com.hotel.hotelservice.Dtos.RoomOffer;
import com.hotel.hotelservice.repository.HotelRepository;
import com.hotel.hotelservice.repository.HotelRepository.OfferRow;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
public class SearchService {

	private final HotelRepository repo;
	private final HotelCatalog catalog;

	public SearchService(HotelRepository repo, HotelCatalog catalog) {
		this.repo = repo;
		this.catalog = catalog;
	}

	/**
	 * Search by city. Cached for 20 seconds per distinct query; the authoritative
	 * check is the hold (see HoldService).
	 */
	@Cacheable(cacheNames = "search", key = "#city.trim().toLowerCase() + ':' + #checkIn + ':' + #checkOut + ':' + #guests + ':' + #rooms")
	public ArrayList<HotelOffer> search(String city, LocalDate checkIn, LocalDate checkOut, int guests, int rooms) {
		int nights = StayRules.nights(checkIn, checkOut);
		int guestsPerRoom = guestsPerRoom(guests, rooms);

		List<OfferRow> offers = repo.offersInCity(city.trim(), checkIn, checkOut, nights, guestsPerRoom, rooms);
		Map<Long, List<OfferRow>> byHotel = new LinkedHashMap<>();
		offers.forEach(o -> byHotel.computeIfAbsent(o.hotelId(), k -> new ArrayList<>()).add(o));

		ArrayList<HotelOffer> result = new ArrayList<>();
		for (var entry : byHotel.entrySet()) {
			var info = catalog.info(entry.getKey());
			List<RoomOffer> rooms1 = entry.getValue().stream().map(SearchService::toOffer).toList();
			RoomOffer cheapest = rooms1.stream().min(Comparator.comparingLong(RoomOffer::totalCents)).orElseThrow();
			result.add(new HotelOffer(info.id(), info.name(), info.city(), info.address(), info.starRating(),
					info.amenities(), info.imageColor(), cheapest.totalCents() * rooms, cheapest.fromNightCents(),
					rooms1));
		}
		result.sort(Comparator.comparingLong(HotelOffer::fromTotalCents));
		return result;
	}

	/**
	 * Hotel page: cached static part + live availability (not cached) when dates
	 * were given.
	 */
	public HotelDetail detail(long hotelId, LocalDate checkIn, LocalDate checkOut, int guests, int rooms) {
		var info = catalog.info(hotelId);
		if (checkIn == null || checkOut == null) {
			return new HotelDetail(info, List.of());
		}
		int nights = StayRules.nights(checkIn, checkOut);
		List<RoomOffer> offers = repo
				.offersForHotel(hotelId, checkIn, checkOut, nights, guestsPerRoom(guests, rooms), rooms).stream()
				.map(SearchService::toOffer).toList();
		return new HotelDetail(info, offers);
	}

	private static int guestsPerRoom(int guests, int rooms) {
		if (guests < 1 || guests > 40 || rooms < 1 || rooms > 10 || rooms > guests) {
			throw ApiException.badRequest("BAD_GUESTS", "Check the number of guests and rooms");
		}
		return (int) Math.ceil(guests / (double) rooms);
	}

	private static RoomOffer toOffer(OfferRow o) {
		return new RoomOffer(o.roomTypeId(), o.name(), o.maxGuests(), o.freeUnits(), o.totalCents(), o.fromNightCents(),
				o.nights());
	}
}
