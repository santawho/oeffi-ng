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

package de.schildbach.oeffi.directions;

import android.animation.LayoutTransition;
import android.app.DatePickerDialog;
import android.app.PendingIntent;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnLongClickListener;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.DatePicker;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;

import de.schildbach.oeffi.util.HtmlUtils;
import de.schildbach.oeffi.util.MapPopupMenu;
import de.schildbach.oeffi.util.PopupMenu;
import android.widget.TextView;
import android.widget.TimePicker;

import androidx.annotation.NonNull;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.Constants;
import de.schildbach.oeffi.FromViaToAware;
import de.schildbach.oeffi.OeffiActionBar;
import de.schildbach.oeffi.OeffiMainActivity;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.directions.navigation.NavigationNotification;
import de.schildbach.oeffi.directions.navigation.TripNavigatorActivity;
import de.schildbach.oeffi.mapview.OeffiMapView;
import de.schildbach.oeffi.preference.DirectionsParamsFragment;
import de.schildbach.oeffi.preference.PreferenceActivity;
import de.schildbach.oeffi.util.ResourceUtil;
import de.schildbach.oeffi.util.TimeSpec;
import de.schildbach.oeffi.util.TimeSpec.DepArr;
import de.schildbach.oeffi.directions.list.QueryHistoryAdapter;
import de.schildbach.oeffi.directions.list.QueryHistoryClickListener;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.stations.FavoriteStationsProvider;
import de.schildbach.oeffi.stations.FavoriteUtils;
import de.schildbach.oeffi.stations.StationContextMenu;
import de.schildbach.oeffi.stations.DeparturesActivity;
import de.schildbach.oeffi.stations.StationsActivity;
import de.schildbach.oeffi.util.ViewUtils;
import de.schildbach.oeffi.util.locationview.AutoCompleteLocationsHandler;
import de.schildbach.oeffi.util.ConnectivityBroadcastReceiver;
import de.schildbach.oeffi.util.DialogBuilder;
import de.schildbach.oeffi.util.DividerItemDecoration;
import de.schildbach.oeffi.util.Formats;
import de.schildbach.oeffi.util.ExternalMapsUtils;
import de.schildbach.oeffi.util.LocationUriParser;
import de.schildbach.oeffi.util.Objects;
import de.schildbach.oeffi.util.Toast;
import de.schildbach.oeffi.util.ToggleImageButton;
import de.schildbach.oeffi.util.locationview.LocationTextView;
import de.schildbach.oeffi.util.locationview.LocationView;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.provider.NetworkProvider;
import de.schildbach.pte.provider.NetworkProvider.Capability;
import de.schildbach.pte.provider.NetworkProvider.TripFlag;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.dto.QueryTripsResult;
import de.schildbach.pte.dto.PTDate;
import de.schildbach.pte.dto.Trip;
import de.schildbach.pte.dto.TripOptions;
import de.schildbach.pte.dto.TripRef;
import de.schildbach.pte.dto.TripShare;
import okhttp3.HttpUrl;

import org.msgpack.core.MessagePack;
import org.msgpack.core.MessageUnpacker;

import javax.annotation.Nullable;
import javax.net.ssl.SSLException;

import java.io.IOException;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

public class DirectionsActivity extends OeffiMainActivity implements
        QueryHistoryClickListener,
        QueryHistoryAdapter.ContextListener,
        LocationSelector.LocationSelectionListener {
    public static final String LINK_IDENTIFIER_TRIP = "trip";
    public static final String LINK_IDENTIFIER_SHARE_TRIP = "share-trip";

    private ConnectivityManager connectivityManager;

    private View quickReturnView;
    private LocationSelector locationSelector;
    private ToggleImageButton buttonOptions;
    private ImageButton buttonVia;
    private LocationView viewFromLocation;
    private LocationView viewViaLocation;
    private LocationView viewToLocation;
    private View viewProducts;
    private List<ToggleImageButton> viewProductToggles = new ArrayList<>(8);
    private CheckBox viewBike;
    private CheckBox viewDirectOption;
    private Button viewTimeDepArr;
    private Button viewTime1;
    private Button viewTime2;
    private Button viewGo;
    private ImageView viewGoBike;
    private RecyclerView viewQueryHistoryList;
    private QueryHistoryAdapter queryHistoryListAdapter;
    private View viewQueryHistoryEmpty;
    private View viewQueryMissingCapability;
    private TextView connectivityWarningView;

    private TimeSpec timeSpec = null;
    private boolean timeIsToday;
    private TripsOverviewActivity.RenderConfig renderConfig;

    private MyQueryTripRunnable queryTripRunnable;
    private String loadSharedTripMessageText;
    private HandlerThread backgroundThread;
    private Handler backgroundHandler;
    private final Handler handler = new Handler();
    private BroadcastReceiver connectivityReceiver;
    private BroadcastReceiver tickReceiver;

    private boolean autoFinishOnRestart;

    public Drawable drawableSwipeStarBorder;
    public Drawable drawableSwipeStarSolid;
    public Drawable drawableSwipeNavigate;
    public Drawable drawableSwipeDelete;

    private static final String INTENT_EXTRA_FROM_LOCATION = DirectionsActivity.class.getName() + ".from_location";
    private static final String INTENT_EXTRA_TO_LOCATION = DirectionsActivity.class.getName() + ".to_location";
    private static final String INTENT_EXTRA_VIA_LOCATION = DirectionsActivity.class.getName() + ".via_location";
    private static final String INTENT_EXTRA_TIME_SPEC = DirectionsActivity.class.getName() + ".time_spec";
    private static final String INTENT_EXTRA_AUTOGO = DirectionsActivity.class.getName() + ".autogo";
    private static final String INTENT_EXTRA_COMMAND = DirectionsActivity.class.getName() + ".command";
    private static final String INTENT_EXTRA_RENDERCONFIG = DirectionsActivity.class.getName() + ".config";

    public static Location EMPTY_LOCATION = new Location(LocationType.ANY, null, null, null, null);

    private static boolean isEmptyLocation(final Location location) {
        return location == null || (location.type == LocationType.ANY && location.name == null);
    }

    public static void start(
            final Context context,
            final NetworkId networkId,
            @Nullable final Location fromLocation,
            @Nullable final Location toLocation,
            @Nullable final Location viaLocation,
            @Nullable final TimeSpec timeSpec,
            @Nullable final TripsOverviewActivity.RenderConfig renderConfig,
            final boolean autoGo,
            final Intent returnToIntent,
            final int intentFlags) {
        Intent intent = new Intent(context, DirectionsActivity.class).addFlags(intentFlags);
        if (networkId != null)
            intent.putExtra(DirectionsActivity.INTENT_EXTRA_NETWORK_NAME, networkId.name());
        if (fromLocation != null)
            intent.putExtra(DirectionsActivity.INTENT_EXTRA_FROM_LOCATION, fromLocation);
        if (toLocation != null)
            intent.putExtra(DirectionsActivity.INTENT_EXTRA_TO_LOCATION, toLocation);
        if (viaLocation != null)
            intent.putExtra(DirectionsActivity.INTENT_EXTRA_VIA_LOCATION, viaLocation);
        if (timeSpec != null)
            intent.putExtra(DirectionsActivity.INTENT_EXTRA_TIME_SPEC, timeSpec);
        if (renderConfig != null)
            intent.putExtra(INTENT_EXTRA_RENDERCONFIG, renderConfig);
        if (autoGo)
            intent.putExtra(INTENT_EXTRA_AUTOGO, true);
        intent = addFinishingPendingIntent(context, intent, returnToIntent);
        context.startActivity(intent);
    }

    public static class Command implements Serializable {
        private static final long serialVersionUID = 4782653146464112314L;
        public String fromText;
        public String toText;
        public String viaText;
        public TimeSpec time;
    }

    public static void start(
            final Context context,
            final Command command,
            final int intentFlags) {
        final Intent intent = new Intent(context, DirectionsActivity.class).addFlags(intentFlags);
        intent.putExtra(DirectionsActivity.INTENT_EXTRA_COMMAND, command);
        context.startActivity(intent);
    }

    public static Intent handleAppLink(
            final Context context,
            final List<String> actionArgs) {
        final String action = actionArgs.get(0);
        if (LINK_IDENTIFIER_TRIP.equals(action)
            || LINK_IDENTIFIER_SHARE_TRIP.equals(action)) {
            return new Intent(context, DirectionsActivity.class);
        }
        return null;
    }

    @Override
    protected String taskName() {
        return "directions";
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);

        if (savedInstanceState != null)
            restoreInstanceState(savedInstanceState);

        backgroundThread = new HandlerThread("Directions.queryTripsThread", Process.THREAD_PRIORITY_BACKGROUND);
        backgroundThread.start();
        backgroundHandler = new Handler(backgroundThread.getLooper());

        drawableSwipeStarBorder = ResourceUtil.getDrawableInTextColor(this, R.drawable.ic_star_border_black_24dp);
        drawableSwipeStarSolid = ResourceUtil.getDrawableInTextColor(this, R.drawable.ic_star_white_24dp);
        drawableSwipeNavigate = ResourceUtil.getDrawableInTextColor(this, R.drawable.ic_navigation_white_24dp);
        drawableSwipeDelete = ResourceUtil.getDrawableInTextColor(this, R.drawable.ic_delete_black_24dp);

        handleIntent(getIntent(), false);
    }

    protected int getActionBarColorId() {
        return R.color.bg_action_bar_directions;
    }

    protected int getActionBarTitleStringId() {
        return R.string.directions_activity_title;
    }

    @Override
    protected int getGlobalOptionsId() {
        return R.id.global_options_directions;
    }

    protected boolean isForceDirectOption() {
        return false;
    }

    @Override
    protected boolean acceptNetworkChanges() {
        if (renderConfig.isAlternativeConnectionSearch)
            return false;
        return super.acceptNetworkChanges();
    }

    @Override
    public void onNewIntent(@NonNull final Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent, true);
    }

    private void handleIntent(final Intent intent, final boolean isNewIntent) {
        if (connectivityReceiver != null) {
            unregisterReceiver(connectivityReceiver);
            connectivityReceiver = null;
        }

        if (isNewIntent || timeSpec == null)
            timeSpec = new TimeSpec.Relative(0);

        if (intent.hasExtra(INTENT_EXTRA_RENDERCONFIG))
            renderConfig = (TripsOverviewActivity.RenderConfig) intent.getSerializableExtra(INTENT_EXTRA_RENDERCONFIG);
        else if (!isNewIntent)
            renderConfig = new TripsOverviewActivity.RenderConfig();

        if (!isNewIntent) {
            setContentView(R.layout.directions_content);
            final View contentView = findViewById(android.R.id.content);
            ViewCompat.setOnApplyWindowInsetsListener(contentView, (v, windowInsets) -> {
                final Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(insets.left, 0, insets.right, 0);
                return windowInsets;
            });

            final OeffiActionBar actionBar = getMyActionBar();
            addNetworkStatisticsDisplay();
            setPrimaryColor(renderConfig.actionBarColor > 0 ? renderConfig.actionBarColor : getActionBarColorId());
            actionBar.setPrimaryTitle(getActionBarTitleStringId());
            if (renderConfig.isAlternativeConnectionSearch
                    || prefs.getBoolean("user_interface_directions_show_clear_button_enabled", false)) {
                actionBar.addButton(R.drawable.ic_clear_white_24dp, R.string.directions_action_restart_planning_title)
                        .setOnClickListener(v -> {
                            // finish();
                            final Intent newIntent = new Intent(this, DirectionsActivity.this.getClass());
                            // newIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            newIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            newIntent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
                            startActivity(newIntent);
                        });
            }
            // addShowMapButtonToActionBar();
            actionBar.setTitlesOnClickListener(v -> startNetworkPicker());
            buttonOptions = actionBar.addColoredToggleButton(R.drawable.ic_filter_list_white_24dp, // ic_expand_..._24dp
                    R.color.fg_action_bar_selectable_button,
                    R.string.directions_action_options_title);
            buttonOptions.setOnCheckedChangeListener((buttonView, isChecked) -> {
                expandOptions(isChecked);
                updateMap();
            });
            buttonVia = actionBar.addColoredButton(R.drawable.ic_trip_via_24dp, R.string.directions_action_via_title);
            buttonVia.setOnClickListener(v -> {
                ViewUtils.setVisibility(viewViaLocation, !ViewUtils.isVisible(viewViaLocation));
            });
            if (!renderConfig.isAlternativeConnectionSearch) {
                actionBar.addButton(R.drawable.ic_shuffle_white_24dp, R.string.directions_action_return_trip_title)
                        .setOnClickListener(v -> viewToLocation.exchangeWith(viewFromLocation));
            }
            actionBar.overflow(R.menu.directions_options, item -> {
                final int itemId = item.getItemId();
                if (itemId == R.id.directions_options_clear_history) {
                    if (network != null) {
                        DialogBuilder.get(this)
                            .setMessage(R.string.directions_query_history_clear_confirm_message)
                            .setPositiveButton(R.string.directions_query_history_clear_confirm_button_clear_non_favorite,
                                    (dialog, which) -> {
                                        queryHistoryListAdapter.removeAllHistoryEntries(true);
                                        viewFromLocation.reset();
                                        viewViaLocation.reset();
                                        viewToLocation.reset();
                                    })
                            .setNeutralButton(R.string.directions_query_history_clear_confirm_button_clear_all,
                                    (dialog, which) -> {
                                        queryHistoryListAdapter.removeAllHistoryEntries(false);
                                        viewFromLocation.reset();
                                        viewViaLocation.reset();
                                        viewToLocation.reset();
                                    })
                            .setNegativeButton(R.string.directions_query_history_clear_confirm_button_cancel, null)
                            .show();
                    }
                    return true;
                } else if (itemId == R.id.directions_options_clear_bookmarks) {
                    if (network != null) {
                        DialogBuilder.get(this)
                                .setMessage(R.string.directions_query_stored_trips_clear_confirm_message)
                                .setPositiveButton(R.string.directions_query_stored_trips_clear_confirm_button_clear_expired_only,
                                        (dialog, which) -> {
                                            queryHistoryListAdapter.removeAllStoredTrips(true);
                                        })
                                .setNeutralButton(R.string.directions_query_stored_trips_clear_confirm_button_clear_all,
                                        (dialog, which) -> {
                                            queryHistoryListAdapter.removeAllStoredTrips(false);
                                        })
                                .setNegativeButton(R.string.directions_query_stored_trips_clear_confirm_button_cancel, null)
                                .show();
                    }
                    return true;
                } else {
                    return false;
                }
            });
            actionBar.concludeSetup();

            findViewById(R.id.directions_network_missing_capability_button)
                    .setOnClickListener(v -> startNetworkPicker());
            connectivityWarningView = findViewById(R.id.directions_connectivity_warning_box);

            initLayoutTransitions();

            viewFromLocation = findViewById(R.id.directions_from);
            // keep the mode button enabled even when searching for alternative connections
            viewFromLocation.setEnabled(!renderConfig.isAlternativeConnectionSearch, true);
            viewFromLocation.setStationAsAddressEnabled(true);

            viewViaLocation = findViewById(R.id.directions_via);
            viewViaLocation.setStationsOnly(true);

            viewToLocation = findViewById(R.id.directions_to);
            viewToLocation.setOnEditorActionListener((v, actionId, event) -> {
                if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (actionId == EditorInfo.IME_ACTION_GO) {
                        handleAutoGo();
                        return true;
                    } else if (actionId == EditorInfo.IME_ACTION_DONE) {
                        requestFocusFirst();
                        return true;
                    }
                }
                return false;
            });
            viewToLocation.setStationAsAddressEnabled(true);

            setupLocationViews();

            viewProducts = findViewById(R.id.directions_products);
            viewProductToggles.clear();
            viewProductToggles.add(findViewById(R.id.directions_products_i));
            viewProductToggles.add(findViewById(R.id.directions_products_r));
            viewProductToggles.add(findViewById(R.id.directions_products_s));
            viewProductToggles.add(findViewById(R.id.directions_products_u));
            viewProductToggles.add(findViewById(R.id.directions_products_t));
            viewProductToggles.add(findViewById(R.id.directions_products_b));
            viewProductToggles.add(findViewById(R.id.directions_products_p));
            viewProductToggles.add(findViewById(R.id.directions_products_h));
            viewProductToggles.add(findViewById(R.id.directions_products_f));
            viewProductToggles.add(findViewById(R.id.directions_products_c));

            final OnLongClickListener productLongClickListener = clickedView -> {
                final Product product = Product.fromCode(((String) clickedView.getTag()).charAt(0));
                final String productName = ResourceUtil.getProductName(product);
                final TextView titleView = new TextView(this);
                final int hPad = getResources().getDimensionPixelSize(R.dimen.text_padding_horizontal_lax);
                final int vPad = getResources().getDimensionPixelSize(R.dimen.text_padding_vertical_lax);
                titleView.setPadding(hPad, vPad, hPad, vPad);
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimensionPixelSize(R.dimen.font_size_large));
                titleView.setText(HtmlUtils.spannedFromHtml(getString(R.string.directions_products_prompt, productName)));
                DialogBuilder.get(DirectionsActivity.this)
                    .setCanceledOnTouchOutside(true)
                    .setCustomTitle(titleView)
                    .setItems(ResourceUtil.getStringArray(R.array.directions_products, productName),
                            (dialog, which) -> {
                                final Set<Product> networkDefaultProducts = getNetworkDefaultProducts();
                                final Set<Product> customDefaultProducts = getCustomDefaultProducts();
                                final Function<ToggleImageButton, Boolean> checkedStateFunction;
                                switch (which) {
                                    case 0: // only this
                                        checkedStateFunction = (view) -> view.equals(clickedView);
                                        break;
                                    case 1: // all except this
                                        checkedStateFunction = (view) -> !view.equals(clickedView);
                                        break;
                                    case 2: // network defaults
                                        checkedStateFunction = (view) -> networkDefaultProducts.contains(
                                                Product.fromCode(((String) view.getTag()).charAt(0)));
                                        break;
                                    case 3: // all true
                                        checkedStateFunction = (view) -> true;
                                        break;
                                    case 4: // only local products
                                        checkedStateFunction = (view) -> Product.LOCAL_PRODUCTS.contains(
                                                Product.fromCode(((String) view.getTag()).charAt(0)));
                                        break;
                                    case 5: // save as defaults
                                        customDefaultProducts.clear();
                                        for (final ToggleImageButton view : viewProductToggles) {
                                            if (view.isChecked())
                                                customDefaultProducts.add(Product.fromCode(((String) view.getTag()).charAt(0)));
                                        }
                                        saveCustomDefaultProducts(customDefaultProducts);
                                        checkedStateFunction = null;
                                        break;
                                    case 6: // clear saved defaults
                                        saveCustomDefaultProducts(null);
                                        checkedStateFunction = null;
                                        break;
                                    case 7: // apply saved defaults
                                        checkedStateFunction = (view) -> customDefaultProducts.contains(
                                                Product.fromCode(((String) view.getTag()).charAt(0)));
                                        break;
                                    default:
                                        return;
                                }
                                for (final ToggleImageButton view : viewProductToggles) {
                                    final boolean checked = checkedStateFunction != null
                                            ? checkedStateFunction.apply(view)
                                            : view.isChecked();
                                    setProductToggle(view, checked);
                                }
                                expandOptionsIfRequired();
                            })
                    .setCancelable(true)
                    .show();
                return true;
            };
            for (final ToggleImageButton buttonView : viewProductToggles) {
                buttonView.setOnLongClickListener(productLongClickListener);
                buttonView.setOnClickListener(v -> {
                    setProductToggle(buttonView, buttonView.isChecked());
                    expandOptionsIfRequired();
                });
//                buttonView.setOnCheckedChangeListener((v, isChecked) -> {
//                    setProductToggle(buttonView, isChecked);
//                });
            }

            viewDirectOption = findViewById(R.id.directions_option_direct);
            viewDirectOption.setOnClickListener(v -> expandOptionsIfRequired());
            if (isForceDirectOption()) {
                viewDirectOption.setChecked(true);
                viewDirectOption.setEnabled(false);
            }
            viewBike = findViewById(R.id.directions_option_bike);
            viewBike.setOnClickListener(v -> expandOptionsIfRequired());
            final boolean bicycleIsDefault = isBicycleTravel() && !preferBicycleCarriageOff();
            // viewBike.setChecked(bicycleIsDefault);
            viewBike.setText(bicycleIsDefault ? R.string.directions_option_without_bike : R.string.directions_option_with_bike);

            final boolean timeAndGoAtBottom = prefs.getBoolean("user_interface_directions_time_and_go_bottom_enabled", false);
            final ViewGroup timeAndGo = findViewById(timeAndGoAtBottom ? R.id.time_and_go_bottom : R.id.time_and_go_top);
            timeAndGo.setVisibility(View.VISIBLE);

            viewTimeDepArr = timeAndGo.findViewById(R.id.directions_time_dep_arr);
            viewTimeDepArr.setOnClickListener(v -> {
                DialogBuilder.get(DirectionsActivity.this)
                    .setTitle(R.string.directions_set_time_prompt)
                    .setItems(R.array.directions_set_time, (dialog, which) -> {
                        final String[] parts = getResources().getStringArray(R.array.directions_set_time_values)[which]
                                .split("_");
                        final DepArr depArr = DepArr.valueOf(parts[0]);
                        if (parts[1].equals("AT")) {
                            timeSpec = new TimeSpec.Absolute(depArr, timeSpec.timeInMillis());
                            timeIsToday = false;
                            // and immediately ask for date and then time
                            dateClicked();
                        } else if (parts[1].equals("IN")) {
                            if (parts.length > 2) {
                                timeSpec = new TimeSpec.Relative(depArr,
                                        Long.parseLong(parts[2]) * Constants.MINUTE_IN_MILLIS);
                            } else {
                                timeSpec = new TimeSpec.Relative(depArr, 0);
                                handleDiffClick();
                            }
                        } else {
                            throw new IllegalStateException(parts[1]);
                        }
                        updateGUI();
                    })
                    .show();
            });
            viewTimeDepArr.setOnLongClickListener(v -> {
                final boolean isSetToNow = timeSpec instanceof TimeSpec.Relative && ((TimeSpec.Relative) timeSpec).diffMs == 0;
                if (isSetToNow) {
//                    // set to depart at ...
//                    timeSpec = new TimeSpec.Absolute(DepArr.DEPART, timeSpec.timeInMillis());
//                    timeIsToday = true;
//                    //  ... and ask for date and time
//                    dateClicked();
                    handleDiffClick();
                } else {
                    // revert to depart now
                    timeSpec = new TimeSpec.Relative(DepArr.DEPART, 0);
                }
                updateGUI();
                return true;
            });

            viewTime1 = timeAndGo.findViewById(R.id.directions_time_1);
            viewTime2 = timeAndGo.findViewById(R.id.directions_time_2);

            viewGo = timeAndGo.findViewById(R.id.directions_go);
            viewGo.setOnClickListener(v -> handleGo(false));
            viewGo.setOnLongClickListener(v -> { handleGo(true); return true; });
            viewGoBike = timeAndGo.findViewById(R.id.directions_go_bike);

            viewQueryHistoryList = findViewById(R.id.directions_query_history_list);
            viewQueryHistoryList.setLayoutManager(new LinearLayoutManager(this));
            viewQueryHistoryList.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL_LIST));
            newQueryHistoryListAdapter();

            final CoordinatorLayout.LayoutParams coordinatorLayoutParams = new CoordinatorLayout.LayoutParams(
                    viewQueryHistoryList.getLayoutParams().width, viewQueryHistoryList.getLayoutParams().height);
            coordinatorLayoutParams.setBehavior(new CoordinatorLayout.Behavior<View>() { // QuickReturnBehavior
                @Override
                public boolean onStartNestedScroll(
                        final CoordinatorLayout coordinatorLayout, final View child,
                        final View directTargetChild, final View target,
                        final int nestedScrollAxes, final int type) {
                    return (nestedScrollAxes & ViewCompat.SCROLL_AXIS_VERTICAL) != 0;
                }

                @Override
                public void onNestedPreScroll(
                        final CoordinatorLayout coordinatorLayout, final View child, final View target,
                        final int dx, final int dy, final int[] consumed, final int type) {
                    final int oldTranslation = (int) viewQueryHistoryList.getTranslationY();
                    int translation = oldTranslation - dy;
                    final int listHeight = viewQueryHistoryList.getHeight() - viewQueryHistoryList.getPaddingBottom() - viewQueryHistoryList.getPaddingTop();
                    final int quickReturnViewHeight = quickReturnView.getHeight();
                    final int childCount = viewQueryHistoryList.getChildCount();
                    final int childrenHeight = childCount == 0 ? 0 : viewQueryHistoryList.getChildAt(childCount - 1).getBottom();
                    final int emptySpace = listHeight - childrenHeight;
                    if (translation < 0)
                        translation = 0;
                    else if (translation > quickReturnViewHeight)
                        translation = quickReturnViewHeight;
                    else if (emptySpace > 0 && translation < emptySpace) {
                        if (emptySpace < quickReturnViewHeight)
                            translation = emptySpace;
                        else
                            translation = quickReturnViewHeight;
                    }

                    viewQueryHistoryList.setTranslationY(translation);
                    quickReturnView.setTranslationY(translation - quickReturnViewHeight);
                    consumed[1] = oldTranslation - translation;
                }

                @Override
                public void onNestedScroll(
                        final CoordinatorLayout coordinatorLayout,
                        final View child, final View target,
                        final int dxConsumed, final int dyConsumed,
                        final int dxUnconsumed, final int dyUnconsumed,
                        final int type, final int[] consumed) {
                    consumed[1] = 0;
                }
            });
            viewQueryHistoryList.setLayoutParams(coordinatorLayoutParams);
            ViewCompat.setOnApplyWindowInsetsListener(viewQueryHistoryList, (v, windowInsets) -> {
                final Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(),
                        insets.bottom);
                return windowInsets;
            });

            viewQueryHistoryEmpty = findViewById(R.id.directions_query_history_empty);

            viewQueryMissingCapability = findViewById(R.id.directions_network_missing_capability);

            quickReturnView = findViewById(R.id.directions_quick_return);
            quickReturnView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                final int oldHeight = oldBottom - oldTop;
                final int height = bottom - top;
                if (height == oldHeight)
                    return;

                quickReturnView.setTranslationY(0);
                viewQueryHistoryList.setTranslationY(height);

                viewQueryHistoryEmpty.setPadding(viewQueryHistoryEmpty.getPaddingLeft(), height,
                        viewQueryHistoryEmpty.getPaddingRight(), viewQueryHistoryEmpty.getPaddingBottom());
                viewQueryMissingCapability.setPadding(viewQueryMissingCapability.getPaddingLeft(), height,
                        viewQueryMissingCapability.getPaddingRight(), viewQueryMissingCapability.getPaddingBottom());
            });

            locationSelector = findViewById(R.id.directions_location_selector);
            locationSelector.setLocationSelectionListener(this);
            locationSelector.setup(this, preferences);
            locationSelector.setNetwork(network, getStoredTripsUsage());

            findViewById(R.id.directions_options_settings).setOnClickListener(v -> {
                PreferenceActivity.start(this, DirectionsParamsFragment.class);
            });

            getMapView().setDirectionsOverlay(viewFromLocation, viewToLocation);
        }

        boolean autoProvidedFrom = false;
        boolean autoProvidedTo = false;
        boolean autoGo = false;

        final ComponentName intentComponentName = intent.getComponent();
        final String intentClassName = intentComponentName.getClassName();
        final boolean isSharingTo = intentClassName.endsWith(".TO");
        final boolean isSharingFrom = intentClassName.endsWith(".FROM");
        final boolean isSharingLocation = isSharingTo || isSharingFrom;
        final boolean isSharingTrip = intentClassName.endsWith(".TRIP");
        Command command = null;
        if (isSharingTrip) {
            final String messageText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (isNewIntent)
                loadSharedMessageTrip(messageText);
            else
                loadSharedTripMessageText = messageText;
        } else if (isSharingLocation) {
            final String intentAction = intent.getAction();
            final Uri intentUri = intent.getData();
            final String intentExtraText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (Intent.ACTION_SEND.equals(intentAction) && intentExtraText != null
                    && intentExtraText.startsWith(ExternalMapsUtils.GMAPS_SHORT_LOCATION_URL_PREFIX)) {
                // location shared from Google Maps app
                if (isSharingTo && viewFromLocation.getLocation() == null) {
                    viewFromLocation.setToCurrentLocation();
                }
                backgroundHandler.post(() -> {
                    final Location location = ExternalMapsUtils.resolveLocationUrl(intentExtraText);
                    runOnUiThread(() -> {
                        if (location == null) {
                            new Toast(this).longToast(R.string.toast_cannot_handle_sharing_information);
                        } else if (isSharingTo) {
                            viewToLocation.setLocation(location);
                        } else {
                            viewFromLocation.setLocation(location);
                        }
                    });
                });
            } else if (intentUri != null) {
                log.info("Got intent: {}, data/uri={}", intent, intentUri);

                final Location[] locations = LocationUriParser.parseLocations(intentUri.toString());
                boolean isBad = false;
                if (locations == null) {
                    isBad = true;
                } else if (locations.length == 1) {
                    final Location location = locations[0];
                    if (location == null) {
                        isBad = true;
                    } else if (isSharingTo) {
                        viewToLocation.setLocation(location);
                        if (viewFromLocation.getLocation() == null)
                            viewFromLocation.setToCurrentLocation();
                    } else {
                        viewFromLocation.setLocation(location);
                    }
                } else {
                    if (locations[0] != null)
                        viewFromLocation.setLocation(locations[0]);
                    if (locations[1] != null)
                        viewToLocation.setLocation(locations[1]);
                    if (locations.length >= 3 && locations[2] != null)
                        viewViaLocation.setLocation(locations[2]);
                }
                if (isBad)
                    new Toast(this).longToast(R.string.toast_cannot_handle_sharing_information);
            }
        } else {
            if (intent.hasExtra(INTENT_EXTRA_FROM_LOCATION)) {
                final Location location = (Location) intent.getSerializableExtra(INTENT_EXTRA_FROM_LOCATION);
                if (isEmptyLocation(location)) {
                    viewFromLocation.reset();
                } else {
                    viewFromLocation.setLocation(location);
                    autoProvidedFrom = true;
                }
            }

            if (intent.hasExtra(INTENT_EXTRA_TO_LOCATION)) {
                final Location location = (Location) intent.getSerializableExtra(INTENT_EXTRA_TO_LOCATION);
                if (isEmptyLocation(location)) {
                    viewToLocation.reset();
                } else {
                    viewToLocation.setLocation(location);
                    autoProvidedTo = true;
                }
            }

            if (intent.hasExtra(INTENT_EXTRA_VIA_LOCATION)) {
                final Location location = (Location) intent.getSerializableExtra(INTENT_EXTRA_VIA_LOCATION);
                if (isEmptyLocation(location)) {
                    viewViaLocation.reset();
                } else {
                    viewViaLocation.setLocation(location);
                }
            }

            if (intent.hasExtra(INTENT_EXTRA_TIME_SPEC)) {
                timeSpec = (TimeSpec) intent.getSerializableExtra(INTENT_EXTRA_TIME_SPEC);
                timeIsToday = false;
            }

            autoGo = intent.getBooleanExtra(INTENT_EXTRA_AUTOGO, false);
            command = (Command) intent.getSerializableExtra(INTENT_EXTRA_COMMAND);
        }

        initProductToggles();
        expandOptionsAndViaIfRequired();

        if (command != null) {
            final AutoCompleteLocationsHandler autoCompleteLocationsHandler =
                    new AutoCompleteLocationsHandler(this,
                            network, getStoredTripsUsage(),
                            backgroundHandler, getProductToggles());
            autoCompleteLocationsHandler.addJob(command.fromText, viewFromLocation);
            autoCompleteLocationsHandler.addJob(command.toText, viewToLocation);
            autoCompleteLocationsHandler.addJob(command.viaText, viewViaLocation);
            timeSpec = command.time;
            timeIsToday = true;
            autoCompleteLocationsHandler.start(result -> {
                if (result.success)
                    handleAutoGo();
            });
        }

        connectivityReceiver = new ConnectivityBroadcastReceiver(connectivityManager) {
            @Override
            protected void onConnected() {
                connectivityWarningView.setVisibility(View.GONE);
            }

            @Override
            protected void onDisconnected() {
                connectivityWarningView.setVisibility(View.VISIBLE);
            }
        };
        registerReceiver(connectivityReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));

        // initial focus
        if (!viewToLocation.isInTouchMode()) {
            requestFocusFirst();
        }

        if (autoGo && autoProvidedFrom && autoProvidedTo) {
            if (renderConfig.isAlternativeConnectionSearch) {
                final PendingIntent returnToIntent = getFinishingPendingIntentFromIntent(getIntent());
                if (returnToIntent != null)
                    autoFinishOnRestart = true;
            }
            handleGo(false);
        }
    }

    private boolean preferBicycleCarriageOff() {
        return prefs.getBoolean(Constants.PREFS_KEY_BICYCLE_TRAVEL_WITHOUT_BIKE_CARRIAGE, false);
    }

    private void startTripDetailsActivityForTripAndFinishThis(final Trip trip) {
        if (trip != null) {
            TripDetailsActivity.start(DirectionsActivity.this,
                    network, trip,
                    getReturnHereIntent(),
                    Intent.FLAG_ACTIVITY_CLEAR_TASK);
            finish();
        }
    }

    private void loadSharedMessageTrip(final String messageText) {
        backgroundHandler.post(() -> {
            final NetworkProvider provider = NetworkProviderFactory.provider(network);
            final TripShare tripShare;
            try {
                tripShare = provider.getTripShareFromSharedTextMessage(messageText);
                if (tripShare == null) {
                    runOnUiThread(() -> new Toast(this).longToast(R.string.toast_cannot_handle_sharing_information));
                    return;
                }
            } catch (final IOException ioe) {
                log.error("error when processing shared trip: {}", messageText, ioe);
                runOnUiThread(() -> new Toast(this).longToast(R.string.toast_cannot_handle_sharing_information));
                return;
            }
            loadTripByTripShare(tripShare, this::startTripDetailsActivityForTripAndFinishThis);
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        updateRefTime(true);
        if (linkArgs != null && network != null) {
            try {
                final String action = linkArgs[0];
                final NetworkProvider provider = NetworkProviderFactory.provider(network);
                if (LINK_IDENTIFIER_TRIP.equals(action) && linkArgs.length == 2) {
                    if (provider.hasCapabilities(Capability.TRIP_RELOAD)) {
                        final byte[] bytes = Objects.uncompressFromString(linkArgs[1]);
                        final MessageUnpacker unpacker = MessagePack.newDefaultUnpacker(bytes);
                        final TripRef tripRef = provider.unpackTripRefFromMessage(unpacker);
                        unpacker.close();
                        loadTripByTripRef(tripRef, true, this::startTripDetailsActivityForTripAndFinishThis);
                    }
                } else if (LINK_IDENTIFIER_SHARE_TRIP.equals(action) && linkArgs.length == 2) {
                    if (provider.hasCapabilities(Capability.TRIP_SHARING)) {
                        final byte[] bytes = Objects.uncompressFromString(linkArgs[1]);
                        final MessageUnpacker unpacker = MessagePack.newDefaultUnpacker(bytes);
                        final TripShare tripShare = provider.unpackTripShareFromMessage(unpacker);
                        unpacker.close();
                        loadTripByTripShare(tripShare, this::startTripDetailsActivityForTripAndFinishThis);
                    }
                }
            } catch (final Exception e) {
                log.error("cannot execute link command {}", linkArgs, e);
                DialogBuilder.warn(this, R.string.directions_alert_bad_link_title)
                        .setMessage(R.string.directions_alert_bad_link_message)
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
        } else if (loadSharedTripMessageText != null && network != null) {
            final String messageText = loadSharedTripMessageText;
            loadSharedTripMessageText = null;
            loadSharedMessageTrip(messageText);
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();

        if (autoFinishOnRestart)
            finish();
    }

    private long refTime;

    private void updateRefTime(final boolean force) {
        final long now = System.currentTimeMillis();
        if (force || now - refTime > 90000) {
            refTime = now;
            queryHistoryListAdapter.setRefTime(refTime);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateRefTime(false);

        initProductToggles();

        // can do directions?
        final NetworkProvider networkProvider = network != null ? NetworkProviderFactory.provider(network) : null;
        final boolean hasDirectionsCap = networkProvider != null && networkProvider.hasCapabilities(Capability.TRIPS);
        viewFromLocation.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        viewViaLocation.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        viewToLocation.setImeOptions(hasDirectionsCap ? EditorInfo.IME_ACTION_GO : EditorInfo.IME_ACTION_NONE);
        viewGo.setEnabled(hasDirectionsCap);
        ViewUtils.setVisibility(viewGoBike, isBicycleTravel());
        viewBike.setText(isBicycleTravel() && !preferBicycleCarriageOff() ? R.string.directions_option_without_bike : R.string.directions_option_with_bike);

        viewQueryHistoryList.setVisibility(hasDirectionsCap ? View.VISIBLE : View.GONE);
        viewQueryHistoryEmpty.setVisibility(
                hasDirectionsCap && queryHistoryListAdapter.getItemCount() == 0 ? View.VISIBLE : View.INVISIBLE);
        viewQueryMissingCapability.setVisibility(hasDirectionsCap ? View.GONE : View.VISIBLE);

        // regular refresh
        tickReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(final Context context, final Intent intent) {
                updateGUI();
            }
        };
        registerReceiver(tickReceiver, new IntentFilter(Intent.ACTION_TIME_TICK));

        expandOptionsAndViaIfRequired();
        setActionBarSecondaryTitleFromNetwork();
        updateFragments();
        updateGUI();
        updateMap();
    }

    @Override
    protected void onChangeNetwork(final NetworkId network) {
        setupLocationViews();

        viewFromLocation.convertToGeoLocation(true, true);
        viewViaLocation.convertToGeoLocation(true, true);
        viewToLocation.convertToGeoLocation(true, true);

        //??? viewBike.setChecked(false);

        initProductToggles();
        expandOptionsAndViaIfRequired();
        newQueryHistoryListAdapter();
        locationSelector.setNetwork(network, getStoredTripsUsage());
        updateGUI();
        setActionBarSecondaryTitleFromNetwork();
    }

    protected String get_PREFS_KEY_STORED_TRIPS_RETENTION_HOURS() {
        return Constants.PREFS_KEY_STORED_TRIPS_RETENTION_HOURS;
    }

    protected long getUpcomingStoredTripsTimeLimitMs() {
        return 12 * 3600000; // show trips of next 12 hours as upcoming
    }

    private void newQueryHistoryListAdapter() {
        if (queryHistoryListAdapter != null)
            queryHistoryListAdapter.close();

        final int maxHistoryEntries = preferences.getIntegerRI(
                Constants.PREFS_KEY_MAX_HISTORY_ENTRIES,
                R.integer.default_max_history_entries,
                R.integer.default_max_history_entries);

        final long deleteTripsAfterMillis = preferences.getMillisR(
                get_PREFS_KEY_STORED_TRIPS_RETENTION_HOURS(),
                Constants.HOUR_IN_MILLIS,
                R.string.default_stored_trips_retention_hours,
                -1L);

        queryHistoryListAdapter = new QueryHistoryAdapter(this,
                network, getStoredTripsUsage(), getStoredTripsCanBeMarkedAsDone(),
                this, getHistoryEntryLayoutId(),
                this, deleteTripsAfterMillis, maxHistoryEntries,
                getUpcomingStoredTripsTimeLimitMs());

        updateRefTime(true);
        viewQueryHistoryList.setAdapter(queryHistoryListAdapter);
    }

    final LocationView.Listener locationListener = new LocationView.Listener() {
        @Override
        public NetworkId getNetwork() {
            return network;
        }

        @Override
        public String getUsage() {
            return getStoredTripsUsage();
        }

        @Override
        public Set<Product> getPreferredProducts() {
            return getProductToggles();
        }

        @Override
        public Handler getHandler() {
            return backgroundHandler;
        }

        @Override
        public void changed(final LocationView view) {
            updateMap();
            queryHistoryListAdapter.clearSelectedEntry();
            requestFocusFirst();
            expandViaIfRequired();
        }

        @Override
        public OeffiMapView.MapPointSelectionProvider getMapPointSelectionProvider() {
            return DirectionsActivity.this;
        }
    };

    private void setupLocationViews() {
        viewFromLocation.setListener(locationListener);
        viewViaLocation.setListener(locationListener);
        viewToLocation.setListener(locationListener);

        resetLocationViewsBehaviour();
    }

    private void resetLocationViewsBehaviour() {
        viewFromLocation.resetBehaviour();
        viewViaLocation.resetBehaviour();
        viewToLocation.resetBehaviour();
    }

    private void initProductToggles() {
        initProductToggles(loadProductFilter());
    }

    private void initProductToggles(final Collection<Product> setProducts) {
        for (final ToggleImageButton view : viewProductToggles) {
            final Product product = Product.fromCode(((String) view.getTag()).charAt(0));
            final boolean checked = setProducts.contains(product);
            setProductToggle(view, checked);
        }
    }

    private void setProductToggle(final ToggleImageButton view, final boolean checked) {
        final Product product = Product.fromCode(((String) view.getTag()).charAt(0));
        final boolean customDefaultChecked = getCustomDefaultProducts().contains(product);
        final boolean networkDefaultChecked = getNetworkDefaultProducts().contains(product);
        view.setChecked(checked);
        if (checked != customDefaultChecked) {
            view.setBackgroundResource(R.drawable.product_toggle_non_default_background);
        } else if (checked != networkDefaultChecked) {
            view.setBackgroundResource(R.drawable.product_toggle_non_network_default_background);
        } else {
            view.setBackground(null);
        }
    }

    private Set<Product> getProductToggles() {
        final Set<Product> products = new HashSet<>();
        for (final ToggleImageButton view : viewProductToggles) {
            if (view.isChecked())
                products.add(Product.fromCode(((String) view.getTag()).charAt(0)));
        }
        return products;
    }

    @Override
    protected void onPause() {
        saveProductFilter(getProductToggles());

        if (tickReceiver != null) {
            unregisterReceiver(tickReceiver);
            tickReceiver = null;
        }

        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);

        outState.putSerializable("time", timeSpec);
    }

    private void restoreInstanceState(final Bundle savedInstanceState) {
        timeSpec = (TimeSpec) savedInstanceState.getSerializable("time");
        timeIsToday = false;
    }

    @Override
    protected void onDestroy() {
        backgroundThread.getLooper().quit();

        queryHistoryListAdapter.close();
        unregisterReceiver(connectivityReceiver);

        super.onDestroy();
    }

    @Override
    public void onBackPressedEvent() {
        if (isNavigationOpen())
            closeNavigation();
        else
            super.onBackPressedEvent();
    }

    private void requestFocusFirst() {
        if (!saneLocation(viewFromLocation.getLocation(), true))
            viewFromLocation.requestFocus();
        else if (ViewUtils.isVisible(viewViaLocation) && !saneLocation(viewViaLocation.getLocation(), true))
            viewViaLocation.requestFocus();
        else if (!saneLocation(viewToLocation.getLocation(), true))
            viewToLocation.requestFocus();
        else
            viewGo.requestFocus();
    }

    protected void updateFragments() {
        updateFragments(R.id.directions_content_layout);
    }

    private void updateGUI() {
        viewFromLocation.setHint(R.string.directions_from);
        viewViaLocation.setHint(R.string.directions_via);
        viewToLocation.setHint(R.string.directions_to);

        viewTimeDepArr
                .setText(timeSpec.depArr == DepArr.DEPART ? R.string.directions_time_dep : R.string.directions_time_arr);

        if (timeSpec == null) {
            viewTime1.setVisibility(View.GONE);
            viewTime2.setVisibility(View.GONE);
        } else if (timeSpec instanceof TimeSpec.Absolute) {
            final long now = System.currentTimeMillis();
            final PTDate ptDatetime = PTDate.withUnknownLocationSpecificOffset(((TimeSpec.Absolute) timeSpec).timeMs);
            viewTime1.setVisibility(View.VISIBLE);
            viewTime1.setOnClickListener(v -> dateClicked());
            viewTime1.setText(Formats.formatDate(timeZoneSelector, now, ptDatetime));
            viewTime2.setVisibility(View.VISIBLE);
            viewTime2.setOnClickListener(v -> timeClicked());
            viewTime2.setText(Formats.formatTime(timeZoneSelector, ptDatetime));
        } else if (timeSpec instanceof TimeSpec.Relative) {
            final long diff = ((TimeSpec.Relative) timeSpec).diffMs;
            viewTime1.setVisibility(View.VISIBLE);
            viewTime1.setText(Formats.formatTimeDiff(this, diff));
            viewTime1.setOnClickListener(v -> {
                if (timeSpec instanceof TimeSpec.Relative) {
                    // set to depart at ...
                    timeSpec = new TimeSpec.Absolute(DepArr.DEPART, timeSpec.timeInMillis());
                    timeIsToday = true;
                    //  ... and ask for time
                    timeClicked();
                } else {
                    // revert to depart now
                    timeSpec = new TimeSpec.Relative(DepArr.DEPART, 0);
                }
                updateGUI();
            });
            viewTime2.setVisibility(View.GONE);
        }
        viewTime1.setOnLongClickListener(v -> {
            // handleDiffClick();
            if (timeSpec instanceof TimeSpec.Relative) {
                // set to depart at ...
                timeSpec = new TimeSpec.Absolute(DepArr.DEPART, timeSpec.timeInMillis());
                timeIsToday = true;
                //  ... and ask for date + time
                dateClicked();
            } else {
                // revert to depart now
                timeSpec = new TimeSpec.Relative(DepArr.DEPART, 0);
            }
            updateGUI();
            return true;
        });
    }

    private void dateClicked() {
        final Calendar calendar = getTimePickerCalendar();
        final int year = calendar.get(Calendar.YEAR);
        final int month = calendar.get(Calendar.MONTH);
        final int day = calendar.get(Calendar.DAY_OF_MONTH);

        new DatePickerDialog(DirectionsActivity.this, 0, (view, year1, month1, day1) -> {
            calendar.set(Calendar.YEAR, year1);
            calendar.set(Calendar.MONTH, month1);
            calendar.set(Calendar.DAY_OF_MONTH, day1);
            timeSpec = new TimeSpec.Absolute(timeSpec.depArr, calendar.getTimeInMillis());
            timeIsToday = false;
            updateGUI();
            timeClicked();
        }, year, month, day) {
            @Override
            public void onDateChanged(@NonNull final DatePicker view, final int year, final int month, final int dayOfMonth) {
                super.onDateChanged(view, year, month, dayOfMonth);
                onClick(this, BUTTON_POSITIVE);
                dismiss();
            }
        }.show();
    };

    private void timeClicked() {
        final Calendar calendar = getTimePickerCalendar();
        final int hour = calendar.get(Calendar.HOUR_OF_DAY);
        final int minute = calendar.get(Calendar.MINUTE);

        new TimePickerDialog(DirectionsActivity.this, 0, (view, hour1, minute1) -> {
            calendar.set(Calendar.HOUR_OF_DAY, hour1);
            calendar.set(Calendar.MINUTE, minute1);
            long timeInMillis = calendar.getTimeInMillis();
            if (timeIsToday && timeInMillis - System.currentTimeMillis() < -3601000l) {
                // time for today would be more than 1 hour in the past
                // so it seems the user wants tomorrow, add 24h
                timeInMillis += 24 * 3600000l;
            }
            timeSpec = new TimeSpec.Absolute(timeSpec.depArr, timeInMillis);
            updateGUI();
        }, hour, minute, DateFormat.is24HourFormat(DirectionsActivity.this)) {
            private boolean fingerIsDown;
            private boolean isMinuteChanged;

            private void fireOk() {
                onClick(this, BUTTON_POSITIVE);
                dismiss();
            }

            @Override
            public void onTimeChanged(final TimePicker view, final int newHourOfDay, final int newMinute) {
                super.onTimeChanged(view, newHourOfDay, newMinute);
                if (newMinute != minute) {
                    isMinuteChanged = true;
                    if (!fingerIsDown)
                        fireOk();
                }
            }

            @Override
            public void setView(final View timePickerView) {
                // need to wrap the time picker into another frame view
                // to be able to intercept the touch events
                // which is only possible by overloading onInterceptTouchEvent()
                // which requires a new class!
                super.setView(new FrameLayout(timePickerView.getContext()) {
                    {
                        addView(timePickerView);
                    }

                    @Override
                    public boolean onInterceptTouchEvent(final MotionEvent ev) {
                        final int action = ev.getAction();
                        switch (action) {
                            case MotionEvent.ACTION_DOWN:
                                fingerIsDown = true;
                                break;
                            case MotionEvent.ACTION_UP:
                                fingerIsDown = false;
                                if (isMinuteChanged)
                                    fireOk();
                                break;
                        }
                        return super.onInterceptTouchEvent(ev);
                    }
                });
            }
        }.show();
    };

    private Calendar getTimePickerCalendar() {
        final Calendar calendar = new GregorianCalendar(timeZoneSelector.getInputTimeZone());
        calendar.setTimeInMillis(((TimeSpec.Absolute) timeSpec).timeMs);
        return calendar;
    }

    private void handleDiffClick() {
        final int[] relativeTimeValues = getResources().getIntArray(R.array.directions_set_time_relative);
        final String[] relativeTimeStrings = new String[relativeTimeValues.length + 1];
        relativeTimeStrings[relativeTimeValues.length] = getString(R.string.directions_set_time_relative_fixed);
        for (int i = 0; i < relativeTimeValues.length; i++) {
            relativeTimeStrings[i] = Formats.formatTimeDiff(this, relativeTimeValues[i] * Constants.MINUTE_IN_MILLIS);
        }
        DialogBuilder.get(this)
            .setTitle(R.string.directions_set_time_relative_prompt)
            .setItems(relativeTimeStrings, (dialog, which) -> {
                if (which < relativeTimeValues.length) {
                    final int mins = relativeTimeValues[which];
                    timeSpec = new TimeSpec.Relative(mins * Constants.MINUTE_IN_MILLIS);
                } else {
                    // set to depart at ...
                    timeSpec = new TimeSpec.Absolute(DepArr.DEPART, timeSpec.timeInMillis());
                    timeIsToday = true;
                    //  ... and ask for time
                    timeClicked();
                }
                updateGUI();
            })
            .show();
    }

    @Override
    public boolean isFirstLocationClickedDestination() {
        return viewFromLocation.getLocation() != null;
    }

    @Override
    public void onLocationSequenceSelected(
            final List<Location> locations,
            final boolean isLongHold,
            final boolean isTwoFingersTap,
            final View lastView) {
        final boolean doGo;
        final int numLocations = locations.size();
        View nextFocus = null;
        if (numLocations == 0) {
            doGo = false;
        } else if (numLocations == 1) {
            // single location clicked
            final Location location = locations.get(0);
            if (isTwoFingersTap) {
                if (viewFromLocation.getLocation() != null) {
                    viewViaLocation.setLocation(location);
                    expandViaIfRequired();
                } else {
                    viewFromLocation.setLocation(location);
                }
                doGo = false;
            } else if (viewFromLocation.hasFocus()) {
                viewFromLocation.setLocation(location);
                if (ViewUtils.isVisible(viewViaLocation))
                    nextFocus = viewViaLocation;
                else
                    nextFocus = viewToLocation;
                doGo = false;
            } else if (viewViaLocation.hasFocus()) {
                viewViaLocation.setLocation(location);
                nextFocus = viewToLocation;
                doGo = false;
            } else if (viewToLocation.hasFocus()) {
                viewToLocation.setLocation(location);
                doGo = isHandleAutoGoEnabled();
            } else if (isLongHold) {
                if (viewViaLocation.getVisibility() == View.VISIBLE
                        && viewViaLocation.getLocation() == null
                        && viewFromLocation.getLocation() != null) {
                    viewViaLocation.setLocation(location);
                    expandViaIfRequired();
                } else {
                    viewFromLocation.setLocation(location);
                }
                doGo = false;
            } else {
                if (viewFromLocation.getLocation() == null) {
                    viewFromLocation.setLocation(location);
                    doGo = false;
                } else {
                    viewToLocation.setLocation(location);
                    doGo = isHandleAutoGoEnabled();
                }
            }
        } else if (numLocations == 2) {
            // 2 locations, from-to
            viewFromLocation.setLocation(locations.get(0));
            viewViaLocation.setLocation(null);
            viewViaLocation.setVisibility(View.GONE);
            viewToLocation.setLocation(locations.get(1));
            doGo = !isLongHold;
        } else {
            // >= 3, from-via-to
            viewFromLocation.setLocation(locations.get(0));
            viewViaLocation.setLocation(locations.get(1));
            viewViaLocation.setVisibility(View.VISIBLE);
            viewToLocation.setLocation(locations.get(numLocations - 1));
            doGo = !isLongHold;
        }

        if (nextFocus != null)
            nextFocus.requestFocus();

        if (doGo)
            handleGo(false);
        else
            locationSelector.clearSelection();
    }

    @Override
    public void onSingleLocationContextOperation(
            final Location location,
            final boolean isLongHold,
            final View selectedView) {
        final PopupMenu contextMenu = new PopupMenu(this, R.menu.directions_location_selector_context, selectedView);
        contextMenu.setGravity(Gravity.RIGHT);
        if (locationSelector.isPinned(location)) {
            contextMenu.findItem(R.id.directions_location_selector_context_pin).setVisible(false);
        } else {
            contextMenu.findItem(R.id.directions_location_selector_context_unpin).setVisible(false);
            contextMenu.findItem(R.id.directions_location_selector_context_pin_up).setVisible(false);
        }
        final MenuItem mapMenuItem = contextMenu.findItem(R.id.directions_location_selector_context_map);
        if (location.hasCoord())
            MapPopupMenu.setupSubMenu(this, mapMenuItem, network, location);
        else
            mapMenuItem.setVisible(false);
        contextMenu.setOnDismissListener((popupMenu) -> {
            locationSelector.clearSelection();
        });
        contextMenu.setOnMenuItemClickListener((menuItem) -> {
            locationSelector.clearSelection();
            final int itemId = menuItem.getItemId();
            if (itemId == R.id.directions_location_selector_context_delete) {
                locationSelector.removeLocation(location);
                locationSelector.persist();
                return true;
            }
            if (itemId == R.id.station_map_context_maps_internal && location != null) {
                setMapVisible(true);
                getMapView().zoomToStations(List.of(location), 0);
                return true;
            }
            if (itemId == R.id.directions_location_selector_context_pin) {
                locationSelector.setPinned(location, true);
                return true;
            }
            if (itemId == R.id.directions_location_selector_context_pin_up) {
                // pin again
                locationSelector.setPinned(location, true);
                return true;
            }
            if (itemId == R.id.directions_location_selector_context_unpin) {
                locationSelector.setPinned(location, false);
                return true;
            }
            if (itemId == R.id.directions_location_selector_context_set_from) {
                viewFromLocation.setLocation(location);
                return true;
            }
            if (itemId == R.id.directions_location_selector_context_set_to) {
                viewToLocation.setLocation(location);
                return true;
            }
            if (itemId == R.id.directions_location_selector_context_set_via) {
                viewViaLocation.setLocation(location);
                expandViaIfRequired();
                return true;
            }

            final Date departureDate =
                    (timeSpec == null || (timeSpec instanceof TimeSpec.Relative && ((TimeSpec.Relative) timeSpec).diffMs == 0))
                            ? null
                            : new Date(timeSpec.timeInMillis());

            if (itemId == R.id.directions_location_selector_context_show_departures) {
                DeparturesActivity.start(this, network, location, departureDate);
            } else if (itemId == R.id.directions_location_selector_context_nearby_departures) {
                StationsActivity.start(this, network, location, departureDate, getReturnHereIntent());
            }
            return true;
        });
        contextMenu.show();
    }

    private void updateMap() {
        final OeffiMapView mapView = getMapView();
        mapView.removeAllContent();
        mapView.setFromViaToAware(new FromViaToAware() {
            public Point getFrom() {
                final Location from = viewFromLocation.getLocation();
                if (from == null || !from.hasCoord())
                    return null;
                return from.coord;
            }

            public Point getVia() {
                final Location via = viewViaLocation.getLocation();
                if (via == null || !via.hasCoord() || viewViaLocation.getVisibility() != View.VISIBLE)
                    return null;
                return via.coord;
            }

            public Point getTo() {
                final Location to = viewToLocation.getLocation();
                if (to == null || !to.hasCoord())
                    return null;
                return to.coord;
            }
        });
        mapView.zoomToAll();
    }

    private void expandOptionsAndViaIfRequired() {
        expandOptionsIfRequired();
        expandViaIfRequired(false);
    }

    private void expandOptionsIfRequired() {
        final boolean haveSpecialValues =
                !productsAreDefault(getProductToggles())
                        || viewBike.isChecked()
                        || (!isForceDirectOption() && viewDirectOption.isChecked());
        buttonOptions.setSelected(haveSpecialValues); // makes it yellow
        expandOptions(haveSpecialValues || buttonOptions.isChecked());
    }

    private void expandViaIfRequired() {
        expandViaIfRequired(true);
    }

    private void expandViaIfRequired(final boolean keepOpenIfVisible) {
        final boolean haveVia = viewViaLocation.getText() != null;
        buttonVia.setSelected(haveVia); // makes it yellow
        expandVia(haveVia || (keepOpenIfVisible && ViewUtils.isVisible(viewViaLocation)));
    }

    private void expandVia(final boolean expanded) {
        if (expanded) {
            initLayoutTransitions(true);

            final NetworkProvider networkProvider = network != null ? NetworkProviderFactory.provider(network) : null;

            ViewUtils.setVisibility(viewViaLocation, networkProvider != null && networkProvider.hasCapabilities(NetworkProvider.Capability.TRIPS_VIA));
        } else {
            initLayoutTransitions(false);
            viewViaLocation.setVisibility(View.GONE);
        }
    }

    private void expandOptions(final boolean expanded) {
        buttonOptions.setChecked(expanded);
        if (expanded) {
            initLayoutTransitions(true);

            final NetworkProvider networkProvider = network != null ? NetworkProviderFactory.provider(network) : null;

            ViewUtils.setVisibility(viewDirectOption, networkProvider != null && networkProvider.hasCapabilities(Capability.DIRECT_OPTION));
            ViewUtils.setVisibility(viewBike, networkProvider != null && networkProvider.hasCapabilities(Capability.BIKE_OPTION));
        } else {
            initLayoutTransitions(false);
        }
        ViewUtils.setVisibility(findViewById(R.id.directions_options_container), expanded);
    }

    private void initLayoutTransitions() {
        final LayoutTransition lt1 = new LayoutTransition();
        lt1.enableTransitionType(LayoutTransition.CHANGING);
        ((ViewGroup) findViewById(R.id.directions_coordinator)).setLayoutTransition(lt1);

        final LayoutTransition lt2 = new LayoutTransition();
        lt2.enableTransitionType(LayoutTransition.CHANGING);
        ((ViewGroup) findViewById(R.id.directions_content_layout)).setLayoutTransition(lt2);

        final LayoutTransition lt3 = new LayoutTransition();
        lt3.enableTransitionType(LayoutTransition.CHANGING);
        ((ViewGroup) findViewById(R.id.directions_form)).setLayoutTransition(lt3);

        final LayoutTransition lt4 = new LayoutTransition();
        lt4.enableTransitionType(LayoutTransition.CHANGING);
        ((ViewGroup) findViewById(R.id.directions_form_location_group)).setLayoutTransition(lt4);
    }

    private void initLayoutTransitions(final boolean expand) {
        ((ViewGroup) findViewById(R.id.directions_coordinator)).getLayoutTransition()
                .setStartDelay(LayoutTransition.CHANGING, expand ? 0 : 300);
        ((ViewGroup) findViewById(R.id.directions_content_layout)).getLayoutTransition()
                .setStartDelay(LayoutTransition.CHANGING, expand ? 0 : 300);
    }

    public void onEntryClick(final int adapterPosition, final Location from, final Location to, final Location via) {
        handleReuseQuery(from, to, via);
        queryHistoryListAdapter.setSelectedEntry(queryHistoryListAdapter.getItemId(adapterPosition));
    }

    @Override
    public void onSavedTripClick(
            final int adapterPosition,
            final Location from, final Location to, final Location via,
            final PTDate tripDepartureTime, final PTDate tripArrivalTime,
            final byte[] serializedTrip, final String tripId,
            final byte[] serializedReloadRequest,
            final boolean tryReload) {
        handleShowSavedTrip(from, to, via, tripDepartureTime, tripArrivalTime, serializedTrip, tripId, serializedReloadRequest, tryReload);
    }

    @Override
    public void onSavedTripStartNavigation(
            final int adapterPosition,
            final Trip trip,
            final QueryTripRunnable.TripRequestData queryTripsRequestData) {
        final TripDetailsActivity.RenderConfig renderConfig = new TripDetailsActivity.RenderConfig();
        renderConfig.queryTripsRequestData = queryTripsRequestData;
        TripNavigatorActivity.startNavigation(this, network, trip, renderConfig, false);
    }

    @Override
    public void onSearchAgainClick(
            final int adapterPosition,
            final PTDate tripDepartureTime, final PTDate tripArrivalTime,
            final QueryTripRunnable.TripRequestData reloadRequest) {
        viewFromLocation.setLocation(reloadRequest.from);
        viewToLocation.setLocation(reloadRequest.to);
        viewViaLocation.setLocation(reloadRequest.via);
        if (reloadRequest.dep)
            timeSpec = new TimeSpec.Absolute(DepArr.DEPART, tripDepartureTime.getTime());
        else
            timeSpec = new TimeSpec.Absolute(DepArr.ARRIVE, tripArrivalTime.getTime());
        final TripOptions tripOptions = reloadRequest.options;
        if (tripOptions != null)
            initProductToggles(tripOptions.products);
        updateGUI();
        handleGo(false);
    }

    @Override
    public boolean isTripUnderNavigation(final Context context, final String tripId) {
        return NavigationNotification.isTripUnderNavigation(context, tripId);
    }

    @Override
    public boolean onQueryHistoryContextMenuItemClick(
            final int adapterPosition,
            final Location from, final Location to, final Location via,
            @Nullable final byte[] serializedSavedTrip, final int menuItemId,
            @Nullable final Location menuItemLocation) {
        if (menuItemId == R.id.directions_query_history_context_show_trip) {
            handleShowSavedTrip(from, to, via, null, null, serializedSavedTrip, null, null, true);
            return true;
        } else if (menuItemId == R.id.directions_query_history_context_show_trip_original) {
            handleShowSavedTrip(from, to, via, null, null, serializedSavedTrip, null, null, false);
            return true;
        } else if (menuItemId == R.id.directions_query_history_context_remove_trip) {
            queryHistoryListAdapter.setSavedTrip(adapterPosition, 0, 0, null);
            return true;
        } else if (menuItemId == R.id.directions_query_history_context_remove_entry) {
            queryHistoryListAdapter.removeHistoryEntry(adapterPosition);
            ViewUtils.setVisibility(viewQueryHistoryEmpty, queryHistoryListAdapter.getItemCount() == 0);
            return true;
        } else if (menuItemId == R.id.directions_query_history_context_add_favorite) {
            queryHistoryListAdapter.setIsFavorite(adapterPosition, true);
            return true;
        } else if (menuItemId == R.id.directions_query_history_context_remove_favorite) {
            queryHistoryListAdapter.setIsFavorite(adapterPosition, false);
            return true;
        } else if (menuItemId == R.id.directions_query_history_location_context_details && menuItemLocation != null) {
            DeparturesActivity.start(this, network, menuItemLocation, null);
            return true;
        } else if (menuItemId == R.id.directions_query_history_location_context_add_favorite
                && menuItemLocation != null) {
            FavoriteUtils.persist(getContentResolver(), FavoriteStationsProvider.TYPE_FAVORITE, network,
                    menuItemLocation);
            new Toast(DirectionsActivity.this).longToast(R.string.toast_add_favorite,
                    menuItemLocation.uniqueShortName());
            queryHistoryListAdapter.notifyDataSetChanged();
            return true;
        } else if (menuItemId == R.id.directions_query_history_location_context_launcher_shortcut
                && menuItemLocation != null) {
            StationContextMenu.showLauncherShortcutDialog(DirectionsActivity.this, network, menuItemLocation);
            return true;
        } else if (menuItemId == R.id.station_map_context_maps_internal && menuItemLocation != null) {
            setMapVisible(true);
            getMapView().zoomToStations(List.of(menuItemLocation), 0);
            return true;
        }
        return false;
    }

    private void handleReuseQuery(final Location from, final Location to, final Location via) {
        viewFromLocation.setLocation(from);
        viewToLocation.setLocation(to);
        viewViaLocation.setLocation(via);
        quickReturnView.setTranslationY(0); // show
        expandOptionsAndViaIfRequired();
    }

    protected void handleShowSavedTrip(
            final Location from, final Location to, final Location via,
            final PTDate tripDepartureTime, final PTDate tripArrivalTime,
            final byte[] serializedTrip, final String tripId,
            final byte[] serializedReloadRequest,
            final boolean tryReload) {
        final Trip trip = (Trip) Objects.deserialize(serializedTrip, true);
        if (trip == null) {
            new Toast(this).longToast(R.string.directions_query_history_invalid_blob);
            return;
        }
        loadTripByTripRef(trip.tripRef, tryReload, (loadedTrip) -> {
            final Trip useTrip = loadedTrip != null ? loadedTrip : trip;
            final TripDetailsActivity.RenderConfig config = new TripDetailsActivity.RenderConfig();
            config.queryTripsRequestData = (QueryTripRunnable.TripRequestData) Objects.deserialize(serializedReloadRequest, true);
            setupTripDetailsRenderConfig(config);
            TripDetailsActivity.start(DirectionsActivity.this, network, useTrip, config, getReturnHereIntent());
        });
    }

    protected void loadTripByTripRef(
            final TripRef tripRef,
            final boolean tryReload,
            final Consumer<Trip> tripHandler) {
        if (!tryReload || tripRef == null) {
            tripHandler.accept(null);
            return;
        }
        final NetworkProvider networkProvider = NetworkProviderFactory.provider(tripRef.network);
        if (!networkProvider.hasCapabilities(Capability.TRIP_RELOAD)) {
            tripHandler.accept(null);
            return;
        }
        queryTripRunnable = new MyQueryTripRunnable(networkProvider, tripRef) {
            @Override
            protected void onResultOk(final QueryTripsResult result, final TripRequestData reloadRequestData) {
                final List<Trip> trips = result.trips;
                final Trip useTrip = (trips != null && trips.size() == 1) ? trips.get(0) : null;
                tripHandler.accept(useTrip);
            }

            @Override
            protected void onResultFailed(final QueryTripsResult result, final TripRequestData reloadRequestData) {
                tripHandler.accept(null);
            }
        };
        queryTripRunnable.post();
    }

    private void loadTripByTripShare(final TripShare tripShare, final Consumer<Trip> tripHandler) {
        if (tripShare == null) {
            tripHandler.accept(null);
            return;
        }
        final NetworkProvider networkProvider = NetworkProviderFactory.provider(network);
        if (!networkProvider.hasCapabilities(Capability.TRIP_SHARING)) {
            tripHandler.accept(null);
            return;
        }
        queryTripRunnable = new MyQueryTripRunnable(networkProvider, tripShare) {
            @Override
            protected void onResultOk(final QueryTripsResult result, final TripRequestData reloadRequestData) {
                final List<Trip> trips = result.trips;
                final Trip useTrip = (trips != null && trips.size() == 1) ? trips.get(0) : null;
                tripHandler.accept(useTrip);
            }

            @Override
            protected void onResultFailed(final QueryTripsResult result, final TripRequestData reloadRequestData) {
                tripHandler.accept(null);
            }
        };
        queryTripRunnable.post();
    }

    private boolean saneLocation(final @Nullable Location location, final boolean allowIncompleteAddress) {
        if (location == null)
            return false;
        if (location.type == LocationType.ANY && location.name == null)
            return false;
        if (!allowIncompleteAddress && location.type == LocationType.ADDRESS && !location.hasCoord()
                && location.name == null)
            return false;

        return true;
    }

    private boolean isHandleAutoGoEnabled() {
        return prefs.getBoolean("user_interface_directions_autogo_enabled", true);
    }

    protected void setupTripsOverviewRenderConfig(final TripsOverviewActivity.RenderConfig renderConfig) {
        // nothing here, override if required
    }

    protected void setupTripDetailsRenderConfig(final TripDetailsActivity.RenderConfig renderConfig) {
        // nothing here, override if required
    }

    protected String getStoredTripsUsage() {
        return null;
    }

    protected boolean getStoredTripsCanBeMarkedAsDone() {
        return false;
    }

    protected int getHistoryEntryLayoutId() {
        return Application.getInstance().getSharedPreferences()
                .getBoolean(Constants.PREFS_KEY_HISTORY_ENTRY_SHOW_TRIP, false)
                ? R.layout.directions_query_history_entry_with_trip
                : R.layout.directions_query_history_entry_no_trip;
    }

    private void handleAutoGo() {
        if (isHandleAutoGoEnabled())
            handleGo(false);
    }

    private void handleGo(final boolean isLongClick) {
        resetLocationViewsBehaviour();

        final NetworkProvider networkProvider = NetworkProviderFactory.provider(network);

        final Location from = viewFromLocation.getLocation();
        if (!saneLocation(from, false)) {
            locationSelector.clearSelection();
            new Toast(this).longToast(R.string.directions_message_choose_from);
            viewFromLocation.requestFocus();
            return;
        }

        Location via = viewViaLocation.getLocation();
        if (!saneLocation(via, false))
            via = null;

        final Location to = viewToLocation.getLocation();
        if (!saneLocation(to, false)) {
            locationSelector.clearSelection();
            new Toast(this).longToast(R.string.directions_message_choose_to);
            viewToLocation.requestFocus();
            return;
        }

        final long now = System.currentTimeMillis();
        locationSelector.addLocation(from, now);
        locationSelector.addLocation(via, now);
        locationSelector.addLocation(to, now);
        locationSelector.persist();
        locationSelector.clearSelection();

        final Set<Product> products = getProductToggles();
        final Set<TripFlag> flags = new HashSet<>();

        if (viewDirectOption.isChecked() && networkProvider.hasCapabilities(Capability.DIRECT_OPTION))
            flags.add(TripFlag.DIRECT);

        if (networkProvider.hasCapabilities(Capability.BIKE_OPTION)) {
            final boolean bicycleTravel = isBicycleTravel();
            final boolean prefBikeOff = !bicycleTravel || preferBicycleCarriageOff();
            if (isLongClick && bicycleTravel
                    ? prefBikeOff
                    : viewBike.isChecked() == prefBikeOff) {
                flags.add(TripFlag.BIKE);
            }
        }

        final TripOptions options = getTripOptionsFromPrefs(products, flags.isEmpty() ? null : flags);

        // old solution: searches within the DirectionsShortcutActivity
        // and then switches to the TripsOverviewActivity
        //    query(networkProvider, from, via, to, options);

        // new solution: searches within the TripsOverviewActivity
        final TripsOverviewActivity.RenderConfig newRenderConfig = Objects.clone(renderConfig);
        newRenderConfig.referenceTime = timeSpec;
        setupTripsOverviewRenderConfig(newRenderConfig);
        TripsOverviewActivity.start(this, networkProvider, from, via, to, options, newRenderConfig);
    }

    private static class AmbiguousLocationAdapter extends ArrayAdapter<Location> {
        public AmbiguousLocationAdapter(final Context context, final List<Location> autocompletes) {
            super(context, R.layout.directions_location_list_entry, autocompletes);
        }

        @Override
        public View getView(final int position, View row, final ViewGroup parent) {
            row = super.getView(position, row, parent);

            final Location location = getItem(position);
            ((LocationTextView) row).setLocation(location);

            return row;
        }
    }

    public abstract class MyQueryTripRunnable extends QueryTripRunnable {
        public MyQueryTripRunnable(
                final NetworkProvider networkProvider,
                final TripRef tripRef) {
            super(DirectionsActivity.this,
                    DirectionsActivity.this.handler,
                    networkProvider, tripRef);
        }

        public MyQueryTripRunnable(
                final NetworkProvider networkProvider,
                final TripShare tripShare) {
            super(DirectionsActivity.this,
                    DirectionsActivity.this.handler,
                    networkProvider, tripShare);
        }

        @Override
        protected void onPostExecute() {
            if (!isDestroyed())
                progressDialog.dismiss();
        }

        protected abstract void onResultOk(final QueryTripsResult result, TripRequestData reloadRequestData);

        protected abstract void onResultFailed(final QueryTripsResult result, TripRequestData reloadRequestData);

        @Override
        protected void onResult(final QueryTripsResult result, final TripRequestData reloadRequestData) {
            if (result.status == QueryTripsResult.Status.OK) {
                log.debug("Got {}", result.toShortString());
                onResultOk(result, reloadRequestData);
                return;
            }
            if (result.status == QueryTripsResult.Status.UNKNOWN_FROM) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_unknown_from);
            } else if (result.status == QueryTripsResult.Status.UNKNOWN_VIA) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_unknown_via);
            } else if (result.status == QueryTripsResult.Status.UNKNOWN_TO) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_unknown_to);
            } else if (result.status == QueryTripsResult.Status.UNKNOWN_LOCATION) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_unknown_location);
            } else if (result.status == QueryTripsResult.Status.TOO_CLOSE) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_too_close);
            } else if (result.status == QueryTripsResult.Status.UNRESOLVABLE_ADDRESS) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_unresolvable_address);
            } else if (result.status == QueryTripsResult.Status.NO_TRIPS) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_no_trips);
            } else if (result.status == QueryTripsResult.Status.INVALID_DATE) {
                new Toast(DirectionsActivity.this).longToast(R.string.directions_message_invalid_date);
            } else if (result.status == QueryTripsResult.Status.SERVICE_DOWN) {
                networkProblem(result, reloadRequestData);
                return;
            } else if (result.status == QueryTripsResult.Status.AMBIGUOUS) {
                final List<Location> autocompletes = result.ambiguousFrom != null ? result.ambiguousFrom
                        : (result.ambiguousVia != null ? result.ambiguousVia : result.ambiguousTo);
                if (autocompletes != null) {
                    DialogBuilder.get(DirectionsActivity.this)
                        .setTitle(getString(R.string.ambiguous_address_title))
                        .setAdapter(new AmbiguousLocationAdapter(DirectionsActivity.this, autocompletes),
                                (dialog, which) -> {
                                    final LocationView locationView = result.ambiguousFrom != null
                                            ? viewFromLocation
                                            : (result.ambiguousVia != null ? viewViaLocation : viewToLocation);
                                    locationView.setLocation(autocompletes.get(which));
                                    viewGo.performClick();
                                })
                        .show();
                } else {
                    new Toast(DirectionsActivity.this).longToast(R.string.directions_message_ambiguous_location);
                }
            }
            onResultFailed(result, reloadRequestData);
        }

        @Override
        protected void onRedirect(final HttpUrl url) {
            DialogBuilder.warn(DirectionsActivity.this, R.string.directions_alert_redirect_title)
                .setMessage(getString(R.string.directions_alert_redirect_message, url.host()))
                .setPositiveButton(R.string.directions_alert_redirect_button_follow, (dialog, which) ->
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url.toString()))))
                .setNegativeButton(R.string.directions_alert_redirect_button_dismiss, null)
                .show();
        }

        @Override
        protected void onBlocked(final HttpUrl url) {
            DialogBuilder.warn(DirectionsActivity.this, R.string.directions_alert_blocked_title)
                .setMessage(getString(R.string.directions_alert_blocked_message, url.host()))
                .setPositiveButton(R.string.directions_alert_blocked_button_retry, (dialog, which) -> post())
                .setNegativeButton(R.string.directions_alert_blocked_button_dismiss, null)
                .show();
        }

        @Override
        protected void onRateLimit() {
            new Toast(DirectionsActivity.this).toast(R.string.toast_network_rate_limit);
        }

        @Override
        protected void onInternalError(final HttpUrl url) {
            DialogBuilder.warn(DirectionsActivity.this, R.string.directions_alert_internal_error_title)
                .setMessage(getString(R.string.directions_alert_internal_error_message, url.host()))
                .setPositiveButton(R.string.directions_alert_internal_error_button_retry, (dialog, which) -> post())
                .setNegativeButton(R.string.directions_alert_internal_error_button_dismiss, null)
                .show();
        }

        @Override
        protected void onSSLException(final SSLException x) {
            DialogBuilder.warn(DirectionsActivity.this, R.string.directions_alert_ssl_exception_title)
                .setMessage(getString(R.string.directions_alert_ssl_exception_message, x.getMessage()))
                .setNeutralButton(R.string.directions_alert_ssl_exception_button_dismiss, null)
                .show();
        }

        private void networkProblem(final QueryTripsResult result, final TripRequestData reloadRequestData) {
            DialogBuilder.warn(DirectionsActivity.this, R.string.alert_network_problem_title)
                .setMessage(R.string.alert_network_problem_message)
                .setPositiveButton(R.string.alert_network_problem_retry, (dialog, which) -> post())
                .setNegativeButton(R.string.directions_alert_internal_error_button_dismiss, (dialog, which) -> onResultFailed(result, reloadRequestData))
                .show();
        }

        public void post() {
            backgroundHandler.post(this);
        }
    }
}
