package com.welt.launcher;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import com.welt.launcher.vehicle.*;
import com.welt.launcher.media.MediaState;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.*;
import java.util.HashMap;
import java.util.ArrayList;
import javax.imageio.ImageIO;

/** Runs the production drawing and interaction callbacks. Fixtures never enter the APK. */
public final class PreviewMain {
    private static int assertions;
    private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    private static Object field(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    static android.view.View findTarget(DashboardView view,String action)throws Exception{
        for(Object t:(ArrayList<?>)field(view,"targets"))if(action.equals(field(t,"action")))return (android.view.View)field(t,"button");
        return null;
    }
    static android.view.View target(DashboardView view,String action)throws Exception{
        android.view.View result=findTarget(view,action);
        if(result!=null)return result;
        throw new AssertionError("Missing target "+action);
    }
    private static int controlTargets(DashboardView view)throws Exception{int count=0;for(Object t:(ArrayList<?>)field(view,"targets"))if(((String)field(t,"action")).startsWith("control:"))count++;return count;}
    private static int page(DashboardView view)throws Exception{return (Integer)field(view,"detailPage");}
    private static int detailCount(DashboardView view)throws Exception{return ((VehicleState)field(view,"state")).equipment.hasTpms?4:3;}
    private static int controlsPage(DashboardView view)throws Exception{return detailCount(view)-1;}
    private static int tripPage(DashboardView view)throws Exception{return (Integer)field(view,"tripPage");}
    private static int batteryMetric(DashboardView view)throws Exception{return (Integer)field(view,"metric");}
    private static void selectBattery(DashboardView view,int desired)throws Exception{for(int i=0;i<5&&batteryMetric(view)!=desired;i++)target(view,"battery").performClick();check(batteryMetric(view)==desired,"Battery metric "+desired+" is reachable");}
    private static boolean knownEnergy(VehicleState state){return state.batteryChargeKwh!=null&&!state.batteryChargeKwh.isNaN()&&!state.batteryChargeKwh.isInfinite()&&state.batteryChargeKwh>=0;}
    private static boolean hasText(Canvas canvas,String text){for(Canvas.TextRecord drawn:canvas.texts)if(drawn.text.equals(text))return true;return false;}
    private static boolean hasBatteryText(DashboardView view,Canvas canvas,String text)throws Exception{RectF battery=(RectF)field(view,"battery");float scale=view.getWidth()/1080f;for(Canvas.TextRecord drawn:canvas.texts)if(drawn.text.equals(text)&&drawn.top>=battery.top*scale&&drawn.bottom<=battery.bottom*scale&&drawn.left>=battery.left*scale&&drawn.right<=battery.right*scale)return true;return false;}
    private static boolean hasBatteryTextContaining(DashboardView view,Canvas canvas,String text)throws Exception{RectF battery=(RectF)field(view,"battery");float scale=view.getWidth()/1080f;for(Canvas.TextRecord drawn:canvas.texts)if(drawn.text.contains(text)&&drawn.top>=battery.top*scale&&drawn.bottom<=battery.bottom*scale&&drawn.left>=battery.left*scale&&drawn.right<=battery.right*scale)return true;return false;}
    private static void callbacks(DashboardView view,Preferences prefs,ArrayList<String> actions)throws Exception{
        selectBattery(view,1);check(batteryMetric(view)==1,"Primary battery metric is charge");
        int[] cycle=knownEnergy((VehicleState)field(view,"state"))?new int[]{3,2,0,1}:new int[]{3,2,1};
        for(int expected:cycle){target(view,"battery").performClick();check(batteryMetric(view)==expected,"Battery cycles to metric "+expected);check(prefs.getInt("battery_metric",-1)==expected,"Battery preference persists metric "+expected);}
        target(view,"speed").performClick();check((Boolean)field(view,"maxSpeed"),"Speed maximum toggle");
        target(view,"speed").performClick();check(!(Boolean)field(view,"maxSpeed"),"Speed current toggle");
        for(int expected:new int[]{50,100,10}){target(view,"window").performClick();check(prefs.getInt("window_km",10)==expected,"Consumption window cycle");}
        check(target(view,"battery").performLongClick(),"Battery long consumed");check(actions.get(actions.size()-1).equals("energy"),"Battery opens energy action");
        target(view,"range-settings").performClick();check(actions.get(actions.size()-1).equals("range-settings"),"Range row opens its dedicated settings action");
        target(view,"range-settings").performLongClick();check(actions.get(actions.size()-1).equals("energy"),"Range long press preserves the energy shortcut");
        for(String name:new String[]{"bluetooth","previous","play","next","settings","app:0","app:5"}){target(view,name).performClick();check(actions.get(actions.size()-1).equals(name),"Click "+name);}
        target(view,"vehicle_details").performClick();check(page(view)==2,"Compact vehicle opens tyre details");
        check(target(view,"vehicle_details").performLongClick(),"Vehicle long click consumed");check(actions.get(actions.size()-1).equals("diagnostics"),"Vehicle long click opens source diagnostics");
        target(view,"bluetooth").performLongClick();check(actions.get(actions.size()-1).equals("pairing"),"Bluetooth opens pairing action");
        target(view,"app:0").performLongClick();check(actions.get(actions.size()-1).equals("edit:0"),"App opens slot editor action");
        int pages=detailCount(view);
        for(int i=0;i<pages;i++){target(view,"detail:"+i).performClick();check(page(view)==i,"Tab selects detail page "+i);check(target(view,"detail:"+i).isSelected(),"Selected tab exposes native selected state "+i);}
        target(view,"detail_next").performClick();check(page(view)==0,"Next cycles from controls to consumption");
        target(view,"detail_previous").performClick();check(page(view)==pages-1,"Previous wraps from consumption to controls");
        target(view,"detail:0").performClick();
        float scale=view.getWidth()/1080f;
        int count=((ArrayList<?>)field(view,"targets")).size();
        view.layout(0,0,view.getWidth(),view.getHeight());
        check(((ArrayList<?>)field(view,"targets")).size()==count,"Relayout does not duplicate targets");
        for(Object t:(ArrayList<?>)field(view,"targets")){
            RectF r=(RectF)field(t,"bounds");android.view.View button=(android.view.View)field(t,"button");String name=(String)field(t,"action");
            check(r.left>=0&&r.top>=0&&r.right*scale<=view.getWidth()+1&&r.bottom*scale<=view.getHeight()+1,"Target inside canvas: "+name);
            check(button.getWidth()>0&&button.getHeight()>0&&button.getLeft()>=0&&button.getTop()>=0&&button.getRight()<=view.getWidth()+1&&button.getBottom()<=view.getHeight()+1,"Actual button layout inside canvas: "+name);
        }
    }
    private static MotionEvent event(int action,float x,float y,long time){return MotionEvent.obtain(0,time,action,x,y,0);}
    private static void swipes(DashboardView view,FrameLayout parent)throws Exception{
        RectF details=(RectF)field(view,"details");float s=view.getWidth()/1080f;
        float x=(details.right-80)*s,y=(details.top+details.height()*.55f)*s,dx=details.width()*.40f*s;
        target(view,"detail:0").performClick();parent.requestDisallowInterceptTouchEvent(false);
        MotionEvent down=event(MotionEvent.ACTION_DOWN,x,y,0);
        check(!view.onInterceptTouchEvent(down),"Down inside chart waits for direction");
        check(parent.isInterceptDisallowedForPreview(),"Chart down preserves horizontal gesture before parent can steal it");
        check(view.onTouchEvent(down),"Chart receives initial touch");
        MotionEvent move=event(MotionEvent.ACTION_MOVE,x-dx,y+2,100);
        check(view.onInterceptTouchEvent(move),"Horizontal movement intercepted for detail paging");
        check(parent.isInterceptDisallowedForPreview(),"Horizontal paging locks parent scrolling");
        view.onTouchEvent(move);view.onTouchEvent(event(MotionEvent.ACTION_UP,x-dx,y+2,200));
        check(page(view)==1,"Swipe left selects battery temperature");
        check(!parent.isInterceptDisallowedForPreview(),"Swipe completion releases parent scrolling");
        down=event(MotionEvent.ACTION_DOWN,x-dx,y,300);view.onInterceptTouchEvent(down);view.onTouchEvent(down);
        move=event(MotionEvent.ACTION_MOVE,x,y,400);check(view.onInterceptTouchEvent(move),"Opposite horizontal movement intercepted");view.onTouchEvent(move);
        view.onTouchEvent(event(MotionEvent.ACTION_UP,x,y,500));check(page(view)==0,"Swipe right selects consumption");
        parent.requestDisallowInterceptTouchEvent(false);
        down=event(MotionEvent.ACTION_DOWN,x,y,600);view.onInterceptTouchEvent(down);view.onTouchEvent(down);
        move=event(MotionEvent.ACTION_MOVE,x-3,y+100*s,700);
        check(!view.onInterceptTouchEvent(move),"Vertical gesture passes to scrolling parent");
        check(!parent.isInterceptDisallowedForPreview(),"Vertical gesture does not lock parent scrolling");
        view.onTouchEvent(move);view.onTouchEvent(event(MotionEvent.ACTION_UP,x-3,y+100*s,800));
        check(page(view)==0,"Vertical gesture does not change page");
        down=event(MotionEvent.ACTION_DOWN,x,y,900);view.onInterceptTouchEvent(down);view.onTouchEvent(down);
        move=event(MotionEvent.ACTION_MOVE,x-dx,y,1000);view.onInterceptTouchEvent(move);view.onTouchEvent(move);
        view.onTouchEvent(event(MotionEvent.ACTION_CANCEL,x-dx,y,1100));check(page(view)==0,"Cancelled swipe does not change page");
        check(!parent.isInterceptDisallowedForPreview(),"Cancelled swipe releases parent scrolling");
        down=event(MotionEvent.ACTION_DOWN,x,y,1120);view.onInterceptTouchEvent(down);view.onTouchEvent(down);
        move=event(MotionEvent.ACTION_MOVE,x-20*s,y,1140);view.onInterceptTouchEvent(move);view.onTouchEvent(move);
        view.onTouchEvent(event(MotionEvent.ACTION_UP,x-20*s,y,1160));check(page(view)==0,"Short horizontal drag does not turn the page");
        parent.requestDisallowInterceptTouchEvent(false);
        down=event(MotionEvent.ACTION_DOWN,40*s,220*s,1200);check(!view.onInterceptTouchEvent(down),"Touch outside details is not intercepted");
        move=event(MotionEvent.ACTION_MOVE,400*s,220*s,1300);check(!view.onInterceptTouchEvent(move),"Horizontal movement outside details does not capture page");
        view.onTouchEvent(event(MotionEvent.ACTION_CANCEL,400*s,220*s,1400));
    }
    private static void capabilityGating(DashboardView view)throws Exception{
        VehicleState original=(VehicleState)field(view,"state");
        java.util.Map<String,Integer> values=new HashMap<String,Integer>(original.equipment.values);values.put("car_tpms",0);
        Constructor<Equipment> constructor=Equipment.class.getDeclaredConstructor(java.util.Map.class,String.class);constructor.setAccessible(true);
        VehicleState withoutTpms=new VehicleState();withoutTpms.equipment=constructor.newInstance(values,"QA no-TPMS fixture");
        target(view,"detail:2").performClick();check(page(view)==2,"Tyres page active before capability update");
        view.setVehicle(withoutTpms);view.layout(0,0,view.getWidth(),view.getHeight());
        check(page(view)==0,"Removing TPMS resets out-of-range selected page");
        int tabs=0;boolean tyreTarget=false;
        for(Object t:(ArrayList<?>)field(view,"targets")){String action=(String)field(t,"action");if(action.startsWith("detail:")){tabs++;CharSequence description=((android.view.View)field(t,"button")).getContentDescription();if(description!=null&&description.toString().contains("Шины"))tyreTarget=true;}}
        check(tabs==3&&!tyreTarget,"Absent TPMS leaves consumption, battery and controls without a tyre tab");
        target(view,"detail_next").performClick();check(page(view)==1,"Three-page carousel advances to battery");
        target(view,"vehicle_details").performClick();check(page(view)==0,"Compact vehicle falls back to consumption when TPMS absent");
        target(view,"detail_next").performClick();
        target(view,"detail_next").performClick();check(page(view)==2,"Three-page carousel includes controls");
        target(view,"detail_next").performClick();check(page(view)==0,"Three-page carousel wraps correctly");
        view.setVehicle(original);view.layout(0,0,view.getWidth(),view.getHeight());
        check(target(view,"detail:2")!=null&&target(view,"detail:3")!=null,"Live TPMS capability restores four tabs including tyres");
        target(view,"detail:3").performClick();view.setVehicle(withoutTpms);view.layout(0,0,view.getWidth(),view.getHeight());
        check(page(view)==2,"Controls selection survives removal of the earlier tyre tab");
        view.setVehicle(original);view.layout(0,0,view.getWidth(),view.getHeight());
        check(page(view)==3,"Controls selection survives restoration of the earlier tyre tab");
        target(view,"detail:0").performClick();
    }
    private static void tripControls(DashboardView view,FrameLayout parent)throws Exception{
        while(tripPage(view)!=0)target(view,"trip_previous").performClick();
        target(view,"detail:1").performClick();
        for(int expected:new int[]{1,2,3,0}){target(view,"trip_next").performClick();check(tripPage(view)==expected,"Trip next selects page "+expected);check(page(view)==1,"Trip button preserves detail page");check(prefsOf(view).getInt("trip_page",-1)==expected,"Trip selection is persisted");}
        target(view,"trip_previous").performClick();check(tripPage(view)==3,"Trip previous wraps to Trip B");
        target(view,"trip_cycle").performClick();check(tripPage(view)==0,"Trip hero cycles to current ignition trip");
        RectF trip=(RectF)field(view,"trip");float scale=view.getWidth()/1080f;
        float x=(trip.right-50)*scale,y=(trip.top+110)*scale,dx=trip.width()*.55f*scale;
        parent.requestDisallowInterceptTouchEvent(false);
        MotionEvent down=event(MotionEvent.ACTION_DOWN,x,y,2000);check(!view.onInterceptTouchEvent(down),"Trip touch waits for swipe direction");
        check(parent.isInterceptDisallowedForPreview(),"Trip down protects swipe from scrolling parent");check(view.onTouchEvent(down),"Trip hero receives swipe");
        MotionEvent move=event(MotionEvent.ACTION_MOVE,x-dx,y,2100);check(view.onInterceptTouchEvent(move),"Trip horizontal swipe intercepted");view.onTouchEvent(move);
        view.onTouchEvent(event(MotionEvent.ACTION_UP,x-dx,y,2200));check(tripPage(view)==1,"Trip left swipe selects odometer");check(page(view)==1,"Trip swipe preserves detail carousel");
        check(!parent.isInterceptDisallowedForPreview(),"Trip completion releases parent scrolling");
        down=event(MotionEvent.ACTION_DOWN,x-dx,y,2300);view.onInterceptTouchEvent(down);view.onTouchEvent(down);
        move=event(MotionEvent.ACTION_MOVE,x,y,2400);check(view.onInterceptTouchEvent(move),"Trip right swipe intercepted");view.onTouchEvent(move);view.onTouchEvent(event(MotionEvent.ACTION_UP,x,y,2500));
        check(tripPage(view)==0,"Trip right swipe returns to ignition trip");
        down=event(MotionEvent.ACTION_DOWN,x,y,2600);view.onInterceptTouchEvent(down);view.onTouchEvent(down);
        move=event(MotionEvent.ACTION_MOVE,x-2,y+80*scale,2700);check(!view.onInterceptTouchEvent(move),"Trip vertical gesture not intercepted");check(!parent.isInterceptDisallowedForPreview(),"Trip vertical gesture releases parent scrolling");view.onTouchEvent(move);view.onTouchEvent(event(MotionEvent.ACTION_UP,x-2,y+80*scale,2800));
        check(tripPage(view)==0,"Trip vertical movement does not turn page");
        down=event(MotionEvent.ACTION_DOWN,x,y,2900);view.onInterceptTouchEvent(down);view.onTouchEvent(down);
        move=event(MotionEvent.ACTION_MOVE,x-dx,y,3000);view.onInterceptTouchEvent(move);view.onTouchEvent(move);view.onTouchEvent(event(MotionEvent.ACTION_CANCEL,x-dx,y,3100));
        check(tripPage(view)==0,"Cancelled trip swipe preserves selected counter");check(!parent.isInterceptDisallowedForPreview(),"Cancelled trip swipe releases parent");
        target(view,"trip_next").performClick();target(view,"trip_next").performClick();int average=prefsOf(view).getInt("window_km",10);
        target(view,"window").performClick();check(tripPage(view)==2,"Average-window click never cycles trip counter");check(prefsOf(view).getInt("window_km",10)!=average,"Average-window control remains independent");
        float averageY=(trip.top+240)*scale;
        parent.requestDisallowInterceptTouchEvent(false);down=event(MotionEvent.ACTION_DOWN,x,averageY,3200);check(!view.onInterceptTouchEvent(down),"Average region is excluded from trip paging");
        move=event(MotionEvent.ACTION_MOVE,x-dx,averageY,3300);check(!view.onInterceptTouchEvent(move),"Horizontal movement over average does not capture trip");check(!parent.isInterceptDisallowedForPreview(),"Average region does not lock parent");
        view.onTouchEvent(event(MotionEvent.ACTION_CANCEL,x-dx,averageY,3400));check(tripPage(view)==2,"Average region swipe leaves trip page unchanged");
        DashboardView recreated=new DashboardView(view.getContext(),new DashboardView.Actions(){public void action(String ignored){}},prefsOf(view),false);check(tripPage(recreated)==2,"Recreated view retains selected factory counter");
        while(tripPage(view)!=0)target(view,"trip_next").performClick();target(view,"detail:0").performClick();
    }
    private static void tripResetActions(DashboardView view,ArrayList<String> actions)throws Exception{
        while(tripPage(view)!=0)target(view,"trip_next").performClick();
        for(int selected=0;selected<4;selected++){
            int before=actions.size();check(target(view,"trip_cycle").performLongClick(),"Trip-title long press is consumed");
            check(actions.size()==before+(selected==0?1:0),"Only current-trip page dispatches a reset request");
            if(selected==0)check(actions.get(actions.size()-1).equals("trip-reset"),"Current-trip long press requests its dedicated reset action");
            check(tripPage(view)==selected,"Long press does not switch counter page");
            CharSequence description=target(view,"trip_cycle").getContentDescription();check(description!=null&&description.toString().contains("удерживайте")== (selected==0),"Reset accessibility hint appears only for the resettable current trip");
            target(view,"trip_next").performClick();
        }
    }
    private static SharedPreferences prefsOf(DashboardView view)throws Exception{return (SharedPreferences)field(view,"prefs");}
    private static boolean identical(BufferedImage first,BufferedImage second){return java.util.Arrays.equals(first.getRGB(0,0,first.getWidth(),first.getHeight(),null,0,first.getWidth()),second.getRGB(0,0,second.getWidth(),second.getHeight(),null,0,second.getWidth()));}
    private static VehicleState batteryFixture(Double energy){VehicleState state=new VehicleState();state.socPercent=72.4;state.batterySohPercent=97.0;state.batteryVoltage=375.1;state.batteryChargeKwh=energy;return state;}
    private static DashboardView batteryView(android.content.Context context,Preferences prefs,VehicleState state,int width,int height){DashboardView view=new DashboardView(context,new DashboardView.Actions(){public void action(String ignored){}},prefs,false);view.setVehicle(state);view.layout(0,0,width,height);return view;}
    private static void batteryLifecycle(DashboardView original)throws Exception{
        Preferences preferences=new Preferences();preferences.putInt("battery_metric",0);VehicleState missingEnergy=batteryFixture(null);
        DashboardView view=batteryView(original.getContext(),preferences,missingEnergy,original.getWidth(),original.getHeight());
        check(batteryMetric(view)==1,"Legacy unavailable energy mode migrates to charge");check(preferences.getInt("battery_metric",-1)==1,"Legacy mode migration persists charge");
        target(view,"battery").performClick();check(batteryMetric(view)==3,"Charge advances to battery health, not duplicate SOC");
        DashboardView recreated=batteryView(original.getContext(),preferences,missingEnergy,original.getWidth(),original.getHeight());check(batteryMetric(recreated)==3,"Battery-health selection survives view recreation");
        VehicleState known=batteryFixture(42.5);recreated.setVehicle(known);selectBattery(recreated,2);target(recreated,"battery").performClick();check(batteryMetric(recreated)==0,"Calibrated remaining energy appears after voltage");
        DashboardView energyRecreated=batteryView(original.getContext(),preferences,known,original.getWidth(),original.getHeight());check(batteryMetric(energyRecreated)==1,"Cold recreation of prior energy mode starts safely at charge until data is known");
        target(recreated,"battery").performClick();check(batteryMetric(recreated)==1,"Calibrated energy cycles back to charge");
        selectBattery(recreated,0);recreated.setVehicle(missingEnergy);check(batteryMetric(recreated)==1,"Losing remaining-energy data returns immediately to charge");check(preferences.getInt("battery_metric",-1)==1,"Unavailable energy is removed from persisted selection");
        recreated.setVehicle(batteryFixture(0.0));selectBattery(recreated,0);check(batteryMetric(recreated)==0,"A known zero kWh value remains a legitimate energy reading");
        for(Double invalid:new Double[]{-1.0,Double.NaN,Double.POSITIVE_INFINITY}){recreated.setVehicle(batteryFixture(invalid));check(batteryMetric(recreated)==1,"Invalid physical energy is excluded instead of creating a blank page");for(int expected:new int[]{3,2,1}){target(recreated,"battery").performClick();check(batteryMetric(recreated)==expected,"Invalid energy is skipped while cycling");}}
    }
    private static void batteryDrawing(DashboardView view,Canvas canvas,VehicleState state)throws Exception{
        int mode=batteryMetric(view);
        if(mode==1){check(hasBatteryText(view,canvas,"ЗАРЯД"),"Default battery page labels charge plainly");check(!hasBatteryText(view,canvas,"SOC · ЗАРЯД"),"Default battery page does not repeat SOC terminology");}
        if(mode==3){check(hasBatteryText(view,canvas,"ЗДОРОВЬЕ БАТАРЕИ · SOH"),"Health mode is distinctly labelled SOH");if(state.batterySohPercent!=null){check(hasBatteryText(view,canvas,String.format(new java.util.Locale("ru"),"%.1f",state.batterySohPercent)),"Health value comes from SOH, not current charge");check(!hasBatteryText(view,canvas,String.format(new java.util.Locale("ru"),"%.1f",state.socPercent)),"Health mode does not reuse the SOC value");}else check(hasBatteryText(view,canvas,"—"),"Missing health remains unknown rather than zero");}
        if(mode==2)check(hasBatteryText(view,canvas,String.format(new java.util.Locale("ru"),"%.1f",state.batteryVoltage)),"Voltage mode uses voltage reading");
        if(mode==0)check(hasBatteryText(view,canvas,String.format(new java.util.Locale("ru"),"%.1f",state.batteryChargeKwh)),"Available energy mode uses calibrated kWh reading");
        if(state.batteryTempC!=null&&!state.batteryTempC.isNaN()&&!state.batteryTempC.isInfinite()&&state.batteryTempC>=-60&&state.batteryTempC<=120)check(hasBatteryTextContaining(view,canvas,String.format(new java.util.Locale("ru"),"%.1f °C",state.batteryTempC)),"Calibrated battery temperature remains visible alongside thermal state");
        Double percent=mode==3?state.batterySohPercent:state.socPercent;
        if(percent==null)return;
        RectF battery=(RectF)field(view,"battery");float scale=view.getWidth()/1080f;
        double expected=(battery.width()-52)*Math.max(0,Math.min(1,percent/100))*scale;boolean bar=false;
        for(Canvas.RoundRectRecord rectangle:canvas.roundRects)if(rectangle.filled&&rectangle.color==0xff71e2c3&&Math.abs(rectangle.top-(battery.top+181)*scale)<1&&Math.abs(rectangle.left-(battery.left+26)*scale)<1){bar=true;check(Math.abs(rectangle.right-rectangle.left-expected)<.1,"Battery progress bar uses "+(mode==3?"SOH":"charge")+" percentage");}
        check(bar,"Known battery percentage has a rendered progress bar");
    }
    private static void dockDrawing(DashboardView view,Canvas canvas)throws Exception{
        RectF dock=(RectF)field(view,"dock");float scale=view.getWidth()/1080f,cell=(dock.width()-50)/6f;
        android.graphics.drawable.Drawable[] icons=(android.graphics.drawable.Drawable[])field(view,"appIcons");
        for(int i=0;i<6;i++){
            float left=(dock.left+i*(cell+10))*scale,right=left+cell*scale,top=dock.top*scale,bottom=dock.bottom*scale,cx=(left+right)*.5f,cy=(top+bottom)*.5f;
            if(icons[i]==null){
                int horizontal=0,vertical=0;
                for(Canvas.Segment segment:canvas.segments)if(segment.color==0xff8c9eaf&&Math.min(segment.x,segment.right)>=left&&Math.max(segment.x,segment.right)<=right&&Math.min(segment.y,segment.bottom)>=top&&Math.max(segment.y,segment.bottom)<=bottom){
                    if(Math.abs(segment.y-segment.bottom)<.01&&Math.abs(segment.right-segment.x)>12*scale){horizontal++;check(Math.abs((segment.x+segment.right)*.5-cx)<.5&&Math.abs(segment.y-cy)<.5,"Empty slot horizontal plus stroke is centered in both axes");}
                    if(Math.abs(segment.x-segment.right)<.01&&Math.abs(segment.bottom-segment.y)>12*scale){vertical++;check(Math.abs(segment.x-cx)<.5&&Math.abs((segment.y+segment.bottom)*.5-cy)<.5,"Empty slot vertical plus stroke is centered in both axes");}
                }
                check(horizontal==1&&vertical==1,"Empty app slot contains exactly one centered plus");
                boolean label=false;for(Canvas.TextRecord text:canvas.texts)if(text.left>=left&&text.right<=right&&text.top>=top&&text.bottom<=bottom)label=true;
                check(!label,"Empty app slot does not draw an edge-aligned Add label");
                CharSequence description=target(view,"app:"+i).getContentDescription();check(description!=null&&description.toString().contains("Добавить"),"Empty app slot preserves accessible Add description");
            }else{
                check(Math.abs(icons[i].previewCenterX()*scale-cx)<1,"Filled app icon is horizontally centered");
                int labels=0;
                for(Canvas.TextRecord text:canvas.texts)if(text.top>=top+85*scale&&text.bottom<=bottom&&text.left>=left&&text.right<=right){labels++;check(Math.abs((text.left+text.right)*.5-cx)<.5,"Filled app name stays centered after truncation");}
                check(labels==1,"Filled app slot renders a single centered name");
            }
        }
    }
    private static void schematicChargingIsolation(){
        VehicleState closed=new VehicleState(),charging=new VehicleState();
        for(int i=0;i<4;i++){closed.doorsOpen[i]=false;charging.doorsOpen[i]=false;}closed.trunkOpen=false;charging.trunkOpen=false;
        for(int i=0;i<2;i++){closed.chargePortsOpen[i]=false;closed.connectorsPresent[i]=false;charging.chargePortsOpen[i]=true;charging.connectorsPresent[i]=true;}
        RectF bounds=new RectF(0,0,300,300);
        BufferedImage tyreClosed=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB),tyreCharging=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB);
        Canvas tyreCanvas=new Canvas(tyreCharging);CarSchematic.draw(new Canvas(tyreClosed),bounds,closed,false);CarSchematic.draw(tyreCanvas,bounds,charging,false);
        check(identical(tyreClosed,tyreCharging),"Tyre schematic has zero charging-state pixels");check(!hasText(tyreCanvas,"AC")&&!hasText(tyreCanvas,"DC"),"Tyre schematic has zero AC/DC labels");
        BufferedImage compactClosed=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB),compactCharging=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB);
        Canvas compactCanvas=new Canvas(compactCharging);CarSchematic.draw(new Canvas(compactClosed),bounds,closed,true);CarSchematic.draw(compactCanvas,bounds,charging,true);
        check(!identical(compactClosed,compactCharging),"Compact schematic retains lid/cable states");check(hasText(compactCanvas,"AC")&&hasText(compactCanvas,"DC"),"Compact schematic distinguishes slow AC and fast DC");
        for(boolean chargingVisible:new boolean[]{false,true}){
            BufferedImage ignoredClosed=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB),ignoredOpen=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB),ignoredUnknown=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB);
            closed.trunkOpen=false;CarSchematic.draw(new Canvas(ignoredClosed),bounds,closed,chargingVisible);
            closed.trunkOpen=true;CarSchematic.draw(new Canvas(ignoredOpen),bounds,closed,chargingVisible);
            closed.trunkOpen=null;CarSchematic.draw(new Canvas(ignoredUnknown),bounds,closed,chargingVisible);
            check(identical(ignoredClosed,ignoredOpen)&&identical(ignoredClosed,ignoredUnknown),"Removed trunk state has no schematic pixels in either car variant");
        }
    }
    static Equipment equipmentFixture(Equipment base,String key,int value)throws Exception{
        HashMap<String,Integer> config=new HashMap<String,Integer>(base.values);config.put(key,value);
        Constructor<Equipment> constructor=Equipment.class.getDeclaredConstructor(java.util.Map.class,String.class);constructor.setAccessible(true);
        return constructor.newInstance(config,"QA capability fixture");
    }
    private static BufferedImage schematic(VehicleState state,boolean chargingVisible){BufferedImage result=new BufferedImage(300,300,BufferedImage.TYPE_INT_ARGB);CarSchematic.draw(new Canvas(result),new RectF(0,0,300,300),state,chargingVisible);return result;}
    private static void schematicLightRoofStates()throws Exception{
        VehicleState absent=new VehicleState();absent.equipment=equipmentFixture(absent.equipment,"car_psunfoof",0);
        VehicleState roof=new VehicleState(absent);roof.equipment=equipmentFixture(roof.equipment,"car_psunfoof",1);
        for(boolean chargingVisible:new boolean[]{false,true}){
            BufferedImage plain=schematic(absent,chargingVisible);absent.sunroofRaw=6;
            check(identical(plain,schematic(absent,chargingVisible)),"Absent sunroof ignores even a spurious open position");
            roof.sunroofRaw=null;BufferedImage unknown=schematic(roof,chargingVisible);roof.sunroofRaw=7;
            check(identical(unknown,schematic(roof,chargingVisible)),"Uninitialized sunroof stays visually unknown");
            roof.sunroofRaw=3;BufferedImage closed=schematic(roof,chargingVisible);roof.sunroofRaw=0;BufferedImage tilt=schematic(roof,chargingVisible);roof.sunroofRaw=6;BufferedImage open=schematic(roof,chargingVisible);
            check(!identical(closed,tilt)&&!identical(tilt,open)&&!identical(closed,open),"Closed, tilted and sliding-open roofs have distinct geometry");
            check(!identical(unknown,closed)&&!identical(unknown,open),"Unknown roof cannot look confirmed open or closed");
            VehicleState lights=new VehicleState(absent);lights.positionLightsOn=null;lights.lowBeamOn=null;lights.highBeamOn=null;BufferedImage noState=schematic(lights,chargingVisible);
            lights.positionLightsOn=false;lights.lowBeamOn=false;lights.highBeamOn=false;BufferedImage off=schematic(lights,chargingVisible);
            check(identical(noState,off),"Unknown light telemetry produces no active light pixels");
            lights.positionLightsOn=true;BufferedImage position=schematic(lights,chargingVisible);lights.positionLightsOn=false;lights.lowBeamOn=true;BufferedImage low=schematic(lights,chargingVisible);lights.lowBeamOn=false;lights.highBeamOn=true;BufferedImage high=schematic(lights,chargingVisible);
            check(!identical(off,position)&&!identical(off,low)&&!identical(off,high),"Each proven light flag can activate a distinct graphic");
            check(!identical(position,low)&&!identical(low,high)&&!identical(position,high),"Position, low-beam and high-beam illustrations differ");
        }
    }
    static Canvas drawSurface(DashboardView view,BufferedImage image)throws Exception{Canvas canvas=new Canvas(image);Object surface=field(view,"surface");Method method=surface.getClass().getDeclaredMethod("onDraw",Canvas.class);method.setAccessible(true);method.invoke(surface,canvas);LanguageFit.inspect(canvas,image.getWidth(),image.getHeight());return canvas;}
    private static Canvas.TextRecord textWithin(Canvas canvas,String value,double left,double top,double right,double bottom){for(Canvas.TextRecord text:canvas.texts)if(text.text.equals(value)&&text.left>=left-.5&&text.right<=right+.5&&text.top>=top-.5&&text.bottom<=bottom+.5)return text;return null;}
    static String[] expectedControls(VehicleState state){ArrayList<String> result=new ArrayList<String>();result.add("brightness");result.add("screensaver");if(state.equipment.hasPowerHandles)result.add("handles");if(state.equipment.hasAutoHold)result.add("auto-hold");if(state.equipment.hasCreep)result.add("creep");if(state.equipment.hasHdc)result.add("hdc");return result.toArray(new String[result.size()]);}
    private static String controlCaption(String action){return "brightness".equals(action)?"Яркость":"screensaver".equals(action)?"Скринсейвер":"handles".equals(action)?"Выдвинуть ручки":"auto-hold".equals(action)?"AUTO HOLD":"creep".equals(action)?"Ползущий режим":"Помощь при спуске";}
    private static void controlsDrawing(DashboardView view,Canvas canvas,VehicleState state,String scenario)throws Exception{
        if(!scenario.startsWith("controls-"))return;
        check(page(view)==controlsPage(view),"Controls fixture selects the capability-dependent last tab");
        QuickControlsState controls=(QuickControlsState)field(view,"controls");String[] expected=expectedControls(state);
        check(controlTargets(view)==expected.length,"Only installed quick-control actions have native targets");
        RectF details=(RectF)field(view,"details");float scale=view.getWidth()/1080f;ArrayList<RectF> tiles=new ArrayList<RectF>();
        for(String action:expected){
            RectF bounds=null;for(Object t:(ArrayList<?>)field(view,"targets"))if(("control:"+action).equals(field(t,"action")))bounds=(RectF)field(t,"bounds");
            check(bounds!=null&&bounds.top>=details.top+76&&bounds.bottom<=details.bottom-62,"Control target stays inside its content area");
            tiles.add(bounds);check(textWithin(canvas,controlCaption(action),bounds.left*scale,bounds.top*scale,bounds.right*scale,bounds.bottom*scale)!=null,"Control caption fits its own tile: "+action);
            android.view.View button=target(view,"control:"+action);Boolean enabled=controls.enabled(action);
            check(button.isSelected()==Boolean.TRUE.equals(enabled),"Native selected state follows confirmed control telemetry: "+action);
            CharSequence description=button.getContentDescription();check(description!=null&&description.toString().contains(controlCaption(action)),"Control has an explicit accessible name: "+action);
            if(action.equals(controls.pendingAction))check(description.toString().contains("Отправка"),"Pending command exposes progress instead of an optimistic result");
            else if(!controls.available(action))check(description.toString().contains(controls.reason(action)),"Readiness reason is preserved in the accessible description");
            else if(enabled==null&&!action.equals("brightness")&&!action.equals("screensaver")&&!action.equals("handles"))check(description.toString().contains("Нет данных"),"Unknown control flag is not labelled off");
        }
        for(int i=0;i<tiles.size();i++)for(int j=i+1;j<tiles.size();j++){RectF a=tiles.get(i),b=tiles.get(j);check(!(Math.min(a.right,b.right)>Math.max(a.left,b.left)&&Math.min(a.bottom,b.bottom)>Math.max(a.top,b.top)),"Control hit regions do not overlap");}
        if(expected.length==6)check(Math.abs(tiles.get(0).top-tiles.get(2).top)<.1&&Math.abs(tiles.get(3).top-tiles.get(5).top)<.1&&tiles.get(3).top>tiles.get(0).bottom,"Six controls form two separate rows of three");
        if(scenario.equals("controls-absent"))check(expected.length==3&&!hasText(canvas,"AUTO HOLD")&&!hasText(canvas,"Выдвинуть ручки")&&!hasText(canvas,"Помощь при спуске"),"Absent optional equipment removes its tiles completely");
        if(scenario.equals("controls-busy"))check(hasText(canvas,"Отправка…"),"Busy tile visibly reports a pending request");
    }
    private static void controlsIsolation(DashboardView view,ArrayList<String> actions)throws Exception{
        int original=page(view),before=actions.size();VehicleState state=(VehicleState)field(view,"state");
        for(int selected=0;selected<controlsPage(view);selected++){target(view,"detail:"+selected).performClick();check(controlTargets(view)==0,"Chart/tyre page has no hidden control hit targets");check(actions.size()==before,"Opening an information tab never dispatches a control action");}
        target(view,"detail:"+controlsPage(view)).performClick();view.layout(0,0,view.getWidth(),view.getHeight());
        check(actions.size()==before,"Opening controls never dispatches a vehicle command");
        QuickControlsState controls=(QuickControlsState)field(view,"controls");Boolean hold=controls.autoHoldEnabled,creep=controls.creepEnabled,hdc=controls.hdcEnabled;
        for(String action:expectedControls(state)){int count=actions.size();target(view,"control:"+action).performClick();check(actions.size()==count+1&&actions.get(count).equals("control:"+action),"Control click only records the dedicated callback: "+action);}
        check(controls.autoHoldEnabled==hold&&controls.creepEnabled==creep&&controls.hdcEnabled==hdc,"UI callbacks never optimistically mutate control telemetry");
        target(view,"detail:0").performClick();check(controlTargets(view)==0,"Leaving controls immediately removes all its hit targets");target(view,"detail:"+original).performClick();
    }
    private static void overviewLayout(DashboardView view,Canvas canvas,VehicleState state)throws Exception{
        if(page(view)!=1||state.temperatureHistoryC!=null&&state.temperatureHistoryC.length>0)return;
        RectF details=(RectF)field(view,"details");float scale=view.getWidth()/1080f;
        String[] labels={"ЗАРЯД","ЗДОРОВЬЕ · SOH","НАПРЯЖЕНИЕ","СОПРОТИВЛЕНИЕ ИЗОЛЯЦИИ"};
        Double isolation=state.isolationResistanceKOhm;
        boolean raw= isolation==null&&state.isolationResistanceRaw!=null;
        if(raw)isolation=Double.valueOf(state.isolationResistanceRaw);
        Double[] values={state.socPercent,state.batterySohPercent,state.batteryVoltage,isolation};String[] units={"%","%","В",raw?"raw":"кОм"};
        Canvas.TextRecord[] captions=new Canvas.TextRecord[4];Canvas.RoundRectRecord[] cards=new Canvas.RoundRectRecord[4];
        for(int i=0;i<4;i++){
            captions[i]=textWithin(canvas,labels[i],details.left*scale,details.top*scale,details.right*scale,details.bottom*scale);
            check(captions[i]!=null,"Battery overview contains field "+labels[i]);
            double smallest=Double.MAX_VALUE;
            for(Canvas.RoundRectRecord rectangle:canvas.roundRects)if(rectangle.filled&&rectangle.left<=captions[i].left&&rectangle.right>=captions[i].right&&rectangle.top<=captions[i].top&&rectangle.bottom>=captions[i].bottom&&rectangle.top>=details.top*scale){double area=(rectangle.right-rectangle.left)*(rectangle.bottom-rectangle.top);if(area<smallest){smallest=area;cards[i]=rectangle;}}
            check(cards[i]!=null,"Overview field has its own containing card");
            Canvas.RoundRectRecord card=cards[i];String expected=values[i]==null?"—":String.format(new java.util.Locale("ru"),i==3?"%.0f":"%.1f",values[i]);
            Canvas.TextRecord value=textWithin(canvas,expected,card.left,card.top,card.right,card.bottom),unit=textWithin(canvas,units[i],card.left,card.top,card.right,card.bottom);
            check(value!=null&&unit!=null,"Overview field keeps its value and unit inside the card");
            check(value.top>=captions[i].bottom-.5,"Overview label and value do not overlap: "+labels[i]);
        }
        check(Math.abs(captions[0].top-captions[1].top)<1&&Math.abs(captions[2].top-captions[3].top)<1,"Four battery fields form two aligned rows");
        check(Math.abs(cards[0].left-cards[2].left)<1&&Math.abs(cards[1].left-cards[3].left)<1,"Four battery fields form two aligned columns");
        for(int i=0;i<4;i++)for(int j=i+1;j<4;j++){Canvas.RoundRectRecord a=cards[i],b=cards[j];boolean overlap=Math.min(a.right,b.right)>Math.max(a.left,b.left)&&Math.min(a.bottom,b.bottom)>Math.max(a.top,b.top);check(!overlap,"Overview cards do not overlap");}
    }
    private static double luminance(int color){double result=0;double[] weights={.2126,.7152,.0722};for(int i=0;i<3;i++){double value=((color>>(16-8*i))&255)/255.0;result+=weights[i]*(value<=.04045?value/12.92:Math.pow((value+.055)/1.055,2.4));}return result;}
    private static void modeContrast(DashboardView view)throws Exception{
        VehicleState original=(VehicleState)field(view,"state"),eco=new VehicleState(original),sport=new VehicleState(original);eco.driveModeRaw=1;sport.driveModeRaw=2;
        BufferedImage ecoImage=new BufferedImage(view.getWidth(),view.getHeight(),BufferedImage.TYPE_INT_ARGB),sportImage=new BufferedImage(view.getWidth(),view.getHeight(),BufferedImage.TYPE_INT_ARGB);
        view.setVehicle(eco);Canvas ecoCanvas=drawSurface(view,ecoImage);view.setVehicle(sport);Canvas sportCanvas=drawSurface(view,sportImage);view.setVehicle(original);
        Canvas.TextRecord ecoLabel=null,sportLabel=null;for(Canvas.TextRecord text:ecoCanvas.texts)if(text.text.equals("ECO"))ecoLabel=text;for(Canvas.TextRecord text:sportCanvas.texts)if(text.text.equals("SPORT"))sportLabel=text;
        check(ecoLabel!=null&&sportLabel!=null,"Both drive modes have explicit text labels");check(ecoLabel.color!=sportLabel.color,"ECO and SPORT labels use distinguishable colours");
        double background=luminance(0xff0b1018);check((luminance(ecoLabel.color)+.05)/(background+.05)>=4.5&&(luminance(sportLabel.color)+.05)/(background+.05)>=4.5,"Both drive labels have readable contrast against the dashboard");
        RectF clock=(RectF)field(view,"clock");float scale=view.getWidth()/1080f;int changed=0;
        for(int y=(int)((clock.top+10)*scale);y<(clock.top+90)*scale;y++)for(int x=(int)(470*scale);x<570*scale;x++)if(ecoImage.getRGB(x,y)!=sportImage.getRGB(x,y))changed++;
        check(changed>50*scale*scale,"Drive-mode illustration changes geometry and colour visibly");
    }
    private static void visibleSignals(DashboardView view,Canvas canvas,String scenario,VehicleState state)throws Exception{
        String[] levels={"выключена","средняя","высокая"};
        String recup=state.recuperationLevel!=null&&state.recuperationLevel>=0&&state.recuperationLevel<=2?levels[state.recuperationLevel]:"—";
        check(hasText(canvas,"Рекуп. "+recup),"Recuperation caption uses lower-case level after the period");
        if(page(view)==2){RectF details=(RectF)field(view,"details");float scale=view.getWidth()/1080f;boolean chargingLabel=false;
            for(Canvas.TextRecord text:canvas.texts)if(text.top>=details.top*scale&&(text.text.equals("AC")||text.text.equals("DC")))chargingLabel=true;
            check(!chargingLabel,"Tyre page emits no charging labels");
        }
        if(scenario.equals("odometer")){check(tripPage(view)==1,"Odometer fixture selects total-distance page");check(hasText(canvas,"ОБЩИЙ ПРОБЕГ")&&hasText(canvas,"46157,1"),"Odometer page displays the total value");}
        if(scenario.equals("trip-a")){check(tripPage(view)==2,"Trip A fixture selects factory counter");check(hasText(canvas,"TRIP A")&&hasText(canvas,"9369,4"),"Trip A page displays its factory value");}
        if(scenario.equals("trip-b")){check(tripPage(view)==3,"Trip B fixture selects factory counter");check(hasText(canvas,"TRIP B")&&hasText(canvas,"9369,4"),"Trip B page displays its factory value");}
        boolean trunkText=false,unconfirmedWarning=false;
        for(Canvas.TextRecord text:canvas.texts){String lower=text.text.toLowerCase(new java.util.Locale("ru"));if(lower.contains("багажник"))trunkText=true;if(lower.contains("шкал")||lower.contains("калибров")||(lower.contains("температур")&&(lower.contains("недоступ")||lower.contains("ожидан")||lower.contains("не подтверж"))))unconfirmedWarning=true;}
        check(!trunkText,"User-requested removal suppresses all trunk status text");
        check(!unconfirmedWarning,"Unconfirmed-temperature warnings are absent from the product UI");
        if(scenario.equals("trunk")||scenario.equals("trunk-unknown")||scenario.equals("demo")||scenario.equals("saved"))check(hasText(canvas,"Двери закрыты"),"Closed side-door status is independent of deprecated trunk input");
        if(state.equipment.hasBatteryPtcHeating)check(hasText(canvas,state.ptcLabel()),"PTC badge explicitly identifies the battery circuit");
        check(!hasText(canvas,"PTC · не греет"),"Battery feedback cannot assert generic cabin PTC inactivity");
        if(state.positionLightsOn==null&&state.lowBeamOn==null&&state.highBeamOn==null){boolean lightLabel=false;for(Canvas.TextRecord text:canvas.texts)if(text.text.startsWith("Габариты")||text.text.startsWith("Ближний")||text.text.startsWith("Дальний"))lightLabel=true;check(!lightLabel,"Unproven light telemetry adds no product status row");}
        if(scenario.equals("lights-off"))check(hasText(canvas,"Габариты · выкл")&&hasText(canvas,"Ближний · выкл")&&hasText(canvas,"Дальний · выкл"),"Known off fixture is explicitly distinct from unknown telemetry");
        if(scenario.equals("lights-position")||scenario.equals("lights-on"))check(hasText(canvas,"Габариты · вкл"),"Position-light fixture has its actual status label");
        if(scenario.equals("lights-low")||scenario.equals("lights-on"))check(hasText(canvas,"Ближний · вкл"),"Low-beam fixture has its actual status label");
        if(scenario.equals("lights-high")||scenario.equals("lights-on"))check(hasText(canvas,"Дальний · вкл"),"High-beam fixture has its actual status label");
        if(scenario.equals("roof-closed"))check(hasText(canvas,"Люк закрыт"),"Measured roof state3 is labelled closed");
        if(scenario.equals("roof-tilt"))check(hasText(canvas,"Люк приподнят"),"Measured roof state0 is labelled tilted");
        if(scenario.equals("roof-open"))check(hasText(canvas,"Люк открыт"),"Measured roof state6 is labelled open");
        if(scenario.equals("roof-unknown"))check(hasText(canvas,"Люк · —"),"Unknown roof remains unknown");
        if(scenario.equals("roof-absent")){boolean roofLabel=false;for(Canvas.TextRecord text:canvas.texts)if(text.text.startsWith("Люк"))roofLabel=true;check(!roofLabel,"Absent roof capability hides roof status entirely");}
        if(scenario.startsWith("range-")){
            if(scenario.equals("range-auto-insufficient")){check(state.rangeKm==null,"Insufficient AUTO fixture keeps range unknown");check(hasBatteryTextContaining(view,canvas,"Запас хода · —"),"Insufficient AUTO shows no fabricated numeric range");check(!hasBatteryTextContaining(view,canvas,"294 км"),"Insufficient AUTO cannot silently display the system range");}
            else{check(hasBatteryTextContaining(view,canvas,state.rangeKm+" км"),"Selected range policy publishes its result in the battery card");if(state.rangeMode==RangeEstimator.Mode.AUTO)check(hasBatteryTextContaining(view,canvas,"≈ "+state.rangeKm),"AUTO range visibly carries an estimate marker");}
            if(state.rangeMode==RangeEstimator.Mode.MANUAL)check(hasBatteryTextContaining(view,canvas,"×0,75"),"Manual range shows the configured coefficient");
        }
    }
    private static void chartSegments(DashboardView view,Canvas canvas,String scenario)throws Exception{
        if(!"temperature".equals(scenario)&&!"temperature-unknown".equals(scenario))return;
        RectF details=(RectF)field(view,"details");float scale=view.getWidth()/1080f;
        double left=(details.left+83)*scale,right=(details.right-35)*scale,top=(details.top+153)*scale,bottom=(details.bottom-99)*scale;
        double gapX=left+(right-left)*(2930000-1800000)/1800000.0;int lines=0;boolean bridged=false;
        for(Canvas.Segment segment:canvas.segments)if(segment.color==0xff71e2c3&&segment.x>=left-.01&&segment.right<=right+.01&&segment.y>=top-.01&&segment.bottom<=bottom+.01){lines++;if(segment.x<gapX&&segment.right>gapX)bridged=true;}
        if("temperature".equals(scenario)){check(lines>10,"Calibrated temperature history produces chart segments");check(!bridged,"Missing temperature interval is not bridged by a fabricated line");}
        else check(lines==0,"Uncalibrated temperature produces no physical chart segments");
    }
    static final class Preferences implements SharedPreferences,SharedPreferences.Editor {
        final HashMap<String,Object> values=new HashMap<String,Object>();
        public int getInt(String k,int d){return values.containsKey(k)?(Integer)values.get(k):d;}
        public boolean getBoolean(String k,boolean d){return values.containsKey(k)?(Boolean)values.get(k):d;}
        public String getString(String k,String d){return values.containsKey(k)?(String)values.get(k):d;}
        public Editor edit(){return this;}public Editor putInt(String k,int v){values.put(k,v);return this;}
        public Editor putString(String k,String v){if(v==null)return remove(k);values.put(k,v);return this;}
        public Editor putBoolean(String k,boolean v){values.put(k,v);return this;}
        public Editor remove(String k){values.remove(k);return this;}public void apply(){}
    }
    private static int[] consumptionFixture(double offset){int[] values=new int[51];for(int i=0;i<values.length;i++)values[i]=(int)Math.round(offset+4*Math.sin(i*.33)+2*Math.cos(i*.81));return values;}
    static QuickControlsState controlsFixture(String scenario){
        QuickControlsState state=new QuickControlsState();
        if(scenario.equals("controls-known")||scenario.equals("controls-busy")||scenario.equals("controls-readiness")){
            state.autoHoldEnabled=true;state.creepEnabled=false;state.hdcEnabled=false;
            state.canSetAutoHold=true;state.canSetCreep=true;state.canSetHdc=true;state.canExtendHandles=true;
        }
        if(scenario.equals("controls-busy")){state.pendingAction="auto-hold";state.canSetCreep=false;state.canSetHdc=false;state.canExtendHandles=false;state.creepReason="Дождитесь завершения";state.hdcReason="Дождитесь завершения";state.handlesReason="Дождитесь завершения";}
        if(scenario.equals("controls-readiness")){state.canSetAutoHold=false;state.canSetCreep=false;state.canSetHdc=false;state.canExtendHandles=false;state.autoHoldReason="Нажмите педаль тормоза";state.creepReason="Выберите режим P";state.hdcReason="Включите READY";state.handlesReason="Остановите автомобиль";}
        return state;
    }
    static VehicleState fixture(String scenario)throws Exception{
        VehicleState state=new VehicleState();
        if("unknown".equals(scenario)||"overview-unknown".equals(scenario))return state;
        state.connected=true;state.socPercent=72.4;state.batteryVoltage=375.1;state.speedKmh=0.0;state.rangeKm=294;state.driveModeRaw=1;state.gearRaw=0;state.powertrainModeRaw=2;
        state.batterySohPercent=97.0;
        if(scenario.equals("controls-absent")){state.equipment=equipmentFixture(state.equipment,"car_esc",0);state.equipment=equipmentFixture(state.equipment,"car_auto_door_handle",0);}
        state.systemRangeKm=294;
        state.sunroofRaw=3;state.sunroofOpen=false;
        state.batteryTemperatureRaw=61;state.batteryTemperatureMinRaw=60;state.batteryTemperatureMaxRaw=62;
        if("battery-health-unknown".equals(scenario))state.batterySohPercent=null;
        if("battery-energy".equals(scenario))state.batteryChargeKwh=42.5;
        state.odometerKm=46157.1;state.tripAKm=9369.4;state.tripBKm=9369.4;state.recuperationLevel=2;
        state.mileageTodayKm=48.3;state.mileageWeekKm=412.6;state.mileageMonthKm=1264.7;
        if("sport".equals(scenario))state.driveModeRaw=2;
        if("ptc-on".equals(scenario))state.batteryPtcHeating=true;
        if("ptc-off".equals(scenario))state.batteryPtcClimateSignal=false;
        if("insulation-known".equals(scenario)){state.isolationResistanceKOhm=1500.0;state.isolationResistanceRaw=839;}
        if("insulation-raw".equals(scenario))state.isolationResistanceRaw=839;
        if("odometer".equals(scenario))state.recuperationLevel=0;else if("trip-a".equals(scenario))state.recuperationLevel=1;
        state.heaterEnabled=true;state.batteryFuelHeating=false;state.fuelLevel=2;
        state.history10=consumptionFixture(16);state.history50=consumptionFixture(17);state.history100=consumptionFixture(18);
        state.consumption10=TelemetryCodec.stockHistoryAverage(state.history10);state.consumption50=TelemetryCodec.stockHistoryAverage(state.history50);state.consumption100=TelemetryCodec.stockHistoryAverage(state.history100);
        if(scenario.startsWith("roof-")){
            state.equipment=equipmentFixture(state.equipment,"car_psunfoof",scenario.equals("roof-absent")?0:1);
            state.sunroofRaw=scenario.equals("roof-closed")?Integer.valueOf(3):scenario.equals("roof-tilt")?Integer.valueOf(0):scenario.equals("roof-unknown")?null:Integer.valueOf(6);
            state.sunroofOpen=state.sunroofRaw==null?null:Boolean.valueOf(state.sunroofRaw!=3);
        }
        if(scenario.startsWith("lights-")&&!scenario.equals("lights-unknown")){
            state.positionLightsOn=scenario.equals("lights-position")||scenario.equals("lights-on");
            state.lowBeamOn=scenario.equals("lights-low")||scenario.equals("lights-on");
            state.highBeamOn=scenario.equals("lights-high")||scenario.equals("lights-on");
        }
        if(scenario.startsWith("range-")){
            state.rangeMode=scenario.equals("range-manual")?RangeEstimator.Mode.MANUAL:scenario.startsWith("range-auto")?RangeEstimator.Mode.AUTO:RangeEstimator.Mode.SYSTEM;
            state.rangeManualFactor=.75;state.rangeAutoWindowKm=50;
            RangeEstimator.Result range=RangeEstimator.evaluate(state.rangeMode,state.systemRangeKm,state.rangeManualFactor,RangeEstimator.DEFAULT_NOMINAL_CAPACITY_KWH,state.socPercent,state.batterySohPercent,50,scenario.equals("range-auto-insufficient")?new int[51]:state.history50);
            state.rangeKm=range.rangeKm;state.rangeEstimated=range.estimated;state.rangeStatus=range.status;
            state.rangeAvailableEnergyKwh=range.availableEnergyKwh;state.rangeConsumptionKwhPer100Km=range.consumptionKwhPer100Km;
        }
        for(int i=0;i<4;i++){state.tirePressureKpa[i]=i<2?242.0:245.0;state.tireTempC[i]=12.0;state.doorsOpen[i]=false;state.tireCommunicationFault[i]=false;state.tirePressureWarning[i]=0;}
        state.trunkOpen=false;state.chargePortsOpen[0]=false;state.chargePortsOpen[1]=false;state.connectorsPresent[0]=false;state.connectorsPresent[1]=false;
        TripStatistics trip=new TripStatistics();trip.restore(36.2,87.0,6.04,36.2,false,System.currentTimeMillis(),2,false);trip.restoreOdometer(461203,461571);state.trip=trip.snapshot();
        if("saved".equals(scenario)){
            // Copied from saved carinfo_snapshot_final.json; these are not live readings.
            state.socPercent=TelemetryCodec.soc(710);state.batteryVoltage=TelemetryCodec.voltage(3750);state.speedKmh=TelemetryCodec.speed(0);
            state.trip=null;state.heaterEnabled=null;state.batteryFuelHeating=null;state.fuelLevel=null;
            state.trunkOpen=null;
            state.history10=new int[]{0,32,29,25,2,7,0,25,12,24,13,51,12,15,3,25,38,24,17,47,0,1,26,49,49,9,25,2,0,12,10,25,0,0,22,25,3,2,2,51,1,8,26,3,25,0,13,14,1,19,25};
            state.history50=new int[]{21,23,15,17,22,13,24,20,14,16,10,18,21,13,14,18,32,15,15,13,25,13,18,11,14,10,15,21,14,26,30,7,25,20,13,16,20,21,16,19,24,17,9,23,21,24,17,9,11,18,10};
            state.history100=new int[]{14,21,19,19,24,17,12,17,24,24,9,16,17,18,18,17,15,17,18,16,15,18,14,20,25,18,19,20,18,17,13,20,14,25,15,19,15,12,13,17,28,16,16,18,18,21,13,22,21,10,14};
            state.consumption10=TelemetryCodec.stockHistoryAverage(state.history10);state.consumption50=TelemetryCodec.stockHistoryAverage(state.history50);state.consumption100=TelemetryCodec.stockHistoryAverage(state.history100);
            int[] pressure={91,90,91,90},temperature={71,71,71,72};
            for(int i=0;i<4;i++){state.tirePressureKpa[i]=TelemetryCodec.tirePressure(pressure[i],0);state.tireTempC[i]=(double)(temperature[i]-60);}
        }
        if("charging".equals(scenario)||"doors".equals(scenario)){
            state.charging=true;state.chargeMinutesRemaining=720;state.batteryFuelHeating=true;state.fuelLevel=0;state.doorsOpen[0]=true;state.trunkOpen=true;state.chargePortsOpen[1]=true;state.connectorsPresent[1]=true;
        }
        if("trunk".equals(scenario))state.trunkOpen=true;
        if("trunk-unknown".equals(scenario))state.trunkOpen=null;
        if("doors".equals(scenario)){for(int i=0;i<4;i++)state.doorsOpen[i]=true;state.chargePortsOpen[0]=true;state.connectorsPresent[0]=true;}
        if("temperature".equals(scenario)){
            state.batteryTempC=26.1;state.temperatureHistoryNowElapsedMs=3600000;
            state.temperatureHistoryElapsedMs=new long[121];state.temperatureHistoryC=new Double[121];
            for(int i=0;i<121;i++){state.temperatureHistoryElapsedMs[i]=2400000L+i*10000;state.temperatureHistoryC[i]=i>=49&&i<=57?null:18.5+i*.061+Math.sin(i*.11)*.4;}
            state.batteryFuelHeating=true;
        }
        return state;
    }
    public static void main(String[] args)throws Exception {
        int width=Integer.parseInt(args[1]),height=Integer.parseInt(args[2]);String scenario=args[3];
        Preferences prefs=new Preferences();final ArrayList<String> actions=new ArrayList<String>();android.content.Context context=new android.content.Context();
        if("apps".equals(scenario)||"mixed-apps".equals(scenario)){String[] packages={"maps","music","settings","radio","camera","navigation"};for(int i=0;i<6;i++)if("apps".equals(scenario)||i==0||i==2||i==5)prefs.putString("app_"+i,"qa."+packages[i]+"/.Main");}
        DashboardView view=new DashboardView(context,new DashboardView.Actions(){public void action(String s){actions.add(s);}},prefs,false);
        check(page(view)==0,"Consumption is the default detail page");
        check(tripPage(view)==0,"Current ignition trip is the default trip page");
        check(batteryMetric(view)==1,"Charge is the default battery metric");
        FrameLayout parent=new FrameLayout(context);parent.addView(view,new FrameLayout.LayoutParams(width,height));
        VehicleState state=fixture(scenario);view.setVehicle(state);
        view.setControls(controlsFixture(scenario));
        if(!"unknown".equals(scenario))view.setMedia(new MediaState(true,true,false,1,false,"Дорога домой","Любимый плейлист","В пути","Телефон",76000,218000,0,"Подключено"));
        view.layout(0,0,width,height);
        check(actions.isEmpty(),"Constructing and laying out the dashboard never dispatches an action");
        int selected=scenario.startsWith("controls-")?controlsPage(view):"temperature".equals(scenario)||"temperature-unknown".equals(scenario)||scenario.startsWith("insulation-")||"overview-unknown".equals(scenario)?1:"tyres".equals(scenario)||"doors".equals(scenario)?2:0;
        target(view,"detail:"+selected).performClick();
        int selectedTrip="odometer".equals(scenario)?1:"trip-a".equals(scenario)?2:"trip-b".equals(scenario)?3:0;for(int i=0;i<selectedTrip;i++)target(view,"trip_next").performClick();
        if("battery-health".equals(scenario)||"battery-health-unknown".equals(scenario))selectBattery(view,3);else if("battery-voltage".equals(scenario))selectBattery(view,2);else if("battery-energy".equals(scenario))selectBattery(view,0);
        BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);Canvas canvas=drawSurface(view,image);
        ImageIO.write(image,"png",new File(args[0]));
        System.out.println("Rendered actual DashboardView.Surface: "+width+"x"+height+" scenario="+scenario+" text-outside-canvas="+canvas.overflow.size());
        for(String overflow:canvas.overflow)System.out.println("OVERFLOW "+overflow);
        check(canvas.overflow.isEmpty(),"All text stays inside canvas");
        chartSegments(view,canvas,scenario);
        visibleSignals(view,canvas,scenario,state);
        batteryDrawing(view,canvas,state);
        dockDrawing(view,canvas);
        overviewLayout(view,canvas,state);
        controlsDrawing(view,canvas,state,scenario);
        if("demo".equals(scenario)){modeContrast(view);schematicLightRoofStates();}
        if("demo".equals(scenario)||scenario.startsWith("controls-"))controlsIsolation(view,actions);
        callbacks(view,prefs,actions);swipes(view,parent);tripControls(view,parent);tripResetActions(view,actions);capabilityGating(view);schematicChargingIsolation();batteryLifecycle(view);
        System.out.println("Passed "+assertions+" drawing / real button and swipe callback assertions");
    }
}
