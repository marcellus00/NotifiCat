package com.marcellus00.notificat;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
    private static final String KEEP = "Leave unchanged";
    private static final String[] TOGGLE = {KEEP, "On", "Off"};
    private static final String[] MODES = {KEEP, "Alert", "Silent"};
    private static final String[] LOCK_SCREEN = {KEEP, "Follow system settings",
            "Hide content", "Don't show notifications"};
    private static final String[] SETTINGS_LABELS = {
            "Show notifications", "Mode", "Show as pop-up",
            "Minimize notifications", "Vibrate", "App icon badges",
            "Lock screen", "Ignore Do Not Disturb"
    };
    private static final int PICK_SOUND = 2;
    private static final int PICK_APP = 3;
    private static final String RESET_PROMPT_KEY = "showResetPrompt";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Shizuku.UserServiceArgs serviceArgs = new Shizuku.UserServiceArgs(
            new ComponentName("com.marcellus00.notificat", ChannelService.class.getName()))
            .processNameSuffix("channels").daemon(false).version(1);
    private IBinder service;
    private boolean binding;
    private boolean busy;
    private ApplicationInfo selected;
    private String selectedLabel;
    private LinearLayout content;
    private TextView status;
    private Button connect;
    private Button select;
    private Button apply;
    private Button profileButton;
    private Button saveProfileButton;
    private ProfileStore profiles;
    private SharedPreferences preferences;
    private final Spinner[] options = new Spinner[SETTINGS_LABELS.length];
    private Button soundButton;
    private boolean changeSound;
    private Uri sound;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (isDestroyed()) return;
            binding = false;
            service = binder;
            refresh();
            preview();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            disconnected();
        }
    };
    private final Shizuku.OnBinderDeadListener deadListener = this::disconnected;
    private final Shizuku.OnRequestPermissionResultListener permissionListener =
            (request, result) -> {
                if (request != 1) return;
                if (result == PackageManager.PERMISSION_GRANTED) bind();
                else Toast.makeText(MainActivity.this, "Allow access for this app in Shizuku.",
                        Toast.LENGTH_SHORT).show();
            };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        profiles = new ProfileStore(getSharedPreferences("profiles", MODE_PRIVATE));
        preferences = getSharedPreferences("interface", MODE_PRIVATE);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(20), dp(20), dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);

        addHeader();
        connect = button("Connect Shizuku", false, this::connect);
        select = button("Select an app", false, this::chooseApplication);
        select.setGravity(Gravity.CENTER);
        select.setTextSize(15);
        select.setTextDirection(View.TEXT_DIRECTION_LTR);
        status = label("", 15);
        status.setVisibility(View.GONE);
        android.util.TypedValue secondaryText = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.textColorSecondary, secondaryText, true);
        if (secondaryText.resourceId != 0) status.setTextColor(getColorStateList(secondaryText.resourceId));
        status.setTextIsSelectable(true);
        profileButton = button("Apply profile…", false, this::chooseProfile);
        for (int index = 0; index < options.length; index++) {
            if (index == 4) {
                soundButton = button(soundLabel(), false, this::chooseSound);
                soundButton.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                soundButton.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.control_expand, 0);
                soundButton.setCompoundDrawablePadding(dp(8));
            }
            String[] values = index == 1 ? MODES : index == 6 ? LOCK_SCREEN : TOGGLE;
            options[index] = spinner(SETTINGS_LABELS[index], values);
        }
        apply = button("Apply to all categories", true, this::confirm);
        saveProfileButton = button("Save as profile…", false, this::saveProfile);
        Shizuku.addBinderDeadListener(deadListener);
        Shizuku.addRequestPermissionResultListener(permissionListener);
        restoreDraft(state);
        refresh();
        if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            bind();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (selected != null) {
            state.putString("package", selected.packageName);
            state.putString("appLabel", selectedLabel);
        }
        state.putIntArray("choices", choices());
        state.putBoolean("changeSound", changeSound);
        state.putParcelable("sound", sound);
    }

    private void restoreDraft(Bundle state) {
        if (state == null) return;
        int[] choices = state.getIntArray("choices");
        if (choices != null) {
            for (int index = 0; index < options.length; index++) options[index].setSelection(choices[index]);
        }
        changeSound = state.getBoolean("changeSound");
        sound = state.getParcelable("sound");
        soundButton.setText(soundLabel());
        String packageName = state.getString("package");
        if (packageName == null) return;
        try {
            PackageManager pm = getPackageManager();
            setSelectedApp(pm.getApplicationInfo(packageName, 0), state.getCharSequence("appLabel"));
        } catch (PackageManager.NameNotFoundException ignored) {}
    }

    private int[] choices() {
        int[] choices = new int[options.length];
        for (int index = 0; index < options.length; index++) {
            choices[index] = options[index].getSelectedItemPosition();
        }
        return choices;
    }

    private String soundName() {
        if (!changeSound) return KEEP;
        if (sound == null) return "None";
        if (RingtoneManager.isDefault(sound)) return "Default notification sound";
        try {
            android.media.Ringtone ringtone = RingtoneManager.getRingtone(this, sound);
            if (ringtone != null) return ringtone.getTitle(this);
        } catch (RuntimeException ignored) {}
        return "Selected tone";
    }

    private String soundLabel() {
        return "Sound · " + soundName();
    }

    private void chooseSound() {
        new AlertDialog.Builder(this).setTitle("Sound")
                .setItems(new String[]{KEEP, "Default notification sound", "None", "Choose a tone…"},
                        (dialog, index) -> {
                            if (index == 3) {
                                openRingtonePicker();
                            } else {
                                changeSound = index != 0;
                                sound = index == 1 ? RingtoneManager.getDefaultUri(
                                        RingtoneManager.TYPE_NOTIFICATION) : null;
                                soundButton.setText(soundLabel());
                            }
                        }).setNegativeButton("Cancel", null).show();
    }

    private void openRingtonePicker() {
        Uri defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        Intent picker = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, defaultSound)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, changeSound ? sound : defaultSound)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Notification sound");
        try {
            startActivityForResult(picker, PICK_SOUND);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "The system sound picker is unavailable.", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_APP) {
            ApplicationInfo app = data.getParcelableExtra(AppPickerActivity.APP_INFO);
            if (app == null) return;
            boolean offerReset = shouldOfferReset(app);
            setSelectedApp(app, data.getStringExtra(AppPickerActivity.APP_LABEL));
            refresh();
            preview();
            if (offerReset) showResetPrompt();
        } else if (request == PICK_SOUND
                && data.hasExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)) {
            changeSound = true;
            sound = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            soundButton.setText(soundLabel());
        }
    }

    private void addHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.notificot);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconPlacement = new LinearLayout.LayoutParams(dp(42), dp(42));
        iconPlacement.setMarginEnd(dp(12));
        header.addView(icon, iconPlacement);
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(25);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        ImageButton overflow = new ImageButton(this);
        overflow.setContentDescription("More options");
        overflow.setImageResource(R.drawable.control_overflow);
        overflow.setBackgroundResource(R.drawable.control_button_text);
        overflow.setOnClickListener(anchor -> settingsMenu().showAsDropDown(anchor, 0, dp(6), Gravity.END));
        header.addView(overflow, new LinearLayout.LayoutParams(dp(48), dp(48)));
        content.addView(header, new LinearLayout.LayoutParams(-1, -2));
    }

    private PopupWindow settingsMenu() {
        View panel = getLayoutInflater().inflate(R.layout.settings_popup, null);
        int maxWidth = Math.max(dp(48), getResources().getDisplayMetrics().widthPixels - dp(40));
        float scale = Math.max(1f, getResources().getConfiguration().fontScale);
        int width = Math.min(Math.round(dp(232) * scale), maxWidth);
        PopupWindow menu = new PopupWindow(panel, width, LinearLayout.LayoutParams.WRAP_CONTENT, true);
        menu.setBackgroundDrawable(getDrawable(R.drawable.settings_popup_surface));
        menu.setElevation(dp(10));
        menu.setOutsideTouchable(true);
        CheckBox showReset = panel.findViewById(R.id.show_reset_prompt);
        showReset.setChecked(preferences.getBoolean(RESET_PROMPT_KEY, true));
        showReset.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean(RESET_PROMPT_KEY, checked).apply();
            menu.dismiss();
        });
        return menu;
    }

    private void setSelectedApp(ApplicationInfo app, CharSequence label) {
        selected = app;
        selectedLabel = label == null ? app.packageName : label.toString();
        select.setText(selectedLabel);
        select.setContentDescription(selectedLabel);
        status.setVisibility(View.GONE);
        int iconSize = Math.max(1, (int) select.getTextSize());
        PackageManager pm = getPackageManager();
        worker.execute(() -> {
            Drawable icon;
            try {
                icon = app.loadIcon(pm).mutate();
            } catch (RuntimeException error) {
                icon = pm.getDefaultActivityIcon().mutate();
            }
            icon.setBounds(0, 0, iconSize, iconSize);
            Drawable selectedIcon = icon;
            runOnUiThread(() -> {
                if (!isDestroyed() && selected == app) {
                    SpannableString caption = new SpannableString("\uFFFC\u00A0\u00A0" + selectedLabel);
                    caption.setSpan(new ImageSpan(selectedIcon, ImageSpan.ALIGN_CENTER),
                            0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    select.setText(caption);
                }
            });
        });
    }

    private boolean shouldOfferReset(ApplicationInfo nextApp) {
        return selected != null && !selected.packageName.equals(nextApp.packageName)
                && preferences.getBoolean(RESET_PROMPT_KEY, true)
                && new ChannelSettings(choices(), changeSound, sound).hasChanges();
    }

    private void showResetPrompt() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View options = LayoutInflater.from(builder.getContext()).inflate(R.layout.reset_selections_option, null);
        CheckBox doNotAsk = options.findViewById(R.id.reset_do_not_ask);
        builder.setTitle("Reset selections?")
                .setMessage("Start with a clear form for the newly selected app?")
                .setView(options)
                .setNegativeButton("Keep selections", (dialog, which) -> saveResetPreference(doNotAsk))
                .setPositiveButton("Reset", (dialog, which) -> {
                    saveResetPreference(doNotAsk);
                    resetSelections();
                })
                .show();
    }

    private void saveResetPreference(CheckBox doNotAsk) {
        if (doNotAsk.isChecked()) preferences.edit().putBoolean(RESET_PROMPT_KEY, false).apply();
    }

    private void resetSelections() {
        for (Spinner option : options) option.setSelection(ChannelSettings.KEEP);
        changeSound = false;
        sound = null;
        soundButton.setText(soundLabel());
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setPadding(0, dp(6), 0, dp(6));
        content.addView(view);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Button button(String text, boolean primary, Runnable click) {
        Button button = new Button(this, null, 0, primary ? R.style.ControlButton_Primary : R.style.ControlButton);
        button.setText(text);
        button.setOnClickListener(view -> click.run());
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, -2);
        placement.topMargin = dp(primary ? 18 : 8);
        content.addView(button, placement);
        return button;
    }

    private Spinner spinner(String title, String[] values) {
        TextView label = label(title, 14);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setPadding(0, dp(12), 0, dp(5));
        Spinner spinner = new Spinner(this, Spinner.MODE_DROPDOWN);
        spinner.setBackgroundResource(R.drawable.control_button_secondary);
        spinner.setPadding(0, 0, 0, 0);
        spinner.setPopupBackgroundDrawable(getDrawable(R.drawable.control_dialog));
        spinner.setId(android.view.View.generateViewId());
        label.setLabelFor(spinner.getId());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                R.layout.control_selection, values);
        adapter.setDropDownViewResource(R.layout.control_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setMinimumHeight(dp(50));
        content.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
        return spinner;
    }

    private void connect() {
        try {
            if (!Shizuku.pingBinder()) {
                Toast.makeText(this, "Start Shizuku and try connecting again.", Toast.LENGTH_SHORT).show();
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                bind();
            } else {
                Shizuku.requestPermission(1);
            }
        } catch (RuntimeException error) {
            failed(error);
        }
    }

    private void bind() {
        if (binding || service != null) return;
        binding = true;
        refresh();
        try {
            Shizuku.bindUserService(serviceArgs, connection);
            connect.postDelayed(() -> {
                if (binding && !isDestroyed()) {
                    disconnected();
                    Toast.makeText(this, "Shizuku did not respond.", Toast.LENGTH_SHORT).show();
                }
            }, 10000);
        } catch (RuntimeException error) {
            binding = false;
            refresh();
            failed(error);
        }
    }

    private void disconnected() {
        if (isDestroyed()) return;
        service = null;
        binding = false;
        refresh();
    }

    private void refresh() {
        connect.setText(service != null ? "Shizuku connected"
                : binding ? "Connecting Shizuku..." : "Connect Shizuku");
        connect.setEnabled(!busy && !binding && service == null);
        select.setEnabled(!busy);
        apply.setEnabled(!busy && service != null && selected != null);
        profileButton.setEnabled(!busy);
        saveProfileButton.setEnabled(!busy);
        soundButton.setEnabled(!busy);
        for (Spinner option : options) option.setEnabled(!busy);
    }

    private void chooseApplication() {
        Intent picker = new Intent(this, AppPickerActivity.class);
        if (selected != null) picker.putExtra(AppPickerActivity.SELECTED_PACKAGE, selected.packageName);
        startActivityForResult(picker, PICK_APP);
    }

    private void preview() {
        if (service == null || selected == null || busy) return;
        perform((binder, app) -> {
            List<NotificationChannel> channels = channels(binder, app);
            return channels.isEmpty() ? "This app has no notification categories yet."
                    : "Categories: " + channels.size();
        });
    }

    private void confirm() {
        int[] choices = choices();
        ChannelSettings settings = new ChannelSettings(choices, changeSound, sound);
        if (!validateSettings(settings)) return;
        StringBuilder summary = new StringBuilder();
        for (int index = 0; index < choices.length; index++) {
            if (choices[index] != ChannelSettings.KEEP) {
                summary.append('\n').append(SETTINGS_LABELS[index]).append(" · ")
                        .append(options[index].getSelectedItem());
            }
        }
        if (changeSound) summary.append("\nSound · ").append(soundName());
        if (settings.mode == ChannelSettings.KEEP) {
            if (settings.popup == ChannelSettings.ON) summary.append("\nMode · Alert");
            if (settings.minimize == ChannelSettings.ON) summary.append("\nMode · Silent");
        }
        new AlertDialog.Builder(this)
                .setTitle("Update all categories?")
                .setMessage(selected.loadLabel(getPackageManager()) + "\n" + selected.packageName
                        + "\n" + summary)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (dialog, id) -> applySettings(settings))
                .show();
    }

    private boolean validateSettings(ChannelSettings settings) {
        if (!settings.hasChanges()) {
            Toast.makeText(this, "Choose at least one setting.", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (settings.conflicts()) {
            new AlertDialog.Builder(this).setTitle("Conflicting settings")
                    .setMessage("Pop-ups use Alert mode. "
                            + "Minimized notifications use Silent mode.")
                    .setPositiveButton("OK", null).show();
            return false;
        }
        return true;
    }

    private void saveProfile() {
        ChannelSettings settings = new ChannelSettings(choices(), changeSound, sound);
        if (!validateSettings(settings)) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View field = LayoutInflater.from(builder.getContext()).inflate(R.layout.profile_name_field, null);
        EditText name = field.findViewById(R.id.profile_name);
        AlertDialog dialog = builder.setTitle("Save profile")
                .setView(field).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) {
                name.setError("Enter a profile name");
                return;
            }
            dialog.dismiss();
            if (profiles.contains(title)) {
                new AlertDialog.Builder(this).setTitle("Replace profile “" + title + "”?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Replace", (confirm, id) -> storeProfile(title, settings))
                        .show();
            } else {
                storeProfile(title, settings);
            }
        });
    }

    private void storeProfile(String name, ChannelSettings settings) {
        String message = profiles.save(name, settings) ? "Profile saved" : "Couldn't save the profile.";
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void chooseProfile() {
        List<ProfileStore.Profile> saved = profiles.list();
        if (saved.isEmpty()) {
            Toast.makeText(this, "Save a profile first.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = saved.stream().map(profile -> profile.name).toArray(String[]::new);
        boolean ready = selected != null && service != null;
        AlertDialog.Builder picker = new AlertDialog.Builder(this)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Delete…", (dialog, id) -> deleteProfile(names));
        if (ready) {
            picker.setTitle("Apply to “" + selected.loadLabel(getPackageManager()) + "”")
                    .setItems(names, (dialog, position) -> applySettings(saved.get(position).settings));
        } else {
            picker.setTitle("Profiles").setMessage("Select an app and connect Shizuku to apply a profile.");
        }
        picker.show();
    }

    private void deleteProfile(String[] names) {
        new AlertDialog.Builder(this).setTitle("Delete profile")
                .setItems(names, (dialog, position) -> {
                    String name = names[position];
                    new AlertDialog.Builder(this).setTitle("Delete profile “" + name + "”?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete", (confirm, id) -> {
                                if (!profiles.remove(name)) {
                                    Toast.makeText(this, "Couldn't delete the profile.", Toast.LENGTH_SHORT).show();
                                }
                            }).show();
                }).setNegativeButton("Cancel", null).show();
    }

    private void applySettings(ChannelSettings settings) {
        if (service == null) {
            Toast.makeText(this, "Connect Shizuku.", Toast.LENGTH_SHORT).show();
            return;
        }
        perform((binder, app) -> update(binder, app, settings), true);
    }

    private String update(IBinder binder, ApplicationInfo app, ChannelSettings settings)
            throws RemoteException {
        List<NotificationChannel> before = channels(binder, app);
        if (before.isEmpty()) return "This app has no notification categories yet.";
        Map<String, NotificationChannel> requested = new HashMap<>();
        Map<String, String> failures = new HashMap<>();
        int already = 0;
        for (NotificationChannel channel : before) {
            if (settings.matches(channel, settings.importance(channel.getImportance()))) {
                already++;
                continue;
            }
            settings.apply(channel);
            requested.put(channel.getId(), channel);
            try {
                transact(binder, app, channel);
            } catch (RuntimeException | RemoteException error) {
                failures.put(channel.getId(), error.getMessage());
            }
        }
        int changed = 0;
        Map<String, NotificationChannel> after = new HashMap<>();
        String verifyError = null;
        try {
            for (NotificationChannel channel : channels(binder, app)) after.put(channel.getId(), channel);
        } catch (RuntimeException | RemoteException error) {
            verifyError = error.getMessage() == null ? error.toString() : error.getMessage();
        }
        StringBuilder details = new StringBuilder();
        for (NotificationChannel channel : requested.values()) {
            String id = channel.getId();
            if (settings.matches(after.get(id), channel.getImportance())) {
                changed++;
            } else {
                String reason = failures.get(id);
                if (reason == null) reason = verifyError == null ? "Android did not confirm the change" : verifyError;
                details.append("\n• ").append(channel.getName()).append(" — ").append(reason);
            }
        }
        return "Updated: " + changed + " of " + before.size()
                + "\nAlready matched: " + already
                + "\nUnconfirmed: " + (requested.size() - changed) + details;
    }

    private static List<NotificationChannel> channels(IBinder binder, ApplicationInfo app)
            throws RemoteException {
        return transact(binder, app, null);
    }

    private static List<NotificationChannel> transact(IBinder binder, ApplicationInfo app,
            NotificationChannel channel) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(ChannelService.DESCRIPTOR);
            data.writeString(app.packageName);
            data.writeInt(app.uid);
            if (channel != null) channel.writeToParcel(data, 0);
            if (!binder.transact(channel == null ? ChannelService.LIST : ChannelService.UPDATE,
                    data, reply, 0)) throw new RemoteException("The service did not respond.");
            reply.readException();
            return channel == null ? reply.createTypedArrayList(NotificationChannel.CREATOR) : null;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private interface Work {
        String run(IBinder binder, ApplicationInfo app) throws RemoteException;
    }

    private void perform(Work work) {
        perform(work, false);
    }

    private void perform(Work work, boolean showReport) {
        IBinder binder = service;
        ApplicationInfo app = selected;
        if (binder == null || app == null || busy) return;
        busy = true;
        refresh();
        status.setText("Working…");
        status.setVisibility(View.VISIBLE);
        worker.execute(() -> {
            String message;
            try {
                message = work.run(binder, app);
            } catch (RuntimeException | RemoteException error) {
                message = "Error: " + error.getMessage();
            }
            String result = message;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                busy = false;
                status.setText(result);
                refresh();
                if (showReport && !isFinishing()) {
                    new AlertDialog.Builder(this).setTitle("Result")
                            .setMessage(result).setPositiveButton("OK", null).show();
                }
            });
        });
    }

    private void failed(RuntimeException error) {
        Toast.makeText(this, "Shizuku error: " + error.getMessage(), Toast.LENGTH_LONG).show();
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderDeadListener(deadListener);
        Shizuku.removeRequestPermissionResultListener(permissionListener);
        try {
            Shizuku.unbindUserService(serviceArgs, connection, false);
        } catch (RuntimeException ignored) {}
        worker.shutdown();
        super.onDestroy();
    }
}
