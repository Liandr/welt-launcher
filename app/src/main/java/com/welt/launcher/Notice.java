package com.welt.launcher;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

/**
 * A passing message over the screen, shown whole.
 *
 * The CQ1301 firmware draws a system toast in a plate of fixed height with two lines of 36-point text and cuts the
 * rest with an ellipsis, which is about 55 letters. The launcher's messages are longer than that, so each one comes
 * with a plate of its own that grows with the text.
 */
final class Notice {
    /** A text up to this length is read in the short time; a longer one stays for the long time. */
    static final int SHORT_TEXT = 40;
    private static final int TEXT_SP = 28, WIDEST_DP = 900, SIDE_DP = 48;

    private Notice() { }

    static void show(Context context, CharSequence text) {
        if (context == null || text == null || text.length() == 0) return;
        Toast toast = Toast.makeText(context, text, text.length() > SHORT_TEXT ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        toast.setView(plate(context, text));
        toast.show();
    }

    /** The whole message on a plate in the launcher's colours, as wide as the text needs and the screen allows. */
    static TextView plate(Context context, CharSequence text) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        float dp = metrics.density;
        TextView view = new TextView(context);
        view.setId(android.R.id.message);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        view.setTextColor(V2Dialogs.INK);
        view.setGravity(Gravity.CENTER);
        view.setLineSpacing(0f, 1.15f);
        view.setMaxWidth(Math.round(Math.min(WIDEST_DP * dp, metrics.widthPixels - 2 * SIDE_DP * dp)));
        int side = Math.round(36 * dp), edge = Math.round(22 * dp);
        view.setPadding(side, edge, side, edge);
        GradientDrawable back = new GradientDrawable();
        back.setColor(V2Dialogs.PANEL);
        back.setCornerRadius(24 * dp);
        back.setStroke(Math.max(1, Math.round(dp)), V2Dialogs.LINE);
        view.setBackground(back);
        return view;
    }
}
