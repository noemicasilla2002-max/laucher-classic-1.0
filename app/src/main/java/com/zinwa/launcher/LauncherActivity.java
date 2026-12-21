package com.zinwa.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class LauncherActivity extends Activity {
    private static final String PREFS = "zinwa_q25_state";
    private static final int PICK_WALLPAPER = 1;
    private static final int PICK_MANUAL_ICON = 2;
    private static final int MIN_ICON_PX = 74;
    private static final int DEFAULT_ICON_PX = 88;
    private static final int MAX_ICON_PX = 103;
    private static final int HOME_COLUMNS = 4;
    private static final int DOCK_COUNT = 5;
    private static final int FOLDER_PREFIX_LENGTH = 7;

    private final Handler handler = new Handler();
    private final ArrayList<ResolveInfo> installed = new ArrayList<ResolveInfo>();
    private final Map<String, ResolveInfo> byPackage = new HashMap<String, ResolveInfo>();
    private final Map<String, Folder> folders = new HashMap<String, Folder>();
    private final Map<String, ManualApp> manualApps = new HashMap<String, ManualApp>();
    private final Map<String, Drawable> iconCache = new HashMap<String, Drawable>();
    private final Map<String, Bitmap> manualBitmaps = new HashMap<String, Bitmap>();
    private final ArrayList<String> home = new ArrayList<String>();
    private final ArrayList<String> dockEntries = new ArrayList<String>();
    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (clockView != null) clockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
            handler.postDelayed(this, 60000L);
        }
    };
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction()) &&
                    intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            Uri changedPackage = intent.getData();
            if (changedPackage != null) iconCache.remove(changedPackage.getSchemeSpecificPart());
            scanApps();
            reconcileSavedApps();
            if (!settingsOpen && !editorOpen) renderCurrentScreen();
        }
    };
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) batteryPercent = Math.round(level * 100f / scale);
            updateStatusIcons();
        }
    };

    private static final class Folder {
        String id;
        String name;
        final ArrayList<String> members = new ArrayList<String>();
    }

    private static final class ManualApp {
        String id;
        String name;
        String uri;
        String iconPath;
    }

    private SharedPreferences prefs;
    private FrameLayout root;
    private LinearLayout homeLayer;
    private LinearLayout pageStrip;
    private HorizontalScrollView pageScroller;
    private LinearLayout dots;
    private LinearLayout dock;
    private TextView clockView;
    private LinearLayout statusRight;
    private TextView searchText;
    private EditText manualName;
    private EditText manualUri;
    private TextView manualIconLabel;
    private String pendingManualIcon;
    private String editingManualId;
    private int currentPage;
    private int batteryPercent = 81;
    private int iconPixels = DEFAULT_ICON_PX;
    private int columns = 4;
    private int accent = 0xFF6EE7B7;
    private int dimPercent = 15;
    private boolean showSearch = true;
    private boolean showStatus = true;
    private boolean showLabels = true;
    private boolean darkTheme = true;
    private boolean drawerVisible;
    private boolean settingsOpen;
    private boolean editorOpen;
    private float dispatchDownX;
    private float dispatchDownY;
    private float downX;
    private float downY;
    private float gestureX;
    private float gestureY;
    private boolean trackingTouch;
    private long lastEdgePageAt;
    private AlertDialog folderDialog;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        applyImmersiveCompat();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        loadPreferences();
        loadState();
        scanApps();
        reconcileSavedApps();
        renderHome();

        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        registerReceiver(packageReceiver, packages);

        IntentFilter battery = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent initialBattery = registerReceiver(batteryReceiver, battery);
        if (initialBattery != null) batteryReceiver.onReceive(this, initialBattery);
    }

    @Override protected void onResume() {
        super.onResume();
        applyImmersiveCompat();
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        scanApps();
        reconcileSavedApps();
        if (!settingsOpen && !editorOpen) renderCurrentScreen();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(clockTick);
        saveState();
        super.onPause();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(clockTick);
        try { unregisterReceiver(packageReceiver); } catch (IllegalArgumentException ignored) { }
        try { unregisterReceiver(batteryReceiver); } catch (IllegalArgumentException ignored) { }
        super.onDestroy();
    }

    private void applyImmersiveCompat() {
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private void loadPreferences() {
        iconPixels = Math.max(MIN_ICON_PX, Math.min(MAX_ICON_PX, prefs.getInt("icon_px", DEFAULT_ICON_PX)));
        columns = prefs.getInt("columns", HOME_COLUMNS);
        accent = prefs.getInt("accent", 0xFF6EE7B7);
        dimPercent = Math.max(0, Math.min(60, prefs.getInt("dim", 15)));
        showSearch = prefs.getBoolean("show_search", true);
        showStatus = prefs.getBoolean("show_status", true);
        showLabels = prefs.getBoolean("labels", true);
        darkTheme = prefs.getBoolean("dark", true);
    }

    private void loadState() {
        home.clear();
        dockEntries.clear();
        folders.clear();
        manualApps.clear();
        currentPage = prefs.getInt("page", 0);
        try {
            JSONArray homeJson = new JSONArray(prefs.getString("home", "[]"));
            JSONArray dockJson = new JSONArray(prefs.getString("dock", "[]"));
            for (int i = 0; i < homeJson.length(); i++) home.add(homeJson.getString(i));
            for (int i = 0; i < dockJson.length() && i < DOCK_COUNT; i++) dockEntries.add(dockJson.getString(i));
            JSONArray foldersJson = new JSONArray(prefs.getString("folders", "[]"));
            for (int i = 0; i < foldersJson.length(); i++) {
                JSONObject item = foldersJson.getJSONObject(i);
                Folder folder = new Folder();
                folder.id = item.getString("id");
                folder.name = item.getString("name");
                JSONArray children = item.getJSONArray("members");
                for (int j = 0; j < children.length(); j++) folder.members.add(children.getString(j));
                folders.put(folder.id, folder);
            }
            JSONArray manualJson = new JSONArray(prefs.getString("manual", "[]"));
            for (int i = 0; i < manualJson.length(); i++) {
                JSONObject item = manualJson.getJSONObject(i);
                ManualApp app = new ManualApp();
                app.id = item.getString("id");
                app.name = item.getString("name");
                app.uri = item.getString("uri");
                app.iconPath = item.optString("icon", "");
                manualApps.put(app.id, app);
            }
        } catch (JSONException e) {
            android.util.Log.w("ZinwaLauncher", "Saved launcher state is invalid", e);
            home.clear();
            dockEntries.clear();
            folders.clear();
            manualApps.clear();
        }
    }

    private void saveState() {
        JSONArray folderJson = new JSONArray();
        JSONArray manualJson = new JSONArray();
        try {
            for (Folder folder : folders.values()) {
                JSONObject item = new JSONObject();
                item.put("id", folder.id);
                item.put("name", folder.name);
                item.put("members", jsonArray(folder.members));
                folderJson.put(item);
            }
            for (ManualApp app : manualApps.values()) {
                JSONObject item = new JSONObject();
                item.put("id", app.id);
                item.put("name", app.name);
                item.put("uri", app.uri);
                item.put("icon", app.iconPath == null ? "" : app.iconPath);
                manualJson.put(item);
            }
        } catch (JSONException e) {
            android.util.Log.e("ZinwaLauncher", "Unable to serialize launcher state", e);
            return;
        }
        boolean saved = prefs.edit()
                .putString("home", jsonArray(home).toString())
                .putString("dock", jsonArray(dockEntries).toString())
                .putString("folders", folderJson.toString())
                .putString("manual", manualJson.toString())
                .putInt("page", currentPage)
                .commit();
        if (!saved) android.util.Log.e("ZinwaLauncher", "Could not save launcher state");
    }

    private JSONArray jsonArray(List<String> strings) {
        JSONArray array = new JSONArray();
        for (String value : strings) array.put(value);
        return array;
    }

    private void savePreference(String key, int value) {
        prefs.edit().putInt(key, value).commit();
    }

    private void savePreference(String key, boolean value) {
        prefs.edit().putBoolean(key, value).commit();
    }

    private void scanApps() {
        installed.clear();
        byPackage.clear();
        Intent query = new Intent(Intent.ACTION_MAIN, null);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> results = getPackageManager().queryIntentActivities(query, 0);
        for (ResolveInfo info : results) {
            if (info.activityInfo == null || info.activityInfo.packageName.equals(getPackageName())) continue;
            String pkg = info.activityInfo.packageName;
            if (!byPackage.containsKey(pkg)) {
                byPackage.put(pkg, info);
                installed.add(info);
            }
        }
        Collections.sort(installed, new Comparator<ResolveInfo>() {
            @Override public int compare(ResolveInfo left, ResolveInfo right) {
                return appLabel(left).compareToIgnoreCase(appLabel(right));
            }
        });
    }

    private String appLabel(ResolveInfo info) {
        CharSequence value = info.loadLabel(getPackageManager());
        return value == null ? info.activityInfo.packageName : value.toString();
    }

    private void reconcileSavedApps() {
        Set<String> valid = new HashSet<String>(byPackage.keySet());
        valid.addAll(manualApps.keySet());
        for (Folder folder : folders.values()) {
            for (int i = folder.members.size() - 1; i >= 0; i--)
                if (!valid.contains(folder.members.get(i))) folder.members.remove(i);
        }
        ArrayList<String> emptyFolders = new ArrayList<String>();
        for (Folder folder : folders.values()) if (folder.members.isEmpty()) emptyFolders.add(folder.id);
        for (String id : emptyFolders) {
            folders.remove(id);
            home.remove(folderKey(id));
        }
        removeInvalid(home, valid);
        removeInvalid(dockEntries, valid);

        if (home.isEmpty() && dockEntries.isEmpty()) {
            ArrayList<String> initialHome = preferredHomeEntries();
            home.addAll(initialHome);
            Set<String> placed = new HashSet<String>(initialHome);
            for (ResolveInfo info : installed) {
                String pkg = info.activityInfo.packageName;
                if (placed.size() >= 9) break;
                if (placed.add(pkg)) dockEntries.add(pkg);
            }
        }
        saveState();
    }

    private ArrayList<String> preferredHomeEntries() {
        ArrayList<String> result = new ArrayList<String>();
        String[] preferred = {"google", "calendar", "assistant", "play"};
        for (String kind : preferred) {
            for (ResolveInfo info : installed) {
                String key = info.activityInfo.packageName;
                String label = appLabel(info).toLowerCase(Locale.US);
                String pkg = key.toLowerCase(Locale.US);
                boolean match;
                if ("google".equals(kind)) match = label.equals("google") ||
                        pkg.equals("com.google.android.googlequicksearchbox");
                else if ("calendar".equals(kind)) match = label.contains("calendar") ||
                        label.contains("calendario") || label.equals("agenda") || pkg.contains("calendar");
                else if ("assistant".equals(kind)) match = label.contains("assistant") ||
                        label.contains("gemini") || pkg.contains("googleassistant") || pkg.contains("bard");
                else match = label.contains("play store") || pkg.contains("vending");
                if (match && !result.contains(key)) {
                    result.add(key);
                    break;
                }
            }
        }
        for (ResolveInfo info : installed) {
            String key = info.activityInfo.packageName;
            if (result.size() >= 4) break;
            if (!result.contains(key)) result.add(key);
        }
        return result;
    }

    private void removeInvalid(ArrayList<String> entries, Set<String> valid) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            String entry = entries.get(i);
            if (isFolder(entry)) {
                if (!folders.containsKey(folderId(entry))) entries.remove(i);
            } else if (!valid.contains(entry)) {
                entries.remove(i);
            }
        }
    }

    private boolean isFolder(String entry) { return entry != null && entry.startsWith("folder:"); }
    private boolean isManual(String entry) { return entry != null && entry.startsWith("bb10:"); }
    private String folderKey(String id) { return "folder:" + id; }
    private String folderId(String key) { return key.substring(FOLDER_PREFIX_LENGTH); }

    private Folder folderFor(String key) { return isFolder(key) ? folders.get(folderId(key)) : null; }

    private String entryLabel(String key) {
        Folder folder = folderFor(key);
        if (folder != null) return folder.name;
        ManualApp manual = manualApps.get(key);
        if (manual != null) return manual.name;
        ResolveInfo info = byPackage.get(key);
        return info == null ? key : appLabel(info);
    }

    private Drawable icon(String key) {
        Drawable cached = iconCache.get(key);
        if (cached != null) return cached;
        Drawable value;
        Folder folder = folderFor(key);
        if (folder != null) {
            Bitmap[] children = new Bitmap[Math.min(4, folder.members.size())];
            for (int i = 0; i < children.length; i++) children[i] = bitmapFor(folder.members.get(i), 48);
            value = IconUtils.folder(this, folder.name, children);
        } else if (manualApps.containsKey(key)) {
            ManualApp app = manualApps.get(key);
            Bitmap image = manualBitmap(app);
            value = image == null ? IconUtils.initial(this, app.name)
                    : IconUtils.application(this, app.name, "", new android.graphics.drawable.BitmapDrawable(
                            getResources(), image));
        } else {
            ResolveInfo info = byPackage.get(key);
            if (info == null) return IconUtils.initial(this, key);
            String label = appLabel(info);
            Drawable modern = IconPackModern.drawableFor(this, key, label);
            if (modern != null) {
                value = IconUtils.applicationModern(this, label, key, modern);
            } else {
                Drawable source;
                try { source = getPackageManager().getApplicationIcon(info.activityInfo.applicationInfo); }
                catch (Exception e) {
                    android.util.Log.w("ZinwaLauncher", "App icon unavailable: " + key, e);
                    source = null;
                }
                value = IconUtils.application(this, label, key, source);
            }
        }
        iconCache.put(key, value);
        return value;
    }

    private Bitmap bitmapFor(String key, int size) {
        Drawable drawable = icon(key);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, size, size);
        drawable.draw(canvas);
        return bitmap;
    }

    private Bitmap manualBitmap(ManualApp app) {
        if (app.iconPath == null || app.iconPath.length() == 0) return null;
        Bitmap bitmap = manualBitmaps.get(app.iconPath);
        if (bitmap == null) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 2;
            bitmap = BitmapFactory.decodeFile(app.iconPath, options);
            if (bitmap != null) manualBitmaps.put(app.iconPath, bitmap);
        }
        return bitmap;
    }

    private void renderCurrentScreen() {
        if (drawerVisible) renderDrawer(); else renderHome();
    }

    private void renderHome() {
        drawerVisible = false;
        root = (FrameLayout)getLayoutInflater().inflate(R.layout.launcher_shell, null);
        ImageView background = new ImageView(this);
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap wallpaper = loadWallpaper();
        if (wallpaper != null) background.setImageBitmap(wallpaper);
        else background.setImageResource(R.drawable.wallpaper_zinwa);
        root.addView(background, new FrameLayout.LayoutParams(-1, -1));
        View dim = new View(this);
        dim.setBackgroundColor(Color.argb(Math.round(dimPercent * 2.55f), 0, 0, 0));
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        homeLayer = new LinearLayout(this);
        homeLayer.setOrientation(LinearLayout.VERTICAL);
        root.addView(homeLayer, new FrameLayout.LayoutParams(-1, -1));
        View status = createStatusBar();
        if (showStatus) homeLayer.addView(status, new LinearLayout.LayoutParams(-1, px(28)));

        if (showSearch) {
            View search = createSearchBar();
            LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, px(56));
            searchParams.setMargins(px(16), px(16), px(16), 0);
            homeLayer.addView(search, searchParams);
        } else {
            View spacer = new View(this);
            homeLayer.addView(spacer, new LinearLayout.LayoutParams(1, px(12)));
        }

        pageScroller = new HorizontalScrollView(this);
        pageScroller.setHorizontalScrollBarEnabled(false);
        pageScroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pageScroller.setFillViewport(true);
        pageScroller.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, android.view.MotionEvent event) {
                if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) downX = event.getX();
                if (event.getAction() == android.view.MotionEvent.ACTION_UP &&
                        Math.abs(event.getX() - downX) > px(48)) {
                    setPage(currentPage + (event.getX() < downX ? 1 : -1));
                    return true;
                }
                return false;
            }
        });
        pageStrip = new LinearLayout(this);
        pageStrip.setOrientation(LinearLayout.HORIZONTAL);
        pageScroller.addView(pageStrip, new HorizontalScrollView.LayoutParams(-2, -1));
        homeLayer.addView(pageScroller, new LinearLayout.LayoutParams(-1, 0, 1));

        View dockLine = new View(this);
        dockLine.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, px(1));
        lineParams.setMargins(px(16), 0, px(16), 0);
        homeLayer.addView(dockLine, lineParams);
        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        homeLayer.addView(dots, new LinearLayout.LayoutParams(-1, px(24)));
        dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER);
        dock.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout.LayoutParams dockParams = new LinearLayout.LayoutParams(-1, px(108));
        dockParams.setMargins(0, 0, 0, px(12));
        homeLayer.addView(dock, dockParams);

        renderPages();
        renderDock();
        setHomeGestureTargets(root);
        setContentView(root);
    }

    private Bitmap loadWallpaper() {
        String path = prefs.getString("wallpaper_path", "");
        if (path.length() == 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(path, options);
    }

    private View createStatusBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(12), 0, px(12), 0);
        bar.setBackgroundColor(Color.TRANSPARENT);
        clockView = new TextView(this);
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(14);
        clockView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        clockView.setShadowLayer(2, 0, 1, 0x99000000);
        bar.addView(clockView, new LinearLayout.LayoutParams(0, -1, 1));
        statusRight = new LinearLayout(this);
        statusRight.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        bar.addView(statusRight, new LinearLayout.LayoutParams(-2, -1));
        updateStatusIcons();
        return bar;
    }

    private void updateStatusIcons() {
        if (statusRight == null) return;
        statusRight.removeAllViews();
        View signal = new StatusGlyph(this, "signal");
        View wifi = new StatusGlyph(this, "wifi");
        TextView battery = new TextView(this);
        battery.setText(batteryPercent + "%");
        battery.setTextColor(Color.WHITE);
        battery.setTextSize(12);
        battery.setTypeface(Typeface.DEFAULT_BOLD);
        battery.setGravity(Gravity.CENTER);
        ConnectivityManager manager = (ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo active = manager == null ? null : manager.getActiveNetworkInfo();
        boolean connected = active != null && active.isConnected();
        signal.setVisibility(connected && active.getType() == ConnectivityManager.TYPE_MOBILE
                ? View.VISIBLE : View.INVISIBLE);
        wifi.setVisibility(connected && active.getType() == ConnectivityManager.TYPE_WIFI
                ? View.VISIBLE : View.INVISIBLE);
        statusRight.addView(signal, new LinearLayout.LayoutParams(px(18), px(18)));
        statusRight.addView(wifi, new LinearLayout.LayoutParams(px(19), px(18)));
        statusRight.addView(new StatusGlyph(this, "battery"), new LinearLayout.LayoutParams(px(18), px(18)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -1);
        bp.leftMargin = px(3);
        statusRight.addView(battery, bp);
        TextView settings = new TextView(this);
        settings.setText("⚙");
        settings.setTextSize(15);
        settings.setTextColor(Color.WHITE);
        settings.setGravity(Gravity.CENTER);
        settings.setContentDescription("Ajustes");
        settings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openSettings(); }
        });
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(px(28), -1);
        settingsParams.leftMargin = px(4);
        statusRight.addView(settings, settingsParams);
    }

    private final class StatusGlyph extends View {
        private final String kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        StatusGlyph(Context context, String kind) { super(context); this.kind = kind; }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.FILL);
            float w = getWidth(), h = getHeight();
            if ("signal".equals(kind)) {
                for (int i = 0; i < 4; i++) canvas.drawRect(w*(.12f+i*.21f), h*(.86f-i*.18f),
                        w*(.27f+i*.21f), h*.94f, p);
            } else if ("wifi".equals(kind)) {
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(1.7f));
                canvas.drawArc(new RectF(w*.1f,h*.1f,w*.9f,h*.86f),220,100,false,p);
                canvas.drawArc(new RectF(w*.26f,h*.28f,w*.74f,h*.82f),220,100,false,p);
                p.setStyle(Paint.Style.FILL);canvas.drawCircle(w*.5f,h*.82f,px(1.6f),p);
            } else {
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(1.4f));
                canvas.drawRoundRect(new RectF(w*.12f,h*.2f,w*.88f,h*.83f),px(2),px(2),p);
                p.setStyle(Paint.Style.FILL);canvas.drawRect(w*.89f,h*.38f,w,h*.65f,p);
                canvas.drawRect(w*.19f,h*.29f,w*.19f+(w*.62f*batteryPercent/100f),h*.74f,p);
            }
        }
    }

    private View createSearchBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(16), 0, px(14), 0);
        bar.setBackground(round(0xD9E8EAED, px(28)));
        bar.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        TextView google = new GoogleG(this);
        bar.addView(google, new LinearLayout.LayoutParams(px(24), px(24)));
        searchText = new TextView(this);
        searchText.setText("Buscar con Google");
        searchText.setTextColor(0xFF5F6368);
        searchText.setTextSize(16);
        searchText.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -1, 1);
        textParams.leftMargin = px(16);
        bar.addView(searchText, textParams);
        TextView mic = new MicrophoneGlyph(this);
        bar.addView(mic, new LinearLayout.LayoutParams(px(22), px(24)));
        TextView lens = new LensGlyph(this);
        LinearLayout.LayoutParams lensParams = new LinearLayout.LayoutParams(px(22), px(24));
        lensParams.leftMargin = px(13);
        bar.addView(lens, lensParams);
        google.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openSearch(); }
        });
        searchText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openSearch(); }
        });
        bar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openSearch(); }
        });
        mic.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openVoiceSearch(); }
        });
        lens.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openLens(); }
        });
        return bar;
    }

    private final class GoogleG extends TextView {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        GoogleG(Context context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float r = Math.min(getWidth(), getHeight()) * .39f;
            RectF arc = new RectF(getWidth()/2f-r,getHeight()/2f-r,getWidth()/2f+r,getHeight()/2f+r);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(3));p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0xFF4285F4);canvas.drawArc(arc,-48,85,false,p);
            p.setColor(0xFF34A853);canvas.drawArc(arc,37,75,false,p);
            p.setColor(0xFFFBBC05);canvas.drawArc(arc,112,78,false,p);
            p.setColor(0xFFEA4335);canvas.drawArc(arc,190,122,false,p);
            p.setStyle(Paint.Style.FILL);p.setColor(0xFF4285F4);
            canvas.drawRect(getWidth()/2f,getHeight()/2f-px(1.5f),
                    getWidth()*.92f,getHeight()/2f+px(1.5f),p);
        }
    }

    private final class MicrophoneGlyph extends TextView {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        MicrophoneGlyph(Context context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x=getWidth()/2f,y=getHeight()/2f;
            p.setStyle(Paint.Style.FILL);p.setColor(0xFF4285F4);
            canvas.drawRoundRect(new RectF(x-px(3),y-px(8),x+px(3),y+px(3)),px(4),px(4),p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(1.7f));p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0xFF34A853);canvas.drawArc(new RectF(x-px(7),y-px(4),x+px(7),y+px(8)),0,180,false,p);
            p.setColor(0xFFEA4335);canvas.drawLine(x,y+px(8),x,y+px(11),p);
            p.setColor(0xFFFBBC05);canvas.drawLine(x-px(4),y+px(11),x+px(4),y+px(11),p);
        }
    }

    private final class LensGlyph extends TextView {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        LensGlyph(Context context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x=getWidth()/2f,y=getHeight()/2f;
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(2.2f));
            p.setColor(0xFF4285F4);canvas.drawRoundRect(new RectF(x-px(8),y-px(6),x+px(8),y+px(7)),px(3),px(3),p);
            p.setColor(0xFF34A853);canvas.drawLine(x-px(4),y-px(6),x-px(2),y-px(9),p);
            p.setColor(0xFFEA4335);canvas.drawLine(x-px(2),y-px(9),x+px(4),y-px(9),p);
            p.setColor(0xFFFBBC05);canvas.drawCircle(x,y,px(2.3f),p);
        }
    }

    private void openSearch() {
        final EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint("Buscar apps");
        query.setTextColor(Color.BLACK);
        query.setHintTextColor(0xFF777777);
        final LinearLayout matches = new LinearLayout(this);
        matches.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(matches);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(px(16), px(8), px(16), px(8));
        form.addView(query);
        form.addView(scroll, new LinearLayout.LayoutParams(-1, px(290)));
        final Runnable update = new Runnable() {
            @Override public void run() {
                matches.removeAllViews();
                String value = query.getText().toString().toLowerCase(Locale.getDefault());
                int count = 0;
                for (ResolveInfo info : installed) {
                    if (appLabel(info).toLowerCase(Locale.getDefault()).contains(value)) {
                        matches.addView(drawerRow(info.activityInfo.packageName));
                        count++;
                        if (count >= 8) break;
                    }
                }
                for (ManualApp app : manualApps.values()) {
                    if (app.name.toLowerCase(Locale.getDefault()).contains(value)) {
                        matches.addView(drawerRow(app.id));
                        count++;
                    }
                }
            }
        };
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) { update.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        update.run();
        new AlertDialog.Builder(this).setTitle("Buscar")
                .setView(form)
                .setPositiveButton("Google", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog,int which) {
                        String text=query.getText().toString().trim();
                        if (text.length()==0) return;
                        Intent web=new Intent(Intent.ACTION_WEB_SEARCH);
                        web.putExtra("query",text);
                        try { startActivity(web); } catch (Exception e) { openGoogleUrl(text); }
                    }
                }).setNegativeButton("Cerrar",null).show();
        query.requestFocus();
    }

    private void openGoogleUrl(String text) {
        try { startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=" + Uri.encode(text)))); }
        catch (Exception e) { toast("No hay navegador disponible"); }
    }

    private void openVoiceSearch() {
        Intent voice = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        try { startActivity(voice); }
        catch (Exception e) { toast("Búsqueda por voz no disponible en BB10"); }
    }

    private void openLens() {
        Intent lens = getPackageManager().getLaunchIntentForPackage("com.google.android.googlequicksearchbox");
        if (lens != null) {
            lens.setAction("com.google.android.googlequicksearchbox.LENS");
            try { startActivity(lens); return; } catch (Exception ignored) { }
        }
        toast("Google Lens no está disponible");
    }

    private void renderPages() {
        pageStrip.removeAllViews();
        int width = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        int pageCount = Math.max(3, (home.size() + HOME_COLUMNS - 1) / HOME_COLUMNS);
        for (int page = 0; page < pageCount; page++) {
            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(px(16), px(showSearch ? 24 : 20), px(16), 0);
            pageStrip.addView(content, new LinearLayout.LayoutParams(width, -1));
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
            content.addView(row, new LinearLayout.LayoutParams(-1, px(120)));
            for (int slot = 0; slot < HOME_COLUMNS; slot++) {
                int index = page * HOME_COLUMNS + slot;
                String key = index < home.size() ? home.get(index) : null;
                View cell = key == null ? blankCell() : appCell(key, false, true);
                row.addView(cell, new LinearLayout.LayoutParams(0, px(118), 1f));
            }
        }
        buildDots(pageCount);
        pageScroller.post(new Runnable() {
            @Override public void run() { setPage(currentPage); }
        });
    }

    private View blankCell() {
        View blank = new View(this);
        blank.setMinimumHeight(px(48));
        blank.setFocusable(false);
        return blank;
    }

    private void buildDots(int count) {
        dots.removeAllViews();
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < count; i++) {
            View dot = new View(this);
            dot.setBackground(round(i == currentPage ? accent : 0x66FFFFFF, px(8)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(px(6), px(6));
            params.setMargins(px(4), 0, px(4), 0);
            dots.addView(dot, params);
        }
    }

    private void setPage(int value) {
        if (pageStrip == null || pageStrip.getChildCount() == 0) return;
        currentPage = Math.max(0, Math.min(value, pageStrip.getChildCount() - 1));
        pageScroller.smoothScrollTo(currentPage * pageScroller.getWidth(), 0);
        buildDots(pageStrip.getChildCount());
        saveState();
    }

    private void renderDock() {
        dock.removeAllViews();
        for (int slot = 0; slot < DOCK_COUNT; slot++) {
            String key = slot < dockEntries.size() ? dockEntries.get(slot) : null;
            View cell = key == null ? blankCell() : appCell(key, true, false);
            dock.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            setDockTarget(cell, slot);
        }
    }

    private View appCell(final String key, boolean isDock, boolean isHome) {
        final LauncherEntry item = resolveEntry(key);
        if (item == null) return blankCell();
        final LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        cell.setFocusable(true);
        cell.setFocusableInTouchMode(true);
        cell.setTag(key);
        cell.setContentDescription(item.label);
        ImageView iconView = new ImageView(this);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconView.setImageDrawable(icon(key));
        int iconSize = isDock ? Math.min(DEFAULT_ICON_PX, px(iconPixels))
                : isHome ? px(iconPixels) : px(81);
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        cell.addView(iconView, imageParams);
        if (showLabels && (isHome || isDock)) {
            TextView label = labelView(item.label, isDock ? 11 : 12);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, px(isDock ? 18 : 22));
            textParams.topMargin = px(4);
            cell.addView(label, textParams);
        } else if (!isHome && !isDock && showLabels) {
            TextView label = labelView(item.label, 11);
            cell.addView(label, new LinearLayout.LayoutParams(-1, px(20)));
        }
        cell.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { activate(key); }
        });
        final boolean[] directDragging = new boolean[]{false};
        final long[] pressedAt = new long[]{0};
        final float[] touchOrigin = new float[]{0, 0};
        final Runnable dragStart = new Runnable() {
            @Override public void run() {
                directDragging[0] = true;
                startDragging(cell, key);
            }
        };
        cell.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, android.view.MotionEvent event) {
                int action = event.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    directDragging[0] = false;
                    pressedAt[0] = System.currentTimeMillis();
                    touchOrigin[0] = event.getX();
                    touchOrigin[1] = event.getY();
                    handler.postDelayed(dragStart, 1000L);
                    return false;
                }
                if (action == android.view.MotionEvent.ACTION_MOVE &&
                        (Math.abs(event.getX() - touchOrigin[0]) > px(18) ||
                                Math.abs(event.getY() - touchOrigin[1]) > px(18))) {
                    if (!directDragging[0]) handler.removeCallbacks(dragStart);
                    return false;
                }
                if (action == android.view.MotionEvent.ACTION_UP) {
                    handler.removeCallbacks(dragStart);
                    if (directDragging[0]) return true;
                    if (System.currentTimeMillis() - pressedAt[0] >= 600L) {
                        showEntryMenu(key, view, isHome || isDock);
                        return true;
                    }
                } else if (action == android.view.MotionEvent.ACTION_CANCEL) {
                    handler.removeCallbacks(dragStart);
                }
                return false;
            }
        });
        setDragHandler(cell, key);
        return cell;
    }

    private TextView labelView(String label, int size) {
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(Color.WHITE);
        text.setTextSize(size);
        text.setGravity(Gravity.CENTER);
        text.setSingleLine(true);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.setShadowLayer(2, 0, 1, 0x4D000000);
        return text;
    }

    private LauncherEntry resolveEntry(String key) {
        if (key == null) return null;
        Folder folder = folderFor(key);
        if (folder != null) return new LauncherEntry(key, folder.name, LauncherEntry.FOLDER);
        ManualApp manual = manualApps.get(key);
        if (manual != null) return new LauncherEntry(key, manual.name, LauncherEntry.MANUAL);
        ResolveInfo info = byPackage.get(key);
        if (info == null) return null;
        return new LauncherEntry(key, appLabel(info), LauncherEntry.APP);
    }

    private void setDragHandler(View target, final String key) {
        target.setOnDragListener(new View.OnDragListener() {
            @Override public boolean onDrag(View view, android.view.DragEvent event) {
                if (event.getAction() == android.view.DragEvent.ACTION_DRAG_ENDED) {
                    view.setAlpha(1f);
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                    return true;
                }
                if (event.getAction() == android.view.DragEvent.ACTION_DROP) {
                    String source = event.getClipData().getItemAt(0).getText().toString();
                    if (!source.equals(key)) mergeIntoFolder(source, key);
                    return true;
                }
                return event.getAction() == android.view.DragEvent.ACTION_DRAG_STARTED ||
                        event.getAction() == android.view.DragEvent.ACTION_DRAG_ENTERED ||
                        event.getAction() == android.view.DragEvent.ACTION_DRAG_LOCATION ||
                        event.getAction() == android.view.DragEvent.ACTION_DRAG_EXITED;
            }
        });
    }

    private void startDragging(View view, String key) {
        Vibrator vibrator = (Vibrator)getSystemService(VIBRATOR_SERVICE);
        if (vibrator != null) vibrator.vibrate(50L);
        else view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        view.setAlpha(.8f);
        view.setScaleX(1.1f);
        view.setScaleY(1.1f);
        try {
            view.startDrag(ClipData.newPlainText("launcher-entry", key),
                    new View.DragShadowBuilder(view), key, 0);
        } catch (Exception e) {
            android.util.Log.e("ZinwaLauncher", "Could not start drag", e);
        }
    }

    private void setHomeGestureTargets(final View scene) {
        scene.setOnDragListener(new View.OnDragListener() {
            @Override public boolean onDrag(View view, android.view.DragEvent event) {
                int action = event.getAction();
                if (action == android.view.DragEvent.ACTION_DRAG_LOCATION) {
                    long now = System.currentTimeMillis();
                    int direction = event.getX() < px(22) ? -1 :
                            event.getX() > view.getWidth() - px(22) ? 1 : 0;
                    if (direction != 0 && now - lastEdgePageAt > 500) {
                        lastEdgePageAt = now;
                        setPage(currentPage + direction);
                    }
                    return true;
                }
                if (action == android.view.DragEvent.ACTION_DROP) {
                    String source = event.getClipData().getItemAt(0).getText().toString();
                    float dockTop = homeLayer.getTop() + dock.getTop();
                    if (event.getY() >= dockTop && event.getY() <= dockTop + dock.getHeight()) {
                        int target = Math.min(DOCK_COUNT-1,
                                Math.max(0, (int)(event.getX() / Math.max(1, view.getWidth()/(float)DOCK_COUNT))));
                        moveToDock(source, target);
                        return true;
                    }
                    float pageWidth = Math.max(1, pageScroller.getWidth());
                    int page = Math.max(0, Math.min((int)(event.getX()/pageWidth), pageStrip.getChildCount()-1));
                    float localX = event.getX() - page*pageWidth;
                    int col = Math.min(HOME_COLUMNS-1, Math.max(0,
                            (int)(localX / (pageWidth/HOME_COLUMNS))));
                    int targetIndex = page*HOME_COLUMNS + col;
                    if (targetIndex < home.size() && !home.get(targetIndex).equals(source))
                        mergeIntoFolder(source, home.get(targetIndex));
                    else moveHome(source, targetIndex);
                    return true;
                }
                return action == android.view.DragEvent.ACTION_DRAG_STARTED ||
                        action == android.view.DragEvent.ACTION_DRAG_ENTERED ||
                        action == android.view.DragEvent.ACTION_DRAG_EXITED;
            }
        });
    }

    private void setDockTarget(View target, final int position) {
        target.setOnDragListener(new View.OnDragListener() {
            @Override public boolean onDrag(View view, android.view.DragEvent event) {
                if (event.getAction() == android.view.DragEvent.ACTION_DROP) {
                    moveToDock(event.getClipData().getItemAt(0).getText().toString(), position);
                    return true;
                }
                return event.getAction() == android.view.DragEvent.ACTION_DRAG_STARTED ||
                        event.getAction() == android.view.DragEvent.ACTION_DRAG_ENTERED ||
                        event.getAction() == android.view.DragEvent.ACTION_DRAG_LOCATION ||
                        event.getAction() == android.view.DragEvent.ACTION_DRAG_EXITED;
            }
        });
    }

    private void moveHome(String entry, int target) {
        dockEntries.remove(entry);
        home.remove(entry);
        home.add(Math.max(0, Math.min(target, home.size())), entry);
        saveState();
        renderHome();
    }

    private void moveToDock(String entry, int target) {
        home.remove(entry);
        dockEntries.remove(entry);
        String displaced = target < dockEntries.size() ? dockEntries.get(target) : null;
        if (displaced != null) {
            dockEntries.remove(target);
            if (!home.contains(displaced) && !isFolderMember(displaced)) home.add(displaced);
        }
        dockEntries.add(Math.min(target, dockEntries.size()), entry);
        while (dockEntries.size() > DOCK_COUNT) {
            String overflow = dockEntries.remove(dockEntries.size()-1);
            if (!home.contains(overflow)) home.add(overflow);
        }
        saveState();
        renderHome();
    }

    private boolean isFolderMember(String key) {
        for (Folder folder : folders.values()) if (folder.members.contains(key)) return true;
        return false;
    }

    private void mergeIntoFolder(String source, String target) {
        Folder destination = folderFor(target);
        if (destination == null) {
            ArrayList<String> members = membersFor(source);
            for (String member : membersFor(target)) if (!members.contains(member)) members.add(member);
            home.remove(source);
            home.remove(target);
            dockEntries.remove(source);
            dockEntries.remove(target);
            destination = new Folder();
            destination.id = String.valueOf(System.currentTimeMillis());
            destination.name = "Carpeta";
            destination.members.addAll(members);
            folders.put(destination.id, destination);
            home.add(folderKey(destination.id));
        } else {
            for (String member : membersFor(source))
                if (!destination.members.contains(member)) destination.members.add(member);
            home.remove(source);
            dockEntries.remove(source);
            if (isFolder(source)) folders.remove(folderId(source));
        }
        saveState();
        renderHome();
    }

    private ArrayList<String> membersFor(String key) {
        Folder folder = folderFor(key);
        if (folder != null) return new ArrayList<String>(folder.members);
        ArrayList<String> result = new ArrayList<String>();
        result.add(key);
        return result;
    }

    private void activate(String key) {
        if (isFolder(key)) { showFolder(key); return; }
        ManualApp manual = manualApps.get(key);
        if (manual != null) { launchManual(manual); return; }
        Intent intent = getPackageManager().getLaunchIntentForPackage(key);
        if (intent == null) {
            toast("La aplicación no ofrece un acceso de inicio");
            return;
        }
        try { startActivity(intent); }
        catch (Exception e) {
            android.util.Log.e("ZinwaLauncher", "Unable to open app " + key, e);
            toast("No se pudo abrir la aplicación");
        }
    }

    private void launchManual(ManualApp app) {
        try {
            Intent intent;
            if (app.uri.startsWith("intent:")) intent = Intent.parseUri(app.uri, Intent.URI_INTENT_SCHEME);
            else intent = new Intent(Intent.ACTION_VIEW, Uri.parse(app.uri));
            startActivity(intent);
        } catch (Exception e) {
            android.util.Log.e("ZinwaLauncher", "BB10 invocation failed for " + app.name, e);
            toast("BB10 no reconoció la URI de invocación");
        }
    }

    private void showEntryMenu(final String key, final View source, final boolean fromHome) {
        final String[] choices = {"Abrir", "Mover", "Añadir a Favoritos", "Añadir a Inicio",
                "Crear Carpeta", "Info", "Desinstalar"};
        new AlertDialog.Builder(this).setItems(choices, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int which) {
                switch (which) {
                    case 0: activate(key); break;
                    case 1:
                        if (source != null) startDragging(source, key);
                        break;
                    case 2: moveToDock(key, dockEntries.size()); break;
                    case 3:
                        dockEntries.remove(key);
                        if (!home.contains(key) && !isFolderMember(key)) home.add(key);
                        saveState(); renderHome(); break;
                    case 4: chooseFolderTarget(key); break;
                    case 5: showAppInfo(key); break;
                    case 6: uninstall(key); break;
                }
            }
        }).show();
    }

    private void chooseFolderTarget(final String source) {
        final ArrayList<String> targets = new ArrayList<String>();
        final ArrayList<String> names = new ArrayList<String>();
        for (String key : home) if (!key.equals(source)) { targets.add(key); names.add(entryLabel(key)); }
        if (targets.isEmpty()) { toast("Añade otra app al Home antes de crear una carpeta"); return; }
        new AlertDialog.Builder(this).setTitle("Crear carpeta con")
                .setItems(names.toArray(new String[names.size()]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        mergeIntoFolder(source, targets.get(which));
                    }
                }).show();
    }

    private void showAppInfo(String key) {
        if (manualApps.containsKey(key)) { editManualApp(manualApps.get(key)); return; }
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + key));
        try { startActivity(intent); } catch (Exception e) { toast("Información no disponible"); }
    }

    private void uninstall(String key) {
        if (manualApps.containsKey(key)) {
            deleteManual(key);
            return;
        }
        try { startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + key))); }
        catch (Exception e) { toast("El sistema no permite desinstalar esta app"); }
    }

    private void showFolder(final String key) {
        final Folder folder = folderFor(key);
        if (folder == null) return;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(18), px(8), px(18), px(8));
        final EditText title = new EditText(this);
        title.setSingleLine(true);
        title.setText(folder.name);
        title.setTextSize(18);
        panel.addView(title, new LinearLayout.LayoutParams(-1, px(48)));
        ScrollView scroll = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        for (final String member : new ArrayList<String>(folder.members)) {
            View cell = appCell(member, false, false);
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = px(96);
            params.height = px(116);
            grid.addView(cell, params);
            cell.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View view) {
                    folder.members.remove(member);
                    if (!home.contains(member)) home.add(member);
                    saveState(); renderHome(); folderDialog.dismiss();
                    return true;
                }
            });
        }
        scroll.addView(grid);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, px(250)));
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        TextView add = actionText("Añadir app");
        TextView delete = actionText("Eliminar carpeta");
        actions.addView(add, new LinearLayout.LayoutParams(0, px(48), 1));
        actions.addView(delete, new LinearLayout.LayoutParams(0, px(48), 1));
        panel.addView(actions);
        folderDialog = new AlertDialog.Builder(this).setTitle("Carpeta")
                .setView(panel).setPositiveButton("Guardar nombre", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        String value = title.getText().toString().trim();
                        if (value.length() > 0) folder.name = value;
                        saveState(); renderHome();
                    }
                }).setNegativeButton("Cerrar", null).create();
        folderDialog.getWindow();
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { chooseAppsForFolder(key); }
        });
        delete.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                int position = home.indexOf(key);
                home.remove(key);
                folders.remove(folder.id);
                for (String member : folder.members)
                    home.add(Math.max(0, Math.min(position++, home.size())), member);
                saveState(); folderDialog.dismiss(); renderHome();
            }
        });
        folderDialog.show();
        folderDialog.getWindow().setLayout(px(500), px(400));
    }

    private TextView actionText(String label) {
        TextView text = new TextView(this);
        text.setText(label);text.setTextColor(0xFF202124);text.setGravity(Gravity.CENTER);
        text.setTextSize(13);return text;
    }

    private void chooseAppsForFolder(final String folderKey) {
        final Folder folder = folderFor(folderKey);
        if (folder == null) return;
        final ArrayList<String> candidates = new ArrayList<String>();
        final ArrayList<String> labels = new ArrayList<String>();
        for (ResolveInfo info : installed) {
            String pkg = info.activityInfo.packageName;
            if (!folder.members.contains(pkg) && !isFolderMember(pkg)) { candidates.add(pkg); labels.add(appLabel(info)); }
        }
        for (ManualApp app : manualApps.values()) {
            if (!folder.members.contains(app.id) && !isFolderMember(app.id)) {
                candidates.add(app.id); labels.add(app.name + " (BB10)");
            }
        }
        final boolean[] checked = new boolean[candidates.size()];
        new AlertDialog.Builder(this).setTitle("Añadir a " + folder.name)
                .setMultiChoiceItems(labels.toArray(new String[labels.size()]), checked,
                        new DialogInterface.OnMultiChoiceClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which, boolean value) {
                                checked[which] = value;
                            }
                        }).setPositiveButton("Añadir", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        for (int i=0;i<candidates.size();i++) if (checked[i]) {
                            String item=candidates.get(i);if(!folder.members.contains(item))folder.members.add(item);
                            home.remove(item);dockEntries.remove(item);
                        }
                        saveState();renderHome();
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    private void renderDrawer() {
        drawerVisible = true;
        root = (FrameLayout)getLayoutInflater().inflate(R.layout.launcher_shell, null);
        ImageView background = new ImageView(this);
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap wallpaper = loadWallpaper();
        if (wallpaper != null) background.setImageBitmap(wallpaper);
        else background.setImageResource(R.drawable.wallpaper_zinwa);
        root.addView(background, new FrameLayout.LayoutParams(-1, -1));
        View tint = new View(this);
        tint.setBackgroundColor(darkTheme ? 0xEE101624 : 0xEEF7F8FC);
        root.addView(tint, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(16), px(30), px(16), px(16));
        panel.setBackground(round(darkTheme ? 0xF3111520 : 0xF4FFFFFF, px(28)));
        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(-1, -1);
        panelParams.setMargins(0, px(8), 0, 0);
        root.addView(panel, panelParams);
        final EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("⌕   Buscar apps");
        search.setTextColor(darkTheme ? Color.WHITE : Color.BLACK);
        search.setHintTextColor(darkTheme ? 0xFFB7BFCD : 0xFF60636A);
        search.setPadding(px(16), 0, px(16), 0);
        search.setBackground(round(darkTheme ? 0xFF242B39 : 0xFFECEFF3, px(24)));
        panel.addView(search, new LinearLayout.LayoutParams(-1, px(52)));
        final GridLayout grid = new GridLayout(this);
        grid.setColumnCount(columns);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(grid);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1);
        scrollParams.topMargin = px(12);
        panel.addView(scroll, scrollParams);
        final Runnable update = new Runnable() {
            @Override public void run() {
                grid.removeAllViews();
                ArrayList<String> all = allEntries();
                String query = search.getText().toString().toLowerCase(Locale.getDefault());
                int contentWidth = getResources().getDisplayMetrics().widthPixels - px(32);
                int cell = Math.max(px(74), contentWidth / columns);
                for (String key : all) {
                    if (!entryLabel(key).toLowerCase(Locale.getDefault()).contains(query)) continue;
                    View item = appCell(key, false, false);
                    GridLayout.LayoutParams params = new GridLayout.LayoutParams();
                    params.width = cell - px(4);
                    params.height = px(122);
                    params.setMargins(px(2), px(5), px(2), px(5));
                    grid.addView(item, params);
                }
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) { update.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        update.run();
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, android.view.MotionEvent event) {
                if(event.getAction()==android.view.MotionEvent.ACTION_DOWN) gestureY=event.getY();
                if(event.getAction()==android.view.MotionEvent.ACTION_UP&&event.getY()-gestureY>px(55)){
                    renderHome();return true;
                }
                return false;
            }
        });
        root.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View view,int keyCode,KeyEvent event) {
                if(event.getAction()==KeyEvent.ACTION_DOWN&&keyCode==KeyEvent.KEYCODE_BACK){renderHome();return true;}
                return false;
            }
        });
        setContentView(root);
    }

    private ArrayList<String> allEntries() {
        ArrayList<String> result = new ArrayList<String>();
        for (ResolveInfo info : installed) result.add(info.activityInfo.packageName);
        result.addAll(manualApps.keySet());
        Collections.sort(result, new Comparator<String>() {
            @Override public int compare(String a,String b){return entryLabel(a).compareToIgnoreCase(entryLabel(b));}
        });
        return result;
    }

    private View drawerRow(String key) {
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon=new ImageView(this);icon.setImageDrawable(icon(key));
        row.addView(icon,new LinearLayout.LayoutParams(px(42),px(42)));
        TextView label=new TextView(this);label.setText(entryLabel(key));label.setTextSize(14);
        label.setTextColor(Color.BLACK);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(48));lp.leftMargin=px(12);
        row.addView(label,lp);
        row.setOnClickListener(new View.OnClickListener(){@Override public void onClick(View view){activate(key);}});
        return row;
    }

    private void openSettings() {
        final String[] choices={"Cambiar fondo","Restaurar fondo Zinwa Q25","Oscurecimiento 0-60%",
                "Tema claro/oscuro","Color de acento","Tamaño de iconos","Columnas Home/Cajón",
                "Mostrar/ocultar nombres","Mostrar/ocultar búsqueda","Mostrar/ocultar estado",
                "Añadir app BB10 (.bar) manualmente","Gestionar apps BB10","Restablecer Home",
                "Salir al sistema BB10"};
        settingsOpen = true;
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Ajustes Zinwa")
                .setItems(choices,new DialogInterface.OnClickListener(){
                    @Override public void onClick(DialogInterface dialog,int which){
                        settingsOpen = false;
                        switch(which){
                            case 0:pickWallpaper();break;
                            case 1:restoreWallpaper();break;
                            case 2:chooseDimming();break;
                            case 3:darkTheme=!darkTheme;savePreference("dark",darkTheme);renderHome();break;
                            case 4:chooseAccent();break;
                            case 5:chooseIconSize();break;
                            case 6:chooseColumns();break;
                            case 7:showLabels=!showLabels;savePreference("labels",showLabels);renderHome();break;
                            case 8:showSearch=!showSearch;savePreference("show_search",showSearch);renderHome();break;
                            case 9:showStatus=!showStatus;savePreference("show_status",showStatus);renderHome();break;
                            case 10:editManualApp(null);break;
                            case 11:manageManualApps();break;
                            case 12:resetHome();break;
                            case 13:finish();break;
                        }
                    }
                }).create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dismissed) { settingsOpen = false; }
        });
        dialog.show();
    }

    private void pickWallpaper() {
        Intent pick = new Intent(Intent.ACTION_PICK,
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        pick.setType("image/*");
        if (pick.resolveActivity(getPackageManager()) == null) {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
        }
        try {
            startActivityForResult(pick, PICK_WALLPAPER);
        } catch (Exception firstFailure) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.setType("image/*");
            try { startActivityForResult(fallback, PICK_WALLPAPER); }
            catch (Exception secondFailure) {
                android.util.Log.e("ZinwaLauncher", "No image picker is available", secondFailure);
                toast("No hay una galería o selector de archivos disponible");
            }
        }
    }

    private void restoreWallpaper() {
        prefs.edit().remove("wallpaper_path").putInt("dim",15).commit();
        dimPercent=15;
        File previous=new File(getFilesDir(),"custom-wallpaper.jpg");
        if(previous.exists())previous.delete();
        renderHome();
    }

    private void chooseDimming() {
        final SeekBar slider=new SeekBar(this);slider.setMax(12);slider.setProgress(dimPercent/5);
        final TextView preview=new TextView(this);preview.setText("Oscurecimiento: "+dimPercent+"%");
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(16),px(8),px(16),px(8));content.addView(preview);content.addView(slider);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int value,boolean user){
                preview.setText("Oscurecimiento: "+(value*5)+"%");
                if(root!=null){View shade=root.getChildAt(1);if(shade!=null)shade.setBackgroundColor(Color.argb(value*5*255/100,0,0,0));}
            }
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        new AlertDialog.Builder(this).setTitle("Fondo").setView(content)
                .setPositiveButton("Guardar",new DialogInterface.OnClickListener(){
                    @Override public void onClick(DialogInterface dialog,int which){
                        dimPercent=slider.getProgress()*5;savePreference("dim",dimPercent);renderHome();
                    }
                }).setNegativeButton("Cancelar",new DialogInterface.OnClickListener(){
                    @Override public void onClick(DialogInterface dialog,int which){renderHome();}
                }).show();
    }

    private void chooseAccent() {
        final String[] names={"Verde menta","Azul","Lila","Rosa","Naranja","Rojo"};
        final int[] colors={0xFF6EE7B7,0xFF4285F4,0xFF9B72CB,0xFFF472B6,0xFFFB923C,0xFFEF4444};
        new AlertDialog.Builder(this).setTitle("Color de acento").setItems(names,
                new DialogInterface.OnClickListener(){@Override public void onClick(DialogInterface d,int w){
                    accent=colors[w];savePreference("accent",accent);renderHome();
                }}).show();
    }

    private void chooseIconSize() {
        final String[] labels={"Pequeño - 74 px","Mediano - 88 px","Grande - 103 px"};
        final int[] sizes={MIN_ICON_PX,DEFAULT_ICON_PX,MAX_ICON_PX};
        int checked=iconPixels==MIN_ICON_PX?0:iconPixels==MAX_ICON_PX?2:1;
        new AlertDialog.Builder(this).setTitle("Tamaño de iconos").setSingleChoiceItems(labels,checked,
                new DialogInterface.OnClickListener(){@Override public void onClick(DialogInterface d,int w){
                    iconPixels=sizes[w];savePreference("icon_px",iconPixels);d.dismiss();renderHome();
                }}).setNegativeButton("Cerrar",null).show();
    }

    private void chooseColumns() {
        final String[] values={"3 columnas","4 columnas","5 columnas"};
        new AlertDialog.Builder(this).setTitle("Columnas").setSingleChoiceItems(values,columns-3,
                new DialogInterface.OnClickListener(){@Override public void onClick(DialogInterface d,int w){
                    columns=w+3;savePreference("columns",columns);d.dismiss();renderHome();
                }}).setNegativeButton("Cerrar",null).show();
    }

    private void resetHome() {
        home.clear();dockEntries.clear();folders.clear();currentPage=0;
        ArrayList<String> initialHome = preferredHomeEntries();
        home.addAll(initialHome);
        Set<String> placed=new HashSet<String>(initialHome);
        for(ResolveInfo info:installed){
            if(placed.size()>=9)break;
            String pkg=info.activityInfo.packageName;if(placed.add(pkg))dockEntries.add(pkg);
        }
        saveState();renderHome();
    }

    private void editManualApp(final ManualApp existing) {
        editorOpen = true;
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(px(14),px(6),px(14),px(6));
        final EditText name=new EditText(this);name.setSingleLine(true);name.setHint("Nombre de la app BB10");
        final EditText uri=new EditText(this);uri.setSingleLine(true);uri.setHint("URI de invocación / Intent");
        if(existing!=null){name.setText(existing.name);uri.setText(existing.uri);}
        editingManualId=existing==null?null:existing.id;
        manualName=name;manualUri=uri;
        pendingManualIcon=existing==null?null:existing.iconPath;
        manualIconLabel=new TextView(this);manualIconLabel.setText(pendingManualIcon==null?
                "Icono Material You automático":"Icono personalizado");manualIconLabel.setTextColor(accent);
        TextView pickIcon=new TextView(this);pickIcon.setText("Elegir icono de Galería / Archivos");
        pickIcon.setTextColor(accent);pickIcon.setGravity(Gravity.CENTER);
        pickIcon.setOnClickListener(new View.OnClickListener(){@Override public void onClick(View view){
            Intent pick=new Intent(Intent.ACTION_GET_CONTENT);pick.setType("image/*");
            try{startActivityForResult(pick,PICK_MANUAL_ICON);}catch(Exception e){toast("No se pudo abrir Galería");}
        }});
        form.addView(name);form.addView(uri);
        form.addView(pickIcon,new LinearLayout.LayoutParams(-1,px(44)));form.addView(manualIconLabel);
        form.addView(makeLabel("Pegue una URI que BB10 pueda invocar; el nombre no identifica por sí solo el paquete .bar."));
        AlertDialog editor = new AlertDialog.Builder(this)
                .setTitle(existing==null?"Añadir app BB10 (.bar)":"Editar app BB10")
                .setView(form).setPositiveButton("Guardar",new DialogInterface.OnClickListener(){
                    @Override public void onClick(DialogInterface d,int w){
                        String n=name.getText().toString().trim(),u=uri.getText().toString().trim();
                        if(n.length()==0||u.length()==0){toast("Nombre y URI son obligatorios");return;}
                        ManualApp app=existing==null?new ManualApp():existing;
                        if(existing==null)app.id="bb10:"+System.currentTimeMillis();
                        app.name=n;app.uri=u;app.iconPath=pendingManualIcon;
                        manualApps.put(app.id,app);
                        iconCache.remove(app.id);
                        if(!home.contains(app.id)&&!isFolderMember(app.id))home.add(app.id);
                        clearManualEditor();saveState();renderHome();
                    }
                }).setNegativeButton("Cancelar",new DialogInterface.OnClickListener(){
                    @Override public void onClick(DialogInterface d,int w){clearManualEditor();}
                }).create();
        editor.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dialog) { editorOpen = false; }
        });
        editor.show();
    }

    private void clearManualEditor(){manualName=null;manualUri=null;manualIconLabel=null;pendingManualIcon=null;editingManualId=null;editorOpen=false;}

    private View makeLabel(String value) {
        TextView text=new TextView(this);text.setText(value);text.setTextSize(11);text.setTextColor(0xFF666666);return text;
    }

    private void manageManualApps() {
        final ArrayList<ManualApp> apps=new ArrayList<ManualApp>(manualApps.values());
        if(apps.isEmpty()){toast("No hay apps BB10 manuales guardadas");return;}
        String[] names=new String[apps.size()];
        for(int i=0;i<apps.size();i++)names[i]=apps.get(i).name;
        new AlertDialog.Builder(this).setTitle("Apps BB10 guardadas").setItems(names,
                new DialogInterface.OnClickListener(){@Override public void onClick(DialogInterface d,int w){
                    final ManualApp app=apps.get(w);
                    new AlertDialog.Builder(LauncherActivity.this).setTitle(app.name)
                            .setItems(new String[]{"Editar","Borrar"},new DialogInterface.OnClickListener(){
                                @Override public void onClick(DialogInterface dialog,int which){
                                    if(which==0)editManualApp(app);else deleteManual(app.id);
                                }}).show();
                }}).show();
    }

    private void deleteManual(String id) {
        manualApps.remove(id);home.remove(id);dockEntries.remove(id);
        for(Folder folder:folders.values())folder.members.remove(id);
        saveState();renderHome();
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        if(requestCode==PICK_MANUAL_ICON){
            try{
                Bitmap image=decodeCrop(data.getData());
                File path=new File(getFilesDir(),"manual-icon-"+System.currentTimeMillis()+".png");
                FileOutputStream out=new FileOutputStream(path);image.compress(Bitmap.CompressFormat.PNG,100,out);out.close();
                if(manualBitmaps.size()>=16)manualBitmaps.clear();
                pendingManualIcon=path.getAbsolutePath();
                if(editingManualId!=null)iconCache.remove(editingManualId);
                if(manualIconLabel!=null)manualIconLabel.setText("Icono personalizado seleccionado");
            }catch(Exception e){android.util.Log.e("ZinwaLauncher","Icon import failed",e);toast("No se pudo cargar el icono");}
        }else if(requestCode==PICK_WALLPAPER){
            try{
                Bitmap image=decodeCrop(data.getData());
                File path=new File(getFilesDir(),"custom-wallpaper.jpg");
                FileOutputStream out=new FileOutputStream(path);
                image.compress(Bitmap.CompressFormat.JPEG,94,out);out.close();image.recycle();
                prefs.edit().putString("wallpaper_path",path.getAbsolutePath()).commit();
                renderHome();
            }catch(Exception e){android.util.Log.e("ZinwaLauncher","Wallpaper import failed",e);toast("No se pudo cargar la imagen");}
        }
    }

    private Bitmap decodeCrop(Uri uri) throws Exception {
        InputStream first=getContentResolver().openInputStream(uri);
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeStream(first,null,bounds);first.close();
        int sample=1;while(bounds.outWidth/sample>1440||bounds.outHeight/sample>1440)sample*=2;
        InputStream next=getContentResolver().openInputStream(uri);
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=sample;
        options.inPreferredConfig=Bitmap.Config.RGB_565;
        Bitmap decoded=BitmapFactory.decodeStream(next,null,options);next.close();
        if(decoded==null)throw new IllegalArgumentException("Invalid image");
        int side=Math.min(decoded.getWidth(),decoded.getHeight());
        int x=(decoded.getWidth()-side)/2,y=(decoded.getHeight()-side)/2;
        Bitmap crop=Bitmap.createBitmap(decoded,x,y,side,side);
        Bitmap result=Bitmap.createScaledBitmap(crop,720,720,true);
        if(crop!=decoded)crop.recycle();decoded.recycle();
        return result;
    }

    private void openGoogleUrlFromSearch(String value) { openGoogleUrl(value); }

    private void setSettingsKeyFocus(View view) {
        if(view!=null)view.setFocusableInTouchMode(true);
    }

    @Override public void onBackPressed() {
        if(folderDialog!=null&&folderDialog.isShowing()){folderDialog.dismiss();return;}
        if(drawerVisible){renderHome();return;}
        saveState();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(event.getAction()==KeyEvent.ACTION_DOWN){
            int code=event.getKeyCode();
            if(code==KeyEvent.KEYCODE_MENU){openSettings();return true;}
            if(drawerVisible&&code==KeyEvent.KEYCODE_BACK){renderHome();return true;}
            if(!drawerVisible&&(code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT)){
                if(event.getRepeatCount()==0){
                    View focus=getCurrentFocus();
                    if(focus!=null&&focus.getTag() instanceof String&&
                            (code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT)){
                        if(code==KeyEvent.KEYCODE_DPAD_LEFT&&focus.getLeft()<=0)setPage(currentPage-1);
                        if(code==KeyEvent.KEYCODE_DPAD_RIGHT&&focus.getRight()>=root.getWidth()-px(4))setPage(currentPage+1);
                    }
                }
            }
            if((code==KeyEvent.KEYCODE_DPAD_CENTER||code==KeyEvent.KEYCODE_ENTER)&&event.isLongPress()){
                View focus=getCurrentFocus();
                if(focus!=null&&focus.getTag() instanceof String){startDragging(focus,(String)focus.getTag());return true;}
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            dispatchDownX = event.getX();
            dispatchDownY = event.getY();
        } else if (action == android.view.MotionEvent.ACTION_UP) {
            float deltaY = event.getY() - dispatchDownY;
            float deltaX = event.getX() - dispatchDownX;
            if (Math.abs(deltaY) > px(70) && Math.abs(deltaY) > Math.abs(deltaX) * 1.25f) {
                if (!drawerVisible && deltaY < 0 && !settingsOpen && !editorOpen) {
                    renderDrawer();
                    return true;
                }
                if (drawerVisible && deltaY > 0) {
                    renderHome();
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean onTrackballEvent(android.view.MotionEvent event) {
        if(!drawerVisible&&event.getAction()==android.view.MotionEvent.ACTION_MOVE){
            if(event.getX()>.7f){setPage(currentPage+1);return true;}
            if(event.getX()<-.7f){setPage(currentPage-1);return true;}
        }
        return super.onTrackballEvent(event);
    }

    private void toast(String message) { Toast.makeText(this,message,Toast.LENGTH_SHORT).show(); }

    private int px(float value) {
        float widthScale=getResources().getDisplayMetrics().widthPixels/720f;
        return Math.max(1,Math.round(value*widthScale));
    }

    private android.graphics.drawable.GradientDrawable round(int color,int radius) {
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
        shape.setColor(color);shape.setCornerRadius(radius);return shape;
    }
}
