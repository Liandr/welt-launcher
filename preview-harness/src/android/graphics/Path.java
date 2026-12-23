package android.graphics;
public class Path {
    public enum Direction { CW,CCW }
    final java.awt.geom.Path2D.Float path=new java.awt.geom.Path2D.Float();
    public void reset(){path.reset();}public void moveTo(float x,float y){path.moveTo(x,y);}
    public void lineTo(float x,float y){path.lineTo(x,y);}public void close(){path.closePath();}
    public void cubicTo(float a,float b,float c,float d,float e,float f){path.curveTo(a,b,c,d,e,f);}
    public void addCircle(float x,float y,float r,Direction direction){path.append(new java.awt.geom.Ellipse2D.Float(x-r,y-r,r*2,r*2),false);}
    public void quadTo(float a,float b,float c,float d){path.quadTo(a,b,c,d);}
    public void addRoundRect(RectF r,float rx,float ry,Direction direction){path.append(new java.awt.geom.RoundRectangle2D.Float(r.left,r.top,r.width(),r.height(),rx*2,ry*2),false);}
}
