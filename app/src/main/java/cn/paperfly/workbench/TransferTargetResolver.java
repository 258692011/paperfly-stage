package cn.paperfly.workbench;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import cn.paperfly.workbench.model.TransferPayload;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Queries exported ACTION_SEND / ACTION_SEND_MULTIPLE receivers and icons inside a target app. */
final class TransferTargetResolver {
    static final class Result {
        final List<TransferPolicy.ResolvedReceiver> receivers;
        final Map<String, Drawable> icons;
        Result(List<TransferPolicy.ResolvedReceiver> receivers, Map<String, Drawable> icons) {
            this.receivers = receivers;
            this.icons = icons;
        }
    }

    private final PackageManager pm;

    TransferTargetResolver(Context context) {
        this.pm = context.getPackageManager();
    }

    Result resolve(String packageName, TransferPayload payload) {
        List<TransferPolicy.ResolvedReceiver> receivers = new ArrayList<>();
        Map<String, Drawable> icons = new HashMap<>();
        if (packageName == null || packageName.isEmpty() || payload == null || payload.isEmpty()) {
            return new Result(receivers, icons);
        }
        String primaryAction = payload.shareAction();
        String mime = TransferPolicy.sanitizeMimeType(payload.mimeType, payload.hasStreams());
        Set<String> seen = new LinkedHashSet<>();

        // The platform treats a wildcard query as matching narrowly typed receivers too.
        // A mixed batch needs a receiver whose actual filter covers every known stream.
        Set<String> types = new LinkedHashSet<>();
        if (payload.isMultiple() && mime.endsWith("/*")) {
            for (String uri : payload.uris) {
                String type = TransferFileProvider.storedType(uri);
                if (type != null && !type.equals("*/*")) types.add(type);
            }
        }
        collect(packageName, primaryAction, mime, types, seen, receivers, icons);
        return new Result(receivers, icons);
    }

    private void collect(String packageName, String action, String mime,
                         Set<String> types, Set<String> seen, List<TransferPolicy.ResolvedReceiver> out,
                         Map<String, Drawable> icons) {
        Intent intent = new Intent(action).setPackage(packageName).setType(mime);
        List<ResolveInfo> list;
        try {
            int flags = PackageManager.MATCH_DEFAULT_ONLY;
            if (!types.isEmpty()) flags |= PackageManager.GET_RESOLVED_FILTER;
            list = pm.queryIntentActivities(intent, flags);
        } catch (RuntimeException ignored) {
            return;
        }
        if (list == null) return;
        for (ResolveInfo info : list) {
            ActivityInfo ai = info.activityInfo;
            if (ai == null || !packageName.equals(ai.packageName)) continue;
            if (!AppLaunchEntries.isPublicEntry(ai)) continue;
            if (!TransferPolicy.isValidActivityClass(ai.name)) continue;
            if (!types.isEmpty() && (info.filter == null || !types.stream().allMatch(info.filter::hasDataType))) continue;
            if (!seen.add(ai.name)) continue;
            CharSequence rawLabel = info.loadLabel(pm);
            String label = rawLabel == null ? "" : rawLabel.toString().trim();
            out.add(new TransferPolicy.ResolvedReceiver(packageName, ai.name, label, action));
            try {
                Drawable icon = info.loadIcon(pm);
                if (icon != null) icons.put(ai.name, icon);
            } catch (RuntimeException ignored) {}
        }
    }
}
