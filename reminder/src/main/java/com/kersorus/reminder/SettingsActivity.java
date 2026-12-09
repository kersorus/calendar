package com.kersorus.reminder;

import android.accounts.AccountManager;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;

import java.io.IOException;
import java.io.OutputStream;
import java.time.LocalDate;
import java.util.function.IntConsumer;

public final class SettingsActivity extends Screen {
    private static final int ACCOUNT = 11, CONSENT = 12, EXPORT = 13, IMPORT = 14;
    private SharedPreferences options;
    private LinearLayout cloud;
    private android.widget.ScrollView scroll;
    private TextView syncStatus;
    private String pendingAccount = "";
    private boolean syncing;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (syncStatus != null) syncStatus.setText(CloudSync.status(this));
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        options = ReminderOptions.prefs(this);
        if (state != null) pendingAccount = state.getString("pending", "");
        LinearLayout bar = row();
        pad(bar, 8, 4);
        bar.addView(iconButton(R.drawable.ic_previous, "Назад", this::finish), dp(48), dp(48));
        bar.addView(text("Настройки", 24, ink, "serif"), weight());
        root.addView(bar);
        LinearLayout center = column(), form = column();
        center.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        center.setFocusableInTouchMode(true);
        pad(form, 16, 2);
        center.addView(form, getResources().getConfiguration().screenWidthDp >= 620 ? dp(560) : FILL, WRAP);
        scroll = scroll(center);
        root.addView(scroll, FILL, FILL);

        LinearLayout appearance = section(form, null);
        label(appearance, "Тема приложения");
        Spinner theme = choices(appearance, "Тема приложения", ReminderOptions.THEMES, options.getInt("theme", 0));
        selection(theme, value -> {
            if (value != options.getInt("theme", 0)) {
                options.edit().putInt("theme", value).apply();
                recreate();
            }
        });

        LinearLayout alerts = section(form, "Уведомления");
        Switch enabled = toggle(alerts, "Присылать напоминания", ReminderOptions.enabled(this));
        LinearLayout phases = column();
        alerts.addView(phases);
        phases.setVisibility(enabled.isChecked() ? View.VISIBLE : View.GONE);
        enabled.setOnCheckedChangeListener((box, on) -> {
            options.edit().putBoolean("enabled", on).apply();
            phases.setVisibility(on ? View.VISIBLE : View.GONE);
            ReminderReceiver.updateOptions(this);
        });
        label(phases, "Когда предупредить заранее");
        int selected = 0;
        for (int i = 0; i < ReminderOptions.OFFSETS.length; i++) {
            if (ReminderOptions.OFFSETS[i] == ReminderOptions.advance(this)) selected = i;
        }
        Spinner lead = choices(phases, "Когда предупредить заранее", ReminderOptions.LEADS, selected);
        selection(lead, i -> {
            int value = ReminderOptions.OFFSETS[i];
            if (value == ReminderOptions.advance(this)) return;
            options.edit().putInt("advance", value).apply();
            ReminderReceiver.updateOptions(this);
        });
        gap(phases, 4);
        toggle(phases, "В момент начала", ReminderOptions.atStart(this)).setOnCheckedChangeListener((box, on) -> {
            options.edit().putBoolean("at_start", on).apply();
            ReminderReceiver.updateOptions(this);
        });
        cloud = section(form, null);
        drawCloud();
        LinearLayout files = section(form, "Копия в файл");
        description(files, "В файле сохраняются события, отметки и свои цвета. При восстановлении они объединяются с календарём.");
        action(files, "Сохранить в файл", () -> chooseFile(true));
        action(files, "Восстановить из файла", () -> chooseFile(false));
        LinearLayout about = section(form, null);
        action(about, "Конфиденциальность", () -> new AlertDialog.Builder(this).setTitle("Конфиденциальность")
                .setMessage("События, заметки и отметки хранятся на телефоне. Если включена системная резервная копия Android, в неё входят календарь и настройки. Если вы подключите Google Диск здесь, приложение также передаст события, отметки и палитру в свою закрытую папку в вашем Диске.\n\n"
                        + "Отключить синхронизацию можно здесь. Чтобы удалить облачную копию, отключите все устройства и удалите скрытые данные приложения в настройках Google Диска. Файлами ручного экспорта управляете вы.")
                .setPositiveButton("Закрыть", null).show());
        String support = getString(R.string.support_url);
        if (!support.isEmpty()) action(about, "Поддержать автора", () -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(support))); }
            catch (ActivityNotFoundException e) { message("Для открытия ссылки нужен браузер"); }
        });
        gap(form, 18);
        if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll")));
    }

    private Switch toggle(LinearLayout parent, String title, boolean on) {
        Switch view = new Switch(this);
        view.setText(title);
        view.setTextSize(16);
        view.setTextColor(ink);
        view.setMinHeight(dp(52));
        view.setSwitchPadding(dp(12));
        view.setChecked(on);
        parent.addView(view);
        return view;
    }

    private void selection(Spinner spinner, IntConsumer change) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View view, int i, long id) { change.accept(i); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
    }

    private void description(LinearLayout group, String value) {
        gap(group, 6);
        group.addView(text(value, 15, muted, "sans-serif"));
    }

    private void action(LinearLayout group, String title, Runnable click) {
        gap(group, 6);
        group.addView(button(title, false, click));
    }

    private void drawCloud() {
        cloud.removeAllViews();
        syncStatus = null;
        cloud.addView(text("Google Диск", 21, ink, "serif"));
        String account = CloudSync.account(this);
        if (account.isEmpty()) {
            description(cloud, "Подключите аккаунт, чтобы сохранять календарь и синхронизировать его между телефонами.");
            action(cloud, "Подключить Google Диск", this::chooseAccount);
            return;
        }
        description(cloud, account);
        syncStatus = text(CloudSync.status(this), 14, muted, "sans-serif");
        syncStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        cloud.addView(syncStatus);
        action(cloud, "Синхронизировать сейчас", () -> { if (!syncing) authorize(account); });
        action(cloud, "Отключить Google Диск", () -> new AlertDialog.Builder(this)
                .setMessage("Остановить синхронизацию на этом телефоне? События останутся на телефоне и в Google Диске.")
                .setNegativeButton("Отмена", null).setPositiveButton("Отключить", (d, w) -> {
                    CloudSync.disconnect(this);
                    drawCloud();
                }).show());
    }

    private void chooseAccount() {
        try {
            startActivityForResult(AccountManager.newChooseAccountIntent(null, null, new String[]{"com.google"},
                    "Аккаунт для синхронизации календаря", null, null, null), ACCOUNT);
        } catch (ActivityNotFoundException e) { message("Для подключения нужны сервисы Google Play"); }
    }

    private void authorize(String account) {
        pendingAccount = account;
        Identity.getAuthorizationClient(this).authorize(CloudSync.access(account))
                .addOnSuccessListener(this, result -> {
                    if (result.hasResolution()) {
                        try {
                            startIntentSenderForResult(result.getPendingIntent().getIntentSender(), CONSENT, null, 0, 0, 0);
                        } catch (android.content.IntentSender.SendIntentException e) { authError(e); }
                    } else { authorized(result); }
                }).addOnFailureListener(this, this::authError);
    }

    private void authError(Exception e) {
        int status = e instanceof ApiException ? ((ApiException)e).getStatusCode() : 0;
        if (status == 12501 || status == 16) return;
        message(status == 10 ? "Google не распознал подпись приложения. Проверьте Android OAuth-клиент проекта."
                : "Не удалось подключить Google Диск. Проверьте интернет, сервисы Google Play и доступ к Drive API.");
    }

    private void authorized(AuthorizationResult result) {
        if (pendingAccount.isEmpty() || result.getAccessToken() == null) {
            message("Google не предоставил доступ к Диску");
            return;
        }
        if (!pendingAccount.equals(CloudSync.account(this))) CloudSync.connect(this, pendingAccount);
        drawCloud();
        syncing = true;
        syncStatus.setText("Синхронизация…");
        Context app = getApplicationContext();
        String session = CloudSync.state(app).getString("session", "");
        CloudSync.IO.execute(() -> {
            CloudSync.run(app, session, () -> false);
            runOnUiThread(() -> {
                syncing = false;
                if (!isDestroyed() && !isFinishing()) drawCloud();
            });
        });
    }

    private void chooseFile(boolean export) {
        Intent file = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(export ? "application/json" : "*/*");
        if (export) file.putExtra(Intent.EXTRA_TITLE, "Напоминалка-" + LocalDate.now() + ".json");
        try { startActivityForResult(file, export ? EXPORT : IMPORT); }
        catch (ActivityNotFoundException e) { message("На телефоне нет приложения для выбора файлов"); }
    }

    private void file(Uri uri, boolean export) {
        Context app = getApplicationContext();
        CloudSync.IO.execute(() -> {
            String result;
            try {
                if (export) {
                    byte[] data = CalendarStore.get(app).snapshot();
                    if (data.length > CalendarExchange.LIMIT) throw new IOException("Копия больше 16 МБ");
                    try (OutputStream out = app.getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException("Файл недоступен");
                        out.write(data);
                    }
                    result = "Копия сохранена";
                } else {
                    byte[] data = CalendarExchange.read(app.getContentResolver().openInputStream(uri));
                    CloudSync.apply(app, CalendarExchange.parse(data));
                    CloudSync.edited(app);
                    result = "Копия объединена с календарём";
                }
            } catch (Exception e) {
                result = export ? "Не удалось записать копию. Проверьте место и доступ к файлу."
                        : "Не удалось прочитать копию. Выберите JSON-файл «Твоей напоминалки».";
            }
            String text = result;
            runOnUiThread(() -> Toast.makeText(app, text, Toast.LENGTH_LONG).show());
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == ACCOUNT) {
            String account = data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
            if (account == null || account.isEmpty()) return;
            new AlertDialog.Builder(this).setTitle("Подключить Google Диск?")
                    .setMessage("События, заметки, отметки и цвета на этом телефоне будут объединены с закрытой копией в аккаунте " + account + ". Изменения будут сохраняться автоматически.")
                    .setNegativeButton("Отмена", null).setPositiveButton("Подключить", (d, w) -> authorize(account)).show();
        } else if (request == CONSENT) {
            try { authorized(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data)); }
            catch (ApiException e) { authError(e); }
        } else if ((request == EXPORT || request == IMPORT) && data.getData() != null) {
            Uri uri = data.getData();
            if (request == EXPORT) file(uri, true);
            else new AlertDialog.Builder(this).setTitle("Восстановить копию?")
                    .setMessage("Календарь объединит события и отметки. Для совпадающих записей сохранится более поздняя правка, включая удаление.")
                    .setNegativeButton("Отмена", null).setPositiveButton("Восстановить", (d, w) -> file(uri, false)).show();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        CloudSync.state(this).registerOnSharedPreferenceChangeListener(listener);
    }
    @Override protected void onPause() {
        CloudSync.state(this).unregisterOnSharedPreferenceChangeListener(listener);
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pending", pendingAccount);
        state.putInt("scroll", scroll.getScrollY());
    }
    private void message(String text) {
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton("Закрыть", null).show();
    }
}
