package com.faaris.hfsaaapplication;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.RatingBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class EntityAdapter extends RecyclerView.Adapter<EntityAdapter.EntityViewHolder> {
    private final RestaurantRatingStore ratingStore;
    private final FavoriteStore favoriteStore;
    private final List<CertifiedEntity> allEntities = new ArrayList<>();
    private final List<CertifiedEntity> filteredEntities = new ArrayList<>();
    private String lastQuery = "";
    /** HFSAA chapter / region label (e.g. Chicago, Virginia) or null for all. */
    private String chapterFilter;
    private boolean nearMeEnabled;
    private double userLat = Double.NaN;
    private double userLng = Double.NaN;
    /** Max distance in miles when Near me is on; &lt;= 0 means no cap (not used by current UI). */
    private float nearMeMaxMiles;

    private boolean favoritesOnly;

    private Runnable onListChangeListener;

    public EntityAdapter(Context context) {
        ratingStore = new RestaurantRatingStore(context);
        favoriteStore = new FavoriteStore(context);
    }

    public void setFavoritesOnly(boolean favoritesOnly) {
        this.favoritesOnly = favoritesOnly;
        rebuildFilteredList();
    }

    public boolean isFavoritesOnly() {
        return favoritesOnly;
    }

    public void setOnListChangeListener(Runnable listener) {
        onListChangeListener = listener;
    }

    public int getFilteredCount() {
        return filteredEntities.size();
    }

    public String getLastQuery() {
        return lastQuery;
    }

    public boolean hasChapterFilter() {
        return chapterFilter != null && !chapterFilter.trim().isEmpty();
    }

    /** Exact chapter label from the dropdown (matches {@link CertifiedEntity#getAreaLabel()}). */
    public void setChapterFilter(String chapterLabelOrNull) {
        chapterFilter = chapterLabelOrNull == null || chapterLabelOrNull.trim().isEmpty()
                ? null
                : normalizeChapterLabel(chapterLabelOrNull);
        rebuildFilteredList();
    }

    private static String normalizeChapterLabel(String s) {
        return s.replace('\u00A0', ' ')
                .trim()
                .replaceAll("\\s+", " ");
    }

    public void replaceData(List<CertifiedEntity> entities) {
        allEntities.clear();
        if (entities != null) {
            allEntities.addAll(entities);
        }
        rebuildFilteredList();
    }

    public void setNearMeSort(boolean enabled, double lat, double lng, float maxRadiusMiles) {
        nearMeEnabled = enabled;
        userLat = lat;
        userLng = lng;
        nearMeMaxMiles = maxRadiusMiles;
        rebuildFilteredList();
    }

    public void filter(String query) {
        lastQuery = query == null ? "" : query;
        rebuildFilteredList();
    }

    private void rebuildFilteredList() {
        filteredEntities.clear();
        List<CertifiedEntity> candidates = new ArrayList<>();
        if (lastQuery.trim().isEmpty()) {
            candidates.addAll(allEntities);
        } else {
            String normalized = lastQuery.toLowerCase(Locale.US);
            for (CertifiedEntity entity : allEntities) {
                String haystack = (entity.getName() + " "
                        + entity.getAreaLabel() + " "
                        + entity.getAddress()).toLowerCase(Locale.US);
                if (haystack.contains(normalized)) {
                    candidates.add(entity);
                }
            }
        }

        if (chapterFilter != null) {
            List<CertifiedEntity> byChapter = new ArrayList<>();
            String want = normalizeChapterLabel(chapterFilter);
            for (CertifiedEntity e : candidates) {
                String label = e.getAreaLabel();
                if (label != null && want.equalsIgnoreCase(normalizeChapterLabel(label))) {
                    byChapter.add(e);
                }
            }
            candidates = byChapter;
        }

        List<CertifiedEntity> stage;
        if (nearMeEnabled && !Double.isNaN(userLat) && !Double.isNaN(userLng) && nearMeMaxMiles > 0) {
            List<CertifiedEntity> inRadius = new ArrayList<>();
            for (CertifiedEntity e : candidates) {
                if (!e.hasCoordinates()) {
                    continue;
                }
                double mi = e.distanceMilesTo(userLat, userLng);
                if (Double.isNaN(mi) || mi > nearMeMaxMiles) {
                    continue;
                }
                inRadius.add(e);
            }
            Comparator<CertifiedEntity> byDistance = Comparator.comparingDouble(
                    e -> e.distanceMilesTo(userLat, userLng));
            Collections.sort(inRadius, byDistance);
            stage = inRadius;
        } else {
            stage = candidates;
        }

        if (favoritesOnly) {
            for (CertifiedEntity e : stage) {
                if (favoriteStore.isFavorite(e)) {
                    filteredEntities.add(e);
                }
            }
        } else {
            filteredEntities.addAll(stage);
        }
        notifyDataSetChanged();
        if (onListChangeListener != null) {
            onListChangeListener.run();
        }
    }

    @NonNull
    @Override
    public EntityViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_entity, parent, false);
        return new EntityViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull EntityViewHolder holder, int position) {
        CertifiedEntity entity = filteredEntities.get(position);
        holder.nameText.setText(entity.getName());
        holder.addressText.setText(entity.getAddress());

        String meta = entity.getCategory() + " · " + entity.getAreaLabel();
        if (nearMeEnabled && !Double.isNaN(userLat) && entity.hasCoordinates()) {
            double mi = entity.distanceMilesTo(userLat, userLng);
            if (!Double.isNaN(mi)) {
                String distLabel;
                if (mi < 0.15) {
                    distLabel = holder.itemView.getContext().getString(R.string.distance_nearby);
                } else {
                    distLabel = holder.itemView.getContext().getString(R.string.distance_miles_away, mi);
                }
                meta = meta + " · " + distLabel;
            }
        }
        holder.metaText.setText(meta);

        holder.ratingBar.setOnRatingBarChangeListener(null);
        holder.ratingBar.setRating(ratingStore.getRating(entity));
        holder.ratingBar.setOnRatingBarChangeListener((bar, rating, fromUser) -> {
            if (fromUser) {
                ratingStore.saveRating(entity, rating);
            }
        });
        holder.ratingBar.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });

        View.OnClickListener openDetails = v -> {
            Context ctx = v.getContext();
            Intent mapsOnly = entity.buildGoogleMapsAppIntent();
            if (mapsOnly.resolveActivity(ctx.getPackageManager()) != null) {
                ctx.startActivity(mapsOnly);
            } else {
                ctx.startActivity(new Intent(Intent.ACTION_VIEW, entity.resolveGoogleMapsUri()));
            }
        };
        holder.nameText.setOnClickListener(openDetails);
        holder.addressText.setOnClickListener(openDetails);
        holder.metaText.setOnClickListener(openDetails);

        boolean fav = favoriteStore.isFavorite(entity);
        holder.favoriteButton.setImageResource(
                fav ? R.drawable.ic_favorite_filled_24 : R.drawable.ic_favorite_border_24);
        holder.favoriteButton.setContentDescription(holder.itemView.getContext().getString(
                fav ? R.string.favorite_remove_description : R.string.favorite_add_description));
        holder.favoriteButton.setOnClickListener(v -> {
            boolean next = !favoriteStore.isFavorite(entity);
            favoriteStore.setFavorite(entity, next);
            if (favoritesOnly && !next) {
                rebuildFilteredList();
                return;
            }
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                notifyItemChanged(pos);
            }
            if (onListChangeListener != null) {
                onListChangeListener.run();
            }
        });

        Context ctx = holder.itemView.getContext();
        if (entity.hasPhone()) {
            holder.callButton.setVisibility(View.VISIBLE);
            holder.callButton.setOnClickListener(v -> {
                Uri tel = phoneToDialUri(entity.getPhone());
                if (tel == null) {
                    return;
                }
                Intent dial = new Intent(Intent.ACTION_DIAL, tel);
                if (dial.resolveActivity(ctx.getPackageManager()) != null) {
                    ctx.startActivity(dial);
                }
            });
        } else {
            holder.callButton.setVisibility(View.GONE);
            holder.callButton.setOnClickListener(null);
        }

        if (entity.hasWebsiteUrl()) {
            holder.websiteButton.setVisibility(View.VISIBLE);
            holder.websiteButton.setOnClickListener(v -> {
                Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(entity.getDetailsUrl().trim()));
                if (open.resolveActivity(ctx.getPackageManager()) != null) {
                    ctx.startActivity(open);
                }
            });
        } else {
            holder.websiteButton.setVisibility(View.GONE);
            holder.websiteButton.setOnClickListener(null);
        }

        holder.copyAddressButton.setOnClickListener(v -> {
            String addr = entity.getAddress();
            if (addr == null || addr.trim().isEmpty()) {
                Toast.makeText(ctx, R.string.copy_address_empty, Toast.LENGTH_SHORT).show();
                return;
            }
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(
                        ctx.getString(R.string.clipboard_label_address), addr.trim()));
            }
            Toast.makeText(ctx, R.string.toast_address_copied, Toast.LENGTH_SHORT).show();
        });
    }

    private static Uri phoneToDialUri(String phone) {
        if (phone == null) {
            return null;
        }
        String p = phone.trim();
        if (p.isEmpty()) {
            return null;
        }
        return Uri.parse("tel:" + Uri.encode(p.replace(" ", "")));
    }

    @Override
    public int getItemCount() {
        return filteredEntities.size();
    }

    static class EntityViewHolder extends RecyclerView.ViewHolder {
        final TextView nameText;
        final TextView addressText;
        final TextView metaText;
        final RatingBar ratingBar;
        final ImageButton favoriteButton;
        final ImageButton callButton;
        final ImageButton websiteButton;
        final ImageButton copyAddressButton;

        EntityViewHolder(@NonNull View itemView) {
            super(itemView);
            nameText = itemView.findViewById(R.id.city_text);
            addressText = itemView.findViewById(R.id.chapter_text);
            metaText = itemView.findViewById(R.id.category_text);
            ratingBar = itemView.findViewById(R.id.restaurant_rating);
            favoriteButton = itemView.findViewById(R.id.favorite_button);
            callButton = itemView.findViewById(R.id.call_button);
            websiteButton = itemView.findViewById(R.id.website_button);
            copyAddressButton = itemView.findViewById(R.id.copy_address_button);
        }
    }
}
