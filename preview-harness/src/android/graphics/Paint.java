package android.graphics;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
public class Paint {
    public static final int ANTI_ALIAS_FLAG=1;
    public static final int FILTER_BITMAP_FLAG=2;
    public enum Style {FILL,STROKE} public enum Cap {BUTT,ROUND,SQUARE} public enum Join {MITER,ROUND,BEVEL}
    int color=0xff000000, alpha=255;float width=1,size=12;Style style=Style.FILL;Cap cap=Cap.BUTT;Join join=Join.MITER;
    Typeface typeface=Typeface.create("sans-serif",0);
    Shader shader;
    public Shader setShader(Shader value){shader=value;return value;}
    public int getColor(){return color;}
    public Paint(int flags){}public Paint(){}
    public void setColor(int c){color=c;alpha=(c>>>24)&255;} public void setAlpha(int a){alpha=a;}
    public void setStyle(Style s){style=s;}public void setStrokeWidth(float w){width=w;}
    public void setStrokeCap(Cap c){cap=c;}public void setStrokeJoin(Join j){join=j;}
    public void setTypeface(Typeface t){typeface=t;}public void setTextSize(float s){size=s;}
    Font font(){return typeface.font.deriveFont(size);}
    /** -Dpreview.deviceAdvances=true measures like the head unit: Android 6 without SUBPIXEL_TEXT_FLAG rounds every glyph advance to a whole pixel. */
    private static final boolean DEVICE_ADVANCES=Boolean.getBoolean("preview.deviceAdvances");
    /**
     * Chinese glyphs, which the launcher's own font lacks, come from a system font, as Android takes them
     * from its fallback fonts. A Chinese glyph is one em wide in every such font, so the width is the same.
     */
    private static final Font FALLBACK=fallback();
    private static Font fallback(){
        for(String name:new String[]{"Microsoft YaHei","Noto Sans CJK SC","Noto Sans SC","SimHei","SimSun"}){
            Font found=new Font(name,Font.PLAIN,12);
            if(found.getFamily(java.util.Locale.ROOT).equalsIgnoreCase(name)&&found.canDisplay('\u4e2d'))return found;
        }
        return null;
    }
    private static boolean chinese(int point){
        return point>=0x2E80&&point<=0x9FFF||point>=0xFF00&&point<=0xFFEF;
    }
    /** A stretch of text drawn with one font. */
    static final class Run{final String text;final Font font;Run(String text,Font font){this.text=text;this.font=font;}}
    /** The text as runs: the paint's own font, and the fallback font for the Chinese it has no glyphs for. */
    java.util.ArrayList<Run> runs(String s){
        Font main=font();java.util.ArrayList<Run> runs=new java.util.ArrayList<Run>();
        boolean plain=true;
        for(int i=0;i<s.length()&&plain;i++)plain=!chinese(s.charAt(i));
        if(plain){runs.add(new Run(s,main));return runs;}
        if(FALLBACK==null)throw new IllegalStateException("The preview needs a system font with Chinese glyphs: "+s);
        Font other=FALLBACK.deriveFont(size);int start=0;boolean foreign=foreign(main,s.codePointAt(0));
        for(int i=0;i<s.length();){
            int point=s.codePointAt(i);boolean lacks=foreign(main,point);
            if(lacks!=foreign){runs.add(new Run(s.substring(start,i),foreign?other:main));start=i;foreign=lacks;}
            i+=Character.charCount(point);
        }
        runs.add(new Run(s.substring(start),foreign?other:main));
        return runs;
    }
    private static boolean foreign(Font main,int point){return chinese(point)&&!main.canDisplay(point);}
    public float measureText(String s){
        FontRenderContext context=new FontRenderContext(null,true,true);float total=0;
        for(Run run:runs(s)){
            if(!DEVICE_ADVANCES){total+=(float)run.font.getStringBounds(run.text,context).getWidth();continue;}
            java.awt.font.GlyphVector glyphs=run.font.createGlyphVector(context,run.text);
            for(int i=0;i<glyphs.getNumGlyphs();i++)total+=(float)Math.ceil(glyphs.getGlyphMetrics(i).getAdvanceX());
        }
        return total;
    }
    public void getTextBounds(String text, int start, int end, Rect result) {
        FontRenderContext context = new FontRenderContext(null, true, true);
        Rectangle2D bounds = null;
        double advance = 0;
        for (Run run : runs(text.substring(start, end))) {
            Rectangle2D part = run.font.createGlyphVector(context, run.text).getVisualBounds();
            if (advance != 0) part = new Rectangle2D.Double(part.getX() + advance, part.getY(), part.getWidth(), part.getHeight());
            bounds = bounds == null ? part : bounds.createUnion(part);
            advance += run.font.getStringBounds(run.text, context).getWidth();
        }
        result.left = (int) Math.floor(bounds.getMinX());
        result.top = (int) Math.floor(bounds.getMinY());
        result.right = (int) Math.ceil(bounds.getMaxX());
        result.bottom = (int) Math.ceil(bounds.getMaxY());
    }
}
