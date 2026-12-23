package com.welt.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Installed app rows with an optional action to clear an assigned slot. */
final class AppPickerAdapter extends BaseAdapter {
    private final Context context;
    private final PackageManager packages;
    private final List<ResolveInfo> apps;
    private final Drawable clearIcon;
    private final boolean compact, canClear;
    private final LruCache<String, Drawable> icons = new LruCache<String, Drawable>(48);

    AppPickerAdapter(Context context, List<ResolveInfo> apps) {
        this(context, apps, false, true);
    }

    AppPickerAdapter(Context context, List<ResolveInfo> apps, boolean compact, boolean canClear) {
        this.context = context;
        this.packages = context.getPackageManager();
        this.apps = new ArrayList<ResolveInfo>(apps);
        this.compact = compact;
        this.canClear = canClear;
        clearIcon = context.getResources().getDrawable(android.R.drawable.ic_menu_delete,
                context.getTheme()).mutate();
        clearIcon.setTint(compact ? V2Dialogs.MUTED : 0xff8c9eaf);
    }

    @Override public int getCount() { return apps.size() + (canClear ? 1 : 0); }
    @Override public ResolveInfo getItem(int position) {
        if (!canClear) return apps.get(position);
        return position == 0 ? null : apps.get(position - 1);
    }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        Holder holder;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(compact ? 58 : 80));
            row.setPadding(dp(compact ? 4 : 20), dp(compact ? 7 : 12), dp(20), dp(compact ? 7 : 12));
            row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            ImageView icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int iconSize = dp(compact ? 40 : 48);
            LinearLayout.LayoutParams iconLayout = new LinearLayout.LayoutParams(iconSize, iconSize);
            iconLayout.setMarginEnd(dp(18));
            row.addView(icon, iconLayout);

            LinearLayout text = new LinearLayout(context);
            text.setOrientation(LinearLayout.VERTICAL);
            TextView title = new TextView(context);
            title.setTextAppearance(context, android.R.style.TextAppearance_Material_Body1);
            title.setTextSize(compact ? 20 : 18);
            title.setTextColor(compact ? V2Dialogs.INK : 0xffeff6fc);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView subtitle = new TextView(context);
            subtitle.setTextAppearance(context, android.R.style.TextAppearance_Material_Caption);
            subtitle.setTextSize(13);
            subtitle.setTextColor(0xff8c9eaf);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            if (compact) subtitle.setVisibility(View.GONE);
            LinearLayout.LayoutParams subtitleLayout = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subtitleLayout.topMargin = dp(3);
            text.addView(subtitle, subtitleLayout);
            row.addView(text, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            holder = new Holder(icon, title, subtitle);
            row.setTag(holder);
            convertView = row;
        } else {
            holder = (Holder) convertView.getTag();
        }

        ResolveInfo app = getItem(position);
        if (app == null) {
            holder.icon.setImageDrawable(clearIcon);
            holder.icon.setPadding(dp(6), dp(6), dp(6), dp(6));
            holder.title.setText(Lang.t("Очистить ячейку"));
            holder.subtitle.setText(Lang.t("Убрать приложение из этой ячейки"));
        } else {
            CharSequence label = app.loadLabel(packages);
            holder.title.setText(label == null || label.length() == 0
                    ? app.activityInfo.packageName : label);
            holder.subtitle.setText(app.activityInfo.packageName);
            holder.icon.setPadding(0, 0, 0, 0);
            holder.icon.setImageDrawable(icon(app));
        }
        return convertView;
    }

    private Drawable icon(ResolveInfo app) {
        String key = new ComponentName(app.activityInfo.packageName,
                app.activityInfo.name).flattenToString();
        Drawable icon = icons.get(key);
        if (icon == null) {
            try { icon = app.loadIcon(packages); }
            catch (RuntimeException unavailable) { icon = packages.getDefaultActivityIcon(); }
            if (icon == null) icon = packages.getDefaultActivityIcon();
            icons.put(key, icon);
        }
        return icon;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static final class Holder {
        final ImageView icon;
        final TextView title, subtitle;
        Holder(ImageView icon, TextView title, TextView subtitle) {
            this.icon = icon;
            this.title = title;
            this.subtitle = subtitle;
        }
    }
}
