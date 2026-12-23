package android.widget;
import android.view.View;
import java.util.ArrayList;
public class FrameLayout extends View implements android.view.ViewParent {
    private final ArrayList<View> children=new ArrayList<View>();
    private boolean interceptDisallowed;
    public FrameLayout(android.content.Context c){super(c);}public void setClipChildren(boolean value){}
    public void addView(View v,LayoutParams p){children.add(v);v.setLayoutParams(p);v.setParentForPreview(this);}public void removeView(View v){children.remove(v);v.setParentForPreview(null);}
    public void requestDisallowInterceptTouchEvent(boolean value){interceptDisallowed=value;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(value);}
    public boolean isInterceptDisallowedForPreview(){return interceptDisallowed;}
    public boolean onInterceptTouchEvent(android.view.MotionEvent event){return false;}
    protected void onLayout(boolean change,int l,int t,int r,int b){for(View v:new ArrayList<View>(children)){
        LayoutParams p=v.getLayoutParams();
        int w=p.width<0?r-l:p.width,h=p.height<0?b-t:p.height;
        v.layout(p.leftMargin,p.topMargin,p.leftMargin+w,p.topMargin+h);
    }}
    public static class LayoutParams{public int width,height,leftMargin,topMargin;
        public LayoutParams(int w,int h){width=w;height=h;}
        public LayoutParams(int w,int h,int gravity){this(w,h);}
    }
}
