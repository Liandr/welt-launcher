package android.content.pm;

public class ApplicationInfo {
    public static final int FLAG_INSTALLED = 0x00800000;
    public int flags = FLAG_INSTALLED;
    public boolean enabled = true;
    public int icon;
    public String packageName;
}
