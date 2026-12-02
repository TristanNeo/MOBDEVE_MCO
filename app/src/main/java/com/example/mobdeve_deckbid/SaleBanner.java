package com.example.mobdeve_deckbid;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;

final class SaleBanner {
    private final Activity activity;
    private final String uid;
    private final SharedPreferences seen;
    private final View banner, open;
    private final TextView title, detail;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable dismiss = this::next;
    private List<AuctionItem> items = Collections.emptyList();
    private AuctionItem shown;

    SaleBanner(Activity activity, String uid) {
        this.activity = activity;
        this.uid = uid;
        seen = activity.getSharedPreferences("sale_notices_" + uid, Context.MODE_PRIVATE);
        banner = activity.findViewById(R.id.home_sale_notice);
        open = activity.findViewById(R.id.notice_open);
        title = activity.findViewById(R.id.notice_title);
        detail = activity.findViewById(R.id.notice_detail);
        open.setOnClickListener(v -> {
            if (shown == null || !uid.equals(AccountStore.uid())) return;
            String id = shown.id;
            hide();
            TransactionActivity.open(activity, id);
        });
        activity.findViewById(R.id.notice_dismiss).setOnClickListener(v -> next());
    }

    void update(List<AuctionItem> current) {
        items = current;
        if (!uid.equals(AccountStore.uid())) { hide(); return; }
        if (shown != null) {
            for (AuctionItem sale : current) {
                if (shown.id.equals(sale.id) && shown.salePhase.equals(sale.salePhase) && sale.mySale(System.currentTimeMillis())) return;
            }
        }
        next();
    }

    void hide() {
        items = Collections.emptyList();
        clear();
    }

    private void clear() {
        handler.removeCallbacks(dismiss);
        banner.animate().cancel();
        banner.setVisibility(View.GONE);
        shown = null;
    }

    private void next() {
        clear();
        if (!uid.equals(AccountStore.uid())) return;
        long now = System.currentTimeMillis();
        AuctionItem candidate = null;
        for (AuctionItem sale : items) {
            if (!sale.mySale(now)) continue;
            String previous = seen.getString(sale.id, "");
            if (sale.salePhase.equals(previous)) continue;
            if (SaleStore.COMPLETE.equals(sale.salePhase) && previous.isEmpty()) continue;
            if (candidate == null || sale.endsAt > candidate.endsAt) candidate = sale;
        }
        if (candidate == null) return;
        shown = candidate;
        String status = candidate.saleStatus();
        title.setText(candidate.name);
        detail.setText(status);
        open.setContentDescription(candidate.name + ". " + status + ". Open transaction.");
        seen.edit().putString(candidate.id, candidate.salePhase).apply();
        banner.setTranslationY(-Math.round(72 * activity.getResources().getDisplayMetrics().density));
        banner.setAlpha(0f);
        banner.setVisibility(View.VISIBLE);
        banner.animate().translationY(0).alpha(1f).setDuration(200).start();
        banner.announceForAccessibility(candidate.name + ". " + status);
        int timeout = 6500;
        AccessibilityManager accessibility = (AccessibilityManager) activity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (accessibility != null && Build.VERSION.SDK_INT >= 29) {
            timeout = accessibility.getRecommendedTimeoutMillis(timeout,
                    AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS);
        } else if (accessibility != null && accessibility.isTouchExplorationEnabled()) {
            return;
        }
        handler.postDelayed(dismiss, timeout);
    }
}
