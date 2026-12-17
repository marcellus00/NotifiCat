package com.marcellus00.notificat;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class AppPickerActivity extends Activity {
    static final String APP_INFO = "appInfo";
    static final String APP_LABEL = "appLabel";
    static final String SELECTED_PACKAGE = "selectedPackage";

    private final ExecutorService catalogWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService iconWorkers = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> iconCache = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override protected int sizeOf(String packageName, Bitmap icon) {
            return icon.getAllocationByteCount();
        }
    };

    // These caches are only accessed by the catalog worker.
    private List<ApplicationInfo> installed;
    private List<AppEntry> userApps;
    private List<AppEntry> allApps;

    private List<AppEntry> loadedApps;
    private Future<?> catalogTask;
    private int loadGeneration;
    private PackageManager packages;
    private String selectedPackage;
    private int iconSize;
    private EditText search;
    private Switch showSystem;
    private ListView list;
    private View status;
    private View progress;
    private View retry;
    private TextView message;
    private AppAdapter adapter;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.app_picker);
        packages = getPackageManager();
        selectedPackage = getIntent().getStringExtra(SELECTED_PACKAGE);
        iconSize = Math.round(44 * getResources().getDisplayMetrics().density);
        search = findViewById(R.id.picker_search);
        showSystem = findViewById(R.id.picker_system);
        list = findViewById(R.id.picker_list);
        status = findViewById(R.id.picker_status);
        progress = findViewById(R.id.picker_progress);
        retry = findViewById(R.id.picker_retry);
        message = findViewById(R.id.picker_message);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, row, position, id) -> {
            AppEntry entry = adapter.getItem(position);
            setResult(RESULT_OK, new Intent().putExtra(APP_INFO, entry.info).putExtra(APP_LABEL, entry.label));
            finish();
        });
        findViewById(R.id.picker_back).setOnClickListener(view -> finish());
        retry.setOnClickListener(view -> loadApps());

        if (state != null) {
            search.setText(state.getString("query"));
            showSystem.setChecked(state.getBoolean("showSystem"));
        }
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                filterApps();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        search.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.clearFocus();
            return true;
        });
        showSystem.setOnCheckedChangeListener((view, checked) -> loadApps());
        loadApps();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("query", search.getText().toString());
        state.putBoolean("showSystem", showSystem.isChecked());
    }

    private void loadApps() {
        int generation = ++loadGeneration;
        boolean includeSystem = showSystem.isChecked();
        if (catalogTask != null) catalogTask.cancel(true);
        loadedApps = null;
        adapter.replace(Collections.emptyList());
        showMessage("Loading apps…", true, false);
        catalogTask = catalogWorker.submit(() -> {
            try {
                List<AppEntry> apps = readApps(includeSystem);
                if (apps == null) return;
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || generation != loadGeneration) return;
                    loadedApps = apps;
                    filterApps();
                });
            } catch (RuntimeException error) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || generation != loadGeneration) return;
                    showMessage("Couldn't load apps.", false, true);
                });
            }
        });
    }

    private List<AppEntry> readApps(boolean includeSystem) {
        if (installed == null) installed = packages.getInstalledApplications(0);
        if (userApps == null) {
            userApps = readGroup(false);
            if (userApps == null) return null;
        }
        if (!includeSystem) return userApps;
        if (allApps == null) {
            List<AppEntry> systemApps = readGroup(true);
            if (systemApps == null) return null;
            List<AppEntry> combined = new ArrayList<>(userApps);
            combined.addAll(systemApps);
            sortApps(combined);
            allApps = combined;
        }
        return allApps;
    }

    private List<AppEntry> readGroup(boolean systemGroup) {
        List<AppEntry> apps = new ArrayList<>();
        for (ApplicationInfo info : installed) {
            if (Thread.currentThread().isInterrupted()) return null;
            if (isSystemApp(info) == systemGroup) apps.add(new AppEntry(info, readLabel(info)));
        }
        if (!systemGroup) sortApps(apps);
        return apps;
    }

    static boolean isSystemApp(ApplicationInfo info) {
        return (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }

    private String readLabel(ApplicationInfo info) {
        try {
            String label = info.loadLabel(packages).toString().trim();
            if (!label.isEmpty()) return label;
        } catch (RuntimeException ignored) {
            // A package can disappear while its resources are being read.
        }
        return info.packageName;
    }

    private static void sortApps(List<AppEntry> apps) {
        Collator collator = Collator.getInstance();
        apps.sort((first, second) -> {
            int order = collator.compare(first.label, second.label);
            return order == 0 ? first.info.packageName.compareTo(second.info.packageName) : order;
        });
    }

    private void filterApps() {
        if (loadedApps == null) return;
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<AppEntry> matches = new ArrayList<>();
        for (AppEntry entry : loadedApps) {
            if (entry.searchText.contains(query)) matches.add(entry);
        }
        adapter.replace(matches);
        list.setSelection(0);
        if (matches.isEmpty()) {
            showMessage(query.isEmpty() ? "No apps to show." : "No matching apps.", false, false);
        } else {
            status.setVisibility(View.GONE);
            list.setVisibility(View.VISIBLE);
        }
    }

    private void showMessage(String text, boolean loading, boolean failed) {
        list.setVisibility(View.GONE);
        status.setVisibility(View.VISIBLE);
        message.setText(text);
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        retry.setVisibility(failed ? View.VISIBLE : View.GONE);
    }

    private Bitmap readIcon(AppEntry entry) {
        Drawable icon = entry.info.loadIcon(packages);
        Bitmap bitmap = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888);
        icon.setBounds(0, 0, iconSize, iconSize);
        icon.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static final class AppEntry {
        final ApplicationInfo info;
        final String label;
        final String searchText;

        AppEntry(ApplicationInfo info, String label) {
            this.info = info;
            this.label = label;
            searchText = (label + "\n" + info.packageName).toLowerCase(Locale.ROOT);
        }
    }

    private final class AppAdapter extends BaseAdapter {
        private List<AppEntry> apps = Collections.emptyList();

        void replace(List<AppEntry> entries) {
            apps = entries;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return apps.size(); }
        @Override public AppEntry getItem(int position) { return apps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View reusable, ViewGroup parent) {
            if (reusable == null) {
                reusable = getLayoutInflater().inflate(R.layout.app_picker_row, parent, false);
                reusable.setTag(new AppRow(reusable));
            }
            ((AppRow) reusable.getTag()).bind(getItem(position));
            return reusable;
        }
    }

    private final class AppRow {
        private final ImageView icon;
        private final TextView label;
        private final TextView packageName;
        private final View selected;
        private AppEntry entry;
        private Future<?> iconTask;

        AppRow(View row) {
            icon = row.findViewById(R.id.app_icon);
            label = row.findViewById(R.id.app_label);
            packageName = row.findViewById(R.id.app_package);
            selected = row.findViewById(R.id.app_selected);
        }

        void bind(AppEntry app) {
            if (app == entry) return;
            if (iconTask != null) iconTask.cancel(false);
            entry = app;
            String key = app.info.packageName;
            label.setText(app.label);
            packageName.setText(key);
            selected.setVisibility(key.equals(selectedPackage) ? View.VISIBLE : View.GONE);

            Bitmap cached = iconCache.get(key);
            if (cached != null) {
                icon.setImageBitmap(cached);
                return;
            }
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
            iconTask = iconWorkers.submit(() -> {
                try {
                    Bitmap bitmap = readIcon(app);
                    iconCache.put(key, bitmap);
                    runOnUiThread(() -> {
                        if (!isDestroyed() && !isFinishing() && entry == app) icon.setImageBitmap(bitmap);
                    });
                } catch (RuntimeException ignored) {
                    // Keep the placeholder if the package no longer provides an icon.
                }
            });
        }
    }

    @Override protected void onDestroy() {
        catalogWorker.shutdownNow();
        iconWorkers.shutdownNow();
        super.onDestroy();
    }
}
