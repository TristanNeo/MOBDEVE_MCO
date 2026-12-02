package com.example.mobdeve_deckbid;

import android.app.Activity;
import android.content.Intent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;

public class BinderController {
    private final Activity activity;
    private final GridLayout grid;
    private final EditText search;
    private ArrayList<BinderStore.Card> cards;
    private long nextSaleAt = Long.MAX_VALUE;
    private final android.graphics.ColorMatrixColorFilter gray;

    public BinderController(Activity activity) {
        this.activity = activity;
        android.graphics.ColorMatrix colors = new android.graphics.ColorMatrix();
        colors.setSaturation(0);
        gray = new android.graphics.ColorMatrixColorFilter(colors);
        grid = activity.findViewById(R.id.binder_grid);
        search = activity.findViewById(R.id.binder_search);
        grid.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) grid.post(this::sizeTiles);
        });
        activity.findViewById(R.id.add_card_button).setOnClickListener(v -> activity.startActivity(new Intent(activity, AddCardActivity.class)));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { render(); }
            public void afterTextChanged(Editable s) { }
        });
        refresh();
    }

    public void refresh() {
        cards = BinderStore.load(activity);
        render();
    }

    private void render() {
        if (cards == null) return;
        grid.removeAllViews();
        long now = System.currentTimeMillis();
        nextSaleAt = Long.MAX_VALUE;
        java.util.Set<String> pending = new java.util.HashSet<>();
        for (AuctionItem listing : AuctionStore.load(activity)) {
            if (!listing.isOwned() || listing.history.isEmpty()) continue;
            if (listing.pendingTransfer(now)) pending.add(listing.id);
            else if (listing.endsAt > now) nextSaleAt = Math.min(nextSaleAt, listing.endsAt);
        }
        cards.sort((left, right) -> Boolean.compare(pending.contains(right.auctionId), pending.contains(left.auctionId)));
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        int count = 0;
        for (BinderStore.Card card : cards) {
            if (!(card.name + " " + card.set + " " + card.game).toLowerCase(Locale.ROOT).contains(query)) continue;
            View tile = activity.getLayoutInflater().inflate(R.layout.item_binder_card, grid, false);
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
            params.columnSpec = GridLayout.spec(count % 2, GridLayout.START);
            params.rowSpec = GridLayout.spec(count / 2);
            int gap = Math.round(6 * activity.getResources().getDisplayMetrics().density);
            params.setMargins(count % 2 == 0 ? 0 : gap, 0, count % 2 == 0 ? gap : 0, gap * 2);
            tile.setLayoutParams(params);
            BinderStore.image(activity, (ImageView) tile.findViewById(R.id.card_image), card);
            ((TextView) tile.findViewById(R.id.card_name)).setText(card.name);
            ((TextView) tile.findViewById(R.id.card_set)).setText(card.set.isEmpty() ? card.game : card.set);
            CardAppearance.condition(tile.findViewById(R.id.card_condition), card.condition);
            ((TextView) tile.findViewById(R.id.card_value)).setText(AuctionStore.average(activity, card));
            TextView change = tile.findViewById(R.id.card_change);
            change.setText("—");
            tile.setTag(card);
            tile.setOnClickListener(v -> {
                Intent intent = new Intent(activity, CardDetailsActivity.class);
                intent.putExtra("card_id", card.id);
                activity.startActivity(intent);
            });
            grid.addView(tile);
            count++;
        }
        sizeTiles();
        updateStatuses();
        boolean empty = cards.isEmpty();
        search.setVisibility(empty ? View.GONE : View.VISIBLE);
        TextView total = activity.findViewById(R.id.binder_count);
        total.setText(count + (count == 1 ? " card" : " cards"));
        total.setVisibility(empty ? View.GONE : View.VISIBLE);
        grid.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        TextView message = activity.findViewById(R.id.binder_empty);
        message.setText(empty ? "Your Binder is empty.\nAdd cards to start your collection." : "No matching cards.");
        message.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        activity.findViewById(R.id.binder_button_space).setVisibility(count == 0 ? View.GONE : View.VISIBLE);
    }

    private void sizeTiles() {
        if (grid.getChildCount() == 0) return;
        GridLayout.LayoutParams first = (GridLayout.LayoutParams) grid.getChildAt(0).getLayoutParams();
        int available = grid.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight();
        int width = available / 2 - first.leftMargin - first.rightMargin;
        if (width <= 0) return;
        int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        int height = 0;
        for (int i = 0; i < grid.getChildCount(); i++) {
            View tile = grid.getChildAt(i);
            tile.measure(widthSpec, heightSpec);
            height = Math.max(height, tile.getMeasuredHeight());
        }
        for (int i = 0; i < grid.getChildCount(); i++) {
            View tile = grid.getChildAt(i);
            GridLayout.LayoutParams params = (GridLayout.LayoutParams) tile.getLayoutParams();
            if (params.width == width && params.height == height) continue;
            params.width = width;
            params.height = height;
            tile.setLayoutParams(params);
        }
    }

    public void updateStatuses() {
        long now = System.currentTimeMillis();
        if (now >= nextSaleAt) { render(); return; }
        for (int i = 0; i < grid.getChildCount(); i++) {
            View tile = grid.getChildAt(i);
            BinderStore.Card card = (BinderStore.Card) tile.getTag();
            if (card == null) continue;
            TextView status = tile.findViewById(R.id.binder_auction_status);
            AuctionItem listing = AuctionStore.find(activity, card.auctionId);
            String label = BinderStore.status(listing, now);
            status.setText(label);
            status.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
            boolean locked = listing != null && listing.pendingTransfer(now);
            ((ImageView) tile.findViewById(R.id.card_image)).setColorFilter(locked ? gray : null);
            tile.setAlpha(locked || (listing != null && listing.isPending(now)) ? 0.65f : 1f);
            ((TextView) tile.findViewById(R.id.card_value)).setText(AuctionStore.average(activity, card));
        }
    }

}
