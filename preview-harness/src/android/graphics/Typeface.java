package android.graphics;
import java.awt.Font;
import java.io.File;
public class Typeface {
    public static final int NORMAL=0;
    final Font font;
    Typeface(Font f){font=f;}
    public static Typeface createFromAsset(android.content.res.AssetManager manager,String path){
        try{return new Typeface(Font.createFont(Font.TRUETYPE_FONT,new File(System.getProperty("preview.fonts"),new File(path).getName())));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    public static Typeface create(String family,int style){
        String weight=family.contains("medium")?"Medium":family.contains("light")?"Light":"Regular";
        try{return new Typeface(Font.createFont(Font.TRUETYPE_FONT,new File(System.getProperty("preview.fonts"),"Roboto-"+weight+".ttf")));}
        catch(Exception ignored){return new Typeface(new Font("SansSerif",Font.PLAIN,12));}
    }
}
