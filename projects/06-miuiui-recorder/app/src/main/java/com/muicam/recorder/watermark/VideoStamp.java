package com.miuicam.recorder.watermark;

import android.content.Context;
import android.graphics.*;
import com.miuicam.recorder.engine.MeterInput;
import com.miuicam.recorder.settings.CameraSettings;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;

import static com.miuicam.recorder.watermark.StampLayout.*;

/** One immutable snapshot, either for the settings sample or for one recording segment. */
public final class VideoStamp {
    public static final int DEFAULT_MARKER = 0xffe4002b;
    public interface Input { MeterInput current(); }
    public final int rotation;
    private final StampLayout layout;
    private final int color;
    private final String title,detail;
    private final String[] photoLines;
    private final boolean audio;
    private final Input input;
    private final Context app;
    private static Typeface medium,regular;

    public MeterInput input(){return audio&&input!=null?input.current():null;}

    /** Resolve old mode defaults before a change of mode. Never borrow a saved custom title. */
    public static JSONObject normalize(JSONObject o){
        int type=mode(o.optInt("type"));
        try{
            o.put("type",type);
            o.put("position",position(o.optInt("position",-1),type));
            o.put("scale",clamp(o.optInt("scale",100),60,140));
            o.put("opacity",clamp(o.optInt("opacity",90),20,100));
        }catch(JSONException e){throw new IllegalArgumentException(e);}
        return o;
    }
    public static JSONObject read(CameraSettings prefs){
        try{return normalize(new JSONObject(prefs.get("video.stamp","{}")));}
        catch(JSONException ignored){return normalize(new JSONObject());}
    }
    public static VideoStamp active(Context context,CameraSettings prefs,int rotation,String spec,Input input){
        JSONObject o=read(prefs);
        if(!o.optBoolean("on"))return null;
        VideoStamp stamp=new VideoStamp(context,o,rotation,spec,input);
        return stamp.empty()?null:stamp;
    }
    public VideoStamp(Context context,JSONObject o,int degrees,String spec,Input input){
        this(context,o,degrees,spec,input,null);
    }
    VideoStamp(Context context, JSONObject o, String[] lines){
        this(context,o,0,"",null,lines);
    }
    private VideoStamp(Context context,JSONObject o,int degrees,String spec,Input input,String[] lines){
        app=context.getApplicationContext();
        photoLines=lines==null?null:lines.clone();
        this.input=input;
        rotation=(degrees%360+360)%360;
        int type=mode(o.optInt("type"));
        layout=new StampLayout(position(o.optInt("position",-1),type),
                o.optInt("opacity",90),o.optInt("scale",100));
        color=o.optInt("color",DEFAULT_MARKER)|0xff000000;
        if(photoLines!=null){
            title=detail="";
            audio=false;
            return;
        }
        title=clean(o.optString(type==CUSTOM?"title":"techTitle",""));
        detail=type==CUSTOM?clean(o.optString("subtitle","")):
                o.optBoolean("video",true)?"VIDEO "+clean(spec):"";
        audio=type==TECH&&o.optBoolean("audio",true);
    }
    private boolean empty(){return title.isEmpty()&&detail.isEmpty()&&!audio;}

    public RectF place(int w,int h,int bw,int bh){
        float unit=Math.min(w,h)/(float)EDGE;
        float x=layout.x(w,bw,unit),y=layout.y(h,bh,unit);
        return new RectF(x,y,x+bw*unit,y+bh*unit);
    }
    private static synchronized Typeface latin(Context app,boolean heading){
        if(medium==null)medium=Typeface.createFromAsset(app.getAssets(),"fonts/Oxanium-Medium.ttf");
        if(regular==null)regular=Typeface.createFromAsset(app.getAssets(),"fonts/Oxanium-Regular.ttf");
        return heading?medium:regular;
    }
    private static boolean isLatin(char c){
        return c<0x0250;
    }

    /** Bounds and advances are from the same font runs that will actually be drawn.
     * Align the visible ink, including mixed Chinese/Latin lines with different bearings. */
    private static final class Line {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        final Typeface face;
        final RectF ink=new RectF();
        String value;
        float y;
        Line(String source,Typeface face,float size,StampLayout layout){
            this.face=face;
            pen.setTextSize(size*layout.scale);
            pen.setColor(Color.WHITE);
            pen.setAlpha(layout.alpha);
            int end=source.offsetByCodePoints(0,Math.min(512,source.codePointCount(0,source.length())));
            measure(end==source.length()?source:source.substring(0,end)+"…");
            if(ink.width()<=layout.limit)return;
            int lo=0,hi=source.codePointCount(0,end);
            while(lo+1<hi){
                int mid=(lo+hi)/2;
                measure(source.substring(0,source.offsetByCodePoints(0,mid))+"…");
                if(ink.width()>layout.limit)hi=mid;else lo=mid;
            }
            measure(source.substring(0,source.offsetByCodePoints(0,lo))+"…");
        }
        void measure(String text){
            value=text;ink.setEmpty();runs(null,0,0);
        }
        void runs(Canvas canvas,float x,float baseline){
            Rect bounds=canvas==null?new Rect():null;
            for(int i=0,j;i<value.length();i=j){
                boolean latin=isLatin(value.charAt(i));
                j=i+1;
                while(j<value.length()&&isLatin(value.charAt(j))==latin)j++;
                pen.setTypeface(latin?face:Typeface.DEFAULT);
                if(canvas==null){
                    pen.getTextBounds(value,i,j,bounds);
                    if(!bounds.isEmpty())ink.union(x+bounds.left,bounds.top,x+bounds.right,bounds.bottom);
                }else canvas.drawText(value,i,j,x,baseline,pen);
                x+=pen.measureText(value,i,j);
            }
        }
    }
    private void add(ArrayList<Line> lines,String value,float size,boolean heading){
        if(value.isEmpty())return;
        Line line=new Line(value,latin(app,heading),size,layout);
        if(!line.ink.isEmpty())lines.add(line);
    }
    public Bitmap render(MeterInput route,String lastInput){
        if(photoLines==null && empty())return null;
        ArrayList<Line> lines=new ArrayList<>(4);
        if(photoLines!=null){
            // Give the first visible row the title weight. Empty rows never reserve height.
            for(String value:photoLines) add(lines,value,lines.isEmpty()?40:27,lines.isEmpty());
        }else{
            add(lines,title,40,true);
            add(lines,detail,27,false);
            if(audio)add(lines,"IN "+clean(route==null?lastInput:route.info()),24,false);
        }
        if(lines.isEmpty())return Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        float height=0,widest=0;
        for(int i=0;i<lines.size();i++){
            Line line=lines.get(i);
            if(i>0)height+=(i==1&&(photoLines!=null||!title.isEmpty())?12:9)*layout.scale;
            line.y=PAD+height-line.ink.top;
            height+=line.ink.height();
            widest=Math.max(widest,line.ink.width());
        }
        int width=2*PAD+(int)Math.ceil(widest+layout.indent);
        Bitmap bitmap=Bitmap.createBitmap(width,2*PAD+(int)Math.ceil(height),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        if(layout.bar>0){
            Paint mark=new Paint(Paint.ANTI_ALIAS_FLAG);
            mark.setColor(color);mark.setAlpha(layout.alpha);
            float left=layout.barX(width);
            canvas.drawRect(left,PAD,left+layout.bar,PAD+height,mark);
        }
        for(Line line:lines){
            float x=layout.left(width,line.ink.width())-line.ink.left;
            line.runs(canvas,x,line.y);
        }
        return bitmap;
    }
}
