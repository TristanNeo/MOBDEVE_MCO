package com.example.mobdeve_deckbid;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class DeckBidApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Long> due = new HashMap<>();
    private final Set<String> settling = new HashSet<>();
    private final Runnable catchUp = this::settleDue;
    private final Runnable reconnect = this::listen;
    private ListenerRegistration listener;
    private int visible;
    private String account;
    private int generation;

    @Override public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(this);
        FirebaseAuth.getInstance().addAuthStateListener(auth -> updateSession());
    }

    private void updateSession() {
        String next = visible > 0 ? AccountStore.uid() : null;
        if (Objects.equals(next, account)) return;
        generation++;
        if (listener != null) listener.remove();
        listener = null;
        handler.removeCallbacks(catchUp);
        handler.removeCallbacks(reconnect);
        due.clear();
        settling.clear();
        account = next;
        if (account != null) listen();
    }

    private void listen() {
        final int current = generation;
        if (account == null) return;
        listener = FirebaseFirestore.getInstance().collection("auctions").whereArrayContains("autoSettleFor", account)
                .addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
                    if (current != generation) return;
                    if (error != null) {
                        Log.w("DeckBid", "Shipment listener failed. Retrying while signed in.", error);
                        handler.postDelayed(reconnect, 30000);
                        return;
                    }
                    due.clear();
                    if (snapshot != null && !snapshot.getMetadata().isFromCache()) {
                        for (DocumentSnapshot d : snapshot) {
                            Timestamp shipped = d.getTimestamp("shippedAt");
                            if (shipped != null && !d.getMetadata().hasPendingWrites()) {
                                due.put(d.getId(), shipped.toDate().getTime() + SaleStore.DAY);
                            }
                        }
                    }
                    settleDue();
                });
    }

    private void settleDue() {
        handler.removeCallbacks(catchUp);
        long now = System.currentTimeMillis();
        long delay = 60000L;
        final int current = generation;
        for (Map.Entry<String, Long> entry : due.entrySet()) {
            long remaining = entry.getValue() - now;
            if (remaining > 0) {
                delay = Math.min(delay, remaining + 1);
                continue;
            }
            String id = entry.getKey();
            if (!settling.add(id)) continue;
            SaleStore.complete(id, null).addOnCompleteListener(task -> {
                if (current != generation) return;
                settling.remove(id);
                if (task.isSuccessful()) due.remove(id);
                else Log.w("DeckBid", "Settlement will retry online.", task.getException());
            });
        }
        if (!due.isEmpty()) handler.postDelayed(catchUp, delay);
    }

    @Override public void onActivityStarted(Activity a) { visible++; updateSession(); }
    @Override public void onActivityStopped(Activity a) { visible--; updateSession(); }
    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityResumed(Activity a) { }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
