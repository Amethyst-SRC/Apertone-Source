package com.miuicam.recorder.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONException;

import java.util.List;

/** Shared commands for named presets. Data and active selections stay with each editor. */
public final class PresetDialogs {
    public interface Actions {
        void apply(int index);
        void rename(int index, String name) throws JSONException;
        void remove(int index);
    }
    public interface Save { void write(String name) throws JSONException; }

    private final Context context;
    private final int text, muted, accent, inset;
    private final float density;

    public PresetDialogs(Context owner, boolean camera, int ink) {
        context = owner;
        density = owner.getResources().getDisplayMetrics().density;
        inset = dp(camera ? RecorderControls.CAMERA_ROW : RecorderControls.SETTINGS_ROW);
        text = camera ? android.graphics.Color.WHITE : owner.getColor(com.miuicam.recorder.R.color.settings_text);
        muted = camera ? 0xaaffffff : owner.getColor(com.miuicam.recorder.R.color.settings_muted);
        accent = ink;
    }

    private int dp(int value) { return Math.round(value * density); }

    private TextView label(String title, int size, int color) {
        TextView v = new TextView(context);
        v.setText(title);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private void button(LinearLayout row, String label, String name, Runnable click) {
        TextView b = label(label, 13, accent);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setPaddingRelative(dp(5),0,dp(5),0);
        b.setMinWidth(dp(48));
        b.setContentDescription(label+"「"+name+"」");
        b.setOnClickListener(v -> click.run());
        row.addView(b,-2,-2);
    }

    public void confirm(String action, String title, Runnable task) {
        AlertDialog d = new AlertDialog.Builder(context).setTitle(title)
                .setNegativeButton("取消",null).setPositiveButton(action,(dialog,i)->task.run()).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(accent);
    }

    public void save(String suggested, List<String> names, Save task) {
        edit(false, suggested, names, task);
    }

    private void edit(boolean rename, String initial, List<String> names, Save task) {
        EditText input = new EditText(context);
        input.setSingleLine();
        input.setContentDescription("预设名称");
        input.setHint("预设名称");
        input.setText(initial);
        input.setSelectAllOnFocus(true);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        LinearLayout box = new LinearLayout(context);
        box.setPaddingRelative(inset,dp(8),inset,0);
        box.addView(input,-1,dp(52));
        AlertDialog d = new AlertDialog.Builder(context).setTitle(rename?"重命名预设":"保存预设")
                .setView(box).setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(accent);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=input.getText().toString().trim();
            if(name.isEmpty()){input.setError("请输入预设名称");return;}
            if(rename && name.equals(initial)){d.dismiss();return;}
            boolean exists=names.contains(name);
            if(rename && exists){input.setError("该名称已存在");return;}
            Runnable write=()->{
                try{task.write(name);d.dismiss();}
                catch(JSONException ex){input.setError(ex.getMessage());}
            };
            if(exists)confirm("覆盖","覆盖预设「"+name+"」？",write);
            else write.run();
        });
        input.setOnEditorActionListener((v,action,event)->action==EditorInfo.IME_ACTION_DONE
                && d.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
        input.requestFocus();
        input.selectAll();
    }

    /** Built-ins have negative indexes (-1 for the first one) and never expose editing actions. */
    public void manage(List<String> builtIns, List<String> names, int selected, Actions actions) {
        ScrollView scroll = new ScrollView(context);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPaddingRelative(inset,dp(6),inset,dp(6));
        scroll.addView(list,-1,-2);
        AlertDialog d = new AlertDialog.Builder(context).setTitle("管理预设").setView(scroll)
                .setNegativeButton("取消",null).create();
        for(int group=0;group<2;group++){
            boolean fixed=group==0;
            List<String> values=fixed?builtIns:names;
            if(values.isEmpty() && fixed)continue;
            if(!builtIns.isEmpty())list.addView(label(fixed?"内置":"我的预设",13,muted),-1,dp(34));
            if(values.isEmpty())list.addView(label("还没有保存的预设",14,muted),-1,dp(56));
            for(int i=0;i<values.size();i++){
                final int index=fixed?-1-i:i;
                String name=values.get(i);
                LinearLayout row=new LinearLayout(context);
                row.setGravity(Gravity.CENTER_VERTICAL);
                list.addView(row,-1,-2);
                boolean current=!fixed && selected==i;
                TextView title=label(name,15,current?accent:text);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                title.setMinHeight(dp(52));
                title.setSelected(current);
                if(current)title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setContentDescription("应用预设「"+name+"」");
                title.setOnClickListener(v->{d.dismiss();actions.apply(index);});
                row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
                if(!fixed){
                    button(row,"重命名",name,()->{
                        d.dismiss();
                        edit(true,name,names,next->actions.rename(index,next));
                    });
                    button(row,"删除",name,()->confirm("删除","删除预设「"+name+"」？",()->{
                        d.dismiss();
                        actions.remove(index);
                    }));
                }
            }
        }
        d.show();
    }
}
