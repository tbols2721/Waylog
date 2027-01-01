package app.waylog.tracker;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** Bundled, read-only instructions. No route data, permissions, links or network access. */
final class HelpGuide {
    record Article(String id, String group, String title, String path, List<String> steps,
                   String limits, String keywords) {
        boolean matches(String query) {
            String haystack=(group+" "+title+" "+path+" "+android.text.TextUtils.join(" ",steps)+" "+limits+" "+keywords)
                    .toLowerCase(Locale.ROOT);
            for (String token:query.toLowerCase(Locale.ROOT).trim().split("\\s+"))
                if (!haystack.contains(token)) return false;
            return true;
        }
    }

    static List<Article> load(Context context) throws Exception {
        try (InputStream input=context.getAssets().open("help-guide.json")) {
            // Bundled asset only; bound the read even if packaging changes accidentally.
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            byte[] chunk=new byte[4096];
            int n;
            while ((n=input.read(chunk))!=-1) {
                if(buffer.size()+n>131072) throw new IllegalArgumentException("Guide too large");
                buffer.write(chunk,0,n);
            }
            byte[] bytes=buffer.toByteArray();
            JSONObject root=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
            if (root.getInt("schema")!=1) throw new IllegalArgumentException("Unknown guide schema");
            JSONArray rows=root.getJSONArray("articles");
            if (rows.length()==0 || rows.length()>80) throw new IllegalArgumentException("Guide size");
            List<Article> result=new ArrayList<>();
            HashSet<String> ids=new HashSet<>();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                String id=row.getString("id");
                if (!ids.add(id)) throw new IllegalArgumentException("Duplicate guide entry");
                JSONArray platform=row.getJSONArray("platforms");
                boolean android=false;
                for(int j=0;j<platform.length();j++) if ("android".equals(platform.getString(j))) android=true;
                if (!android) continue;
                JSONArray parts=row.getJSONArray("steps");
                List<String> steps=new ArrayList<>();
                for(int j=0;j<parts.length();j++) steps.add(parts.getString(j));
                result.add(new Article(id,row.getString("group"),row.getString("title"),
                    row.getString("path"),Collections.unmodifiableList(steps),row.getString("limits"),row.getString("keywords")));
            }
            return Collections.unmodifiableList(result);
        }
    }

    private final MainActivity a;
    private final List<Article> articles;
    private final Runnable parent;
    HelpGuide(MainActivity a,Runnable parent) {
        this.a=a; this.parent=parent;
        List<Article> loaded;
        try { loaded=load(a); } catch (Exception e) { loaded=Collections.emptyList(); }
        articles=loaded;
    }

    void show(String query) {
        Ui.Sheet sheet=a.ui.new Sheet("Help & guide",parent);
        sheet.line("Learn Waylog at your own pace. This guide is stored on your phone and works offline.",false);
        EditText input=new EditText(a);
        input.setTextColor(Ui.INK);input.setHintTextColor(Ui.MUTED);
        input.setHint("Search help");
        input.setContentDescription("Search help");
        input.setSingleLine(true);input.setTextSize(16);input.setMinimumHeight(a.ui.dp(52));
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setSaveEnabled(false);
        sheet.content.setFocusableInTouchMode(true);
        sheet.content.addView(input,a.ui.row(-2));
        LinearLayout results=a.ui.stack(true);
        sheet.content.addView(results,a.ui.row(-2));
        Runnable update=()->{
            String value=input.getText().toString();
            results.removeAllViews();
            if(articles.isEmpty()){
                results.addView(a.ui.text("The bundled guide is unavailable in this build.",16,Ui.INK,false),a.ui.row(-2));return;
            }
            String previous="";
            int count=0;
            for (Article article:articles) {
                if(!article.matches(value))continue;
                count++;
                if(!article.group().equals(previous)){
                    TextView heading=a.ui.text(article.group(),17,Ui.INK,true);
                    heading.setPadding(a.ui.dp(6),a.ui.dp(16),0,a.ui.dp(6));
                    androidx.core.view.ViewCompat.setAccessibilityHeading(heading,true);
                    results.addView(heading,a.ui.row(-2));previous=article.group();
                }
                android.widget.Button button=new android.widget.Button(a);
                button.setText(article.title());button.setAllCaps(false);button.setTextSize(16);
                button.setTextColor(Ui.INK);button.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.START);
                button.setPadding(a.ui.dp(16),a.ui.dp(14),a.ui.dp(16),a.ui.dp(14));
                button.setMinimumHeight(a.ui.dp(52));
                a.ui.clickable(button,Ui.WHITE,12);
                button.setOnClickListener(v->{sheet.dialog.dismiss();detail(article,value);});
                results.addView(button,a.ui.row(-2));
                a.ui.rule(results,16);
            }
            if(count==0)results.addView(a.ui.text("No matching guides. Try another search.",16,Ui.INK,false),a.ui.row(-2));
        };
        input.setText(query);
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){update.run();}
            public void afterTextChanged(Editable s){}
        });
        update.run();
        sheet.content.requestFocus(); // Do not raise the keyboard until search is selected.
        sheet.show();
    }

    private void detail(Article article,String query) {
        Ui.Sheet sheet=a.ui.new Sheet("Guide topic",()->show(query));
        sheet.line(article.title(),true);
        sheet.line("Where to find it",true);
        sheet.line(article.path(),false);
        sheet.line("Steps",true);
        for (int i=0;i<article.steps().size();i++)
            sheet.line((i+1)+". "+article.steps().get(i),false);
        sheet.line("What to know",true);
        sheet.line(article.limits(),false);
        sheet.show();
    }
}
