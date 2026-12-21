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
    private ScrollView currentScroll;
    private final ExecutorService thumbnails=Executors.newFixedThreadPool(2);
    private final ExecutorService iconExecutor=Executors.newFixedThreadPool(2);
    private final ExecutorService catalogExecutor=Executors.newSingleThreadExecutor();
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Map<String,List<java.lang.ref.WeakReference<ImageView>>> pendingBitmaps=new HashMap<>();
    private final Map<String,List<VaultStore.Entry>> vaultCache=new HashMap<>();
    private List<Installed> appCatalog;
    private boolean catalogLoading=false, catalogDirty=false, registered=false, busy=false;
    private Typeface regularFont, boldFont;
    private int appLimit=30, vaultLimit=30;
    private final android.util.LruCache<String,Bitmap> appIcons=new android.util.LruCache<String,Bitmap>(6*1024*1024){
        @Override protected int sizeOf(String key,Bitmap bitmap){return bitmap.getByteCount();}
    };
    private final BroadcastReceiver appsChanged=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(intent.getData()!=null)appIcons.remove("app/"+intent.getData().getSchemeSpecificPart());
            reloadApps();
        }
    };
    private final android.util.LruCache<String, Bitmap> cache=new android.util.LruCache<String, Bitmap>(12*1024*1024) {
        @Override protected int sizeOf(String k,Bitmap v) { return v.getByteCount(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("workspaces",MODE_PRIVATE);
        vault=new VaultStore(this);
        regularFont=getResources().getFont(R.font.vazirmatn_regular);
        boldFont=getResources().getFont(R.font.vazirmatn_bold);
        space=prefs.getString("active","cafe");
        if (!"library".equals(space)) space="cafe";
        if(managedProfile())space="library";
        if (state!=null) {
            page=state.getInt("page",APPS); mediaFilter=state.getString("mediaFilter","همه");
            pickerSpace=state.getString("pickerSpace",space);
            exportSpace=state.getString("exportSpace");
            exportId=state.getString("exportId");
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        render();
        reloadApps();
        refreshVaults();
        IntentFilter changes=new IntentFilter();
        changes.addAction(Intent.ACTION_PACKAGE_ADDED);
        changes.addAction(Intent.ACTION_PACKAGE_REMOVED);
        changes.addAction(Intent.ACTION_PACKAGE_REPLACED);
        changes.addAction(Intent.ACTION_PACKAGE_CHANGED);
        changes.addDataScheme("package");
        if(Build.VERSION.SDK_INT>=33)registerReceiver(appsChanged,changes,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(appsChanged,changes);
        registered=true;
        if (state==null) handleShared(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); handleShared(intent);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("mediaFilter",mediaFilter); state.putInt("page",page); state.putString("pickerSpace",pickerSpace);
        state.putString("exportSpace",exportSpace); state.putString("exportId",exportId);
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config); render();
    }

    @Override protected void onDestroy() {
        if(registered)unregisterReceiver(appsChanged);
        catalogExecutor.shutdownNow(); iconExecutor.shutdownNow();
        thumbnails.shutdownNow(); io.shutdown(); super.onDestroy();
    }

    private int dp(float val) { return Math.round(val*getResources().getDisplayMetrics().density); }
    private String label(String id) { return "library".equals(id) ? "کتابخانه" : "کافی‌نت"; }
    private String other(String id) { return "library".equals(id) ? "cafe" : "library"; }
    private int accent(String id) { return "library".equals(id) ? 0xff197653 : 0xff1759a5; }
    private int tint(String id) { return "library".equals(id) ? 0xffe5f4eb : 0xffe5effa; }
    private int accent() { return accent(space); }
    private void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private void activate(String id) {
        if(space.equals(id))return;
        clearSelection(); folderFilter=""; space=id; appLimit=30; vaultLimit=30; prefs.edit().putString("active",id).apply(); render();
    }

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
        t.setTypeface(bold?boldFont:regularFont);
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
    private void emptyGridCell(LinearLayout parent) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,0,1);
        p.setMargins(dp(3),0,dp(3),0);parent.addView(new View(this),p);
    }
    private LinearLayout surface(int color,int border) {
        LinearLayout v=col();v.setPadding(dp(15),dp(15),dp(15),dp(15));v.setBackground(bordered(color,border,18));return v;
    }

    private boolean unlocked=false, authenticating=false;
    private Intent pendingShare;
    private static final int UNLOCK=41, ENABLE_LOCK=42;
    private boolean locked(){return prefs.getBoolean("app_lock",false)&&!unlocked;}
    private void authenticate(boolean enable){
        if(authenticating)return;
        android.app.KeyguardManager km=getSystemService(android.app.KeyguardManager.class);
        if(km==null||!km.isDeviceSecure()){toast("ابتدا قفل امن گوشی را در تنظیمات اندروید فعال کنید.");return;}
        authenticating=true;
        if(Build.VERSION.SDK_INT>=30){
            android.hardware.biometrics.BiometricPrompt prompt=new android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("تأیید هویت").setSubtitle("دو محیط کاری")
                .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG|android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL).build();
            prompt.authenticate(new CancellationSignal(),getMainExecutor(),new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
                @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result){authResult(enable,true);}
                @Override public void onAuthenticationError(int code,CharSequence message){authResult(enable,false);}
            });
        }else{
            Intent intent=km.createConfirmDeviceCredentialIntent("تأیید هویت","دو محیط کاری");
            if(intent==null){authenticating=false;return;}
            try{startActivityForResult(intent,enable?ENABLE_LOCK:UNLOCK);}catch(Exception ex){authenticating=false;toast("تأیید هویت در دسترس نیست.");}
        }
    }
    private void authResult(boolean enable,boolean ok){
        authenticating=false;if(isDestroyed()||!ok)return;
        if(enable)prefs.edit().putBoolean("app_lock",true).apply();
        unlocked=true;render();
        Intent share=pendingShare;pendingShare=null;if(share!=null)handleShared(share);
    }
    @Override protected void onStop(){
        super.onStop();
        if(prefs!=null&&prefs.getBoolean("app_lock",false)&&!authenticating){
            unlocked=false;clearSelection();render();
        }
    }
    private void securityMenu(){
        if(!prefs.getBoolean("app_lock",false)){authenticate(true);return;}
        new AlertDialog.Builder(this).setTitle("قفل برنامه").setItems(new String[]{"قفل اکنون","غیرفعال کردن قفل"},(d,w)->{
            if(w==0){unlocked=false;clearSelection();render();}
            else if(unlocked){prefs.edit().putBoolean("app_lock",false).apply();render();}
        }).show();
    }
    private void render() {
        if (isDestroyed()) return;
        if(locked()){
            root=col();root.setGravity(Gravity.CENTER);root.setPadding(dp(24),dp(24),dp(24),dp(24));root.setBackgroundColor(BG);root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);setContentView(root);
            full(root,text("دو محیط کاری — قفل شده",22,INK,true));gap(root,16);full(root,button("باز کردن با تأیید هویت",WHITE,accent(),()->authenticate(false)));return;
        }
        root=col();root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);root.setBackgroundColor(BG);
        root.setPadding(dp(16),dp(15),dp(16),dp(10));
        setContentView(root);
        LinearLayout top=row();
        LinearLayout brand=col();
        full(brand,text("دو محیط کاری",23,INK,true));
        full(brand,text("کافی‌نت و کتابخانه",12,MUTED,false));
        top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(button("خانه گوشی",INK,WHITE,this::phoneHome));
        full(root,top);gap(root,8);
        full(root,button("امنیت و قفل برنامه",accent(),WHITE,this::securityMenu));gap(root,6);
        android.os.UserManager users=getSystemService(android.os.UserManager.class);
        if(users!=null&&users.isManagedProfile()){
            full(root,text("پروفایل کاری اندروید — کتابخانه",13,accent(),true));
        }else{
            full(root,text("پروفایل اصلی اندروید — کافی‌نت",13,accent(),true));
            full(root,button("راه‌اندازی پروفایل کاری آزمایشی",accent(),WHITE,this::setupWorkProfile));
        }
        gap(root,7);
        LinearLayout spaces=row();
        for(String id:new String[]{"cafe","library"}) {
            boolean active=space.equals(id);
            TextView pill=button(label(id),active?WHITE:accent(id),active?accent(id):tint(id),()->activate(id));
            pill.setContentDescription(label(id)+(active?"، انتخاب شده":""));
            weighted(spaces,pill);
        }
        full(root,spaces);gap(root,6);
        if(!profileMatchesWorkspace())full(root,text("دسترسی به فایل‌های قدیمی؛ اجرای برنامه و انتشار رسانه در این محیط محدود است.",12,MUTED,false));
        gap(root,6);
        List<VaultStore.Entry> entries=vaultEntries(space);
        Set<String> selected=selected(space);
        LinearLayout hero=surface(tint(space),tint(space));
        full(hero,text(label(space),22,accent(),true));gap(hero,4);
        long media=0;for(VaultStore.Entry e:entries) if(e.isMedia()) media++;
        String mediaSummary=vaultCache.containsKey(space)?media+" عکس و ویدیو   •   "+(entries.size()-media)+" فایل":"در حال خواندن فایل‌ها…";
        full(hero,text(selected.size()+" برنامه   •   "+mediaSummary,13,INK,false));
        full(root,hero);gap(root,14);
        LinearLayout tabs=row();
        String[] titles={"برنامه‌ها","گالری","فایل‌ها"};
        for(int i=0;i<3;i++) {
            final int which=i;
            TextView tab=button(titles[i],page==i?accent():MUTED,page==i?tint(space):WHITE,()->{if(page!=which){clearSelection();folderFilter="";page=which;appLimit=30;vaultLimit=30;render();}});
            tab.setContentDescription(titles[i]+(page==i?"، انتخاب شده":""));
            weighted(tabs,tab);
        }
        full(root,tabs);gap(root,10);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);currentScroll=scroll;
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout body=col();body.setPadding(dp(1),dp(2),dp(1),dp(15));
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        if(page==APPS) showApps(body,selected);
        else showVault(body,entries,page==GALLERY);
        if(selecting&&page!=APPS)selectionBar();
    }

    private void renderKeepScroll(){
        int y=currentScroll==null?0:currentScroll.getScrollY();
        render();
        ScrollView updated=currentScroll;
        if(updated!=null)updated.post(()->updated.scrollTo(0,y));
    }

    private boolean managedProfile(){
        android.os.UserManager users=getSystemService(android.os.UserManager.class);
        return users!=null&&users.isManagedProfile();
    }
    private boolean profileMatchesWorkspace(){
        return managedProfile()?"library".equals(space):"cafe".equals(space);
    }
    private boolean confirmProfileMatch(){
        if(profileMatchesWorkspace())return true;
        toast("برای اجرای برنامه یا انتشار رسانه، محیط متناظر با پروفایل اندروید را انتخاب کنید.");
        return false;
    }
    private void messengerPanel(){
        String[] packages={"ir.eitaa.messenger","ir.nasim","org.telegram.messenger","com.instagram.android"};
        String[] names={"ایتا","بله","تلگرام","اینستاگرام"};
        LinearLayout content=col();content.setPadding(dp(16),dp(8),dp(16),dp(8));
        full(content,text(managedProfile()?"پیام‌رسان‌های پروفایل کاری":"پیام‌رسان‌های پروفایل اصلی",16,INK,true));
        for(int n=0;n<packages.length;n++){
            final String pkg=packages[n];
            Intent launch=getPackageManager().getLaunchIntentForPackage(pkg);
            boolean available=launch!=null;
            full(content,button(names[n]+(available?" — باز کردن":" — در دسترس نیست"),available?accent():MUTED,WHITE,()->{
                if(!confirmProfileMatch())return;
                if(!available){toast("این برنامه باید در همین پروفایل نصب یا فعال شود.");return;}
                try{startActivity(launch);}catch(Exception ex){toast("اجرای برنامه ممکن نبود.");}
            }));
        }
        new AlertDialog.Builder(this).setView(content).setPositiveButton("بستن",null).show();
    }
    private void setupWorkProfile(){
        android.app.admin.DevicePolicyManager manager=getSystemService(android.app.admin.DevicePolicyManager.class);
        String action=android.app.admin.DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE;
        if(manager==null||!manager.isProvisioningAllowed(action)){
            toast("ایجاد پروفایل کاری در این دستگاه یا وضعیت فعلی مجاز نیست.");return;
        }
        new AlertDialog.Builder(this).setTitle("ایجاد پروفایل کاری")
            .setMessage("اندروید یک محیط کاری مستقل ایجاد می‌کند. فایل‌های فعلی خودکار منتقل نمی‌شوند.")
            .setNegativeButton("انصراف",null).setPositiveButton("ادامه",(d,w)->{
                Intent intent=new Intent(action);
                intent.putExtra(android.app.admin.DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,new ComponentName(this,WorkspaceAdmin.class));
                try{startActivityForResult(intent,30);}catch(Exception ex){toast("راه‌اندازی پروفایل کاری ممکن نبود.");}
            }).show();
    }

    private void phoneHome() {
        Intent i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch(Exception e) { finish(); }
    }

    private Set<String> selected(String id) {
        return new HashSet<>(prefs.getStringSet("apps_"+id,Collections.emptySet()));
    }
    private void saveSelected(String id,Set<String> set) {prefs.edit().putStringSet("apps_"+id,new HashSet<>(set)).apply();}

    private List<VaultStore.Entry> vaultEntries(String id){
        return vaultCache.getOrDefault(id,Collections.emptyList());
    }
    private Map<String,List<VaultStore.Entry>> readVaults(){
        Map<String,List<VaultStore.Entry>> result=new HashMap<>();
        for(String id:new String[]{"cafe","library"})result.put(id,vault.list(id));
        return result;
    }
    private void refreshVaults(){
        io.execute(()->{
            Map<String,List<VaultStore.Entry>> entries=readVaults();
            runOnUiThread(()->{
                if(isDestroyed())return;
                vaultCache.putAll(entries);render();
            });
        });
    }
    private static final class Installed {
        final String name,pkg,activity;
        Installed(String name,String pkg,String activity){this.name=name;this.pkg=pkg;this.activity=activity;}
    }
    private List<Installed> queryInstalled() {
        Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm=getPackageManager(); Map<String,Installed> map=new LinkedHashMap<>();
        for(ResolveInfo info:pm.queryIntentActivities(launcher,0)) {
            String pkg=info.activityInfo.packageName;
            if(pkg.equals(getPackageName())||map.containsKey(pkg)) continue;
            try { map.put(pkg,new Installed(info.loadLabel(pm).toString(),pkg,info.activityInfo.name)); }
            catch(Exception ignored) {}
        }
        List<Installed> result=new ArrayList<>(map.values());
        result.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        return result;
    }
    private void reloadApps(){
        if(catalogExecutor.isShutdown())return;
        if(catalogLoading){catalogDirty=true;return;}
        catalogLoading=true;
        catalogExecutor.execute(()->{
            List<Installed> found;
            try{found=queryInstalled();}catch(Exception error){found=Collections.emptyList();}
            final List<Installed> result=found;
            runOnUiThread(()->{
                catalogLoading=false;if(isDestroyed())return;
                appCatalog=result;
                if(page==APPS)render();
                if(catalogDirty){catalogDirty=false;reloadApps();}
            });
        });
    }
    private Bitmap appIcon(Installed app) throws Exception {
        Drawable drawable=getPackageManager().getActivityIcon(new ComponentName(app.pkg,app.activity));
        int size=dp(64);
        Bitmap result=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        drawable.setBounds(0,0,size,size);drawable.draw(new Canvas(result));
        return result;
    }
    private void setAppIcon(Installed app,ImageView view){
        view.setImageResource(android.R.drawable.sym_def_app_icon);
        requestBitmap("app/"+app.pkg,view,appIcons,iconExecutor,()->appIcon(app));
    }

    private void showApps(LinearLayout body,Set<String> selected) {
        full(body,button("پیام‌رسان‌های این پروفایل",accent(),tint(space),this::messengerPanel));gap(body,8);
        LinearLayout heading=row();
        TextView title=text("برنامه‌های این محیط",17,INK,true);
        heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(button("+ انتخاب برنامه",WHITE,accent(),this::chooseApps));
        full(body,heading);gap(body,12);
        if(appCatalog==null){
            full(body,text("در حال آماده‌سازی فهرست برنامه‌ها…",14,MUTED,false));return;
        }
        List<Installed> visible=new ArrayList<>();
        for(Installed app:appCatalog) if(selected.contains(app.pkg)) visible.add(app);
        if(visible.isEmpty()) {
            LinearLayout empty=surface(WHITE,0xffe1e7ef);
            full(empty,text("هنوز برنامه‌ای انتخاب نشده",18,INK,true));gap(empty,7);
            full(empty,text("برنامه‌های نصب‌شده روی گوشی را انتخاب کنید. همان حساب‌ها و اطلاعات فعلی باقی می‌مانند.",14,MUTED,false));
            gap(empty,16);full(empty,button("انتخاب برنامه‌ها",accent(),tint(space),this::chooseApps));full(body,empty);
        } else {
            int count=Math.min(appLimit,visible.size());
            for(int i=0;i<count;i+=3) {
                LinearLayout line=row();line.setGravity(Gravity.TOP);
                for(int j=0;j<3;j++) {
                    if(i+j>=count) { emptyGridCell(line);continue; }
                    Installed app=visible.get(i+j);
                    LinearLayout cell=surface(WHITE,0xffe1e7ef);cell.setGravity(Gravity.CENTER_HORIZONTAL);
                    cell.setMinimumHeight(dp(116));
                    ImageView icon=new ImageView(this);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);setAppIcon(app,icon);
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
            if(count<visible.size())full(body,button("نمایش برنامه‌های بیشتر",accent(),tint(space),()->{appLimit+=30;renderKeepScroll();}));
        }
        gap(body,8);full(body,text("این میان‌برها برنامه‌ها را دوباره نصب نمی‌کنند.",12,MUTED,false));
    }

    private void launch(Installed app) {
        if(!confirmProfileMatch())return;
        try {
            Intent i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(app.pkg,app.activity));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        } catch(Exception ex) {toast("برنامه در دسترس نیست.");}
    }

    private void chooseApps() {
        if(!confirmProfileMatch())return;
        if(appCatalog==null){toast("فهرست برنامه‌ها در حال آماده‌سازی است.");return;}
        final String id=space;final Set<String> chosen=selected(id);
        final List<Installed> all=new ArrayList<>(appCatalog);
        LinearLayout content=col();content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        content.setPadding(dp(12),0,dp(12),0);
        EditText search=new EditText(this);search.setTypeface(regularFont);search.setSingleLine(true);search.setHint("جست‌وجوی برنامه");
        full(content,search);
        ListView list=new ListView(this);list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        content.addView(list,new LinearLayout.LayoutParams(-1,Math.min(dp(460),(int)(getResources().getDisplayMetrics().heightPixels*.49))));
        List<Installed> filtered=new ArrayList<>();
        Runnable refresh=()->{
            String q=search.getText().toString().toLowerCase(Locale.ROOT).trim();
            filtered.clear();for(Installed a:all)if(a.name.toLowerCase(Locale.ROOT).contains(q)||a.pkg.contains(q))filtered.add(a);
            List<String> names=new ArrayList<>();for(Installed a:filtered)names.add(a.name);
            list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_multiple_choice,names){
                @Override public View getView(int position,View convertView,android.view.ViewGroup parent){
                    View view=super.getView(position,convertView,parent);
                    if(view instanceof TextView)((TextView)view).setTypeface(regularFont);
                    return view;
                }
            });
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

    private String folderFilter="";
    private String folderPrefix(){return "folders_"+space+"_"+page;}
    private Set<String> folders(){return new TreeSet<>(prefs.getStringSet(folderPrefix(),Collections.emptySet()));}
    private String folderOf(VaultStore.Entry e){return prefs.getString("folder_"+e.space+"_"+e.id,"");}
    private void folderControls(LinearLayout body){
        LinearLayout line=row();
        weighted(line,button(folderFilter.isEmpty()?"همه پوشه‌ها":folderFilter,accent(),tint(space),()->{
            List<String> names=new ArrayList<>();names.add("همه پوشه‌ها");names.addAll(folders());
            new AlertDialog.Builder(this).setTitle("انتخاب پوشه").setItems(names.toArray(new String[0]),(d,w)->{
                clearSelection();folderFilter=w==0?"":names.get(w);vaultLimit=30;render();
            }).show();
        }));
        weighted(line,button("+ پوشه",accent(),WHITE,()->editFolder(null)));
        if(!folderFilter.isEmpty())weighted(line,button("⋮",accent(),WHITE,()->folderMenu()));
        full(body,line);gap(body,8);
    }
    private void editFolder(String old){
        String prefix=folderPrefix(),source=space;
        EditText field=new EditText(this);field.setTypeface(regularFont);field.setSingleLine(true);
        field.setHint("نام پوشه");if(old!=null)field.setText(old);
        new AlertDialog.Builder(this).setTitle(old==null?"پوشه جدید":"تغییر نام پوشه").setView(field)
            .setNegativeButton("انصراف",null).setPositiveButton("ذخیره",(d,w)->{
                String name=field.getText().toString().trim();
                if(name.isEmpty()||name.length()>80||name.equals("همه پوشه‌ها")){toast("نام پوشه معتبر نیست.");return;}
                if(!prefix.equals(folderPrefix()))return;
                Set<String> names=folders();
                if(names.contains(name)&&!name.equals(old)){toast("این نام وجود دارد.");return;}
                SharedPreferences.Editor edit=prefs.edit();
                if(old!=null){names.remove(old);for(VaultStore.Entry e:vaultEntries(source))
                    if(e.isMedia()==(page==GALLERY)&&old.equals(folderOf(e)))edit.putString("folder_"+e.space+"_"+e.id,name);}
                names.add(name);edit.putStringSet(prefix,names).apply();
                clearSelection();folderFilter=name;vaultLimit=30;render();
            }).show();
    }
    private void folderMenu(){
        String old=folderFilter,prefix=folderPrefix();
        new AlertDialog.Builder(this).setTitle(old).setItems(new String[]{"تغییر نام","حذف پوشه (حفظ فایل‌ها)"},(d,w)->{
            if(w==0){editFolder(old);return;}
            new AlertDialog.Builder(this).setTitle("حذف پوشه؟").setMessage("فایل‌ها حذف نمی‌شوند و در همه پوشه‌ها باقی می‌مانند.")
                .setNegativeButton("انصراف",null).setPositiveButton("حذف",(dd,ww)->{
                    if(!prefix.equals(folderPrefix()))return;
                    Set<String> names=folders();names.remove(old);
                    SharedPreferences.Editor edit=prefs.edit().putStringSet(prefix,names);
                    for(VaultStore.Entry e:vaultEntries(space))if(e.isMedia()==(page==GALLERY)&&old.equals(folderOf(e)))edit.remove("folder_"+e.space+"_"+e.id);
                    edit.apply();clearSelection();folderFilter="";render();
                }).show();
        }).show();
    }
    private void assignFolder(List<VaultStore.Entry> entries){
        if(entries.isEmpty()){toast("ابتدا فایل انتخاب کنید.");return;}
        String prefix=folderPrefix();
        List<String> names=new ArrayList<>();names.add("بدون پوشه");names.addAll(folders());
        new AlertDialog.Builder(this).setTitle("انتقال به پوشه").setItems(names.toArray(new String[0]),(d,w)->{
            if(!prefix.equals(folderPrefix()))return;
            SharedPreferences.Editor edit=prefs.edit();
            for(VaultStore.Entry e:entries)if(space.equals(e.space)&&e.isMedia()==(page==GALLERY)){
                String key="folder_"+e.space+"_"+e.id;
                if(w==0)edit.remove(key);else edit.putString(key,names.get(w));
            }
            edit.apply();clearSelection();renderKeepScroll();
        }).show();
    }
    private void showVault(LinearLayout body,List<VaultStore.Entry> entries,boolean media) {
        LinearLayout header=row();
        header.addView(text(media?"گالری اختصاصی":"فایل‌های اختصاصی",17,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        header.addView(button(media?"+ عکس و ویدیو":"+ افزودن فایل",WHITE,accent(),()->pick(media)));
        full(body,header);gap(body,12);
        if(!vaultCache.containsKey(space)){
            full(body,text("در حال آماده‌سازی فایل‌ها…",14,MUTED,false));return;
        }
        folderControls(body);
        if(!folderFilter.isEmpty()){List<VaultStore.Entry> filtered=new ArrayList<>();for(VaultStore.Entry e:entries)if(folderFilter.equals(folderOf(e)))filtered.add(e);entries=filtered;}
        full(body,button("انتخاب چندتایی",accent(),tint(space),()->{selecting=true;renderKeepScroll();}));gap(body,10);
        if(media){showMediaGrid(body,entries);return;}
        boolean found=false;int shown=0,total=0;
        for(VaultStore.Entry entry:entries) {
            if(entry.isMedia()!=media)continue;found=true;total++;
            if(shown>=vaultLimit)continue;shown++;
            LinearLayout card=row();card.setPadding(dp(10),dp(10),dp(10),dp(10));decorate(card,entry);
            ImageView image=new ImageView(this);image.setBackground(rounded(tint(space),12));image.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImageResource(media?android.R.drawable.ic_menu_gallery:android.R.drawable.ic_menu_save);
            LinearLayout.LayoutParams thumbP=new LinearLayout.LayoutParams(dp(60),dp(60));thumbP.setMargins(dp(8),0,0,0);
            card.addView(image,thumbP);
            if(entry.isImage()) thumbnail(entry,image);
            LinearLayout details=col();
            TextView name=text((picked.contains(entry.id)?"✓ ":"")+entry.name,14,INK,true);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
            full(details,name);gap(details,3);
            String type=entry.isImage()?"عکس":entry.mime.startsWith("video/")?"ویدیو":"فایل";
            full(details,text(type+"  •  "+android.text.format.Formatter.formatFileSize(this,entry.size),12,MUTED,false));
            card.addView(details,new LinearLayout.LayoutParams(0,-2,1));
            TextView more=button("⋮",accent(),tint(space),()->fileMenu(entry));
            more.setContentDescription("گزینه‌های "+entry.name);if(!selecting){card.addView(button("ارسال",accent(),tint(space),()->share(entry)));card.addView(more);}
            card.setClickable(true);card.setFocusable(true);card.setOnClickListener(v->{if(selecting)toggle(entry);else open(entry);});card.setOnLongClickListener(v->{toggle(entry);return true;});
            full(body,card);gap(body,8);
        }
        if(total>shown)full(body,button("نمایش موارد بیشتر",accent(),tint(space),()->{vaultLimit+=30;renderKeepScroll();}));
        if(!found) {
            LinearLayout empty=surface(WHITE,0xffe1e7ef);
            full(empty,text(media?"گالری خالی است":"فایلی اضافه نشده",18,INK,true));gap(empty,6);
            full(empty,text("فایل‌های انتخابی فقط داخل همین محیط دسته‌بندی می‌شوند. نسخه اصلی در گوشی حذف نمی‌شود.",14,MUTED,false));
            gap(empty,15);full(empty,button("افزودن "+(media?"عکس یا ویدیو":"فایل"),accent(),tint(space),()->pick(media)));full(body,empty);
        }
        gap(body,8);full(body,text("پیش از حذف برنامه، فایل‌های مهم را با گزینه «خروجی» ذخیره کنید.",12,MUTED,false));
    }

    private boolean selecting;
    private final Set<String> picked=new LinkedHashSet<>();
    private void clearSelection(){selecting=false;picked.clear();}
    private void toggle(VaultStore.Entry e){selecting=true;if(!picked.add(e.id))picked.remove(e.id);renderKeepScroll();}
    private void decorate(View v,VaultStore.Entry e){
        GradientDrawable d=bordered(WHITE,0xffe1e7ef,12);
        if(picked.contains(e.id))d.setStroke(dp(3),accent());
        v.setBackground(d);
    }
    private List<VaultStore.Entry> selection(){
        List<VaultStore.Entry> result=new ArrayList<>();
        for(VaultStore.Entry e:vaultEntries(space))if(picked.contains(e.id))result.add(e);
        return result;
    }
    private void selectionBar(){
        LinearLayout panel=surface(tint(space),accent()),a=row(),b=row();
        full(panel,text(picked.size()+" مورد انتخاب شده",14,accent(),true));
        weighted(a,button("ارسال",WHITE,accent(),()->share(selection())));
        weighted(a,button("انتقال",accent(),WHITE,()->batch(selection(),1)));
        weighted(a,button("کپی",accent(),WHITE,()->batch(selection(),0)));
        weighted(b,button("حذف",accent(),WHITE,()->confirmDelete(selection())));
        weighted(b,button("لغو",accent(),WHITE,()->{clearSelection();renderKeepScroll();}));
        full(panel,a);full(panel,b);full(panel,button("انتقال به پوشه",accent(),WHITE,()->assignFolder(selection())));if(page==GALLERY)full(panel,button("انتشار در گالری پروفایل",accent(),WHITE,()->publishMedia(selection())));full(root,panel);
    }
    private final Set<String> invalidKeys=Collections.synchronizedSet(new HashSet<>());
    private void evict(VaultStore.Entry e){
        synchronized(cache){
            for(String prefix:new String[]{"media/","video/"}){
                String key=prefix+e.space+"/"+e.id;invalidKeys.add(key);cache.remove(key);
            }
        }
    }
    private void batch(List<VaultStore.Entry> entries,int op){
        if(entries.isEmpty()){toast("ابتدا فایل انتخاب کنید.");return;}
        String source=space,target=other(source);
        task("در حال انجام عملیات…",()->{
            int good=0;
            for(VaultStore.Entry e:entries){
                if(!source.equals(e.space))continue;
                try{
                    if(op==0)vault.copyTo(e,target);
                    else if(op==1){vault.moveTo(e,target);evict(e);prefs.edit().remove("folder_"+e.space+"_"+e.id).apply();}
                    else{if(!vault.delete(e))throw new IOException("Delete failed");evict(e);prefs.edit().remove("folder_"+e.space+"_"+e.id).apply();}
                    good++;
                }catch(Exception ignored){}
            }
            return good+" موفق، "+(entries.size()-good)+" ناموفق";
        },this::clearSelection);
    }
    private void confirmDelete(List<VaultStore.Entry> entries){
        if(entries.isEmpty()){toast("ابتدا فایل انتخاب کنید.");return;}
        new AlertDialog.Builder(this).setTitle("حذف "+entries.size()+" فایل؟")
            .setMessage("نسخه‌های داخل این محیط حذف می‌شوند.")
            .setNegativeButton("انصراف",null).setPositiveButton("حذف",(d,w)->batch(entries,2)).show();
    }

    private void showMediaGrid(LinearLayout body,List<VaultStore.Entry> entries) {
        List<VaultStore.Entry> items=new ArrayList<>();
        for(VaultStore.Entry e:entries)if(e.isMedia())items.add(e);
        LinearLayout filters=row();
        for(String f:new String[]{"همه","عکس‌ها","ویدیوها"}){
            weighted(filters,button(f,accent(),tint(space),()->{mediaFilter=f;vaultLimit=30;render();}));
        }
        full(body,filters);gap(body,8);
        if("عکس‌ها".equals(mediaFilter))items.removeIf(e->!e.isImage());
        if("ویدیوها".equals(mediaFilter))items.removeIf(e->!e.mime.startsWith("video/"));
        full(body,text(items.size()+" مورد • "+mediaFilter,13,MUTED,false));gap(body,8);
        int columns=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE?5:3;
        int count=Math.min(items.size(),vaultLimit);
        for(int i=0;i<count;i+=columns){
            LinearLayout line=row();
            for(int j=0;j<columns;j++){
                if(i+j>=count){emptyGridCell(line);continue;}
                VaultStore.Entry e=items.get(i+j);
                LinearLayout tile=col();decorate(tile,e);tile.setPadding(dp(3),dp(3),dp(3),dp(3));tile.setClipToOutline(true);
                ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(tint(space));image.setImageResource(android.R.drawable.ic_menu_gallery);
                tile.addView(image,new LinearLayout.LayoutParams(-1,dp(110)));
                if(e.isImage())thumbnail(e,image);
                else requestBitmap("video/"+e.space+"/"+e.id,image,cache,thumbnails,()->{
                    android.media.MediaMetadataRetriever retriever=new android.media.MediaMetadataRetriever();
                    try{
                        retriever.setDataSource(e.file.getAbsolutePath());
                        if(Build.VERSION.SDK_INT>=27)return retriever.getScaledFrameAtTime(-1,android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,240,240);
                        Bitmap frame=retriever.getFrameAtTime();
                        if(frame==null)return null;
                        int max=Math.max(frame.getWidth(),frame.getHeight());
                        if(max<=240)return frame;
                        Bitmap scaled=Bitmap.createScaledBitmap(frame,Math.max(1,frame.getWidth()*240/max),Math.max(1,frame.getHeight()*240/max),true);
                        if(scaled!=frame)frame.recycle();return scaled;
                    }
                    finally{retriever.release();}
                });
                TextView title=text((picked.contains(e.id)?"✓ ":"")+(e.isImage()?"":"▶ ")+e.name,11,INK,false);
                title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(dp(5),dp(5),dp(5),dp(5));full(tile,title);
                tile.setContentDescription(e.name);tile.setOnClickListener(v->{if(selecting)toggle(e);else open(e);});tile.setOnLongClickListener(v->{toggle(e);return true;});if(!selecting){full(tile,button("⋮",accent(),WHITE,()->fileMenu(e)));full(tile,button("انتشار",accent(),WHITE,()->publishMedia(Collections.singletonList(e))));}
                weighted(line,tile);
            }
            full(body,line);gap(body,7);
        }
        if(count==0)full(body,text("رسانه‌ای در این بخش نیست.",14,MUTED,false));
        if(items.size()>count)full(body,button("نمایش موارد بیشتر",accent(),tint(space),()->{vaultLimit+=30;renderKeepScroll();}));
    }

    private String mediaFilter="همه";

    private void thumbnail(VaultStore.Entry entry,ImageView image) {
        requestBitmap("media/"+entry.space+"/"+entry.id,image,cache,thumbnails,()->decode(entry.file,180));
    }
    private void requestBitmap(String key,ImageView view,android.util.LruCache<String,Bitmap> targetCache,
                               ExecutorService executor,Callable<Bitmap> loader){
        view.setTag(key);
        Bitmap previous=targetCache.get(key);
        if(previous!=null){view.setImageBitmap(previous);return;}
        if(executor.isShutdown())return;
        List<java.lang.ref.WeakReference<ImageView>> pending=pendingBitmaps.get(key);
        if(pending!=null){pending.add(new java.lang.ref.WeakReference<>(view));return;}
        pending=new ArrayList<>();pending.add(new java.lang.ref.WeakReference<>(view));pendingBitmaps.put(key,pending);
        executor.execute(()->{
            Bitmap loaded=null;try{loaded=loader.call();}catch(Exception|OutOfMemoryError ignored){}
            if(loaded!=null){synchronized(targetCache){if(!invalidKeys.contains(key))targetCache.put(key,loaded);}}
            final Bitmap result=loaded;
            runOnUiThread(()->{
                List<java.lang.ref.WeakReference<ImageView>> waiting=pendingBitmaps.remove(key);
                if(isDestroyed()||waiting==null||result==null)return;
                for(java.lang.ref.WeakReference<ImageView> reference:waiting){
                    ImageView v=reference.get();if(v!=null&&key.equals(v.getTag())&&v.isAttachedToWindow())v.setImageBitmap(result);
                }
            });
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
        if(locked()){pendingShare=intent;return;}
        String action=intent.getAction();
        if(!Intent.ACTION_SEND.equals(action)&&!Intent.ACTION_SEND_MULTIPLE.equals(action))return;
        List<Uri> list=uris(intent);
        if(list.isEmpty()){toast("فقط فایل، عکس و ویدیو قابل افزودن است.");return;}
        String component=intent.getComponent()==null?"":intent.getComponent().getClassName();
        if(component.endsWith(".ShareToCafeAlias")){importFiles("cafe",list);return;}
        if(component.endsWith(".ShareToLibraryAlias")){importFiles("library",list);return;}
        new AlertDialog.Builder(this).setTitle("ذخیره در کدام محیط؟")
                .setItems(new String[]{"کافی‌نت","کتابخانه"},(dlg,index)->importFiles(index==0?"cafe":"library",list))
                .setNegativeButton("انصراف",null).show();
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if(code==UNLOCK||code==ENABLE_LOCK){authResult(code==ENABLE_LOCK,result==RESULT_OK);return;}
        if(result!=RESULT_OK||data==null)return;
        if(code==PICK)importFiles(pickerSpace,uris(data));
        if(code==EXPORT&&data.getData()!=null&&exportSpace!=null&&exportId!=null) {
            exportTo(exportSpace,exportId,data.getData());
        }
    }

    private interface Work { String run() throws Exception; }
    private void task(String title,Work work,Runnable success) {
        if(busy||io.isShutdown()){toast("لطفاً کمی صبر کنید.");return;}
        busy=true;
        LinearLayout content=row();content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        content.setPadding(dp(24),dp(20),dp(24),dp(20));
        content.addView(new ProgressBar(this),new LinearLayout.LayoutParams(dp(40),dp(40)));
        TextView messageView=text(title,15,INK,true);messageView.setPadding(dp(12),0,dp(12),0);
        content.addView(messageView,new LinearLayout.LayoutParams(0,-2,1));
        AlertDialog progress=new AlertDialog.Builder(this).setView(content).setCancelable(false).create();
        progress.setCanceledOnTouchOutside(false);progress.show();
        io.execute(()->{
            String result;boolean ok=true;
            try{result=work.run();}catch(Exception ex){result="عملیات کامل نشد؛ مجدداً تلاش کنید.";ok=false;}
            final String message=result;final boolean completed=ok;
            Map<String,List<VaultStore.Entry>> fresh=readVaults();
            runOnUiThread(()->{
                busy=false;if(isDestroyed())return;progress.dismiss();
                vaultCache.putAll(fresh);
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
        },()->{clearSelection();space=id;prefs.edit().putString("active",id).apply();
            boolean anyMedia=false;for(VaultStore.Entry e:vaultEntries(id))if(e.isMedia())anyMedia=true;
            if(page==APPS)page=anyMedia?GALLERY:FILES;
        });
    }

    private Uri contentUri(VaultStore.Entry e) {
        return FileProvider.getUriForFile(this,getPackageName()+".files",e.file);
    }
    private void open(VaultStore.Entry e) {
        if(!e.isImage()){openExternal(e);return;}
        ImageView photo=new ImageView(this);photo.setAdjustViewBounds(true);photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setMaxHeight((int)(getResources().getDisplayMetrics().heightPixels*.64));
        photo.setMinimumHeight(dp(160));photo.setImageResource(android.R.drawable.ic_menu_gallery);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(e.name).setView(photo).setPositiveButton("بستن",null)
                .setNeutralButton("اشتراک‌گذاری",(d,w)->share(e)).show();
        if(thumbnails.isShutdown())return;
        thumbnails.execute(()->{
            Bitmap bitmap=decode(e.file,1300);
            runOnUiThread(()->{
                if(isDestroyed()||!dialog.isShowing())return;
                if(bitmap!=null)photo.setImageBitmap(bitmap);else{dialog.dismiss();openExternal(e);}
            });
        });
    }
    private void openExternal(VaultStore.Entry e) {
        try{
            Uri uri=contentUri(e);Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,e.mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri(e.name,uri));
            startActivity(Intent.createChooser(i,"باز کردن فایل"));
        }catch(Exception ex){toast("برنامه مناسبی برای باز کردن فایل پیدا نشد.");}
    }

    private void share(VaultStore.Entry e){share(Collections.singletonList(e));}
    private void share(List<VaultStore.Entry> entries){
        if(entries.isEmpty()){toast("ابتدا فایل انتخاب کنید.");return;}
        for(VaultStore.Entry e:entries)if(!space.equals(e.space)){toast("فایل متعلق به محیط دیگری است.");return;}
        String[] packages={"ir.eitaa.messenger","ir.nasim","org.telegram.messenger","com.instagram.android"};
        String[] names={"ایتا","بله","تلگرام","اینستاگرام"};
        List<String> labels=new ArrayList<>(),targets=new ArrayList<>();
        for(int i=0;i<packages.length;i++){
            try{getPackageManager().getPackageInfo(packages[i],0);labels.add(names[i]);targets.add(packages[i]);}
            catch(PackageManager.NameNotFoundException ignored){}
        }
        labels.add("سایر برنامه‌ها…");targets.add(null);
        new AlertDialog.Builder(this).setTitle("ارسال از "+label(space))
            .setItems(labels.toArray(new String[0]),(d,w)->sendFiles(entries,targets.get(w)))
            .setNegativeButton("انصراف",null).show();
    }
    private void sendFiles(List<VaultStore.Entry> entries,String destination){
        if(!confirmProfileMatch())return;
        try{
            ArrayList<Uri> uris=new ArrayList<>();
            boolean images=true,videos=true;
            for(VaultStore.Entry e:entries){
                if(!space.equals(e.space)||!e.file.isFile())throw new IOException("Unavailable");
                uris.add(contentUri(e));images&=e.isImage();videos&=e.mime.startsWith("video/");
            }
            boolean single=uris.size()==1;
            Intent i=new Intent(single?Intent.ACTION_SEND:Intent.ACTION_SEND_MULTIPLE);
            i.setType(single?entries.get(0).mime:images?"image/*":videos?"video/*":"*/*");
            if(single)i.putExtra(Intent.EXTRA_STREAM,uris.get(0));else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris);
            ClipData clips=ClipData.newRawUri(entries.get(0).name,uris.get(0));
            for(int n=1;n<uris.size();n++)clips.addItem(new ClipData.Item(uris.get(n)));
            i.setClipData(clips);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if(destination==null)startActivity(Intent.createChooser(i,"اشتراک‌گذاری"));
            else{
                i.setPackage(destination);
                try{startActivity(i);}catch(ActivityNotFoundException ex){
                    toast("برنامه مقصد این نوع ارسال را پشتیبانی نمی‌کند.");
                    i.setPackage(null);startActivity(Intent.createChooser(i,"اشتراک‌گذاری"));
                }
            }
        }catch(Exception ex){toast("اشتراک‌گذاری فایل ممکن نبود.");}
    }
    private void fileMenu(VaultStore.Entry e){
        String target=other(e.space);
        List<VaultStore.Entry> one=Collections.singletonList(e);
        new AlertDialog.Builder(this).setTitle(e.name).setItems(new String[]{
            "باز کردن","اشتراک‌گذاری","کپی به "+label(target),"انتقال به "+label(target),"خروجی گرفتن","حذف از این محیط","انتقال به پوشه"
        },(d,w)->{
            if(w==0)open(e);
            if(w==1)share(e);
            if(w==2)batch(one,0);
            if(w==3)batch(one,1);
            if(w==4)beginExport(e);
            if(w==5)confirmDelete(one);
            if(w==6)assignFolder(one);
        }).show();
    }

    private void publishMedia(List<VaultStore.Entry> entries){
        if(!confirmProfileMatch())return;
        if(Build.VERSION.SDK_INT<29){toast("در این نسخه اندروید از گزینه خروجی استفاده کنید.");return;}
        if(entries.isEmpty()){toast("ابتدا رسانه انتخاب کنید.");return;}
        String source=space;
        for(VaultStore.Entry e:entries)if(!source.equals(e.space)||!e.isMedia()){
            toast("فقط عکس و ویدیو قابل انتشار در گالری است.");return;
        }
        new AlertDialog.Builder(this).setTitle("انتشار در گالری پروفایل جاری")
            .setMessage("یک نسخه از رسانه در گالری اندروید همین پروفایل ایجاد می‌شود و برای برنامه‌های دارای دسترسی رسانه قابل مشاهده است. نسخه خصوصی باقی می‌ماند.")
            .setNegativeButton("انصراف",null).setPositiveButton("انتشار",(d,w)->task("در حال انتشار…",()->{
                int good=0;
                for(VaultStore.Entry e:entries){
                    Uri uri=null;
                    try{
                        ContentValues values=new ContentValues();
                        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,vault.safeName(e.name));
                        values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,e.mime);
                        values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,(e.isImage()?"Pictures/":"Movies/")+"DualWorkspace/"+e.space);
                        values.put(android.provider.MediaStore.MediaColumns.IS_PENDING,1);
                        Uri collection=e.isImage()?android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY):android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY);
                        uri=getContentResolver().insert(collection,values);
                        if(uri==null)throw new IOException("No media URI");
                        try(InputStream in=new FileInputStream(e.file);OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                            if(out==null)throw new IOException("No output");VaultStore.copy(in,out);
                        }
                        ContentValues ready=new ContentValues();ready.put(android.provider.MediaStore.MediaColumns.IS_PENDING,0);
                        if(getContentResolver().update(uri,ready,null,null)!=1)throw new IOException("Publish failed");
                        good++;
                    }catch(Exception ex){
                        if(uri!=null)try{getContentResolver().delete(uri,null,null);}catch(Exception ignored){}
                    }
                }
                return good+" رسانه منتشر شد؛ "+(entries.size()-good)+" ناموفق";
            },this::clearSelection)).show();
    }

    private void beginExport(VaultStore.Entry e) {
        exportId=e.id;exportSpace=e.space;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(e.mime).putExtra(Intent.EXTRA_TITLE,e.name);
        try{startActivityForResult(i,EXPORT);}catch(Exception ex){toast("ذخیره فایل در دسترس نیست.");}
    }
    private void exportTo(String id,String entryId,Uri uri) {
        task("در حال ذخیره خروجی…",()->{
            VaultStore.Entry e=vault.find(id,entryId);
            if(e==null)throw new IOException("File unavailable");
            try(InputStream in=new FileInputStream(e.file);OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                if(out==null)throw new IOException("No destination");VaultStore.copy(in,out);
            }return "فایل خروجی ذخیره شد.";
        },null);
    }
}
