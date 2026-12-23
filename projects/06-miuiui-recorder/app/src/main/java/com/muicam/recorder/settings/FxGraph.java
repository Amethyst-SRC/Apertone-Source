package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import com.miuicam.recorder.engine.AudioEffectTelemetry;
import com.nbrecorder.audio.FxConfig;
import com.nbrecorder.audio.FxProcessor;
import com.nbrecorder.audio.LimiterWave;
import java.util.Locale;

final class FxGraph extends View {
    enum Type { EQ, COMPRESSOR, LIMITER }

    private static final int[] FREQUENCIES = {20, 100, 1000, 10000, 20000};
    private final Type type;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path(), live = new Path();
    private final float density;
    private final int accent, muted, divider, plot;
    private FxConfig fx;
    private AudioEffectTelemetry telemetry;
    private boolean eqDirty = true;
    private static final int LIVE_GRAY=0x809e9ea4;
    private float[] spectrum;
    private float[] startSpectrum;
    private long transitionStart;
    private int duration=96,historySteps;
    private float fraction=1;
    private String limiterCaption="";
    private boolean limiterDirty=true;
    interface NodeEditor {
        void start(int index);
        void update(double hz,double gain,boolean commit);
    }
    private NodeEditor editor;
    private int moving=-1;
    private float downX,downY,dx,dy;
    private double startHz,startDb;
    private boolean drag,canGain;
    void setNodeEditor(NodeEditor editor){this.editor=editor;}
    private int range = 12;
    private float left, right, top, bottom;

    FxGraph(Context context, Type type, AudioFxStyle style) {
        super(context);
        this.type = type;
        this.accent = style.accent;
        density = getResources().getDisplayMetrics().density;
        muted = style.muted;
        divider = style.divider;
        plot = style.plot;
    }

    void configure(FxConfig config) {
        fx = config;
        limiterDirty=true;
        eqDirty = true;
        invalidate();
    }

    void range(int value) {
        range = value;
        eqDirty = true;
        invalidate();
    }

    void telemetry(AudioEffectTelemetry value,long now) {
        boolean changed=telemetry!=value;
        if(changed){
            AudioEffectTelemetry previous=telemetry;
            telemetry=value;
            transitionStart=now;
            fraction=1;
            if(type==Type.EQ){
                float[] next=value==null?null:value.equalizerSpectrum;
                if(next==null){spectrum=startSpectrum=null;}
                else if(spectrum==null || next.length!=spectrum.length){
                    spectrum=next.clone();startSpectrum=new float[next.length];
                }else{
                    System.arraycopy(spectrum,0,startSpectrum,0,next.length);
                    duration=96;fraction=0;
                }
            }else if(type==Type.LIMITER){
                limiterDirty=true;historySteps=0;
                LimiterWave.Reading before=previous==null?null:previous.limiter;
                LimiterWave.Reading after=value==null?null:value.limiter;
                if(before!=null && after!=null && after.hop==before.hop && after.rate==before.rate && after.rate>0){
                    historySteps=FxMotion.historyShift(before.frames,after.frames,after.hop,
                            after.peaks[0].length-LimiterWave.SECONDS*64);
                    if(historySteps>0){
                        duration=Math.max(1,Math.round(historySteps*after.hop*1000f/after.rate));
                        fraction=0;
                    }
                }
            }
        }
        if(!changed && fraction>=1)return;
        if(fraction<1){
            fraction=FxMotion.progress(now,transitionStart,duration);
            if(type==Type.EQ && spectrum!=null){
                float[] target=value.equalizerSpectrum;
                for(int i=0;i<spectrum.length;i++)
                    spectrum[i]=startSpectrum[i]+(target[i]-startSpectrum[i])*fraction;
            }
        }
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        limiterDirty=true;
        left = px(31);
        right = w - px(type == Type.EQ ? 34 : 15);
        top = px(24);
        bottom = h - px(23);
        eqDirty = true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (fx == null || right <= left) return;
        ink.setTextSize(px(9));
        ink.setColor(plot);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), px(13), px(13), ink);
        switch (type) {
            case EQ: drawEq(canvas); break;
            case COMPRESSOR: drawCompressor(canvas); break;
            case LIMITER: drawLimiter(canvas); break;
        }
    }

    private void drawEq(Canvas canvas) {
        for (int db = -range; db <= range; db += range / 2) {
            horizontal(canvas, db, -range, range);
        }
        for (int hz : FREQUENCIES) {
            float x = x(Math.log10(hz / 20.0) / 3.0);
            line(canvas, x, top, x, bottom, divider);
            caption(canvas, hz >= 1000 ? (hz / 1000) + "k" : Integer.toString(hz), x - px(5), bottom + px(14));
        }
        caption(canvas, "频响 · dB", left, px(13));
        String spectrumTitle = "频谱 · dBFS";
        caption(canvas, spectrumTitle, right - ink.measureText(spectrumTitle), px(13));
        for (int db = -96; db <= 0; db += 24)
            caption(canvas, Integer.toString(db), right + px(6), y(db, -96, 0) + px(3));
        float[] bins = spectrum;
        if (bins != null && bins.length > 1) {
            live.rewind();
            live.moveTo(left, bottom);
            for (int i = 0; i < bins.length; i++) live.lineTo(x(i / (double)(bins.length - 1)), y(bins[i], -96, 0));
            live.lineTo(right, bottom);
            live.close();
            area(canvas, live, LIVE_GRAY);
        }
        if (eqDirty) {
            curve.rewind();
            for (int i = 0; i <= 128; i++) {
                double fraction = i / 128.0;
                double gain = fx.response(20 * Math.pow(1000, fraction), 48000) + (fx.eq ? fx.preGain : 0);
                point(curve, i, x(fraction), y(gain, -range, range));
            }
            eqDirty = false;
        }
        stroke(canvas, curve, fx.eq ? accent : muted);
        if(editor!=null && fx.eq) {
            for(int i=0;i<fx.bands.size();i++){
                FxConfig.Band b=fx.bands.get(i);
                if(!b.enabled)continue;
                float x=nodeX(b),y=nodeY(b);
                ink.setColor(0xff212125);
                canvas.drawCircle(x,y,px(i==moving?8:6),ink);
                ink.setColor(accent);
                canvas.drawCircle(x,y,px(i==moving?6:4),ink);
            }
        }
    }

    private void drawCompressor(Canvas canvas) {
        for (int db = -60; db <= 0; db += 12) {
            horizontal(canvas, db, -60, 0);
            float x = x((db + 60) / 60.0);
            line(canvas, x, top, x, bottom, divider);
            caption(canvas, Integer.toString(db), x - px(6), bottom + px(14));
        }
        line(canvas, left, bottom, right, top, divider);
        float threshold = x((fx.threshold + 60) / 60);
        line(canvas, threshold, top, threshold, bottom, divider);
        double makeup = fx.autoMakeup && telemetry != null ? telemetry.compressorMakeupDb : fx.autoMakeup ? 0 : fx.makeup;
        curve.rewind();
        for (int i = 0; i <= 64; i++) {
            double input = -60 + 60 * i / 64.0;
            double output = input + FxProcessor.compressorReduction(input, fx.threshold, fx.ratio, fx.knee) + makeup;
            point(curve, i, x(i / 64.0), y(output, -60, 0));
        }
        stroke(canvas, curve, fx.compressor ? accent : muted);
        if (telemetry != null && fx.compressor) {
            double input = telemetry.compressorInputDb;
            double output = input + telemetry.compressorReductionDb + makeup;
            ink.setColor(accent);
            canvas.drawCircle(x(Math.max(0, Math.min(1, (input + 60) / 60))), y(output, -60, 0), px(4), ink);
        }
        double reduction = telemetry == null || !fx.compressor ? 0 : Math.abs(telemetry.compressorReductionDb);
        caption(canvas, String.format(Locale.ROOT, "输入 → 输出    GR %.1f dB", reduction), left, px(13));
    }

    private void drawLimiter(Canvas canvas) {
        for (int db = -60; db <= 0; db += 12) horizontal(canvas, db, -60, 0);
        float roof = y(fx.ceiling, -60, 0);
        LimiterWave.Reading input = telemetry == null ? null : telemetry.limiter;
        boolean available=input!=null && input.peaks[0].length>1;
        if(limiterDirty){
            double reduction=0;
            if(available){
                limiterPath(live,input.peaks[0]);
                limiterPath(curve,input.peaks[1]);
                int length=input.peaks[0].length;
                for(int i=Math.max(0,length-12);i<length;i++)
                    if(input.peaks[1][i]>.00001)
                        reduction=Math.max(reduction,db(input.peaks[0][i])-db(input.peaks[1][i]));
            }
            limiterCaption=String.format(Locale.ROOT,"上限 %.1f dBFS    GR %.1f dB",fx.ceiling,reduction);
            limiterDirty=false;
        }
        if(available){
            // Slide the measured history using its guard bins, preserving transient heights.
            canvas.save();
            canvas.clipRect(left,top,right,bottom);
            canvas.translate((1-fraction)*historySteps*(right-left)/(LimiterWave.SECONDS*64-1),0);
            area(canvas,live,0x509e9ea4);
            area(canvas,curve,LIVE_GRAY);
            canvas.restore();
        }
        line(canvas,left,roof,right,roof,fx.limiter?accent:muted);
        caption(canvas,limiterCaption,left,px(13));
        caption(canvas,"输入 / 输出 · 最近 6 秒",left,bottom+px(14));
    }

    private void limiterPath(Path path,float[] values){
        int start=Math.max(0,values.length-LimiterWave.SECONDS*64);
        path.rewind();
        for(int i=0;i<values.length;i++)
            point(path,i,x((i-start)/(double)(values.length-1-start)),y(db(values[i]),-60,0));
        path.lineTo(right,bottom);
        path.lineTo(x(-start/(double)(values.length-1-start)),bottom);
        path.close();
    }

    private float nodeX(FxConfig.Band b) {return x(Math.log10(b.frequency/20)/3);}
    private float nodeY(FxConfig.Band b) {return y(b.type<3?b.gain:0,-range,range);}

    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        if(editor==null || fx==null || !fx.eq || right<=left || bottom<=top)return false;
        int action=e.getActionMasked();
        if(action==android.view.MotionEvent.ACTION_DOWN){
            moving=-1;
            double best=px(17);
            downX=e.getX();downY=e.getY();
            for(int i=0;i<fx.bands.size();i++){
                FxConfig.Band b=fx.bands.get(i);
                double d=Math.hypot(nodeX(b)-downX,nodeY(b)-downY);
                if(b.enabled && d<best){moving=i;best=d;}
            }
            if(moving<0)return false;
            FxConfig.Band band=fx.bands.get(moving);
            startHz=band.frequency;
            startDb=band.gain;
            canGain=band.type<3;
            dx=dy=0;
            drag=false;
            getParent().requestDisallowInterceptTouchEvent(true);
            editor.start(moving);
            invalidate();
            return true;
        }
        if(moving<0)return false;
        boolean end=action==android.view.MotionEvent.ACTION_UP || action==android.view.MotionEvent.ACTION_CANCEL;
        if(action!=android.view.MotionEvent.ACTION_CANCEL && e.getPointerCount()==1) {
            dx=e.getX()-downX;dy=downY-e.getY();
        }
        if(!drag && Math.hypot(dx,dy)>px(3))drag=true;
        if(drag && (action==android.view.MotionEvent.ACTION_MOVE || end)){
            double hz=startHz*Math.pow(1000,dx/(right-left));
            editor.update(hz,canGain?startDb+dy*(2*range)/(bottom-top):startDb,end);
        }
        if(end){
            moving=-1;
            getParent().requestDisallowInterceptTouchEvent(false);
            invalidate();
        }
        return true;
    }

    private void horizontal(Canvas canvas, int value, int min, int max) {
        float y = y(value, min, max);
        line(canvas, left, y, right, y, divider);
        caption(canvas, Integer.toString(value), px(7), y + px(3));
    }

    private void caption(Canvas canvas, String text, float x, float y) {
        ink.setColor(muted);
        canvas.drawText(text, x, y, ink);
    }

    private void line(Canvas canvas, float x, float y, float x2, float y2, int color) {
        ink.setColor(color);
        ink.setStrokeWidth(px(1));
        canvas.drawLine(x, y, x2, y2, ink);
    }

    private void area(Canvas canvas, Path path, int color) {
        ink.setColor(color);
        canvas.drawPath(path, ink);
    }

    private void stroke(Canvas canvas, Path path, int color) {
        ink.setColor(color);
        ink.setStrokeWidth(px(1.65f));
        ink.setStyle(Paint.Style.STROKE);
        canvas.drawPath(path, ink);
        ink.setStyle(Paint.Style.FILL);
    }

    private static void point(Path path, int i, float x, float y) {
        if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
    }

    private static double db(float peak) { return 20 * Math.log10(Math.max(.000001, peak)); }
    private float px(float dp) { return dp * density; }
    private float x(double fraction) { return left + (float)fraction * (right - left); }
    private float y(double value, int min, int max) {
        return bottom - (float)Math.max(0, Math.min(1, (value - min) / (max - min))) * (bottom - top);
    }
}
