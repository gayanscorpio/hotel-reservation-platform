-- seed-hotels-nz.sql  (DEV / DEMO DATA ONLY)
--
-- Six real New Zealand hotels with sample room types and one year of nightly stock, so that search, hold,
-- payment and the confirmation email can be tried end to end in the UI.
--
-- WHAT IS REAL AND WHAT IS NOT
--   Real (from public listings): hotel names, cities, street addresses, and the star class.
--   Sample (made up for testing): descriptions, room types, room counts, prices, amenities lists.
--   Coordinates are approximate, except Novotel Rotorua (published GPS point).
--   star_rating is a whole number, so a 4.5-star listing is stored as 4 and a 3.5-star one as 3.
--   Prices are NOT the hotels' real rates. They are NZD cents per night, GST included.
--
-- HOW TO RUN (hotel_db, MySQL 8.0.16+):
--     mysql -u root -p hotel_db < seed-hotels-nz.sql
--   Safe to run again: hotels and room types are updated in place, and nights that already exist keep
--   their held_units / booked_units. Running it on a later day simply adds the new nights at the end
--   of the window (nights are generated from today for 365 days).
--
-- Ids: hotels 101-106, room types 1001-1018, so they cannot clash with a test row you added by hand.

-- The hand-made test row from earlier (if you inserted it) has no room types, so it is safe to remove.
DELETE FROM hotel WHERE name = 'Grafton Park Hotel';

-- ------------------------------------------------------------------------------------------------ hotels
INSERT INTO hotel (id, name, city, address, description, star_rating, amenities, latitude, longitude, image_color, active) VALUES
 (101, 'Cordis, Auckland', 'Auckland',
  '83 Symonds Street, Grafton, Auckland 1010',
  'Five-star hotel in Grafton, on the edge of the city centre and a short walk from Auckland Domain and the university.',
  5, 'Wi-Fi, Restaurant, Bar, Gym', -36.858700, 174.765600, '#7c3aed', 1),
 (102, 'The Grand by SkyCity', 'Auckland',
  '90 Federal Street, Auckland 1010',
  'Five-star hotel beside the Sky Tower in the middle of the city, with harbour and skyline views from the upper floors.',
  5, 'Wi-Fi, Restaurant, Valet parking, Concierge', -36.849300, 174.761800, '#0f766e', 1),
 (103, 'SkyCity Hotel', 'Auckland',
  'Cnr Victoria and Federal Streets, Auckland 1010',
  'Large central hotel next to the Sky Tower, within walking distance of Queen Street and the waterfront.',
  4, 'Wi-Fi, Restaurant, Fitness centre, Valet parking', -36.848800, 174.762500, '#2563eb', 1),
 (104, 'InterContinental Wellington', 'Wellington',
  '2 Grey Street, Wellington 6011',
  'Five-star hotel in the Wellington CBD, close to Lambton Quay, the Parliament precinct and the waterfront.',
  5, 'Wi-Fi, Restaurant, Bar, Gym', -41.279000, 174.777000, '#b45309', 1),
 (105, 'Rydges Lakeland Resort Queenstown', 'Queenstown',
  '38-54 Lake Esplanade, Queenstown 9300',
  'Lakefront hotel on Lake Wakatipu with mountain views, a short walk from the centre of Queenstown.',
  3, 'Wi-Fi, Pool, Sauna, Restaurant, Parking', -45.039000, 168.656000, '#0369a1', 1),
 (106, 'Novotel Rotorua Lakeside', 'Rotorua',
  'Tutanekai Street, Lake End, Rotorua 3010',
  'Lakeside hotel near the Rotorua city centre and Eat Streat, with an indoor pool and geothermal spa pools.',
  4, 'Wi-Fi, Indoor pool, Spa pools, Restaurant, Fitness centre, Parking', -38.132935, 176.251430, '#15803d', 1)
ON DUPLICATE KEY UPDATE
  name = VALUES(name), city = VALUES(city), address = VALUES(address), description = VALUES(description),
  star_rating = VALUES(star_rating), amenities = VALUES(amenities), latitude = VALUES(latitude),
  longitude = VALUES(longitude), image_color = VALUES(image_color), active = VALUES(active);

-- ------------------------------------------------------------------------------------------- room types
-- base_price_cents = NZD cents per night, GST included. total_units is kept small on purpose, so that
-- "sold out" and "only 2 left" can be tried quickly.
INSERT INTO room_type (id, hotel_id, name, description, max_guests, total_units, base_price_cents) VALUES
 (1001, 101, 'Deluxe King',        'King bed, city view.',                         2, 12, 32000),
 (1002, 101, 'Club Twin',          'Two single beds, club lounge access.',         3,  6, 36000),
 (1003, 101, 'Executive Suite',    'Separate living area and king bed.',           4,  2, 65000),

 (1004, 102, 'Superior King',      'King bed, harbour or city view.',              2, 10, 37000),
 (1005, 102, 'Premium Twin',       'Two single beds, higher floor.',               3,  6, 40000),
 (1006, 102, 'Grand Suite',        'Suite with a separate lounge.',                4,  2, 75000),

 (1007, 103, 'Standard King',      'King bed, standard room.',                     2, 15, 23000),
 (1008, 103, 'Standard Twin',      'Two single beds.',                             3,  8, 25000),
 (1009, 103, 'Premium Suite',      'Suite with a separate living area.',           4,  3, 42000),

 (1010, 104, 'Deluxe King',        'King bed, city or harbour outlook.',           2, 10, 33000),
 (1011, 104, 'Deluxe Twin',        'Two single beds.',                             3,  6, 33000),
 (1012, 104, 'One Bedroom Suite',  'Suite with a separate living area.',           4,  2, 60000),

 (1013, 105, 'Standard Queen',     'Queen bed.',                                   2, 15, 15900),
 (1014, 105, 'Lake View King',     'King bed with a view of Lake Wakatipu.',       2,  8, 24900),
 (1015, 105, 'Family Room',        'Sleeps a family of four.',                     4,  4, 32900),

 (1016, 106, 'Superior King',      'King bed.',                                    2, 12, 21000),
 (1017, 106, 'Superior Twin Lake View', 'Two beds with a view of Lake Rotorua.',   4,  6, 23000),
 (1018, 106, 'Executive Suite',    'Suite with a separate living area.',           4,  2, 38000)
ON DUPLICATE KEY UPDATE
  hotel_id = VALUES(hotel_id), name = VALUES(name), description = VALUES(description),
  max_guests = VALUES(max_guests), total_units = VALUES(total_units), base_price_cents = VALUES(base_price_cents);

-- ------------------------------------------------------------------------------------ nightly inventory
-- One row per room type per night for the next 365 nights. Friday and Saturday nights cost 15% more.
-- Existing rows keep held_units / booked_units; only the capacity and the price are refreshed.
SET SESSION cte_max_recursion_depth = 1000;

INSERT INTO room_inventory (room_type_id, night, total_units, held_units, booked_units, price_cents)
WITH RECURSIVE nights (night) AS (
  SELECT CURDATE()
  UNION ALL
  SELECT night + INTERVAL 1 DAY FROM nights WHERE night < CURDATE() + INTERVAL 364 DAY
)
SELECT rt.id, n.night, rt.total_units, 0, 0,
       ROUND(rt.base_price_cents * IF(DAYOFWEEK(n.night) IN (6, 7), 1.15, 1.00))
FROM room_type rt
CROSS JOIN nights n
WHERE rt.hotel_id BETWEEN 101 AND 106
ON DUPLICATE KEY UPDATE
  total_units = VALUES(total_units), price_cents = VALUES(price_cents);

-- ------------------------------------------------------------------------------------------ quick check
SELECT h.city, h.name, COUNT(DISTINCT rt.id) AS room_types, COUNT(ri.night) AS nights
FROM hotel h
JOIN room_type rt ON rt.hotel_id = h.id
JOIN room_inventory ri ON ri.room_type_id = rt.id
WHERE h.id BETWEEN 101 AND 106
GROUP BY h.id, h.city, h.name
ORDER BY h.city, h.name;
