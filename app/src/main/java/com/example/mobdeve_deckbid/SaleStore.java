package com.example.mobdeve_deckbid;

import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class SaleStore {
    static final long DAY = 24L * 60 * 60 * 1000;
    static final String UNPAID = "unpaid", HELD = "held", SHIPPED = "shipped",
            DISPUTED = "disputed", COMPLETE = "complete";
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private static DocumentReference auction(String id) {
        return FirebaseFirestore.getInstance().collection("auctions").document(id);
    }

    private static DocumentReference binder(String uid, String id) {
        return FirebaseFirestore.getInstance().collection("users").document(uid).collection("binder").document(id);
    }

    private static DocumentReference parcel(DocumentReference ref) {
        return ref.collection("private").document("package");
    }

    private static String winner(DocumentSnapshot a) {
        List<?> bids = (List<?>) a.get("history");
        if (bids == null || bids.isEmpty()) throw new IllegalStateException("This auction has no winner.");
        return (String) ((Map<?, ?>) bids.get(0)).get("uid");
    }

    private static void require(boolean allowed, String message) {
        if (!allowed) throw new IllegalStateException(message);
    }

    private static void session(String uid) {
        require(uid != null && uid.equals(AccountStore.uid()), "Sign in again to continue.");
    }

    static Task<Void> pay(String id) {
        String uid = AccountStore.uid();
        DocumentReference ref = auction(id);
        return FirebaseFirestore.getInstance().runTransaction(tx -> {
            session(uid);
            DocumentSnapshot a = tx.get(ref);
            require(uid.equals(winner(a)), "Only the winning buyer can pay.");
            require(!a.contains("salePhase"), "Payment has already been recorded.");
            tx.update(ref, "salePhase", HELD, "payment", "held", "heldAmount", a.getLong("current"),
                    "paidAt", FieldValue.serverTimestamp());
            return null;
        });
    }

    static Task<String> packageCode(String id) {
        String uid = AccountStore.uid();
        DocumentReference ref = auction(id);
        return FirebaseFirestore.getInstance().runTransaction(tx -> {
            session(uid);
            DocumentSnapshot a = tx.get(ref);
            require(uid.equals(a.getString("ownerUid")), "Only the seller can open the package code.");
            String phase = a.getString("salePhase");
            require(HELD.equals(phase) || SHIPPED.equals(phase), "The package code is unavailable.");
            DocumentReference secret = parcel(ref);
            DocumentSnapshot existing = tx.get(secret);
            if (existing.exists()) return existing.getString("code");
            require(HELD.equals(phase), "The package code is unavailable.");
            StringBuilder code = new StringBuilder(5);
            for (int i = 0; i < 5; i++) code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            tx.set(secret, Collections.singletonMap("code", code.toString()));
            return code.toString();
        });
    }

    static Task<Void> ship(String id) {
        String uid = AccountStore.uid();
        DocumentReference ref = auction(id);
        return FirebaseFirestore.getInstance().runTransaction(tx -> {
            session(uid);
            DocumentSnapshot a = tx.get(ref);
            require(uid.equals(a.getString("ownerUid")) && HELD.equals(a.getString("salePhase")),
                    "Shipment is unavailable for this sale.");
            tx.update(ref, "salePhase", SHIPPED, "shippedAt", FieldValue.serverTimestamp(),
                    "autoSettleFor", Arrays.asList(uid, winner(a)));
            return null;
        });
    }

    static Task<Void> dispute(String id) {
        String uid = AccountStore.uid();
        DocumentReference ref = auction(id);
        return FirebaseFirestore.getInstance().runTransaction(tx -> {
            session(uid);
            DocumentSnapshot a = tx.get(ref);
            require(uid.equals(a.getString("ownerUid")) || uid.equals(winner(a)), "This sale belongs to another account.");
            String phase = a.getString("salePhase");
            require(HELD.equals(phase) || SHIPPED.equals(phase), "This sale can no longer be disputed.");
            tx.update(ref, "salePhase", DISPUTED, "disputedAt", FieldValue.serverTimestamp(),
                    "disputedBy", uid, "autoSettleFor", FieldValue.delete());
            return null;
        });
    }

    // Both callers use the same transaction. The purchase ID is stable across retries and devices.
    static Task<Void> complete(String id, String enteredCode) {
        String uid = AccountStore.uid();
        DocumentReference ref = auction(id);
        return FirebaseFirestore.getInstance().runTransaction(tx -> {
            session(uid);
            DocumentSnapshot a = tx.get(ref);
            String seller = a.getString("ownerUid"), buyer = winner(a);
            require(uid.equals(buyer) || uid.equals(seller), "This sale belongs to another account.");
            String phase = a.getString("salePhase");
            if (COMPLETE.equals(phase)) return null;
            if (enteredCode == null && !SHIPPED.equals(phase)) return null;
            require(SHIPPED.equals(phase), "Receipt confirmation is unavailable for this sale.");
            if (enteredCode != null) {
                require(uid.equals(buyer), "Only the buyer can confirm receipt.");
                tx.set(parcel(ref), Collections.singletonMap("receivedCode", enteredCode));
            }
            Map<String, Object> card = new HashMap<>();
            for (String key : Arrays.asList("name", "set", "game", "condition", "photo", "catalogId")) {
                card.put(key, a.getString(key));
            }
            card.put("sourceAuctionId", id);
            card.put("auctionId", "");
            tx.delete(binder(seller, a.getString("binderId")));
            tx.set(binder(buyer, "won_" + id), card);
            tx.update(ref, "salePhase", COMPLETE, "payment", "released", "completedAt", FieldValue.serverTimestamp(),
                    "completion", enteredCode == null ? "timeout" : "receipt", "autoSettleFor", FieldValue.delete());
            return null;
        });
    }

    static String normalizeCode(String input) {
        return input.trim().replace("-", "").replace(" ", "").toUpperCase(java.util.Locale.ROOT);
    }

    static boolean acceptsPackageCode(String code) {
        return code.matches("[A-Z]{5}") || code.matches("[A-HJ-NP-Z2-9]{16}");
    }

    static String displayCode(String code) {
        if (code.length() != 16) return code;
        return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12) + "-" + code.substring(12);
    }
}
