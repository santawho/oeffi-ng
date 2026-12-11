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

package de.schildbach.oeffi.stations;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.text.Editable;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import android.widget.TextView;
import android.widget.ViewAnimator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatSpinner;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import de.schildbach.oeffi.Constants;
import de.schildbach.oeffi.OeffiActionBar;
import de.schildbach.oeffi.OeffiActivity;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.StationsAware;
import de.schildbach.oeffi.directions.QueryJourneyRunnable;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.util.DividerItemDecoration;
import de.schildbach.oeffi.util.FilterSearchView;
import de.schildbach.oeffi.util.Formats;
import de.schildbach.oeffi.util.HorizontalPager;
import de.schildbach.oeffi.util.HtmlUtils;
import de.schildbach.oeffi.util.KeyWordMatcher;
import de.schildbach.oeffi.util.LineView;
import de.schildbach.oeffi.util.Objects;
import de.schildbach.oeffi.util.OverflowTextView;
import de.schildbach.oeffi.util.TimeAndDatePicker;
import de.schildbach.oeffi.util.Toast;
import de.schildbach.oeffi.util.ToggleImageButton;
import de.schildbach.oeffi.util.ViewUtils;
import de.schildbach.oeffi.widget.NearestFavoriteStationWidgetService;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Destination;
import de.schildbach.pte.provider.ApiProvider;
import de.schildbach.pte.provider.NetworkProvider;
import de.schildbach.pte.dto.Departure;
import de.schildbach.pte.dto.JourneyRef;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.LineDestination;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Position;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.dto.QueryDeparturesResult;
import de.schildbach.pte.dto.StationDepartures;
import de.schildbach.pte.dto.PTDate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static de.schildbach.pte.util.Preconditions.checkArgument;
import static java.util.Objects.requireNonNull;

public class DeparturesActivity extends OeffiActivity implements StationsAware {
    private static final boolean COMBINE_STATIONS_BY_IDENTICAL_NAME = true;

    public static final String INTENT_EXTRA_NETWORK = DeparturesActivity.class.getName() + ".network";
    public static final String INTENT_EXTRA_STATION = DeparturesActivity.class.getName() + ".station";
    public static final String INTENT_EXTRA_PRESETTIME = DeparturesActivity.class.getName() + ".presettime";
    public static final String INTENT_EXTRA_DEPARTURES = DeparturesActivity.class.getName() + ".departures";
    public static final String INTENT_EXTRA_STATION_LINES = DeparturesActivity.class.getName() + ".stationlines";
    public static final String INTENT_EXTRA_JOURNEYREF = DeparturesActivity.class.getName() + ".journeyref";
    public static final String INTENT_EXTRA_DEPARTURETIME = DeparturesActivity.class.getName() + ".departuretime";

    public static void start(
            final Context context, final NetworkId networkId,
            final Location station, final Date presetTime) {
        start(context, networkId, station, null, presetTime, null, false, null);
    }

    public static void start(
            final Context context, final NetworkId networkId,
            final Location station, final Date presetTime,
            final boolean newTask,
            final Intent returnToIntent) {
        start(context, networkId, station, null, presetTime, null, newTask, returnToIntent);
    }

    public static void start(
            final Context context, final NetworkId networkId,
            final Location station,
            final @Nullable List<LineDestination> stationLines,
            final Date presetTime,
            final @Nullable List<Departure> departures) {
        start(context, networkId, station, stationLines, presetTime, departures, false, null);
    }

    private static void start(
            final Context context, final NetworkId networkId,
            final Location station,
            final @Nullable List<LineDestination> stationLines,
            final Date presetTime,
            final @Nullable List<Departure> departures,
            final boolean newTask,
            final Intent returnToIntent) {
        if (station.type != LocationType.STATION) {
            StationsActivity.start(context, networkId, station, presetTime, returnToIntent);
            return;
        }

        Intent intent = DeparturesActivity.fillIntent(
                new Intent(context, DeparturesActivity.class),
                networkId, station, presetTime);
        if (stationLines != null) {
            intent.putExtra(DeparturesActivity.INTENT_EXTRA_STATION_LINES, new ArrayList<>(stationLines));
        }
        if (departures != null) {
            final int size = Math.min(departures.size(), MAX_DEPARTURES);
            final ArrayList<Departure> shortenedList = new ArrayList<>(size);
            for (int i = 0; i < size; i++)
                shortenedList.add(departures.get(i));
            intent.putExtra(DeparturesActivity.INTENT_EXTRA_DEPARTURES, shortenedList);
        }
        if (newTask) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        intent = addFinishingPendingIntent(context, intent, returnToIntent);
        context.startActivity(intent);
    }

    public static Intent fillIntent(
            Intent intent,
            final NetworkId networkId,
            final Location station,
            final Date presetTime) {
        checkArgument(station.type == LocationType.STATION);
        requireNonNull(networkId);
        intent.putExtra(DeparturesActivity.INTENT_EXTRA_NETWORK, networkId.name());
        intent.putExtra(DeparturesActivity.INTENT_EXTRA_STATION, Objects.serializeToString(station));
        if (presetTime != null)
            intent.putExtra(DeparturesActivity.INTENT_EXTRA_PRESETTIME, presetTime);
        return intent;
    }

    public static final int MAX_DEPARTURES = 50;

    private final List<Station> stations = new ArrayList<>();
    private static class CombinedStation {
        String id, name, place;
        Station baseStation;
        private final Map<String, Station> stations = new HashMap<>();
        private final Set<Product> products = new HashSet<>();

        public void addStation(final Station station) {
            stations.put(station.location.id, station);
        }

        private List<Product> getProducts() {
            final Collection<Station> stations = this.stations.values();
            for (final Station station : stations) {
                final List<LineDestination> lines = station.getLines();
                if (lines != null) {
                    for (final LineDestination lineDestination : lines)
                        products.add(lineDestination.line.product);
                }
                final List<Departure> departures = station.getDepartures();
                if (departures != null) {
                    for (final Departure departure : departures) {
                        final Line line = departure.line;
                        if (line != null) {
                            final Product product = line.product;
                            if (product != null)
                                products.add(product);
                        }
                    }
                }
                if (products.isEmpty() && station.location.products != null)
                    products.addAll(station.location.products);
            }
            return Product.sortNaturally(products);
        }
    }
    private final List<CombinedStation> combinedStations = new ArrayList<>();

    private NetworkId selectedNetwork;
    private Location selectedLocation;
    private Station selectedStation;
    private CombinedStation selectedCombinedStation;
    private Location selectedCoord;
    private final Set<Product> products = new HashSet<>(Product.ALL_SELECTABLE);
    @Nullable
    private List<Departure> selectedAllDepartures = null;
    private List<Departure> selectedFilteredDepartures = null;
    @Nullable
    private Integer selectedFavState = null;
    @Nullable
    private LinkedHashMap<Line, List<Destination>> selectedLines = null;

    private OeffiActionBar actionBar;
    private ImageButton loadLaterButton, loadEarlierButton;
    private ImageButton nearbyButton;
    private ToggleImageButton favoriteButton;
    private ToggleImageButton showArrivalsButton;
    private ImageButton setTimeButton;
    private ToggleImageButton hideCancelledDeparturesButton;
    private ToggleImageButton sortByScheduledTimeButton;
    private FilterSearchView filterSearchView;
    private View filterActionButton;
    private ViewAnimator viewAnimator;
    private RecyclerView listView;
    private DeparturesAdapter departuresAdapter;
    private TextView resultStatusView;
    private TextView disclaimerSourceView;
    private boolean hideCancelledDepartures;
    private boolean sortByScheduledTime;
    private HorizontalPager stationPager;
    private Paging pagingPrevious;
    private Paging pagingNext;
    private SwipeRefreshLayout swipeRefresh;

    private BroadcastReceiver tickReceiver;
    private boolean autoRefreshDisabled = false;
    private Date nextLaterTime, nextEarlierTime;
    private Date presetTime;
    private Date userTime;
    private JourneyRef presetJourneyRef;
    private Date presetDepartureTime;
    private boolean showArrivals = false;
    private String filterByText;
    private KeyWordMatcher.Query filterQuery;

    private QueryJourneyRunnable queryJourneyRunnable;
    private final Handler handler = new Handler();
    private HandlerThread backgroundThread;
    private Handler backgroundHandler;

    private boolean showJourneyMessages = true;

    private View headerView;
    private AppCompatSpinner dropdownView;
    private Drawable dropdownViewBackground;
//    private TextView nameView;
    private View timeView;
    private TextView timeTextView;
    private ImageButton timeClearButton;
//    private TextView idView;
    private ViewGroup linesGroup;
    private ViewAnimator linesGroupContainer;
    private NestedScrollView linesGroupFullScroll;
    private LinearLayout linesGroupFull;
    private LinearLayout linesGroupCompact;
    private ToggleImageButton linesGroupToggleButton;
//    private ImageView multiStationsView;
    private LinearLayout.LayoutParams LINES_LAYOUT_PARAMS;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Intent intent = getIntent();
        this.presetTime = (Date) intent.getSerializableExtra(INTENT_EXTRA_PRESETTIME);

        backgroundThread = new HandlerThread("queryDeparturesThread", Process.THREAD_PRIORITY_BACKGROUND);
        backgroundThread.start();
        backgroundHandler = new Handler(backgroundThread.getLooper());

        setContentView(R.layout.departures_content);
        final View contentView = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(contentView, (v, windowInsets) -> {
            final Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(insets.left, 0, insets.right, 0);
            return windowInsets;
        });

        actionBar = getMyActionBar();
        addNetworkStatisticsDisplay();
        setPrimaryColor(R.color.bg_action_bar_stations);
        actionBar.setBack(isTaskRoot() ? null : v -> finish());
        actionBar.setPrimaryTitle(R.string.station_details_activity_departures_short_title);
        // actionBar.swapTitles();
        actionBar.addProgressButton().setOnClickListener(v -> requestRefresh(false, true));
        nearbyButton = actionBar.addButton(R.drawable.ic_radar_white_24dp, R.string.departures_action_explore_nearby_title);
        nearbyButton.setOnClickListener(v -> {
            if (selectedCoord != null)
                StationsActivity.start(this, selectedNetwork, selectedCoord, presetTime, getReturnHereIntent());
        });
        nearbyButton.setVisibility(View.GONE);
        addShowMapButtonToActionBar(false, false);
        favoriteButton = actionBar.addToggleButton(R.drawable.ic_star_24dp,
                R.string.departures_action_favorite_title);
        favoriteButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                final Uri rowUri = FavoriteUtils.persist(getContentResolver(),
                        FavoriteStationsProvider.TYPE_FAVORITE, selectedNetwork, selectedLocation);
                if (rowUri != null) {
                    selectedFavState = FavoriteStationsProvider.TYPE_FAVORITE;
                    NearestFavoriteStationWidgetService.scheduleImmediate(this); // refresh app-widget
                }
            } else {
                final int numRows = FavoriteUtils.delete(getContentResolver(), selectedNetwork, selectedLocation.id);
                if (numRows > 0) {
                    selectedFavState = null;
                    NearestFavoriteStationWidgetService.scheduleImmediate(this); // refresh app-widget
                }
            }
        });
        if (presetTime == null) {
            setTimeButton = actionBar.addButton(R.drawable.ic_clock_standard_white_24dp, R.string.departures_action_set_time_title);
            setTimeButton.setOnClickListener(v -> pickTime());
        }
        showArrivalsButton = actionBar.addToggleButton(R.drawable.ic_arrival_departure_white_24dp,
                R.string.departures_action_show_arrivals_title);
        actionBar.addButtonSplit(); /////////////// split
        hideCancelledDeparturesButton = actionBar
                // .addToggleButton(R.drawable.ic_cancelled_toggle_24dp,
                .addColoredToggleButton(R.drawable.ic_cancelled_hide_24dp,
                        R.string.departures_action_cancelled_title);
        hideCancelledDeparturesButton.setChecked(hideCancelledDepartures);
        hideCancelledDeparturesButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            hideCancelledDepartures = isChecked;
            selectedFilteredDepartures = null;
            updateGUI(true);
        });
        sortByScheduledTime = preferences.getBoolean("user_interface_station_departures_sort_by_scheduled_time", false);
        sortByScheduledTimeButton = actionBar.addColoredToggleButton(R.drawable.ic_list_arrow_24dp,
                R.string.departures_action_order_by_schedule_title);
        sortByScheduledTimeButton.setChecked(sortByScheduledTime);
        sortByScheduledTimeButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sortByScheduledTime = isChecked;
            selectedFilteredDepartures = null;
            updateGUI(true);
        });
        actionBar.addButton(R.drawable.ic_search_white_24dp, R.string.departures_action_search_title)
                .setOnClickListener(v -> {
                    if (filterSearchView.getVisibility() == View.VISIBLE) {
                        final Editable text = filterSearchView.getText();
                        if (text == null || text.length() == 0) {
                            ViewUtils.setVisibility(filterSearchView, false);
                        }
                    } else {
                        ViewUtils.setVisibility(filterSearchView, true);
                    }
                });
        filterSearchView = findViewById(R.id.stations_filter_text);
        filterSearchView.setHint(R.string.departures_filter_hint);
        ViewUtils.setVisibility(filterSearchView, false);
        filterSearchView.setTextChangeListener(filter -> {
            if (!filter.isEmpty())
                filterSearchView.setVisibility(View.VISIBLE);
            setListFilter(filter);
        });
        filterSearchView.setOnClearListener(v -> {
            ViewUtils.setVisibility(filterSearchView, false);
        });
        filterActionButton = actionBar.addColoredButton(R.drawable.ic_filter_list_white_24dp,
                R.color.fg_action_bar_toggle_button, R.string.stations_filter_title);
        filterActionButton.setOnClickListener(v -> {
            final StationsFilterPopup popup = new StationsFilterPopup(this, products,
                    filter -> {
                        final Set<Product> added = new HashSet<>(filter);
                        added.removeAll(products);

                        final Set<Product> removed = new HashSet<>(products);
                        removed.removeAll(filter);

                        products.clear();
                        products.addAll(filter);

                        if (!added.isEmpty()) {
                            handler.post(() -> requestRefresh(false, true));
                        } else if (!removed.isEmpty()) {
                            handler.post(() -> requestRefresh(false, true));
//                            for (final Iterator<Station> i = stations.iterator(); i.hasNext(); ) {
//                                final Station station = i.next();
//                                if (!station.filter(products)) {
//                                    final String stationId = station.location.id;
//                                    for (final CombinedStation combinedStation : combinedStations) {
//                                        combinedStation.stations.remove(stationId);
//                                    }
//                                    i.remove();
//                                }
//                            }
//
//                            departuresAdapter.notifyDataSetChanged();
//                            getMapView().invalidate();
                        }

                        updateGUI(true);
                    });
            popup.showAsDropDown(v);
        });
        loadLaterButton = actionBar.addButton(R.drawable.ic_later_white_24dp, R.string.departures_action_load_later);
        loadLaterButton.setOnClickListener(buttonView -> {
            autoRefreshDisabled = true;
            load(nextLaterTime, false, true);
        });
        loadEarlierButton = actionBar.addButton(R.drawable.ic_earlier_white_24dp, R.string.departures_action_load_earlier);
        loadEarlierButton.setOnClickListener(buttonView -> {
            autoRefreshDisabled = true;
            load(nextEarlierTime, true, true);
        });
        actionBar.concludeSetup();

        swipeRefresh = findViewById(R.id.departures_refresh);
        swipeRefresh.setOnRefreshListener(() -> requestRefresh(true, true));

        stationPager = findViewById(R.id.departures_pager);
        pagingPrevious = new Paging(R.id.departures_paging_previous);
        pagingNext = new Paging(R.id.departures_paging_next);
        stationPager.setCurrentView(swipeRefresh, false);
        stationPager.setOnScreenSwitchListener((prevPage, newPage) -> {
            if (newPage == 0)
                pagingPrevious.onPaged();
            else if (newPage == 2)
                pagingNext.onPaged();
        });

        viewAnimator = findViewById(R.id.departures_list_layout);

        listView = findViewById(R.id.departures_list);
        listView.setLayoutManager(new LinearLayoutManager(this));
        listView.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL_LIST));
        departuresAdapter = new DeparturesAdapter(this);
        listView.setAdapter(departuresAdapter);
        ViewCompat.setOnApplyWindowInsetsListener(listView, (v, windowInsets) -> {
            final Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(),
                    insets.bottom + (int) (48 * getResources().getDisplayMetrics().density));
            return windowInsets;
        });

        getMapView().setStationsAware(this);

        resultStatusView = findViewById(R.id.departures_result_status);

        final String networkName = intent.getStringExtra(INTENT_EXTRA_NETWORK);
        final NetworkId network = NetworkId.valueOf(requireNonNull(networkName));
        final String stationSerialized = intent.getStringExtra(INTENT_EXTRA_STATION);
        final Station station = new Station(network, (Location) Objects.deserializeFromString(stationSerialized));
        this.presetJourneyRef = (JourneyRef) Objects.deserializeFromString(intent.getStringExtra(INTENT_EXTRA_JOURNEYREF));
        this.presetDepartureTime = (Date) Objects.deserializeFromString(intent.getStringExtra(INTENT_EXTRA_DEPARTURETIME));
        if (intent.hasExtra(INTENT_EXTRA_STATION_LINES)) {
            @SuppressWarnings("unchecked") final List<LineDestination> uncheckedLines = (List<LineDestination>)
                    intent.getSerializableExtra(INTENT_EXTRA_STATION_LINES);
            station.setLines(uncheckedLines);
        }
        if (intent.hasExtra(INTENT_EXTRA_DEPARTURES)) {
            @SuppressWarnings("unchecked") final List<Departure> uncheckedDepartures = (List<Departure>)
                    intent.getSerializableExtra(INTENT_EXTRA_DEPARTURES);
            station.setDepartures(filterDeparturesByProducts(
                    uncheckedDepartures,
                    loadProductFilter()));
        }

        timeView = findViewById(R.id.departures_time);
        timeTextView = findViewById(R.id.departures_time_text);
        timeClearButton = findViewById(R.id.departures_time_clear);
        if (presetTime == null) {
            timeTextView.setOnClickListener(v -> pickTime());
            timeClearButton.setVisibility(View.VISIBLE);
            timeClearButton.setOnClickListener(v -> {
                userTime = null;
                updateGUI(false);
                requestRefresh(true, false);
            });
        }

        final View disclaimerView = findViewById(R.id.departures_disclaimer_group);
        ViewCompat.setOnApplyWindowInsetsListener(disclaimerView, (v, windowInsets) -> {
            final Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, 0, 0, insets.bottom);
            return windowInsets;
        });
        disclaimerSourceView = findViewById(R.id.departures_disclaimer_source);

        headerView = findViewById(R.id.departures_header);
//        nameView = findViewById(R.id.departures_header_name);
//        idView = findViewById(R.id.departures_header_id);
        dropdownView = findViewById(R.id.departures_header_dropdown);
        dropdownViewBackground = dropdownView.getBackground();
        dropdownView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(final AdapterView<?> parent, final View view, final int position, final long id) {
                final Station newStation = combinedStations.get(position).baseStation;
                if (newStation != selectedStation)
                    selectStation(newStation);
            }

            @Override
            public void onNothingSelected(final AdapterView<?> parent) {}
        });
        linesGroup = findViewById(R.id.departures_header_lines);
        linesGroupContainer = findViewById(R.id.departures_header_lines_container);
        linesGroupContainer.setDisplayedChild(0);
        linesGroupFullScroll = findViewById(R.id.departures_header_lines_full_scroll);
        linesGroupFull = findViewById(R.id.departures_header_lines_full);
        linesGroupCompact = findViewById(R.id.departures_header_lines_compact);
        linesGroupToggleButton = findViewById(R.id.departures_header_lines_expand);
        linesGroupToggleButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            linesGroupContainer.setDisplayedChild(isChecked ? 1 : 0);
        });
//        multiStationsView = findViewById(R.id.departures_header_multistations);
//        multiStationsView.setVisibility(View.GONE);
        LINES_LAYOUT_PARAMS = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        LINES_LAYOUT_PARAMS.setMargins(
                0, getResources().getDimensionPixelSize(R.dimen.text_padding_vertical_cram),
                0, 0);

        products.clear();
        products.addAll(loadProductFilter());

        selectStation(station);
        statusMessage(getString(R.string.departures_progress));
        updateDisclaimerSource(disclaimerSourceView, selectedNetwork, null);
    }

    private boolean firstStart = true;

    @Override
    protected void onStart() {
        super.onStart();

        // regular refresh
        tickReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(final Context context, final Intent intent) {
                if (!autoRefreshDisabled)
                    requestRefresh(false, true);
            }
        };
        registerReceiver(tickReceiver, new IntentFilter(Intent.ACTION_TIME_TICK));

        if (firstStart)
            firstStart = false;
        else if (!autoRefreshDisabled)
            requestRefresh(true, false);

        updateFragments();
    }

    @Override
    protected void onResume() {
        super.onResume();

        final JourneyRef journeyRef = presetJourneyRef;
        final Date departureTime = presetDepartureTime;
        presetJourneyRef = null;
        presetDepartureTime = null;
        if (journeyRef != null) {
            // we come here, when a departure has been clicked in the launcher widget
            queryJourneyRunnable = QueryJourneyRunnable.startShowJourney(
                    this, null, queryJourneyRunnable,
                    handler, backgroundHandler,
                    selectedNetwork, journeyRef, isDriverMode,
                    selectedLocation, departureTime,
                    null, null,
                    true,
                    false,
                    getReturnHereIntent());
        }

        startPeriodicUpdateGuiRunnable();
    }

    private void pickTime() {
        final boolean timeIsSet = userTime != null;
        final long time = timeIsSet ? userTime.getTime() : System.currentTimeMillis();
        new TimeAndDatePicker(this, timeZoneSelector, time, timeIsSet, (timeMillis, timeIsToday) -> {
            userTime = new Date(timeMillis);
            requestRefresh(true, false);
            updateGUI(false);
        }).show(false, true);
    }

    private long nextTimeRefreshMs;

    @Override
    protected long getPeriodicUpdateIntervalMs(final long nowMs, final long otherRequiredIntervalMs) {
        return super.getPeriodicUpdateIntervalMs(nowMs, minIntervalMs(otherRequiredIntervalMs,
                Math.max(nextTimeRefreshMs, nowMs) - nowMs));
    }

    @Override
    protected void doPeriodicUpdateGui(final long nowMs) {
        super.doPeriodicUpdateGui(nowMs);

        if (nowMs >= nextTimeRefreshMs) {
            int itemPos = departuresAdapter.getItemCount();
            while (--itemPos >= 0) {
                final DepartureViewHolder holder = (DepartureViewHolder) listView.findViewHolderForAdapterPosition(itemPos);
                if (holder != null)
                    holder.renderTimeDependentElements(nowMs);
            }
            // update at XX:XX:00.200 and XX:XX:30.200:
            // final long t = nowMs - 200;
            // nextTimeRefreshMs = t - t % 30000 + 30200;
            // update only at XX:XX:30.200 (update at full minute is part of automatic data refresh)
            final long t = nowMs - 30200;
            nextTimeRefreshMs = t - t % 60000 + 90200;
        }
    }

    @Override
    protected void onPause() {
        saveProductFilter(products);

        super.onPause();
    }

    @Override
    protected void onStop() {
        if (tickReceiver != null) {
            unregisterReceiver(tickReceiver);
            tickReceiver = null;
        }

        super.onStop();
    }

    @Override
    protected void onDestroy() {
        backgroundThread.getLooper().quit();

        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(final Configuration config) {
        super.onConfigurationChanged(config);

        updateFragments();
    }

    private void setShowArrivals(final boolean desiredShowArrivals) {
        final boolean newShowArrivals;
        final NetworkProvider networkProvider = NetworkProviderFactory.provider(selectedNetwork);
        if (networkProvider.hasCapabilities(
                desiredShowArrivals ? NetworkProvider.Capability.ARRIVALS : NetworkProvider.Capability.DEPARTURES)) {
            newShowArrivals = desiredShowArrivals;
        } else  {
            newShowArrivals = !desiredShowArrivals;
        }

        if (newShowArrivals != showArrivals) {
            showArrivals = newShowArrivals;
            actionBar.setPrimaryTitle(showArrivals
                    ? R.string.station_details_activity_arrivals_short_title
                    : R.string.station_details_activity_departures_short_title);
            requestRefresh(true, true);
        }

        showArrivalsButton.setChecked(showArrivals);

        if (!networkProvider.hasCapabilities(
                NetworkProvider.Capability.ARRIVALS, NetworkProvider.Capability.DEPARTURES)) {
            showArrivalsButton.setAlpha(0.5f);
            showArrivalsButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
                new Toast(this).toast(R.string.not_supported);
                showArrivalsButton.setChecked(showArrivals);
            });
            actionBar.setTitlesOnClickListener(null);
        } else {
            showArrivalsButton.setAlpha(1.0f);
            showArrivalsButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    setShowArrivals(isChecked);
            });
            actionBar.setTitlesOnClickListener(v -> setShowArrivals(!showArrivals));
        }
    }

    private void setListAnimation(final boolean enabled) {
        final RecyclerView.ItemAnimator animator = listView.getItemAnimator();
        if (animator != null) {
            final long duration = enabled ? 450 : 0; // 250 would be default
            animator.setChangeDuration(0);
            animator.setAddDuration(duration);
            animator.setMoveDuration(duration);
            animator.setRemoveDuration(duration);
        }
    }

    private void toggleFullWordQueryToListFilter(final String filterItem) {
        final String prevText = filterSearchView.getText().toString();
        final String pattern = "." + filterItem + ".";
        String newText;
        int foundAt = prevText.indexOf(pattern);
        if (foundAt >= 0) {
            int length = pattern.length();
            if (foundAt > 0 && prevText.charAt(foundAt - 1) == ' ') {
                foundAt -= 1;
                length += 1;
            }
            newText = prevText.substring(0, foundAt) + prevText.substring(foundAt + length);
            if (newText.startsWith(" "))
                newText = newText.substring(1);
        } else {
            newText = prevText.length() == 0 ? pattern : prevText + " " + pattern;
        }
        filterSearchView.setText(newText);
    }

    private void setListFilter(final String filter) {
        filterByText = filter;
        filterQuery = filterByText == null ? null : KeyWordMatcher.createOrQuery(filterByText);

        selectedFilteredDepartures = null;
        updateGUI(true);
    }

    protected void updateFragments() {
        updateFragments(R.id.departures_list_fragment);
    }

    private void updateGUI(final boolean listAnimation) {
        // filter indicator
        filterActionButton.setSelected(!productsAreDefault(products));

        showJourneyMessages = prefs.getBoolean("user_interface_station_departures_show_journey_messages", true);
        updateHeader();
        setListAnimation(listAnimation);

        final List<Departure> selectedDepartures = getFilteredDepartures();
        if (selectedDepartures != null && !selectedDepartures.isEmpty()) {
            viewAnimator.setDisplayedChild(0);
            departuresAdapter.notifyDataSetChanged();
        } else {
            statusMessage(getString(R.string.departures_list_empty));
        }

        stationPager.setCurrentView(swipeRefresh, false);
    }

    private static List<Departure> filterDeparturesByProducts(
            final Collection<Departure> departures,
            final Collection<Product> filter) {
        return departures.stream()
                .filter(departure ->
                        {
                            final Product product = departure.line.product;
                            return product == null
                                    || filter.contains(product)
                                    || Product.NON_SELECTABLE.contains(product);
                        }
                )
                .collect(Collectors.toList());
    }

    private List<Departure> getFilteredDepartures() {
        if (selectedFilteredDepartures == null) {
            if (selectedAllDepartures != null) {
                selectedFilteredDepartures = selectedAllDepartures.stream()
                        .filter(departure -> !hideCancelledDepartures || !departure.cancelled)
                        .filter(departure -> matchDeparture(departure, filterQuery))
                        .sorted((d1, d2) -> (int) (
                                d1.getTime(sortByScheduledTime).getTime()
                                        - d2.getTime(sortByScheduledTime).getTime()))
                        .collect(Collectors.toList());
            }
        }
        return selectedFilteredDepartures;
    }

    private static boolean matchDeparture(final Departure departure, final KeyWordMatcher.Query query) {
        if (query == null)
            return true;
        final KeyWordMatcher.SearchableItem searchableItem = KeyWordMatcher.createSearchableItem();
        final Line line = departure.line;
        if (line != null) {
            final String label = line.label;
            if (label != null)
                searchableItem.addIndexableString(label.replace(" ", ""));
            final Product product = line.product;
            if (product != null)
                searchableItem.addIndexableString("p=" + product.code);
        }
        final Destination destination = departure.destination;
        if (destination != null) {
            searchableItem.addIndexableString(destination.directionText);
            final Location location = destination.location;
            if (location != null) {
                searchableItem.addIndexableString(location.name);
                searchableItem.addIndexableString(location.place);
            }
        }
        return query.matchTo(searchableItem).matches;
    }

    private void requestRefresh(final boolean resetScroll, final boolean listAnimation) {
        autoRefreshDisabled = false;

        if (resetScroll)
            listView.scrollToPosition(0);

        load(null, false, listAnimation);
    }

    private void load(final Date time, final boolean earlier, final boolean listAnimation) {
        final boolean modeAppend;
        final Date fromTime;
        if (time != null) {
            modeAppend = true;
            fromTime = time;
        } else {
            modeAppend = false;
            fromTime = presetTime != null ? presetTime : userTime != null ? userTime : new Date();
            nextLaterTime = null;
            nextEarlierTime = new Date(fromTime.getTime() - 30 * 60 * 1000);
            for (final Station station : stations) {
                station.setDepartures(null);
                station.departureQueryStatus = null;
            }
        }
        final NetworkProvider networkProvider = NetworkProviderFactory.provider(selectedNetwork);

        backgroundHandler.removeCallbacksAndMessages(null);
        backgroundHandler
                .post(new QueryDeparturesRunnable(
                        handler, networkProvider,
                        selectedLocation,
                        NetworkProvider.EquivalentStationsMode.META_IF_SAME_NAME,
                        fromTime, showArrivals, null, MAX_DEPARTURES, true) {
                    @Override
                    protected void onPreExecute() {
                        swipeRefresh.setRefreshing(true);
                        actionBar.startProgress();
                    }

                    @Override
                    protected void onPostExecute() {
                        swipeRefresh.setRefreshing(false);
                        actionBar.stopProgress();
                    }

                    @Override
                    protected void onResult(final QueryDeparturesResult result) {
                        if (result.header != null) {
                            updateDisclaimerSource(disclaimerSourceView, selectedNetwork,
                                    product(result.header));
                        }

                        if (result.status == QueryDeparturesResult.Status.OK) {
                            boolean somethingAdded = false;
                            Station newSelectedStation = null;
                            for (final StationDepartures stationDepartures : result.stationDepartures) {
                                final Location location = stationDepartures.location;
                                if (!location.hasId())
                                    continue;
                                Station station = null;
                                final String locationId = location.id;
                                for (final Station s : stations) {
                                    if (locationId.equals(s.location.id)) {
                                        station = s;
                                        break;
                                    }
                                }
                                CombinedStation combinedStation = null;
                                if (station == null) {
                                    station = new Station(selectedNetwork, location);
                                    stations.add(station);
                                    final String locationName = location.name;
                                    final String locationPlace = location.place;
                                    for (final CombinedStation cs : combinedStations) {
                                        if (COMBINE_STATIONS_BY_IDENTICAL_NAME) {
                                            if (locationName == null) {
                                                if (cs.name != null)
                                                    continue;
                                            } else {
                                                if (!locationName.equals(cs.name))
                                                    continue;
                                            }
                                            if (locationPlace == null) {
                                                if (cs.place != null)
                                                    continue;
                                            } else {
                                                if (!locationPlace.equals(cs.place))
                                                    continue;
                                            }
                                        } else {
                                            if (locationId == null) {
                                                if (cs.id != null)
                                                    continue;
                                            } else {
                                                if (!locationId.equals(cs.id))
                                                    continue;
                                            }
                                        }
                                        combinedStation = cs;
                                        break;
                                    }
                                    if (combinedStation == null) {
                                        combinedStation = createCombinedStation(station);
                                    } else {
                                        // why? changing the baseStation makes in unequal the selectedStation, and thereby not identifyable as the current one
                                        // if (locationId != null && locationId.compareTo(combinedStation.id) < 0) {
                                        //     combinedStation.id = locationId;
                                        //     combinedStation.baseStation = station;
                                        // }
                                        combinedStation.addStation(station);
                                    }
                                } else {
                                    for (final CombinedStation cs : combinedStations) {
                                        if (cs.stations.get(locationId) != null) {
                                            combinedStation = cs;
                                            break;
                                        }
                                    }
                                }

                                final List<Departure> departures = filterDeparturesByProducts(stationDepartures.departures, products);

                                if (modeAppend && station.getDepartures() != null) {
                                    final Set<JourneyRef> oldJourneyRefs = station.getDepartures().stream().map(
                                            departure -> departure.journeyRef).collect(Collectors.toSet());
                                    for (final Departure departure : departures) {
                                        if (!oldJourneyRefs.contains(departure.journeyRef))
                                            station.getDepartures().add(departure);
                                    }
                                } else {
                                    station.setDepartures(departures);
                                }
                                final List<Departure> unsortedDepartures = station.getDepartures();
                                if (unsortedDepartures != null) {
                                    unsortedDepartures.sort((d1, d2) ->
                                            Math.toIntExact(d1.getTime().getTime() - d2.getTime().getTime()));
                                }

                                final List<LineDestination> stationLines = station.getLines();
                                final List<LineDestination> lines = stationDepartures.lines;
                                if (modeAppend && stationLines != null && lines != null) {
                                    final Set<LineDestination> oldLineDestinations = new HashSet<>(stationLines);
                                    for (final LineDestination lineDestination : lines) {
                                        if (!oldLineDestinations.contains(lineDestination))
                                            stationLines.add(lineDestination);
                                    }
                                    station.setLines(stationLines);
                                } else {
                                    station.setLines(lines);
                                }

                                if (selectedLocation != null) {
                                    if (combinedStation != null && combinedStation.baseStation.location.equals(selectedLocation)) {
                                        somethingAdded = true;
                                        newSelectedStation = station;
                                    }
                                } else {
                                    if (newSelectedStation == null || newSelectedStation.getDepartures().isEmpty()){
                                        somethingAdded = true;
                                        newSelectedStation = station;
                                    }
                                }

//                                    if (...
//                                    && selectedAllDepartures == null || selectedAllDepartures.isEmpty()
//                                    ) {
//                                        somethingAdded = true;
//                                        newSelectedStation = station;
//                                        selectedAllDepartures = station.getDepartures();
//                                        selectedLines = groupDestinationsByLine(station.getLines());
//                                        selectedFilteredDepartures = null;
//                                    }
                            }

                            if (earlier) {
                                nextEarlierTime = new Date(fromTime.getTime() - 30 * 60 * 1000);
                            } else if (!somethingAdded) {
                                nextLaterTime = new Date(fromTime.getTime() + 30 * 60 * 1000);
                            } else {
                                long maxTime = fromTime.getTime();
                                for (final Departure departure : selectedAllDepartures) {
                                    final long depTime = departure.plannedTime.getTime();
                                    if (depTime > maxTime)
                                        maxTime = depTime;
                                }
                                nextLaterTime = new Date(maxTime);
                            }

                            if (newSelectedStation != null) {
                                selectStation(newSelectedStation);
                            } else if (!modeAppend) {
                                selectStation(selectedStation);
                            }

                            updateGUI(listAnimation);
                        } else {
                            log.info("Got {}", result.toShortString());
                            statusMessage(getString(QueryDeparturesRunnable.statusMsgResId(result.status)));
                        }
                    }

                    @Override
                    protected void onInputOutputError(final IOException x) {
                        statusMessage(x.getMessage());
                    }

                    @Override
                    protected void onRateLimit() {
                        new Toast(DeparturesActivity.this).toast(R.string.toast_network_rate_limit);
                    }

                    @Override
                    protected void onAllErrors() {
                        statusMessage(getString(R.string.toast_network_problem));
                    }
                });
    }

    @Override
    public List<Station> getStations() {
//        return stations;
        final List<Station> list = new ArrayList<>(combinedStations.size());
        for (final CombinedStation combinedStation : combinedStations) {
            final Station station = combinedStation.baseStation;
            final Location location = station.location;
            final Station mapStation = new Station(
                    station.network,
                    new Location(
                            location.type,
                            location.id,
                            location.identityId,
                            location.displayId,
                            location.coord,
                            location.place,
                            location.name,
                            Set.copyOf(combinedStation.getProducts()),
                            location.language,
                            location.additionalData));
            list.add(mapStation);
        }
        return list;
    }

    @Override
    public Integer getFavoriteState(final String stationId) {
        throw new UnsupportedOperationException();
    }

    private CombinedStation createCombinedStation(final Station station) {
        final CombinedStation combinedStation = new CombinedStation();
        final Location location = station.location;
        combinedStation.id = location.id;
        combinedStation.name = location.name;
        combinedStation.place = location.place;
        combinedStation.baseStation = station;
        combinedStation.addStation(station);
        combinedStations.add(combinedStation);

        final ArrayAdapter<CombinedStation> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                combinedStations) {
            @NonNull
            @Override
            public View getView(final int position, @Nullable final View convertView, @NonNull final ViewGroup parent) {
                final View view = convertView != null ? convertView :
                        LayoutInflater.from(DeparturesActivity.this)
                                .inflate(R.layout.station_selector_dropdown_closed, null);
                final TextView textView = view.findViewById(R.id.station_selector_text);
                final CombinedStation item = getItem(position);
                final Location location = item.baseStation.location;
                textView.setText(location.uniqueShortName());
                return view;
            }

            @Override
            public View getDropDownView(
                    final int position,
                    @Nullable final View convertView,
                    @NonNull final ViewGroup parent) {
                final View view = convertView != null ? convertView :
                    LayoutInflater.from(DeparturesActivity.this)
                            .inflate(R.layout.station_selector_dropdown_list_entry, null);
                final TextView textView = view.findViewById(R.id.station_selector_text);
                final CombinedStation combinedStation = getItem(position);
                final Location location = combinedStation.baseStation.location;
                textView.setText(location.uniqueShortName());

                final LineView productLineView = view.findViewById(R.id.station_selector_products);
                productLineView.setDoNotConsumeClicks();
                final List<Product> products = combinedStation.getProducts();
                if (products == null || products.isEmpty()) {
                    productLineView.setVisibility(View.GONE);
                } else {
                    productLineView.setVisibility(View.VISIBLE);
                    productLineView.setProducts(products, selectedNetwork);
                }

                return view;
            }
        };
        dropdownView.setAdapter(adapter);

        final boolean isSelectable = combinedStations.size() > 1;
        dropdownView.setEnabled(isSelectable);
        dropdownView.setClickable(isSelectable);

        return combinedStation;
    }

    private void statusMessage(final String message) {
        final List<Departure> selectedDepartures = getFilteredDepartures();
        if (!(selectedDepartures == null || selectedDepartures.isEmpty()))
            return;
        viewAnimator.setDisplayedChild(1);
        resultStatusView.setText(message);
    }

    @Override
    public void selectStation(final Station aStation) {
        if (aStation == null)
            return;

        final Location location = aStation.location;
        final String locationId = location.id;

        if (location.hasCoord())
            setLocationForMap(location);

        CombinedStation combinedStation = null;
        for (final CombinedStation cs : combinedStations) {
            if (cs.stations.get(locationId) != null) {
                combinedStation = cs;
                break;
            }
        }
        if (combinedStation == null)
            combinedStation = createCombinedStation(aStation);

        final Station station = combinedStation.baseStation;
        final Collection<Station> stations = combinedStation.stations.values();

        final boolean changed = !station.location.equals(selectedLocation);
        selectedStation = station;
        selectedNetwork = station.network;
        selectedLocation = station.location;
        selectedCombinedStation = combinedStation;
        selectedCoord = selectedLocation.hasCoord() ? selectedLocation : null;
        selectedAllDepartures = new ArrayList<>();
        final List<LineDestination> allLines = new ArrayList<>();
        final Set<LineDestination> lineDestinations = new HashSet<>();
        for (final Station s : stations) {
            final List<Departure> departures = s.getDepartures();
            if (departures != null)
                selectedAllDepartures.addAll(departures);
            final List<LineDestination> lines = s.getLines();
            if (lines != null) {
                for (final LineDestination line : lines) {
                    if (!lineDestinations.contains(line)) {
                        lineDestinations.add(line);
                        allLines.add(line);
                    }
                }
            }
        }
        if (selectedAllDepartures != null) {
            selectedAllDepartures.sort((d1, d2) ->
                    Math.toIntExact(d1.getTime().getTime() - d2.getTime().getTime()));
        }
        selectedLines = groupDestinationsByLine(allLines);
        selectedFavState = FavoriteStationsProvider.favState(getContentResolver(), selectedNetwork, selectedLocation);
        selectedFilteredDepartures = null;

        ViewUtils.setVisibility(nearbyButton, selectedCoord != null);
        favoriteButton.setChecked(selectedFavState != null && selectedFavState == FavoriteStationsProvider.TYPE_FAVORITE);

        if (selectedCoord != null) {
            getMapView().animateToLocation(selectedCoord.getLatAsDouble(), selectedCoord.getLonAsDouble());
        }

        for (int index = 0, combinedStationsSize = combinedStations.size(); index < combinedStationsSize; index++) {
            final CombinedStation cs = combinedStations.get(index);
            if (cs.baseStation.location.id.equals(selectedStation.location.id)) {
                dropdownView.setSelection(index);
                pagingPrevious.setStation(index - 1);
                pagingNext.setStation(index + 1);
                break;
            }
        }

        setShowArrivals(showArrivals);
        updateGUI(false);

        // actionBar.setPrimaryTitle(selectedStation.name);
        // actionBar.setSecondaryTitle(selectedStation.place);

        if (changed && selectedAllDepartures.isEmpty())
            requestRefresh(true, false);
    }

    @Override
    public boolean isSelectedStation(final String stationId) {
        return selectedLocation != null && stationId.equals(selectedLocation.id);
    }

    private LinkedHashMap<Line, List<Destination>> groupDestinationsByLine(final List<LineDestination> lineDestinations) {
        if (lineDestinations == null)
            return null;

        final LinkedHashMap<Line, List<Destination>> groups = new LinkedHashMap<>();
        for (final LineDestination lineDestination : lineDestinations) {
            final Line line = lineDestination.line;
            final Destination destination = lineDestination.destination;

            List<Destination> list = groups.get(line);
            if (list == null) {
                if (destination != null)
                    list = new ArrayList<>(2); // A typical line will have two destinations.
                groups.put(line, list);
            }

            if (destination != null) {
                list.add(destination);
            }
        }
        return groups;
    }

    private static class LocationDepartureKey {
        final String stationId;
        final JourneyRef journeyRef;

        private LocationDepartureKey(final String stationId, final JourneyRef journeyRef) {
            this.stationId = stationId;
            this.journeyRef = journeyRef;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof LocationDepartureKey)) return false;
            LocationDepartureKey that = (LocationDepartureKey) o;
            return java.util.Objects.equals(stationId, that.stationId)
                    && java.util.Objects.equals(journeyRef, that.journeyRef);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(stationId, journeyRef);
        }
    }

    private final Map<LocationDepartureKey, Integer> expandedStates = new HashMap<>();

    private LocationDepartureKey getKey(final Location station, final Departure departure) {
        final String identityId = station.identityId;
        if (identityId == null)
            return null;
        final JourneyRef journeyRef = departure.journeyRef;
        if (journeyRef == null)
            return null;
        return new LocationDepartureKey(identityId, journeyRef);
    }

    private int getExpandedState(final Location station, final Departure departure) {
        final LocationDepartureKey key = getKey(station, departure);
        if (key != null) {
            final Integer nExpanded = expandedStates.get(key);
            if (nExpanded != null)
                return nExpanded;
        }
        return 0;
    }

    private void saveExpandedState(final Location station, final Departure departure, final int nExpanded) {
        final LocationDepartureKey key = getKey(station, departure);
        if (key != null)
            expandedStates.put(key, nExpanded);
    }

    public void updateHeader() {
//        // name and id
//        nameView.setText(selectedLocation.uniqueShortName());
//        idView.setText(selectedLocation.displayId != null ? selectedLocation.displayId : "");
//        if (combinedStations.size() > 1) {
//            // headerView.setVisibility(View.VISIBLE);
//            multiStationsView.setVisibility(View.VISIBLE);
//            headerView.setOnClickListener(v -> {
//                final PopupMenu popupMenu = new PopupMenu(v.getContext(), v);
//                final Menu menu = popupMenu.getMenu();
//                for (int i = 0; i < combinedStations.size(); i++) {
//                    final CombinedStation combinedStation = combinedStations.get(i);
//                    menu.add(Menu.NONE, i, Menu.NONE, combinedStation.baseStation.location.uniqueShortName());
//                }
//                popupMenu.setOnMenuItemClickListener(item -> {
//                    final Station newStation = combinedStations.get(item.getItemId()).baseStation;
//                    selectStation(newStation);
//                    return true;
//                });
//                popupMenu.show();
//            });
//        } else {
//            // headerView.setVisibility(View.GONE);
//            multiStationsView.setVisibility(View.GONE);
//            headerView.setOnClickListener(null);
//        }

        final Date showTime = presetTime != null ? presetTime : userTime != null ? userTime : null;
        if (showTime != null) {
            timeView.setVisibility(View.VISIBLE);
            final long presetTimeMs = showTime.getTime();
            final String text = String.format("%s %s",
                    Formats.formatDate(timeZoneSelector, System.currentTimeMillis(), presetTimeMs, PTDate.NETWORK_OFFSET),
                    Formats.formatTime(timeZoneSelector, presetTimeMs, PTDate.NETWORK_OFFSET));
            timeTextView.setText(text);
        } else {
            timeView.setVisibility(View.GONE);
        }

        // lines
        linesGroupFull.removeAllViews();
        linesGroupCompact.removeAllViews();
        if (selectedLines == null || selectedLines.isEmpty()) {
            final List<Product> products = selectedCombinedStation.getProducts();
            if (products == null || products.isEmpty()) {
                linesGroup.setVisibility(View.GONE);
            } else {
                linesGroup.setVisibility(View.VISIBLE);
                linesGroupToggleButton.setVisibility(View.GONE);
                linesGroupToggleButton.setChecked(false);
                linesGroupContainer.setDisplayedChild(0);
                final NetworkProvider networkProvider = NetworkProviderFactory.provider(selectedNetwork);
                for (final Product product : products) {
                    final Line productLine = NetworkProvider.productLine(networkProvider, product);
                    final LineView productLineView = (LineView) getLayoutInflater().inflate(R.layout.departures_header_line_compact, null);
                    productLineView.setLine(productLine);
                    productLineView.setOnClickListener(v -> {
                        toggleFullWordQueryToListFilter("P=" + product.code);
                    });
                    linesGroupCompact.addView(productLineView);
                }
            }
        } else {
            linesGroup.setVisibility(View.VISIBLE);
            linesGroupToggleButton.setVisibility(View.VISIBLE);
            linesGroupFullScroll.setLayoutParams(
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            selectedLines.size() < 6
                                    ? ViewGroup.LayoutParams.WRAP_CONTENT
                                    : (int) getResources().getDimension(R.dimen.departures_header_lines_scroll_max_height)));
            for (final Map.Entry<Line, List<Destination>> linesEntry : selectedLines.entrySet()) {
                final Line line = linesEntry.getKey();
                final List<Destination> destinations = linesEntry.getValue();

                final LineView compactLineView = (LineView) getLayoutInflater().inflate(R.layout.departures_header_line_compact, null);
                compactLineView.setLine(line);
                compactLineView.setOnClickListener(v -> {
                    toggleFullWordQueryToListFilter(line.label);
                });
                linesGroupCompact.addView(compactLineView);

                final View lineRow = getLayoutInflater().inflate(R.layout.departures_header_line_full, null);
                lineRow.setOnClickListener(v -> {
                    toggleFullWordQueryToListFilter(line.label);
                });
                linesGroupFull.addView(lineRow, LINES_LAYOUT_PARAMS);

                final LineView lineView = lineRow.findViewById(R.id.departures_header_line_line);
                lineView.setLine(line);

                final TextView destinationView = lineRow.findViewById(R.id.departures_header_line_destination);
                final StringBuilder text = new StringBuilder();
                if (destinations != null) {
                    for (final Destination destination : destinations) {
                        if (text.length() > 0) {
                            text.append(Constants.CHAR_THIN_SPACE)
                                    .append(Constants.CHAR_LEFT_RIGHT_ARROW)
                                    .append(Constants.CHAR_THIN_SPACE);
                        }
                        text.append(destination.uniqueShortName());
                    }
                }
                destinationView.setText(text);
            }
        }
    }

    private class DeparturesAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final DeparturesActivity context;
        private final LayoutInflater inflater;

        public DeparturesAdapter(final DeparturesActivity context) {
            this.context = context;
            this.inflater = LayoutInflater.from(context);

            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            final List<Departure> selectedDepartures = getFilteredDepartures();
            return selectedDepartures != null ? selectedDepartures.size() : 0;
        }

        @Override
        public int getItemViewType(final int position) {
            return R.layout.departures_entry;
        }

        public Departure getItem(final int position) {
            return requireNonNull(getFilteredDepartures()).get(position);
        }

        @Override
        public long getItemId(final int position) {
            final Departure item = getItem(position);
            final JourneyRef journeyRef = item.journeyRef;
            if (journeyRef != null)
                return journeyRef.hashCode();
            return item.hashCode();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull final ViewGroup parent, final int viewType) {
            return new DepartureViewHolder(context,
                    inflater.inflate(R.layout.departures_entry, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull final RecyclerView.ViewHolder holder, final int position) {
            final Departure departure = getItem(position);
            ((DepartureViewHolder) holder).bind(selectedNetwork, selectedLocation, departure);
        }
    }

    private static class DepartureViewHolder extends RecyclerView.ViewHolder {
        private final TextView timeRelView;
        private final TextView timeAbsView;
        private final TextView delayView;
        private final LineView lineView;
        private final OverflowTextView destinationView;
        private final TextView destinationOverflowView;
        private final TextView positionView;
        private final TextView capacity1stView;
        private final TextView capacity2ndView;
        private final TextView msgView;
        private Location station;
        private Departure departure;
        private String msgViewMessageText;
        private int msgViewExpanded;

        private final DeparturesActivity context;

        public DepartureViewHolder(final DeparturesActivity context, final View itemView) {
            super(itemView);

            timeRelView = itemView.findViewById(R.id.departures_entry_time_rel);
            timeAbsView = itemView.findViewById(R.id.departures_entry_time_abs);
            delayView = itemView.findViewById(R.id.departures_entry_delay);
            lineView = itemView.findViewById(R.id.departures_entry_line);
            destinationView = itemView.findViewById(R.id.departures_entry_destination);
            destinationOverflowView = itemView.findViewById(R.id.departures_entry_destination_overflow);
            positionView = itemView.findViewById(R.id.departures_entry_position);
            capacity1stView = itemView.findViewById(R.id.departures_entry_capacity_1st_class);
            capacity2ndView = itemView.findViewById(R.id.departures_entry_capacity_2nd_class);
            msgView = itemView.findViewById(R.id.departures_entry_msg);
            msgViewExpanded = 0;
            msgViewMessageText = null;
            msgView.setOnClickListener(v -> {
                msgViewExpanded += 1;
                if (msgViewExpanded >= 3)
                    msgViewExpanded = 0;
                context.saveExpandedState(station, departure, msgViewExpanded);
                renderMsgView();
            });

            this.context = context;
        }

        public void bind(final NetworkId network, final Location station, final Departure departure) {
            this.station = station;
            this.departure = departure;
            render();
        }

        public void onTimerTick(final long nowMs) {
            renderTimeDependentElements(nowMs);
        }

        private boolean renderTimeDependentElements(final long now) {
            final boolean refIsNow;
            final long referenceTime;
            if (context.presetTime != null) {
                final long pt = context.presetTime.getTime();
                refIsNow = pt <= now;
                referenceTime = refIsNow ? now : pt;
            } else if (context.userTime != null) {
                refIsNow = false;
                referenceTime = context.userTime.getTime();
            } else {
                refIsNow = true;
                referenceTime = now;
            }

            context.timeTextView.setTextColor(context.getColor(refIsNow ? R.color.fg_highlighted : R.color.fg_significant));

            final PTDate predictedTime = departure.predictedTime;
            final PTDate plannedTime = departure.plannedTime;
            final PTDate time;
            final boolean isPredicted = predictedTime != null;
            if (predictedTime != null)
                time = predictedTime;
            else if (plannedTime != null)
                time = plannedTime;
            else
                throw new IllegalStateException();

            final long timeMillis = time.getTime();
            final boolean isPast = timeMillis < referenceTime;

            itemView.setBackgroundColor(isPast
                    ? context.getColor(R.color.bg_station_before)
                    : ViewUtils.getAttrColor(context, R.attr.bg_level0));

            final String relTime = Formats.formatTimeDiff(context, referenceTime, timeMillis, refIsNow);
            timeRelView.setText(relTime);

            final PTDate displayTime = context.timeZoneSelector.getDisplay(time);
            final StringBuilder timeAbs = new StringBuilder(Formats.formatDate(
                    context.timeZoneSelector, referenceTime, displayTime, false, ""));
            if (timeAbs.length() > 0)
                timeAbs.append(',').append(Constants.CHAR_HAIR_SPACE);
            timeAbs.append(Formats.formatTime(context.timeZoneSelector, displayTime));
            timeAbsView.setText(timeAbs);

            return isPredicted;
        }

        private void render() {
            final long now = System.currentTimeMillis();
            final boolean isPredicted = renderTimeDependentElements(now);

            final PTDate predictedTime = departure.predictedTime;
            final PTDate plannedTime = departure.plannedTime;
            final boolean isCancelled = departure.cancelled;
            final boolean isPredictedTimeMissing = departure.isPredictedTimeMissing;

            // time rel
            ViewUtils.setTypeFace(timeRelView, isPredicted ? Typeface.ITALIC : Typeface.NORMAL);
            ViewUtils.setCancelledStrikeThru(timeRelView, isCancelled);

            // time abs
            ViewUtils.setTypeFace(timeAbsView, (isPredicted ? Typeface.ITALIC : 0) + (isCancelled ? Typeface.BOLD : 0));
            ViewUtils.setCancelledStrikeThru(timeAbsView, isCancelled);
            timeAbsView.setTextColor(context.getColor(isCancelled ? R.color.fg_cancelled : R.color.fg_significant));

            // delay
            if (isPredicted) {
                final long delay = predictedTime != null && plannedTime != null
                        ? predictedTime.getTime() - plannedTime.getTime() : 0;
                final long delayMins = delay / Constants.MINUTE_IN_MILLIS;
                delayView.setText(delayMins == 0 ? null : context.getString(R.string.departures_delay_format, delayMins));
                ViewUtils.setTypeFace(delayView, Typeface.ITALIC);
            } else if (isPredictedTimeMissing) {
                delayView.setText(context.getString(R.string.departures_delay_missing));
                ViewUtils.setTypeFace(delayView, Typeface.BOLD);
            } else {
                delayView.setText(null);
                ViewUtils.setTypeFace(delayView, Typeface.NORMAL);
            }
            ViewUtils.setCancelledStrikeThru(delayView, isCancelled);

            // line
            lineView.setLine(departure.line);
            ViewUtils.setCancelledStrikeThru(lineView, isCancelled);

            // destination
            final Destination destination = departure.destination;
            final boolean isArrival = departure.isArrival;
            final String destinationText;
            if (destination != null) {
                if (context.isShowOriginalDirectionText() && destination.directionText != null) {
                    destinationText = (isArrival ? Constants.ORIGIN_ARROW_PREFIX : Constants.DESTINATION_ARROW_PREFIX) + destination.directionText;
                } else {
                    final String prefix;
                    if (!destination.isNotCommonType) {
                        prefix = isArrival ? Constants.ORIGIN_ARROW_PREFIX : Constants.DESTINATION_ARROW_PREFIX;
                    } else if (destination.location.type == LocationType.STATION) {
                        prefix = isArrival ? Constants.ORIGIN_STATION_ARROW_PREFIX : Constants.DESTINATION_STATION_ARROW_PREFIX;
                    } else {
                        prefix = isArrival ? Constants.ORIGIN_DIRECTION_ARROW_PREFIX : Constants.DESTINATION_DIRECTION_ARROW_PREFIX;
                    }
                    destinationText = prefix + Formats.fullLocationNameIfDifferentPlace(destination.location, station);
                }
                destinationView.setText(destinationText);
//                itemView.setOnClickListener(destination.id == null ? null : v ->
//                        start(context, network, destination, null, null));
                ViewUtils.setCancelledStrikeThru(destinationView, isCancelled);
                ViewUtils.setCancelledStrikeThru(destinationOverflowView, isCancelled);
            } else {
                destinationView.setText(null);
//                itemView.setOnClickListener(null);
            }

            if (departure.journeyRef != null
                    && NetworkProviderFactory.provider(context.network).hasCapabilities(NetworkProvider.Capability.JOURNEY)) {
                final View.OnClickListener onClickListener = clickedView -> {
                    context.queryJourneyRunnable = QueryJourneyRunnable.startShowJourney(
                            context, clickedView, context.queryJourneyRunnable,
                            context.handler, context.backgroundHandler,
                            context.selectedNetwork, departure.journeyRef,
                            context.isDriverMode,
                            station, departure.plannedTime,
                            null, null,
                            true,
                            false,
                            context.getReturnHereIntent());
                };
                itemView.setOnClickListener(onClickListener);
                lineView.setOnClickListener(onClickListener);
//                destinationView.setOnClickListener(onClickListener);
            } else {
                itemView.setOnClickListener(null);
                lineView.setOnClickListener(null);
            }

            final Position position = departure.getPosition();
            if (position != null) {
                positionView.setVisibility(View.VISIBLE);
                positionView.setText(position.toString());
                positionView.setBackgroundColor(context.getColor(
                        position.equals(departure.plannedPosition)
                                ? R.color.bg_position
                                : R.color.bg_position_changed));
                ViewUtils.setCancelledStrikeThru(positionView, isCancelled);
            } else {
                positionView.setVisibility(View.GONE);
            }

            // capacity
            final int[] capacity = departure.capacity;
            if (capacity != null) {
                capacity1stView.setVisibility(View.VISIBLE);
                capacity2ndView.setVisibility(View.VISIBLE);
                capacity(capacity1stView, capacity[0]);
                capacity(capacity2ndView, capacity[1]);
            } else {
                capacity1stView.setVisibility(View.GONE);
                capacity2ndView.setVisibility(View.GONE);
            }

            // message
            msgViewMessageText = (departure.message == null && departure.line.message == null) ? null
                : Stream.of(departure.message, departure.line.message)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.joining("\n"));
            msgViewExpanded = context.getExpandedState(station, departure);
            renderMsgView();
        }

        private void renderMsgView() {
            if (!context.showJourneyMessages || msgViewMessageText == null) {
                msgView.setVisibility(View.GONE);
                msgView.setText(null);
                return;
            }

            msgView.setVisibility(View.VISIBLE);
            final String displayMessage;
            final int colorResId;
            if (msgViewExpanded >= 2 || msgViewMessageText.length() < 80) {
                displayMessage = msgViewMessageText;
                colorResId = R.color.fg_significant;
            } else {
                if (msgViewExpanded == 1) {
                    final int splitIndex = msgViewMessageText.indexOf(ApiProvider.LESS_IMPORTANT_HTML_SPLIT_MARKER);
                    if (splitIndex < 0) {
                        displayMessage = msgViewMessageText;
                        colorResId = R.color.fg_significant;
                    } else if (splitIndex == 0) {
                        displayMessage = msgViewMessageText.replace(
                                ApiProvider.LESS_IMPORTANT_HTML_SPLIT_MARKER + "<br>",
                                ApiProvider.LESS_IMPORTANT_HTML_SPLIT_MARKER);
                        colorResId = R.color.fg_significant;
                    } else if (splitIndex + ApiProvider.LESS_IMPORTANT_HTML_SPLIT_MARKER.length()
                            >= msgViewMessageText.length()) {
                        displayMessage = msgViewMessageText;
                        colorResId = R.color.fg_significant;
                    } else {
                        displayMessage = context.getString(R.string.trip_details_shortened_message,
                                msgViewMessageText.substring(0, splitIndex));
                        colorResId = R.color.fg_significant;
                    }
                } else {
                    displayMessage = context.getString(R.string.trip_details_shortened_message,
                            msgViewMessageText.substring(0, Math.min(msgViewMessageText.length(), 60)));
                    colorResId = R.color.fg_insignificant;
                }
            };
            if (displayMessage.equals(msgViewMessageText))
                msgViewExpanded = 2;
            final Spanned html = HtmlUtils.spannedFromHtml(HtmlUtils.makeLinksClickableInHtml(displayMessage));
            msgView.setText(html);
            msgView.setTextColor(context.getColor(colorResId));
            msgView.setMovementMethod(LinkMovementMethod.getInstance());
        }

        private void capacity(final TextView capacityView, final int capacity) {
            if (capacity == 1)
                capacityView.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.capacity_1, 0);
            else if (capacity == 2)
                capacityView.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.capacity_2, 0);
            else if (capacity == 3)
                capacityView.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.capacity_3, 0);
        }
    }

    private class Paging {
        private final ViewGroup page;
        private final TextView name;
        private final LinearLayout lines;

        private int currentIndex;

        private Paging(final int pageId) {
            page = findViewById(pageId);
            name = page.findViewById(R.id.departures_paging_name);
            lines = page.findViewById(R.id.departures_paging_lines);
        }

        private void setStation(final int aIndex) {
            final int numStations = combinedStations.size();
            if (numStations < 2) {
                page.setVisibility(View.GONE);
                return;
            }
            page.setVisibility(View.VISIBLE);
            currentIndex = aIndex < 0 ? numStations - 1 : aIndex >= numStations ? 0 : aIndex;
            final CombinedStation combinedStation = combinedStations.get(currentIndex);
            name.setText(Formats.makeBreakableStationName(combinedStation.baseStation.location.name));

            lines.removeAllViews();
            final List<Product> products = combinedStation.getProducts();
            if (products == null || products.isEmpty()) {
                lines.setVisibility(View.GONE);
            } else {
                lines.setVisibility(View.VISIBLE);
                final NetworkProvider networkProvider = NetworkProviderFactory.provider(selectedNetwork);
                for (final Product product : products) {
                    final Line productLine = NetworkProvider.productLine(networkProvider, product);
                    final LineView productLineView = (LineView) getLayoutInflater().inflate(R.layout.departures_paging_line, lines, false);
                    productLineView.setLine(productLine);
                    lines.addView(productLineView);
                }
            }
        }

        private void onPaged() {
            final int newPosition = Math.min(Math.max(currentIndex, 0), combinedStations.size() - 1);
            selectStation(combinedStations.get(newPosition).baseStation);
        }
    }
}
