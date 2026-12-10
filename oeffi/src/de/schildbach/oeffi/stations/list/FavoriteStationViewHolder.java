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

package de.schildbach.oeffi.stations.list;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Set;

import de.schildbach.oeffi.R;
import de.schildbach.oeffi.network.NetworkResources;
import de.schildbach.oeffi.stations.FavoriteStationsActivity;
import de.schildbach.oeffi.stations.FavoriteStationsProvider;
import de.schildbach.oeffi.stations.StationContextMenu;
import de.schildbach.oeffi.util.LineView;
import de.schildbach.oeffi.util.RecyclerViewNG;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Product;

public class FavoriteStationViewHolder extends RecyclerViewNG.HorizontalSwipeHolder {
    private final FavoriteStationsActivity context;
    private final StationClickListener clickListener;
    private final StationContextMenuItemListener contextMenuItemListener;
    private final TextView nicknameView;
    private final TextView networkView;
    private final TextView placeView;
    private final TextView nameView;
    private final LineView productsView;
    private final ImageButton contextButton;
    private StationContextMenu contextMenu;
    private NetworkId network;
    private Location station;

    public FavoriteStationViewHolder(
            final View itemView, final FavoriteStationsActivity context,
            final StationClickListener clickListener,
            final StationContextMenuItemListener contextMenuItemListener) {
        super(itemView);
        this.context = context;
        this.clickListener = clickListener;
        this.contextMenuItemListener = contextMenuItemListener;

        networkView = itemView.findViewById(R.id.favorites_list_entry_network);
        placeView = itemView.findViewById(R.id.favorites_list_entry_place);
        nameView = itemView.findViewById(R.id.favorites_list_entry_name);
        nicknameView = itemView.findViewById(R.id.favorites_list_entry_nickname);
        productsView = itemView.findViewById(R.id.favorites_list_entry_products);
        contextButton = itemView.findViewById(R.id.favorites_list_entry_context_button);
    }

    public void bind(
            final long rowId,
            final NetworkId network,
            final Location station, final String nickname,
            final boolean showNetwork, final long selectedRowId) {
        this.network = network;
        this.station = station;

        if (contextMenu != null) {
            contextMenu.dismiss();
            contextMenu = null;
        }

        final boolean selected = rowId == selectedRowId;
        itemView.setActivated(selected);
        itemView.setOnClickListener(v -> {
            final int position = getAdapterPosition();
            if (position != RecyclerView.NO_POSITION)
                clickListener.onStationClick(position, network, station);
        });

        if (showNetwork) {
            try {
                final NetworkResources networkRes = NetworkResources.instance(context, network);
                networkView.setText(networkRes.label);
            } catch (final Resources.NotFoundException x) {
                networkView.setText(network.name());
            }
        } else {
            networkView.setVisibility(View.GONE);
        }

        placeView.setText(station.place);
        nameView.setText(station.name);

        final Set<Product> products = station.products;
        if (products == null || products.isEmpty()) {
            productsView.setVisibility(View.GONE);
        } else {
            productsView.setVisibility(View.VISIBLE);
            productsView.setProducts(products, network);
        }

        if (nickname != null) {
            nicknameView.setVisibility(View.VISIBLE);
            nicknameView.setText(nickname);
        } else {
            nicknameView.setVisibility(View.GONE);
        }

        if (contextMenuItemListener != null) {
            contextButton.setVisibility(View.VISIBLE);
            contextButton.setOnClickListener(v -> openContextMenu(v, network, station));
            itemView.setOnLongClickListener(v -> {
                openContextMenu(v, network, station);
                return true;
            });
        } else {
            contextButton.setVisibility(View.GONE);
        }
    }

    private void openContextMenu(final View contextView, final NetworkId network, final Location station) {
        if (contextMenu != null)
            return;
        contextMenu = new StationContextMenu(
                context, contextView,
                network, station,
                FavoriteStationsProvider.TYPE_FAVORITE,
                true, false, true, true,
                station.type == LocationType.STATION, true,
                false, false,
                true, false, false, false, true);
        contextMenu.setOnMenuItemClickListener(item -> {
            final int position = getAdapterPosition();
            if (position != RecyclerView.NO_POSITION) {
                return contextMenuItemListener.onStationContextMenuItemClick(
                        position, network, station,
                        null, null,
                        item.getItemId());
            }
            return false;
        });
        contextMenu.setOnDismissListener(menu -> {
            contextMenu = null;
        });
        contextMenu.show();
    }

    @Override
    public void onRevealLeft(final int adapterPosition) {
    }

    @Override
    public void onRevealRight(final int adapterPosition) {
        contextMenuItemListener.onStationContextMenuItemClick(
                adapterPosition,
                network, station,
                null, null,
                R.id.station_context_remove_favorite);
    }

    @Override
    public Drawable getLeftIcon(final int adapterPosition) {
        return null;
    }

    @Override
    public Drawable getRightIcon(final int adapterPosition) {
        return context.drawableSwipeDelete;
    }

    @Override
    public boolean canRevealLeft(final int adapterPosition) {
        return false;
    }

    @Override
    public boolean canRevealRight(final int adapterPosition) {
        return true;
    }
}
