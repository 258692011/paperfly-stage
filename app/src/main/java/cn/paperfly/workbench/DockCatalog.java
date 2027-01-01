package cn.paperfly.workbench;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;

/** Package metadata is loaded outside input and rendering. Missing packages retain a usable label. */
final class DockCatalog implements AutoCloseable {
    static final class Asset {final String name;final Drawable icon;final boolean unavailable;Asset(String name,Drawable icon){this(name,icon,false);}Asset(String name,Drawable icon,boolean unavailable){this.name=name;this.icon=icon;this.unavailable=unavailable;}}
    private final Context context;private final ExecutorService reader=Executors.newSingleThreadExecutor();private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,Asset> cache=new HashMap<>();private final Set<String> pending=new HashSet<>();private boolean closed;private int generation;
    private final Map<String,java.util.function.Consumer<String>> pendingLabels = new HashMap<>();

    // A single open settings sheet can be waiting on a lookup already queued by the Dock.
    boolean bindPendingLabel(String component, java.util.function.Consumer<String> display) {
        if (closed || !pending.contains(component)) return false;
        pendingLabels.put(component, display);
        return true;
    }

    DockCatalog(Context context){this.context=context.getApplicationContext();}
    // A reopened PC pin already has an icon. Don't fetch packages or share a View's drawable.
    Drawable cachedIcon(String component) {
        Asset asset = cache.get(component);
        Drawable.ConstantState state = asset == null || asset.icon == null ? null : asset.icon.getConstantState();
        return state == null ? null : state.newDrawable(context.getResources()).mutate();
    }

    Asset get(String component, Runnable changed) {
        Asset cached = cache.get(component);
        if (cached != null) return cached;
        int requestGeneration = generation;
        if (!closed && pending.add(component)) reader.execute(() -> {
            ComponentName name = ComponentName.unflattenFromString(component);
            PackageManager packages = context.getPackageManager();
            ActivityInfo entry = AppLaunchEntries.find(packages, name);
            Asset loaded;
            if (entry == null) {
                loaded = new Asset(name == null ? component : name.getPackageName() + " · 暂不可用", null, true);
            } else {
                Drawable icon = null;
                try { icon = entry.loadIcon(packages); }
                catch (RuntimeException ignored) { /* Icons may disappear before a package update is delivered. */ }
                loaded = new Asset(AppLaunchEntries.label(packages, entry), icon);
            }
            main.post(() -> {
                if (closed || requestGeneration != generation) return;
                pending.remove(component);
                cache.put(component, loaded);
                var display = pendingLabels.remove(component);
                if (display != null) display.accept(loaded.name);
                changed.run();
            });
        });
        return new Asset(component, null);
    }
    void invalidate(){generation++;cache.clear();pending.clear();cancelLabels("");}
    private void cancelLabels(String prefix) {
        // A package change can cancel the only lookup for a visible row.
        pendingLabels.entrySet().removeIf(entry -> {
            if (!entry.getKey().startsWith(prefix)) return false;
            entry.getValue().accept(entry.getKey());
            return true;
        });
    }
    void invalidatePackage(String packageName){
        if(packageName==null||packageName.isEmpty()){invalidate();return;}
        String prefix=packageName+"/";
        cache.keySet().removeIf(component->component.startsWith(prefix));
        cancelLabels(prefix);
        pending.removeIf(component->component.startsWith(prefix));
    }
    @Override public void close(){closed=true;pendingLabels.clear();reader.shutdown();main.removeCallbacksAndMessages(null);}
}
