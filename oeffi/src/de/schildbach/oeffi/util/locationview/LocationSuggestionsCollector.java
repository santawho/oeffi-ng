package de.schildbach.oeffi.util.locationview;

import android.database.Cursor;

import androidx.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.Constants;
import de.schildbach.oeffi.directions.QueryHistoryProvider;
import de.schildbach.oeffi.network.LocationSearchProviderFactory;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.stations.FavoriteStationsProvider;
import de.schildbach.oeffi.util.GeoUtils;
import de.schildbach.oeffi.util.KeyWordMatcher;
import de.schildbach.oeffi.util.LocationUtils;
import de.schildbach.pte.dto.NearbyLocationsResult;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.provider.NetworkProvider;
import de.schildbach.pte.provider.locationsearch.LocationSearchProvider;
import de.schildbach.pte.provider.locationsearch.LocationSearchProviderId;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.SuggestLocationsResult;

public class LocationSuggestionsCollector {
    private static final Logger log = LoggerFactory.getLogger(LocationSuggestionsCollector.class);

    public static class Result {
        public enum Source {
            NETWORK,
            FAVORITE,
            HISTORY,
        }

        public final Source source;
        public final Location location;

        public KeyWordMatcher.SearchableItem searchableItem;
        public float distanceInMeters;

        public Result(final Source source, final Location location) {
            this.source = source;
            this.location = location;
        }

        public void setSearchableItem(final KeyWordMatcher.SearchableItem searchableItem) {
            this.searchableItem = searchableItem;
        }

        public void setDistance(final float distanceInMeters) {
            this.distanceInMeters = distanceInMeters;
        }

        @Override
        public boolean equals(@Nullable final Object obj) {
            if (!(obj instanceof Result))
                return false;
            return location.equals(((Result) obj).location);
        }

        @Override
        public int hashCode() {
            return location.hashCode();
        }
    }

    public static List<Result> collectSuggestions(
            final String aConstraint,
            final AbstractSet<LocationType> suggestedLocationTypes,
            final NetworkId network,
            final String usage,
            final LocationSearchProviderId searchProviderId) {
        if (aConstraint == null)
            return null;
        final String constraint = aConstraint.trim();
        if (constraint.isEmpty())
            return null;
        if (suggestedLocationTypes.isEmpty()) {
            suggestedLocationTypes.add(LocationType.STATION);
            suggestedLocationTypes.add(LocationType.ADDRESS);
            suggestedLocationTypes.add(LocationType.POI);
        }
        final boolean selectStations = suggestedLocationTypes.contains(LocationType.STATION);
        final boolean selectAddresses = suggestedLocationTypes.contains(LocationType.ADDRESS);
        final boolean selectPOIs = suggestedLocationTypes.contains(LocationType.POI);
        try {
            final List<Result> results = new LinkedList<>();

            loadResultsFromFavoriteStations(constraint, network, results);
            loadResultsFromQueryHistory(constraint, network, usage, results);
            loadResultsFromNetworkProvider(constraint,
                    network, searchProviderId,
                    suggestedLocationTypes,
                    results);

            final List<Result> filteredResults = new ArrayList<>();
            for (final Result result : results) {
                final Location location = result.location;
                boolean use = false;
                switch (location.type) {
                    case STATION: use = selectStations; break;
                    case ADDRESS: use = selectAddresses; break;
                    case POI: use = selectPOIs; break;
                }
                if (use)
                    filteredResults.add(result);
            }

            if (!filteredResults.isEmpty())
                return filteredResults;

            return results;
        } catch (final IOException ioe) {
            log.error("collectSuggestions failed", ioe);
            return null;
        }
    }

    private static Result addToResults(
            final Result.Source source,
            final Location location,
            final List<Result> results) {
        final Result result = new Result(source, location);
        final int existsAt = results.indexOf(result);
        if (existsAt >= 0) {
            final Result existing = results.get(existsAt);
            final Set<Product> existingProducts = existing.location.products;
            if (existingProducts == null || existingProducts.isEmpty()) {
                final Set<Product> newProducts = location.products;
                if (newProducts != null && !newProducts.isEmpty()) {
                    final Result crafted = new Result(existing.source, location);
                    results.set(existsAt, crafted);
                    return crafted;
                }
            }
            return existing;
        }
        results.add(result);
        return result;
    }

    private static void loadResultsFromFavoriteStations(
            final String constraint,
            final NetworkId network,
            final List<Result> results) {
        final Cursor cursor = Application.getInstance().getContentResolver().query(
                FavoriteStationsProvider.CONTENT_URI(), null,
                FavoriteStationsProvider.KEY_TYPE + "=? AND "
                        + FavoriteStationsProvider.KEY_STATION_NETWORK + "=?",
                new String[] { String.valueOf(FavoriteStationsProvider.TYPE_FAVORITE), network.name() },
                null);

        if (cursor == null)
            return;

        final int typeC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_TYPE);
        final int idC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_ID);
        final int latC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_LAT);
        final int lonC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_LON);
        final int placeC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_PLACE);
        final int nameC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NAME);
        final int nickNameC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NICKNAME);
        final int productsC = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_PRODUCTS);

        final String lowerCaseConstraint = constraint.toLowerCase(Constants.DEFAULT_LOCALE);

        while (cursor.moveToNext()) {
            final String name = cursor.getString(nameC);
            final String place = cursor.getString(placeC);
            final String nickName = cursor.getString(nickNameC);
            final Set<Product> products = Product.fromCodes(cursor.getString(productsC));
            if (namePartMatches(name, lowerCaseConstraint)
                    || namePartMatches(place, lowerCaseConstraint)
                    || namePartMatches(nickName, lowerCaseConstraint)) {
                final LocationType type = LocationType.valueOf(cursor.getString(typeC));
                final String id = cursor.getString(idC);
                final int lat = cursor.getInt(latC);
                final int lon = cursor.getInt(lonC);
                final Point coord = lat != 0 || lon != 0 ? Point.from1E6(lat, lon) : null;
                final Location location;
                if (nickName != null)
                    location = new Location(type, id, coord, null, "★ " + nickName, products);
                else
                    location = new Location(type, id, coord, place, name, products);
                addToResults(Result.Source.FAVORITE, location, results);
            }
        }
        cursor.close();
    }

    private static boolean namePartMatches(final String namePart, final String lowerCaseConstraint) {
        return namePart != null && namePart.toLowerCase(Constants.DEFAULT_LOCALE).contains(lowerCaseConstraint);
    }

    private static void loadResultsFromQueryHistory(
            final String constraint,
            final NetworkId network,
            final String usage,
            final List<Result> results) {
        final Cursor cursor = Application.getInstance().getContentResolver().query(
                QueryHistoryProvider.CONTENT_URI_BUILDER(network, usage)
                        .appendQueryParameter(QueryHistoryProvider.QUERY_PARAM_Q, constraint)
                        .build(),
                null, null, null, QueryHistoryProvider.KEY_LAST_QUERIED + " DESC");

        if (cursor == null)
            return;

        final int fromTypeC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_FROM_TYPE);
        final int fromIdC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_FROM_ID);
        final int fromLatC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_FROM_LAT);
        final int fromLonC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_FROM_LON);
        final int fromPlaceC = cursor
                .getColumnIndexOrThrow(QueryHistoryProvider.KEY_FROM_PLACE);
        final int fromNameC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_FROM_NAME);
        final int toTypeC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_TO_TYPE);
        final int toIdC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_TO_ID);
        final int toLatC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_TO_LAT);
        final int toLonC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_TO_LON);
        final int toPlaceC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_TO_PLACE);
        final int toNameC = cursor.getColumnIndexOrThrow(QueryHistoryProvider.KEY_TO_NAME);

        final String lowerCaseConstraint = constraint.toLowerCase(Constants.DEFAULT_LOCALE);

        while (cursor.moveToNext()) {
            final String fromName = cursor.getString(fromNameC);
            if (fromName.toLowerCase(Constants.DEFAULT_LOCALE).contains(lowerCaseConstraint)) {
                final LocationType fromType = QueryHistoryProvider
                        .convert(cursor.getInt(fromTypeC));
                final String fromId = cursor.getString(fromIdC);
                final int fromLat = cursor.getInt(fromLatC);
                final int fromLon = cursor.getInt(fromLonC);
                final Point fromCoord = fromLat != 0 || fromLon != 0
                        ? Point.from1E6(fromLat, fromLon) : null;
                final String fromPlace = cursor.getString(fromPlaceC);
                addToResults(Result.Source.HISTORY, new Location(
                        fromType, fromId, fromCoord, fromPlace, fromName), results);
            }
            final String toName = cursor.getString(toNameC);
            if (toName.toLowerCase(Constants.DEFAULT_LOCALE).contains(lowerCaseConstraint)) {
                final LocationType toType = QueryHistoryProvider
                        .convert(cursor.getInt(toTypeC));
                final String toId = cursor.getString(toIdC);
                final int toLat = cursor.getInt(toLatC);
                final int toLon = cursor.getInt(toLonC);
                final Point toCoord = toLat != 0 || toLon != 0 ? Point.from1E6(toLat, toLon)
                        : null;
                final String toPlace = cursor.getString(toPlaceC);
                addToResults(Result.Source.HISTORY, new Location(
                        toType, toId, toCoord, toPlace, toName), results);
            }
        }
        cursor.close();
    }

    private static void loadResultsFromNetworkProvider(
            final String constraint,
            final NetworkId network,
            final LocationSearchProviderId searchProviderId,
            final AbstractSet<LocationType> suggestedLocationTypes,
            final List<Result> results
    ) throws IOException {
        final int constraintLength = constraint.length();
        if (constraintLength >= 3) {
            final int maxLocations = constraintLength >= 8 ? 15 : constraintLength * 2;
            final LocationSearchProvider locationSearchProvider = searchProviderId != null
                    ? LocationSearchProviderFactory.provider(searchProviderId)
                    : NetworkProviderFactory.provider(network);
            final SuggestLocationsResult suggestLocationsResult = locationSearchProvider
                    .suggestLocations(constraint, suggestedLocationTypes, maxLocations);
            if (suggestLocationsResult.status == SuggestLocationsResult.Status.OK) {
                final List<Location> foundLocations = suggestLocationsResult.getLocations();
                for (final Location location : foundLocations)
                    addToResults(Result.Source.NETWORK, location, results);
            }
        }
    }

    public static List<Result> collectNearbySuggestions(
            final Point refPoint,
            final NetworkId network, final String usage,
            final boolean railOnly) {
        final NetworkProvider provider = NetworkProviderFactory.provider(network);
        try {
            int maxDistance = 0;
            int maxLocations = 0;
            Set<Product> products = null;
            if (railOnly) {
                maxLocations = 100;
                products = Product.RAILWAY_PRODUCTS;
            }
            final NearbyLocationsResult result = provider.queryNearbyLocations(
                    EnumSet.of(LocationType.STATION),
                    LocationUtils.locationFromCoord(refPoint),
                    NetworkProvider.EquivalentStationsMode.KEEP_DISTINCT,
                    maxDistance, maxLocations, products);
            if (result.status != NearbyLocationsResult.Status.OK) {
                log.error("failed to query nearby stations, status={}", result.status);
                return null;
            }
            final List<Location> originalLocations = result.locations;
            if (originalLocations == null || originalLocations.isEmpty())
                return null;
            // collect by same name
            final HashMap<String, List<Location>> locationsByName = new HashMap<>();
            for (final Location location : originalLocations) {
                final String name = location.name + "@@" + location.place;
                List<Location> list = locationsByName.get(name);
                if (list == null) {
                    list = new ArrayList<>();
                    locationsByName.put(name, list);
                }
                list.add(location);
            }
            // build combined locations
            final List<Location> locations = new ArrayList<>();
            for (final List<Location> list : locationsByName.values()) {
                if (list.size() < 2) {
                    locations.add(list.get(0));
                    continue;
                }
                double latSum = 0d;
                double lonSum = 0d;
                int numCoordLocations = 0;
                final Set<Product> combinedProducts = new HashSet<>();
                Product maxProduct = null;
                Location maxProductLocation = null;
                for (final Location location : list) {
                    final Point coord = location.coord;
                    if (coord != null) {
                        latSum += coord.getLatAsDouble();
                        lonSum += coord.getLonAsDouble();
                        numCoordLocations += 1;
                    }
                    final Set<Product> locationProducts = location.products;
                    if (locationProducts != null) {
                        for (final Product product : locationProducts) {
                            if (maxProduct == null || Product.NATURAL_ORDER.compare(product, maxProduct) < 0) {
                                maxProduct = product;
                                maxProductLocation = location;
                            }
                            combinedProducts.add(product);
                        }
                        combinedProducts.addAll(locationProducts);
                    }
                }
                final Location master = maxProductLocation == null ? list.get(0) : maxProductLocation;
                final Location combinedLocation = new Location(
                        master.type,
                        master.id,
                        master.identityId,
                        master.displayId,
                        numCoordLocations == 0 ? null : Point.fromDouble(latSum / numCoordLocations, lonSum / numCoordLocations),
                        master.place,
                        master.name,
                        combinedProducts,
                        master.language,
                        master.additionalData);
                locations.add(combinedLocation);
            }
            final ArrayList<Result> results = new ArrayList<>();
            for (final Location location : locations) {
                final KeyWordMatcher.SearchableItem searchableItem = KeyWordMatcher.createSearchableItem();
                searchableItem.addIndexableString(location.name);
                searchableItem.addIndexableString(location.place);
                final Result added = addToResults(Result.Source.NETWORK, location, results);
                added.setSearchableItem(searchableItem);
                added.setDistance(location.coord == null ? 0 : GeoUtils.distanceBetween(location.coord, refPoint).distanceInMeters);
            }
            results.sort((r1, r2) -> Float.compare(r1.distanceInMeters, r2.distanceInMeters));
            return results;
        } catch (final IOException ioe) {
            log.error("failed to query nearby stations", ioe);
            return null;
        }
    }

    public static List<Result> collectNearbySuggestions(
            final List<Result> nearbyStations,
            final String constraint,
            final boolean railOnly) {
        if (nearbyStations == null)
            return null;
        final KeyWordMatcher.Query query = KeyWordMatcher.createAndQuery(constraint);
        final ArrayList<Result> results = new ArrayList<>();
        for (final Result station : nearbyStations) {
            if (railOnly) {
                boolean hasTrains = false;
                final Set<Product> products = station.location.products;
                if (products != null) {
                    for (final Product product : products) {
                        if (product.isRailway()) {
                            hasTrains = true;
                            break;
                        }
                    }
                    if (!hasTrains)
                        continue;
                }
            }
            final KeyWordMatcher.SearchableItem item = station.searchableItem;
            if (item == null)
                continue;
            final KeyWordMatcher.Match match = query.matchTo(item);
            if (match.matches)
                results.add(station);
        }
        return results;
    }
}
