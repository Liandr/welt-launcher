package android.content.pm;
import android.graphics.drawable.Drawable;

public class ActivityInfo {
    public String packageName;
    public ApplicationInfo applicationInfo = new ApplicationInfo();
    public int icon;
    private final String label;
    private final Drawable drawable;

    public ActivityInfo() { this(null, "Preview", null); }
    public ActivityInfo(String packageName, String label, Drawable icon) {
        this.packageName = packageName;
        this.applicationInfo.packageName = packageName;
        this.label = label;
        this.drawable = icon;
    }
    public CharSequence loadLabel(PackageManager pm) { return label; }
    public int getIconResource() { return icon == 0 ? applicationInfo.icon : icon; }
    public Drawable loadIcon(PackageManager pm) { return drawable; }
}
