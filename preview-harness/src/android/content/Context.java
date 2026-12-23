package android.content;
public class Context {
    public String getPackageName(){return "com.welt.launcher";}
    public android.content.res.Resources getResources(){return new android.content.res.Resources();}
    public android.content.res.AssetManager getAssets(){return new android.content.res.AssetManager();}
    public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}
    public ContentResolver getContentResolver(){return null;}
    public static final int MODE_PRIVATE=0;
    public SharedPreferences getSharedPreferences(String name,int mode){throw new UnsupportedOperationException("The previews keep their settings in their own Preferences");}
}
