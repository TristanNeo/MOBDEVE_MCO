package com.example.mobdeve_deckbid;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.SetOptions;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class AccountWatchlist {
    private final String uid;
    private final CollectionReference settings;
    private final Set<String> savedIds = new HashSet<>();
    private ListenerRegistration subscription;
    private FirebaseAuth.AuthStateListener authListener;
    private int generation;
    private boolean loaded;
    private boolean failed;

    AccountWatchlist(String uid) {
        this.uid = uid;
        settings = FirebaseFirestore.getInstance().collection("users").document(uid).collection("auctionSettings");
    }

    void start(Runnable changed) {
        if (subscription != null || !isCurrentAccount()) return;
        int session = ++generation;
        subscription = settings.addSnapshotListener((snapshot, error) -> {
            if (session != generation || !isCurrentAccount()) return;
            savedIds.clear();
            loaded = error == null && snapshot != null;
            failed = !loaded;
            if (loaded) {
                for (DocumentSnapshot document : snapshot.getDocuments()) {
                    if (Boolean.TRUE.equals(document.get("saved"))) savedIds.add(document.getId());
                }
            }
            changed.run();
        });
        authListener = auth -> {
            if (session == generation && !isCurrentAccount()) {
                stop();
                changed.run();
            }
        };
        FirebaseAuth.getInstance().addAuthStateListener(authListener);
    }

    void stop() {
        generation++;
        if (subscription != null) subscription.remove();
        if (authListener != null) FirebaseAuth.getInstance().removeAuthStateListener(authListener);
        subscription = null;
        authListener = null;
        savedIds.clear();
        loaded = false;
        failed = false;
    }

    boolean isCurrentAccount() {
        return uid.equals(AccountStore.uid());
    }

    boolean ready() {
        return loaded && isCurrentAccount();
    }

    boolean unavailable() {
        return failed || !isCurrentAccount();
    }

    boolean contains(String auctionId) {
        return ready() && savedIds.contains(auctionId);
    }

    Task<Void> toggle(String auctionId) {
        if (!ready()) return Tasks.forException(new IllegalStateException("Your watchlist is unavailable."));
        return settings.document(auctionId).set(
                Collections.singletonMap("saved", !savedIds.contains(auctionId)), SetOptions.merge());
    }
}
