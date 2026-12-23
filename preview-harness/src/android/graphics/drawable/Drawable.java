package android.graphics.drawable;
import android.graphics.Rect;
public class Drawable {protected int left,top,right,bottom;public void setBounds(int a,int b,int c,int d){left=a;top=b;right=c;bottom=d;}public float previewCenterX(){return(left+right)*.5f;}public float previewCenterY(){return(top+bottom)*.5f;}public void draw(android.graphics.Canvas c){}
    public Rect copyBounds(){return new Rect(left,top,right,bottom);}
    public void setBounds(Rect bounds){setBounds(bounds.left,bounds.top,bounds.right,bounds.bottom);}
}
