package ir.dualworkspace.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final int APPS=0, GALLERY=1, FILES=2, PICK=11, EXPORT=12;
    private static final int BG=0xfff5f7fa, INK=0xff14243b, MUTED=0xff526578, WHITE=0xffffffff;
    private SharedPreferences prefs;
    private VaultStore vault;
    private String space="cafe", pickerSpace="cafe", exportSpace, exportId;
    private int page=APPS;
    private LinearLayout root;
    private final ExecutorService thumbnails=Executors.newFixedThreadPool(2);
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private boolean busy=false;
    private final android.util.LruCache<String, Bitmap> cache=new android.util.LruCache<String, Bitmap>(12*1024*1024) {
        @Override protected int sizeOf(String k,Bitmap v) { return v.getByteCount(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("workspaces",MODE_PRIVATE);
        vault=new VaultStore(this);
        space=prefs.getString("active","cafe");
        if (!"library".equals(space)) space="cafe";
        if (state!=null) {
            page=state.getInt("page",APPS);
            pickerSpace=state.getString("pickerSpace",space);
            exportSpace=state.getString("exportSpace");
            exportId=state.getString("exportId");
        }
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        render();
        if (state==null) handleShared(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); handleShared(intent);
    }

    @Override protected void onResume() {
        super.onResume(); if (prefs!=null && !busy) render();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page",page); state.putString("pickerSpace",pickerSpace);
        state.putString("exportSpace",exportSpace); state.putString("exportId",exportId);
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config); render();
    }

    @Override protected void onDestroy() {
        thumbnails.shutdownNow(); io.shutdown(); super.onDestroy();
    }

    private int dp(float val) { return Math.round(val*getResources().getDisplayMetrics().density); }
    private String label(String id) { return "library".equals(id) ? "کتابخانه" : "کافی‌نت"; }
    private String other(String id) { return "library".equals(id) ? "cafe" : "library"; }
    private int accent(String id) { return "library".equals(id) ? 0xff197653 : 0xff1759a5; }
    private int tint(String id) { return "library".equals(id) ? 0xffe5f4eb : 0xffe5effa; }
    private int accent() { return accent(space); }
    private void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private void activate(String id) { space=id; prefs.edit().putString("active",id).apply(); render(); }

    private GradientDrawable rounded(int color,int radius) {
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private GradientDrawable bordered(int color,int border,int radius) {
        GradientDrawable d=rounded(color,radius); d.setStroke(dp(1),border); return d;
    }
    private LinearLayout col() { LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout row() { LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v; }
    private void gap(LinearLayout parent,int h) { View v=new View(this);parent.addView(v,new LinearLayout.LayoutParams(1,dp(h))); }
    private TextView text(String s,int size,int color,boolean bold) {
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        if(bold)t.setTypeface(null,Typeface.BOLD);
        return t;
    }
    private TextView button(String s,int fg,int bg,Runnable run) {
        TextView v=text(s,14,fg,true); v.setGravity(Gravity.CENTER);
        v.setPadding(dp(12),dp(12),dp(12),dp(12));v.setMinHeight(dp(48));
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000),rounded(bg,14),null));
        v.setClickable(true);v.setFocusable(true);
        v.setOnClickListener(w->run.run());return v;
    }
    private void full(LinearLayout parent,View child) { parent.addView(child,new LinearLayout.LayoutParams(-1,-2)); }
    private void weighted(LinearLayout parent,View child) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(dp(3),0,dp(3),0);parent.addView(child,p);
    }
    private LinearLayout surface(int color,int border) {
        LinearLayout v=col();v.setPadding(dp(15),dp(15),dp(15),dp(15));v.setBackground(bordered(color,border,18));return v;
    }

    private void render() {
        if (isDestroyed()) return;
        root=col();root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);root.setBackgroundColor(BG);
        root.setPadding(dp(16),dp(15),dp(16),dp(10));
        setContentView(root);
        LinearLayout top=row();
        LinearLayout brand=col();
        full(brand,text("دو محیط کاری",23,INK,true));
        full(brand,text("کافی‌نت و کتابخانه",12,MUTED,false));
        top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(button("خانه گوشی",INK,WHITE,this::phoneHome));
        full(root,top);gap(root,15);
        LinearLayout spaces=row();
        for(String id:new String[]{"cafe","library"}) {
            boolean active=space.equals(id);
            TextView pill=button(label(id),active?WHITE:accent(id),active?accent(id):tint(id),()->activate(id));
            pill.setContentDescription(label(id)+(active?"، انتخاب شده":""));
            weighted(spaces,pill);
        }
        full(root,spaces);gap(root,12);
        List<VaultStore.Entry> entries=vault.list(space);
        Set<String> selected=selected(space);
        LinearLayout hero=surface(tint(space),tint(space));
        full(hero,text(label(space),22,accent(),true));gap(hero,4);
        long media=0;for(VaultStore.Entry e:entries) if(e.isMedia()) media++;
        full(hero,text(selected.size()+" برنامه   •   "+media+" عکس و ویدیو   •   "+(entries.size()-media)+" فایل",13,INK,false));
        full(root,hero);gap(root,14);
        LinearLayout tabs=row();
        String[] titles={"برنامه‌ها","گالری","فایل‌ها"};
        for(int i=0;i<3;i++) {
            final int which=i;
            TextView tab=button(titles[i],page==i?accent():MUTED,page==i?tint(space):WHITE,()->{page=which;render();});
            tab.setContentDescription(titles[i]+(page==i?"، انتخاب شده":""));
            weighted(tabs,tab);
        }
        full(root,tabs);gap(root,10);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout body=col();body.setPadding(dp(1),dp(2),dp(1),dp(15));
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        if(page==APPS) showApps(body,selected);
        else showVault(body,entries,page==GALLERY);
    }

    private void phoneHome() {
        Intent i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch(Exception e) { finish(); }
    }

    private Set<String> selected(String id) {
        return new HashSet<>(prefs.getStringSet("apps_"+id,Collections.emptySet()));
    }
    private void saveSelected(String id,Set<String> set) {prefs.edit().putStringSet("apps_"+id,new HashSet<>(set)).apply();}

    private static final class Installed {
        final String name,pkg,activity; final Drawable icon;
        Installed(String name,String pkg,String activity,Drawable icon){this.name=name;this.pkg=pkg;this.activity=activity;this.icon=icon;}
    }
    private List<Installed> installed() {
        Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm=getPackageManager(); Map<String,Installed> map=new LinkedHashMap<>();
        for(ResolveInfo info:pm.queryIntentActivities(launcher,0)) {
            String pkg=info.activityInfo.packageName;
            if(pkg.equals(getPackageName())||map.containsKey(pkg)) continue;
            try { map.put(pkg,new Installed(info.loadLabel(pm).toString(),pkg,info.activityInfo.name,info.loadIcon(pm))); }
            catch(Exception ignored) {}
        }
        List<Installed> result=new ArrayList<>(map.values());
        result.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        return result;
    }

    private void showApps(LinearLayout body,Set<String> selected) {
        LinearLayout heading=row();
        TextView title=text("برنامه‌های این محیط",17,INK,true);
        heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(button("+ انتخاب برنامه",WHITE,accent(),this::chooseApps));
        full(body,heading);gap(body,12);
        List<Installed> visible=new ArrayList<>();
        for(Installed app:installed()) if(selected.contains(app.pkg)) visible.add(app);
        if(visible.isEmpty()) {
            LinearLayout empty=surface(WHITE,0xffe1e7ef);
            full(empty,text("هنوز برنامه‌ای انتخاب نشده",18,INK,true));gap(empty,7);
            full(empty,text("برنامه‌های نصب‌شده روی گوشی را انتخاب کنید. همان حساب‌ها و اطلاعات فعلی باقی می‌مانند.",14,MUTED,false));
            gap(empty,16);full(empty,button("انتخاب برنامه‌ها",accent(),tint(space),this::chooseApps));full(body,empty);
        } else {
            for(int i=0;i<visible.size();i+=3) {
                LinearLayout line=row();
                for(int j=0;j<3;j++) {
                    if(i+j>=visible.size()) { weighted(line,new View(this));continue; }
                    Installed app=visible.get(i+j);
                    LinearLayout cell=surface(WHITE,0xffe1e7ef);cell.setGravity(Gravity.CENTER_HORIZONTAL);
                    cell.setMinimumHeight(dp(116));
                    ImageView icon=new ImageView(this);icon.setImageDrawable(app.icon);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    cell.addView(icon,new LinearLayout.LayoutParams(dp(51),dp(51)));
                    gap(cell,9);
                    TextView titleApp=text(app.name,13,INK,true);titleApp.setGravity(Gravity.CENTER);
                    titleApp.setMaxLines(2);titleApp.setEllipsize(TextUtils.TruncateAt.END);full(cell,titleApp);
                    cell.setContentDescription("باز کردن "+app.name);cell.setClickable(true);cell.setFocusable(true);
                    cell.setOnClickListener(v->launch(app));
                    cell.setOnLongClickListener(v->{String id=space;new AlertDialog.Builder(this)
                            .setTitle(app.name).setMessage("فقط میان‌بر از این محیط حذف می‌شود؛ برنامه روی گوشی می‌ماند.")
                            .setPositiveButton("حذف میان‌بر",(d,w)->{Set<String> set=selected(id);set.remove(app.pkg);saveSelected(id,set);render();})
                            .setNegativeButton("انصراف",null).show();return true;});
                    weighted(line,cell);
                }
                full(body,line);gap(body,8);
            }
        }
        gap(body,8);full(body,text("این میان‌برها برنامه‌ها را دوباره نصب نمی‌کنند.",12,MUTED,false));
    }

    private void launch(Installed app) {
        try {
            Intent i=getPackageManager().getLaunchIntentForPackage(app.pkg);
            if(i==null) i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(app.pkg,app.activity));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        } catch(Exception ex) {toast("برنامه در دسترس نیست.");}
    }

    private void chooseApps() {
        final String id=space;final Set<String> chosen=selected(id);
        final List<Installed> all=installed();
        LinearLayout content=col();content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        content.setPadding(dp(12),0,dp(12),0);
        EditText search=new EditText(this);search.setSingleLine(true);search.setHint("جست‌وجوی برنامه");
        full(content,search);
        ListView list=new ListView(this);list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        content.addView(list,new LinearLayout.LayoutParams(-1,Math.min(dp(460),(int)(getResources().getDisplayMetrics().heightPixels*.49))));
        List<Installed> filtered=new ArrayList<>();
        Runnable refresh=()->{
            String q=search.getText().toString().toLowerCase(Locale.ROOT).trim();
            filtered.clear();for(Installed a:all)if(a.name.toLowerCase(Locale.ROOT).contains(q)||a.pkg.contains(q))filtered.add(a);
            List<String> names=new ArrayList<>();for(Installed a:filtered)names.add(a.name);
            list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_multiple_choice,names));
            list.clearChoices();for(int i=0;i<filtered.size();i++)list.setItemChecked(i,chosen.contains(filtered.get(i).pkg));
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){refresh.run();}
            public void afterTextChanged(Editable s){}
        });
        list.setOnItemClickListener((parent,v,position,rowId)->{
            String pkg=filtered.get(position).pkg;
            if(list.isItemChecked(position))chosen.add(pkg);else chosen.remove(pkg);
        });
        refresh.run();
        new AlertDialog.Builder(this).setTitle("برنامه‌های "+label(id)).setView(content)
                .setPositiveButton("ذخیره",(d,w)->{saveSelected(id,chosen);render();})
                .setNegativeButton("انصراف",null).show();
    }

    private void showVault(LinearLayout body,List<VaultStore.Entry> entries,boolean media) {
        LinearLayout header=row();
        header.addView(text(media?"گالری اختصاصی":"فایل‌های اختصاصی",17,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        header.addView(button(media?"+ عکس و ویدیو":"+ افزودن فایل",WHITE,accent(),()->pick(media)));
        full(body,header);gap(body,12);
        boolean found=false;
        for(VaultStore.Entry entry:entries) {
            if(entry.isMedia()!=media)continue;found=true;
            LinearLayout card=row();card.setPadding(dp(10),dp(10),dp(10),dp(10));card.setBackground(bordered(WHITE,0xffe1e7ef,16));
            ImageView image=new ImageView(this);image.setBackground(rounded(tint(space),12));image.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImageResource(media?android.R.drawable.ic_menu_gallery:android.R.drawable.ic_menu_save);
            LinearLayout.LayoutParams thumbP=new LinearLayout.LayoutParams(dp(60),dp(60));thumbP.setMargins(dp(8),0,0,0);
            card.addView(image,thumbP);
            if(entry.isImage()) thumbnail(entry,image);
            LinearLayout details=col();
            TextView name=text(entry.name,14,INK,true);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
            full(details,name);gap(details,3);
            String type=entry.isImage()?"عکس":entry.mime.startsWith("video/")?"ویدیو":"فایل";
            full(details,text(type+"  •  "+android.text.format.Formatter.formatFileSize(this,entry.file.length()),12,MUTED,false));
            card.addView(details,new LinearLayout.LayoutParams(0,-2,1));
            TextView more=button("⋮",accent(),tint(space),()->fileMenu(entry));
            more.setContentDescription("گزینه‌های "+entry.name);card.addView(more);
            card.setClickable(true);card.setFocusable(true);card.setOnClickListener(v->open(entry));
            full(body,card);gap(body,8);
        }
        if(!found) {
            LinearLayout empty=surface(WHITE,0xffe1e7ef);
            full(empty,text(media?"گالری خالی است":"فایلی اضافه نشده",18,INK,true));gap(empty,6);
            full(empty,text("فایل‌های انتخابی فقط داخل همین محیط دسته‌بندی می‌شوند. نسخه اصلی در گوشی حذف نمی‌شود.",14,MUTED,false));
            gap(empty,15);full(empty,button("افزودن "+(media?"عکس یا ویدیو":"فایل"),accent(),tint(space),()->pick(media)));full(body,empty);
        }
        gap(body,8);full(body,text("پیش از حذف برنامه، فایل‌های مهم را با گزینه «خروجی» ذخیره کنید.",12,MUTED,false));
    }

    private void thumbnail(VaultStore.Entry entry,ImageView image) {
        String key=entry.space+"/"+entry.id;image.setTag(key);
        Bitmap previous=cache.get(key);
        if(previous!=null){image.setImageBitmap(previous);return;}
        if(thumbnails.isShutdown())return;
        thumbnails.execute(()->{
            Bitmap bmp=decode(entry.file,260);
            if(bmp!=null){cache.put(key,bmp);runOnUiThread(()->{
                if(!isDestroyed()&&key.equals(image.getTag()))image.setImageBitmap(bmp);
            });}
        });
    }
    private Bitmap decode(File file,int limit) {
        try {
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(file.getPath(),o);
            int div=1;while(Math.max(o.outWidth,o.outHeight)/div>limit*2)div*=2;
            o.inJustDecodeBounds=false;o.inSampleSize=div;o.inPreferredConfig=Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getPath(),o);
        } catch(Exception|OutOfMemoryError e){return null;}
    }

    private void pick(boolean media) {
        pickerSpace=space;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        if(media)i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","video/*"});
        try{startActivityForResult(i,PICK);}catch(Exception ex){toast("انتخاب فایل در گوشی در دسترس نیست.");}
    }

    private List<Uri> uris(Intent intent) {
        LinkedHashSet<Uri> values=new LinkedHashSet<>();
        ClipData clips=intent.getClipData();
        if(clips!=null)for(int i=0;i<clips.getItemCount();i++){Uri u=clips.getItemAt(i).getUri();if(u!=null)values.add(u);}
        if(intent.getData()!=null)values.add(intent.getData());
        if(Intent.ACTION_SEND.equals(intent.getAction())) {
            Object obj=intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if(obj instanceof Uri)values.add((Uri)obj);
        }
        if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            ArrayList<?> objects=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if(objects!=null)for(Object obj:objects)if(obj instanceof Uri)values.add((Uri)obj);
        }
        return new ArrayList<>(values);
    }

    private void handleShared(Intent intent) {
        if(intent==null)return;
        String action=intent.getAction();
        if(!Intent.ACTION_SEND.equals(action)&&!Intent.ACTION_SEND_MULTIPLE.equals(action))return;
        List<Uri> list=uris(intent);
        if(list.isEmpty()){toast("فقط فایل، عکس و ویدیو قابل افزودن است.");return;}
        new AlertDialog.Builder(this).setTitle("ذخیره در کدام محیط؟")
                .setItems(new String[]{"کافی‌نت","کتابخانه"},(dlg,index)->importFiles(index==0?"cafe":"library",list))
                .setNegativeButton("انصراف",null).show();
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if(result!=RESULT_OK||data==null)return;
        if(code==PICK)importFiles(pickerSpace,uris(data));
        if(code==EXPORT&&data.getData()!=null&&exportSpace!=null&&exportId!=null) {
            VaultStore.Entry e=vault.find(exportSpace,exportId);if(e!=null)exportTo(e,data.getData());
        }
    }

    private interface Work { String run() throws Exception; }
    private void task(String title,Work work,Runnable success) {
        if(busy||io.isShutdown()){toast("لطفاً کمی صبر کنید.");return;}
        busy=true;
        ProgressDialog progress=new ProgressDialog(this);
        progress.setMessage(title);progress.setCancelable(false);progress.show();
        io.execute(()->{
            String result;boolean ok=true;
            try{result=work.run();}catch(Exception ex){result="عملیات کامل نشد؛ مجدداً تلاش کنید.";ok=false;}
            final String message=result;final boolean completed=ok;
            runOnUiThread(()->{
                busy=false;if(isDestroyed())return;progress.dismiss();
                if(completed&&success!=null)success.run();
                render();toast(message);
            });
        });
    }

    private void importFiles(String id,List<Uri> values) {
        if(values.isEmpty())return;
        task("در حال افزودن فایل‌ها…",()->{
            int good=0;for(Uri uri:values){try{vault.importUri(id,uri);good++;}catch(Exception ignored){}}
            return good+" فایل ذخیره شد"+(good<values.size()?"؛ "+(values.size()-good)+" فایل ناموفق":"");
        },()->{space=id;prefs.edit().putString("active",id).apply();
            boolean anyMedia=false;for(VaultStore.Entry e:vault.list(id))if(e.isMedia())anyMedia=true;
            if(page==APPS)page=anyMedia?GALLERY:FILES;
        });
    }

    private Uri contentUri(VaultStore.Entry e) {
        return FileProvider.getUriForFile(this,getPackageName()+".files",e.file);
    }
    private void open(VaultStore.Entry e) {
        if(e.isImage()) {
            Bitmap bitmap=decode(e.file,1300);
            if(bitmap!=null){
                ImageView photo=new ImageView(this);photo.setAdjustViewBounds(true);photo.setScaleType(ImageView.ScaleType.FIT_CENTER);photo.setImageBitmap(bitmap);
                photo.setMaxHeight((int)(getResources().getDisplayMetrics().heightPixels*.64));
                new AlertDialog.Builder(this).setTitle(e.name).setView(photo).setPositiveButton("بستن",null)
                        .setNeutralButton("اشتراک‌گذاری",(d,w)->share(e)).show();return;
            }
        }
        try{
            Uri uri=contentUri(e);Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,e.mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri(e.name,uri));
            startActivity(Intent.createChooser(i,"باز کردن فایل"));
        }catch(Exception ex){toast("برنامه مناسبی برای باز کردن فایل پیدا نشد.");}
    }

    private void share(VaultStore.Entry e) {
        try{
            Uri uri=contentUri(e);Intent i=new Intent(Intent.ACTION_SEND).setType(e.mime);
            i.putExtra(Intent.EXTRA_STREAM,uri);i.setClipData(ClipData.newRawUri(e.name,uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i,"اشتراک‌گذاری"));
        }catch(Exception ex){toast("اشتراک‌گذاری فایل ممکن نبود.");}
    }

    private void fileMenu(VaultStore.Entry e) {
        String target=other(e.space);
        new AlertDialog.Builder(this).setTitle(e.name).setItems(new String[]{
                "باز کردن","اشتراک‌گذاری با برنامه‌های گوشی","کپی به "+label(target),"خروجی گرفتن","حذف از این محیط"
        },(d,which)->{
            if(which==0)open(e);
            if(which==1)share(e);
            if(which==2)task("در حال کپی…",()->{vault.copyTo(e,target);return "نسخه‌ای در "+label(target)+" ذخیره شد." ;},null);
            if(which==3)beginExport(e);
            if(which==4)new AlertDialog.Builder(this).setTitle("حذف فایل؟")
                    .setMessage("نسخه داخل این محیط حذف می‌شود. فایل اصلی گوشی دست‌نخورده می‌ماند.")
                    .setNegativeButton("انصراف",null).setPositiveButton("حذف",(dialog,w)->task("در حال حذف…",()->{
                        if(!vault.delete(e))throw new IOException("Delete failed");
                        cache.remove(e.space+"/"+e.id);return "فایل حذف شد.";
                    },null)).show();
        }).show();
    }

    private void beginExport(VaultStore.Entry e) {
        exportId=e.id;exportSpace=e.space;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(e.mime).putExtra(Intent.EXTRA_TITLE,e.name);
        try{startActivityForResult(i,EXPORT);}catch(Exception ex){toast("ذخیره فایل در دسترس نیست.");}
    }
    private void exportTo(VaultStore.Entry e,Uri uri) {
        task("در حال ذخیره خروجی…",()->{
            try(InputStream in=new FileInputStream(e.file);OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                if(out==null)throw new IOException("No destination");VaultStore.copy(in,out);
            }return "فایل خروجی ذخیره شد.";
        },null);
    }
}
