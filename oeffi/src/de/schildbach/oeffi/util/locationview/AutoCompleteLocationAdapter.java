/*
 * Copyright the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.schildbach.oeffi.util.locationview;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.ImageButton;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

import de.schildbach.oeffi.R;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.util.Formats;
import de.schildbach.oeffi.util.GeoUtils;
import de.schildbach.oeffi.util.LineView;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.provider.NetworkProvider;
import de.schildbach.pte.provider.locationsearch.LocationSearchProviderId;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;

public class AutoCompleteLocationAdapter extends BaseAdapter implements Filterable {
    private final LocationView locationView;
    private final NetworkId network;
    private final String usage;
    private final boolean stationsOnly;
    private LocationSearchProviderId searchProviderId;
    private Point nearbySearchRefPoint;
    private boolean railOnly;
    private List<LocationSuggestionsCollector.Result> nearbyStations;

    private ImageButton filterStationButton;
    private ImageButton filterAddressButton;
    private ImageButton filterPoiButton;
    private boolean filterStations, filterAddresses, filterPois;

    private List<LocationSuggestionsCollector.Result> locations = new LinkedList<>();

    public AutoCompleteLocationAdapter(
            final LocationView locationView,
            final NetworkId network,
            final String usage,
            final boolean stationsOnly) {
        this.locationView = locationView;
        this.network = network;
        this.usage = usage;
        this.stationsOnly = stationsOnly;
    }

    public Activity getActivity() {
        return locationView.getActivity();
    }

    public int getCount() {
        return locations.size();
    }

    public Object getItem(final int position) {
        return locations.get(position);
    }

    public long getItemId(final int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(final int position) {
        return position == 0 ? 0 : 1;
    }

    @Override
    public View getView(final int position, final View aRow, final ViewGroup parent) {
        final LayoutInflater layoutInflater = getActivity().getLayoutInflater();

        final ViewGroup row;
        if (aRow != null) {
            row = (ViewGroup) aRow;
        } else {
            row = (ViewGroup) layoutInflater.inflate(R.layout.location_dropdown_entry, null);
            if (position == 0 && !stationsOnly && nearbySearchRefPoint == null) {
                filterStationButton = row.findViewById(R.id.location_view_filter_station);
                filterAddressButton = row.findViewById(R.id.location_view_filter_address);
                filterPoiButton = row.findViewById(R.id.location_view_filter_poi);
                filterStationButton.setVisibility(View.VISIBLE);
                filterAddressButton.setVisibility(View.VISIBLE);
                filterPoiButton.setVisibility(View.VISIBLE);
                filterStationButton.setOnClickListener(this::onFilterButtonClicked);
                filterAddressButton.setOnClickListener(this::onFilterButtonClicked);
                filterPoiButton.setOnClickListener(this::onFilterButtonClicked);
            }
        }

        final LocationSuggestionsCollector.Result result = locations.get(position);
        final Location location = result.location;
        final LocationTextView locationTextView = row.findViewById(R.id.location_dropdown_entry_text);
        locationTextView.setLocation(location);
        final int colorId;
        switch (result.source) {
            case HISTORY:
                colorId = R.color.fg_location_suggestion_history;
                break;
            case FAVORITE:
                colorId = R.color.fg_location_suggestion_favorite;
                break;
            case NETWORK:
            default:
                colorId = R.color.fg_less_significant;
                break;
        }
        locationTextView.setTextColor(getActivity().getColor(colorId));

        final TextView distanceView = row.findViewById(R.id.location_dropdown_entry_distance);
        if (nearbySearchRefPoint != null && location.coord != null) {
            distanceView.setVisibility(ViewGroup.VISIBLE);
            distanceView.setText(Formats.formatDistance(GeoUtils.distanceBetween(
                    location.coord, nearbySearchRefPoint).distanceInMeters,
                    false));
        } else {
            distanceView.setVisibility(ViewGroup.GONE);
        }

        final Set<Product> products = location.products;
        final LineView lineView = row.findViewById(R.id.location_dropdown_entry_products);
        if (products == null || products.isEmpty()) {
            lineView.setVisibility(View.GONE);
        } else {
            lineView.setVisibility(View.VISIBLE);
            final ArrayList<Line> productLines = new ArrayList<>();
            final NetworkProvider networkProvider = NetworkProviderFactory.provider(network);
            for (final Product product : Product.sortNaturally(products))
                productLines.add(NetworkProvider.productLine(networkProvider, product));
            lineView.setLines(productLines);
        }

        return row;
    }

    public void onFilterButtonClicked(final View clickedView) {
        final ImageButton filterButton = (ImageButton) clickedView;
        final int filterButtonId = filterButton.getId();
        final boolean filterOn;
        if (filterButtonId == R.id.location_view_filter_station) {
            filterOn = filterStations = !filterStations;
        } else if (filterButtonId == R.id.location_view_filter_address) {
            filterOn = filterAddresses = !filterAddresses;
        } else if (filterButtonId == R.id.location_view_filter_poi) {
            filterOn = filterPois = !filterPois;
        } else {
            return;
        }
        filterButton.setBackgroundColor(filterOn ? getActivity().getColor(R.color.bg_selected) : 0);
        locationView.refreshAutoCompleteResults();
    }

    public void setAlternateSearchProvider(final LocationSearchProviderId searchProviderId) {
        this.searchProviderId = searchProviderId;
    }

    public LocationSearchProviderId getAlternateSearchProviderId() {
        return searchProviderId;
    }

    public void startNearbySearch(final Point refPoint) {
        nearbyStations = null;
        nearbySearchRefPoint = refPoint;
        railOnly = false;
    }

    public void stopNearbySearch() {
        nearbySearchRefPoint = null;
        nearbyStations = null;
        railOnly = false;
    }

    public void setRailOnly(final boolean railOnly) {
        if (railOnly == this.railOnly)
            return;
        this.railOnly = railOnly;
        nearbyStations = null;
    }

    public boolean isRailOnly() {
        return railOnly;
    }

    public class LocationFilter extends Filter {
        @Override
        protected FilterResults performFiltering(final CharSequence constraint) {
            final FilterResults filterResults = new FilterResults();

            if (nearbySearchRefPoint != null) {
                if (nearbyStations == null) {
                    nearbyStations = LocationSuggestionsCollector
                            .collectNearbySuggestions(nearbySearchRefPoint, network, usage, railOnly);
                    if (nearbyStations == null) {
                        // error
                        stopNearbySearch();
                        return null;
                    }
                }
                final List<LocationSuggestionsCollector.Result> results = LocationSuggestionsCollector
                        .collectNearbySuggestions(nearbyStations,
                                constraint == null ? "" : constraint.toString(),
                                railOnly);
                if (results != null) {
                    filterResults.values = results;
                    filterResults.count = results.size();
                }
                return filterResults;
            }

            final EnumSet<LocationType> suggestedLocationTypes = EnumSet.noneOf(LocationType.class);
            if (stationsOnly) {
                suggestedLocationTypes.add(LocationType.STATION);
            } else {
                if (filterStations) suggestedLocationTypes.add(LocationType.STATION);
                if (filterAddresses) suggestedLocationTypes.add(LocationType.ADDRESS);
                if (filterPois) suggestedLocationTypes.add(LocationType.POI);
            }
            final List<LocationSuggestionsCollector.Result> results = LocationSuggestionsCollector
                    .collectSuggestions(constraint == null ? null : constraint.toString(),
                            suggestedLocationTypes,
                            network, usage, searchProviderId);
            if (results != null) {
                filterResults.values = results;
                filterResults.count = results.size();
            }
            if (filterResults.count == 0)
                resetFilters();
            return filterResults;
        }

        @Override
        protected void publishResults(final CharSequence constraint, final FilterResults filterResults) {
            if (filterResults != null && filterResults.values != null) {
                @SuppressWarnings("unchecked") final List<LocationSuggestionsCollector.Result> uncheckedValues = (List<LocationSuggestionsCollector.Result>) filterResults.values;
                locations = uncheckedValues;
                notifyDataSetChanged();
            }
        }
    }

    public void resetFilters() {
        stopNearbySearch();
        filterStations = false;
        filterAddresses = false;
        filterPois = false;
        if (filterStationButton != null)
            filterStationButton.setBackgroundColor(0);
        if (filterAddressButton != null)
            filterAddressButton.setBackgroundColor(0);
        if (filterPoiButton != null)
            filterPoiButton.setBackgroundColor(0);
    }

    private LocationFilter currentFilter;

    public LocationFilter getFilter() {
        if (currentFilter == null)
            currentFilter = new LocationFilter();
        return currentFilter;
    }
}

