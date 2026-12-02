package com.example.mobdeve_deckbid;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

public final class TransactionActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String id, account;
    private SalePanel panel;
    private ListenerRegistration listener;
    private final Runnable timer = new Runnable() {
        @Override public void run() {
            if (panel != null) panel.updateClock();
            handler.postDelayed(this, 1000);
        }
    };

    static void open(Activity activity, String id) {
        activity.startActivity(new Intent(activity, TransactionActivity.class).putExtra("auction_id", id));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = getIntent().getStringExtra("auction_id");
        account = AccountStore.uid();
        if (id == null || account == null) { finish(); return; }
        setContentView(R.layout.activity_transaction);
        findViewById(R.id.transaction_back).setOnClickListener(v -> finish());
        View body = findViewById(R.id.transaction_panel);
        int available = getResources().getConfiguration().screenWidthDp;
        if (available > 460) {
            ViewGroup.LayoutParams params = body.getLayoutParams();
            params.width = Math.round(420 * getResources().getDisplayMetrics().density);
            body.setLayoutParams(params);
        }
        panel = new SalePanel(this, id);
    }

    @Override protected void onStart() {
        super.onStart();
        if (panel == null || !account.equals(AccountStore.uid())) { finish(); return; }
        listener = FirebaseFirestore.getInstance().collection("auctions").document(id).addSnapshotListener((doc, error) -> {
            if (isFinishing() || isDestroyed() || listener == null) return;
            if (!account.equals(AccountStore.uid())) { finish(); return; }
            if (error != null) {
                showMessage("Couldn’t load the transaction. Reopen it when you’re online.");
                return;
            }
            AuctionItem sale = doc == null ? null : AuctionStore.read(this, doc);
            if (sale == null && doc != null && doc.getMetadata().isFromCache()) return;
            if (sale == null || !sale.mySale(System.currentTimeMillis())) {
                showMessage("This transaction is unavailable for this account.");
                return;
            }
            findViewById(R.id.transaction_loading).setVisibility(View.GONE);
            findViewById(R.id.transaction_panel).setVisibility(View.VISIBLE);
            panel.show(sale);
        });
        handler.post(timer);
    }

    private void showMessage(String message) {
        findViewById(R.id.transaction_panel).setVisibility(View.GONE);
        TextView loading = findViewById(R.id.transaction_loading);
        loading.setText(message);
        loading.setVisibility(View.VISIBLE);
    }

    @Override protected void onStop() {
        handler.removeCallbacks(timer);
        if (listener != null) { listener.remove(); listener = null; }
        super.onStop();
    }
}
