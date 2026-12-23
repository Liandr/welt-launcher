package android.content.pm;
public class PackageManager {
    public static final int GET_UNINSTALLED_PACKAGES = 0x00002000;
    public ApplicationInfo getApplicationInfo(String pkg, int flags) throws NameNotFoundException {
        return new ApplicationInfo();
    }
    public static final int MATCH_DEFAULT_ONLY=0x10000;
    public ResolveInfo resolveActivity(android.content.Intent intent,int flags){return null;}
    public PackageInfo getPackageInfo(String packageName,int flags)throws NameNotFoundException{throw new NameNotFoundException();}
    public static class NameNotFoundException extends Exception {}
    public android.graphics.drawable.Drawable getActivityIcon(android.content.ComponentName c) throws NameNotFoundException {
        return getActivityInfo(c, 0).loadIcon(this);
    }
    public android.graphics.drawable.Drawable getDefaultActivityIcon() { return new PreviewIcon("android"); }
    public android.graphics.drawable.Drawable getDrawable(String packageName, int id, ApplicationInfo appInfo) {
        return id == 0 ? null : new PreviewIcon(packageName);
    }
    public ActivityInfo getActivityInfo(android.content.ComponentName c,int flags) throws NameNotFoundException {
        String pkg=c.getPackageName(),label=pkg.endsWith("maps")?"Карты":pkg.endsWith("music")?"Музыка":pkg.endsWith("settings")?"Настройки":pkg.endsWith("radio")?"Радио":pkg.endsWith("camera")?"Камера":pkg.endsWith("navigation")?"Навигация и маршруты":"Preview";
        return new ActivityInfo(pkg, label, new PreviewIcon(pkg));
    }
    private static final class PreviewIcon extends android.graphics.drawable.Drawable {
        final int color;PreviewIcon(String packageName){color=0xff577a91|((packageName.hashCode()&15)<<16);}
        public void draw(android.graphics.Canvas canvas){android.graphics.Paint paint=new android.graphics.Paint(3);paint.setColor(color);canvas.drawRoundRect(new android.graphics.RectF(left,top,right,bottom),12,12,paint);paint.setColor(0xffeaf2f7);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(3);canvas.drawCircle((left+right)*.5f,(top+bottom)*.5f,(right-left)*.22f,paint);}
    }
}
