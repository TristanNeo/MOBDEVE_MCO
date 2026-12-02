package com.example.mobdeve_deckbid;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.print.pdf.PrintedPdfDocument;
import java.io.FileOutputStream;
import java.io.IOException;

final class PackageSlip extends PrintDocumentAdapter {
    private final Activity activity;
    private final String saleId, code;
    private PrintAttributes attributes;

    private PackageSlip(Activity activity, String saleId, String code) {
        this.activity = activity;
        this.saleId = saleId;
        this.code = code;
    }

    static void print(Activity activity, String id, String code) {
        PrintManager printer = (PrintManager) activity.getSystemService(Activity.PRINT_SERVICE);
        if (printer == null) {
            android.widget.Toast.makeText(activity, "Printing is unavailable on this device.", android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        printer.print("DeckBid package slip", new PackageSlip(activity, id, code), null);
    }

    @Override public void onLayout(PrintAttributes oldAttrs, PrintAttributes newAttrs, CancellationSignal signal,
                                   LayoutResultCallback callback, Bundle extras) {
        attributes = newAttrs;
        if (signal.isCanceled()) { callback.onLayoutCancelled(); return; }
        PrintDocumentInfo info = new PrintDocumentInfo.Builder("DeckBid-package.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(1).build();
        callback.onLayoutFinished(info, !newAttrs.equals(oldAttrs));
    }

    @Override public void onWrite(PageRange[] pages, ParcelFileDescriptor destination, CancellationSignal signal,
                                  WriteResultCallback callback) {
        if (signal.isCanceled()) { callback.onWriteCancelled(); return; }
        PrintedPdfDocument pdf = new PrintedPdfDocument(activity, attributes);
        try (FileOutputStream output = new FileOutputStream(destination.getFileDescriptor())) {
            PdfDocument.Page page = pdf.startPage(0);
            Canvas canvas = page.getCanvas();
            float width = pdf.getPageContentRect().width();
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(16);
            canvas.drawText("DeckBid package code", 0, 22, paint);
            paint.setTextSize(22);
            paint.setTextScaleX(Math.min(1f, width / paint.measureText(code)));
            canvas.drawText(code, 0, 62, paint);
            paint.setTextScaleX(1f);
            paint.setTextSize(10);
            paint.setTextScaleX(Math.min(1f, width / paint.measureText(saleId)));
            canvas.drawText(saleId, 0, 88, paint);
            pdf.finishPage(page);
            pdf.writeTo(output);
            if (signal.isCanceled()) callback.onWriteCancelled();
            else callback.onWriteFinished(new PageRange[]{new PageRange(0, 0)});
        } catch (IOException e) {
            callback.onWriteFailed("Could not write the package slip.");
        } finally {
            pdf.close();
        }
    }
}
