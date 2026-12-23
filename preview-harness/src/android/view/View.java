package android.view;
import android.content.Context;
public class View {
    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO=2;
    private final Context context;private int width,height,paddingBottom,left,top;private OnClickListener click;private OnLongClickListener longClick;private ViewParent parent;private boolean selected,enabled=true;private CharSequence description;
    public View(Context c){context=c;}public Context getContext(){return context;}public android.content.res.Resources getResources(){return context.getResources();}
    public void setImportantForAccessibility(int value){}public void setBackgroundColor(int c){}public void setBackground(android.graphics.drawable.Drawable d){}public void invalidate(){}public void requestLayout(){}
    public void postInvalidateDelayed(long delayMilliseconds){}
    public void setPadding(int a,int b,int c,int d){paddingBottom=d;}public int getPaddingBottom(){return paddingBottom;}
    public int getWidth(){return width;}public int getHeight(){return height;}
    public int getLeft(){return left;}public int getTop(){return top;}public int getRight(){return left+width;}public int getBottom(){return top+height;}
    public ViewParent getParent(){return parent;}public void setParentForPreview(ViewParent value){parent=value;}
    private android.widget.FrameLayout.LayoutParams layoutParams;
    public android.widget.FrameLayout.LayoutParams getLayoutParams(){return layoutParams;}
    public void setLayoutParams(android.widget.FrameLayout.LayoutParams params){layoutParams=params;}
    public void setSelected(boolean value){selected=value;}public boolean isSelected(){return selected;}
    public void setEnabled(boolean value){enabled=value;}public boolean isEnabled(){return enabled;}
    public void measure(int w,int h){onMeasure(w,h);}protected void onMeasure(int w,int h){width=MeasureSpec.getSize(w);height=MeasureSpec.getSize(h);}
    public void layout(int l,int t,int r,int b){int ow=width,oh=height;left=l;top=t;width=r-l;height=b-t;if(width!=ow||height!=oh)onSizeChanged(width,height,ow,oh);onLayout(true,l,t,r,b);}
    protected void onSizeChanged(int w,int h,int oldw,int oldh){}protected void onLayout(boolean c,int l,int t,int r,int b){}protected void onDraw(android.graphics.Canvas c){}
    public void setContentDescription(CharSequence text){description=text;}public CharSequence getContentDescription(){return description;}public void setOnClickListener(OnClickListener l){click=l;}public void setOnLongClickListener(OnLongClickListener l){longClick=l;}
    public boolean performClick(){if(click==null)return false;click.onClick(this);return true;}public boolean performLongClick(){return longClick!=null&&longClick.onLongClick(this);}
    public boolean onTouchEvent(MotionEvent event){return false;}public boolean dispatchTouchEvent(MotionEvent event){return onTouchEvent(event);}
    public interface OnClickListener{void onClick(View v);}public interface OnLongClickListener{boolean onLongClick(View v);}
    public static class MeasureSpec{public static final int EXACTLY=0x40000000,UNSPECIFIED=0;public static int getSize(int v){return v&0x3fffffff;}public static int getMode(int v){return v&0xc0000000;}public static int makeMeasureSpec(int s,int m){return s|m;}}
}
