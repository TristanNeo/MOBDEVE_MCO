package com.example.mobdeve_deckbid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.FirebaseFirestoreException;
import java.util.Locale;

final class SalePanel {
    private final Activity activity;
    private final String id, account;
    private final Button action, print, issue;
    private final TextView title, message, clock, codeView, error;
    private final EditText input;
    private AuctionItem sale;
    private String code;
    private boolean busy, fetchingCode, codeFailed, overdue;

    SalePanel(Activity activity, String id) {
        this.activity = activity;
        this.id = id;
        account = AccountStore.uid();
        title = activity.findViewById(R.id.transaction_title);
        message = activity.findViewById(R.id.transaction_message);
        clock = activity.findViewById(R.id.transaction_clock);
        codeView = activity.findViewById(R.id.transaction_code);
        error = activity.findViewById(R.id.transaction_error);
        input = activity.findViewById(R.id.transaction_input);
        action = activity.findViewById(R.id.transaction_action);
        print = activity.findViewById(R.id.transaction_print);
        issue = activity.findViewById(R.id.transaction_issue);
        if (android.os.Build.VERSION.SDK_INT >= 26) input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        action.setOnClickListener(v -> act());
        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            if (action.isShown() && action.isEnabled()) action.performClick();
            return true;
        });
        print.setOnClickListener(v -> {
            if (canShowCode() && code != null) PackageSlip.print(activity, id, SaleStore.displayCode(code));
        });
        issue.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setTitle("Report an issue?")
                .setMessage("Payment and the card transfer will stay on hold.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Report an issue", (dialog, which) -> {
                    if (!busy && issue.isShown()) submit(SaleStore.dispute(id), false);
                }).show());
    }

    void show(AuctionItem current) {
        if (sale == null) {
            AuctionStore.image(activity, activity.findViewById(R.id.transaction_art), current);
            ((TextView) activity.findViewById(R.id.transaction_card_name)).setText(current.name);
            ((TextView) activity.findViewById(R.id.transaction_card_set)).setText(
                    current.set.isEmpty() ? current.condition : current.set + " · " + current.condition);
            ((TextView) activity.findViewById(R.id.transaction_amount)).setText(AuctionStore.money(current.currentBid));
        }
        if (sale == null || !sale.salePhase.equals(current.salePhase)) {
            showError("");
            input.setError(null);
            input.setText("");
            if (input.hasFocus()) {
                ((InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE))
                        .hideSoftInputFromWindow(input.getWindowToken(), 0);
                input.clearFocus();
            }
        }
        sale = current;
        overdue = deadlinePassed();
        if (!canShowCode()) code = null;
        render();
        if (canShowCode() && code == null && !fetchingCode && !codeFailed) loadCode();
    }

    private boolean canShowCode() {
        return sale != null && sale.isOwned() && (SaleStore.HELD.equals(sale.salePhase)
                || (SaleStore.SHIPPED.equals(sale.salePhase) && !overdue));
    }

    private boolean deadlinePassed() {
        return SaleStore.SHIPPED.equals(sale.salePhase) && sale.shippedAt > 0
                && System.currentTimeMillis() >= sale.shippedAt + SaleStore.DAY;
    }

    void updateClock() {
        if (sale == null || !SaleStore.SHIPPED.equals(sale.salePhase)) return;
        boolean expired = deadlinePassed();
        if (expired != overdue) {
            overdue = expired;
            render();
        } else setClockText();
    }

    private void setClockText() {
        if (sale.shippedAt <= 0) { clock.setText("Syncing shipment…"); return; }
        if (overdue) { clock.setText("The 24-hour window has ended."); return; }
        long seconds = Math.max(0, (sale.shippedAt + SaleStore.DAY - System.currentTimeMillis() + 999) / 1000);
        clock.setText(String.format(Locale.US, "Automatic release in %02d:%02d:%02d",
                seconds / 3600, seconds / 60 % 60, seconds % 60));
    }

    private void render() {
        boolean seller = sale.isOwned();
        boolean shipped = SaleStore.SHIPPED.equals(sale.salePhase);
        boolean held = SaleStore.HELD.equals(sale.salePhase);
        boolean enterCode = shipped && !seller && !overdue;
        String heading, body, primary = "";
        switch (sale.salePhase) {
            case SaleStore.UNPAID:
                heading = seller ? "Waiting for payment" : "You won this card";
                body = seller ? "You can ship once the buyer pays." : "DeckBid will hold your payment until the card arrives.";
                if (!seller) primary = "Pay";
                break;
            case SaleStore.HELD:
                heading = seller ? "Prepare your shipment" : "Waiting for seller to ship";
                body = seller ? "Include this code in the package. Tap Ship Out when you send it."
                        : "Your payment is held. The seller will include a code in the package.";
                if (seller) primary = "Ship Out";
                break;
            case SaleStore.SHIPPED:
                heading = overdue ? "Finishing the transfer" : seller ? "Your card is on its way" : "Confirm delivery";
                body = overdue ? "DeckBid will release payment and transfer the card when you’re online."
                        : seller ? "Payment releases when the buyer confirms delivery or the timer ends."
                        : "Enter the code from your package to release payment.";
                if (enterCode) primary = "Confirm receipt";
                break;
            case SaleStore.DISPUTED:
                heading = "Issue reported";
                body = "Your issue was forwarded. Payment and the card transfer are on hold. You’ll be notified of an update.";
                break;
            case SaleStore.COMPLETE:
                heading = "Transaction complete";
                body = seller ? "Payment was released and the card was transferred to the buyer."
                        : "Payment was released. The card is in your Binder.";
                break;
            default:
                heading = "Transaction unavailable";
                body = "Reopen this sale to check its status.";
                break;
        }
        title.setText(heading);
        message.setText(body);
        input.setVisibility(enterCode ? View.VISIBLE : View.GONE);
        input.setEnabled(!busy);
        boolean parcel = canShowCode() && code != null;
        codeView.setVisibility(parcel ? View.VISIBLE : View.GONE);
        if (parcel) {
            codeView.setText(SaleStore.displayCode(code));
            codeView.setTextSize(code.length() == 5 ? 32 : 17);
            codeView.setLetterSpacing(code.length() == 5 ? 0.16f : 0f);
        } else codeView.setText("");
        if (canShowCode() && codeFailed) primary = "Load package code";
        action.setText(primary);
        action.setVisibility(primary.isEmpty() ? View.GONE : View.VISIBLE);
        action.setEnabled(!busy && (!canShowCode() || parcel || codeFailed) && !fetchingCode);
        print.setVisibility(parcel ? View.VISIBLE : View.GONE);
        print.setEnabled(!busy);
        issue.setVisibility(held || (shipped && !overdue && sale.shippedAt > 0) ? View.VISIBLE : View.GONE);
        issue.setEnabled(!busy);
        clock.setVisibility(shipped ? View.VISIBLE : View.GONE);
        if (shipped) setClockText();
    }

    private void act() {
        if (busy || sale == null) return;
        showError("");
        if (canShowCode() && codeFailed) { loadCode(); return; }
        switch (sale.salePhase) {
            case SaleStore.UNPAID:
                if (sale.isLeading()) submit(SaleStore.pay(id), false);
                break;
            case SaleStore.HELD:
                if (sale.isOwned() && code != null) submit(SaleStore.ship(id), false);
                break;
            case SaleStore.SHIPPED:
                if (!sale.isLeading() || overdue) return;
                String entered = SaleStore.normalizeCode(input.getText().toString());
                if (!SaleStore.acceptsPackageCode(entered)) { input.setError("Enter the code printed in your package."); return; }
                submit(SaleStore.complete(id, entered), true);
                break;
        }
    }

    private boolean validSession() {
        return !activity.isFinishing() && !activity.isDestroyed() && account.equals(AccountStore.uid());
    }

    private void loadCode() {
        fetchingCode = true;
        codeFailed = false;
        render();
        SaleStore.packageCode(id).addOnCompleteListener(result -> {
            if (!validSession()) return;
            fetchingCode = false;
            if (canShowCode()) {
                codeFailed = !result.isSuccessful();
                if (codeFailed) showError("Couldn’t load the package code. Try again when online.");
                else code = result.getResult();
            }
            render();
        });
    }

    private void submit(Task<Void> task, boolean confirming) {
        busy = true;
        render();
        task.addOnCompleteListener(result -> {
            if (!validSession()) return;
            busy = false;
            render();
            if (!result.isSuccessful()) {
                Exception e = result.getException();
                boolean denied = e instanceof FirebaseFirestoreException
                        && ((FirebaseFirestoreException) e).getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED;
                if (confirming && denied && input.isShown()) input.setError("Check the code on your package and try again.");
                else showError(denied ? "This action is unavailable. Check the sale status and deadline."
                        : "Couldn’t update this transaction. Check your connection and try again.");
            }
        });
    }

    private void showError(String text) {
        error.setText(text);
        error.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
