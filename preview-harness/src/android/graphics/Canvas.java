package android.graphics;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
public class Canvas {
    private Graphics2D graphics;private final BufferedImage image;
    private final ArrayDeque<Graphics2D> stack=new ArrayDeque<Graphics2D>();
    public final ArrayList<String> overflow=new ArrayList<String>();
    public static final class Segment {public final double x,y,right,bottom;public final int color;Segment(double x,double y,double right,double bottom,int color){this.x=x;this.y=y;this.right=right;this.bottom=bottom;this.color=color;}}
    public final ArrayList<Segment> segments=new ArrayList<Segment>();
    public static final class TextRecord {public final String text;public final double left,top,right,bottom;public final int color;public TextRecord(String text,Rectangle2D r,int color){this.text=text;left=r.getMinX();top=r.getMinY();right=r.getMaxX();bottom=r.getMaxY();this.color=color;}}
    public final ArrayList<TextRecord> texts=new ArrayList<TextRecord>();
    public static final class RoundRectRecord {public final double left,top,right,bottom;public final int color;public final boolean filled;RoundRectRecord(Rectangle2D r,Paint p){left=r.getMinX();top=r.getMinY();right=r.getMaxX();bottom=r.getMaxY();color=p.color;filled=p.style==Paint.Style.FILL;}}
    public final ArrayList<RoundRectRecord> roundRects=new ArrayList<RoundRectRecord>();
    public Canvas(BufferedImage i){image=i;graphics=i.createGraphics();configure(graphics);}
    public Canvas(Bitmap bitmap){this(bitmap.image);}
    private void configure(Graphics2D g){g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON);g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);}
    public int save(){stack.push(graphics);graphics=(Graphics2D)graphics.create();return stack.size();}
    public void restore(){graphics.dispose();graphics=stack.pop();}
    public void restoreToCount(int count){while(stack.size()>=count)restore();}
    public void scale(float x,float y){graphics.scale(x,y);}public void translate(float x,float y){graphics.translate(x,y);}public void rotate(float d,float x,float y){graphics.rotate(Math.toRadians(d),x,y);}
    public void scale(float x,float y,float pivotX,float pivotY){
        graphics.translate(pivotX,pivotY);
        graphics.scale(x,y);
        graphics.translate(-pivotX,-pivotY);
    }
    public boolean clipRect(RectF r){graphics.clip(new Rectangle2D.Float(r.left,r.top,r.width(),r.height()));return true;}
    public boolean clipRect(float l,float t,float r,float b){return clipRect(new RectF(l,t,r,b));}
    public void rotate(float degrees){graphics.rotate(Math.toRadians(degrees));}
    private void prepare(Paint p){if(p.shader!=null)graphics.setPaint(p.shader.paint);else graphics.setColor(new java.awt.Color((p.color&0xffffff)|(p.alpha<<24),true));graphics.setStroke(new BasicStroke(Math.max(.01f,p.width),p.cap==Paint.Cap.ROUND?BasicStroke.CAP_ROUND:p.cap==Paint.Cap.SQUARE?BasicStroke.CAP_SQUARE:BasicStroke.CAP_BUTT,p.join==Paint.Join.ROUND?BasicStroke.JOIN_ROUND:p.join==Paint.Join.BEVEL?BasicStroke.JOIN_BEVEL:BasicStroke.JOIN_MITER));}
    private void shape(Shape s,Paint p){prepare(p);if(p.style==Paint.Style.FILL)graphics.fill(s);else graphics.draw(s);}
    public void drawColor(int color){java.awt.Color old=graphics.getColor();AffineTransform transform=graphics.getTransform();graphics.setTransform(new AffineTransform());graphics.setColor(new java.awt.Color(color,true));graphics.fillRect(0,0,image.getWidth(),image.getHeight());graphics.setColor(old);graphics.setTransform(transform);}
    public void drawRoundRect(RectF r,float rx,float ry,Paint p){shape(new RoundRectangle2D.Float(r.left,r.top,r.width(),r.height(),rx*2,ry*2),p);roundRects.add(new RoundRectRecord(graphics.getTransform().createTransformedShape(new Rectangle2D.Float(r.left,r.top,r.width(),r.height())).getBounds2D(),p));}
    public void drawRoundRect(float l,float t,float r,float b,float rx,float ry,Paint p){drawRoundRect(new RectF(l,t,r,b),rx,ry,p);}
    public void drawRect(float a,float b,float c,float d,Paint p){shape(new Rectangle2D.Float(a,b,c-a,d-b),p);}
    public void drawRect(RectF r,Paint p){drawRect(r.left,r.top,r.right,r.bottom,p);}
    public void drawOval(RectF r,Paint p){shape(new Ellipse2D.Float(r.left,r.top,r.width(),r.height()),p);}
    public void drawCircle(float x,float y,float r,Paint p){shape(new Ellipse2D.Float(x-r,y-r,r*2,r*2),p);}
    public void drawLine(float a,float b,float c,float d,Paint p){prepare(p);graphics.draw(new Line2D.Float(a,b,c,d));Point2D from=graphics.getTransform().transform(new Point2D.Float(a,b),null),to=graphics.getTransform().transform(new Point2D.Float(c,d),null);segments.add(new Segment(from.getX(),from.getY(),to.getX(),to.getY(),p.color));}
    /** Every drawn path with its bounds on the image, so that tests can find icons by place, size and colour. */
    public static final class PathRecord {public final double left,top,right,bottom;public final int color;public final boolean filled;PathRecord(Rectangle2D b,int color,boolean filled){left=b.getMinX();top=b.getMinY();right=b.getMaxX();bottom=b.getMaxY();this.color=color;this.filled=filled;}}
    public final ArrayList<PathRecord> paths=new ArrayList<PathRecord>();
    public void drawPath(Path path,Paint p){shape(path.path,p);paths.add(new PathRecord(graphics.getTransform().createTransformedShape(path.path).getBounds2D(),p.shader!=null?0:p.color,p.style==Paint.Style.FILL));}
    public void drawArc(RectF r,float start,float sweep,boolean center,Paint p){shape(new Arc2D.Float(r.left,r.top,r.width(),r.height(),-start,-sweep,center?Arc2D.PIE:Arc2D.OPEN),p);}
    public void drawText(String s,float x,float y,Paint p){prepare(p);Rectangle2D bounds=p.font().getStringBounds(s,graphics.getFontRenderContext());java.util.ArrayList<Paint.Run> runs=p.runs(s);
        if(runs.size()==1&&runs.get(0).font.equals(p.font())){graphics.setFont(p.font());graphics.drawString(s,x,y);}
        else{
            // Chinese: each run with the font that has its glyphs, one after another; the line keeps the height of the paint's font.
            double advance=0;
            for(Paint.Run run:runs){graphics.setFont(run.font);graphics.drawString(run.text,(float)(x+advance),y);advance+=run.font.getStringBounds(run.text,graphics.getFontRenderContext()).getWidth();}
            bounds=new Rectangle2D.Double(bounds.getX(),bounds.getY(),advance,bounds.getHeight());
        }
        Rectangle2D screen=graphics.getTransform().createTransformedShape(new Rectangle2D.Double(x,y+bounds.getY(),bounds.getWidth(),bounds.getHeight())).getBounds2D();texts.add(new TextRecord(s,screen,p.color));if(screen.getMinX() < -.5 || screen.getMinY() < -.5 || screen.getMaxX() > image.getWidth()+.5 || screen.getMaxY() > image.getHeight()+.5)overflow.add(s+" "+screen);}
    /** Every drawn picture with its place on the image. */
    public static final class BitmapRecord {public final Bitmap bitmap;public final double left,top,right,bottom;BitmapRecord(Bitmap bitmap,Rectangle2D b){this.bitmap=bitmap;left=b.getMinX();top=b.getMinY();right=b.getMaxX();bottom=b.getMaxY();}}
    public final ArrayList<BitmapRecord> bitmaps=new ArrayList<BitmapRecord>();
    public void drawBitmap(Bitmap b,Object source,RectF dest,Paint p){bitmaps.add(new BitmapRecord(b,graphics.getTransform().createTransformedShape(new Rectangle2D.Float(dest.left,dest.top,dest.width(),dest.height())).getBounds2D()));AffineTransform transform=new AffineTransform();transform.translate(dest.left,dest.top);transform.scale(dest.width()/b.image.getWidth(),dest.height()/b.image.getHeight());Composite old=graphics.getComposite();if(p!=null&&p.alpha<255)graphics.setComposite(AlphaComposite.SrcOver.derive(p.alpha/255f));graphics.drawImage(b.image,transform,null);graphics.setComposite(old);}
    public boolean clipPath(Path path){graphics.clip(path.path);return true;}
}
