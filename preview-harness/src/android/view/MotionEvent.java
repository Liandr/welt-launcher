package android.view;

/** Single-pointer desktop event adapter; real gesture policy remains in DashboardView. */
public final class MotionEvent {
    public static final int ACTION_DOWN=0, ACTION_UP=1, ACTION_MOVE=2, ACTION_CANCEL=3;
    public static final int ACTION_MASK=255;
    private final long downTime, eventTime;
    private int action;
    private float x,y;
    private MotionEvent(long down,long time,int action,float x,float y){this.downTime=down;this.eventTime=time;this.action=action;this.x=x;this.y=y;}
    public static MotionEvent obtain(long down,long time,int action,float x,float y,int meta){return new MotionEvent(down,time,action,x,y);}
    public static MotionEvent obtain(MotionEvent other){return new MotionEvent(other.downTime,other.eventTime,other.action,other.x,other.y);}
    public int getAction(){return action;}public int getActionMasked(){return action&ACTION_MASK;}public int getActionIndex(){return 0;}
    public float getX(){return x;}public float getY(){return y;}public float getX(int pointer){return x;}public float getY(int pointer){return y;}
    public int getPointerCount(){return 1;}public int getPointerId(int index){return 0;}public int findPointerIndex(int id){return id==0?0:-1;}
    public long getDownTime(){return downTime;}public long getEventTime(){return eventTime;}
    public void setAction(int action){this.action=action;}public void offsetLocation(float dx,float dy){x+=dx;y+=dy;}public void recycle(){}
}
